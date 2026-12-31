package com.frostagram.extension;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A jar, a bottle or a barrel of the cellar. {@link Wares} draws them. */
final class Thing extends Item {

    /** What it is: a jar with a lid, a round one with a cloth over it, a bottle, or a barrel. */
    static final int JAR = 0, ROUND = 1, BOTTLE = 2, BARREL = 3;
    /** All jars there are, while there is one for each quiet chat. */
    static final int JARS = 4;
    static final float LOWEST = 9f, HIGHEST = 90f;
    /** How wide and how high a new one of each kind is. */
    private static final float[][] NEW = {{14f, 21f}, {17f, 16f}, {11f, 27f}, {34f, 36f}, {14f, 21f}};
    private static final String[] NAMES = {"Jar", "Round jar", "Bottle", "Barrel", "Jars"};

    final int id, kind;
    /** How wide it is for its height. */
    final float wide;
    /** How far up a jar is filled. */
    final float full;

    Thing(int id, int kind, float x, float y, float size, float wide, float full) {
        this.id = id;
        this.kind = kind;
        this.x = limit(x, -WIDEST, WIDEST);
        this.y = limit(y, 0.05f, NEAREST);
        this.size = limit(size, LOWEST, HIGHEST);
        this.wide = limit(wide, 0.2f, 3f);
        this.full = limit(full, 0f, 1f);
    }

    /** A new one with this number, for whoever finds a place for it. */
    static Thing of(int id, int kind) {
        // Not all filled alike.
        return new Thing(id, kind, 0f, 1f, NEW[kind][1], NEW[kind][0] / NEW[kind][1], 0.3f + id * 7 % 10 * 0.035f);
    }

    static String name(int kind) {
        return NAMES[kind];
    }

    boolean isBarrel() {
        return kind == BARREL;
    }

    @Override float lowest() { return LOWEST; }
    @Override float highest() { return HIGHEST; }

    // --- Written down ---------------------------------------------------------------------

    static String write(List<Thing> all) {
        StringBuilder out = new StringBuilder();
        for (Thing one : all) {
            if (out.length() > 0) out.append(';');
            out.append(String.format(Locale.ROOT, "%d,%d,%.4f,%.4f,%.2f,%.3f,%.2f,%.1f,%d,%d", one.id, one.kind, one.x, one.y, one.size,
                    one.wide, one.full, one.turn, one.in, one.layer));
        }
        return out.toString();
    }

    /** Those written down like that. What cannot be read is left out. */
    static List<Thing> read(String text) {
        List<Thing> all = new ArrayList<>();
        if (text == null) return all;
        for (String line : text.split(";")) {
            String[] parts = line.split(",");
            if (parts.length != 10) continue;
            try {
                int id = Integer.parseInt(parts[0]), kind = Integer.parseInt(parts[1]);
                if (id <= 0 || kind < 0 || kind > BARREL) continue;
                float x = Float.parseFloat(parts[2]), y = Float.parseFloat(parts[3]);
                Thing one = new Thing(id, kind, x, y, Float.parseFloat(parts[4]), Float.parseFloat(parts[5]), Float.parseFloat(parts[6]));
                one.turnTo(Float.parseFloat(parts[7]));
                one.in = kind == BARREL ? 0 : Integer.parseInt(parts[8]);
                one.layer = Integer.parseInt(parts[9]);
                if (one.in != 0) one.moveIn(x, y);
                all.add(one);
            } catch (NumberFormatException e) {
                // the others are fine
            }
        }
        return all;
    }
}
