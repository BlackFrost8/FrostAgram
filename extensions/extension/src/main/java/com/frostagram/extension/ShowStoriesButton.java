package com.frostagram.extension;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The eye after the last picture of the story tray on top of Messages, while {@link QuietStories}
 * left somebody out, other than quiet people. A tap shows those for a while;
 * {@link HideStoriesButton} takes them out again before that.
 *
 * It lies over the tray and follows its last picture, so it reads as the tray's last
 * entry without being one: the tray's list stays Instagram's own.
 */
final class ShowStoriesButton extends StoriesEye {

    private static final int WIDTH_DP = 56, HEIGHT_DP = 64;

    private static WeakReference<ShowStoriesButton> sButton = new WeakReference<>(null);
    /** Each tray's own space after its last picture, before the eye took room there. */
    private static final Map<View, Integer> PADDING = new WeakHashMap<>();
    /** Whether it made way for a peek, and springs back after it. */
    private static boolean sPeeked;

    private ShowStoriesButton(Context context) {
        super(context, WIDTH_DP, HEIGHT_DP, true);
    }

    /** Put it in the stories row while there is somebody to show, or take it out. */
    static void update(FrameLayout row) {
        ShowStoriesButton button = sButton.get();
        int hidden = QuietStories.hiddenCount();
        boolean peeking = QuietStories.isPeeking() && hidden > 0;
        // Fewer than none: the tray was not read yet.
        if (row == null || hidden == 0 || QuietStories.othersCount() < 0 || peeking || !Config.isStoriesEyeEnabled()) {
            sPeeked |= peeking;
            if (button != null) button.leave();
            return;
        }
        if (button == null || button.getParent() != row) {
            if (button != null) button.leave();
            Context context = row.getContext();
            button = new ShowStoriesButton(context);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Settings.dp(context, WIDTH_DP), Settings.dp(context, HEIGHT_DP),
                    Gravity.CENTER_VERTICAL | Gravity.LEFT);
            // Level with the pictures, which have a name under them.
            lp.bottomMargin = Settings.dp(context, 8);
            row.addView(button, lp);
            sButton = new WeakReference<>(button);
            if (sPeeked) Press.pop(button);
            sPeeked = false;
        }
        String says = describe(hidden);
        if (!says.contentEquals(button.getContentDescription() == null ? "" : button.getContentDescription())) button.setContentDescription(says);
    }

    static void remove() {
        ShowStoriesButton button = sButton.get();
        if (button != null) button.leave();
    }

    /** What a screen reader says for it. */
    static String describe(int hidden) {
        return hidden == 1 ? "Show 1 hidden story" : "Show " + hidden + " hidden stories";
    }

    private void leave() {
        ViewGroup tray = tray();
        Integer own = tray == null ? null : PADDING.remove(tray);
        if (own != null) tray.setPadding(tray.getPaddingLeft(), tray.getPaddingTop(), own, tray.getPaddingBottom());
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        sButton = new WeakReference<>(null);
    }

    /** Follow the tray's last picture. */
    static void place() {
        ShowStoriesButton button = sButton.get();
        if (button == null) return;
        button.settle();
        ViewGroup tray = button.tray();
        if (tray == null || tray.getWidth() == 0) return;
        int gap = Settings.dp(button.getContext(), 8);
        // Room for it after the last picture, for a tray wider than the screen.
        Integer own = PADDING.get(tray);
        if (own == null) PADDING.put(tray, own = tray.getPaddingRight());
        int room = own + button.getWidth() + 2 * gap;
        if (tray.getPaddingRight() != room) {
            tray.setClipToPadding(false);
            tray.setPadding(tray.getPaddingLeft(), tray.getPaddingTop(), room, tray.getPaddingBottom());
        }
        int end = 0;
        for (int i = 0; i < tray.getChildCount(); i++) {
            end = Math.max(end, tray.getChildAt(i).getRight());
        }
        // The tray fills its width as long as it has pictures left.
        boolean last = end > 0 && end < tray.getWidth();
        if (button.getTranslationX() != end + gap) button.setTranslationX(end + gap);
        int visibility = last ? VISIBLE : INVISIBLE;
        if (button.getVisibility() != visibility) button.setVisibility(visibility);
    }

    /** Take its size. The lists this sits in can drop the request for a layout. */
    private void settle() {
        if (!isLayoutRequested() || !(getParent() instanceof View)) return;
        View row = (View) getParent();
        if (row.getWidth() == 0 || row.getHeight() == 0) return;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) getLayoutParams();
        measure(MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY));
        int top = Math.max(0, (row.getHeight() - lp.height) / 2 - lp.bottomMargin);
        layout(0, top, lp.width, top + lp.height);
    }

    /** The tray's own list, next to this in the row. */
    private ViewGroup tray() {
        if (!(getParent() instanceof ViewGroup)) return null;
        View frame = ((ViewGroup) getParent()).getChildAt(0);
        if (frame == this || !(frame instanceof ViewGroup)) return null;
        for (int i = 0; i < ((ViewGroup) frame).getChildCount(); i++) {
            View child = ((ViewGroup) frame).getChildAt(i);
            if (child instanceof ViewGroup && child.getVisibility() == VISIBLE) return (ViewGroup) child;
        }
        return null;
    }
}
