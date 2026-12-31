package com.frostagram.extension;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Quiet chats: people whose chat stays off the Messages tab until they send
 * something new, and leaves it again once that has been read or answered. Nobody is
 * blocked and nothing is sent to Instagram: messages arrive and notify as usual, and
 * only this phone's list is shorter. The chat itself stays reachable from a button on
 * the page ({@link QuietChatsButton}), the Messages search and the person's profile.
 *
 * Two hooks feed it. {@link #onThread} is called as Instagram builds a chat's row and
 * says whether that chat is unread, by Instagram's own check. {@link #onInboxList} is
 * called with the finished list of the inbox, just before it is drawn, and takes the
 * quiet rows out. Anything not understood is left in the list: showing a quiet chat
 * is a smaller mistake than losing a message.
 *
 * "Quiet everyone" applies the same rules to every chat, for a while of focus. It is
 * a switch of its own, which {@link FocusTimes} can turn as well: the list of chosen chats
 * stays as it was. The same people's stories follow in {@link QuietStories}.
 *
 * One can be let out of its jar in the cellar ({@link Jars}) by hand. It is in the list then until it is put back, or until
 * the page was left, for that chat or for anything else.
 *
 * The obfuscated types are only known to the Quiet chats patch, which rewrites the
 * stubs at the end of this class.
 */
public final class QuietChats {

    private QuietChats() {}

    private static final String KEY = "quiet_chats";
    private static final String KEY_EVERYONE = "quiet_everyone";
    private static final String KEY_EVERYONE_UNTIL = "quiet_everyone_until";
    private static final String KEY_SEEN = "quiet_seen";
    private static final String PICTURE = "com.instagram.common.typedurl.ImageUrl";
    private static final String RECIPIENT = "com.instagram.pendingmedia.model.recipients.PendingRecipient";
    /** How many of the inbox's chats the settings page offers. */
    private static final int MAX_RECENT = 200;
    /** How many opened chats are remembered with read receipts hidden. */
    private static final int MAX_SEEN = 500;

    /** Someone (or a group) from the inbox, as the settings page shows them. */
    static final class Chat {
        final String id;
        final String name;
        final String detail;

        Chat(String id, String name, String detail) {
            this.id = id;
            this.name = name;
            this.detail = detail;
        }
    }

    private static final class State {
        final boolean unread;
        final long activity;
        /** The chat's own title: a group's name or a nickname; may be empty. */
        final String title;

        State(boolean unread, long activity, String title) {
            this.unread = unread;
            this.activity = activity;
            this.title = title;
        }
    }

    /** Latest known state of every chat a row was built for, by chat id. */
    private static final Map<String, State> STATES = new ConcurrentHashMap<>();
    /** Instagram's thread id to our chat id. */
    private static final Map<String, String> IDS = new ConcurrentHashMap<>();
    /** The other way around: the thread a chat's row was last built from. */
    private static final Map<String, String> THREADS = new ConcurrentHashMap<>();
    /** Addresses of profile pictures by chat id. Kept in memory only. */
    private static final Map<String, String> PICTURES = new ConcurrentHashMap<>();
    /** The inbox's chats in list order. Kept in memory only. */
    private static volatile Map<String, Chat> sRecent = new LinkedHashMap<>();
    /** The quiet chats, replaced as a whole on every change; null until loaded. */
    private static volatile Map<String, Chat> sQuiet;
    /** Whether every chat is quiet for now; null until loaded. */
    private static volatile Boolean sEveryone;
    /** When that ends by itself, by the clock; 0 for not until switched off, -1 until loaded. */
    private static volatile long sEveryoneUntil = -1L;
    /**
     * A thread's activity time when it was last opened with read receipts hidden, oldest first; null
     * until loaded. Those from older versions are by chat. Guarded by SEEN. See {@link #onSeen}.
     */
    private static Map<String, Long> sSeen;
    /** For that alone: Instagram may ask while it holds locks of its own. */
    private static final Object SEEN = new Object();
    /** The threads opened with read receipts hidden since the app started. */
    private static final Set<String> OPENED = ConcurrentHashMap.newKeySet();
    /** Those of them that seem to be read further than is remembered, see {@link #settle}. */
    private static final Map<String, Pending> PENDING = new ConcurrentHashMap<>();
    private static final long SURE_MS = 2000L;

    private static final class Pending {
        final long activity, since;

        Pending(long activity, long since) {
            this.activity = activity;
            this.since = since;
        }
    }
    private static volatile WeakReference<Object> sInbox = new WeakReference<>(null);

    /** Whose inbox all of this is about. */
    private static volatile WeakReference<Object> sSession = new WeakReference<>(null);
    private static String sOwner;
    /** Counts the looks planned in {@link #plan}: only the last one matters. */
    private static int sPlan;
    /** The chats in the inbox's list as it was last built, in order, and those left out of it; null until then. */
    private static List<String> sIn;
    private static Set<String> sOut;
    /** Quiet ones let out by hand ({@link #letOut}). They are in the list although there is nothing new in them. */
    private static final Set<String> LET_OUT = ConcurrentHashMap.newKeySet();
    /** Whether everyone was quiet as the inbox was last built; null when it is being built again. */
    private static volatile Boolean sShown;

    // --- Called by the patched app ----------------------------------------------

    /** A row is being built for this session. The chats of another account do not belong to it. */
    public static void onSession(Object session) {
        try {
            if (session == null || sSession.get() == session) return;
            synchronized (QuietChats.class) {
                String owner = QuietStories.ownId(session);
                if (owner != null && sOwner != null && !owner.equals(sOwner)) {
                    STATES.clear();
                    IDS.clear();
                    THREADS.clear();
                    PICTURES.clear();
                    OPENED.clear();
                    PENDING.clear();
                    sAsked = 0;
                    sRecent = new LinkedHashMap<>();
                    sIn = null;
                    sOut = null;
                    LET_OUT.clear();
                    InboxHeader.forgetRequests();
                }
                if (owner != null) sOwner = owner;
                sSession = new WeakReference<>(session);
            }
        } catch (Throwable ignored) {
            // the lists hold both accounts' chats until the app closes
        }
    }

    /** A chat's row is being built. */
    public static void onThread(Object key, boolean unread, long activity, String title) {
        try {
            String id = idOf(key);
            if (id == null) return;
            STATES.put(id, new State(unread, activity, title));
            String thread = threadId(key);
            if (thread != null) {
                IDS.put(thread, id);
                THREADS.put(id, thread);
            }
        } catch (Throwable ignored) {
            // an unknown chat is never hidden
        }
    }

    // --- Chats the inbox has not loaded ---------------------------------------------------

    /** What loads the chats of an inbox page, for each of those there are, the latest first. */
    private static final List<WeakReference<Object>> LOADERS = new ArrayList<>();
    private static final int MOST_ASKED = 15;
    private static final long ASK_MS = 1200L;
    private static final AtomicBoolean ASKING = new AtomicBoolean();
    private static volatile int sAsked;

    /** Instagram makes something that loads the chats of an inbox page, and has yet to fill it in. */
    public static void onInboxLoader(Object loader) {
        synchronized (LOADERS) {
            LOADERS.removeIf(one -> one.get() == null);
            LOADERS.add(0, new WeakReference<>(loader));
        }
    }

    /**
     * Instagram loads older chats as the inbox is scrolled. With most of them kept quiet there is
     * nothing to scroll, and the button's list has no picture and no time for those further down.
     * So the next ones are asked for, page by page, until every quiet chat is known.
     */
    private static void askForMore() {
        if (sAsked >= MOST_ASKED || !isAnyUnknown() || !ASKING.compareAndSet(false, true)) return;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            ASKING.set(false);
            try {
                Object loader = loader();
                if (loader == null) return;
                // Each page that comes in has the list built again, and that asks for the next.
                sAsked++;
                loadMore(loader);
            } catch (Throwable ignored) {
                // they stay without a picture
            }
        }, ASK_MS);
    }

    private static boolean isAnyUnknown() {
        for (String id : quiet().keySet()) if (!STATES.containsKey(id)) return true;
        return false;
    }

    /** The one of the Messages page, not of the requests. */
    private static Object loader() {
        Object inbox = sInbox.get();
        if (inbox == null) return null;
        synchronized (LOADERS) {
            for (WeakReference<Object> one : LOADERS) {
                Object loader = one.get();
                try {
                    if (loader != null && inboxOf(loader) == inbox) return loader;
                } catch (Throwable ignored) {
                    // of a page that is gone
                }
            }
        }
        return null;
    }

    /** The inbox is about to build its list; kept to have it built again on demand. */
    public static void onInboxBuild(Object inbox) {
        if (inbox != null && sInbox.get() != inbox) sInbox = new WeakReference<>(inbox);
    }

    /**
     * The inbox's list is ready. While the user is searching, the same list carries
     * the results, and those are left alone: that is how a quiet chat is found again.
     */
    public static void onInboxList(Object update, Object state) {
        try {
            if (update == null) return;
            if (isSearching(state)) {
                MessagesPage.onSearch();
                return;
            }
            Field field = Quoicouview.updateList(update);
            if (field == null) return;
            @SuppressWarnings("unchecked")
            List<Object> rows = (List<Object>) field.get(update);
            if (rows == null) return;
            Map<String, Chat> recent = new LinkedHashMap<>();
            List<Object> kept = null;
            List<String> in = new ArrayList<>();
            Set<String> out = new HashSet<>();
            int shown = 0;
            boolean notes = false;
            for (int i = 0; i < rows.size(); i++) {
                Object row = rows.get(i);
                if (Hiders.isNotesRow(row)) notes = true;
                Object key = threadKey(row);
                String id = key == null ? null : idOf(key);
                if (id != null && !recent.containsKey(id)) recent.put(id, describe(id, row));
                boolean rests = isHidden(id);
                if (rests) out.add(id);
                else if (id != null) in.add(id);
                if (rests || InboxHeader.isHidden(row)) {
                    if (kept == null) kept = new ArrayList<>(rows.subList(0, i));
                } else {
                    if (id != null) shown++;
                    if (kept != null) kept.add(row);
                }
            }
            remember(recent);
            sShown = isEveryone();
            if (kept != null) field.set(update, kept);
            compare(in, out);
            MessagesPage.onInboxList(shown, notes);
            askForMore();
        } catch (Throwable ignored) {
            // the list goes through as Instagram built it
        }
    }

    /** Which chats left the list for the quiet ones since it was last built, or came back from there: that is shown. */
    private static synchronized void compare(List<String> in, Set<String> out) {
        List<String> before = sIn;
        Set<String> rested = sOut;
        sIn = in;
        sOut = out;
        if (before == null) return;
        List<String> gone = new ArrayList<>();
        for (String id : before) if (out.contains(id) && !gone.contains(id)) gone.add(id);
        String back = null;
        for (String id : in) if (back == null && rested.contains(id) && (isFresh(id) || LET_OUT.contains(id))) back = id;
        QuietFlight.onList(gone, back);
    }

    // --- In the jars --------------------------------------------------------------------------

    /** The chats left out of the list as it was last built, whoever wrote last first. */
    static List<String> resting() {
        Set<String> out;
        synchronized (QuietChats.class) {
            out = sOut;
        }
        final Map<String, Long> times = new HashMap<>();
        if (out != null) for (String id : out) times.put(id, activityOf(id));
        List<String> all = new ArrayList<>(times.keySet());
        Collections.sort(all, (a, b) -> {
            int order = Long.compare(times.get(b), times.get(a));
            return order != 0 ? order : a.compareTo(b);
        });
        return all;
    }

    /** When something last happened in a chat, by Instagram's clock, or 0 when that is not known. */
    static long activityOf(String id) {
        State state = STATES.get(id);
        return state == null ? 0L : state.activity;
    }

    /** Whether it is quiet, also while it is in the list for now. */
    static boolean isKept(String id) {
        return applies(id);
    }

    /** Whether the inbox has loaded it. */
    static boolean isKnown(String id) {
        return STATES.containsKey(id);
    }

    /** Its jar was tapped: it comes out, or goes back in when it was let out like that. False if it is out for something new. */
    static boolean tap(String id) {
        if (LET_OUT.remove(id)) {
            rebuildSoon();
            return true;
        }
        if (!rests(id) || !resting().contains(id)) return false;
        LET_OUT.add(id);
        rebuildSoon();
        return true;
    }

    /** The Messages page was left for another one, maybe for one of these chats: they go back into their jars. */
    static void onLeft() {
        if (LET_OUT.isEmpty()) return;
        LET_OUT.clear();
        rebuildSoon();
    }

    /**
     * Instagram is about to mark a chat as read. With read receipts hidden (Ghost mode) its
     * servers never hear of that and go on calling the chat unread: remember how far it was
     * read. Every chat is remembered, for when everyone is made quiet later.
     */
    public static void onSeen(String thread) {
        try {
            if (thread == null || !Ghost.hideDmSeen()) return;
            OPENED.add(thread);
            String id = IDS.get(thread);
            State state = id == null ? null : STATES.get(id);
            // The state is the one of the thread a row was last built from.
            if (state == null || !thread.equals(THREADS.get(id)) || !remember(thread, state.activity)) return;
            if (applies(id)) refresh();
        } catch (Throwable ignored) {
            // the chat stays in the list until it is answered
        }
    }

    /**
     * Instagram asks whether a chat is unread, and has this answer. One that was read with
     * read receipts hidden stays read until there is something new in it, or until the user
     * marks it as unread.
     */
    public static boolean isUnread(Object key, boolean unread, boolean marked, long activity) {
        try {
            if (marked) return unread;
            if (!unread && OPENED.isEmpty()) return false;
            String thread = threadId(key);
            if (unread) {
                if (thread != null) PENDING.remove(thread);
                return !wasRead(idOf(key), thread, activity);
            }
            // What comes in while a chat is open is read as well, and by now Instagram knows.
            if (thread != null && OPENED.contains(thread)) settle(thread, activity);
        } catch (Throwable ignored) {
            // Instagram's own answer
        }
        return unread;
    }

    /**
     * A chat is read this far, as it seems. Instagram sets its time and its latest message one after the
     * other, so for a moment that can seem so of a new message as well. Only what is still so after
     * a while is remembered, or that message would never show.
     */
    private static void settle(String thread, long activity) {
        if (activity <= seenAt("t:" + thread)) return;
        long now = SystemClock.elapsedRealtime();
        Pending before = PENDING.get(thread);
        if (before == null || before.activity != activity) {
            PENDING.put(thread, new Pending(activity, now));
            // Instagram asks again as it builds the list.
            new Handler(Looper.getMainLooper()).postDelayed(QuietChats::rebuildInbox, SURE_MS + 200L);
        } else if (now - before.since >= SURE_MS) {
            PENDING.remove(thread);
            remember(thread, activity);
        }
    }

    private static boolean wasRead(String id, String thread, long activity) {
        long seenAt = Math.max(id == null ? 0 : seenAt(id), thread == null ? 0 : seenAt("t:" + thread));
        return seenAt > 0 && activity <= seenAt;
    }

    // --- Rules --------------------------------------------------------------------

    /** Whether a chat is left out of the list: quiet, with nothing new in it, and not let out by hand. */
    static boolean isHidden(String id) {
        return rests(id) && !LET_OUT.contains(id);
    }

    /** Whether there is nothing new in a quiet chat. */
    private static boolean rests(String id) {
        if (id == null || !applies(id)) return false;
        State state = STATES.get(id);
        return state != null && (!state.unread || wasRead(id, threadOf(id), state.activity));
    }

    /** Whether the quiet rules apply to a chat: chosen, or everyone is quiet for now. */
    private static boolean applies(String id) {
        return isEveryone() || isQuiet(id);
    }

    /** Whether the quiet rules apply to a person, by account id. */
    static boolean isQuietPerson(String user) {
        return isAccount(user) && (isEveryone() || isQuiet("u:" + user));
    }

    /** Whether an id is an account's. Highlights, ads and shared stories have other kinds of ids. */
    static boolean isAccount(String user) {
        if (user == null || user.isEmpty()) return false;
        for (int i = 0; i < user.length(); i++) {
            if (user.charAt(i) < '0' || user.charAt(i) > '9') return false;
        }
        return true;
    }

    /**
     * What identifies a chat: the other person's account for a one-to-one chat, so
     * that it survives Instagram moving the conversation to a new thread, and the
     * thread for a group.
     */
    static String idOf(Object key) {
        if (key == null) return null;
        List<?> people = recipientIds(key);
        if (people != null && people.size() == 1 && people.get(0) != null) return "u:" + people.get(0);
        String thread = threadId(key);
        return thread == null ? null : "t:" + thread;
    }

    // --- Settings -------------------------------------------------------------------

    static int count() {
        return quiet().size();
    }

    static boolean isQuiet(String id) {
        return quiet().containsKey(id);
    }

    /** The quiet chats. */
    static List<Chat> quietChats() {
        return new ArrayList<>(quiet().values());
    }

    /** The chats seen in the inbox since the app started that are not quiet. */
    static List<Chat> recentChats() {
        List<Chat> out = new ArrayList<>();
        for (Chat chat : sRecent.values()) {
            if (!isQuiet(chat.id)) out.add(chat);
        }
        return out;
    }

    /** Whether {@link #awayChats} has any; asked on every layout pass. */
    static boolean hasAway() {
        if (count() > 0) return true;
        if (!isEveryone()) return false;
        for (String id : sRecent.keySet()) {
            if (rests(id)) return true;
        }
        return false;
    }

    /** How many {@link #awayChats} have nothing new in them; asked on every layout pass. */
    static int awayCount() {
        int count = 0;
        for (String id : quiet().keySet()) {
            if (!isFresh(id)) count++;
        }
        if (!isEveryone()) return count;
        for (String id : sRecent.keySet()) {
            if (!isQuiet(id) && rests(id)) count++;
        }
        return count;
    }

    /**
     * The chats kept off the Messages tab: the chosen ones, also while a new message has one
     * back there, and those only hidden because everyone is quiet. The latest first; those
     * the inbox has not loaded yet follow, by name.
     */
    static List<Chat> awayChats() {
        Map<String, Chat> away = new LinkedHashMap<>(quiet());
        if (isEveryone()) {
            for (Chat chat : sRecent.values()) {
                if (rests(chat.id) && !away.containsKey(chat.id)) away.put(chat.id, chat);
            }
        }
        // Rows are built while this sorts: every time is read once.
        final Map<String, Long> times = new HashMap<>();
        for (String id : away.keySet()) {
            State state = STATES.get(id);
            times.put(id, state == null ? Long.MIN_VALUE : state.activity);
        }
        List<Chat> out = new ArrayList<>(away.values());
        Collections.sort(out, (a, b) -> {
            int order = Long.compare(times.get(b.id), times.get(a.id));
            return order != 0 ? order : String.valueOf(a.name).compareToIgnoreCase(String.valueOf(b.name));
        });
        return out;
    }

    /** Whether a chat has something new in it, and so is in the inbox. */
    static boolean isFresh(String id) {
        State state = STATES.get(id);
        return state != null && state.unread && !rests(id);
    }

    /** Instagram's thread of a chat, or null for a person's that no row was built for yet. */
    static String threadOf(String id) {
        if (id.startsWith("t:")) return id.substring(2);
        return THREADS.get(id);
    }

    /** Where the picture of a chat is, its first person's for a group; null when not known. */
    static String pictureOf(String id) {
        return PICTURES.get(id);
    }

    static boolean isEveryone() {
        return isEveryoneByHand() || FocusTimes.isOn();
    }

    private static boolean isEveryoneByHand() {
        Boolean everyone = sEveryone;
        if (everyone == null) {
            everyone = Config.getBlocked(KEY_EVERYONE, false);
            // Too early in the process for preferences: try again on the next call.
            if (Config.getAppContext() != null) sEveryone = everyone;
        }
        long until = everyone ? byHandUntil() : 0L;
        if (until > 0L && System.currentTimeMillis() >= until) {
            setEveryone(false, 0L);
            return false;
        }
        return everyone;
    }

    /** By hand. Off also ends the set hours it may be right now, but not the next ones. */
    static void setEveryone(boolean on) {
        if (!on) FocusTimes.skip();
        setEveryone(on, 0L);
    }

    /** For a while of focus: it ends by itself after that long, also when the app was closed. */
    static void setEveryoneFor(long ms) {
        setEveryone(true, System.currentTimeMillis() + ms);
        plan();
    }

    /**
     * Focus begins and ends by the clock, whoever is looking: have the page show it if it does not
     * yet, and look again at the next change. Called as the app comes to the front, too: its timers
     * stand still while the phone sleeps and are gone after a restart.
     */
    static void follow() {
        try {
            // Asking comes first: that may end one that is over.
            boolean everyone = isEveryone();
            Boolean shown = sShown;
            if (shown != null && shown != everyone) {
                sShown = null;
                refresh();
                MessagesPage.updateSoon();
            }
            plan();
        } catch (Throwable ignored) {
            // the change shows with the inbox's next update
        }
    }

    private static void plan() {
        final int plan = ++sPlan;
        long byHand = isEveryoneByHand() ? byHandUntil() : 0L, byClock = FocusTimes.nextChange();
        long next = byHand == 0L ? byClock : byClock == 0L ? byHand : Math.min(byHand, byClock);
        if (next == 0L) return;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (plan == sPlan) follow();
        }, Math.max(0L, next - System.currentTimeMillis()) + 500L);
    }

    /** When everyone stops being quiet, or 0 if that is up to the user. */
    static long everyoneUntil() {
        if (!isEveryoneByHand()) return FocusTimes.until();
        long until = byHandUntil();
        // Set hours may take over from there.
        return until == 0L ? 0L : Math.max(until, FocusTimes.endFrom(until));
    }

    /** When focus that was turned on by hand ends, or 0. */
    private static long byHandUntil() {
        long until = sEveryoneUntil;
        if (until < 0L) {
            until = Config.getLong(KEY_EVERYONE_UNTIL, 0L);
            if (Config.getAppContext() != null) sEveryoneUntil = until;
        }
        return until;
    }

    private static void setEveryone(boolean on, long until) {
        sEveryone = on;
        sEveryoneUntil = until;
        sShown = null;
        Config.putBoolean(KEY_EVERYONE, on);
        Config.putLong(KEY_EVERYONE_UNTIL, until);
        refresh();
        MessagesPage.updateSoon();
    }

    static synchronized void setQuiet(Chat chat, boolean on) {
        Map<String, Chat> next = new LinkedHashMap<>(quiet());
        if (on) next.put(chat.id, chat);
        else next.remove(chat.id);
        sQuiet = next;
        save(next);
        refresh();
    }

    /** Have the inbox and the stories built again, so that a change shows without a restart. */
    static void refresh() {
        QuietStories.refresh();
        rebuildSoon();
    }

    private static void rebuildSoon() {
        if (sInbox.get() != null) new Handler(Looper.getMainLooper()).post(QuietChats::rebuildInbox);
    }

    private static void rebuildInbox() {
        try {
            Object inbox = sInbox.get();
            if (inbox != null) rebuild(inbox);
        } catch (Throwable ignored) {
            // the change shows with the inbox's next update
        }
    }

    private static Map<String, Chat> quiet() {
        Map<String, Chat> loaded = sQuiet;
        return loaded != null ? loaded : load();
    }

    private static synchronized Map<String, Chat> load() {
        if (sQuiet != null) return sQuiet;
        Map<String, Chat> out = new LinkedHashMap<>();
        String stored = Config.getString(KEY, null);
        if (stored != null) {
            try {
                JSONArray list = new JSONArray(stored);
                for (int i = 0; i < list.length(); i++) {
                    JSONObject entry = list.getJSONObject(i);
                    String id = entry.getString("id");
                    out.put(id, new Chat(id, entry.optString("name"), entry.optString("detail")));
                }
            } catch (Throwable ignored) {
                // keep what could be read
            }
        }
        // Too early in the process for preferences: try again on the next call.
        if (stored == null && Config.getAppContext() == null) return out;
        sQuiet = out;
        return out;
    }

    private static synchronized void save(Map<String, Chat> chats) {
        try {
            JSONArray list = new JSONArray();
            for (Chat chat : chats.values()) {
                list.put(new JSONObject().put("id", chat.id).put("name", chat.name)
                        .put("detail", chat.detail));
            }
            Config.putString(KEY, list.toString());
        } catch (Throwable ignored) {
            // the choice still holds until the app closes
        }
    }

    private static long seenAt(String id) {
        synchronized (SEEN) {
            Long at = seen().get(id);
            return at == null ? 0 : at;
        }
    }

    /** Remember how far a thread was read; false when that was known already. */
    private static boolean remember(String thread, long activity) {
        synchronized (SEEN) {
            return keep("t:" + thread, activity);
        }
    }

    private static boolean keep(String id, long activity) {
        Map<String, Long> seen = seen();
        if (activity <= seenAt(id)) return false;
        seen.remove(id);
        seen.put(id, activity);
        Iterator<String> oldest = seen.keySet().iterator();
        while (seen.size() > MAX_SEEN) {
            oldest.next();
            oldest.remove();
        }
        try {
            JSONArray list = new JSONArray();
            for (Map.Entry<String, Long> entry : seen.entrySet()) {
                list.put(new JSONObject().put("id", entry.getKey()).put("at", entry.getValue().longValue()));
            }
            Config.putString(KEY_SEEN, list.toString());
        } catch (Throwable ignored) {
            // known until the app closes
        }
        return true;
    }

    private static Map<String, Long> seen() {
        if (sSeen != null) return sSeen;
        Map<String, Long> out = new LinkedHashMap<>();
        String stored = Config.getString(KEY_SEEN, null);
        if (stored != null) {
            try {
                JSONArray list = new JSONArray(stored);
                for (int i = 0; i < list.length(); i++) {
                    JSONObject entry = list.getJSONObject(i);
                    out.put(entry.getString("id"), entry.optLong("at"));
                }
            } catch (Throwable ignored) {
                // keep what could be read
            }
        }
        if (stored == null && Config.getAppContext() == null) return out;
        sSeen = out;
        return out;
    }

    /** Put this list's chats first, then those seen earlier (another inbox folder). */
    private static void remember(Map<String, Chat> latest) {
        if (latest.isEmpty()) return;
        for (Map.Entry<String, Chat> entry : sRecent.entrySet()) {
            if (latest.size() >= MAX_RECENT) break;
            if (!latest.containsKey(entry.getKey())) latest.put(entry.getKey(), entry.getValue());
        }
        sRecent = latest;
    }

    // --- Names ------------------------------------------------------------------------

    private static volatile Field sRecipients;

    private static Chat describe(String id, Object row) {
        List<String> names = new ArrayList<>();
        String username = null;
        try {
            for (Object person : recipients(shareTarget(row))) {
                username = username(person);
                if (names.isEmpty()) rememberPicture(id, person);
                String name = fullName(person);
                if (name == null || name.trim().isEmpty()) name = username;
                if (name != null && !name.isEmpty()) names.add(name);
            }
        } catch (Throwable ignored) {
            // listed without a name
        }
        State state = STATES.get(id);
        return label(id, state == null ? null : state.title, names, username);
    }

    private static volatile Field sPicture;
    private static volatile Method sAddress;

    private static void rememberPicture(String id, Object person) {
        try {
            if (sPicture == null) {
                for (Field field : person.getClass().getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || !PICTURE.equals(field.getType().getName())) continue;
                    field.setAccessible(true);
                    sAddress = field.getType().getMethod("getUrl");
                    sPicture = field;
                    break;
                }
            }
            Object picture = sPicture == null ? null : sPicture.get(person);
            Object address = picture == null ? null : sAddress.invoke(picture);
            if (address instanceof String) PICTURES.put(id, (String) address);
        } catch (Throwable ignored) {
            // listed without a picture
        }
    }

    /** Named as in the inbox, by the chat's title, or by its people when it has none. */
    static Chat label(String id, String title, List<String> names, String username) {
        boolean titled = title != null && !title.trim().isEmpty();
        if (id.startsWith("u:")) {
            boolean known = username != null && !username.isEmpty();
            return new Chat(id, titled ? title : names.isEmpty() ? "Instagram user" : names.get(0),
                    known ? "@" + username : "");
        }
        if (titled) return new Chat(id, title, "Group chat");
        if (names.isEmpty()) return new Chat(id, "Group chat", "");
        StringBuilder people = new StringBuilder();
        int shown = Math.min(names.size(), 3);
        for (int i = 0; i < shown; i++) {
            if (i > 0) people.append(", ");
            people.append(names.get(i));
        }
        if (names.size() > shown) people.append(" and ").append(names.size() - shown).append(" more");
        return new Chat(id, people.toString(), "Group chat");
    }

    /** The people of a share target: its one list of recipients. */
    private static List<?> recipients(Object target) throws IllegalAccessException {
        if (target == null) return new ArrayList<>();
        Field known = sRecipients;
        if (known != null) {
            List<?> people = (List<?>) known.get(target);
            return people == null ? new ArrayList<>() : people;
        }
        for (Field field : target.getClass().getDeclaredFields()) {
            if (!List.class.isAssignableFrom(field.getType()) || Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            List<?> people = (List<?>) field.get(target);
            if (people == null || people.isEmpty() || people.get(0) == null) continue;
            if (RECIPIENT.equals(people.get(0).getClass().getName())) {
                sRecipients = field;
                return people;
            }
        }
        return new ArrayList<>();
    }

    // --- Rewritten by the Quiet chats patch ------------------------------------------

    /** The thread key of an inbox row, or null when the row is not a chat. */
    static Object threadKey(Object row) {
        return null;
    }

    /** The share target of an inbox row, which carries the people's names. */
    static Object shareTarget(Object row) {
        return null;
    }

    static String threadId(Object key) {
        return null;
    }

    /** The account ids of the other people in a chat. */
    static List<?> recipientIds(Object key) {
        return null;
    }

    static String fullName(Object recipient) {
        return null;
    }

    static String username(Object recipient) {
        return null;
    }

    /** The inbox that something from {@link #onInboxLoader} loads chats for. */
    static Object inboxOf(Object loader) {
        return null;
    }

    /** Ask for the next page of chats. False if one is on its way already, or there is none. */
    static boolean loadMore(Object loader) {
        return false;
    }

    /** Whether the inbox's state has a search in progress. */
    static boolean isSearching(Object state) {
        return true;
    }

    static void rebuild(Object inbox) {
    }
}
