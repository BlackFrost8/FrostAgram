package com.frostagram.extension;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * Ends a peek at the hidden stories ({@link CaughtUpNote}). While they show, it is between
 * "Messages" and "Requests", right under the tray, however far that was scrolled.
 */
final class HideStoriesButton extends LinearLayout {

    private static final int HEIGHT_DP = 34, GAP_DP = 8;

    private static WeakReference<HideStoriesButton> sButton = new WeakReference<>(null);

    private HideStoriesButton(Context context) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Settings.dp(context, 12), 0, Settings.dp(context, 14), 0);
        setBackground(Settings.ripple(Settings.RIPPLE, Glass.panel(context, 100f)));
        Drawable eye = Settings.igIcon(context, Settings.PRIMARY,
                "instagram_eye_off_pano_outline_24", "instagram_eye_off_outline_24");
        if (eye != null) {
            ImageView icon = new ImageView(context);
            icon.setImageDrawable(eye);
            LayoutParams lp = new LayoutParams(Settings.dp(context, 18), Settings.dp(context, 18));
            lp.rightMargin = Settings.dp(context, 8);
            addView(icon, lp);
        }
        TextView label = new TextView(context);
        label.setText("Hide stories");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        label.setTextColor(Settings.ON_SURFACE);
        label.setTypeface(Settings.titleTypeface(context));
        addView(label);
        Press.onClick(this, v -> QuietStories.setPeeking(false));
    }

    /** Put the button on the page while stories are being peeked at, or take it off. */
    static void update(ViewGroup page) {
        HideStoriesButton button = sButton.get();
        boolean wanted = QuietStories.isPeeking() && QuietStories.hiddenCount() > 0
                && Config.isCaughtUpEnabled() && !MessagesPage.isSearching();
        makeRoom(wanted && !Config.isInboxHeadingShown());
        if (button != null && (!wanted || button.getParent() != page)) {
            if (button.getParent() instanceof ViewGroup) ((ViewGroup) button.getParent()).removeView(button);
            sButton = new WeakReference<>(null);
            button = null;
        }
        if (!wanted || button != null) return;
        button = new HideStoriesButton(page.getContext());
        button.setVisibility(INVISIBLE);
        page.addView(button, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                Settings.dp(page.getContext(), HEIGHT_DP), Gravity.TOP | Gravity.LEFT));
        sButton = new WeakReference<>(button);
        Press.pop(button);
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
