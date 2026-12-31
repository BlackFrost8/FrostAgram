package com.frostagram.extension;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

/**
 * An eye that ends a peek at the hidden stories ({@link ShowStoriesButton}). While they show, it is between
 * "Messages" and "Requests", right under the tray, however far that was scrolled.
 */
final class HideStoriesButton extends StoriesEye {

    private static final int WIDTH_DP = 72, HEIGHT_DP = 40, GAP_DP = 4;

    private static WeakReference<HideStoriesButton> sButton = new WeakReference<>(null);

    private HideStoriesButton(Context context) {
        super(context, WIDTH_DP, HEIGHT_DP, false);
        setContentDescription("Hide stories");
    }

    /** Put the button on the page while stories are being peeked at, or take it off. */
    static void update(ViewGroup page) {
        HideStoriesButton button = sButton.get();
        boolean wanted = QuietStories.isPeeking() && QuietStories.hiddenCount() > 0
                && Config.isStoriesEyeEnabled() && !MessagesPage.isSearching();
        makeRoom(wanted && !Config.isInboxHeadingShown());
        if (button != null && (!wanted || button.getParent() != page)) {
            remove();
            button = null;
        }
        if (!wanted || button != null) return;
        button = new HideStoriesButton(page.getContext());
        button.setVisibility(INVISIBLE);
        page.addView(button, new FrameLayout.LayoutParams(Settings.dp(page.getContext(), WIDTH_DP),
                Settings.dp(page.getContext(), HEIGHT_DP), Gravity.TOP | Gravity.LEFT));
        sButton = new WeakReference<>(button);
        Press.pop(button);
    }

    static void remove() {
        HideStoriesButton button = sButton.get();
        if (button != null && button.getParent() instanceof ViewGroup) ((ViewGroup) button.getParent()).removeView(button);
        sButton = new WeakReference<>(null);
    }

    /** Without a row to be on, the stories' own row gets some space under them for it. */
    private static void makeRoom(boolean room) {
        View stories = Quoicouview.storiesRow();
        if (stories == null) return;
        int space = room ? Settings.dp(stories.getContext(), HEIGHT_DP + GAP_DP) : 0;
        if (stories.getPaddingBottom() != space) stories.setPadding(0, 0, 0, space);
    }

    /**
     * Follow the row under the stories, or the space for it there, and go when that is scrolled
     * off the list.
     */
    static void place(ViewGroup page, ViewGroup list, View stories) {
        HideStoriesButton button = sButton.get();
        if (button == null || button.getWidth() == 0) return;
        if (stories != null && stories.getParent() == list && stories.getPaddingBottom() > 0) {
            int inList = stories.getBottom() - stories.getPaddingBottom();
            show(button, page, inList >= 0, MessagesPage.topIn(list, page) + inList);
            return;
        }
        View header = null;
        for (int i = 0; stories != null && stories.getParent() == list && i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row != stories && row.getTop() == stories.getBottom() && row.getHeight() > 0) header = row;
        }
        boolean fits = header != null && header.getTop() >= 0;
        show(button, page, fits,
                fits ? MessagesPage.topIn(header, page) + (header.getHeight() - button.getHeight()) / 2 : 0);
    }

    private static void show(View button, ViewGroup page, boolean show, int top) {
        if (show) {
            int left = (page.getWidth() - button.getWidth()) / 2;
            if (button.getTranslationY() != top) button.setTranslationY(top);
            if (button.getTranslationX() != left) button.setTranslationX(left);
        }
        int visibility = show ? VISIBLE : INVISIBLE;
        if (button.getVisibility() != visibility) button.setVisibility(visibility);
    }
}
