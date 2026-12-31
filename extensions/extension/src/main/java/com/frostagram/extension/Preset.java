package com.frostagram.extension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** All colours at once, to come back to: the theme's, those of single elements, and whether they are vibrant. */
final class Preset {

    static final int MOST = 12;
    /** How many colours of elements are told apart in what stands for it. */
    private static final int SHOWN = 3;

    final int color;
    final boolean vivid;
    private final int[] own;

    Preset(int color, int[] own, boolean vivid) {
        this.color = color;
        this.own = own.clone();
        this.vivid = vivid;
    }

    /** The elements' own colours, as {@link Tint} keeps them. */
    int[] own() {
        return own.clone();
    }

    boolean isSame(Preset other) {
        return color == other.color && vivid == other.vivid && Arrays.equals(own, other.own);
    }

    /** What it is shown with: the theme's colour, and the first few of the others. */
    List<Integer> colors() {
        List<Integer> out = new ArrayList<>();
        out.add(color);
        for (int one : own) if (one != 0 && !out.contains(one) && out.size() <= SHOWN) out.add(one);
        return out;
    }

    /** The one among these that is the same, or -1. */
    static int find(List<Preset> all, Preset one) {
        for (int i = 0; i < all.size(); i++) if (all.get(i).isSame(one)) return i;
        return -1;
    }

    // --- Written down ---------------------------------------------------------------------

    /** As "00ffff|0|stone=ff8844,wood=…;…". */
    static String write(List<Preset> all) {
        StringBuilder out = new StringBuilder();
        for (Preset one : all) {
            if (out.length() > 0) out.append(';');
            out.append(String.format(Locale.ROOT, "%06x", one.color & 0xFFFFFF)).append(one.vivid ? "|1|" : "|0|").append(Tone.write(one.own));
        }
        return out.toString();
    }

    /** Those written down like that. What cannot be read is left out. */
    static List<Preset> read(String text) {
        List<Preset> all = new ArrayList<>();
        if (text == null) return all;
        for (String line : text.split(";")) {
            String[] parts = line.split("\\|", -1);
            int color = parts.length == 3 ? Shade.parse(parts[0]) : 0;
            if (color != 0) all.add(new Preset(Shade.readable(color), Tone.read(parts[2]), parts[1].equals("1")));
        }
        return all;
    }
}
