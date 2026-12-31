package com.frostagram.extension;

import android.app.TimePickerDialog;
import android.content.Context;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormatSymbols;
import java.util.Date;
import java.util.List;
import java.util.function.IntConsumer;

/** The "Focus" page: quiet for everyone now, or by itself at set hours. See {@link FocusTimes}. */
final class FocusSettings {

    /** A new one starts out as a night. */
    private static final int EVENING = 22 * 60, MORNING = 7 * 60;

    private FocusSettings() {}

    static String summary(Context context) {
        long until = QuietChats.everyoneUntil();
        if (QuietChats.isEveryone()) return until == 0L ? "On" : "Until " + DateFormat.getTimeFormat(context).format(new Date(until));
        return FocusTimes.anyOn() ? FocusTimes.summary(context) : "Off";
    }

    static void open(Settings.Pages pages, int direction) {
        pages.open("Focus", direction, () -> pages.showOverview(true),
                (context, column) -> build(context, column, pages));
    }

    private static void build(Context context, LinearLayout column, Settings.Pages pages) {
        LinearLayout now = Settings.addGroup(context, column);
        Settings.addSwitch(context, now, "Quiet everyone", QuietChatsSettings.HOW, "Quiet everyone",
                QuietChats.isEveryone(), QuietChats::setEveryone);
        Settings.addSwitch(context, now, "Silent notifications", "Calls still ring",
                "Silent notifications", Config.isFocusSilent(), on -> Config.putBoolean("focus_silent", on));
        Settings.sealGroup(context, now);

        List<FocusTimes.Time> times = FocusTimes.times();
        Settings.addSectionLabel(context, column, "Set hours");
        if (!times.isEmpty()) {
            LinearLayout group = new LinearLayout(context);
            group.setOrientation(LinearLayout.VERTICAL);
            column.addView(group);
            for (int i = 0; i < times.size(); i++) {
                final int index = i;
                FocusTimes.Time time = times.get(i);
                String hours = FocusTimes.hours(context, time);
                LinearLayout row = Settings.makeRow(context, group, hours, FocusTimes.days(time.days));
                CellarSwitch toggle = new CellarSwitch(context);
                toggle.setChecked(time.on);
                toggle.setContentDescription("Focus from " + hours);
                toggle.setOnCheckedChangeListener((button, on) -> FocusTimes.set(index, FocusTimes.times().get(index).with(on)));
                row.addView(toggle);
                row.setOnClickListener(v -> edit(pages, index));
            }
            Settings.sealGroup(context, group);
        }
        Button add = Settings.makeButton(context, "Add hours", Settings.SURFACE_CONTAINER_HIGH, Settings.ON_SURFACE, true);
        add.setOnClickListener(v -> {
            int index = FocusTimes.times().size();
            FocusTimes.set(index, new FocusTimes.Time(true, FocusTimes.EVERY_DAY, EVENING, MORNING));
            edit(pages, index);
        });
        column.addView(add, Settings.stackedButtonParams(context, 8));
    }

    // --- One of them ------------------------------------------------------------------------

    private static void edit(Settings.Pages pages, int index) {
        pages.open("Set hours", 1, () -> open(pages, -1), (context, column) -> {
            pages.part();
            buildTime(context, column, pages, index);
        });
    }

    private static void buildTime(Context context, LinearLayout column, Settings.Pages pages, int index) {
        column.removeAllViews();
        FocusTimes.Time time = FocusTimes.times().get(index);
        Runnable again = () -> buildTime(context, column, pages, index);

        LinearLayout hours = Settings.addGroup(context, column);
        clockRow(context, hours, "From", null, time.from, minute -> {
            FocusTimes.set(index, FocusTimes.times().get(index).between(minute, FocusTimes.times().get(index).to));
            again.run();
        });
        clockRow(context, hours, "To", time.isOvernight() ? "The next day" : null, time.to, minute -> {
            FocusTimes.set(index, FocusTimes.times().get(index).between(FocusTimes.times().get(index).from, minute));
            again.run();
        });
        Settings.sealGroup(context, hours);

        Settings.addSectionLabel(context, column, "Days");
        LinearLayout week = new LinearLayout(context);
        String[] names = new DateFormatSymbols().getShortWeekdays(), whole = new DateFormatSymbols().getWeekdays();
        for (int weekday : FocusTimes.week()) {
            boolean on = (time.days >> weekday & 1) != 0;
            Button day = Settings.makeButton(context, names[weekday].substring(0, Math.min(2, names[weekday].length())),
                    on ? Settings.PRIMARY : Settings.SURFACE_CONTAINER_HIGH, on ? Settings.ON_PRIMARY : Settings.ON_SURFACE, true);
            // Seven of them share the width: none may ask for more of it.
            day.setPadding(0, 0, 0, 0);
            day.setMinWidth(0);
            day.setMinimumWidth(0);
            day.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
            day.setSelected(on);
            day.setContentDescription(whole[weekday] + (on ? ", on" : ", off"));
            day.setOnClickListener(v -> {
                FocusTimes.set(index, FocusTimes.times().get(index).with(FocusTimes.times().get(index).days ^ 1 << weekday));
                again.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (week.getChildCount() > 0) lp.leftMargin = Settings.dp(context, 4);
            week.addView(day, lp);
        }
        column.addView(week, Settings.stackedButtonParams(context, 8));

        Button remove = Settings.makeButton(context, "Remove", 0, Settings.ON_SURFACE, false);
        remove.setBackground(Settings.outlined(context, Settings.OUTLINE_VARIANT));
        remove.setOnClickListener(v -> {
            FocusTimes.set(index, null);
            open(pages, -1);
        });
        column.addView(remove, Settings.stackedButtonParams(context, 28));
    }

    /** A time of the day; a tap asks for another one. */
    private static void clockRow(Context context, LinearLayout group, String label, String support, int minute,
                                 IntConsumer chosen) {
        LinearLayout row = Settings.makeRow(context, group, label, support);
        TextView value = new TextView(context);
        value.setText(FocusTimes.clock(context, minute));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        value.setTextColor(Settings.PRIMARY);
        value.setTypeface(Settings.titleTypeface(context));
        value.setPadding(0, 0, Settings.dp(context, 12), 0);
        row.addView(value);
        row.setOnClickListener(v -> new TimePickerDialog(context, android.R.style.Theme_Material_Dialog_Alert,
                (picker, hour, at) -> chosen.accept(hour * 60 + at), minute / 60, minute % 60,
                DateFormat.is24HourFormat(context)).show());
    }
}
