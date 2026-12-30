package com.frostagram.extension;

import android.content.Context;
import android.text.format.DateFormat;

import java.text.DateFormatSymbols;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/**
 * Set hours of focus: at these, everyone is quiet ({@link QuietChats#isEveryone}) without a tap,
 * as at school or in the night. Whoever ends focus during one is left alone until that one is over.
 *
 * Nothing runs in the background for this. Whether focus is on is read off the clock whenever
 * someone asks, and {@link QuietChats} looks again at the next change while the app is open.
 */
final class FocusTimes {

    /** Every weekday, a bit each as {@link Calendar} numbers them, Sunday being 1. */
    static final int EVERY_DAY = 0xFE;
    private static final int WORKDAYS = 0x7C, WEEKEND = EVERY_DAY & ~WORKDAYS;
    static final int DAY_MINUTES = 24 * 60;

    private static final String KEY = "focus_times", KEY_SKIP = "focus_skip_until";
    /** Times following each other without a gap count as one, but not forever. */
    private static final int LONGEST_CHAIN = 15;
    /** An answer holds this long, or until the next change if that is sooner: clocks can be set. */
    private static final long HOLDS_MS = 30_000L;

    /** On these days, from this minute of the day to that one, which may be on the next day. */
    static final class Time {
        final boolean on;
        final int days, from, to;

        Time(boolean on, int days, int from, int to) {
            this.on = on;
            this.days = days & EVERY_DAY;
            this.from = from;
            this.to = to;
        }

        /** Whether it ends on the next day. */
        boolean isOvernight() {
            return to <= from;
        }

        boolean isOn(int weekday) {
            return on && (days >> weekday & 1) != 0;
        }

        Time with(boolean on) {
            return new Time(on, days, from, to);
        }

        Time with(int days) {
            return new Time(on, days, from, to);
        }

        Time between(int from, int to) {
            return new Time(on, days, from, to);
        }
    }

    private static volatile List<Time> sTimes;
    /** The answer last given, when it was, and until when it holds. */
    private static volatile long[] sAnswer = {0L, 0L, 0L};

    private FocusTimes() {}

    // --- Asked all the time -----------------------------------------------------------

    static boolean isOn() {
        return until() > 0L;
    }

    /** When focus by the clock ends, or 0 while there is none. */
    static long until() {
        List<Time> times = times();
        if (times.isEmpty()) return 0L;
        long now = System.currentTimeMillis();
        long[] answer = sAnswer;
        if (now >= answer[1] && now < answer[2]) return answer[0];
        long until = endFrom(now), change = until > 0L ? until : nextStart(times, now);
        sAnswer = new long[]{until, now, Math.min(now + HOLDS_MS, change > 0L ? change : Long.MAX_VALUE)};
        return until;
    }

    /** When focus that is on at this moment ends, or 0 if it is not, or was ended by hand. */
    static long endFrom(long at) {
        return at < Config.getLong(KEY_SKIP, 0L) ? 0L : endAt(times(), at);
    }

    /** When focus by the clock next begins or ends, or 0 if it never does. */
    static long nextChange() {
        long until = until();
        return until > 0L ? until
                : nextStart(times(), Math.max(System.currentTimeMillis(), Config.getLong(KEY_SKIP, 0L) - 1L));
    }

    /** Not again before the hours it is now are over. */
    static void skip() {
        long until = until();
        if (until == 0L) return;
        Config.putLong(KEY_SKIP, until);
        forget();
    }

    // --- By the clock -----------------------------------------------------------------

    /** Until when these have focus on without a gap at this moment, or 0. */
    static long endAt(List<Time> times, long now) {
        long at = now;
        for (int i = 0; i < LONGEST_CHAIN; i++) {
            long end = 0L;
            for (Time time : times) {
                // One that goes on past midnight began the day before.
                for (int day = -1; day <= 0; day++) {
                    if (!time.isOn(weekday(at, day)) || moment(at, day, time.from) > at) continue;
                    long to = moment(at, time.isOvernight() ? day + 1 : day, time.to);
                    if (to > at) end = Math.max(end, to);
                }
            }
            if (end == 0L) break;
            at = end;
        }
        return at == now ? 0L : at;
    }

    /** When the next one begins after this moment, or 0. */
    static long nextStart(List<Time> times, long now) {
        long next = 0L;
        for (Time time : times) {
            // The same time a week from now counts: it may have begun a minute ago.
            for (int day = 0; day <= 7; day++) {
                if (!time.isOn(weekday(now, day))) continue;
                long start = moment(now, day, time.from);
                if (start <= now) continue;
                if (next == 0L || start < next) next = start;
                break;
            }
        }
        return next;
    }

    private static int weekday(long now, int daysLater) {
        return day(now, daysLater).get(Calendar.DAY_OF_WEEK);
    }

    /** A minute of the day this many days later, also on days that are an hour longer or shorter. */
    private static long moment(long now, int daysLater, int minute) {
        Calendar day = day(now, daysLater);
        day.set(Calendar.HOUR_OF_DAY, minute / 60);
        day.set(Calendar.MINUTE, minute % 60);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        return day.getTimeInMillis();
    }

    private static Calendar day(long now, int daysLater) {
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(now);
        // From noon, which every day has just once.
        day.set(Calendar.HOUR_OF_DAY, 12);
        day.add(Calendar.DAY_OF_MONTH, daysLater);
        return day;
    }

    // --- Kept in the preferences ----------------------------------------------------------

    static List<Time> times() {
        List<Time> times = sTimes;
        if (times != null) return times;
        String stored = Config.getString(KEY, null);
        times = read(stored);
        // Too early in the process for preferences: try again on the next call.
        if (stored != null || Config.getAppContext() != null) sTimes = times;
        return times;
    }

    /** Put one in this place, at the end, or, with null, take that one out. */
    static void set(int index, Time time) {
        List<Time> next = new ArrayList<>(times());
        if (index >= next.size()) {
            if (time != null) next.add(time);
        } else if (time == null) {
            next.remove(index);
        } else {
            next.set(index, time);
        }
        sTimes = next;
        Config.putString(KEY, write(next));
        // Whoever changes the hours means them, also if one was ended by hand before.
        Config.putLong(KEY_SKIP, 0L);
        forget();
        QuietChats.follow();
    }

    private static void forget() {
        sAnswer = new long[]{0L, 0L, 0L};
    }

    static String write(List<Time> times) {
        StringBuilder out = new StringBuilder();
        for (Time time : times) {
            if (out.length() > 0) out.append(';');
            out.append(time.on ? 1 : 0).append(',').append(time.days).append(',').append(time.from)
                    .append(',').append(time.to);
        }
        return out.toString();
    }

    static List<Time> read(String stored) {
        List<Time> out = new ArrayList<>();
        if (stored == null) return out;
        for (String entry : stored.split(";")) {
            String[] parts = entry.split(",");
            try {
                int from = Integer.parseInt(parts[2]), to = Integer.parseInt(parts[3]);
                if (from < 0 || to < 0 || from >= DAY_MINUTES || to >= DAY_MINUTES) continue;
                out.add(new Time("1".equals(parts[0]), Integer.parseInt(parts[1]), from, to));
            } catch (RuntimeException ignored) {
                // keep what could be read
            }
        }
        return out;
    }

    // --- In words -----------------------------------------------------------------------

    /** "22:00 to 07:00", in the way the phone writes times. */
    static String hours(Context context, Time time) {
        return clock(context, time.from) + " to " + clock(context, time.to);
    }

    static String clock(Context context, int minute) {
        return DateFormat.getTimeFormat(context).format(new Date(moment(System.currentTimeMillis(), 0, minute)));
    }

    /** "Every day", "Monday to Friday", "Mon, Wed". */
    static String days(int days) {
        if (days == EVERY_DAY) return "Every day";
        if (days == WORKDAYS) return "Monday to Friday";
        if (days == WEEKEND) return "Weekend";
        if (days == 0) return "No days";
        String[] names = new DateFormatSymbols().getShortWeekdays();
        StringBuilder out = new StringBuilder();
        for (int weekday : week()) {
            if ((days >> weekday & 1) == 0) continue;
            if (out.length() > 0) out.append(", ");
            out.append(names[weekday]);
        }
        return out.toString();
    }

    /** The weekdays in the order the phone's calendar has them. */
    static int[] week() {
        int[] week = new int[7];
        int first = Calendar.getInstance().getFirstDayOfWeek();
        for (int i = 0; i < 7; i++) week[i] = (first - 1 + i) % 7 + 1;
        return week;
    }

    /** Whether any hours are set and switched on. */
    static boolean anyOn() {
        for (Time time : times()) if (time.on && time.days != 0) return true;
        return false;
    }

    /** What is set, for a button that leads to it. */
    static String summary(Context context) {
        Time only = null;
        int on = 0;
        for (Time time : times()) {
            if (!time.on || time.days == 0) continue;
            on++;
            only = time;
        }
        return on == 0 ? "Set hours" : on == 1 ? hours(context, only) : on + " set times";
    }
}
