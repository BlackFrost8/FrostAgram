package com.frostagram.extension;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;

/**
 * The day behind the card under the chats ({@link DayCard}): the time spent in the app this
 * week ({@link UsageClock}), a goal for it, and a while of focus, in which only chats with
 * something new show ({@link QuietChats}).
 */
final class TodaySheet extends PageSheet {

    private static final int[] GOALS = {0, 30, 60, 90, 120};
    private static final int[] FOCUS = {30, 60, 120, 0};
    private static final int EDGE_DP = 20;

    /** What the chips said last: one that was just chosen springs into place. */
    private int shownGoal;
    private boolean shownFocus;

    TodaySheet(Context context) {
        super(context, "Today", true);
        body.setPadding(Settings.dp(context, EDGE_DP), 0, Settings.dp(context, EDGE_DP), Settings.dp(context, 20));
        shownGoal = -1;
        fill();
    }

    private void fill() {
        Context context = getContext();
        body.removeAllViews();
        long[] week = UsageClock.weekMs();
        long today = week[week.length - 1];
        int goal = Config.dailyGoalMinutes();

        TextView time = text(context, UsageClock.describe(today), 37f, Settings.ON_SURFACE);
        time.setTypeface(Settings.titleTypeface(context));
        body.addView(time);
        body.addView(text(context, goalText(today, goal), 16.5f, Settings.ON_SURFACE_VARIANT));

        body.addView(new WeekChart(context, week, goal), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Settings.dp(context, 148)));

        section(context, "Daily goal", null);
        LinearLayout goals = row(context);
        for (int minutes : GOALS) {
            View chip = chip(context, goals, minutes == 0 ? "None" : shortTime(minutes), minutes == goal, () -> {
                Config.setDailyGoalMinutes(minutes);
                changed();
            });
            if (minutes == goal && shownGoal != goal && shownGoal >= 0) Press.pop(chip);
        }

        boolean focus = QuietChats.isEveryone();
        section(context, "Focus", focus ? focusText(context) : null);
        LinearLayout choices = row(context);
        if (focus) {
            View stop = chip(context, choices, "Stop focus", true, () -> {
                QuietChats.setEveryone(false);
                changed();
            });
            if (!shownFocus && shownGoal >= 0) Press.pop(stop);
        } else {
            for (int minutes : FOCUS) {
                chip(context, choices, minutes == 0 ? "No end" : shortTime(minutes), false, () -> {
                    if (minutes == 0) QuietChats.setEveryone(true);
                    else QuietChats.setEveryoneFor(minutes * 60_000L);
                    changed();
                });
            }
        }
        chip(context, row(context), FocusTimes.summary(context), false, () -> Settings.showFocus(context));
        shownGoal = goal;
        shownFocus = focus;
    }

    /** Back from the page with the set hours. */
    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) changed();
    }

    private void changed() {
        fill();
        MessagesPage.updateSoon();
    }

    // --- Texts ------------------------------------------------------------------------

    static String goalText(long ms, int goal) {
        if (goal == 0) return "In Instagram today";
        long left = goal * 60_000L - ms;
        // Whole minutes, as the time above shows them.
        long minutes = Math.abs(goal - ms / 60_000L);
        if (left <= 0) return minutes == 0 ? "Goal reached"
                : UsageClock.describe(minutes * 60_000L) + " over your goal of " + shortTime(goal);
        return UsageClock.describe(minutes * 60_000L) + " left of your goal of " + shortTime(goal);
    }

    /** "30 min", "1 h", "1.5 h". */
    static String shortTime(int minutes) {
        if (minutes < 60) return minutes + " min";
        return minutes / 60 + (minutes % 60 == 30 ? ".5" : "") + " h";
    }

    /** "On until 14:30", in the way the phone writes times. */
    static String focusText(Context context) {
        long until = QuietChats.everyoneUntil();
        return until == 0L ? "Focus is on" : "Focus until " + DateFormat.getTimeFormat(context).format(new Date(until));
    }

    // --- Parts ------------------------------------------------------------------------

    private static TextView text(Context context, String text, float size, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        view.setTypeface(Settings.typeface(context, Settings.REGULAR));
        return view;
    }

    private void section(Context context, String title, String support) {
        TextView label = text(context, title, 19f, Settings.ON_SURFACE);
        label.setTypeface(Settings.titleTypeface(context));
        label.setPadding(0, Settings.dp(context, 18), 0, 0);
        body.addView(label);
        if (support == null) return;
        TextView line = text(context, support, 16f, Settings.ON_SURFACE_VARIANT);
        line.setPadding(0, Settings.dp(context, 2), 0, 0);
        body.addView(line);
    }

    private LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Settings.dp(context, 10);
        body.addView(row, lp);
        return row;
    }

    /** Chips of a row share its width, and are as tall as a finger needs. */
    private static View chip(Context context, LinearLayout row, String text, boolean chosen, Runnable action) {
        TextView chip = text(context, text, 17f, chosen ? Settings.ON_PRIMARY : Settings.ON_SURFACE);
        chip.setTypeface(Settings.titleTypeface(context));
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        Drawable shape = Settings.roundedRect(chosen ? Settings.PRIMARY : Settings.SURFACE_CONTAINER_HIGH, Settings.CORNER_BUTTON, context);
        chip.setBackground(Settings.ripple(Settings.RIPPLE, shape));
        chip.setSelected(chosen);
        Press.onClick(chip, v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Settings.dp(context, 44), 1f);
        if (row.getChildCount() > 0) lp.leftMargin = Settings.dp(context, 6);
        row.addView(chip, lp);
        return chip;
    }
}
