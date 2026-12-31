package com.frostagram.extension;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The see-through surfaces over the frost: FrostAgram's own cards, and Instagram's bottom
 * bar and search bar in place of their solid grey, and the greys themselves.
 */
public final class Glass {

    /** How solid a window over a page is: what is behind it can still be made out. Instagram's lie over photos and texts. */
    private static final int PANE = 0xB8, SHEET_PANE = 0xCC;
    /** How dark the page gets behind the bottom bar's icons, from its top edge to the screen's. */
    private static final int[] BAR_ALPHA = {0x00, 0x99, 0xD9, 0xF2};
    private static final float[] BAR_AT = {0f, 0.32f, 0.68f, 1f};
    /** The search bar and the chosen icon of the bottom bar, one step up. */
    private static final int FIELD = 0x8C1C3036;
    private static final int SHEETS = 0x28;

    private static final Paint FADE = new Paint(Paint.DITHER_FLAG);
    private static int sFadeHeight, sFadeBase;
    private static boolean sGlass = true;
    private static final Set<Drawable> TINTED = Collections.newSetFromMap(new WeakHashMap<>());

    private Glass() {}

    /** The colour of a window ({@link Tint#window}), see-through unless that is switched off. */
    static int pane(Tone tone) {
        return Tint.window(tone) & 0xFFFFFF | (!Config.isGlassEnabled() ? 0xFF : tone == Tone.SHEET ? SHEET_PANE : PANE) << 24;
    }

    /** A card on a page, or over it. */
    static GradientDrawable panel(Context context, float radiusDp) {
        return Settings.roundedRect(pane(Tone.PANEL), radiusDp, context);
    }

    /**
     * Called as Instagram draws the pill behind its bottom bar. Instead of a pill the page
     * fades out under the icons, over the whole width, so that the bar has no edge at all and
     * the icons can still be read over a photo. False leaves it to Instagram.
     */
    public static boolean drawBar(Drawable bar, Canvas canvas, int color) {
        try {
            Rect bounds = bar.getBounds();
            // A bar that is see-through already is Instagram's doing, as over a reel.
            if (bounds.isEmpty() || Color.alpha(color) != 255 || !Config.isGlassEnabled()) return false;
            Drawable.Callback owner = bar.getCallback();
            while (owner instanceof Drawable) owner = ((Drawable) owner).getCallback();
            if (!(owner instanceof View)) return false;
            int width = ((View) owner).getWidth(), height = ((View) owner).getHeight();
            if (width == 0 || height == 0) return false;
            int base = !isDark(color) ? color : Frost.floor();
            if (sFadeHeight != height || sFadeBase != base) {
                int[] colors = new int[BAR_ALPHA.length];
                for (int i = 0; i < colors.length; i++) colors[i] = base & 0x00FFFFFF | BAR_ALPHA[i] << 24;
                FADE.setShader(new LinearGradient(0f, 0f, 0f, height, colors, BAR_AT, Shader.TileMode.CLAMP));
                sFadeHeight = height;
                sFadeBase = base;
            }
            canvas.drawRect(0f, 0f, width, height, FADE);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** The search bar's colour as Compose packs one: ARGB in the upper half. */
    public static long fieldColor(long color) {
        try {
            int argb = (int) (color >> 32);
            if ((color & 0xFFFFFFFFL) != 0L || Color.alpha(argb) != 255 || !isDark(argb)
                    || !Config.isGlassEnabled()) return color;
            return (long) Tint.themed(Tone.TAB, FIELD) << 32;
        } catch (Throwable ignored) {
            return color;
        }
    }

    /** The pill behind the bottom bar's chosen icon, see-through as well, or as it was. */
    static void highlight(ViewGroup bar, boolean dark) {
        if (bar == null) return;
        boolean glass = dark && Config.isGlassEnabled();
        // The bar keeps what it drew until something about it changes: the switch does not.
        if (sGlass != glass) bar.invalidate();
        sGlass = glass;
        for (int i = 0; i < bar.getChildCount(); i++) {
            // Only the chosen state has a colour; the others stay empty under a tint.
            Drawable background = bar.getChildAt(i).getBackground();
            if (!(background instanceof StateListDrawable) || TINTED.contains(background) == glass) continue;
            background.setTintList(glass ? ColorStateList.valueOf(Tint.themed(Tone.TAB, FIELD)) : null);
            if (glass) TINTED.add(background);
            else TINTED.remove(background);
        }
    }

    /**
     * One of Instagram's dark greys, for buttons, fields and sheets, turned as far towards the
     * frost as it can be without getting lighter or darker, and then as {@link Tint} has it. Any
     * other colour stays. The patches do the same to Instagram's palette (FrostPalette.grey):
     * change both together.
     */
    static int grey(int argb) {
        int red = Color.red(argb), green = Color.green(argb), blue = Color.blue(argb);
        int most = Math.max(red, Math.max(green, blue)), least = Math.min(red, Math.min(green, blue));
        if (Color.alpha(argb) != 255 || most < 0x19 || most > 0x48 || most - least > 0x12 || Tint.isPicked(argb)) return argb;
        // The darkest are what sheets and cards are made of, the others lie on them.
        return Tint.themed(most <= SHEETS ? Tone.SHEET : Tone.FIELD,
                0xFF000000 | Math.round(red * 0.68f) << 16 | Math.round(green * 1.02f) << 8 | Math.round(blue * 1.08f));
    }

    /** The colour of a note's bubble instead of the dark theme's grey for it. */
    public static int bubble(int argb) {
        try {
            return Color.alpha(argb) == 255 && isDark(argb) ? Tint.bubble() : argb;
        } catch (Throwable ignored) {
            return argb;
        }
    }

    static boolean isDark(int color) {
        // One picked for sheets or fields can be lighter than Instagram's, but only exists in the dark theme.
        return Tint.isPicked(color) || Color.red(color) < 0x60 && Color.green(color) < 0x60 && Color.blue(color) < 0x60;
    }

    // --- The + on your own story ----------------------------------------------------------

    /** The badge in the theme's colour and without the ring in the page's, or as Instagram has it on a light page. */
    static void badge(ImageView badge, boolean dark) {
        Drawable drawable = badge.getDrawable();
        if (!dark && drawable instanceof Plus) badge.setImageDrawable(((Plus) drawable).whole());
        if (!dark || drawable == null) return;
        if (!(drawable instanceof Plus)) badge.setImageDrawable(drawable = new Plus(drawable));
        ((Plus) drawable).show(Tint.of(Shade.CYAN));
    }

    /** Instagram's black + on white, without its outer ring, in another colour. */
    private static final class Plus extends Drawable {
        /** How much of the radius the badge itself takes; the rest is the ring. */
        private static final float KEEP = 0.83f;
        private final Drawable whole;
        private final Path path = new Path();
        private int color;

        Plus(Drawable whole) {
            this.whole = whole.mutate();
        }

        Drawable whole() {
            whole.setColorFilter(null);
            return whole;
        }

        /** White becomes this, and black stays, or turns white where it could not be seen. */
        void show(int next) {
            if (next == color) return;
            color = next;
            int plus = Shade.isDark(next) ? 0xFF : 0;
            float[] matrix = new float[20];
            for (int i = 0; i < 3; i++) {
                matrix[5 * i] = ((next >> 16 - 8 * i & 0xFF) - plus) / 255f;
                matrix[5 * i + 4] = plus;
            }
            matrix[18] = 1f;
            whole.setColorFilter(new ColorMatrixColorFilter(matrix));
            invalidateSelf();
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            whole.setBounds(bounds);
            path.reset();
            path.addCircle(bounds.exactCenterX(), bounds.exactCenterY(),
                    Math.min(bounds.width(), bounds.height()) / 2f * KEEP, Path.Direction.CW);
        }

        @Override
        public void draw(Canvas canvas) {
            canvas.save();
            canvas.clipPath(path);
            whole.draw(canvas);
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return whole.getIntrinsicWidth(); }
        @Override public int getIntrinsicHeight() { return whole.getIntrinsicHeight(); }
        @Override public void setAlpha(int alpha) { whole.setAlpha(alpha); }
        /** It has one already. */
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
