package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.annotation.TargetApi;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.inspector.WindowInspector;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * What is behind every page: a dark glow, and {@link FrostParticles} rising over it unless that
 * is switched off.
 *
 * Instagram paints one colour behind its pages, again and again: the page, the list on it,
 * the header over that. Each of those backgrounds becomes a {@link Tile}, which paints the
 * piece of one frost that belongs where its view is in the window. They stay as solid as
 * they were, so nothing shows through that did not before, and fit together without an
 * edge. The frost stands still in the window while pages slide over it.
 *
 * It only moves while some of it can be seen: not in the background, and not behind a
 * story, a reel or a call that fills the screen.
 */
public final class Frost {

    /** What Instagram paints behind its pages in the dark theme. */
    static final int PAGE = 0xFF0C1014;
    /** And behind the sheets that slide over a page, which keep their colour under the dust. */
    private static final int SHEET = Glass.grey(0xFF191C1F);

    /**
     * The darkest the frost gets. Not black itself: an OLED pixel that is off takes a moment to
     * light up, so white text left a faint copy of itself behind while it moved over black.
     */
    private static final int FLOOR = 0xFF04080A;
    /** The glow, from its middle outwards. */
    private static final int[] GLOW = {0xFF06141A, 0xFF050C10, FLOOR};
    private static final float[] GLOW_AT = {0f, 0.6f, 1f};
    /** Drawing at most about 60 times a second, also on a 120 Hz screen. */
    private static final float MIN_FRAME_MS = 14f;

    /**
     * The light around a particle: its disc blurred by 1.75 times its radius, which is
     * a canvas shadow of 7 times the radius at twice the pixel density.
     */
    private static final float BLUR = 1.75f;
    private static final float BLUR_REACH = 3f * BLUR;
    private static final int SPRITE = 96;
    /** Windows of different sizes with a frost of their own, as in split screen. */
    private static final int MAX_SIZES = 3;

    private static final Paint DUST = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** For what something else covers, see {@link Tile#draw}. */
    private static final Paint UNDER = new Paint(), FILL = new Paint();
    static {
        UNDER.setColor(floor());
    }
    private static final RectF BOX = new RectF();
    private static final Rect SEEN = new Rect();
    private static final int[] AT = new int[2];
    private static Bitmap sSprite;

    private static final Set<Tile> TILES = Collections.newSetFromMap(new WeakHashMap<>());
    /** The windows looked after, and what fills each of them in front of everything else. */
    private static final Map<View, Front> WINDOWS = new WeakHashMap<>();
    private static final List<Frost> SIZES = new ArrayList<>();
    private static final Choreographer.FrameCallback FRAME = Frost::onFrame;
    private static boolean sRunning;
    private static long sLast;

    private final int width, height;
    private final float density;
    private final Paint glow = new Paint(Paint.DITHER_FLAG);
    private final FrostParticles particles;

    private Frost(int width, int height, float density) {
        this.width = width;
        this.height = height;
        this.density = density;
        particles = new FrostParticles(width / density, height / density, new Random());
        light();
    }

    /** An ellipse around a point a third down the window, reaching its far corners. */
    private void light() {
        Matrix place = new Matrix();
        float corner = (float) Math.sqrt(2);
        place.setScale(width * 0.5f * corner, height * 0.65f * corner);
        place.postTranslate(width * 0.5f, height * 0.35f);
        int[] colors = new int[GLOW.length];
        for (int i = 0; i < colors.length; i++) colors[i] = ground(GLOW[i]);
        RadialGradient shader = new RadialGradient(0f, 0f, 1f, colors, GLOW_AT, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(place);
        glow.setShader(shader);
    }

    /** Whether anything rises over the glow. */
    static boolean isOn() {
        return Config.isFrostEnabled();
    }

    static int floor() {
        return ground(FLOOR);
    }

    /** One of the glow's colours. Another one for the page still leaves its corners nearly black. */
    private static int ground(int color) {
        int own = Tint.own(Tone.GLOW);
        if (own == 0) return Tint.of(color);
        if (color == GLOW[0]) return own;
        return Shade.mixed(own, 0xFF020304, color == FLOOR ? 0.75f : 0.45f);
    }

    /** Take on the theme's colour. The dust goes on from where it is. */
    static void repaint() {
        UNDER.setColor(floor());
        sSprite = null;
        for (Frost frost : SIZES) frost.light();
        for (Tile tile : TILES) tile.invalidateSelf();
        repane();
    }

    /**
     * A background with the frost: in place of a page's colour the glow and the dust, on a
     * sheet its colour with the dust, and on nothing ({@code TRANSPARENT}) only the dust.
     */
    static Drawable page(int color) {
        return tile(color, color == SHEET ? Tile.SHEETS : color == Color.TRANSPARENT ? Tile.DUST : Tile.PAGE);
    }

    private static Tile tile(int color, int kind) {
        Tile tile = new Tile(color, kind);
        TILES.add(tile);
        return tile;
    }

    /** A switch for it or for what is see-through changed. */
    static void refresh() {
        for (Tile tile : TILES) tile.invalidateSelf();
        repane();
        for (View window : new ArrayList<>(WINDOWS.keySet())) onLayout(window);
        wake();
    }

    /**
     * The colour one of Instagram's Compose screens is about to paint behind something, as
     * Compose packs one: ARGB in the upper half. The page's own colour is left out there: the
     * view the screen is in has it too, and that one is a tile. Its greys follow the palette.
     */
    public static long pageColor(long color) {
        if (isPage(color)) return 0L;
        return (color & 0xFFFFFFFFL) == 0L ? (long) Glass.grey((int) (color >> 32)) << 32 : color;
    }

    /** The colour of a circle Compose is about to draw, as the tail of a note's bubble: it follows that. */
    public static long circleColor(long color) {
        return (color & 0xFFFFFFFFL) == 0L ? (long) Glass.grey((int) (color >> 32)) << 32 : color;
    }

    /** The colour of a note's bubble where Compose draws it. Its tail and what lies on it take the same. */
    public static long noteColor(long color) {
        return (color & 0xFFFFFFFFL) == 0L ? (long) Glass.bubble((int) (color >> 32)) << 32 : color;
    }

    static boolean isPage(long color) {
        return (color & 0xFFFFFFFFL) == 0L && (int) (color >> 32) == PAGE;
    }

    // --- Looking after windows --------------------------------------------------------------

    /** Lay the frost behind everything in an activity, now and whenever its views change. */
    static void install(Activity activity) {
        try {
            install(activity.getWindow().getDecorView());
        } catch (Throwable ignored) {
            // the activity keeps Instagram's own background
        }
    }

    private static void install(final View window) {
        try {
            if (WINDOWS.containsKey(window)) return;
            WINDOWS.put(window, new Front());
            ViewTreeObserver observer = window.getViewTreeObserver();
            observer.addOnGlobalLayoutListener(() -> onLayout(window));
            // Rows a list scrolls in are no change of layout. This comes before they are drawn.
            observer.addOnScrollChangedListener(() -> onScroll(window));
            observer.addOnPreDrawListener(() -> {
                follow(window);
                return true;
            });
            // A dialog or a menu is a window of its own, and takes the focus as it opens.
            observer.addOnWindowFocusChangeListener(focused -> {
                if (!focused && Build.VERSION.SDK_INT >= 29) {
                    new Handler(Looper.getMainLooper()).post(Frost::installOthers);
                }
            });
            onLayout(window);
        } catch (Throwable ignored) {
            // the window keeps Instagram's own background
        }
    }

    @TargetApi(29)
    private static void installOthers() {
        for (final View window : WindowInspector.getGlobalWindowViews()) {
            if (WINDOWS.containsKey(window)) continue;
            android.util.DisplayMetrics screen = window.getResources().getDisplayMetrics();
            if (window.getWidth() >= screen.widthPixels * 0.9f && window.getHeight() >= screen.heightPixels * 0.5f) {
                install(window);
                continue;
            }
            // Too small for a page: a menu, or a message with a picture at most.
            Front small = new Front();
            small.isSmall = true;
            WINDOWS.put(window, small);
            window.getViewTreeObserver().addOnGlobalLayoutListener(() -> onSmallLayout(window));
            onSmallLayout(window);
        }
    }

    private static void onSmallLayout(View window) {
        try {
            lay(window, window.getWidth(), OVER);
        } catch (Throwable ignored) {
            // it keeps Instagram's own look
        }
    }

    private static void onLayout(View window) {
        try {
            lay(window, window.getWidth(), isOverPage(window) ? OVER : PAGES);
            dustChat(window);
            dustSheet(window);
            findFront(window);
            wake();
        } catch (Throwable ignored) {
            // what was laid so far stays
        }
    }

    private static void onScroll(View window) {
        try {
            lay(window, window.getWidth(), isOverPage(window) ? OVER : PAGES);
            findFront(window);
        } catch (Throwable ignored) {
            // the rows get theirs with the next layout pass
        }
    }

    /** Where a view is: on a page, on what lies over one, or in a window that lies there. */
    private static final int PAGES = 0, OVER = 1, INSIDE = 2;

    /** Give every view with the page's colour behind it a tile instead. */
    private static void lay(View view, int width, int where) {
        Drawable background = view.getBackground();
        if (background != null) {
            // A narrow part in a sheet's colour is a button or a card, not the sheet.
            boolean wide = view.getWidth() >= width * 0.9f;
            if (where != PAGES && isWindow(view, background, wide, where)) {
                where = INSIDE;
            } else if (!(background instanceof Tile)) {
                Drawable frosted = frosted(background, view, wide, where);
                if (frosted != background) view.setBackground(frosted);
            }
        }
        if (view instanceof ImageView) FrostArt.look((ImageView) view);
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.GONE) lay(child, width, where);
            // Instagram darkens the page with this one: what comes after it lies over that.
            if (where == PAGES && child.getId() == sDimmer && sDimmer != 0) where = OVER;
        }
    }

    // --- Windows over a page -------------------------------------------------------------------

    /** The colour behind Instagram's sheets, and on them, made into a window's ({@link Glass#pane}). */
    private static final Map<GradientDrawable, Integer> PANES = new WeakHashMap<>(), PAINTED = new WeakHashMap<>();
    /** The filter each shape was painted with to find its colour. */
    private static final Map<GradientDrawable, ColorFilter> FILTERS = new WeakHashMap<>();
    private static ColorFilter sPane;
    private static int sPaneColor, sDimmer;

    /** Whether all of this window lies over a page, as a dialog or a menu does. */
    private static boolean isOverPage(View window) {
        if (sDimmer == 0) sDimmer = Hiders.resolveId(window.getContext(), "background_dimmer");
        if (!(window.getLayoutParams() instanceof WindowManager.LayoutParams)) return false;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) window.getLayoutParams();
        if (lp.type == WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return false;
        // One that fills the screen and does not darken what is behind it is a page.
        return lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT
                || (lp.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0;
    }

    /**
     * Have the background of a sheet, a dialog or a menu see-through and in the page's colour.
     * What is painted once more within it only lets it show, unless that hides something under
     * it, as a row at the end of a list does.
     */
    private static boolean isWindow(View view, Drawable background, boolean wide, int where) {
        if (background instanceof Tile) {
            Tile tile = (Tile) background;
            // A list under it may have been empty until now.
            if (tile.kind != Tile.PAGE) tile.judge(view, where == INSIDE);
            return tile.kind != Tile.PAGE;
        }
        if (background.getClass() == GradientDrawable.class) {
            GradientDrawable shape = (GradientDrawable) background;
            Integer before = PANES.get(shape);
            boolean ours = before != null && shape.getColorFilter() == sPane;
            if (ours && before == colorOf(shape)) return true;
            // Instagram gave it another colour since, as over a reel: it may be one of these again.
            if (ours) shape.setColorFilter(null);
            if (before == null && where == INSIDE || !isSheet(shape)) {
                PANES.remove(shape);
                return false;
            }
            shape.mutate();
            PANES.put(shape, colorOf(shape));
            shape.setColorFilter(pane());
            return true;
        }
        if (!wide || background.getClass() != ColorDrawable.class || ((ColorDrawable) background).getColor() != SHEET) return false;
        view.setBackground(sheet(SHEET, view, where));
        return true;
    }

    /** What a wide part in a sheet's colour gets, or in the page's over that. */
    private static Drawable sheet(int color, View view, int where) {
        if (where == PAGES) return page(color);
        Tile tile = tile(color, Tile.WINDOW);
        tile.judge(view, where == INSIDE);
        return tile;
    }

    private static boolean isSheet(GradientDrawable shape) {
        int color = colorOf(shape);
        if (color != 0 && shape.getColorFilter() == null) return color == PAGE || isNear(color, SHEET);
        // One that runs from a colour to another, or has a filter over it: only painting it tells.
        Integer painted = PAINTED.get(shape);
        if (painted == null || shape.getColorFilter() != FILTERS.get(shape)) {
            Rect bounds = new Rect(shape.getBounds());
            sample(shape);
            restore(shape, bounds);
            PAINTED.put(shape, painted = sSample.getPixel(SAMPLE / 2, SAMPLE / 2));
            FILTERS.put(shape, shape.getColorFilter());
        }
        return painted == PAGE || isNear(painted, SHEET);
    }

    /** What makes a sheet's shape a window's. A filter, since Instagram's own would win over a tint. */
    private static ColorFilter pane() {
        int color = Glass.pane(Tone.SHEET);
        if (sPane == null || color != sPaneColor) sPane = new PorterDuffColorFilter(sPaneColor = color, PorterDuff.Mode.SRC_IN);
        return sPane;
    }

    private static void repane() {
        ColorFilter before = sPane, now = pane();
        for (GradientDrawable shape : PANES.keySet()) if (shape.getColorFilter() == before) shape.setColorFilter(now);
    }

    /** The one colour a shape was given, or 0. */
    private static int colorOf(GradientDrawable shape) {
        return shape.getColor() == null ? 0 : shape.getColor().getDefaultColor();
    }

    /** Whether it is that colour or one next to it: Instagram has more than one for its sheets. */
    private static boolean isNear(int color, int other) {
        return Color.alpha(color) == 255 && Math.abs(Color.red(color) - Color.red(other)) <= 4
                && Math.abs(Color.green(color) - Color.green(other)) <= 4 && Math.abs(Color.blue(color) - Color.blue(other)) <= 4;
    }

    /** Whether something of the same sheet or dialog is drawn before this view, and where it is. */
    private static boolean isCovering(View view) {
        view.getLocationInWindow(AT);
        int left = AT[0], top = AT[1], right = left + view.getWidth(), bottom = top + view.getHeight();
        for (View at = view; at.getParent() instanceof ViewGroup; at = (View) at.getParent()) {
            ViewGroup group = (ViewGroup) at.getParent();
            // The page is before this one, and may be seen.
            View dimmer = sDimmer == 0 ? null : childWithId(group, sDimmer);
            int own = group.indexOfChild(at);
            for (int i = dimmer == null ? 0 : group.indexOfChild(dimmer) + 1; i < group.getChildCount(); i++) {
                View other = group.getChildAt(i);
                // One that is raised higher is drawn later, wherever it is among them.
                boolean before = other.getZ() == at.getZ() ? i < own : other.getZ() < at.getZ();
                if (!before || other.getVisibility() != View.VISIBLE) continue;
                other.getLocationInWindow(AT);
                if (AT[0] < right && AT[0] + other.getWidth() > left && AT[1] < bottom && AT[1] + other.getHeight() > top) return true;
            }
            if (dimmer != null || group.getBackground() instanceof Tile && ((Tile) group.getBackground()).kind == Tile.WINDOW
                    || group.getBackground() instanceof GradientDrawable && PANES.containsKey(group.getBackground())) return false;
        }
        return false;
    }

    private static View childWithId(ViewGroup group, int id) {
        for (int i = 0; i < group.getChildCount(); i++) if (group.getChildAt(i).getId() == id) return group.getChildAt(i);
        return null;
    }

    // --- Pages -------------------------------------------------------------------------------

    /**
     * A background with a tile wherever it has the page's plain colour: all of it, or the part
     * for a row that is not pressed. The same one if there is nothing to change.
     */
    private static Drawable frosted(Drawable background, View view, boolean wide, int where) {
        if (background.getClass() == ColorDrawable.class) return frosted(background, ((ColorDrawable) background).getColor(), view, wide, where);
        if (background.getClass() == StateListDrawable.class && Build.VERSION.SDK_INT >= 29) {
            StateListDrawable states = (StateListDrawable) background;
            boolean changes = false;
            Drawable[] parts = new Drawable[states.getStateCount()];
            for (int i = 0; i < parts.length; i++) {
                Drawable part = states.getStateDrawable(i);
                parts[i] = part == null ? null : frosted(part, view, wide, where);
                changes |= parts[i] != part;
            }
            if (!changes) return background;
            // The parts of one cannot be exchanged.
            StateListDrawable copy = new StateListDrawable();
            for (int i = 0; i < parts.length; i++) copy.addState(states.getStateSet(i), parts[i]);
            return copy;
        }
        if (background instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) background;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                Drawable layer = layers.getDrawable(i);
                Drawable part = layer == null ? null : frosted(layer, view, wide, where);
                if (part != layer) layers.setDrawable(i, part);
            }
            return background;
        }
        // Shapes, and drawings of Instagram's own class, as behind its app bars.
        if (background.getClass() == GradientDrawable.class
                || wide && !background.getClass().getName().startsWith("android.")) {
            return frosted(background, plainColor(background), view, wide, where);
        }
        return background;
    }

    private static Drawable frosted(Drawable background, int color, View view, boolean wide, int where) {
        if (wide && (color == SHEET || color == PAGE && where != PAGES)) return sheet(color, view, where);
        return color == PAGE ? page(color) : background;
    }

    /**
     * The one colour a drawing comes down to, without round corners or a line around it, if it
     * is one of the two wanted here, or 0: found by drawing it very small, once.
     */
    private static int plainColor(Drawable drawable) {
        if (drawable instanceof Tile || NOT_PLAIN.contains(drawable)) return 0;
        Rect bounds = new Rect(drawable.getBounds());
        try {
            int color = sampleColor(drawable);
            if (color == 0) NOT_PLAIN.add(drawable);
            return color;
        } catch (RuntimeException e) {
            // Not something that can be drawn just like that.
            NOT_PLAIN.add(drawable);
            return 0;
        } finally {
            restore(drawable, bounds);
        }
    }

    /** As big as it was. A view cut to its background's shape has taken on the small one's meanwhile. */
    private static void restore(Drawable drawable, Rect bounds) {
        drawable.setBounds(bounds);
        drawable.invalidateSelf();
    }

    private static void sample(Drawable drawable) {
        if (sSample == null) sSample = Bitmap.createBitmap(SAMPLE, SAMPLE, Bitmap.Config.ARGB_8888);
        sSample.eraseColor(0);
        drawable.setBounds(0, 0, SAMPLE, SAMPLE);
        drawable.draw(new Canvas(sSample));
    }

    private static int sampleColor(Drawable drawable) {
        sample(drawable);
        int[] pixels = new int[SAMPLE * SAMPLE];
        sSample.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE);
        if (pixels[0] != PAGE && pixels[0] != SHEET) return 0;
        for (int pixel : pixels) {
            if (pixel != pixels[0]) return 0;
        }
        return pixels[0];
    }

    /**
     * A chat with a theme has a picture or a gradient of its own behind the messages. The dust
     * goes over that, still under the messages; a chat without one is on a tile like any page.
     */
    private static void dustChat(View window) {
        int id = Hiders.resolveId(window.getContext(), "thread_background_view_container");
        View behind = id == 0 ? null : window.findViewById(id);
        if (behind == null) return;
        id = Hiders.resolveId(window.getContext(), "thread_background_view");
        View picture = behind.findViewById(id);
        boolean themed = picture instanceof ImageView && picture.getVisibility() == View.VISIBLE
                && ((ImageView) picture).getDrawable() != null || !isTiled(behind.getBackground());
        boolean dusted = behind.getForeground() instanceof Tile;
        if (themed == dusted) return;
        behind.setForeground(themed ? page(Color.TRANSPARENT) : null);
    }

    private static boolean isTiled(Drawable background) {
        if (!(background instanceof LayerDrawable)) return background instanceof Tile;
        int layers = ((LayerDrawable) background).getNumberOfLayers();
        return layers > 0 && isTiled(((LayerDrawable) background).getDrawable(layers - 1));
    }

    /** A sheet with round corners keeps its background; the dust goes behind its parts. */
    private static void dustSheet(View window) {
        int id = Hiders.resolveId(window.getContext(), "bottom_sheet_container_view");
        View sheet = id == 0 ? null : window.findViewById(id);
        if (!(sheet instanceof ViewGroup) || !sheet.isShown()) return;
        for (int i = 0; i < ((ViewGroup) sheet).getChildCount(); i++) {
            View part = ((ViewGroup) sheet).getChildAt(i);
            if (part.getBackground() == null && part.getVisibility() == View.VISIBLE) {
                part.setBackground(page(Color.TRANSPARENT));
            }
        }
    }

    private static final int SAMPLE = 16;
    private static final Set<Drawable> NOT_PLAIN = Collections.newSetFromMap(new WeakHashMap<>());
    private static Bitmap sSample;

    // --- What is in front -------------------------------------------------------------------------

    /** The view filling a window in front of everything else, whose background hides the rest. */
    private static final class Front {
        WeakReference<View> view = new WeakReference<>(null);
        int top, height;
        /** Whether that is a video, or a plain colour that is not the page's. */
        boolean isOther;
        /** A window too small for a page, and for frost of its own. */
        boolean isSmall;

        /** Whether it still hides everything behind it, as it does not while a page slides or fades. */
        boolean holds() {
            View front = view.get();
            if (front == null || !front.isShown() || front.getHeight() != height) return false;
            front.getLocationInWindow(AT);
            return AT[0] == 0 && AT[1] == top && isOpaque(front);
        }
    }

    private static boolean isOpaque(View view) {
        for (Object at = view; at instanceof View; at = ((View) at).getParent()) {
            if (((View) at).getAlpha() < 1f) return false;
        }
        return true;
    }

    /**
     * Tiles behind the front view need no frost, only a plain colour: Instagram keeps whole pages,
     * and a few layers of each, under the one that shows, and painting the frost on all of them
     * would cost several times as much.
     */
    private static void findFront(View window) {
        Front front = WINDOWS.get(window);
        if (front == null) return;
        View view = frontOf(window, window);
        front.view = new WeakReference<>(view);
        front.isOther = view != null && !isTiled(view.getBackground());
        if (view != null) {
            view.getLocationInWindow(AT);
            front.top = AT[1];
            front.height = view.getHeight();
        }
        Set<View> behind = Collections.newSetFromMap(new IdentityHashMap<>());
        if (view != null) collectBehind(window, view, behind);
        for (Tile tile : TILES) {
            View owner = tile.view();
            if (owner == null || owner.getRootView() != window) continue;
            // What reaches out over or under the front view, as the status bar does, is seen there.
            boolean covered = behind.contains(owner) && owner.getForeground() != tile;
            tile.cover(covered, covered && isWithin(owner, front), front.top, front.height);
        }
    }

    private static View frontOf(View view, View window) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() < 1f
                || view.getWidth() < window.getWidth() || view.getHeight() < window.getHeight() * 0.8f) {
            return null;
        }
        view.getLocationInWindow(AT);
        if (AT[0] != 0) return null;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View front = frontOf(group.getChildAt(i), window);
                if (front != null) return front;
            }
        }
        if (view instanceof SurfaceView || view instanceof TextureView) {
            // A video of the feed can be this tall as well, and is on its way through the page.
            view.getLocationInWindow(AT);
            int shown = Math.min(window.getHeight(), AT[1] + view.getHeight()) - Math.max(0, AT[1]);
            return shown >= window.getHeight() * 0.8f ? view : null;
        }
        Drawable background = view.getBackground();
        if (background instanceof Tile) return ((Tile) background).isSolid() ? view : null;
        return background instanceof ColorDrawable && ((ColorDrawable) background).getAlpha() == 255 ? view : null;
    }

    /** Everything drawn before {@code front}, in the order Android draws; true once it is met. */
    private static boolean collectBehind(View view, View front, Set<View> behind) {
        if (view == front) return true;
        behind.add(view);
        if (!(view instanceof ViewGroup)) return false;
        for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            if (collectBehind(((ViewGroup) view).getChildAt(i), front, behind)) return true;
        }
        return false;
    }

    private static boolean isWithin(View view, Front front) {
        view.getLocationInWindow(AT);
        return AT[1] >= front.top && AT[1] + view.getHeight() <= front.top + front.height;
    }

    /** Keep the frost in place in the window under views that moved since they were drawn. */
    private static void follow(View window) {
        Front front = WINDOWS.get(window);
        if (front != null && front.view.get() != null && !front.holds()) findFront(window);
        for (Tile tile : TILES) {
            View view = tile.view();
            if (view == null || view.getRootView() != window || !tile.moved(view)) continue;
            // A part of a sheet can slide over a list without a new layout.
            if (tile.kind > Tile.SHEETS) tile.judge(view, tile.inside);
            tile.invalidateSelf();
        }
        wake();
    }

    // --- Moving -------------------------------------------------------------------------------

    /** Phones set to show no animations, some of them also to save power, have it stand still. */
    private static boolean moves() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    /** Something on screen changed: move again if any of the frost can be seen. */
    static void wake() {
        if (sRunning) return;
        if (!isOn() || !moves()) {
            FrostArt.lookLater();
            return;
        }
        for (Tile tile : TILES) {
            if (tile.hidden || !isSeen(tile.view())) continue;
            sRunning = true;
            sLast = 0L;
            Choreographer.getInstance().postFrameCallback(FRAME);
            return;
        }
    }

    /** Whether frames are being drawn for it anyway. */
    static boolean isMoving() {
        return sRunning;
    }

    private static void onFrame(long now) {
        float elapsed = sLast == 0L ? 1000f / 60f : (now - sLast) / 1_000_000f;
        if (elapsed < MIN_FRAME_MS) {
            Choreographer.getInstance().postFrameCallback(FRAME);
            return;
        }
        boolean seen = false;
        if (isOn() && moves()) {
            for (Tile tile : TILES) {
                if (tile.hidden || !isSeen(tile.view())) continue;
                seen = true;
                tile.invalidateSelf();
            }
        }
        if (!seen) {
            sRunning = false;
            // Otherwise it goes on together with the frost, once that can be seen again.
            if (!isOn()) {
                CellarScene.onFrostRest();
            }
            return;
        }
        sLast = now;
        FrostArt.lookAgain();
        float step = FrostParticles.step(elapsed);
        for (Frost frost : SIZES) frost.particles.move(step);
        CellarScene.onFrostFrame();
        Choreographer.getInstance().postFrameCallback(FRAME);
    }

    private static boolean isSeen(View view) {
        if (view == null || !view.isAttachedToWindow() || view.getWindowVisibility() != View.VISIBLE) return false;
        Front front = WINDOWS.get(view.getRootView());
        return !(front != null && front.isOther) && view.isShown() && view.getGlobalVisibleRect(SEEN);
    }

    // --- Drawing ------------------------------------------------------------------------------

    /** The frost of a window of this size. */
    private static Frost of(View window) {
        int width = window.getWidth(), height = window.getHeight();
        for (Frost frost : SIZES) {
            if (frost.width == width && frost.height == height) return frost;
        }
        if (SIZES.size() == MAX_SIZES) SIZES.remove(0);
        Frost frost = new Frost(width, height, window.getResources().getDisplayMetrics().density);
        SIZES.add(frost);
        return frost;
    }

    /** Paint the piece of the window at this place, with that at the canvas's origin. */
    private void paint(Canvas canvas, int left, int top, Rect bounds, boolean behind) {
        if (sSprite == null) sSprite = sprite();
        canvas.save();
        canvas.clipRect(bounds);
        canvas.translate(-left, -top);
        float right = left + bounds.right, bottom = top + bounds.bottom;
        if (behind) canvas.drawRect(left + bounds.left, top + bounds.top, right, bottom, glow);
        FrostParticles p = particles;
        float strong = 255f * CellarArt.strong();
        int count = isOn() ? p.count : 0;
        for (int i = 0; i < count; i++) {
            float x = p.x[i] * density, y = p.y[i] * density, r = p.r[i] * density;
            float reach = r * BLUR_REACH;
            if (x + reach < left || x - reach > right || y + reach < top || y - reach > bottom) continue;
            BOX.set(x - reach, y - reach, x + reach, y + reach);
            DUST.setAlpha(Math.min(255, Math.round(strong * p.alpha(i))));
            canvas.drawBitmap(sSprite, null, BOX, DUST);
        }
        canvas.restore();
    }

    /**
     * A particle, drawn once: a disc with its light around it. Blurring live would cost far
     * more, and one picture for all lets the phone draw them in one go.
     */
    private static Bitmap sprite() {
        // A disc of radius 1 blurred by BLUR: a bell curve a little wider than the blur.
        double spread = 2 * (BLUR * BLUR + 0.25);
        double peak = 1 - Math.exp(-1 / (2.0 * BLUR * BLUR));
        int[] pixels = new int[SPRITE * SPRITE];
        int color = Tint.of(Tone.SPECKS, FrostParticles.COLOR) & 0x00FFFFFF;
        for (int row = 0; row < SPRITE; row++) {
            for (int column = 0; column < SPRITE; column++) {
                double dx = ((column + 0.5) / SPRITE * 2 - 1) * BLUR_REACH;
                double dy = ((row + 0.5) / SPRITE * 2 - 1) * BLUR_REACH;
                double away = dx * dx + dy * dy;
                double light = peak * Math.exp(-away / spread);
                // The disc's edge is one pixel of the picture soft.
                double disc = Math.max(0, Math.min(1, (1 - Math.sqrt(away)) * SPRITE / (2 * BLUR_REACH) + 0.5));
                int alpha = (int) Math.round(255 * (disc + (1 - disc) * light));
                pixels[row * SPRITE + column] = (alpha << 24) | color;
            }
        }
        return Bitmap.createBitmap(pixels, SPRITE, SPRITE, Bitmap.Config.ARGB_8888);
    }

    /**
     * A view's background showing its piece of the frost. It still is a plain colour to
     * Instagram, which may read it, or set another one on it: then it paints that.
     */
    private static final class Tile extends ColorDrawable {
        /** A page; a part of one in a sheet's colour; only the dust; a window; what hides something in one. */
        static final int PAGE = 0, SHEETS = 1, DUST = 2, WINDOW = 3, COVER = 4;

        private final int color;
        private int kind;
        private boolean inside;
        private int left, top;
        /** Whether something is in front of it, where, and whether that hides all of it. */
        private boolean covered, hidden;
        private int coverTop, coverHeight;

        Tile(int color, int kind) {
            super(color);
            this.color = color;
            this.kind = kind;
        }

        /** For {@link DebugBridge}. */
        @Override
        public String toString() {
            return "Tile kind " + kind;
        }

        /** What it is over a page: solid if it hides something, otherwise a window, or nothing within one. */
        void judge(View view, boolean inside) {
            if (color == Color.TRANSPARENT) return;
            this.inside = inside;
            int now = isCovering(view) ? COVER : inside ? DUST : WINDOW;
            if (now == kind) return;
            kind = now;
            invalidateSelf();
        }

        /** The view this is behind, itself or as a part of its background. */
        View view() {
            Callback owner = getCallback();
            while (owner instanceof Drawable) owner = ((Drawable) owner).getCallback();
            return owner instanceof View ? (View) owner : null;
        }

        boolean isSolid() {
            return Color.alpha(getColor()) == 255 && kind != DUST && kind != WINDOW;
        }

        /** Paint again if what is in front is not where it was. */
        void cover(boolean covered, boolean hidden, int top, int height) {
            if (!covered) top = height = 0;
            if (covered == this.covered && hidden == this.hidden && top == coverTop && height == coverHeight) return;
            this.covered = covered;
            this.hidden = hidden;
            coverTop = top;
            coverHeight = height;
            invalidateSelf();
        }

        boolean moved(View view) {
            view.getLocationInWindow(AT);
            return AT[0] != left || AT[1] != top;
        }

        @Override
        public void draw(Canvas canvas) {
            View view = view();
            View window = view == null ? null : view.getRootView();
            if (window == null || window.getWidth() == 0 || getColor() != color) {
                super.draw(canvas);
                return;
            }
            view.getLocationInWindow(AT);
            left = AT[0];
            top = AT[1];
            boolean page = kind == PAGE;
            if (kind == SHEETS) super.draw(canvas);
            else if (kind == WINDOW) fill(canvas, Glass.pane(Tone.SHEET));
            else if (kind == COVER) fill(canvas, Tint.window(Tone.SHEET));
            // Never nothing: a window is not wiped between two frames, so when what is in front
            // moves away before this is painted again, the last frame's text would stay there.
            else if (page && covered) canvas.drawRect(getBounds(), UNDER);
            Front front = WINDOWS.get(window);
            if (hidden || front != null && front.isSmall) return;
            canvas.save();
            if (covered) canvas.clipOutRect(-left, coverTop - top, window.getWidth(), coverTop + coverHeight - top);
            of(window).paint(canvas, left, top, getBounds(), page);
            canvas.restore();
        }

        private void fill(Canvas canvas, int with) {
            FILL.setColor(with);
            canvas.drawRect(getBounds(), FILL);
        }
    }
}
