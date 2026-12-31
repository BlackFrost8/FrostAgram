package com.frostagram.extension;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Which quiet chat is in which jar of the cellar ({@link CellarScene}). Only those with a message of the last 24 hours have
 * one. A chat keeps its jar for that long, also while it is out of it for a new message, and after the app was closed: whoever
 * saw one go in finds it there. After that the jar is empty, and the chat only in the list of quiet chats. When there are more
 * such chats than jars the latest ones have one, and another one that goes in takes that of the chat whose message is the
 * oldest. For the main thread.
 */
final class Jars {

    private static final String KEY = "cellar_jars";
    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    /** The chats, by the number of their jar; null until it was read. */
    private static Map<Integer, String> sChats;

    private Jars() {}

    private static Map<Integer, String> chats() {
        if (sChats == null) sChats = read(Config.getString(KEY, ""));
        return sChats;
    }

    private static void keep(Map<Integer, String> next) {
        if (next.equals(chats())) return;
        sChats = next;
        Config.putString(KEY, write(next));
    }

    /** The chat in a jar, or null. */
    static String in(int jar) {
        return chats().get(jar);
    }

    /** The jar of a chat, or 0. */
    static int of(String chat) {
        return of(chats(), chat);
    }

    /** These jars are there now, or other chats are quiet: none of them stays empty as long as there is somebody for it. */
    static void fill(List<Integer> there) {
        // Nothing is known about anybody yet.
        if (QuietChats.resting().isEmpty()) return;
        long now = System.currentTimeMillis();
        keep(fill(chats(), there, recent(), chat -> QuietChats.isKept(chat) && !isOver(QuietChats.activityOf(chat), now), QuietChats::isKnown));
    }

    /** The jar a chat goes into, one of these; 0 if there are none, or its last message is too old for one. */
    static int enter(String chat, List<Integer> there) {
        if (there.isEmpty() || !isRecent(QuietChats.activityOf(chat), System.currentTimeMillis())) return 0;
        Map<Integer, String> next = enter(chats(), there, recent(), QuietChats::isKnown, chat);
        keep(next);
        return of(next, chat);
    }

    /** Those of these with a chat in them right now. */
    static Set<Integer> taken(List<Integer> there) {
        Set<Integer> out = new HashSet<>();
        Set<String> recent = new HashSet<>(recent());
        for (int jar : there) if (recent.contains(in(jar))) out.add(jar);
        return out;
    }

    /** The quiet chats that belong in a jar, the latest first. */
    private static List<String> recent() {
        List<String> all = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (String chat : QuietChats.resting()) if (isRecent(QuietChats.activityOf(chat), now)) all.add(chat);
        return all;
    }

    // --- Rules -----------------------------------------------------------------------------------

    /** Whether something was less than a day ago. When that is not known it was not. */
    static boolean isRecent(long activity, long nowMs) {
        return activity > 0L && !isOver(activity, nowMs);
    }

    /** Whether it was a day ago or more. Instagram counts in millionths of a second, in some places in thousandths. */
    static boolean isOver(long activity, long nowMs) {
        if (activity <= 0L) return false;
        long at = activity > 100_000_000_000_000L ? activity / 1000L : activity < 100_000_000_000L ? activity * 1000L : activity;
        return nowMs - at >= DAY_MS;
    }

    static int of(Map<Integer, String> chats, String chat) {
        for (Map.Entry<Integer, String> one : chats.entrySet()) if (one.getValue().equals(chat)) return one.getKey();
        return 0;
    }

    /**
     * @param there the jars there are
     * @param resting the quiet chats with nothing new in them that belong in one, the latest first
     * @param kept whether a chat still belongs in one, also when it has something new
     * @param known whether Instagram has loaded it: the jar of another one is given away when it is needed
     */
    static Map<Integer, String> fill(Map<Integer, String> was, List<Integer> there, List<String> resting, Predicate<String> kept,
            Predicate<String> known) {
        Map<Integer, String> next = new TreeMap<>(was);
        next.values().removeIf(chat -> !kept.test(chat));
        List<Integer> free = free(next, there, known);
        for (String chat : resting) {
            if (free.isEmpty()) return next;
            if (of(next, chat) == 0) next.put(free.remove(0), chat);
        }
        // Somebody's jar may have been taken away.
        for (String chat : resting) {
            if (free.isEmpty() || next.containsKey(free.get(0))) return next;
            int jar = of(next, chat);
            if (there.contains(jar)) continue;
            next.remove(jar);
            next.put(free.remove(0), chat);
        }
        return next;
    }

    /** The empty ones, and then those of chats nothing is known about. */
    private static List<Integer> free(Map<Integer, String> chats, List<Integer> there, Predicate<String> known) {
        List<Integer> free = new ArrayList<>();
        for (int jar : there) if (!chats.containsKey(jar)) free.add(jar);
        for (int jar : there) if (chats.containsKey(jar) && !known.test(chats.get(jar))) free.add(jar);
        return free;
    }

    static Map<Integer, String> enter(Map<Integer, String> was, List<Integer> there, List<String> resting, Predicate<String> known, String chat) {
        Map<Integer, String> next = new TreeMap<>(was);
        int jar = of(next, chat);
        if (there.contains(jar)) return next;
        next.remove(jar);
        List<Integer> free = free(next, there, known);
        int into = free.isEmpty() ? 0 : free.get(0);
        // That of the one with the oldest message. Whoever is out for something new comes back to theirs.
        for (int i = resting.size() - 1; into == 0 && i >= 0; i--) {
            int other = of(next, resting.get(i));
            if (there.contains(other)) into = other;
        }
        next.put(into == 0 ? there.get(any(chat, there.size())) : into, chat);
        return next;
    }

    /** One of so many, always the same for a chat. */
    static int any(String chat, int many) {
        return Math.floorMod(chat.hashCode() * 31 + 17, many);
    }

    // --- Written down ------------------------------------------------------------------------------

    static String write(Map<Integer, String> chats) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Integer, String> one : chats.entrySet()) {
            out.append(out.length() == 0 ? "" : " ").append(one.getKey()).append('=').append(one.getValue());
        }
        return out.toString();
    }

    static Map<Integer, String> read(String text) {
        Map<Integer, String> out = new TreeMap<>();
        for (String one : text == null ? new String[0] : text.split(" ")) {
            int at = one.indexOf('=');
            try {
                if (at > 0 && at < one.length() - 1) out.put(Integer.parseInt(one.substring(0, at)), one.substring(at + 1));
            } catch (NumberFormatException e) {
                // the others are fine
            }
        }
        return out;
    }
}
