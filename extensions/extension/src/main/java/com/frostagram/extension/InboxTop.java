package com.frostagram.extension;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * The top of the Messages page. In Cold Cellar mode Instagram's button for a new message is on the left, and in its place
 * is an eye: a tap shows the stories {@link QuietStories} left out where they would have been, another one hides them
 * again. Your name, without its arrow, and the buttons are in the theme's colour, or in one of their own.
 *
 * The bar stays Instagram's: its buttons are moved to the other side as they are, so that it can go on rebuilding them,
 * and the eye lies over it on the page.
 */
final class InboxTop {

    private static final int WIDTH_DP = 44, HEIGHT_DP = 56, ICON_DP = 26;
    /** How much of the eye is there while nothing is hidden. */
    private static final float IDLE = 0.35f;

    private static WeakReference<ViewGroup> sBar = new WeakReference<>(null);
    private static WeakReference<View> sEnd = new WeakReference<>(null);
    private static WeakReference<TextView> sName = new WeakReference<>(null);
    private static WeakReference<ImageView> sEye = new WeakReference<>(null);
    private static boolean sLeftFree;
    private static PorterDuffColorFilter sInk;
    private static int sInkColor;

    private InboxTop() {}

    /** Look the bar up, and put the eye on the page or take it off. */
    static void update(ViewGroup page) {
        Context context = page.getContext();
        View bar = find(page, "direct_inbox_action_bar");
        View end = bar == null ? null : find(bar, "action_bar_end_action_buttons"), name = bar == null ? null : find(bar, "igds_action_bar_title");
        sBar = new WeakReference<>(bar instanceof ViewGroup ? (ViewGroup) bar : null);
        sEnd = new WeakReference<>(end);
        sName = new WeakReference<>(name instanceof TextView ? (TextView) name : null);
        sLeftFree = bar != null && isEmpty(find(bar, "action_bar_start_action_buttons")) && isEmpty(find(bar, "action_bar_navigation_button"));

        boolean wanted = end != null && Config.isStoriesEyeEnabled() && Config.isQuoicouviewEnabled();
        ImageView eye = sEye.get();
        if (eye != null && (!wanted || eye.getParent() != page)) {
            remove();
            eye = null;
        }
        if (!wanted) return;
        if (eye == null) {
            eye = eye(context);
            page.addView(eye, new FrameLayout.LayoutParams(Settings.dp(context, WIDTH_DP), Settings.dp(context, HEIGHT_DP), Gravity.TOP | Gravity.LEFT));
            sEye = new WeakReference<>(eye);
        }
        int hidden = QuietStories.hiddenCount();
        String says = describe(hidden, QuietStories.isPeeking());
        if (!says.contentEquals(eye.getContentDescription() == null ? "" : eye.getContentDescription())) eye.setContentDescription(says);
        boolean on = hidden > 0 || QuietStories.isPeeking();
        eye.setEnabled(on);
        float alpha = on ? 1f : IDLE;
        if (eye.getImageAlpha() != Math.round(255 * alpha)) eye.setImageAlpha(Math.round(255 * alpha));
    }

    static void remove() {
        ImageView eye = sEye.get();
        if (eye != null && eye.getParent() instanceof ViewGroup) ((ViewGroup) eye.getParent()).removeView(eye);
        sEye = new WeakReference<>(null);
    }

    /** What a screen reader says for the eye. */
    static String describe(int hidden, boolean shown) {
        if (shown) return "Hide stories";
        return hidden <= 0 ? "No hidden stories" : hidden == 1 ? "Show 1 hidden story" : "Show " + hidden + " hidden stories";
    }

    /** Runs before every frame: Instagram sets up its bar again whenever it likes. */
    static void place(ViewGroup page, boolean dark) {
        ViewGroup bar = sBar.get();
        View end = sEnd.get();
        if (bar == null || end == null) return;
        paint(bar.getContext(), end, dark);
        ImageView eye = sEye.get();
        boolean moves = eye != null && sLeftFree && end.getWidth() > 0;
        float to = moves ? across(bar.getWidth(), end.getLeft(), end.getRight()) : 0f;
        if (end.getTranslationX() != to) end.setTranslationX(to);
        if (eye == null) return;
        float left = bar.getLeft() + (moves ? end.getRight() : end.getLeft()) - eye.getWidth();
        float top = MessagesPage.topIn(bar, page) + (bar.getHeight() - eye.getHeight()) / 2f;
        if (eye.getTranslationX() != left) eye.setTranslationX(left);
        if (eye.getTranslationY() != top) eye.setTranslationY(top);
        int visibility = bar.isShown() && eye.getWidth() > 0 && !MessagesPage.isSearching() ? View.VISIBLE : View.INVISIBLE;
        if (eye.getVisibility() != visibility) eye.setVisibility(visibility);
    }

    /** How far something has to go to be as far from the left of a bar this wide as it is from its right. */
    static int across(int width, int left, int right) {
        return width - right - left;
    }

    // --- Colours ------------------------------------------------------------------------------

    /** On a light page only what was picked for it: the theme's colours are for black ones. */
    private static void paint(Context context, View end, boolean dark) {
        TextView name = sName.get();
        if (name != null) {
            // Without the arrow. A tap on the name still switches accounts.
            Drawable[] beside = name.getCompoundDrawables();
            int arrow = name.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 0 : 2;
            if (beside[arrow] != null) {
                beside[arrow] = null;
                name.setCompoundDrawables(beside[0], beside[1], beside[2], beside[3]);
            }
            // There is still some room left for it, on that side only.
            Layout text = name.getLayout();
            if (text != null && text.getLineCount() == 1) {
                int before = name.getTotalPaddingLeft();
                float to = across(name.getWidth(), Math.round(before + text.getLineLeft(0)), Math.round(before + text.getLineRight(0))) / 2f;
                if (name.getTranslationX() != to) name.setTranslationX(to);
            }
        }
        if (name != null && (dark || Tint.own(Tone.NAME) != 0)) {
            int color = Tint.color(Tone.NAME);
            if (name.getCurrentTextColor() != color) name.setTextColor(color);
        }
        if (!dark && Tint.own(Tone.PENCIL) == 0) return;
        int color = Tint.color(Tone.PENCIL);
        if (sInk == null || sInkColor != color) {
            sInk = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
            sInkColor = color;
        }
        ink(end);
    }

    private static void ink(View view) {
        if (view instanceof ImageView) {
            if (((ImageView) view).getColorFilter() != sInk) ((ImageView) view).setColorFilter(sInk);
        } else if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) ink(((ViewGroup) view).getChildAt(i));
        }
    }

    private static ImageView eye(Context context) {
        ImageView eye = new ImageView(context);
        int color = Tint.of(Tone.EYE, Shade.CYAN);
        Drawable icon = Settings.igIcon(context, color, "instagram_eye_pano_outline_24", "instagram_eye_outline_24");
        if (icon == null) {
            // There is no word that could stand in for it: Android's own then.
            icon = context.getDrawable(android.R.drawable.ic_menu_view).mutate();
            icon.setTint(color);
        }
        eye.setImageDrawable(icon);
        eye.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int across = Settings.dp(context, (WIDTH_DP - ICON_DP) / 2f), down = Settings.dp(context, (HEIGHT_DP - ICON_DP) / 2f);
        eye.setPadding(across, down, across, down);
        eye.setBackground(Settings.ripple(Settings.RIPPLE, null));
        Press.onClick(eye, v -> QuietStories.setPeeking(!QuietStories.isPeeking()));
        return eye;
    }

    // --------------------------------------------------------------------------------------------

    private static View find(View in, String name) {
        int id = Hiders.resolveId(in.getContext(), name);
        return id == 0 ? null : in.findViewById(id);
    }

    /** Whether nothing can be seen of it. */
    private static boolean isEmpty(View view) {
        if (view == null || view.getVisibility() == View.GONE) return true;
        if (!(view instanceof ViewGroup)) return false;
        for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            if (((ViewGroup) view).getChildAt(i).getVisibility() != View.GONE) return false;
        }
        return true;
    }
}
