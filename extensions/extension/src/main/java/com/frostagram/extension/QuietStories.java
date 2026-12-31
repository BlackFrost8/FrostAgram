package com.frostagram.extension;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who is left out of the story tray. A quiet person's picture is there while they have a
 * story that was not watched yet, leaves once it was, and comes back with the next one.
 * Who is quiet is decided in {@link QuietChats}, and whether a story was watched by
 * Instagram's own record on this phone. Someone whose stories were also muted in
 * Instagram has none that count as new: it shows those faded, at the end of the tray.
 *
 * Two switches do the same for people who are not quiet: one for the muted, one for
 * those whose stories were all watched.
 *
 * Instagram also puts people's highlights in the tray, after the stories. Their ids are not
 * an account's, so they only follow what counts for everybody: the switches and "Quiet everyone".
 *
 * Muted means gone: whatever they post, however it is watched, and in a peek too.
 *
 * Only the tray's list is shortened, not the stories themselves: a quiet person's
 * profile still shows theirs. {@link ShowStoriesButton} brings back for a while those left out
 * because their story was watched, but never someone muted or chosen to be quiet. They are
 * not counted either.
 *
 * The obfuscated types are only known to the Quiet stories patch, which rewrites the
 * stubs at the end of this class.
 */
public final class QuietStories {

    private QuietStories() {}

    /** The story viewer closes into the person's picture in the tray: leave it there until then. */
    private static final long AFTER_VIEWER_MS = 700L;

    private static volatile WeakReference<Object> sTray = new WeakReference<>(null);
    /** People to leave out whose story was watched since the tray was last on screen. */
    private static final Set<String> JUST_WATCHED = ConcurrentHashMap.newKeySet();

    /** How long a peek at the people left out lasts. */
    private static final long PEEK_MS = 5 * 60_000L;
    private static volatile long sPeekUntil;

    /** The entry that adds a story, while you have none of your own. */
    private static final String ADD = "add_to_story";

    /** The time of the last story the tray announced for a person, while it counts as new. */
    private static final Map<String, Long> ANNOUNCED = new ConcurrentHashMap<>();
    /** Those times of stories that never came, as "id=seconds", for as long as a story lasts. */
    private static final String NOTHING_MORE = "stories_nothing_more";
    private static final long STORY_S = 2 * 24 * 3600L;

    /** What the id of a highlight in the tray starts with. */
    private static final String HIGHLIGHT = "highlightRewind:";
    /** Instagram's ids count milliseconds from here, above their lowest 23 bits. */
    private static final long ID_EPOCH_MS = 1314220021721L;
    /** An id is made a few seconds after the time its post carries. */
    private static final long ID_LATE_S = 30L;

    /** What becomes of an entry: it stays, a peek shows it, or not even a peek does. */
    private static final int SHOWN = 0, PEEKABLE = 1, GONE = 2;
    private static volatile int sHidden, sOthers = -1;
    /** About as many people as fill the width of the screen. */
    private static final int ENOUGH = 4;
    private static final long ASK_MS = 600L;
    private static volatile boolean sAsking;
    /** At most this often in that time: enough for a few hundred people. */
    private static final int MAX_ASKS = 10;
    private static final long ASKS_MS = 3 * 60_000L;
    private static volatile int sAsked;
    private static volatile long sAskedSince = -ASKS_MS;
    /** Who the tray kept the last time it was counted. */
    private static volatile List<String> sLeft = new ArrayList<>();
    /** The other people in the list the tray was last given. */
    private static volatile List<WeakReference<Object>> sGiven = new ArrayList<>();

    // --- Called by the patched app ----------------------------------------------

    /** One picture or video of someone's story was watched. */
    public static void onStorySeen(String reel) {
        try {
            trace("seen " + kind(reel));
            if (reel != null && (isQuiet(reel) || Config.areWatchedStoriesHidden())) {
                JUST_WATCHED.add(reel);
            }
        } catch (Throwable ignored) {
            // the picture leaves with the tray's next update
        }
    }

    /** The tray is on screen again, as after closing the story viewer. */
    public static void onTrayResumed(Object tray) {
        if (tray == null) return;
        trace("resumed " + name(tray) + ", was " + name(sTray.get()) + ", just watched " + JUST_WATCHED.size());
        if (sTray.get() != tray) sTray = new WeakReference<>(tray);
        dropMuted();
        if (JUST_WATCHED.isEmpty()) return;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            JUST_WATCHED.clear();
            refresh();
        }, AFTER_VIEWER_MS);
    }

    /** The people the tray is about to show, without those to leave out. */
    public static List<?> onTray(List<?> people, Object session) {
        try {
            if (people == null) return null;
            String own = ownId(session);
            boolean muted = Config.areMutedStoriesHidden(), watched = Config.areWatchedStoriesHidden();
            List<Object> kept = null, peeked = null;
            int peekable = 0;
            for (int i = 0; i < people.size(); i++) {
                Object person = people.get(i);
                int place = placeOf(person, session, own, muted, watched);
                if (place == PEEKABLE) peekable++;
                if (place != SHOWN && kept == null) kept = new ArrayList<>(people.subList(0, i));
                if (place == GONE && peeked == null) peeked = new ArrayList<>(people.subList(0, i));
                if (place == SHOWN && kept != null) kept.add(person);
                if (place != GONE && peeked != null) peeked.add(person);
            }
            List<?> left = kept == null ? people : kept;
            count(peekable, people.size() - left.size(), left, own);
            List<?> given = !isPeeking() ? left : peeked == null ? people : peeked;
            trace("list of " + people.size() + ", kept " + given.size() + kinds(given, session) + ", peekable " + peekable
                    + ", just watched " + JUST_WATCHED.size() + ", peeking " + isPeeking() + ", watched off " + watched);
            remember(given, own);
            return given;
        } catch (Throwable t) {
            return people;
        }
    }

    private static void remember(List<?> given, String own) {
        List<WeakReference<Object>> others = new ArrayList<>();
        for (Object person : given) {
            String id = reelId(person);
            if (isOther(id, own)) others.add(new WeakReference<>(person));
        }
        sGiven = others;
    }

    /**
     * Muting someone marks them at once, but the tray keeps their picture until it next reads
     * its list. Have it do so if anyone it shows was muted since. Called on every layout pass.
     */
    static void dropMuted() {
        try {
            boolean muted = Config.areMutedStoriesHidden();
            for (WeakReference<Object> given : sGiven) {
                Object person = given.get();
                if (person == null || !isMuted(person)) continue;
                if (!muted && !isQuiet(reelId(person))) continue;
                // Asked for once: the next list is without them.
                sGiven = new ArrayList<>();
                refresh();
                return;
            }
        } catch (Throwable ignored) {
            // they leave with the tray's next update
        }
    }

    // --- Peeking at who was left out --------------------------------------------------

    /** How many people the tray leaves out now that a peek would show. */
    static int hiddenCount() {
        return sHidden;
    }

    /** How many others than you the tray keeps, or -1 before it was read. */
    static int othersCount() {
        return sOthers;
    }

    static boolean isPeeking() {
        return SystemClock.elapsedRealtime() < sPeekUntil;
    }

    /** Show the people left out for a while, or stop showing them. */
    static void setPeeking(boolean on) {
        final long until = on ? SystemClock.elapsedRealtime() + PEEK_MS : 0L;
        sPeekUntil = until;
        refresh();
        MessagesPage.updateSoon();
        if (on) new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (sPeekUntil == until) setPeeking(false);
        }, PEEK_MS);
    }

    /**
     * The tray's list comes by twice: as read from the store, then as given to the tray,
     * without the people left out the first time. That second list says nothing new.
     *
     * @param hidden how many of those left out a peek would show
     * @param out    how many are left out in all
     */
    private static void count(int hidden, int out, List<?> left, String own) {
        List<String> ids = new ArrayList<>();
        int others = 0;
        for (Object person : left) {
            String id = reelId(person);
            ids.add(id);
            if (isOther(id, own)) others++;
        }
        if (out == 0 && ids.equals(sLeft)) return;
        sLeft = ids;
        sHidden = hidden;
        sOthers = others;
        if (out > 0 && others < ENOUGH) more();
    }

    /**
     * Instagram gets the people further on when the tray is scrolled, a group at a time. With
     * most of them left out there is nothing to scroll: the tray would end in a waiting circle,
     * and a new story of someone in the next group would never show. So that is asked for here,
     * until enough people are left to scroll, or there are no more. Asking twice does nothing.
     */
    private static void more() {
        final Object tray = sTray.get();
        if (tray == null || sAsking) return;
        // Without a connection every answer is a failure, which must not be asked for forever.
        long now = SystemClock.elapsedRealtime();
        if (now - sAskedSince > ASKS_MS) {
            sAskedSince = now;
            sAsked = 0;
        }
        if (++sAsked > MAX_ASKS) return;
        sAsking = true;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            sAsking = false;
            try {
                if (sOthers < ENOUGH) loadMore(tray);
            } catch (Throwable ignored) {
                // the tray stays as long as it is
            }
        }, ASK_MS);
    }

    // --------------------------------------------------------------------------------

    private static int placeOf(Object person, Object session, String own, boolean muted, boolean watched) {
        String id = reelId(person);
        // Your own entry is also the button that adds a story.
        if (own == null || !isOther(id, own)) return SHOWN;
        boolean quiet = isQuiet(id);
        // First of all: watching a muted person's story from their profile must not bring them here.
        if ((quiet || muted) && isMuted(person)) return GONE;
        if (JUST_WATCHED.contains(id) || !(quiet || watched) || !isWatched(person, session)) return SHOWN;
        return QuietChats.isChosenPerson(id) ? GONE : PEEKABLE;
    }

    /**
     * Instagram's own check of whether everything in an entry was watched: it also colours the
     * ring, so that the ring and the tray always agree. Instagram only knows once it loaded what
     * is in the entry. After a restart it tells wrong in two cases:
     * <ul>
     *   <li>A highlight has no time until it is opened, and is new until then. How far it was
     *   watched before is in Instagram's record.</li>
     *   <li>The tray can announce a story the server then does not send. Watching all there is
     *   does not reach its time, so that time is remembered.</li>
     * </ul>
     */
    public static boolean onWatchedCheck(Object person, Object session, boolean watched) {
        try {
            String id = reelId(person);
            long time = lastTime(person);
            if (!QuietChats.isAccount(id)) {
                return watched || (id != null && id.startsWith(HIGHLIGHT) && time == 0
                        && isWatchedToTheEnd(mediaIds(person), watchedUntil(person, session)));
            }
            if (watched) {
                Long announced = ANNOUNCED.remove(id);
                if (announced != null && announced > time) remember(id, announced);
                return true;
            }
            if (time <= 0) return false;
            // The story announced did come: it is new, whatever was remembered.
            if (loadedUntil(person, session) >= time) {
                ANNOUNCED.remove(id);
                remember(id, 0L);
                return false;
            }
            ANNOUNCED.put(id, time);
            return time <= remembered(id);
        } catch (Throwable t) {
            return watched;
        }
    }

    /** Whether none of these pictures was posted after a time. Their ids hold when they were. */
    private static boolean isWatchedToTheEnd(List<?> ids, long until) {
        if (until <= 0 || ids == null || ids.isEmpty()) return false;
        for (Object id : ids) {
            long posted = ((Long.parseLong(String.valueOf(id).split("_")[0]) >> 23) + ID_EPOCH_MS) / 1000L;
            if (posted > until + ID_LATE_S) return false;
        }
        return true;
    }

    /** The time up to which a person is known to have nothing more, or 0. */
    private static long remembered(String id) {
        for (String entry : Config.getString(NOTHING_MORE, "").split(" ")) {
            if (entry.startsWith(id + "=")) return Long.parseLong(entry.substring(id.length() + 1));
        }
        return 0L;
    }

    /** Keep that time for a person, or with 0 forget what was kept. */
    private static synchronized void remember(String id, long time) {
        long known = remembered(id);
        if (time == 0 ? known == 0 : known >= time) return;
        StringBuilder kept = new StringBuilder(time == 0 ? "" : id + "=" + time);
        long gone = System.currentTimeMillis() / 1000L - STORY_S;
        for (String entry : Config.getString(NOTHING_MORE, "").split(" ")) {
            int at = entry.indexOf('=');
            if (at < 0 || entry.startsWith(id + "=") || Long.parseLong(entry.substring(at + 1)) < gone) continue;
            kept.append(kept.length() == 0 ? "" : " ").append(entry);
        }
        Config.putString(NOTHING_MORE, kept.toString());
    }

    /** Whether an entry is somebody else's: a person's stories, or their highlight. */
    private static boolean isOther(String id, String own) {
        return id != null && !id.equals(own) && !id.equals(ADD);
    }

    /** Whether an entry follows the rules for quiet people. Whose highlights they are is not known here. */
    private static boolean isQuiet(String id) {
        return QuietChats.isAccount(id) ? QuietChats.isQuietPerson(id) : QuietChats.isEveryone();
    }

    /** Have the tray read its list again, so that a change shows without a restart. */
    static void refresh() {
        final Object tray = sTray.get();
        if (tray == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                trace("refresh " + name(tray));
                refreshTray(tray);
            } catch (Throwable ignored) {
                // the change shows with the tray's next update
            }
        });
    }

    /** What happens to the tray, for the Debug bridge. Never says whose stories. */
    private static void trace(String what) {
        if (DebugBridge.isNetworkTraceEnabled()) Log.i("FrostTray", what);
    }

    /** How many entries of each kind, and how many of those were watched. */
    private static String kinds(List<?> people, Object session) {
        if (!DebugBridge.isNetworkTraceEnabled()) return "";
        java.util.TreeMap<String, Integer> kinds = new java.util.TreeMap<>();
        for (Object person : people) {
            String kind = kind(reelId(person)) + (isWatched(person, session) ? " watched" : " new");
            Integer n = kinds.get(kind);
            kinds.put(kind, n == null ? 1 : n + 1);
        }
        return " " + kinds;
    }

    /** A person's stories, or the kind of entry its id starts with. */
    private static String kind(String id) {
        if (id == null) return "nothing";
        if (QuietChats.isAccount(id)) return "a person";
        int end = id.indexOf(':');
        return end > 0 ? id.substring(0, end) : "an entry without a kind";
    }

    private static String name(Object tray) {
        return tray == null ? "none" : Integer.toHexString(System.identityHashCode(tray));
    }

    // --- Rewritten by the Quiet stories patch ------------------------------------------

    /** Whose stories an entry of the tray holds: an account id for a person's. */
    static String reelId(Object person) {
        return null;
    }

    /** Whether the person's stories were muted in Instagram. */
    static boolean isMuted(Object person) {
        return false;
    }

    /** Whether every story of an entry was watched, as corrected by {@link #onWatchedCheck}. */
    static boolean isWatched(Object person, Object session) {
        return false;
    }

    /** When the last story of an entry was posted, in seconds, or 0 as long as that is not known. */
    static long lastTime(Object person) {
        return 0L;
    }

    /** When the last story of an entry that is really there was posted, or 0 before any was loaded. */
    static long loadedUntil(Object person, Object session) {
        return 0L;
    }

    /** The ids of what the server says is in an entry. */
    static List<?> mediaIds(Object person) {
        return null;
    }

    /** Up to when the stories of an entry were watched, in seconds, or 0. */
    static long watchedUntil(Object person, Object session) {
        return 0L;
    }

    /** The account id of the person using the app. */
    static String ownId(Object session) {
        return null;
    }

    static void refreshTray(Object tray) {
    }

    /** Have the tray get its next group of people, if it has one and is not at it already. */
    static void loadMore(Object tray) {
    }
}
