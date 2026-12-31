package com.frostagram.extension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * What is in the cellar, and what stands in front of what. Jars and barrels are FrostAgram's own
 * arrangement at first: two barrels, and a jar for each quiet chat, which {@link CellarArt} finds a place
 * for. With the first change on their page ({@link CellarSettings}) each becomes a thing of its own, and they
 * stay the way they were put. Stickers ({@link Stickers}) are there either way. For the main thread.
 */
final class Cellar {

    static final int MOST = 40;
    private static final String THINGS = "cellar_things", LAYERS = "cellar_layers", DARK = "cellar_dark", OWN = "own";
    private static final List<Thing> AUTOMATIC = Arrays.asList(
            Thing.of(2, Thing.BARREL), Thing.of(1, Thing.BARREL), Thing.of(3, Thing.JARS));

    /** What the user made of it, or null. */
    private static List<Thing> sThings;
    /** The same arrangement as single things, while the page to change it is open and nothing was changed. */
    private static List<Thing> sDraft;
    private static boolean sRead;

    private Cellar() {}

    private static void read() {
        if (sRead) return;
        sRead = true;
        String text = Config.getString(THINGS, "");
        sThings = text.startsWith(OWN) ? Thing.read(text) : null;
        String[] layers = Config.getString(LAYERS, "").split(",");
        for (int i = 0; i < AUTOMATIC.size(); i++) {
            // Behind all stickers, unless one was put behind them.
            AUTOMATIC.get(i).layer = i - AUTOMATIC.size();
            if (layers.length != AUTOMATIC.size()) continue;
            try {
                AUTOMATIC.get(i).layer = Integer.parseInt(layers[i]);
            } catch (NumberFormatException e) {
                // back there
            }
        }
    }

    /** The arrangement that comes with FrostAgram, without stickers. */
    static List<Item> automatic() {
        return new ArrayList<>(AUTOMATIC);
    }

    static List<Thing> things() {
        read();
        return sThings != null ? sThings : sDraft != null ? sDraft : AUTOMATIC;
    }

    /** Whether it is the user's own arrangement. */
    static boolean isOwn() {
        read();
        return sThings != null;
    }

    /** Whether each jar is a thing of its own now. */
    static boolean isLoose() {
        return things() != AUTOMATIC;
    }

    /** Everything, from the back to the front. What is in a barrel comes with that, in the same order. */
    static List<Item> order() {
        List<Item> all = new ArrayList<>(things());
        all.addAll(Stickers.all());
        all.sort(Comparator.comparingInt(one -> one.layer));
        return all;
    }

    // --- The page that changes it --------------------------------------------------------------

    /** Have each jar and barrel by itself, the way they are drawn. Nothing is kept until one is changed. */
    static void loosen(List<Thing> drawn) {
        if (!isLoose()) sDraft = drawn;
    }

    /** That page is gone. */
    static void forget() {
        sDraft = null;
    }

    /** The one that this is now: a page may still have it from before those were made anew. */
    static Item same(Item one) {
        if (!(one instanceof Thing)) return Stickers.all().contains(one) ? one : null;
        for (Thing other : things()) if (other.id == ((Thing) one).id) return other;
        return null;
    }

    static List<Thing> barrels() {
        List<Thing> all = new ArrayList<>();
        for (Thing one : things()) if (one.isBarrel()) all.add(one);
        return all;
    }

    /** A new one, or null if there is no more room. {@link CellarArt#findPlace} knows where to put it. */
    static Thing add(int kind) {
        if (things().size() >= MOST) return null;
        int id = 0;
        for (Thing one : things()) id = Math.max(id, one.id);
        Thing made = Thing.of(id + 1, kind);
        things().add(made);
        return made;
    }

    /** Take it away. What was in it stands on the ground then. */
    static void remove(Thing one) {
        things().remove(one);
        if (one.isBarrel()) empty(one.id, one.x);
    }

    private static void empty(int barrel, float x) {
        for (Item other : order()) {
            if (other.in != barrel) continue;
            other.in = 0;
            other.moveTo(x + other.x * 0.1f, 1f);
        }
    }

    /** Back to the arrangement that comes with FrostAgram. */
    static void reset() {
        List<Thing> before = things();
        if (before == AUTOMATIC) return;
        for (int i = 0; i < AUTOMATIC.size(); i++) {
            Thing one = AUTOMATIC.get(i);
            one.layer = Item.FRONT;
            for (Thing other : before) {
                if (one.isBarrel() ? other.id == one.id && other.isBarrel() : !other.isBarrel()) one.layer = Math.min(one.layer, other.layer);
            }
            if (one.layer == Item.FRONT) one.layer = i - AUTOMATIC.size();
        }
        for (Thing one : before) if (one.isBarrel() && one.id > 2) empty(one.id, one.x);
        sThings = sDraft = null;
        save();
    }

    // --- Its lantern --------------------------------------------------------------------------------

    static boolean isLit() {
        return Config.getString(DARK, "").isEmpty();
    }

    /** Hang it up, or take it away with all of its light. */
    static void light(boolean on) {
        Config.putString(DARK, on ? "" : "1");
        CellarScene.redraw();
    }

    // --- Layers -----------------------------------------------------------------------------------

    /** The next one in front of it, or behind it, that this is true for. Only what is in the same barrel, or in none, counts. */
    static Item next(Item one, boolean front, Predicate<Item> which) {
        List<Item> all = order();
        for (int i = all.indexOf(one) + (front ? 1 : -1); i >= 0 && i < all.size(); i += front ? 1 : -1) {
            Item other = all.get(i);
            if (other.in == one.in && which.test(other)) return other;
        }
        return null;
    }

    /** Put it right in front of that one, or right behind it. */
    static void put(Item one, Item other, boolean front) {
        List<Item> all = order();
        if (one == other || !all.remove(one)) return;
        all.add(all.indexOf(other) + (front ? 1 : 0), one);
        number(all);
    }

    private static void number(List<Item> all) {
        for (int i = 0; i < all.size(); i++) all.get(i).layer = i;
    }

    // --- Keeping it --------------------------------------------------------------------------------

    /** A jar or barrel was changed: from now on it is the user's own arrangement. */
    static void changed() {
        read();
        if (sThings == null) sThings = sDraft;
        sDraft = null;
        save();
    }

    /** Keep everything as it is now, and show it so. */
    static void save() {
        number(order());
        StringBuilder layers = new StringBuilder();
        for (Thing one : AUTOMATIC) layers.append(layers.length() == 0 ? "" : ",").append(one.layer);
        Config.putString(THINGS, sThings == null ? "" : OWN + ";" + Thing.write(sThings));
        Config.putString(LAYERS, layers.toString());
        Stickers.write();
        CellarScene.redraw();
        MessagesPage.updateSoon();
    }
}
