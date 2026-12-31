package com.frostagram.extension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Where one sticker is in the cellar, and which picture it has ({@link Stickers}). */
final class Sticker extends Item {

    /** How high one can be, and how high a new one is. */
    static final float LOWEST = 12f, HIGHEST = 150f, NEW = 44f;
    /** The least that is left of a picture, and all of it. */
    static final float NARROWEST = 0.06f;
    static final float[] ALL = {0f, 0f, 1f, 1f};
    /** Where new ones go, one after the other. */
    private static final float[] PLACES = {0.1f, -0.35f, 0.5f, -0.1f, 0.3f, -0.6f};

    /** The name of its picture. */
    final String file;
    /** The part of the picture that is left: its left, top, right and bottom from 0 to 1. Null for all of it. */
    float[] crop;

    Sticker(String file, float x, float y, float size, float turn, boolean mirrored) {
        this.file = file;
        this.x = limit(x, -WIDEST, WIDEST);
        this.y = limit(y, 0.05f, NEAREST);
        this.size = limit(size, LOWEST, HIGHEST);
        this.turn = Math.abs(turn) <= 180f ? turn : 0f;
        this.mirrored = mirrored;
    }

    /** A new one on the ground, next to this many others. */
    static Sticker of(String file, int others) {
        return new Sticker(file, PLACES[others % PLACES.length], 1f, NEW, 0f, false);
    }

    @Override float lowest() { return LOWEST; }
    @Override float highest() { return HIGHEST; }

    /** Keep only this part of the picture. What is too narrow to be one is made wider. */
    void cropTo(float... sides) {
        float[] to = sides.length == 4 ? sides.clone() : ALL;
        for (int i = 0; i < 2; i++) {
            to[i] = limit(to[i], 0f, 1f - NARROWEST);
            to[i + 2] = limit(to[i + 2], to[i] + NARROWEST, 1f);
        }
        crop = Arrays.equals(to, ALL) ? null : to;
    }

    // --- Written down ---------------------------------------------------------------------

    /** What it always has, then the four sides if it is cropped, then the rest by name. */
    static String write(List<Sticker> all) {
        StringBuilder out = new StringBuilder();
        for (Sticker one : all) {
            if (out.length() > 0) out.append(';');
            out.append(String.format(Locale.ROOT, "%s,%.4f,%.4f,%.2f,%.1f,%d", one.file, one.x, one.y, one.size, one.turn, one.mirrored ? 1 : 0));
            if (one.crop != null) for (float side : one.crop) out.append(String.format(Locale.ROOT, ",%.4f", side));
            if (one.in != 0) out.append(",in=").append(one.in);
            if (one.layer != FRONT) out.append(",layer=").append(one.layer);
        }
        return out.toString();
    }

    /** Those written down like that. What cannot be read is left out. */
    static List<Sticker> read(String text) {
        List<Sticker> all = new ArrayList<>();
        if (text == null) return all;
        for (String line : text.split(";")) {
            List<String> parts = new ArrayList<>(), named = new ArrayList<>();
            for (String part : line.split(",")) (part.indexOf('=') < 0 ? parts : named).add(part);
            if (parts.size() != 6 && parts.size() != 10 || !parts.get(0).matches("[a-z0-9]+\\.png")) continue;
            try {
                float[] at = new float[parts.size()];
                for (int i = 1; i < at.length; i++) at[i] = Float.parseFloat(parts.get(i));
                Sticker one = new Sticker(parts.get(0), at[1], at[2], at[3], at[4], at[5] == 1f);
                if (at.length == 10) one.cropTo(at[6], at[7], at[8], at[9]);
                for (String part : named) {
                    String value = part.substring(part.indexOf('=') + 1);
                    if (part.startsWith("in=")) one.in = Integer.parseInt(value);
                    else if (part.startsWith("layer=")) one.layer = Integer.parseInt(value);
                }
                if (one.in != 0) one.moveIn(at[1], at[2]);
                all.add(one);
            } catch (NumberFormatException e) {
                // the others are fine
            }
        }
        return all;
    }
}
