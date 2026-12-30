package com.frostagram.extension;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
     * A chat's activity time when it was last opened with read receipts hidden, oldest
     * first; null until loaded. Guarded by the class. See {@link #onSeen}.
     */
    private static Map<String, Long> sSeen;
    private static volatile WeakReference<Object> sInbox = new WeakReference<>(null);

    /** Whose inbox all of this is about. */
    private static volatile WeakReference<Object> sSession = new WeakReference<>(null);
    private static String sOwner;
    /** Counts the looks planned in {@link #plan}: only the last one matters. */
    private static int sPlan;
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
                    sRecent = new LinkedHashMap<>();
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
            int shown = 0;
            boolean notes = false;
            for (int i = 0; i < rows.size(); i++) {
                Object row = rows.get(i);
                if (Hiders.isNotesRow(row)) notes = true;
                Object key = threadKey(row);
                String id = key == null ? null : idOf(key);
                if (id != null && !recent.containsKey(id)) recent.put(id, describe(id, row));
                if (isHidden(id) || InboxHeader.isHidden(row)) {
                    if (kept == null) kept = new ArrayList<>(rows.subList(0, i));
                } else {
                    if (id != null) shown++;
                    if (kept != null) kept.add(row);
                }
            }
            remember(recent);
            sShown = isEveryone();
            if (kept != null) field.set(update, kept);
            MessagesPage.onInboxList(shown, notes);
        } catch (Throwable ignored) {
            // the list goes through as Instagram built it
        }
    }

    /**
     * Instagram is about to mark a chat as read. With read receipts hidden (Ghost
     * mode) that never happens and the chat stays unread, so a quiet one would never
     * leave the list: remember how far it was read instead. Every chat is remembered,
     * for when everyone is made quiet later.
     */
    public static void onSeen(String thread) {
        try {
            if (thread == null || !Ghost.hideDmSeen()) return;
            String id = IDS.get(thread);
            State state = id == null ? null : STATES.get(id);
            if (state == null || !remember(id, state.activity)) return;
            if (applies(id)) refresh();
        } catch (Throwable ignored) {
            // the chat stays in the list until it is answered
        }
    }

    // --- Rules --------------------------------------------------------------------

    /** Whether a chat is left out of the list: quiet, with nothing new in it. */
    static boolean isHidden(String id) {
        if (id == null || !applies(id)) return false;
        State state = STATES.get(id);
        if (state == null) return false;
        long seenAt = state.unread ? seenAt(id) : 0;
        return !state.unread || (seenAt > 0 && state.activity <= seenAt);
    }

    /** Whether the quiet rules apply to a chat: chosen, or everyone is quiet for now. */
    private static boolean applies(String id) {
        return isEveryone() || isQuiet(id);
    }

    /** Whether the quiet rules apply to a person, by account id. */
    static boolean isQuietPerson(String user) {
        return isAccount(user) && (isEveryone() || isQuiet("u:" + user));
    }

    /** Whether a person was made quiet by name, whatever "Quiet everyone" says. */
    static boolean isChosenPerson(String user) {
        return isAccount(user) && isQuiet("u:" + user);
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
            if (isHidden(id)) return true;
        }
        return false;
    }

    /** How many {@link #awayChats} are out of the list right now; asked on every layout pass. */
    static int awayCount() {
        int count = 0;
        for (String id : quiet().keySet()) {
            if (!isFresh(id)) count++;
        }
        if (!isEveryone()) return count;
        for (String id : sRecent.keySet()) {
            if (!isQuiet(id) && isHidden(id)) count++;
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
                if (isHidden(chat.id) && !away.containsKey(chat.id)) away.put(chat.id, chat);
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
        return state != null && state.unread && !isHidden(id);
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
        final Object inbox = sInbox.get();
        if (inbox == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                rebuild(inbox);
            } catch (Throwable ignored) {
                // the change shows with the inbox's next update
            }
        });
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

    private static synchronized long seenAt(String id) {
        Long at = seen().get(id);
        return at == null ? 0 : at;
    }

    /** Remember how far a chat was read; false when that was known already. */
    private static synchronized boolean remember(String id, long activity) {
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

    private static synchronized Map<String, Long> seen() {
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

    /** Whether the inbox's state has a search in progress. */
    static boolean isSearching(Object state) {
        return true;
    }

    static void rebuild(Object inbox) {
    }
}
