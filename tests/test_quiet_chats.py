#!/usr/bin/env python3
"""Exercise the shipped quiet-chat and story rules on a plain JVM; no SDK needed."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "extensions/extension/src/main/java/com/frostagram/extension"

# What the Quiet chats patch writes into the stubs, against the harness's own types.
BRIDGES = {
    "static Object threadKey(Object row)": "row instanceof Harness.Row ? ((Harness.Row) row).key : null",
    "static Object shareTarget(Object row)": "row instanceof Harness.Row ? ((Harness.Row) row).target : null",
    "static String threadId(Object key)": "((Harness.Key) key).thread",
    "static List<?> recipientIds(Object key)": "((Harness.Key) key).people",
    "static String fullName(Object recipient)":
        "((com.instagram.pendingmedia.model.recipients.PendingRecipient) recipient).fullName",
    "static String username(Object recipient)":
        "((com.instagram.pendingmedia.model.recipients.PendingRecipient) recipient).username",
    "static boolean isSearching(Object state)": "((Harness.Inbox) state).searching",
    "static Object inboxOf(Object loader)": "((Harness.Loader) loader).inbox",
    "static boolean loadMore(Object loader)": "((Harness.Loader) loader).more()",
}
STORY_BRIDGES = {
    "static String reelId(Object person)": "((Harness.Reel) person).id",
    "static boolean isMuted(Object person)": "((Harness.Reel) person).muted",
    "static boolean isWatched(Object person, Object session)": "onWatchedCheck(person, session, ((Harness.Reel) person).watched)",
    "static long loadedUntil(Object person, Object session)": "((Harness.Reel) person).loaded",
    "static List<?> mediaIds(Object person)": "((Harness.Reel) person).ids",
    "static long lastTime(Object person)": "((Harness.Reel) person).time",
    "static long watchedUntil(Object person, Object session)": "((Harness.Reel) person).until",
    "static String ownId(Object session)": "(String) session",
}

HARNESS = r'''
package com.frostagram.extension;
import com.instagram.pendingmedia.model.recipients.PendingRecipient;
import java.util.*;
public class Harness {
    static class Key { String thread; List<String> people;
        Key(String thread, String... people) { this.thread = thread; this.people = Arrays.asList(people); } }
    static class Target { List<Object> empty = new ArrayList<>(); List<Object> people = new ArrayList<>(); }
    static class Row { Key key; Target target = new Target(); String text;
        Row(Key key, String... names) { this.key = key; text = key.thread;
            for (String name : names) target.people.add(new PendingRecipient(name, name.toLowerCase())); } }
    static class Update { final List<Object> rows; Update(Object... rows) { this.rows = new ArrayList<>(Arrays.asList(rows)); } }
    static class Heading { int waiting; Heading(int waiting) { this.waiting = waiting; } }
    static class Actions { int opened; boolean gone; void open() { if (gone) throw new IllegalStateException(); opened++; } }
    static class Inbox { boolean searching; int rebuilt; }
    /** Has one more chat on each page. */
    static class Loader { final Object inbox; final Row[] pages; int asked;
        Loader(Object inbox, Row... pages) { this.inbox = inbox; this.pages = pages; }
        boolean more() { if (++asked > pages.length) return false; Row row = pages[asked - 1];
            QuietChats.onThread(row.key, false, 100 - asked, ""); QuietChats.onInboxList(new Update(row), INBOX); return true; } }

    /** With everything quiet nobody scrolls, so the chats further down are asked for. */
    static void further() throws Exception {
        restart();
        Row dora = new Row(new Key("700", "7"), "Dora"), emil = new Row(new Key("800", "8"), "Emil"), fay = new Row(new Key("900", "5"), "Fay");
        QuietChats.setQuiet(new QuietChats.Chat("u:8", "Emil", ""), true);
        Loader requests = new Loader(new Object(), dora), chats = new Loader(INBOX, dora, emil, fay);
        QuietChats.onInboxList(new Update(ANNA_ROW), INBOX);
        check("nothing to ask", QuietChats.pictureOf("u:8") == null);
        QuietChats.onInboxLoader(requests);
        QuietChats.onInboxLoader(chats);
        QuietChats.onInboxList(new Update(ANNA_ROW), INBOX);
        check("asked until he is known, and not of the requests: " + chats.asked, chats.asked == 2 && requests.asked == 0);
        QuietChats.onInboxList(new Update(ANNA_ROW), INBOX);
        check("everybody is known", chats.asked == 2);
        QuietChats.setQuiet(new QuietChats.Chat("u:77", "Gone", ""), true);
        for (int i = 0; i < 40; i++) QuietChats.onInboxList(new Update(ANNA_ROW), INBOX);
        check("not for ever: " + chats.asked, chats.asked > 3 && chats.asked <= 15);
        QuietChats.setQuiet(new QuietChats.Chat("u:77", "Gone", ""), false);
        QuietChats.setQuiet(new QuietChats.Chat("u:8", "Emil", ""), false);
    }
    static class Reel { String id; boolean watched, muted; long time, until, loaded; List<String> ids; Reel(String id) { this.id = id; } public String toString() { return id; } }
    static class Tray { int refreshed, asked; }
    static List<?> tray(Reel... reels) { return QuietStories.onTray(Arrays.asList((Object[]) reels), "9"); }

    static final Inbox INBOX = new Inbox();
    static final Key ANNA = new Key("100", "1"), BEN = new Key("200", "2"), GROUP = new Key("300", "1", "2", "3", "4");
    static final Row ANNA_ROW = new Row(ANNA, "Anna"), BEN_ROW = new Row(BEN, "Ben"),
            GROUP_ROW = new Row(GROUP, "Anna", "Ben", "Cleo", "Dan");
    static final String HEADER = "search bar";

    static List<Object> show(Object... rows) {
        Update update = new Update(rows);
        QuietChats.onInboxBuild(INBOX);
        QuietChats.onInboxList(update, INBOX);
        return update.rows;
    }
    static List<Object> inbox() { return show(HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW); }
    static void expect(String what, Object actual, Object... rows) {
        if (!actual.equals(Arrays.asList(rows))) throw new AssertionError(what + ": " + actual);
    }
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    static QuietChats.Chat find(String name) {
        for (QuietChats.Chat chat : QuietChats.recentChats()) if (chat.name.equals(name)) return chat;
        throw new AssertionError("not offered: " + name);
    }
    /** What a restart does: everything but the stored choice is gone. */
    static void restart() throws Exception {
        for (String name : new String[]{"STATES", "IDS"}) {
            java.lang.reflect.Field f = QuietChats.class.getDeclaredField(name); f.setAccessible(true);
            ((Map<?, ?>) f.get(null)).clear();
        }
        java.lang.reflect.Field opened = QuietChats.class.getDeclaredField("OPENED"); opened.setAccessible(true);
        ((Set<?>) opened.get(null)).clear();
        java.lang.reflect.Field pending = QuietChats.class.getDeclaredField("PENDING"); pending.setAccessible(true);
        ((Map<?, ?>) pending.get(null)).clear();
        java.lang.reflect.Field until = QuietChats.class.getDeclaredField("sEveryoneUntil"); until.setAccessible(true); until.setLong(null, -1L);
        for (String name : new String[]{"sQuiet", "sEveryone", "sSeen"}) {
            java.lang.reflect.Field f = QuietChats.class.getDeclaredField(name); f.setAccessible(true); f.set(null, null);
        }
        java.lang.reflect.Field times = FocusTimes.class.getDeclaredField("sTimes"); times.setAccessible(true); times.set(null, null);
        java.lang.reflect.Field answer = FocusTimes.class.getDeclaredField("sAnswer"); answer.setAccessible(true); answer.set(null, new long[3]);
    }

    static void everyone() throws Exception {
        QuietChats.onThread(ANNA, false, 100, "");
        QuietChats.onThread(BEN, true, 110, "");
        QuietChats.onThread(GROUP, false, 120, "");
        inbox();
        QuietChats.setQuiet(find("Anna"), true);
        int before = INBOX.rebuilt;
        QuietChats.setEveryone(true);
        check("focus shows at once", INBOX.rebuilt == before + 1);
        expect("focus: only what is new stays", inbox(), HEADER, BEN_ROW);
        QuietChats.onThread(BEN, false, 110, "");
        expect("focus: read, gone", inbox(), HEADER);
        QuietChats.onThread(GROUP, true, 130, "");
        expect("focus: a group's new message shows", inbox(), HEADER, GROUP_ROW);
        INBOX.searching = true;
        expect("focus: search finds everyone", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        INBOX.searching = false;
        check("focus leaves the list alone", QuietChats.count() == 1 && !QuietChats.isQuiet("u:2"));

        // Read receipts hidden, for someone who is not on the list.
        Ghost.on = true;
        QuietChats.onSeen("300");
        expect("focus, receipts hidden: gone once opened", inbox(), HEADER);
        restart();
        QuietChats.onThread(ANNA, false, 100, "");
        QuietChats.onThread(BEN, false, 110, "");
        QuietChats.onThread(GROUP, true, 130, "");
        expect("focus and what was opened survive a restart", inbox(), HEADER);
        QuietChats.onThread(GROUP, true, 140, "");
        expect("focus, receipts hidden: back with the next message", inbox(), HEADER, GROUP_ROW);
        Ghost.on = false;

        QuietChats.setEveryone(false);
        expect("focus off: back to the list", inbox(), HEADER, BEN_ROW, GROUP_ROW);
        QuietChats.setQuiet(QuietChats.quietChats().get(0), false);
        expect("nobody quiet again", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
    }

    /** The thread as Instagram asks it: its own answer, and then what the extension makes of that. */
    static boolean unread(Key key, boolean instagram, long activity) { return QuietChats.isUnread(key, instagram, false, activity); }

    /** Read with read receipts hidden: Instagram's servers go on calling it unread, but not this phone. */
    static void privately() throws Exception {
        QuietChats.onThread(ANNA, true, 1000, "");
        QuietChats.onThread(BEN, false, 1010, "");
        inbox();
        QuietChats.setQuiet(find("Anna"), true);
        Ghost.on = true;
        check("new", unread(ANNA, true, 1000));
        expect("a quiet chat with something new", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        QuietChats.onSeen("100");
        check("read", !unread(ANNA, true, 1000));
        expect("gone once read", inbox(), HEADER, BEN_ROW, GROUP_ROW);

        // Another one comes in while the chat is open. Instagram marks that by itself.
        check("the next one is new", unread(ANNA, true, 1020));
        QuietChats.onThread(ANNA, true, 1020, "");
        check("until it is marked", !unread(ANNA, false, 1020));
        QuietChats.onThread(ANNA, false, 1020, "");
        android.os.SystemClock.now += 2500;
        check("and still is", !unread(ANNA, false, 1020));
        expect("read as it came in", inbox(), HEADER, BEN_ROW, GROUP_ROW);
        restart();
        check("still read after a restart, whatever the servers say", !unread(ANNA, true, 1020));
        check("marked as unread by hand", QuietChats.isUnread(ANNA, true, true, 1020));
        check("new again", unread(ANNA, true, 1030));

        // Instagram sets the time of a new message a moment before the message itself.
        QuietChats.onSeen("100");
        QuietChats.onThread(ANNA, true, 1030, "");
        QuietChats.onSeen("100");
        int before = INBOX.rebuilt;
        check("not there yet", !unread(ANNA, false, 1035));
        check("looked at again soon", INBOX.rebuilt == before + 1);
        check("now it is, and new", unread(ANNA, true, 1035));
        android.os.SystemClock.now += 60000;
        check("whatever it seemed", unread(ANNA, true, 1035));
        check("a chat's own answer", !unread(ANNA, false, 1036));
        android.os.SystemClock.now += 1000;
        check("too early to be sure", !unread(ANNA, false, 1036) && unread(ANNA, true, 1036));

        // The same person writes to another account of the user, in a chat of its own.
        Key other = new Key("555", "1");
        check("another chat with the same person", QuietChats.idOf(other).equals(QuietChats.idOf(ANNA)) && unread(other, true, 900));
        QuietChats.onThread(other, true, 900, "");
        QuietChats.onSeen("100");
        check("reading one is not reading the other", unread(other, true, 900));
        QuietChats.onThread(ANNA, true, 1036, "");

        // Opened from a notification, before the inbox knew the chat.
        QuietChats.onSeen("200");
        check("Instagram's own answer", !unread(BEN, false, 1015));
        android.os.SystemClock.now += 2500;
        check("the same", !unread(BEN, false, 1015));
        check("not one that was never opened", !unread(GROUP, false, 1005));
        restart();
        check("read as well", !unread(BEN, true, 1010));
        check("that one is new", unread(GROUP, true, 1005));

        // Written down by an older version: by person.
        Config.putString("quiet_seen", new org.json.JSONArray().put(new org.json.JSONObject().put("id", "u:1").put("at", 2000L)).toString());
        java.lang.reflect.Field seen = QuietChats.class.getDeclaredField("sSeen"); seen.setAccessible(true); seen.set(null, null);
        check("still known", !unread(ANNA, true, 2000) && unread(ANNA, true, 2001));
        QuietChats.onSeen("200");
        QuietChats.onThread(BEN, true, 1016, "");
        QuietChats.onSeen("200");

        Ghost.on = false;
        QuietChats.onSeen("300");
        check("with read receipts Instagram knows", !unread(GROUP, false, 1040));
        restart();
        check("and is believed", unread(GROUP, true, 1040));
        check("what was read before stays read", !unread(BEN, true, 1010));
        check("nothing known", QuietChats.isUnread(null, true, false, 5) && !QuietChats.isUnread(null, false, false, 5));
        QuietChats.setQuiet(QuietChats.quietChats().get(0), false);
        for (Key key : new Key[]{ANNA, BEN, GROUP}) QuietChats.onThread(key, false, 1050, "");
        inbox();
    }

    static void stories() {
        Reel own = new Reel("9"), anna = new Reel("1"), ben = new Reel("2"), highlight = new Reel("highlight:5");
        own.watched = ben.watched = highlight.watched = true;
        Tray tray = new Tray();
        expect("nobody quiet: the tray is untouched", tray(own, anna, ben, highlight), own, anna, ben, highlight);
        QuietChats.setQuiet(find("Anna"), true);
        QuietStories.onTrayResumed(tray);
        expect("a new story shows", tray(own, anna, ben), own, anna, ben);

        QuietStories.onStorySeen("1"); anna.watched = true;
        expect("the viewer closes into the picture", tray(own, anna, ben), own, anna, ben);
        android.os.Handler.hold = true;
        QuietStories.onTrayResumed(tray);
        expect("still there while it closes", tray(own, anna, ben), own, anna, ben);
        int before = tray.refreshed;
        android.os.Handler.release();
        check("then the tray is refreshed", tray.refreshed == before + 1);
        expect("watched: gone, others stay", tray(own, anna, ben), own, ben);
        QuietStories.onTrayResumed(tray);
        check("nothing new watched: no refresh", tray.refreshed == before + 1);
        anna.watched = false;
        expect("back with the next story", tray(own, anna, ben), own, anna, ben);
        anna.watched = true;

        QuietChats.setEveryone(true);
        check("focus refreshes the tray", tray.refreshed == before + 2);
        expect("focus: your own entry stays, a watched highlight does not", tray(own, anna, ben, highlight), own);
        highlight.watched = false;
        expect("focus: a highlight not watched yet shows", tray(own, anna, ben, highlight), own, highlight);
        Reel add = new Reel("add_to_story");
        add.watched = add.muted = true;
        expect("the entry that adds a story stays", tray(add, anna), add);
        check("and is nobody else's", QuietStories.othersCount() == 0);
        ben.watched = false;
        expect("focus: a new story shows", tray(own, anna, ben), own, ben);
        ben.muted = true;
        expect("focus: a muted person's does not", tray(own, anna, ben), own);
        QuietChats.setEveryone(false);
        QuietChats.setQuiet(QuietChats.quietChats().get(0), false);
        expect("nobody quiet again, muted or not", tray(own, anna, ben), own, anna, ben);
        check("no list", QuietStories.onTray(null, "9") == null);
        List<Object> odd = Arrays.asList(new Object[]{null});
        check("an unknown entry leaves the tray alone", QuietStories.onTray(odd, "9") == odd);
    }

    /** The two switches of the tray, with nobody quiet. */
    static void storySwitches() {
        Reel own = new Reel("9"), anna = new Reel("1"), ben = new Reel("2"), cleo = new Reel("3"), highlight = new Reel("highlight:5");
        own.watched = own.muted = highlight.watched = highlight.muted = true;
        anna.watched = true;
        cleo.muted = true;
        Tray tray = new Tray();
        QuietStories.onTrayResumed(tray);
        expect("switches off: all there", tray(own, anna, ben, cleo, highlight), own, anna, ben, cleo, highlight);
        Config.putBoolean("muted", true);
        expect("muted people removed, highlights too", tray(own, anna, ben, cleo, highlight), own, anna, ben);
        highlight.muted = false;
        expect("not the highlights of others", tray(own, anna, ben, cleo, highlight), own, anna, ben, highlight);
        Config.putBoolean("muted", false);
        Config.putBoolean("watched", true);
        expect("watched stories removed, highlights too", tray(own, anna, ben, cleo, highlight), own, ben, cleo);
        highlight.watched = false;
        expect("a highlight not watched yet shows", tray(own, anna, ben, cleo, highlight), own, ben, cleo, highlight);
        Reel old = new Reel("highlightRewind:6");
        long posted = 1798000000L;
        old.ids = Arrays.asList(mediaId(posted, 3), mediaId(posted + 1000, 8));
        expect("a highlight never opened shows", tray(own, old), own, old);
        old.until = posted;
        expect("watched halfway before the app started: shows", tray(own, old), own, old);
        old.until = posted + 1000;
        expect("watched to the end: gone", tray(own, old), own);
        check("and its ring says so", QuietStories.onWatchedCheck(old, "9", false));
        old.time = posted + 2000;
        expect("opened since, with more in it", tray(own, old), own, old);
        old.time = 0; old.ids = null;
        expect("nothing known about what is in it: shows", tray(own, old), own, old);
        ben.until = 50;
        expect("a person's new story is new whatever was watched before", tray(own, ben, cleo), own, ben, cleo);
        ben.until = 0;
        announced(own, anna, ben, tray);
        cleo.watched = true;
        expect("a muted person's watched story too", tray(own, ben, cleo), own, ben);
        cleo.watched = false;
        Config.putBoolean("muted", true);
        expect("both", tray(own, anna, ben, cleo, highlight), own, ben, highlight);

        QuietStories.onStorySeen("2"); QuietStories.onStorySeen("highlight:5"); ben.watched = highlight.watched = true;
        expect("the viewer closes into the picture of anyone", tray(own, anna, ben, highlight), own, ben, highlight);
        QuietStories.onStorySeen("3");
        expect("but a muted person's, watched on their profile, is not there", tray(own, ben, cleo), own, ben);
        int before = tray.refreshed;
        QuietStories.onTrayResumed(tray);
        check("then the tray is refreshed", tray.refreshed == before + 1);
        expect("watched: gone", tray(own, anna, ben, highlight), own);
        ben.watched = false;
        expect("back with the next story", tray(own, anna, ben), own, ben);
        Config.putBoolean("muted", false);
        Config.putBoolean("watched", false);
        QuietStories.onStorySeen("1");
        QuietStories.onTrayResumed(tray);
        check("switches off: no refresh", tray.refreshed == before + 1);
        expect("switches off again: all there", tray(own, anna, ben, cleo), own, anna, ben, cleo);
    }

    /** An id as Instagram makes them, a few seconds after the post. */
    static String mediaId(long posted, int late) {
        return ((((posted + late) * 1000L - 1314220021721L) << 23) + 77) + "_1";
    }

    /** The tray announces a story that never comes: with the others watched, there is nothing new. */
    static void announced(Reel own, Reel anna, Reel ben, Tray tray) {
        long now = System.currentTimeMillis() / 1000L;
        boolean before = anna.watched;
        anna.watched = false; anna.time = now;
        expect("announced: shows", tray(own, anna), own, anna);
        anna.watched = true; anna.time = now - 100;
        expect("all there is was watched", tray(own, anna), own);
        for (int start = 0; start < 2; start++) {
            anna.watched = false; anna.time = now;
            expect("announced again after a restart: still nothing new", tray(own, anna), own);
        }
        check("its ring says so", QuietStories.onWatchedCheck(anna, "9", false));
        anna.loaded = now - 100;
        expect("the others loaded again: still nothing new", tray(own, anna), own);
        anna.loaded = now;
        expect("it came after all: shows", tray(own, anna), own, anna);
        check("with its ring", !QuietStories.onWatchedCheck(anna, "9", false));
        anna.loaded = 0;
        expect("and is no longer remembered as missing", tray(own, anna), own, anna);
        anna.watched = true; anna.time = now - 100;
        expect("gone again", tray(own, anna), own);
        anna.watched = false; anna.time = now;
        ben.time = now;
        expect("someone else at that time is not meant", tray(own, anna, ben), own, ben);
        anna.time = now + 5;
        expect("a newer story shows", tray(own, anna), own, anna);
        anna.watched = true;
        expect("and goes once watched", tray(own, anna), own);
        check("nothing to remember about that one", !Config.getString("stories_nothing_more", "").contains("" + (now + 5)));
        // Remembered no longer than a story lasts.
        Config.putString("stories_nothing_more", "7=" + (now - 3 * 24 * 3600) + " 1=" + now);
        ben.time = now;
        tray(own, ben);
        ben.watched = true; ben.time = now - 100;
        expect("the same for another person", tray(own, ben), own);
        check("old ones forgotten", Config.getString("stories_nothing_more", "").equals("2=" + now + " 1=" + now));
        anna.watched = before; ben.watched = false; anna.time = ben.time = 0;
        Config.putString("stories_nothing_more", "");
    }

    /** Looking at the people left out, and what the eye at the top counts. */
    static void peek() {
        Reel own = new Reel("9"), anna = new Reel("1"), ben = new Reel("2"), highlight = new Reel("highlight:5");
        anna.watched = ben.watched = true;
        Tray tray = new Tray();
        QuietStories.onTrayResumed(tray);
        Config.putBoolean("muted", true);
        Config.putBoolean("watched", true);
        List<?> kept = tray(own, anna, ben, highlight);
        expect("two left out", kept, own, highlight);
        check("your own entry comes first", QuietStories.isOwnFirst());
        check("counted, the highlight too", QuietStories.hiddenCount() == 2 && QuietStories.othersCount() == 1);
        QuietStories.onTray(kept, "9");
        check("the shortened list coming by again changes nothing", QuietStories.hiddenCount() == 2);

        int before = tray.refreshed;
        android.os.Handler.hold = true;
        int updates = MessagesPage.updates;
        QuietStories.setPeeking(true);
        check("a peek refreshes the tray", QuietStories.isPeeking() && tray.refreshed == before + 1);
        check("and the page, for the eye", MessagesPage.updates == updates + 1);
        expect("everyone is there", tray(own, anna, ben, highlight), own, anna, ben, highlight);
        check("still counted", QuietStories.hiddenCount() == 2 && QuietStories.othersCount() == 1);
        android.os.Handler.release();
        android.os.SystemClock.now += 60 * 60_000L;
        check("it stays until it is ended", QuietStories.isPeeking() && tray.refreshed == before + 1);
        expect("everyone is still there", tray(own, anna, ben, highlight), own, anna, ben, highlight);

        android.os.Handler.hold = true;
        before = tray.refreshed;
        QuietStories.setPeeking(false);
        check("ended by hand", !QuietStories.isPeeking() && tray.refreshed == before + 1);
        expect("left out at once", tray(own, anna, ben, highlight), own, highlight);
        android.os.Handler.release();

        // Someone chosen to be quiet is hidden and peeked at like anybody else.
        QuietChats.setQuiet(new QuietChats.Chat("u:1", "Anna", ""), true);
        kept = tray(own, anna, ben, highlight);
        expect("quiet and watched: left out", kept, own, highlight);
        check("and counted", QuietStories.hiddenCount() == 2);
        android.os.Handler.hold = true;
        QuietStories.setPeeking(true);
        kept = tray(own, anna, ben, highlight);
        expect("a peek shows them too", kept, own, anna, ben, highlight);
        expect("the peek's own list coming by again", QuietStories.onTray(kept, "9"), own, anna, ben, highlight);
        check("counted as before", QuietStories.hiddenCount() == 2 && QuietStories.othersCount() == 1);
        ben.muted = true;
        expect("someone muted is still not there", tray(ben, own, anna, ben, highlight, ben), own, anna, highlight);
        check("nor counted", QuietStories.hiddenCount() == 1);
        ben.muted = false;
        anna.watched = false;
        expect("their new story shows", tray(own, anna, ben), own, anna, ben);
        anna.muted = true;
        expect("a muted one is no news", tray(own, anna, ben), own, ben);
        anna.muted = false; anna.watched = true;
        QuietStories.setPeeking(false);
        expect("left out again", tray(own, anna), own);
        check("one to peek at", QuietStories.hiddenCount() == 1 && QuietStories.othersCount() == 0);
        anna.muted = true;
        expect("muted", tray(own, anna), own);
        check("nobody to peek at", QuietStories.hiddenCount() == 0 && QuietStories.othersCount() == 0);
        anna.muted = false;
        QuietChats.setQuiet(QuietChats.quietChats().get(0), false);
        // "Quiet everyone" chose nobody: whom it leaves out can be peeked at.
        Config.putBoolean("watched", false);
        QuietChats.setEveryone(true);
        expect("focus", tray(own, anna), own);
        check("focus: counted", QuietStories.hiddenCount() == 1);
        QuietStories.setPeeking(true);
        expect("focus: a peek shows them", tray(own, anna), own, anna);
        QuietStories.setPeeking(false);
        QuietChats.setEveryone(false);
        Config.putBoolean("watched", true);
        android.os.Handler.release();
        muted(own, anna, ben, tray);

        anna.watched = false;
        expect("a new story", tray(own, anna, ben), own, anna);
        check("counted anew", QuietStories.hiddenCount() == 1 && QuietStories.othersCount() == 1);
        expect("nobody else", tray(own), own);
        check("nobody left out", QuietStories.hiddenCount() == 0 && QuietStories.othersCount() == 0);
        Config.putBoolean("muted", false);
        Config.putBoolean("watched", false);
    }

    /** Muted in Instagram means gone: with new stories or without, in a peek, with everyone quiet. */
    static void muted(Reel own, Reel anna, Reel ben, Tray tray) {
        Reel cleo = new Reel("3");
        cleo.muted = true;
        for (int round = 0; round < 2; round++) {
            String when = round == 0 ? "new story: " : "watched: ";
            cleo.watched = round == 1;
            android.os.Handler.hold = true;
            expect(when + "not in the tray", tray(own, cleo), own);
            check(when + "nobody to peek at", QuietStories.hiddenCount() == 0);
            tray(own, anna, ben, cleo);
            check(when + "not counted", QuietStories.hiddenCount() == 2);
            QuietStories.setPeeking(true);
            expect(when + "not in a peek", tray(own, anna, cleo, ben), own, anna, ben);
            QuietStories.onStorySeen("3");
            expect(when + "not after watching it elsewhere", tray(own, anna, cleo, ben), own, anna, ben);
            QuietStories.onTrayResumed(tray);
            Config.putBoolean("muted", false);
            QuietChats.setEveryone(true);
            expect(when + "not with everyone quiet", tray(own, anna, cleo, ben), own, anna, ben);
            QuietChats.setEveryone(false);
            Config.putBoolean("muted", true);
            QuietStories.setPeeking(false);
            android.os.Handler.release();
        }

        // Muted while their picture is on screen: it leaves without waiting for the next list.
        Reel dan = new Reel("4");
        expect("not muted yet", tray(own, dan), own, dan);
        int before = tray.refreshed;
        QuietStories.dropMuted();
        check("nothing to do", tray.refreshed == before);
        dan.muted = true;
        QuietStories.dropMuted(); QuietStories.dropMuted();
        check("one refresh once muted", tray.refreshed == before + 1);
        expect("gone", tray(own, dan), own);
        QuietStories.dropMuted();
        check("and that was it", tray.refreshed == before + 1);
        dan.muted = false;
        expect("unmuted: back", tray(own, dan), own, dan);
        own.muted = true;
        QuietStories.dropMuted();
        check("your own entry has nothing to do with it", tray.refreshed == before + 1);
        own.muted = false;
        Config.putBoolean("muted", false);
        dan.muted = true;
        QuietStories.dropMuted();
        check("switch off: they stay as Instagram shows them", tray.refreshed == before + 1);
        Config.putBoolean("muted", true);
        dan.muted = false;
        tray(own, dan);
        dan.muted = true;
        QuietStories.onTrayResumed(tray);
        check("seen to on coming back as well", tray.refreshed == before + 2);
    }

    /** The search bar and the row with the requests are left out, and the requests still open. */
    static void top() {
        final String search = Quoicouview.SEARCH;
        Heading heading = new Heading(3);
        QuietChats.onThread(ANNA, false, 200, "");
        QuietChats.onThread(BEN, false, 200, "");
        check("no way to the requests yet", !InboxHeader.offersRequests() && !InboxHeader.openRequests());
        expect("neither shows", show(search, heading, ANNA_ROW, BEN_ROW), ANNA_ROW, BEN_ROW);
        check("the chats are still counted", MessagesPage.chats == 2);
        check("the requests as well", InboxHeader.requests() == 3);
        expect("with nothing else in the list", show(search, heading));
        check("no chats", MessagesPage.chats == 0);
        show(new Heading(-1));
        check("not known is none", InboxHeader.requests() == 0);
        Config.putBoolean("inbox_search", true);
        expect("the search bar is back", show(search, heading, ANNA_ROW), search, ANNA_ROW);
        Config.putBoolean("inbox_heading", true);
        expect("both are", show(search, heading, ANNA_ROW), search, heading, ANNA_ROW);
        Actions actions = new Actions();
        InboxHeader.onActions(actions);
        check("Instagram's own button does it", !InboxHeader.offersRequests());
        Config.stored.remove("inbox_search"); Config.stored.remove("inbox_heading");
        check("ours does", InboxHeader.offersRequests() && InboxHeader.openRequests() && actions.opened == 1);
        actions.gone = true;
        check("a page that is gone opens nothing", !InboxHeader.openRequests());
        INBOX.searching = true;
        expect("search results are left alone", show(search, heading, ANNA_ROW), search, heading, ANNA_ROW);
        INBOX.searching = false;
    }

    /** What the Messages page is told about the list. */
    static void page() {
        QuietChats.onThread(ANNA, false, 200, "");
        QuietChats.onThread(BEN, false, 200, "");
        show(HEADER, Hiders.NOTES, ANNA_ROW, BEN_ROW, GROUP_ROW);
        check("chats and notes", MessagesPage.chats == 3 && MessagesPage.notes && !MessagesPage.searching);
        QuietChats.setQuiet(find("Anna"), true);
        inbox();
        check("a hidden chat does not count", MessagesPage.chats == 2 && !MessagesPage.notes);
        INBOX.searching = true;
        inbox();
        check("search", MessagesPage.searching && MessagesPage.chats == 2);
        INBOX.searching = false;
        inbox();
        check("search over", !MessagesPage.searching);
        QuietChats.setQuiet(QuietChats.quietChats().get(0), false);
    }

    /** A chat that leaves the list for the quiet ones is shown on its way there, and so is one that is back. */
    static void flights() {
        QuietChats.onThread(ANNA, false, 300, "");
        QuietChats.onThread(BEN, false, 300, "");
        QuietChats.onThread(GROUP, false, 300, "");
        inbox();
        inbox();
        int calls = QuietFlight.calls;
        inbox();
        check("nothing moves in a list that stays the same", QuietFlight.calls == calls + 1 && QuietFlight.gone.isEmpty() && QuietFlight.back == null);
        QuietChats.setQuiet(find("Anna"), true);
        inbox();
        check("a chat goes", QuietFlight.gone.equals(Arrays.asList("u:1")) && QuietFlight.back == null);
        inbox();
        check("once", QuietFlight.gone.isEmpty());
        QuietChats.onThread(ANNA, true, 310, "");
        inbox();
        check("it is back with a message", QuietFlight.gone.isEmpty() && QuietFlight.back.equals("u:1"));
        inbox();
        check("once as well", QuietFlight.back == null);
        QuietChats.onThread(ANNA, false, 310, "");
        inbox();
        check("and goes when that was read", QuietFlight.gone.equals(Arrays.asList("u:1")));
        QuietChats.setQuiet(QuietChats.quietChats().get(0), false);
        inbox();
        check("chosen again it is just there", QuietFlight.gone.isEmpty() && QuietFlight.back == null);
        QuietChats.setEveryone(true);
        inbox();
        check("everyone goes at once", QuietFlight.gone.equals(Arrays.asList("u:1", "u:2", "t:300")));
        INBOX.searching = true;
        calls = QuietFlight.calls;
        inbox();
        check("a search moves nobody", QuietFlight.calls == calls);
        INBOX.searching = false;
        QuietChats.setEveryone(false);
        inbox();
        calls = QuietFlight.calls;
        show(HEADER, BEN_ROW);
        check("a chat that is not in the list at all did not go quiet", QuietFlight.gone.isEmpty());
        inbox();
    }

    /** A tap on its jar has a quiet chat in the list although there is nothing new in it. */
    static void letOut() {
        QuietChats.onThread(ANNA, false, 300, "");
        QuietChats.onThread(BEN, false, 500, "");
        QuietChats.onThread(GROUP, false, 400, "");
        QuietChats.setEveryone(true);
        inbox();
        inbox();
        check("the latest first", QuietChats.resting().equals(Arrays.asList("u:2", "t:300", "u:1")));
        int away = QuietChats.awayCount(), built = INBOX.rebuilt;
        check("it comes out", QuietChats.tap("u:1") && INBOX.rebuilt == built + 1);
        inbox();
        check("up from its jar", QuietFlight.back.equals("u:1") && QuietFlight.gone.isEmpty() && MessagesPage.chats == 1);
        check("not as something new", !QuietChats.isFresh("u:1"));
        check("its jar stays", QuietChats.awayCount() == away && QuietChats.hasAway() && QuietChats.awayChats().size() == away);
        inbox();
        check("once", QuietFlight.back == null && MessagesPage.chats == 1);
        check("back in with another tap", QuietChats.tap("u:1"));
        inbox();
        check("down again", QuietFlight.gone.equals(Arrays.asList("u:1")) && MessagesPage.chats == 0);
        QuietChats.tap("u:2");
        inbox();
        built = INBOX.rebuilt;
        QuietChats.onLeft();
        check("the page was left", INBOX.rebuilt == built + 1);
        inbox();
        check("it went back by itself", QuietFlight.gone.equals(Arrays.asList("u:2")) && MessagesPage.chats == 0);
        built = INBOX.rebuilt;
        QuietChats.onLeft();
        check("nobody is out", INBOX.rebuilt == built);
        QuietChats.onThread(ANNA, true, 600, "");
        inbox();
        check("out for a message: that is the day's", !QuietChats.tap("u:1") && QuietChats.isFresh("u:1"));
        check("nobody by that name", !QuietChats.tap("u:404"));
        check("known", QuietChats.isKnown("u:1") && !QuietChats.isKnown("u:404") && QuietChats.isKept("u:1") && QuietChats.activityOf("u:1") == 600L && QuietChats.activityOf("u:404") == 0L);
        QuietChats.setEveryone(false);
        check("no longer quiet", !QuietChats.isKept("u:1"));
        QuietChats.onThread(ANNA, false, 600, "");
        inbox();
    }

    /** Focus for a while: it ends by itself, also while the app is closed. */
    static void focusTimer() throws Exception {
        QuietChats.onThread(ANNA, false, 300, "");
        QuietChats.onThread(BEN, false, 300, "");
        QuietChats.onThread(GROUP, false, 300, "");
        android.os.Handler.hold = true;
        QuietChats.setEveryoneFor(60_000L);
        check("on", QuietChats.isEveryone() && QuietChats.everyoneUntil() > System.currentTimeMillis());
        expect("read chats leave", inbox(), HEADER);
        restart();
        QuietChats.onThread(ANNA, false, 300, "");
        check("still on after a restart", QuietChats.isEveryone());
        android.os.Handler.lastDelay = 0;
        QuietChats.follow();
        check("its end is planned anew: " + android.os.Handler.lastDelay,
                android.os.Handler.lastDelay > 50_000L && android.os.Handler.lastDelay <= 60_500L);
        Config.putLong("quiet_everyone_until", System.currentTimeMillis() - 1);
        restart();
        QuietChats.onThread(ANNA, false, 300, "");
        QuietChats.onThread(BEN, false, 300, "");
        QuietChats.onThread(GROUP, false, 300, "");
        int before = INBOX.rebuilt;
        check("over", !QuietChats.isEveryone() && INBOX.rebuilt == before + 1);
        expect("everyone is back", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        android.os.Handler.release();
        QuietChats.setEveryone(true);
        check("by hand it has no end", QuietChats.isEveryone() && QuietChats.everyoneUntil() == 0);
        QuietChats.setEveryone(false);
        // The phone slept through the end: the timer never came, coming back to the app does it.
        android.os.Handler.hold = true;
        QuietChats.setEveryoneFor(60_000L);
        Config.putLong("quiet_everyone_until", System.currentTimeMillis() - 1);
        restart();
        QuietChats.follow();
        check("over on coming back", !Config.getBlocked("quiet_everyone", true));
        android.os.Handler.release();
    }

    /** Notifications during focus: silent, but still there. */
    static void sound() {
        android.app.NotificationManager manager = new android.app.NotificationManager();
        android.app.Notification message = new android.app.Notification(null, null, 0), grouped = new android.app.Notification("msg", "g", 0),
                summary = new android.app.Notification("msg", "g", 512), call = new android.app.Notification("call", null, 0),
                upload = new android.app.Notification(null, null, 64), odd = new android.app.Notification(null, null, 0);
        odd.broken = true;
        FocusSound.notify(manager, "tag", 7, message);
        check("no focus: as it was", manager.last == message && manager.tag.equals("tag") && manager.id == 7);
        QuietChats.setEveryone(true);
        FocusSound.notify(manager, "tag", 7, message);
        check("focus: silent, in the same place", manager.last.alert == 1 && manager.last.group != null && manager.tag.equals("tag") && manager.id == 7);
        FocusSound.notify(manager, 8, grouped);
        check("without a tag, and keeps its group", manager.last.alert == 1 && manager.last.group.equals("g") && manager.tag == null && manager.id == 8);
        FocusSound.notify(manager, 8, summary);
        check("a group's summary", manager.last.alert == 2);
        for (android.app.Notification loud : new android.app.Notification[]{call, upload, odd, null}) {
            FocusSound.notify(manager, "tag", 9, loud);
            check("calls, uploads and what cannot be changed", manager.last == loud);
        }
        Config.silent = false;
        FocusSound.notify(manager, "tag", 7, message);
        check("switched off", manager.last == message);
        Config.silent = true;
        QuietChats.setEveryone(false);
        FocusSound.notify(manager, "tag", 7, message);
        check("focus is over", manager.last == message);
    }

    static long at(int day, int hour, int minute) {
        return new GregorianCalendar(2026, Calendar.DECEMBER, day, hour, minute, 0).getTimeInMillis();
    }

    /** Set hours, by the calendar: 28 December 2026 is a Monday. */
    static void hours() {
        int monday = 1 << Calendar.MONDAY, sunday = 1 << Calendar.SUNDAY;
        List<FocusTimes.Time> school = FocusTimes.read("1,62,480,900"), night = FocusTimes.read("1,254,1320,420");
        check("workdays", FocusTimes.days(0x7C).equals("Monday to Friday") && FocusTimes.days(monday | sunday).split(", ").length == 2
                && FocusTimes.days(0xFE).equals("Every day") && FocusTimes.days(0x82).equals("Weekend") && FocusTimes.days(0).equals("No days"));
        school = Arrays.asList(new FocusTimes.Time(true, 0x7C, 480, 900));
        check("before", FocusTimes.endAt(school, at(28, 7, 59)) == 0 && FocusTimes.nextStart(school, at(28, 7, 59)) == at(28, 8, 0));
        check("from the first minute", FocusTimes.endAt(school, at(28, 8, 0)) == at(28, 15, 0));
        check("to the last", FocusTimes.endAt(school, at(28, 14, 59)) == at(28, 15, 0) && FocusTimes.endAt(school, at(28, 15, 0)) == 0);
        check("over the weekend", FocusTimes.endAt(school, at(26, 10, 0)) == 0 && FocusTimes.nextStart(school, at(25, 15, 0)) == at(28, 8, 0));
        check("a week later", FocusTimes.nextStart(Arrays.asList(new FocusTimes.Time(true, monday, 480, 900)), at(21, 8, 0)) == at(28, 8, 0));

        check("in the evening", FocusTimes.endAt(night, at(28, 23, 0)) == at(29, 7, 0));
        check("and after midnight", FocusTimes.endAt(night, at(29, 6, 59)) == at(29, 7, 0) && FocusTimes.endAt(night, at(29, 7, 0)) == 0);
        List<FocusTimes.Time> once = Arrays.asList(new FocusTimes.Time(true, sunday, 1320, 420));
        check("the night belongs to the day it began", FocusTimes.endAt(once, at(28, 3, 0)) == at(28, 7, 0)
                && FocusTimes.endAt(once, at(27, 3, 0)) == 0 && FocusTimes.endAt(once, at(28, 23, 0)) == 0);
        List<FocusTimes.Time> both = Arrays.asList(new FocusTimes.Time(true, 0xFE, 1320, 480), new FocusTimes.Time(true, 0x7C, 480, 900));
        check("one after the other is one", FocusTimes.endAt(both, at(28, 6, 0)) == at(28, 15, 0));
        List<FocusTimes.Time> always = Arrays.asList(new FocusTimes.Time(true, 0xFE, 0, 0));
        check("all day, every day", FocusTimes.endAt(always, at(1, 5, 0)) == at(16, 0, 0));
        check("off, or on no day", FocusTimes.endAt(Arrays.asList(new FocusTimes.Time(false, 0xFE, 0, 0)), at(1, 5, 0)) == 0
                && FocusTimes.nextStart(Arrays.asList(new FocusTimes.Time(true, 0, 0, 0)), at(1, 5, 0)) == 0);

        // The night the clocks change, where they do.
        TimeZone here = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        long before = new GregorianCalendar(2027, Calendar.MARCH, 13, 23, 0, 0).getTimeInMillis();
        check("a shorter night", FocusTimes.endAt(night, before) - before == 7 * 3_600_000L);
        TimeZone.setDefault(here);

        check("kept as written", FocusTimes.write(FocusTimes.read("1,254,1320,420;0,62,480,900")).equals("1,254,1320,420;0,62,480,900"));
        check("whatever else is in there", FocusTimes.read("x;1,2;1,254,1440,0;1,254,-1,5;;1,254,0,1439").size() == 1 && FocusTimes.read(null).isEmpty());
    }

    /** Focus by the clock, on the phone's own time. */
    static void setHours() throws Exception {
        QuietChats.onThread(ANNA, false, 300, "");
        QuietChats.onThread(BEN, false, 300, "");
        QuietChats.onThread(GROUP, false, 300, "");
        expect("no hours, no focus", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        android.os.Handler.hold = true;
        Calendar now = Calendar.getInstance();
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE), day = 24 * 60;
        FocusTimes.Time around = new FocusTimes.Time(true, 0xFE, (minute + day - 60) % day, (minute + 60) % day);
        int before = INBOX.rebuilt;
        FocusTimes.set(0, around);
        check("the page follows", INBOX.rebuilt == before + 1);
        check("on by itself", QuietChats.isEveryone());
        long until = QuietChats.everyoneUntil() - System.currentTimeMillis();
        check("and until then: " + until, until > 58 * 60_000L && until <= 60 * 60_000L);
        check("it is looked at then", android.os.Handler.lastDelay > 58 * 60_000L);
        expect("read chats leave", inbox(), HEADER);
        QuietChats.follow();
        check("nothing new, nothing built", INBOX.rebuilt == before + 1);

        QuietChats.setEveryoneFor(30 * 60_000L);
        check("longer than by hand", QuietChats.everyoneUntil() - System.currentTimeMillis() > 58 * 60_000L);
        QuietChats.setEveryoneFor(3 * 60 * 60_000L);
        check("or as long as that", QuietChats.everyoneUntil() - System.currentTimeMillis() > 179 * 60_000L);
        Config.putLong("quiet_everyone_until", System.currentTimeMillis() - 1);
        restart();
        check("by hand is over, the hours are not", QuietChats.isEveryone() && !Config.getBlocked("quiet_everyone", true));

        QuietChats.setEveryone(false);
        check("ended by hand", !QuietChats.isEveryone() && QuietChats.everyoneUntil() == 0);
        QuietChats.onThread(ANNA, false, 300, "");
        QuietChats.onThread(BEN, false, 300, "");
        QuietChats.onThread(GROUP, false, 300, "");
        expect("everyone is back", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        restart();
        check("also after a restart", !QuietChats.isEveryone());
        check("until the next time", FocusTimes.nextChange() - System.currentTimeMillis() > 22 * 60 * 60_000L);
        FocusTimes.set(0, FocusTimes.times().get(0).with(false));
        check("off", !QuietChats.isEveryone() && FocusTimes.nextChange() == 0);
        FocusTimes.set(0, FocusTimes.times().get(0).with(true));
        check("turned on again it counts at once", QuietChats.isEveryone());
        FocusTimes.set(0, null);
        check("taken out", !QuietChats.isEveryone() && FocusTimes.times().isEmpty() && Config.getString("focus_times", null).isEmpty());
        android.os.Handler.release();
    }

    /** Two Instagram accounts in one app. */
    static void accounts() {
        // Not the same text twice: every session is an object of its own.
        String mine = new String("9"), again = new String("9"), other = new String("8");
        QuietChats.onSession(mine);
        QuietChats.onThread(ANNA, false, 300, "");
        QuietChats.onThread(BEN, false, 300, "");
        inbox();
        int chats = QuietChats.recentChats().size();
        check("some chats", chats >= 2);
        QuietChats.onSession(again);
        check("the page was only made anew", QuietChats.recentChats().size() == chats && QuietChats.threadOf("u:2") != null);
        QuietChats.onSession(null);
        QuietChats.onSession(other);
        check("another account has other chats", QuietChats.recentChats().isEmpty() && QuietChats.threadOf("u:2") == null
                && QuietChats.pictureOf("u:2") == null);
        QuietChats.onThread(BEN, false, 300, "");
        expect("its own", show(BEN_ROW), BEN_ROW);
        check("only its own", QuietChats.recentChats().size() == 1);
        QuietChats.onSession(mine);
        check("and back", QuietChats.recentChats().isEmpty());
    }

    /** With most people left out the tray asks for the next ones itself. */
    static void morePeople() {
        Reel own = new Reel("9"), anna = new Reel("1"), ben = new Reel("2"), cleo = new Reel("3"), dan = new Reel("4"), eve = new Reel("5");
        anna.watched = true;
        Tray tray = new Tray();
        QuietStories.onTrayResumed(tray);
        android.os.SystemClock.now += 200_000L;
        tray(own, ben);
        check("nobody left out: Instagram's own way", tray.asked == 0);
        Config.putBoolean("watched", true);
        android.os.Handler.hold = true;
        tray(own, anna);
        tray(own, anna, ben);
        check("not at once", tray.asked == 0);
        android.os.Handler.release();
        check("asked, and once for both", tray.asked == 1);
        tray(own, anna, ben, cleo, dan, eve);
        check("enough to scroll: no more", tray.asked == 1);
        for (int i = 0; i < 40; i++) { tray(own, anna, ben); tray(own, anna); }
        check("not forever: " + tray.asked, tray.asked == 10);
        android.os.SystemClock.now += 200_000L;
        tray(own, anna, ben);
        check("again after a while", tray.asked == 11);
        Config.putBoolean("watched", false);
    }

    static String names(List<QuietChats.Chat> chats) {
        StringBuilder out = new StringBuilder();
        for (QuietChats.Chat chat : chats) out.append(chat.name).append(';');
        return out.toString();
    }

    /** The list behind the button: who is in it, in which order, and how their chat is opened. */
    static void away() throws Exception {
        QuietChats.onThread(ANNA, false, 400, "");
        QuietChats.onThread(BEN, false, 500, "");
        QuietChats.onThread(GROUP, false, 300, "Class");
        inbox();
        check("nobody quiet: no jars", QuietChats.awayCount() == 0);
        check("nobody quiet: no list", !QuietChats.hasAway() && QuietChats.awayChats().isEmpty());
        QuietChats.Chat anna = find("Anna"), ben = find("Ben"), group = find("Class");
        QuietChats.setQuiet(anna, true);
        QuietChats.setQuiet(group, true);
        QuietChats.setQuiet(new QuietChats.Chat("u:77", "Zoe", "@zoe"), true);
        QuietChats.setQuiet(new QuietChats.Chat("u:78", "adam", "@adam"), true);
        check("a jar for each of them", QuietChats.awayCount() == 4);
        check("the latest first, then by name", QuietChats.hasAway()
                && names(QuietChats.awayChats()).equals("Anna;Class;adam;Zoe;"));
        QuietChats.onThread(GROUP, true, 600, "Class");
        check("a new message moves it up", names(QuietChats.awayChats()).equals("Class;Anna;adam;Zoe;"));
        check("and takes its jar", QuietChats.awayCount() == 3);
        check("and marks it", QuietChats.isFresh(group.id) && !QuietChats.isFresh(anna.id) && !QuietChats.isFresh("u:77"));
        QuietChats.setEveryone(true);
        check("everyone quiet: the others too", names(QuietChats.awayChats()).equals("Class;Ben;Anna;adam;Zoe;"));
        check("with a jar each", QuietChats.awayCount() == 4);
        QuietChats.setEveryone(false);

        check("threads", QuietChats.threadOf(anna.id).equals("100") && QuietChats.threadOf(group.id).equals("300"));
        QuietChats.onThread(new Key("999", "1"), false, 410, "");
        check("the thread a row was last built from", QuietChats.threadOf(anna.id).equals("999"));
        check("not loaded: no thread, but a group's is known", QuietChats.threadOf("u:77") == null
                && QuietChats.threadOf("t:55").equals("55"));
        check("picture", "https://x/anna".equals(QuietChats.pictureOf(anna.id)) && QuietChats.pictureOf("u:77") == null);

        for (QuietChats.Chat chat : QuietChats.quietChats()) QuietChats.setQuiet(chat, false);
        QuietChats.onThread(BEN, false, 500, "");
        QuietChats.setEveryone(true);
        check("only everyone quiet", QuietChats.hasAway() && names(QuietChats.awayChats()).equals("Ben;Anna;"));
        QuietChats.setEveryone(false);
        check("empty again", !QuietChats.hasAway());
    }

    /** New stories are asked for while the page is on screen, not more often than needed. */
    static void fresh() {
        long minute = 60_000L;
        android.os.SystemClock.now += 10 * minute;
        FreshStories.asked();
        int before = Quoicouview.refreshed;
        android.os.Handler.hold = true;
        FreshStories.onPage();
        check("just asked: waits", android.os.Handler.lastDelay == FreshStories.STALE_MS);
        FreshStories.offPage();
        android.os.SystemClock.now += 30 * minute;
        android.os.Handler.step();
        check("nothing while away", Quoicouview.refreshed == before);
        FreshStories.onPage();
        check("back after a while: at once", android.os.Handler.lastDelay == FreshStories.SETTLE_MS);
        android.os.Handler.step();
        check("asked", Quoicouview.refreshed == before + 1 && android.os.Handler.lastDelay == FreshStories.EVERY_MS);
        android.os.SystemClock.now += FreshStories.EVERY_MS;
        android.os.Handler.step();
        check("and again while staying", Quoicouview.refreshed == before + 2);
        android.os.SystemClock.now += FreshStories.EVERY_MS;
        FreshStories.onRequest("/api/v1/feed/timeline/");
        FreshStories.onRequest(null);
        FreshStories.onRequest("/api/v1/feed/reels_tray/");
        android.os.Handler.step();
        check("not right after Instagram asked", Quoicouview.refreshed == before + 2
                && android.os.Handler.lastDelay == FreshStories.STALE_MS);
        FreshStories.offPage();
        FreshStories.onPage();
        FreshStories.onPage();
        android.os.SystemClock.now += FreshStories.STALE_MS;
        android.os.Handler.step();
        check("once for several visits", Quoicouview.refreshed == before + 3);
        android.os.SystemClock.now += FreshStories.EVERY_MS;
        Quoicouview.ready = false;
        android.os.Handler.step();
        check("tray not ready: soon again", android.os.Handler.lastDelay == FreshStories.RETRY_MS);
        Quoicouview.ready = true;
        android.os.Handler.step();
        check("then asked", Quoicouview.refreshed == before + 4 && android.os.Handler.lastDelay == FreshStories.EVERY_MS);
        FreshStories.offPage();
        android.os.Handler.release();

        // What the answer changes: someone hidden comes back with a story newer than the watched one.
        Reel own = new Reel("9"), anna = new Reel("1");
        anna.watched = true;
        Config.putBoolean("watched", true);
        expect("watched: hidden", tray(own, anna), own);
        anna.watched = false;
        expect("the new one shows", tray(own, anna), own, anna);
        Config.putBoolean("watched", false);
    }

    static void setupPages() {
        Object location = new X.Page("com.bloks.www.bloks.ig.ndx.ls.entry.screen"),
                contacts = new X.Page("com.bloks.www.bloks.ig.ndx.ci.entry.screen"),
                other = new X.Page("com.bloks.www.privacy.indx.screen");
        check("setup pages do not open", Toasts.isSetupPage(location) && Toasts.isSetupPage(contacts));
        check("other pages do", !Toasts.isSetupPage(other) && !Toasts.isSetupPage(new X.Page(null)) && !Toasts.isSetupPage(null));
        Config.popups = false;
        check("popups allowed: setup pages too", !Toasts.isSetupPage(location));
        Block.page = true;
        check("popups allowed: the bar about a hidden page too", !Toasts.shouldSuppressBar());
        Config.popups = true;
        check("no bar about a page hidden just now", Toasts.shouldSuppressBar());
        Block.page = false;
        check("the bar that something was sent stays", !Toasts.shouldSuppressBar());
        Config.popups = false;
        Config.popups = true;
    }

    public static void main(String[] args) throws Exception {
        QuietChats.onThread(ANNA, false, 10, "");
        QuietChats.onThread(BEN, false, 20, "");
        QuietChats.onThread(GROUP, false, 30, null);
        expect("nobody is quiet by default", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        check("names", find("Anna").detail.equals("@anna") && find("Anna, Ben, Cleo and 1 more").detail.equals("Group chat"));

        // Named as in the inbox: a group's name and a nickname come before people's names.
        QuietChats.onThread(BEN, false, 20, "Benny");
        QuietChats.onThread(GROUP, false, 30, "Class of '27");
        inbox();
        check("titles", find("Benny").detail.equals("@ben") && find("Class of '27").detail.equals("Group chat"));

        int before = INBOX.rebuilt;
        QuietChats.setQuiet(find("Anna"), true);
        check("a change rebuilds the inbox", INBOX.rebuilt == before + 1);
        expect("a read quiet chat is hidden, a group with the same person is not", inbox(), HEADER, BEN_ROW, GROUP_ROW);
        check("still listed in the settings", QuietChats.count() == 1 && QuietChats.quietChats().get(0).name.equals("Anna"));

        QuietChats.onThread(ANNA, true, 40, "");
        expect("a new message brings it back", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        QuietChats.onThread(ANNA, false, 40, "");
        expect("read: gone again", inbox(), HEADER, BEN_ROW, GROUP_ROW);
        QuietChats.onThread(ANNA, true, 50, "");
        QuietChats.onThread(ANNA, false, 60, "");
        expect("answered: gone again", inbox(), HEADER, BEN_ROW, GROUP_ROW);

        INBOX.searching = true;
        expect("search finds it", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        INBOX.searching = false;

        Row moved = new Row(new Key("999", "1"), "Anna");
        QuietChats.onThread(moved.key, false, 61, "");
        expect("same person in a new thread", show(moved, BEN_ROW), BEN_ROW);

        restart();
        expect("unknown state is shown, not lost", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        QuietChats.onThread(ANNA, false, 60, "");
        expect("the choice survives a restart", inbox(), HEADER, BEN_ROW, GROUP_ROW);

        // Read receipts hidden: Instagram keeps the chat unread after it is opened.
        QuietChats.onThread(ANNA, true, 70, "");
        QuietChats.onSeen("100");
        expect("receipts sent: Instagram's own state decides", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        Ghost.on = true;
        QuietChats.onSeen("100");
        expect("receipts hidden: gone once opened", inbox(), HEADER, BEN_ROW, GROUP_ROW);
        QuietChats.onThread(ANNA, true, 80, "");
        expect("receipts hidden: back with the next message", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        QuietChats.onSeen("100");
        restart();
        QuietChats.onThread(ANNA, true, 80, "");
        expect("receipts hidden: still gone after a restart", inbox(), HEADER, BEN_ROW, GROUP_ROW);
        Ghost.on = false;

        inbox();
        QuietChats.setQuiet(QuietChats.quietChats().get(0), false);
        expect("turned off", inbox(), HEADER, ANNA_ROW, BEN_ROW, GROUP_ROW);
        QuietChats.onInboxList(null, INBOX);
        QuietChats.onInboxList(new Object(), INBOX);
        QuietChats.onInboxList(new Update(new Object[]{null}), INBOX);
        QuietChats.onThread(null, true, 1, "");
        QuietChats.onSeen(null);
        everyone();
        stories();
        storySwitches();
        peek();
        page();
        flights();
        letOut();
        top();
        focusTimer();
        morePeople();
        away();
        fresh();
        setupPages();
        accounts();
        hours();
        setHours();
        sound();
        privately();
        further();
        System.out.println("OK");
    }
}
'''

STUBS = {
    "Block.java": "package com.frostagram.extension; class Block { static boolean page; static boolean hidPageJustNow() { return page; } }",
    "Config.java": "package com.frostagram.extension; import java.util.*; class Config { static boolean popups = true, silent = true; static boolean isFocusSilent() { return silent; }"
                   "static Map<String, Object> stored = new HashMap<>();"
                   "static android.content.Context getAppContext() { return new android.content.Context(); }"
                   "static boolean isStoriesBlocked() { return false; }"
                   "static boolean arePopupsHidden() { return popups; }"
                   "static boolean isInboxSearchShown() { return getBlocked(\"inbox_search\", false); }"
                   "static boolean isInboxHeadingShown() { return getBlocked(\"inbox_heading\", false); }"
                   "static boolean areMutedStoriesHidden() { return getBlocked(\"muted\", false); }"
                   "static boolean areWatchedStoriesHidden() { return getBlocked(\"watched\", false); }"
                   "static boolean getBlocked(String k, boolean d) { return stored.containsKey(k) ? (Boolean) stored.get(k) : d; }"
                   "static void putBoolean(String k, boolean v) { stored.put(k, v); }"
                   "static long getLong(String k, long d) { return stored.containsKey(k) ? (Long) stored.get(k) : d; }"
                   "static void putLong(String k, long v) { stored.put(k, v); }"
                   "static String getString(String k, String d) { return stored.containsKey(k) ? (String) stored.get(k) : d; }"
                   "static void putString(String k, String v) { stored.put(k, v); } }",
    "Context.java": "package android.content; public class Context { public int checkSelfPermission(String p) { return -1; } }",
    "DateFormat.java": "package android.text.format; public class DateFormat {"
                       "public static java.text.DateFormat getTimeFormat(android.content.Context c) { return new java.text.SimpleDateFormat(\"HH:mm\"); } }",
    "Build.java": "package android.os; public class Build { public static class VERSION { public static int SDK_INT = 34; } }",
    "NotificationManager.java": "package android.app; public class NotificationManager { public Notification last; public String tag; public int id;"
                                "public void notify(int i, Notification n) { notify(null, i, n); }"
                                "public void notify(String t, int i, Notification n) { tag = t; id = i; last = n; } }",
    "Notification.java": "package android.app; public class Notification { public static final int FLAG_GROUP_SUMMARY = 512, FLAG_FOREGROUND_SERVICE = 64,"
                         "FLAG_ONGOING_EVENT = 2, GROUP_ALERT_SUMMARY = 1, GROUP_ALERT_CHILDREN = 2; public static final String CATEGORY_CALL = \"call\";"
                         "public String category, group; public int flags, alert; public Object fullScreenIntent; public boolean broken;"
                         "public Notification(String c, String g, int f) { category = c; group = g; flags = f; } public String getGroup() { return group; }"
                         "public static class Builder { Notification n; public static Builder recoverBuilder(android.content.Context c, Notification n) {"
                         "if (n.broken) throw new IllegalStateException(); Builder b = new Builder(); b.n = new Notification(n.category, n.group, n.flags); return b; }"
                         "public Builder setGroupAlertBehavior(int a) { n.alert = a; return this; } public Builder setGroup(String g) { n.group = g; return this; }"
                         "public Notification build() { return n; } } }",
    "PackageManager.java": "package android.content.pm; public class PackageManager { public static final int PERMISSION_GRANTED = 0; }",
    # A page as Instagram's own look: obfuscated, its name among other texts.
    "Page.java": "package X; public class Page { static String kind = \"com.bloks.www.ndx.none\"; private final int id = 1;"
                 "private final String cache = \"ndx\", name; private final Object extra = this; public Page(String name) { this.name = name; } }",
    "Ghost.java": "package com.frostagram.extension; class Ghost { static boolean on;"
                  "static boolean hideDmSeen() { return on; } }",
    "Quoicouview.java": "package com.frostagram.extension; class Quoicouview { static int refreshed; static boolean ready = true;"
                        "static final String SEARCH = \"Instagram's search bar\"; static boolean isSearchRow(Object row) { return row == SEARCH; }"
                        "static void refreshStories() { if (ready) { refreshed++; FreshStories.asked(); } }"
                        "static java.lang.reflect.Field updateList(Object u) throws Exception {"
                        "java.lang.reflect.Field f = u.getClass().getDeclaredField(\"rows\"); f.setAccessible(true); return f; } }",
    "MessagesPage.java": "package com.frostagram.extension; class MessagesPage { static int chats, updates; static boolean notes, searching;"
                         "static void updateSoon() { updates++; }"
                         "static void onInboxList(int c, boolean n) { chats = c; notes = n; searching = false; }"
                         "static void onSearch() { searching = true; } }",
    "QuietFlight.java": "package com.frostagram.extension; import java.util.*; class QuietFlight { static int calls; static List<String> gone; static String back;"
                        "static void onList(List<String> g, String b) { calls++; gone = g; back = b; } }",
    "Hiders.java": "package com.frostagram.extension; class Hiders { static final Object NOTES = \"notes\";"
                   "static boolean isNotesRow(Object row) { return row == NOTES; } }",
    "DebugBridge.java": "package com.frostagram.extension; class DebugBridge { static boolean isNetworkTraceEnabled() { return false; } }",
    "Log.java": "package android.util; public class Log { public static int i(String t, String m) { return 0; }"
                "public static int w(String t, String m, Throwable e) { return 0; } }",
    "SystemClock.java": "package android.os; public class SystemClock { public static long now = 1000L;"
                        "public static long elapsedRealtime() { return now; } }",
    "Looper.java": "package android.os; public class Looper { public static Looper getMainLooper() { return null; } }",
    "Handler.java": "package android.os; public class Handler { public static boolean hold; public static long lastDelay; static java.util.List<Runnable> held = new java.util.ArrayList<>(); public Handler(Looper l) { }"
                    "public boolean post(Runnable r) { r.run(); return true; }"
                    "public boolean postDelayed(Runnable r, long ms) { lastDelay = ms; if (hold) held.add(r); else r.run(); return true; }"
                    "public static void step() { java.util.List<Runnable> due = held; held = new java.util.ArrayList<>(); for (Runnable r : due) r.run(); }"
                    "public static void release() { hold = false; java.util.List<Runnable> due = held; held = new java.util.ArrayList<>(); for (Runnable r : due) r.run(); } }",
    "PendingRecipient.java": "package com.instagram.pendingmedia.model.recipients; public class PendingRecipient {"
                             "public String fullName, username; public com.instagram.common.typedurl.ImageUrl a; public PendingRecipient(String f, String u) {"
                             "fullName = f; username = u; a = () -> \"https://x/\" + u; } }",
    "ImageUrl.java": "package com.instagram.common.typedurl; public interface ImageUrl { String getUrl(); }",
    # Just enough org.json: the text is a handle to a snapshot of the values.
    "JSONObject.java": "package org.json; import java.util.*; public class JSONObject { Map<String,Object> m = new HashMap<>();"
                       "public JSONObject put(String k, Object v) { m.put(k, v); return this; }"
                       "public JSONObject put(String k, long v) { m.put(k, v); return this; }"
                       "public String getString(String k) { return m.get(k).toString(); }"
                       "public String optString(String k) { Object v = m.get(k); return v == null ? \"\" : v.toString(); }"
                       "public long optLong(String k) { Object v = m.get(k); return v == null ? 0 : (Long) v; } }",
    "JSONArray.java": "package org.json; import java.util.*; public class JSONArray { static List<List<JSONObject>> saved = new ArrayList<>();"
                      "List<JSONObject> l = new ArrayList<>(); public JSONArray() { }"
                      "public JSONArray(String s) { l = saved.get(Integer.parseInt(s)); }"
                      "public JSONArray put(Object o) { l.add((JSONObject) o); return this; }"
                      "public int length() { return l.size(); } public JSONObject getJSONObject(int i) { return l.get(i); }"
                      "public String toString() { saved.add(l); return \"\" + (saved.size() - 1); } }",
}


class QuietChatsTests(unittest.TestCase):
    def bridged(self, name, bridges, action, body):
        """The shipped class, with its stubs filled in as the patch does."""
        source = (SRC / name).read_text(encoding="utf-8")
        for signature, value in bridges.items():
            source, count = re.subn(re.escape(signature) + r" \{\s*return [^;]+;\s*\}",
                                    lambda _: signature + " { return " + value + "; }", source)
            self.assertEqual(count, 1, signature)
        source, count = re.subn(re.escape(action) + r" \{\s*\}", lambda _: action + " { " + body + " }", source)
        self.assertEqual(count, 1, action)
        return source

    def test_rules(self):
        sources = {
            "QuietChats.java": self.bridged("QuietChats.java", BRIDGES, "static void rebuild(Object inbox)",
                                            "((Harness.Inbox) inbox).rebuilt++;"),
            "QuietStories.java": self.bridged("QuietStories.java", STORY_BRIDGES, "static void refreshTray(Object tray)",
                                              "((Harness.Tray) tray).refreshed++;").replace(
                "static void loadMore(Object tray) {", "static void loadMore(Object tray) { ((Harness.Tray) tray).asked++;"),
            "InboxHeader.java": self.bridged("InboxHeader.java", {
                "static boolean isHeading(Object row)": "row instanceof Harness.Heading",
                "static int requestsIn(Object row)": "((Harness.Heading) row).waiting",
            }, "static void open(Object actions)", "((Harness.Actions) actions).open();"),
            "FocusSound.java": (SRC / "FocusSound.java").read_text(encoding="utf-8"),
            "FocusTimes.java": (SRC / "FocusTimes.java").read_text(encoding="utf-8"),
            "FreshStories.java": (SRC / "FreshStories.java").read_text(encoding="utf-8"),
            "Toasts.java": (SRC / "Toasts.java").read_text(encoding="utf-8"),
        }
        home = Path(os.environ.get("JAVA_HOME", "/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home"))

        def tool(name):
            for candidate in (home / "bin" / name, home / "bin" / (name + ".exe")):
                if candidate.exists():
                    return str(candidate)
            return shutil.which(name)

        with tempfile.TemporaryDirectory() as tmp:
            build = Path(tmp)
            for name, text in sources.items():
                (build / name).write_text(text, encoding="utf-8")
            (build / "Harness.java").write_text(HARNESS, encoding="utf-8")
            for name, text in STUBS.items():
                (build / name).write_text(text, encoding="utf-8")
            subprocess.run([tool("javac"), "-encoding", "UTF-8", "-d", str(build), *map(str, build.glob("*.java"))],
                           check=True)
            result = subprocess.run([tool("java"), "-cp", str(build), "com.frostagram.extension.Harness"],
                                    text=True, capture_output=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), "OK")


if __name__ == "__main__":
    unittest.main()
