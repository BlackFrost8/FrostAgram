package com.frostagram.extension;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import java.text.DateFormatSymbols;
import java.util.Calendar;

/**
 * Seven thin bars, today last and brightest: the time in the app each day. The number over a
 * bar is today's; a touch on another day shows that one's instead. A goal is a dashed line.
 */
final class WeekChart extends View {

    /** The other days: the same cyan, as far back as it can go and still stand out. */
    private static final int PAST = 0x6600FFFF;
    private static final int TOP_DP = 26, FOOT_DP = 24, BAR_DP = 22, ROUND_DP = 4;

    private final long[] week;
    private final int goal;
    private final String[] days = new String[UsageClock.DAYS];
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final float unit;
    private int shown = UsageClock.DAYS - 1;

    WeekChart(Context context, long[] week, int goal) {
        super(context);
        this.week = week;
        this.goal = goal;
        unit = context.getResources().getDisplayMetrics().density;
        ink.setTextAlign(Paint.Align.CENTER);
        ink.setTypeface(Settings.titleTypeface(context));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(unit);
        DateFormatSymbols names = new DateFormatSymbols();
        StringBuilder spoken = new StringBuilder();
        for (int i = 0; i < week.length; i++) {
            Calendar day = Calendar.getInstance();
            day.setTimeInMillis(UsageClock.dayBefore(System.currentTimeMillis(), week.length - 1 - i));
            int weekday = day.get(Calendar.DAY_OF_WEEK);
            days[i] = names.getShortWeekdays()[weekday];
            spoken.append(names.getWeekdays()[weekday]).append(' ').append(UsageClock.describe(week[i])).append(", ");
        }
        setContentDescription(spoken.toString());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float top = TOP_DP * unit, foot = getHeight() - FOOT_DP * unit, slot = getWidth() / (float) week.length;
        // A quiet week does not fill the chart: ten minutes is the least its height stands for.
        long most = Math.max(10 * 60_000L, goal * 60_000L);
        for (long ms : week) most = Math.max(most, ms);
        line.setPathEffect(null);
        line.setColor(Settings.OUTLINE_VARIANT);
        canvas.drawLine(0f, foot, getWidth(), foot, line);
        if (goal > 0) {
            float y = foot - (foot - top) * goal * 60_000L / most;
            line.setPathEffect(new DashPathEffect(new float[]{4 * unit, 4 * unit}, 0f));
            line.setColor(Settings.OUTLINE);
            canvas.drawLine(0f, y, getWidth(), y, line);
        }
        float half = Math.min(BAR_DP * unit, slot * 0.6f) / 2f, round = ROUND_DP * unit;
        for (int i = 0; i < week.length; i++) {
            float middle = slot * (i + 0.5f), height = (foot - top) * week[i] / most;
            boolean today = i == week.length - 1;
            if (week[i] > 0) {
                height = Math.max(height, 2 * unit);
                float corner = Math.min(round, height);
                shape.reset();
                shape.addRoundRect(middle - half, foot - height, middle + half, foot,
                        new float[]{corner, corner, corner, corner, 0f, 0f, 0f, 0f}, Path.Direction.CW);
                bar.setColor(Tint.of(Tone.DAY, today ? Shade.CYAN : PAST));
                canvas.drawPath(shape, bar);
            }
            ink.setTextSize(sp(15f));
            ink.setColor(i == shown ? Settings.ON_SURFACE : Settings.ON_SURFACE_VARIANT);
            canvas.drawText(days[i], middle, getHeight() - 7 * unit, ink);
            if (i != shown) continue;
            ink.setTextSize(sp(16f));
            String value = week[i] < 60_000L ? "0 min" : UsageClock.describe(week[i]);
            float reach = ink.measureText(value) / 2f;
            canvas.drawText(value, Math.max(reach, Math.min(getWidth() - reach, middle)), foot - height - 8 * unit, ink);
        }
    }

    private float sp(float size) {
        return size * getResources().getDisplayMetrics().scaledDensity;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_CANCEL) return true;
        int day = (int) (event.getX() * week.length / Math.max(1, getWidth()));
        shown = Math.max(0, Math.min(week.length - 1, day));
        invalidate();
        if (event.getAction() == MotionEvent.ACTION_UP) performClick();
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
