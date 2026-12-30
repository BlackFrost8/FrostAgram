package com.frostagram.extension;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Asks for new stories while Messages is the main page. Instagram does so when its feed comes
 * back on screen, which it never does in Cold Cellar mode: the tray would keep what it was told
 * when the app started or even before, and someone whose old story was watched would stay left out of it
 * ({@link QuietStories}) after posting a new one, until the page was pulled down.
 *
 * Only while the page is on screen, and only when the last answer is a few minutes old.
 */
final class FreshStories {

    /** Coming back to the page asks again if the last time was longer ago than this. */
    static final long STALE_MS = 2 * 60_000L;
    /** Staying on the page asks this often. */
    static final long EVERY_MS = 5 * 60_000L;
    /** The story viewer closes into the tray first. */
    static final long SETTLE_MS = 1_500L;

    /** The tray was not ready, as while the app starts, or is under a story. */
    static final long RETRY_MS = 5_000L;

    /** Long ago, until a request is seen: the tray may still show what the app's last run got. */
    private static volatile long sAsked = SystemClock.elapsedRealtime() - STALE_MS;
    private static boolean sOnPage;
    /** Counts the visits, so that a check planned in an earlier one does nothing. */
    private static int sVisit;

    private FreshStories() {}

    /** The page is on screen, again or for the first time. */
    static void onPage() {
        sOnPage = true;
        plan(untilStale());
    }

    private static long untilStale() {
        return Math.max(SETTLE_MS, sAsked + STALE_MS - SystemClock.elapsedRealtime());
    }

    static void offPage() {
        sOnPage = false;
        sVisit++;
    }

    /** Called as each request starts, on any thread: Instagram asks by itself as it starts. */
    static void onRequest(String path) {
        if (path != null && path.contains("/feed/reels_tray")) asked();
    }

    /** Stories were just asked for, by this, by Instagram or by pulling the page down. */
    static void asked() {
        sAsked = SystemClock.elapsedRealtime();
    }

    private static void plan(long delay) {
        final int visit = ++sVisit;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!sOnPage || visit != sVisit) return;
            // Asked for in the meantime: not again so soon.
            if (SystemClock.elapsedRealtime() - sAsked < STALE_MS) {
                plan(untilStale());
                return;
            }
            Quoicouview.refreshStories();
            boolean missed = SystemClock.elapsedRealtime() - sAsked >= STALE_MS;
            plan(missed && !Config.isStoriesBlocked() ? RETRY_MS : EVERY_MS);
        }, delay);
    }
}
