package com.frostagram.extension;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The note after the last picture of the story tray on top of Messages: that you are all
 * caught up, and how many people's stories {@link QuietStories} left out, other than quiet
 * people's. A tap shows those for a while; {@link HideStoriesButton} takes them out again
 * before that.
 *
 * It lies over the tray and follows its last picture, so it reads as the tray's last
 * entry without being one: the tray's list stays Instagram's own.
 */
final class CaughtUpNote extends LinearLayout {

    private static WeakReference<CaughtUpNote> sNote = new WeakReference<>(null);
    /** Each tray's own space after its last picture, before the note took room there. */
    private static final Map<View, Integer> PADDING = new WeakHashMap<>();
    /** Whether the note made way for a peek, and springs back after it. */
    private static boolean sPeeked;

    private final ImageView icon;
    private final TextView title, detail;
    private String glyph;
    /** Whether a text changed since the note took its size. */
    private boolean stale;

    private CaughtUpNote(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Settings.dp(context, 14), Settings.dp(context, 11),
                Settings.dp(context, 18), Settings.dp(context, 11));
        setBackground(Settings.ripple(Settings.RIPPLE, Glass.panel(context, 20f)));

        icon = new ImageView(context);
        LayoutParams iconLp = new LayoutParams(Settings.dp(context, 22), Settings.dp(context, 22));
        iconLp.rightMargin = Settings.dp(context, 12);
        addView(icon, iconLp);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        title = new TextView(context);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTextColor(Settings.ON_SURFACE);
        title.setTypeface(Settings.titleTypeface(context));
        texts.addView(title);
        detail = new TextView(context);
        detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        detail.setTypeface(Settings.typeface(context, Settings.REGULAR));
        detail.setTextColor(Settings.ON_SURFACE_VARIANT);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(detail);
        addView(texts);
        Press.onClick(this, v -> QuietStories.setPeeking(true));
    }

    /** Put the note in the stories row, with what it has to say now. */
    static void update(FrameLayout row) {
        CaughtUpNote note = sNote.get();
        int hidden = QuietStories.hiddenCount(), others = QuietStories.othersCount();
        String title = title(hidden, others);
        // A peek at nobody, as when the last of those left out has a new story, leaves the note.
        boolean peeking = QuietStories.isPeeking() && hidden > 0;
        if (row == null || title == null || peeking || !Config.isCaughtUpEnabled()) {
            sPeeked |= peeking;
            if (note != null) note.leave();
            return;
        }
        if (note == null || note.getParent() != row) {
            if (note != null) note.leave();
            note = new CaughtUpNote(row.getContext());
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.LEFT);
            // Level with the pictures, which have a name under them.
            lp.bottomMargin = Settings.dp(row.getContext(), 8);
            row.addView(note, lp);
            sNote = new WeakReference<>(note);
            if (sPeeked) Press.pop(note);
            sPeeked = false;
        }
        note.show(title, detail(hidden), others == 0 ? "circle_check" : "eye");
        note.setClickable(hidden > 0);
    }

    /** The first line, or null when the tray has nothing to add. */
    static String title(int hidden, int others) {
        if (others < 0) return null; // the tray was not read yet
        if (others == 0) return "All caught up";
        return hidden > 0 ? hidden + " hidden" : null;
    }

    static String detail(int hidden) {
        return hidden > 0 ? hidden + " hidden \u00b7 tap to peek" : "No new stories";
    }

    private void show(String first, String second, String name) {
        // "11 hidden" on the first line already: no need to say it twice.
        if (first.endsWith("hidden")) second = "Tap to peek";
        stale |= !first.contentEquals(title.getText()) || !second.contentEquals(detail.getText());
        if (!first.contentEquals(title.getText())) title.setText(first);
        if (!second.contentEquals(detail.getText())) detail.setText(second);
        if (name.equals(glyph)) return;
        glyph = name;
        Drawable drawable = Settings.igIcon(getContext(), Settings.PRIMARY,
                "instagram_" + name + "_pano_outline_24", "instagram_" + name + "_outline_24");
        icon.setImageDrawable(drawable);
        icon.setVisibility(drawable == null ? GONE : VISIBLE);
    }

    private void leave() {
        ViewGroup tray = tray();
        Integer own = tray == null ? null : PADDING.remove(tray);
        if (own != null) tray.setPadding(tray.getPaddingLeft(), tray.getPaddingTop(), own, tray.getPaddingBottom());
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        sNote = new WeakReference<>(null);
    }

    /** Follow the tray's last picture. */
    static void place() {
        CaughtUpNote note = sNote.get();
        if (note == null) return;
        note.settle();
        ViewGroup tray = note.tray();
        if (tray == null || tray.getWidth() == 0) return;
        int gap = Settings.dp(note.getContext(), 8);
        // Room for the note after the last picture, for a tray wider than the screen.
        Integer own = PADDING.get(tray);
        if (own == null) PADDING.put(tray, own = tray.getPaddingRight());
        int room = own + note.getWidth() + 2 * gap;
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
        if (note.getTranslationX() != end + gap) note.setTranslationX(end + gap);
        int visibility = last ? VISIBLE : INVISIBLE;
        if (note.getVisibility() != visibility) note.setVisibility(visibility);
    }

    /**
     * Take the size of a changed text. The lists this sits in can drop the request for a new
     * layout, or place the note again at its old size, and the text would be cut off.
     */
    private void settle() {
        if (!(stale || isLayoutRequested()) || !(getParent() instanceof View)) return;
        View row = (View) getParent();
        if (row.getWidth() == 0 || row.getHeight() == 0) return;
        stale = false;
        forceLayout(this);
        measure(MeasureSpec.makeMeasureSpec(row.getWidth(), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(row.getHeight(), MeasureSpec.AT_MOST));
        int margin = ((FrameLayout.LayoutParams) getLayoutParams()).bottomMargin;
        int top = Math.max(0, (row.getHeight() - getMeasuredHeight()) / 2 - margin);
        layout(0, top, getMeasuredWidth(), top + getMeasuredHeight());
    }

    private static void forceLayout(View view) {
        view.forceLayout();
        if (!(view instanceof ViewGroup)) return;
        for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) forceLayout(((ViewGroup) view).getChildAt(i));
    }

    /** The tray's own list, next to this note in the row. */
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
