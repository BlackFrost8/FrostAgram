package com.frostagram.extension;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The small card under the chats: the date, how long the app was used today
 * ({@link UsageClock}) and how many chats are listed, with a line that fills towards the
 * daily goal if there is one. It only shows in room the chats leave free, and fades in
 * there. A tap opens {@link TodaySheet}.
 */
final class DayCard extends LinearLayout {

    private static final long TICK_MS = 30_000L;

    private final TextView date, facts;
    private final GoalLine line;
    private final Runnable tick = this::tick;
    private int chats = -1;
    private boolean shown;

    DayCard(Context context) {
        super(context);
        setOrientation(VERTICAL);
        int side = Settings.dp(context, 20), edge = Settings.dp(context, 14);
        setPadding(side, edge, side, edge);
        setBackground(Settings.ripple(Settings.RIPPLE, Glass.panel(context, Settings.CORNER_CARD)));

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        date = new TextView(context);
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        date.setTextColor(Settings.ON_SURFACE);
        date.setTypeface(Settings.titleTypeface(context));
        texts.addView(date);
        facts = new TextView(context);
        facts.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        facts.setTypeface(Settings.typeface(context, Settings.REGULAR));
        facts.setTextColor(Settings.ON_SURFACE_VARIANT);
        facts.setPadding(0, Settings.dp(context, 2), 0, 0);
        texts.addView(facts);
        row.addView(texts, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Drawable more = Settings.igIcon(context, Settings.ON_SURFACE_VARIANT,
                "instagram_chevron_right_pano_outline_24", "instagram_chevron_right_outline_24");
        if (more != null) {
            ImageView arrow = new ImageView(context);
            arrow.setImageDrawable(more);
            row.addView(arrow, new LayoutParams(Settings.dp(context, 20), Settings.dp(context, 20)));
        }
        addView(row);

        line = new GoalLine(context);
        LayoutParams lineLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, 4));
        lineLp.topMargin = Settings.dp(context, 10);
        addView(line, lineLp);
        setAlpha(0f);
        setVisibility(INVISIBLE);
        Press.onClick(this, v -> {
            if (getParent() instanceof ViewGroup && !PageSheet.isOpen()) {
                new TodaySheet(context).open((ViewGroup) getParent(), 0.5f);
            }
        });
    }

    FrameLayout.LayoutParams placement() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = Settings.dp(getContext(), CornerButton.EDGE_DP);
        return lp;
    }

    /** Leave a button in the left or right corner its place, or go the whole way. */
    void makeRoom(boolean onLeft, boolean onRight) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        int left = room(onLeft), right = room(onRight);
        if (lp.leftMargin == left && lp.rightMargin == right) return;
        lp.leftMargin = left;
        lp.rightMargin = right;
        setLayoutParams(lp);
        if (narrow == (onLeft && onRight)) return;
        narrow = onLeft && onRight;
        if (date.length() > 0) write(chats);
    }

    private int room(boolean button) {
        return Settings.dp(getContext(), button
                ? 2 * CornerButton.EDGE_DP + CornerButton.SIZE_DP : CornerButton.EDGE_DP);
    }

    /**
     * Every layout pass comes by here, so only what changed asks for another one. The time
     * itself is left to {@link #tick}.
     */
    void update(int count) {
        if (count != chats || date.length() == 0 || line.goal != Config.dailyGoalMinutes()
                || QuietChats.isEveryone() != focus || QuietChats.everyoneUntil() != focusUntil) {
            write(count);
        }
    }

    /** Between two buttons there is only room for a short date. */
    private boolean narrow;
    private boolean focus;
    private long focusUntil;

    private void write(int count) {
        chats = count;
        focus = QuietChats.isEveryone();
        focusUntil = QuietChats.everyoneUntil();
        Locale locale = Locale.getDefault();
        put(date, new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, narrow ? "EEEMMMd" : "EEEEMMMd"), locale)
                .format(new Date()));
        long ms = UsageClock.todayMs();
        put(facts, UsageClock.describe(ms) + " today \u00b7 " + (focus ? TodaySheet.focusText(getContext())
                : count <= 0 ? "no chats" : count == 1 ? "1 chat" : count + " chats"));
        line.show(ms, Config.dailyGoalMinutes());
    }

    /** Only a changed text asks for a new layout. */
    private static void put(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    void showAt(boolean show, int top) {
        if (show && getTranslationY() != top) setTranslationY(top);
        if (show == shown) return;
        shown = show;
        animate().cancel();
        if (show) {
            setVisibility(VISIBLE);
            animate().alpha(1f).setDuration(220L).withEndAction(null).start();
        } else {
            setAlpha(0f);
            setVisibility(INVISIBLE);
        }
    }

    private void tick() {
        // Also writes the time down, so that little is lost if Android ends the app.
        UsageClock.todayMs();
        if (MessagesPage.isOnScreen(this)) write(chats);
        postDelayed(tick, TICK_MS);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(tick);
        postDelayed(tick, TICK_MS);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && date.length() > 0) write(chats);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    /** How much of the daily goal is used. */
    private static final class GoalLine extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int goal = -1;
        private float part;

        GoalLine(Context context) {
            super(context);
        }

        void show(long ms, int minutes) {
            float next = minutes == 0 ? 0f : Math.min(1f, ms / (minutes * 60_000f));
            if (minutes == goal && next == part) return;
            goal = minutes;
            part = next;
            int visibility = minutes == 0 ? GONE : VISIBLE;
            if (getVisibility() != visibility) setVisibility(visibility);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float round = getHeight() / 2f;
            paint.setColor(Settings.OUTLINE_VARIANT);
            canvas.drawRoundRect(0f, 0f, getWidth(), getHeight(), round, round, paint);
            if (part <= 0f) return;
            paint.setColor(Tint.of(Tone.DAY, Shade.CYAN));
            canvas.drawRoundRect(0f, 0f, Math.max(getHeight(), getWidth() * part), getHeight(), round, round, paint);
        }
    }
}
