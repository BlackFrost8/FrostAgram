package com.frostagram.extension;

import android.os.SystemClock;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

/**
 * How long the app was on screen today and in the six days before, for the card on the
 * Messages page. Only a number of milliseconds for each day is kept, on the phone.
 */
final class UsageClock {

    private static final String KEY_DAY = "usage_day";
    private static final String KEY_MS = "usage_ms";
    /** The days before, as "start:ms,start:ms" with the latest last. */
    private static final String KEY_PAST = "usage_past";
    static final int DAYS = 7;

    /** When the time not yet written down started, or -1 while the app is away. */
    private static long sSince = -1L;

    private UsageClock() {}

    static void onResumed() {
        resume(SystemClock.elapsedRealtime());
    }

    static void onPaused() {
        pause(System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    static long todayMs() {
        return today(System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    /** The last seven days, today last. */
    static long[] weekMs() {
        return week(System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    // --- The same with the time given ----------------------------------------------

    static synchronized void resume(long elapsed) {
        if (sSince < 0) sSince = elapsed;
    }

    static synchronized void pause(long now, long elapsed) {
        write(now, elapsed);
        sSince = -1L;
    }

    static synchronized long today(long now, long elapsed) {
        write(now, elapsed);
        return Config.getLong(KEY_DAY, 0L) == dayOf(now) ? Config.getLong(KEY_MS, 0L) : 0L;
    }

    private static void write(long now, long elapsed) {
        if (sSince < 0) return;
        long day = dayOf(now);
        // What was spent before midnight belongs to yesterday.
        long all = Math.max(0L, elapsed - sSince), spent = Math.max(0L, Math.min(all, now - day));
        sSince = elapsed;
        long last = Config.getLong(KEY_DAY, 0L), before = Config.getLong(KEY_MS, 0L);
        if (last != day) {
            long yesterday = dayBefore(now, 1);
            if (last == yesterday) before += all - spent;
            if (last > 0L && before > 0L) keep(last, before);
            if (last != yesterday && all > spent) keep(yesterday, all - spent);
            before = 0L;
            Config.putLong(KEY_DAY, day);
        }
        Config.putLong(KEY_MS, before + spent);
    }

    /** Add a finished day to the ones before, and let the oldest go. */
    private static void keep(long day, long ms) {
        String past = Config.getString(KEY_PAST, "");
        String[] days = past.isEmpty() ? new String[0] : past.split(",");
        StringBuilder out = new StringBuilder();
        for (int i = Math.max(0, days.length - (DAYS - 2)); i < days.length; i++) out.append(days[i]).append(',');
        Config.putString(KEY_PAST, out.append(day).append(':').append(ms).toString());
    }

    static synchronized long[] week(long now, long elapsed) {
        long[] week = new long[DAYS];
        week[DAYS - 1] = today(now, elapsed);
        Map<Long, Long> known = new HashMap<>();
        // A day the app was not opened on yet: the last one is not among the ones before.
        known.put(Config.getLong(KEY_DAY, 0L), Config.getLong(KEY_MS, 0L));
        for (String entry : Config.getString(KEY_PAST, "").split(",")) {
            int colon = entry.indexOf(':');
            if (colon < 1) continue;
            try {
                known.put(Long.parseLong(entry.substring(0, colon)), Long.parseLong(entry.substring(colon + 1)));
            } catch (NumberFormatException ignored) {
                // that day is left out
            }
        }
        for (int i = 1; i < DAYS; i++) {
            Long ms = known.get(dayBefore(now, i));
            week[DAYS - 1 - i] = ms == null ? 0L : ms;
        }
        return week;
    }

    /** The start of a day, in the phone's time zone. */
    private static long dayOf(long now) {
        return dayBefore(now, 0);
    }

    /** The start of the day that many days before; days with a clock change are not 24 hours long. */
    static long dayBefore(long now, int days) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(now);
        calendar.add(Calendar.DAY_OF_YEAR, -days);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }

    /** "24 min", "1 h 5 min". */
    static String describe(long ms) {
        long minutes = ms / 60_000L;
        if (minutes < 1) return "under a minute";
        if (minutes < 60) return minutes + " min";
        long rest = minutes % 60;
        return minutes / 60 + " h" + (rest == 0 ? "" : " " + rest + " min");
    }
}
