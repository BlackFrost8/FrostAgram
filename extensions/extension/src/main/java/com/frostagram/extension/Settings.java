package com.frostagram.extension;

import android.app.Activity;
import android.app.Dialog;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * FrostAgram settings, shown as a full-screen page when the Home tab (or, with
 * Home hidden, the first tab on the bar) is long-pressed. Built entirely in code
 * (no bundled resources) and persisted through {@link Config}.
 *
 * <h3>The look: a cold cellar</h3>
 * Black, with one accent: cyan, or the colour picked under Theme ({@link Tint}).
 * This class also owns the palette, type and shape helpers the other FrostAgram
 * surfaces ({@link UpdateChecker}, {@link Onboarding}) draw with, so the design
 * only lives in one place.
 *
 * <h3>Fitting any screen</h3>
 * Instagram targets a recent SDK, so its windows are edge-to-edge: system bars
 * and display cutouts overlap the dialog and nothing is inset for us. Every
 * FrostAgram window therefore goes through {@link #applyWindowInsets} and pads
 * itself — otherwise the action buttons sit under a three-button navigation bar
 * and the scroll area runs off the bottom of the screen. Content that can grow
 * (the settings list, a release-notes block) lives in a scroller bounded by what
 * is actually on screen, so a short screen or landscape shrinks it instead of
 * pushing the buttons away.
 */
public final class Settings {

    // --- Colour: black, with a single accent -----------------------------------

    /** Page background. */
    public static final int SURFACE = 0xFF000000;

    // The rest is written down in cyan and goes by Tint, which turns it into the theme's colour.
    // So these change: read them where something is drawn, and keep no copy.

    /** Cards, list rows. */
    public static int SURFACE_CONTAINER;
    /** One step up: tonal buttons, the raised confirm card. */
    public static int SURFACE_CONTAINER_HIGH;
    public static int ON_SURFACE;
    public static int ON_SURFACE_VARIANT;
    public static int OUTLINE;
    public static int OUTLINE_VARIANT;
    /** The accent, and the only hue in the scheme. */
    public static int PRIMARY;
    /** The same for the names of pages and sections, and for what is lit on the wall. */
    static int TITLE, LAMP;
    public static int ON_PRIMARY;
    /**
     * Destructive actions. A one-accent scheme has no red to lean on, so they
     * carry the same accent and are distinguished by their wording instead.
     */
    public static int ERROR;
    public static int ON_ERROR;
    public static int DIVIDER;
    public static int RIPPLE;
    /** A lamp or an icon that is off. */
    static int UNLIT;

    static {
        repaint();
    }

    /** Take on the theme's colour. */
    static void repaint() {
        SURFACE_CONTAINER = Tint.window(Tone.PANEL);
        SURFACE_CONTAINER_HIGH = Tint.of(Tone.PANEL, 0xFF15252A);
        ON_SURFACE = Tint.of(Tone.WORDS, 0xFFF0FAFC);
        ON_SURFACE_VARIANT = Tint.of(Tone.SMALL, 0xFF9CB3B9);
        OUTLINE = Tint.of(0xFF5E7A82);
        OUTLINE_VARIANT = Tint.of(0xFF23383E);
        PRIMARY = Tint.of(Tone.ACCENT, Shade.CYAN);
        TITLE = Tint.of(Tone.TITLE, Shade.CYAN);
        LAMP = Tint.of(Tone.LAMP, Shade.CYAN);
        ON_PRIMARY = Shade.isDark(PRIMARY) ? ON_SURFACE : Tint.of(0xFF00171C);
        ERROR = PRIMARY;
        ON_ERROR = ON_PRIMARY;
        DIVIDER = Tint.of(0xFF182A2F);
        RIPPLE = Tint.of(0x2600FFFF);
        UNLIT = Tint.of(0xFF6F8990);
    }

    // --- Shape ----------------------------------------------------------------

    /** Corners of a card. */
    static final float CORNER_CARD = 20f;
    /** Corners of a button, and of the light under a pressed row. */
    static final float CORNER_BUTTON = 12f;
    /** Between the edge of the screen and a row, and between that and its words. */
    private static final int SIDE_DP = 12, ROW_DP = 12;

    private Settings() {}

    /**
     * Install the FrostAgram entry points off the bottom tab bar: the settings
     * button of the profile header, the long-press settings gesture, the UI
     * hiders, and the launch update check. The tab bar is
     * just a stable handle into the window's view tree.
     */
    public static void installHomeTabWatcher(ViewGroup tabBar) {
        if (tabBar == null) return;
        Activities.track(tabBar.getContext());
        Grayscale.install(tabBar.getContext());
        Hiders.installCommentButtonHider();
        TimerPill.install(tabBar.getContext());
        tabBar.getViewTreeObserver().addOnGlobalLayoutListener(new HomeTabWatcher(tabBar));
        ProfileSettingsButton.install(tabBar);
        Hiders.installAll(tabBar);
        Context activity = getActivityContext(tabBar);
        // The card presenting Cold Cellar mode comes first; "What's new" waits until
        // it is dismissed.
        QuoicouviewIntro.maybeShow(activity, () -> UpdateChecker.checkWhatsNew(activity));
        UpdateChecker.check(activity);
    }

    /**
     * The live Activity hosting {@code view}, found by window token when the view's
     * own context is not it (pre-inflated layouts, a view kept across an Activity
     * re-creation). Falls back to the view's context when no Activity is alive.
     */
    public static Context getActivityContext(View view) {
        if (view == null) return null;
        Activity activity = Activities.forView(view);
        return activity != null ? activity : view.getContext();
    }

    /** How far the settings page rises while it opens. */
    private static final int OPEN_RISE_DP = 32;
    /** Length of the settings page's opening animation. */
    private static final long OPEN_DURATION_MS = 280L;

    /** The settings window currently up, so a second tap does not stack another. */
    private static WeakReference<SettingsDialog> openDialog = new WeakReference<>(null);
    /** Set while an opening waits for its Activity's window. */
    private static boolean opening;
    /** How many frames an opening may wait for the Activity's window. */
    private static final int OPEN_ATTEMPTS = 20;

    public static void show(Context context) {
        if (context == null || opening) return;
        SettingsDialog current = openDialog.get();
        if (Activities.isUp(current)) return;
        show(context, 0);
    }

    /** Open the settings with the page about focus in front. */
    static void showFocus(Context context) {
        SettingsDialog current = openDialog.get();
        if (opening || Activities.isUp(current)) return;
        startAt = pages -> FocusSettings.open(pages, 1);
        show(context);
    }

    /** What the settings open with instead of the overview, once. */
    private static Consumer<Pages> startAt;

    /**
     * Open the settings over a live Activity. A dialog needs that Activity's
     * window token, which is missing while the Activity is being (re)created, so
     * the opening waits a few frames for it instead of failing.
     */
    private static void show(Context context, int attempt) {
        Activity activity = Activities.forContext(context);
        if (activity == null) {
            opening = false;
            unavailable(context, null);
            return;
        }
        if (!Activities.hasWindow(activity)) {
            if (attempt >= OPEN_ATTEMPTS) {
                opening = false;
                unavailable(activity, null);
                return;
            }
            opening = true;
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(() -> show(context, attempt + 1), 50L);
            return;
        }
        opening = false;
        SettingsDialog dialog = null;
        try {
            dialog = new SettingsDialog(activity);
            dialog.setOwnerActivity(activity);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            View content = buildContent(activity, dialog);
            dialog.page = content;
            dialog.setContentView(content);

            // Opening animation: the page rises and fades in over Instagram. The window
            // itself stays transparent (the page paints its own background), so what is
            // behind shows through until the page has settled.
            content.setAlpha(0f);
            content.setTranslationY(dp(activity, OPEN_RISE_DP));
            dialog.setOnShowListener(d -> content.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(OPEN_DURATION_MS)
                    .setInterpolator(new DecelerateInterpolator(2f))
                    .start());

            // Intercept Back (incl. predictive-back gesture) to restart on change.
            dialog.setOnCancelListener(d -> {
                if (Config.isRestartPending()) {
                    CacheCleaner.clearAndRestart(activity);
                }
            });

            styleWindow(dialog, Color.TRANSPARENT, 0f);
            dialog.show();
            openDialog = new WeakReference<>(dialog);
        } catch (Throwable t) {
            if (dialog != null) {
                try { dialog.dismiss(); } catch (Throwable ignored) { /* never shown */ }
            }
            unavailable(activity, t);
        }
    }

    private static void unavailable(Context context, Throwable cause) {
        startAt = null;
        android.util.Log.w("FrostAgram", "settings could not open", cause);
        Context target = context != null ? context : Config.getAppContext();
        if (target != null) {
            Toast.makeText(target.getApplicationContext(), "FrostAgram settings unavailable here",
                    Toast.LENGTH_LONG).show();
        }
    }

    // --- Window plumbing ------------------------------------------------------

    /** How much darker the page gets behind a question: its card is see-through, and has to be read. */
    static final float QUESTION_DIM = 0.76f;

    /**
     * Make a dialog window fill the screen edge to edge with light system-bar
     * icons, so the content underneath can pad itself against the bars and the
     * cutout. Every FrostAgram dialog goes through here.
     *
     * @param background window background colour, or 0 for a transparent scrim
     * @param dim        how much to darken what is behind (0 for the full-screen page)
     */
    public static void styleWindow(Dialog dialog, int background, float dim) {
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(background));
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.setDimAmount(dim);
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);

        // Draw behind the bars and let the content pad itself. Without this the
        // window may not receive insets at all, and the padding below would be
        // computed from zeros.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
        window.getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        // Deprecated (and ignored) from API 35, but still what tints the bars on
        // everything older.
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);

        // The surface underneath is dark, so the bar icons must be light — the
        // host activity may have asked for the opposite.
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                    & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    /** Receives the space taken by system bars and display cutouts, in pixels. */
    public interface InsetTarget {
        void onInsets(int left, int top, int right, int bottom);
    }

    /**
     * Report the window's system-bar + cutout insets to {@code target}, now and on
     * every change (rotation, switching to three-button navigation, a foldable
     * unfolding).
     */
    public static void applyWindowInsets(View view, InsetTarget target) {
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            target.onInsets(left, top, right, bottom);
            return insets;
        });
        view.requestApplyInsets();
    }

    /**
     * Widest a column of text and controls is allowed to get. Past this a tablet,
     * an unfolded foldable or a landscape phone gives rows so wide the label and
     * its switch end up at opposite edges of the screen.
     */
    private static final int CONTENT_MAX_WIDTH_DP = 620;

    /**
     * Pad a full-screen root against the system bars and the cutout, and keep its
     * content centred within {@code maxWidthDp}.
     *
     * The width part has to run on every layout pass rather than only when the
     * insets change: {@code requestApplyInsets()} is asynchronous, so the first
     * layout happens with no insets at all, and a root that only listened for
     * insets would keep whatever it measured then.
     */
    public static void applyPageInsets(final View root, final int sideDp, final int verticalDp,
                                       final int maxWidthDp) {
        final Context context = root.getContext();
        final int[] insets = new int[4];
        Runnable apply = () -> {
            int usable = root.getWidth() - insets[0] - insets[2];
            int extra = Math.max(0, usable - dp(context, maxWidthDp)) / 2;
            int left = dp(context, sideDp) + insets[0] + extra;
            int top = dp(context, verticalDp) + insets[1];
            int right = dp(context, sideDp) + insets[2] + extra;
            int bottom = dp(context, verticalDp) + insets[3];
            if (root.getPaddingLeft() == left && root.getPaddingTop() == top
                    && root.getPaddingRight() == right && root.getPaddingBottom() == bottom) {
                return;
            }
            root.setPadding(left, top, right, bottom);
        };
        applyWindowInsets(root, (l, t, r, b) -> {
            insets[0] = l;
            insets[1] = t;
            insets[2] = r;
            insets[3] = b;
            apply.run();
        });
        root.getViewTreeObserver().addOnGlobalLayoutListener(apply::run);
    }

    // --- The full-screen page scaffold ----------------------------------------

    /**
     * The shape every FrostAgram full-screen surface takes: a headline block, a
     * scrolling middle that absorbs whatever space is left, and an action row
     * pinned above the navigation bar. Settings and both update screens are built
     * on it, so they inset, centre and shrink identically.
     */
    public static final class Page {
        public final LinearLayout root;
        public final LinearLayout header;
        public final ScrollView scroll;
        public final LinearLayout content;
        public final LinearLayout actions;

        Page(LinearLayout root, LinearLayout header, ScrollView scroll,
             LinearLayout content, LinearLayout actions) {
            this.root = root;
            this.header = header;
            this.scroll = scroll;
            this.content = content;
            this.actions = actions;
        }

        /** Add a pill that shares the action row equally with its siblings. */
        public Button addAction(Button button) {
            Context context = actions.getContext();
            if (actions.getChildCount() > 0) {
                View spacer = new View(context);
                actions.addView(spacer, new LinearLayout.LayoutParams(dp(context, 8), 1));
            }
            actions.addView(button, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return button;
        }
    }

    public static Page newPage(Context context) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Frost.page(SURFACE));
        applyPageInsets(root, 20, 12, CONTENT_MAX_WIDTH_DP);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(context, 4), dp(context, 12), dp(context, 4), dp(context, 4));
        root.addView(header);

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        // The fading edge is drawn inside the scroller's padding, so bottom
        // padding here would leave a band of unfaded rows under the fade. The
        // breathing room goes on the content instead, keeping the fade flush
        // with the scroller's edge, right above the action row.
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(context, 28));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(context, 12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.setMargins(0, dp(context, 12), 0, 0);
        root.addView(actions, actionsLp);

        return new Page(root, header, scroll, content, actions);
    }

    /** Headline plus supporting line, in a page's header block. */
    public static void addPageTitle(Page page, String titleText, String subtitleText) {
        Context context = page.root.getContext();
        TextView title = new TextView(context);
        title.setText(titleText);
        headline(title);
        page.header.addView(title);

        if (subtitleText != null) {
            TextView subtitle = new TextView(context);
            subtitle.setText(subtitleText);
            body(subtitle);
            subtitle.setPadding(0, dp(context, 6), 0, 0);
            page.header.addView(subtitle);
        }
    }

    /** A full-screen page dialog, styled and edge-to-edge. */
    public static Dialog newPageDialog(Context context, View content) {
        Dialog dialog = new Dialog(context, android.R.style.Theme_Material_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        styleWindow(dialog, SURFACE, 0f);
        return dialog;
    }

    // --- The settings page ----------------------------------------------------

    /**
     * The settings window. Its pages share one dialog: Back on a section page
     * returns to the overview instead of closing settings. The platform routes
     * both the Back key and the predictive-back gesture through onBackPressed.
     */
    private static final class SettingsDialog extends Dialog {
        /** Set while a section page is open. */
        Runnable onBack;
        View page;
        private boolean closing;

        SettingsDialog(Context context) {
            super(context, android.R.style.Theme_Material_NoActionBar);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onBackPressed() {
            if (onBack != null) {
                onBack.run();
                return;
            }
            cancel();
        }

        @Override
        public void cancel() {
            if (closing) return;
            if (page == null || !isShowing() || !ValueAnimator.areAnimatorsEnabled()) {
                super.cancel();
                return;
            }
            closing = true;
            page.animate().cancel();
            page.animate().alpha(0f).translationY(dp(getContext(), OPEN_RISE_DP))
                    .setDuration(200L)
                    .setInterpolator(new AccelerateInterpolator(1.5f))
                    .withEndAction(this::finishCancel).start();
        }

        private void finishCancel() {
            super.cancel();
        }
    }

    /** Fills a section page's column. */
    interface SectionBuilder {
        void build(Context context, LinearLayout column);
    }

    /** How far a page slides while it is swapped in. */
    private static final int PAGE_SLIDE_DP = 24;
    /** Length of the page swap. */
    private static final long PAGE_SWAP_MS = 180L;

    /**
     * The settings pages: an overview of sections, each opening its own page in
     * the same window. Header, scroller and the pinned action row are shared;
     * only the title, the back arrow and the column's rows change.
     */
    static final class Pages {
        final Context context;
        final SettingsDialog dialog;
        /** The back arrow and the name of a page. The overview has a lantern instead. */
        final View header;
        final TextView title;
        /** On the other side of the name, on the few pages that have something there. */
        final Button corner;
        final ScrollView scroll;
        final LinearLayout column;
        /** The way to the About page, on the overview. */
        final View about;
        /** Gives what is around the pages the theme's colour again. */
        final Runnable recolor;
        /** The page changes a single thing out of several: Done leaves only that page. */
        private boolean isPart;

        Pages(Context context, SettingsDialog dialog, View header, TextView title, Button corner, ScrollView scroll,
              LinearLayout column, View about, Runnable recolor) {
            this.context = context;
            this.dialog = dialog;
            this.header = header;
            this.title = title;
            this.corner = corner;
            this.scroll = scroll;
            this.column = column;
            this.about = about;
            this.recolor = recolor;
        }

        void showOverview(boolean animate) {
            dialog.onBack = null;
            isPart = false;
            header.setVisibility(View.GONE);
            about.setVisibility(View.VISIBLE);
            swap(animate, -1, () -> buildOverview(context, column, this));
        }

        void open(String name, SectionBuilder builder) {
            open(name, 1, () -> showOverview(true), builder);
        }

        /**
         * A page with its own way back, for one that opens from another section page.
         *
         * @param direction 1 when heading into the page, -1 when coming back to it
         */
        void open(String name, int direction, Runnable up, SectionBuilder builder) {
            dialog.onBack = up;
            header.setVisibility(View.VISIBLE);
            about.setVisibility(View.INVISIBLE);
            title.setText(name);
            corner.setVisibility(View.GONE);
            isPart = false;
            swap(true, direction, () -> builder.build(context, column));
        }

        /** For a page that is being built: it is about one thing out of several, and Done goes back to those. */
        void part() {
            isPart = true;
        }

        boolean isPart() {
            return isPart;
        }

        /** For a page that is being built: something small that is always on the screen. */
        void corner(String name, Runnable run) {
            corner.setText(name);
            corner.setOnClickListener(v -> run.run());
            corner.setVisibility(View.VISIBLE);
        }

        /** Rebuild the column, sliding in from the side the user is heading to. */
        private void swap(boolean animate, int direction, Runnable fill) {
            column.removeAllViews();
            fill.run();
            scroll.scrollTo(0, 0);
            if (!animate) return;
            column.setAlpha(0f);
            column.setTranslationX(direction * dp(context, PAGE_SLIDE_DP));
            column.animate().alpha(1f).translationX(0f).setDuration(PAGE_SWAP_MS)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
        }
    }

    private static View buildContent(Context context, SettingsDialog dialog) {
        // Snapshot block state so the permanent lock freezes only what's blocked now.
        Config.captureBaseline();

        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Frost.page(SURFACE));
        applyPageInsets(root, SIDE_DP, 0, CONTENT_MAX_WIDTH_DP);

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(context, 12), dp(context, ROW_DP), dp(context, 4));
        root.addView(header);

        ImageView back = new ImageView(context);
        back.setImageDrawable(igIcon(context, Color.WHITE, "instagram_arrow_left_pano_outline_24",
                "instagram_arrow_left_outline_24"));
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription("Back");
        back.setBackground(ripple(RIPPLE, oval(Color.TRANSPARENT)));
        Press.on(back);
        header.addView(back, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));

        TextView title = new TextView(context);
        headline(title);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button corner = plainButton(context, "", ON_SURFACE_VARIANT, 18f);
        corner.setPadding(dp(context, 12), 0, 0, 0);
        corner.setVisibility(View.GONE);
        header.addView(corner);

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        // The fading edge is drawn inside the scroller's padding, so bottom
        // padding here would leave a band of unfaded rows under the fade. The
        // breathing room goes on the content instead, keeping the fade flush
        // with the scroller's edge, right above the action row.
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(context, 28));
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, 0, 0, dp(context, 12));
        scroll.addView(column);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // On every page, so Done is never far away.
        LinearLayout actions = new LinearLayout(context);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.setMargins(0, 0, 0, dp(context, 4));
        root.addView(actions, actionsLp);

        Button about = plainButton(context, "About", ON_SURFACE_VARIANT, 18f);
        actions.addView(about);
        actions.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        Button done = plainButton(context, "Done", PRIMARY, 22f);
        actions.addView(done);

        Runnable recolor = () -> {
            back.setImageTintList(ColorStateList.valueOf(ON_SURFACE));
            title.setTextColor(TITLE);
            corner.setTextColor(ON_SURFACE_VARIANT);
            about.setTextColor(ON_SURFACE_VARIANT);
            done.setTextColor(PRIMARY);
        };
        recolor.run();
        Pages pages = new Pages(context, dialog, header, title, corner, scroll, column, about, recolor);
        about.setOnClickListener(v -> openAbout(pages, 1));
        back.setOnClickListener(v -> {
            if (dialog.onBack != null) dialog.onBack.run();
        });
        done.setOnClickListener(v -> {
            if (pages.isPart()) {
                dialog.onBack.run();
                return;
            }
            dialog.dismiss();
            onDone(context);
        });
        // Say beforehand when leaving will restart Instagram, whichever switch it is that needs it.
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            String leaving = Config.isRestartPending() && !pages.isPart() ? "Restart Instagram" : "Done";
            if (!leaving.contentEquals(done.getText())) done.setText(leaving);
            return true;
        });
        pages.showOverview(false);
        Consumer<Pages> start = startAt;
        startAt = null;
        if (start != null) start.accept(pages);
        return root;
    }

    /** Only words, such as those at the foot of the settings. */
    static Button plainButton(Context context, String text, int color, float size) {
        Button button = makeButton(context, text, 0, color, false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        button.setPadding(dp(context, ROW_DP), 0, dp(context, ROW_DP), 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        return button;
    }

    // --- The overview and its sections -----------------------------------------

    /** Keys behind the "Hidden" page, in display order. */
    static final String[] SURFACE_KEYS = {
            "block_feed", "block_explore", "block_friends_lane", "block_stories",
            "block_instants", "block_notes", "block_suggested", "block_ads", "block_comments",
            "block_notifications",
            "block_threads",
    };

    private static void buildOverview(Context context, LinearLayout column, Pages pages) {
        // What the red dot on the settings button is about, first thing on the page.
        String pending = null;
        try {
            pending = UpdateChecker.pendingVersion();
        } catch (Throwable ignored) {
            // no update row rather than no settings
        }
        if (pending != null) {
            LinearLayout update = addGroup(context, column);
            addSectionRow(context, update, "Update to FrostAgram " + pending, null,
                    () -> UpdateChecker.openPendingUpdate(context));
            sealGroup(context, update);
        }

        boolean cellar = Config.isQuoicouviewEnabled();
        Lantern lantern = new Lantern(context, cellar);
        FrameLayout top = new FrameLayout(context);
        top.addView(lantern);
        if (Tint.isAvailable()) {
            Button theme = plainButton(context, "Theme", ON_SURFACE_VARIANT, 18f);
            theme.setCompoundDrawablesWithIntrinsicBounds(new Lantern.Flame(context), null, null, null);
            theme.setCompoundDrawablePadding(dp(context, 7));
            theme.setOnClickListener(v -> ThemeSettings.open(pages, 1));
            top.addView(theme, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END));
        }
        // Its light falls behind the name.
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, Lantern.HEIGHT_DP));
        topLp.bottomMargin = dp(context, 108 - Lantern.HEIGHT_DP);
        column.addView(top, topLp);

        TextView name = new TextView(context);
        name.setText(Project.NAME);
        headline(name);
        name.setTextColor(TITLE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38f);
        name.setGravity(Gravity.CENTER_HORIZONTAL);
        name.setIncludeFontPadding(false);
        column.addView(name);

        LinearLayout mode = new LinearLayout(context);
        mode.setGravity(Gravity.CENTER);
        TextView label = new TextView(context);
        label.setText("Cold Cellar");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        label.setTextColor(ON_SURFACE);
        label.setTypeface(typeface(context, MEDIUM));
        mode.addView(label);
        ImageView about = new ImageView(context);
        about.setImageDrawable(igIcon(context, ON_SURFACE_VARIANT, "instagram_info_pano_outline_24", "instagram_info_outline_24"));
        about.setPadding(dp(context, 13), dp(context, 13), dp(context, 13), dp(context, 13));
        about.setBackground(ripple(RIPPLE, null));
        about.setContentDescription("What Cold Cellar changes");
        Press.onClick(about, v -> explainCellar(context));
        mode.addView(about, new LinearLayout.LayoutParams(dp(context, 46), dp(context, 46)));
        CellarSwitch toggle = new CellarSwitch(context);
        toggle.setChecked(cellar);
        toggle.setContentDescription("Cold Cellar");
        mode.addView(toggle);
        mode.setOnClickListener(v -> toggle.toggle());
        mode.setBackground(pressed(context));
        LinearLayout.LayoutParams modeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        modeLp.gravity = Gravity.CENTER_HORIZONTAL;
        mode.setPadding(dp(context, ROW_DP), 0, 0, 0);
        column.addView(mode, modeLp);

        LinearLayout wall = new LinearLayout(context);
        wall.setOrientation(LinearLayout.VERTICAL);
        column.addView(wall);
        fillWall(context, wall, pages);
        toggle.setOnCheckedChangeListener((button, on) -> {
            Config.setBlocked("quoicouview_mode", on);
            Config.setNeedsRestart();
            lantern.setLit(on);
            // It decides about some of the pages as well.
            wall.removeAllViews();
            fillWall(context, wall, pages);
        });
        if (!Config.isQuoicouviewAvailable()) {
            greyOut(mode);
            about.setEnabled(true);
        }
    }

    /** What it changes, and what is there without it. */
    private static void explainCellar(Context context) {
        try {
            Dialog dialog = new Dialog(context);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            FrameLayout frame = cardFrame(context);
            LinearLayout card = addCard(context, frame);
            TextView title = new TextView(context);
            title.setText("Cold Cellar");
            titleLarge(title);
            card.addView(title);

            ScrollView scroll = new ScrollView(context);
            scroll.setVerticalScrollBarEnabled(false);
            LinearLayout words = new LinearLayout(context);
            words.setOrientation(LinearLayout.VERTICAL);
            addWords(context, words, "On", "Messages is the main page, with the stories on top.",
                    "Home and Reels are hidden.",
                    "The cellar stands where your quiet chats would be.",
                    "Chats from the last day are in the jars that glow a little. Tap one and it comes out.",
                    "The eye at the top shows your hidden stories.");
            addWords(context, words, "Off", "Home and Reels are back, unless you hid them yourself.",
                    "Messages has no cellar. Your stickers still show under your chats, if there is room.");
            scroll.addView(words);
            card.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            boundToFrame(frame, card, scroll);

            Button done = makeButton(context, "Got it", PRIMARY, ON_PRIMARY, true);
            done.setOnClickListener(v -> dialog.dismiss());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(context, 24);
            card.addView(done, lp);

            dialog.setContentView(frame);
            dialog.setCanceledOnTouchOutside(true);
            // Darker than behind a question: there is more to read.
            styleWindow(dialog, 0, 0.88f);
            dialog.show();
        } catch (Throwable ignored) {
            // it only explains
        }
    }

    private static void addWords(Context context, LinearLayout parent, String when, String... lines) {
        TextView label = new TextView(context);
        label.setText(when);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        label.setTextColor(TITLE);
        label.setTypeface(titleTypeface(context));
        label.setPadding(0, dp(context, 16), 0, 0);
        parent.addView(label);
        for (String line : lines) {
            TextView words = new TextView(context);
            words.setText(line);
            body(words);
            words.setPadding(0, dp(context, 6), 0, 0);
            parent.addView(words);
        }
    }

    /** One alcove for each page, saying how it is set. */
    private static void fillWall(Context context, LinearLayout wall, Pages pages) {
        int hidden = 0;
        for (String key : SURFACE_KEYS) {
            if (isSurfaceHidden(key)) hidden++;
        }
        boolean quiet = QuietChats.isEveryone(), timer = Timer.isEnabled();
        CellarWall.addShelf(context, wall,
                new CellarWall.Alcove(context, "eye_off", "Hidden",
                        Config.isHardcoreMode() ? "Locked" : hidden + " of " + SURFACE_KEYS.length, hidden > 0,
                        () -> openSurfaces(pages, 1)),
                new CellarWall.Alcove(context, "volume_off", "Quiet chats", QuietChatsSettings.summary(),
                        quiet || QuietChats.count() > 0, () -> pages.open("Quiet chats", QuietChatsSettings::build)),
                new CellarWall.Alcove(context, "moon", "Focus", FocusSettings.summary(context), quiet || FocusTimes.anyOn(),
                        () -> FocusSettings.open(pages, 1)));
        int extras = messagesExtras(), icons = navIcons(context);
        int feed = count(Config.isFollowingFeedOnly(), Config.areMutedStoriesHidden(), Config.areWatchedStoriesHidden());
        CellarWall.addShelf(context, wall,
                new CellarWall.Alcove(context, "direct", "Messages", extras + " of 5", extras > 0,
                        () -> openMessages(pages, 1)),
                new CellarWall.Alcove(context, "layout", "Bottom bar", icons == 1 ? "1 icon" : icons + " icons", icons > 0,
                        () -> pages.open("Bottom bar", Settings::buildNav)),
                new CellarWall.Alcove(context, "home", "Feed", feed + " of 3", feed > 0,
                        () -> pages.open("Feed", Settings::buildFeed)));
        int privacy = count(Config.isTelemetryBlocked(), Config.getBlocked("ghost_dm_seen", false),
                Config.getBlocked("ghost_typing", false), Config.getBlocked("ghost_story_views", false), Config.areLinksCleaned());
        int look = count(Config.isForceSdr(), Config.isGrayscale(), Config.arePopupsHidden(), Config.isFrostEnabled(), Config.isGlassEnabled());
        CellarWall.addShelf(context, wall,
                new CellarWall.Alcove(context, "timer", "Timer", TimerSettings.summary(), timer,
                        () -> pages.open("Timer", TimerSettings::build)),
                new CellarWall.Alcove(context, "keyhole", "Privacy", privacy + " of 5", privacy > 0,
                        () -> pages.open("Privacy", Settings::buildPrivacy)),
                new CellarWall.Alcove(context, "snowflake", "Look", look + " of 5", look > 0,
                        () -> pages.open("Look", Settings::buildDisplay)));
    }

    private static int count(boolean... on) {
        int count = 0;
        for (boolean one : on) if (one) count++;
        return count;
    }

    /** Whether a surface is hidden, with that key's own default. */
    static boolean isSurfaceHidden(String key) {
        return Config.storedBlocked(key);
    }

    static String surfaceLabel(String key) {
        switch (key) {
            case "block_feed": return "Home feed and Reels";
            case "block_explore": return "Explore";
            case "block_friends_lane": return "Friends in Reels";
            case "block_stories": return "Stories";
            case "block_instants": return "Instants";
            case "block_notes": return "Notes";
            case "block_suggested": return "Suggestions";
            case "block_ads": return "Ads";
            case "block_comments": return "Comments";
            case "block_notifications": return "Notifications button";
            case "block_threads": return "Threads button";
            default: return key;
        }
    }

    private static void openSurfaces(Pages pages, int direction) {
        pages.open("Hidden", direction, () -> pages.showOverview(true),
                (context, column) -> buildSurfaces(context, column, pages));
    }

    private static void buildSurfaces(Context context, LinearLayout column, Pages pages) {
        LinearLayout surfaces = addGroup(context, column);
        for (String key : SURFACE_KEYS) {
            addRow(context, surfaces, surfaceLabel(key), key, isSurfaceHidden(key));
        }
        sealGroup(context, surfaces);

        LinearLayout lock = addSection(context, column, "Lock");
        boolean locked = Config.isHardcoreMode();
        addSectionRow(context, lock, locked ? "Permanent lock is on" : "Permanent lock",
                "Only reinstalling the app undoes it", () -> confirmHardcore(context, () -> openSurfaces(pages, -1)));
        if (locked) greyOut(lock.getChildAt(0));
        sealGroup(context, lock);
    }

    private static void buildNav(Context context, LinearLayout column) {
        NavPreview preview = new NavPreview(context);
        column.addView(preview.view);
        column.addView(new CellarWall.Plank(context, 3), CellarWall.Plank.size(context));

        LinearLayout nav = addGroup(context, column);
        Runnable[] landing = new Runnable[1];
        Runnable refresh = () -> {
            preview.refresh();
            landing[0].run();
        };
        addRow(context, nav, Config.isFeedBlocked() ? "Home" : "Home and Reels", "nav_show_home",
                Config.getBlocked("nav_show_home", true), refresh);
        addRow(context, nav, "Search", "nav_show_search", Config.getBlocked("nav_show_search", true), refresh);
        addRow(context, nav, "Create", "nav_show_create", Config.getBlocked("nav_show_create", true), refresh);
        addRow(context, nav, "Messages", "nav_show_direct", Config.getBlocked("nav_show_direct", true), refresh);
        addRow(context, nav, "Profile", "nav_show_profile", Config.getBlocked("nav_show_profile", true), refresh);
        sealGroup(context, nav);

        addSectionLabel(context, column, "Instagram opens on");
        landing[0] = addLanding(context, column);

        // Instagram drops tabs between versions (451 has no Create tab). A toggle
        // for a tab the live bar does not have would do nothing, so it is greyed
        // out; outside the app the order is a guess and every row stays live.
        String[] tabs = {"feed_tab", "search_tab", "creation_tab", "direct_tab", "profile_tab"};
        if (NavPreview.isLive(context)) {
            List<String> present = NavPreview.barOrder(context);
            for (int i = 0; i < tabs.length && i < nav.getChildCount(); i++) {
                if (!present.contains(tabs[i])) greyOut(nav.getChildAt(i));
            }
        }
        // Cold Cellar mode decides these two itself: Home off, Messages on.
        if (Config.isQuoicouviewEnabled()) {
            for (int i = 0; i < tabs.length && i < nav.getChildCount(); i++) {
                if (tabs[i].equals("feed_tab") || tabs[i].equals("direct_tab")) greyOut(nav.getChildAt(i));
            }
        }
    }

    /** Disable a settings row and everything in it, dimmed like a disabled control. */
    static void greyOut(View row) {
        setAvailable(row, false);
    }

    static void setAvailable(View row, boolean available) {
        if (row instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) row;
            for (int j = 0; j < group.getChildCount(); j++) group.getChildAt(j).setEnabled(available);
        }
        row.setEnabled(available);
        row.setClickable(available);
        row.setAlpha(available ? 1f : 0.38f);
    }

    private static void buildFeed(Context context, LinearLayout column) {
        LinearLayout posts = addSection(context, column, "Posts");
        addRow(context, posts, "Only people you follow", "limit_following_feed", Config.isFollowingFeedOnly());
        sealGroup(context, posts);

        LinearLayout stories = addSection(context, column, "Stories");
        addStorySwitch(context, stories, "Hide muted people", "hide_muted_stories", Config.areMutedStoriesHidden());
        addStorySwitch(context, stories, "Hide watched stories", "hide_watched_stories", Config.areWatchedStoriesHidden());
        sealGroup(context, stories);
    }

    private static void addStorySwitch(Context context, LinearLayout parent, String label, String key, boolean on) {
        addSwitch(context, parent, label, null, label, on, checked -> {
            Config.putBoolean(key, checked);
            QuietStories.refresh();
        });
    }

    static void openMessages(Pages pages, int direction) {
        pages.open("Messages", direction, () -> pages.showOverview(true), (context, column) -> buildMessages(context, column, pages));
    }

    private static void buildMessages(Context context, LinearLayout column, Pages pages) {
        LinearLayout page = addGroup(context, column);
        addPageSwitch(context, page, "Notes button", null, "notes_button", Config.isNotesButtonEnabled());
        if (Config.isNotesBlocked()) greyOut(page.getChildAt(0));
        addPageSwitch(context, page, "Quiet chats button", null, "quiet_chats_button", Config.isQuietChatsButtonEnabled());
        addPageSwitch(context, page, "Day card", "Date and time spent", "day_card", Config.isDayCardEnabled());
        addPageSwitch(context, page, "Hidden stories", "An eye at the top right", "caught_up_note", Config.isStoriesEyeEnabled());
        if (!Config.isQuoicouviewEnabled()) greyOut(page.getChildAt(3));
        sealGroup(context, page);

        LinearLayout cellar = addSection(context, column, "Cellar");
        boolean cold = Config.isQuoicouviewEnabled();
        addSwitch(context, cellar, "Cellar scene", cold ? "In place of the chats you keep quiet" : "Only in Cold Cellar", "Cellar scene",
                Config.isCellarEnabled(), on -> {
                    Config.putBoolean("quiet_cellar", on);
                    MessagesPage.refresh();
                    setAvailable(cellar.getChildAt(1), on);
                    setAvailable(cellar.getChildAt(3), on);
                });
        addSectionRow(context, cellar, "Jars and barrels", null, () -> CellarSettings.openThings(pages, 1, null));
        // On the page with the cellar or without it.
        addSectionRow(context, cellar, "Stickers", null, () -> CellarSettings.openStickers(pages, 1, null));
        addSectionRow(context, cellar, "Movement", null, () -> MotionSettings.open(pages));
        sealGroup(context, cellar);
        if (!cold) greyOut(cellar.getChildAt(0));
        setAvailable(cellar.getChildAt(1), Config.isCellarShown());
        setAvailable(cellar.getChildAt(3), Config.isCellarShown());

        LinearLayout top = addSection(context, column, "From Instagram");
        addPageSwitch(context, top, "Search bar", null, "inbox_search", Config.isInboxSearchShown());
        addPageSwitch(context, top, "Messages and Requests", "The two words over your chats", "inbox_heading", Config.isInboxHeadingShown());
        sealGroup(context, top);
    }

    private static void addPageSwitch(Context context, LinearLayout parent, String label, String support,
                                      String key, boolean on) {
        addSwitch(context, parent, label, support, label, on, checked -> {
            Config.putBoolean(key, checked);
            MessagesPage.refresh();
        });
    }

    /** How many of the five things FrostAgram adds to the Messages page are there. */
    private static int messagesExtras() {
        return count(Config.isNotesButtonEnabled() && !Config.isNotesBlocked(), Config.isQuietChatsButtonEnabled(),
                Config.isDayCardEnabled(), Config.isStoriesEyeEnabled() && Config.isQuoicouviewEnabled(), Config.isCellarShown());
    }

    private static void buildDisplay(Context context, LinearLayout column) {
        LinearLayout frost = addSection(context, column, "Frost");
        addPageSwitch(context, frost, "Rising frost", null, "frost_backdrop", Config.isFrostEnabled());
        addSwitch(context, frost, "See-through bars and windows", null, "See-through bars and windows", Config.isGlassEnabled(), on -> {
            Config.putBoolean("glass_bars", on);
            MessagesPage.recolor();
            Frost.refresh();
            // The search bar takes its look as it is made.
            Config.setNeedsRestart();
        });
        sealGroup(context, frost);

        LinearLayout display = addSection(context, column, "Screen");
        addRow(context, display, "No HDR", "force_sdr", Config.isForceSdr());
        addRow(context, display, "Grayscale", "grayscale", Config.isGrayscale());
        addRow(context, display, "Hide popups", "hide_toasts", Config.arePopupsHidden());
        // Otherwise on the page of the theme, which older phones do not have.
        if (!Tint.isAvailable()) ThemeSettings.iconSwitch(context, display);
        sealGroup(context, display);
    }

    private static void buildPrivacy(Context context, LinearLayout column) {
        LinearLayout telemetry = addGroup(context, column);
        addRow(context, telemetry, "Block telemetry", "block_telemetry", Config.isTelemetryBlocked());
        addSwitch(context, telemetry, "Clean links", "Removes the code that says who shared it",
                "Clean links", Config.areLinksCleaned(), on -> Config.putBoolean("clean_links", on));
        sealGroup(context, telemetry);

        LinearLayout ghost = addSection(context, column, "Ghost");
        addRow(context, ghost, "Hide read receipts", "ghost_dm_seen", Config.getBlocked("ghost_dm_seen", false));
        addRow(context, ghost, "Hide typing", "ghost_typing", Config.getBlocked("ghost_typing", false));
        addRow(context, ghost, "Hide story views", "ghost_story_views", Config.getBlocked("ghost_story_views", false));
        sealGroup(context, ghost);
    }

    private static void openAbout(Pages pages, int direction) {
        pages.open("About", direction, () -> pages.showOverview(true), (context, column) -> buildAbout(context, column, pages));
    }

    private static void buildAbout(Context context, LinearLayout column, Pages pages) {
        String base = null;
        try {
            base = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
            // the version alone, then
        }
        LinearLayout about = addGroup(context, column);
        makeRow(context, about, Project.NAME + " " + Project.VERSION, base == null ? null : "Instagram " + base);
        addSectionRow(context, about, "Tutorial", null, () -> {
            Activity activity = Activities.forContext(context);
            // The colour may be another one afterwards.
            if (activity != null) Tutorial.show(activity, false, () -> {
                pages.recolor.run();
                openAbout(pages, -1);
            });
        });
        if (Project.hasReleases()) {
            addSectionRow(context, about, "Source code", null, () -> openUrl(context, Project.page()));
        }
        addSectionRow(context, about, "Licence", "GPL 3.0", () -> openUrl(context, Project.LICENCE));
        sealGroup(context, about);

        if (Project.hasReleases()) {
            LinearLayout updates = addSection(context, column, "Updates");
            addSwitch(context, updates, "Look for updates", null, "Look for updates", Config.isAutoUpdateEnabled(),
                    on -> Config.putBoolean("auto_update", on));
            addSectionRow(context, updates, "Look now", null, () -> UpdateChecker.checkNow(context));
            sealGroup(context, updates);
        }

        LinearLayout thanks = addSection(context, column, "Built on");
        addSectionRow(context, thanks, "FeurStagram", null, () -> openUrl(context, Project.FEURSTAGRAM));
        addSectionRow(context, thanks, "Morphe", null, () -> openUrl(context, Project.MORPHE));
        addSectionRow(context, thanks, "Piko", null, () -> openUrl(context, Project.PIKO));
        addSectionRow(context, thanks, "Grenze Gotisch", "The lettering", () -> openUrl(context, Project.LETTERING));
        sealGroup(context, thanks);
    }

    /** How many icons the bottom bar shows. */
    private static int navIcons(Context context) {
        int shown = 0;
        try {
            for (String tab : NavPreview.barOrder(context)) if (NavPreview.isShown(tab)) shown++;
        } catch (Throwable ignored) {
            // the live bar could not be read; the page still opens
        }
        return shown;
    }

    /** A row that leads somewhere: its name, maybe a line under it, and a chevron. */
    static void addSectionRow(Context context, LinearLayout parent, String label, String support, Runnable onClick) {
        LinearLayout row = makeRow(context, parent, label, support);
        Drawable chevron = igIcon(context, ON_SURFACE_VARIANT, "instagram_chevron_right_pano_outline_24",
                "instagram_chevron_right_outline_24");
        if (chevron != null) {
            ImageView trail = new ImageView(context);
            trail.setImageDrawable(chevron);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(context, 20), dp(context, 20));
            lp.setMargins(dp(context, 12), 0, dp(context, 4), 0);
            row.addView(trail, lp);
        }
        row.setOnClickListener(v -> onClick.run());
    }

    /**
     * A live picture of the bottom bar: the icons that will show, in the order
     * Instagram lays them out, redrawn as the toggles below change.
     */
    private static final class NavPreview {
        private static final String[] DEFAULT_ORDER = {
                "feed_tab", "clips_tab", "direct_tab", "search_tab", "creation_tab", "profile_tab",
        };

        final LinearLayout view;
        private final Context context;
        private final List<String> order;

        NavPreview(Context context) {
            this.context = context;
            this.order = barOrder(context);
            view = new LinearLayout(context);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setMinimumHeight(dp(context, 64));
            view.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), 0);
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            refresh();
        }

        void refresh() {
            view.removeAllViews();
            for (String tab : order) {
                if (!isShown(tab)) continue;
                Drawable glyph = glyph(context, tab);
                if (glyph == null) continue;
                ImageView icon = new ImageView(context);
                icon.setImageDrawable(glyph);
                icon.setScaleType(ImageView.ScaleType.CENTER);
                view.addView(icon, new LinearLayout.LayoutParams(0, dp(context, 48), 1f));
            }
        }

        /** Whether the live tab bar can be read, so {@link #barOrder} is Instagram's own. */
        static boolean isLive(Context context) {
            if (!(context instanceof Activity)) return false;
            return Hiders.tabBar(((Activity) context).getWindow().getDecorView()) != null;
        }

        /** The tab ids in the live bar's order, or a fixed order outside the app. */
        static List<String> barOrder(Context context) {
            List<String> out = new ArrayList<>();
            if (context instanceof Activity) {
                ViewGroup group = Hiders.tabBar(((Activity) context).getWindow().getDecorView());
                if (group != null) {
                    for (int i = 0; i < group.getChildCount(); i++) {
                        int id = group.getChildAt(i).getId();
                        if (id == View.NO_ID) continue;
                        try {
                            out.add(context.getResources().getResourceEntryName(id));
                        } catch (Throwable ignored) {
                            // unnamed child: not a tab
                        }
                    }
                }
            }
            if (out.isEmpty()) {
                for (String tab : DEFAULT_ORDER) out.add(tab);
            }
            return out;
        }

        static boolean isShown(String tab) {
            String key = Config.navKeyForTab(tab);
            return key != null && Config.isNavTabShown(key);
        }

        private static Drawable glyph(Context context, String tab) {
            switch (tab) {
                case "feed_tab": return igIcon(context, ON_SURFACE, "instagram_home_pano_filled_24",
                        "instagram_home_pano_outline_24");
                case "clips_tab": return igIcon(context, ON_SURFACE, "instagram_reels_pano_outline_24");
                case "direct_tab": return igIcon(context, ON_SURFACE, "instagram_direct_pano_outline_24",
                        "instagram_direct_outline_24");
                case "search_tab": return igIcon(context, ON_SURFACE, "instagram_search_pano_outline_24");
                case "creation_tab": return igIcon(context, ON_SURFACE, "instagram_add_pano_outline_24",
                        "instagram_add_outline_24");
                case "profile_tab": return igIcon(context, ON_SURFACE, "instagram_user_pano_outline_24");
                default: return null;
            }
        }
    }

    /**
     * One of Instagram's own icons, by resource name, tinted for our surface: the
     * first of {@code names} that exists, or null. Nothing is bundled: the icon
     * set is the host app's, so it looks like the rest of Instagram, and a name
     * that disappears in a later build only drops the icon.
     */
    static Drawable igIcon(Context context, int tint, String... names) {
        android.content.res.Resources res = context.getResources();
        for (String name : names) {
            int id = res.getIdentifier(name, "drawable", context.getPackageName());
            if (id == 0) id = res.getIdentifier(name, "drawable", "com.instagram.android");
            if (id == 0) continue;
            try {
                Drawable drawable = context.getDrawable(id);
                if (drawable == null) continue;
                drawable = drawable.mutate();
                drawable.setTint(tint);
                return drawable;
            } catch (Throwable ignored) {
                // not loadable in this build; try the next name
            }
        }
        return null;
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        return drawable;
    }

    /** An unlabelled group, for a section page whose title already names it. */
    static LinearLayout addGroup(Context context, LinearLayout parent) {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(context, 8), 0, 0);
        parent.addView(group, lp);
        return group;
    }

    static LinearLayout.LayoutParams stackedButtonParams(Context context, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(context, ROW_DP), dp(context, topDp), dp(context, ROW_DP), 0);
        return lp;
    }

    private static void onDone(Context context) {
        if (context == null) return;
        // A pending change restarts straight away (no dialog to back out of).
        // Most of what FrostAgram adds takes effect at once: then there is nothing to restart for.
        if (Config.isRestartPending()) CacheCleaner.clearAndRestart(context);
    }

    private static void confirmHardcore(Context context, Runnable locked) {
        if (context == null || Config.isHardcoreMode()) return;
        showConfirm(context, "Turn on the permanent lock?",
                "What is hidden now stays hidden, and so do the icons missing from the bottom bar. "
                        + "Only reinstalling the app undoes it.",
                "Turn on", ERROR, ON_ERROR,
                () -> {
                    Config.enableHardcoreMode();
                    locked.run();
                });
    }

    // --- Confirmation cards ---------------------------------------------------

    /**
     * A centred card with a title, a body and two actions. Shared by the restart
     * and permanent-lock prompts, and shaped like {@link UpdateChecker}'s cards.
     */
    public static void showConfirm(Context context, String titleText, String bodyText,
                                   String confirmText, int confirmBg, int confirmFg,
                                   Runnable onConfirm) {
        try {
            Dialog dialog = new Dialog(context);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

            FrameLayout frame = cardFrame(context);
            LinearLayout card = addCard(context, frame);

            TextView title = new TextView(context);
            title.setText(titleText);
            titleLarge(title);
            card.addView(title);

            // Scrollable, and the one thing allowed to shrink: a long warning must
            // not push the buttons off a short screen or a landscape phone.
            ScrollView bodyScroll = new ScrollView(context);
            bodyScroll.setVerticalScrollBarEnabled(false);
            TextView body = new TextView(context);
            body.setText(bodyText);
            body(body);
            body.setPadding(0, dp(context, 10), 0, 0);
            bodyScroll.addView(body);
            card.addView(bodyScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            boundToFrame(frame, card, bodyScroll);

            LinearLayout buttons = new LinearLayout(context);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            buttonsLp.setMargins(0, dp(context, 24), 0, 0);
            card.addView(buttons, buttonsLp);

            Button cancel = makeButton(context, "Cancel", 0, ON_SURFACE, false);
            cancel.setBackground(outlined(context, OUTLINE_VARIANT));
            cancel.setOnClickListener(v -> dialog.dismiss());
            buttons.addView(cancel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            View spacer = new View(context);
            buttons.addView(spacer, new LinearLayout.LayoutParams(dp(context, 8), 1));

            Button confirm = makeButton(context, confirmText, confirmBg, confirmFg, true);
            confirm.setOnClickListener(v -> {
                dialog.dismiss();
                onConfirm.run();
            });
            buttons.addView(confirm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            dialog.setContentView(frame);
            dialog.setCanceledOnTouchOutside(true);
            styleWindow(dialog, 0, QUESTION_DIM);
            dialog.show();
        } catch (Throwable t) {
            Toast.makeText(context, "Unable to open confirmation", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * The full-window frame a centred card sits in: padded for the system bars and
     * the cutout, so a card never slips under them however the device is held.
     */
    public static FrameLayout cardFrame(Context context) {
        final FrameLayout frame = new FrameLayout(context);
        applyPageInsets(frame, 20, 20, CARD_MAX_WIDTH_DP);
        return frame;
    }

    /** M3 keeps dialogs narrow; past this they stop reading as a dialog. */
    private static final int CARD_MAX_WIDTH_DP = 520;

    /** Add the card itself, centred, to a {@link #cardFrame}. */
    public static LinearLayout addCard(Context context, FrameLayout frame) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Glass.panel(context, CORNER_CARD));
        int pad = dp(context, 24);
        card.setPadding(pad, pad, pad, pad);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        frame.addView(card, lp);
        return card;
    }

    /**
     * Keep {@code card} inside {@code frame} by shrinking {@code growable} — the one
     * child allowed to give up height — when the card would otherwise be taller than
     * the space actually available. This is what lets a long release-notes block
     * survive landscape, a short screen or a three-button navigation bar instead of
     * pushing the buttons off the bottom.
     */
    public static void boundToFrame(final FrameLayout frame, final View card, final View growable) {
        // A global-layout listener, not frame.addOnLayoutChangeListener: the frame
        // fills the window and so never changes bounds, while the things that
        // matter — insets arriving a frame late, the card growing once the notes
        // are measured, a rotation — all show up as ordinary layout passes.
        frame.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int available = frame.getHeight() - frame.getPaddingTop() - frame.getPaddingBottom();
            if (available <= 0 || card.getWidth() == 0) return;
            ViewGroup.LayoutParams lp = growable.getLayoutParams();
            // The card's laid-out height can't tell: it is capped at the space
            // available, its last children (the buttons) squeezed to fit. Its
            // natural height is what it would take with no limit.
            card.measure(View.MeasureSpec.makeMeasureSpec(card.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int overflow = card.getMeasuredHeight() - available;
            if (overflow > 0) {
                int height = Math.max(dp(frame.getContext(), 72), growable.getMeasuredHeight() - overflow);
                if (lp.height != height) {
                    lp.height = height;
                    growable.setLayoutParams(lp);
                }
            } else if (lp.height != ViewGroup.LayoutParams.WRAP_CONTENT
                    && overflow < -dp(frame.getContext(), 8)) {
                // Room came back (rotation, bars hidden): let it grow and re-measure.
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                growable.setLayoutParams(lp);
            }
        });
    }

    private static void openUrl(Context context, String url) {
        if (context == null) return;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(context, "No browser available", Toast.LENGTH_LONG).show();
        }
    }

    // --- Grouped lists --------------------------------------------------------

    static void addSectionLabel(Context context, LinearLayout parent, String text) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        label.setTextColor(TITLE);
        label.setTypeface(titleTypeface(context));
        label.setPadding(dp(context, ROW_DP), dp(context, 18), dp(context, ROW_DP), dp(context, 2));
        parent.addView(label);
    }

    /** Section label plus the container its rows go into. */
    static LinearLayout addSection(Context context, LinearLayout parent, String text) {
        addSectionLabel(context, parent, text);
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        parent.addView(group);
        return group;
    }

    /** Finish a group: its rows lie on the page itself, with a line between them that fades at both ends. */
    static void sealGroup(Context context, LinearLayout group) {
        int clear = Tint.of(Tone.RULE, 0x007D9AA2), grey = Tint.of(Tone.RULE, 0x3D7D9AA2);
        GradientDrawable line = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{clear, grey, grey, clear});
        line.setSize(1, Math.max(1, dp(context, 0.75f)));
        group.setDividerDrawable(line);
        group.setDividerPadding(dp(context, ROW_DP));
        group.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        for (int i = 0; i < group.getChildCount(); i++) {
            View row = group.getChildAt(i);
            row.setBackground(pressed(context));
            Press.on(row);
        }
    }

    /** Nothing, until a finger is on it. */
    private static Drawable pressed(Context context) {
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE), null, roundedRect(Color.WHITE, CORNER_BUTTON, context));
    }

    /** The shared skeleton of a list row: label, supporting text, trailing control. */
    static LinearLayout makeRow(Context context, LinearLayout parent, String label, String support) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(context, ROW_DP), dp(context, 4), 0, dp(context, 4));
        row.setMinimumHeight(dp(context, 54));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView labelView = new TextView(context);
        labelView.setText(label);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        labelView.setTextColor(ON_SURFACE);
        labelView.setTypeface(typeface(context, MEDIUM));
        labelView.setLineSpacing(0f, 0.9f);
        texts.addView(labelView);

        if (support != null) {
            TextView supportView = new TextView(context);
            supportView.setText(support);
            body(supportView);
            supportView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            texts.addView(supportView);
        }

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** A switch that takes effect at once: no restart, and not part of the permanent lock. */
    static CellarSwitch addSwitch(Context context, LinearLayout parent, String label, String support,
                          String description, boolean on, Consumer<Boolean> action) {
        LinearLayout row = makeRow(context, parent, label, support);
        CellarSwitch toggle = new CellarSwitch(context);
        toggle.setChecked(on);
        toggle.setContentDescription(description);
        toggle.setOnCheckedChangeListener((button, checked) -> action.accept(checked));
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.toggle());
        return toggle;
    }

    /** The label in the same row as this switch. */
    static TextView nameOf(CellarSwitch toggle) {
        return (TextView) ((ViewGroup) ((ViewGroup) toggle.getParent()).getChildAt(0)).getChildAt(0);
    }

    private static void addRow(Context context, LinearLayout parent, String label, String key, boolean value) {
        addRow(context, parent, label, key, value, null);
    }

    /**
     * @param onChanged run after the preference is written, for rows another
     *                  section depends on (the nav icons drive the landing picker)
     */
    private static void addRow(Context context, LinearLayout parent, String label, String key,
                               boolean value, Runnable onChanged) {
        LinearLayout row = makeRow(context, parent, label, supportText(key));

        CellarSwitch toggle = new CellarSwitch(context);
        toggle.setChecked(value);
        toggle.setContentDescription(label);
        toggle.setOnCheckedChangeListener((btn, isChecked) -> {
            // Hardcore: a frozen surface cannot be revealed; snap it back to hidden.
            if (Config.isHardcoreMode() && Config.isLockable(key)
                    && !Config.hidesSurface(key, isChecked) && Config.wasHiddenAtBaseline(key)) {
                btn.setChecked(!isChecked);
                return;
            }
            Config.setBlocked(key, isChecked);
            Config.setNeedsRestart();
            if (onChanged != null) onChanged.run();
        });
        row.addView(toggle);
        row.setOnClickListener(v -> {
            if (toggle.isEnabled()) toggle.toggle();
        });

        // Freeze rows whose surface is already hidden under the permanent lock.
        if (Config.isLockable(key) && Config.isHardcoreMode() && Config.hidesSurface(key, value)) {
            toggle.setEnabled(false);
            row.setEnabled(false);
            row.setClickable(false);
            row.setAlpha(0.38f);
        }
    }

    /** Only where the name of a switch does not say enough. */
    private static String supportText(String key) {
        switch (key) {
            case "block_feed": return "Reels in chats still open";
            case "block_telemetry": return "What Instagram records about how you use it";
            case "limit_following_feed": return Config.isFeedBlocked() ? "The home feed is hidden now" : null;
            case "ghost_dm_seen": return "Only you see that you read a chat";
            case "force_sdr": return "Keeps bright videos from lighting up the screen";
            case "hide_toasts": return "Also requests for contacts and location";
            case "nav_show_home": return Config.isQuoicouviewEnabled() ? null : "Without it, these settings open from your profile";
            default: return null;
        }
    }

    // --- Landing page picker --------------------------------------------------

    private static final String[] LANDING_VALUES = {"home", "search", "direct", "profile"};
    private static final String[] LANDING_LABELS = {"Home", "Search", "Messages", "Profile"};

    /** @return checks again which pages there are to open on, for when an icon comes or goes */
    private static Runnable addLanding(Context context, LinearLayout column) {
        LinearLayout holder = new LinearLayout(context);
        holder.setOrientation(LinearLayout.VERTICAL);
        column.addView(holder);
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            holder.removeAllViews();
            // A surface whose nav icon is hidden is not a landing page you can choose:
            // it would hand back exactly what was hidden, and under the permanent lock
            // the picker was the one way left to reach a frozen surface (issue #116).
            boolean[] there = new boolean[LANDING_VALUES.length];
            int chosen = -1;
            for (int i = 0; i < there.length; i++) {
                there[i] = Config.isLandingAvailable(LANDING_VALUES[i]);
                if (there[i] && LANDING_VALUES[i].equals(Config.getLandingPage())) chosen = i;
            }
            addChoices(context, holder, LANDING_LABELS, chosen, there, picked -> {
                Config.setLandingPage(LANDING_VALUES[picked]);
                Config.setNeedsRestart();
                fill[0].run();
            });
        };
        fill[0].run();
        return fill[0];
    }

    /** A few words next to each other, one of them chosen. */
    static void addChoices(Context context, LinearLayout parent, String[] labels, int chosen, boolean[] there,
                           IntConsumer pick) {
        LinearLayout line = new LinearLayout(context);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean on = i == chosen;
            Button choice = makeButton(context, labels[i], on ? PRIMARY : SURFACE_CONTAINER_HIGH, on ? ON_PRIMARY : ON_SURFACE, true);
            choice.setPadding(0, 0, 0, 0);
            choice.setMinWidth(0);
            choice.setMinimumWidth(0);
            choice.setSingleLine(true);
            choice.setSelected(on);
            if (there != null && !there[i]) {
                choice.setEnabled(false);
                choice.setAlpha(0.38f);
            }
            choice.setOnClickListener(v -> {
                if (index != chosen) pick.accept(index);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(context, 6);
            line.addView(choice, lp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(context, ROW_DP), dp(context, 8), dp(context, ROW_DP), 0);
        parent.addView(line, lp);
    }

    // --- Type, shape and control helpers --------------------------------------

    /** Path inside the APK's assets, written by the settings font patch. */
    private static final String FONT = "frostagram/cellar.ttf";
    /** The weights in use. The font has every one between 100 and 900. */
    static final int REGULAR = 400, MEDIUM = 500, BOLD = 600;
    private static final android.util.SparseArray<Typeface> TYPEFACES = new android.util.SparseArray<>();

    /**
     * Grenze Gotisch, the lettering of everything FrostAgram adds, in one of its weights. The
     * system's own sans if it cannot be read.
     */
    static Typeface typeface(Context context, int weight) {
        Typeface typeface = TYPEFACES.get(weight);
        if (typeface != null) return typeface;
        try {
            typeface = new Typeface.Builder(context.getAssets(), FONT)
                    .setFontVariationSettings("'wght' " + weight).build();
        } catch (Throwable ignored) {
            // the system's, then
        }
        if (typeface == null) typeface = Typeface.create(weight == REGULAR ? "sans-serif" : "sans-serif-medium", Typeface.NORMAL);
        TYPEFACES.put(weight, typeface);
        return typeface;
    }

    /** For titles, buttons and times. */
    static Typeface titleTypeface(Context context) {
        return typeface(context, BOLD);
    }

    /** The name of a page. */
    public static void headline(TextView view) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 33f);
        view.setTextColor(ON_SURFACE);
        view.setTypeface(titleTypeface(view.getContext()));
    }

    /** A card or dialog title. */
    public static void titleLarge(TextView view) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f);
        view.setTextColor(ON_SURFACE);
        view.setTypeface(titleTypeface(view.getContext()));
    }

    /** Supporting text. */
    public static void body(TextView view) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        view.setTextColor(ON_SURFACE_VARIANT);
        view.setTypeface(typeface(view.getContext(), REGULAR));
        view.setLineSpacing(0f, 0.92f);
    }

    public static int statusBarHeight(Context context) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id == 0 ? 0 : context.getResources().getDimensionPixelSize(id);
    }

    public static int dp(Context context, float value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable roundedRect(int color, float radiusDp, Context context) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    /** Per-corner variant, for the connected list groups. */
    public static GradientDrawable roundedRect(int color, Context context,
                                               float topLeftDp, float topRightDp,
                                               float bottomRightDp, float bottomLeftDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        float tl = dp(context, topLeftDp);
        float tr = dp(context, topRightDp);
        float br = dp(context, bottomRightDp);
        float bl = dp(context, bottomLeftDp);
        drawable.setCornerRadii(new float[]{tl, tl, tr, tr, br, br, bl, bl});
        return drawable;
    }

    /** Only a hairline, for low-emphasis buttons. */
    public static Drawable outlined(Context context, int strokeColor) {
        GradientDrawable shape = roundedRect(Color.TRANSPARENT, CORNER_BUTTON, context);
        shape.setStroke(dp(context, 1), strokeColor);
        return ripple(RIPPLE, shape);
    }

    public static Drawable ripple(int color, Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(color), content, null);
    }

    public static ColorStateList buildStateList(int checkedColor, int uncheckedColor) {
        int[][] states = {
                new int[]{android.R.attr.state_checked},
                new int[]{},
        };
        int[] colors = {checkedColor, uncheckedColor};
        return new ColorStateList(states, colors);
    }

    /** A button, 50dp tall. */
    public static Button makeButton(Context context, String text, int bgColor, int textColor, boolean filled) {
        Button button = new Button(context) {
            @Override
            public boolean performClick() {
                Press.puff(this);
                return super.performClick();
            }
        };
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(textColor);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        button.setTypeface(titleTypeface(context));
        button.setLetterSpacing(0f);
        button.setMinHeight(dp(context, 50));
        button.setMinimumHeight(dp(context, 50));
        button.setPadding(dp(context, 20), 0, dp(context, 20), 0);
        // In place of Android's own, which lifts the button off the page.
        Press.on(button);
        button.setBackground(filled
                ? ripple(RIPPLE, roundedRect(bgColor, CORNER_BUTTON, context))
                : ripple(RIPPLE, roundedRect(Color.TRANSPARENT, CORNER_BUTTON, context)));
        return button;
    }

    public static View makeDivider(Context context, int color) {
        View divider = new View(context);
        divider.setBackgroundColor(color);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)));
        return divider;
    }
}
