package com.frostagram.extension;

import android.graphics.Color;

/**
 * FrostAgram's colours for story rings. Instagram's servers can say which colours a
 * person's ring has, so replacing the ones inside the app is not enough: every ring colour
 * passes through here on its way to the screen. Its yellow to purple becomes light to pure
 * cyan, close friends' green becomes dark blue, and anything else (the grey of a watched
 * story, a blue) is left alone.
 *
 * The colours inside the app are replaced when it is built, with the same ramp: see
 * FrostPalette in the patches. Change both together. The pages Instagram's servers lay out
 * bring theirs along too, and pass through {@link #screenColor}. In a theme of another colour
 * {@link Tint} has the last word on all of them.
 */
public final class FrostColors {
    private FrostColors() {
    }

    /** Where along the brand gradient, purple to yellow, each step of cyan sits. */
    private static final float[] STOPS = {0f, 0.3f, 0.5f, 0.62f, 0.85f, 1f};
    private static final int[] RAMP = {0x00FFFF, 0x00FFFF, 0x00FFFF, 0x00FFFF, 0x66FFFF, 0xB8FFFF};

    static final int CLOSE_FRIENDS_START = 0x2456E8;
    static final int CLOSE_FRIENDS_END = 0x1A3FCB;

    /** Takes the place of {@link Color#parseColor} where a story ring reads its colours. */
    public static int ringColor(String color) {
        int argb = Color.parseColor(color);
        try {
            return ring(argb);
        } catch (Throwable t) {
            return argb;
        }
    }

    static int ring(int argb) {
        int red = argb >> 16 & 255, green = argb >> 8 & 255, blue = argb & 255;
        int max = Math.max(red, Math.max(green, blue)), min = Math.min(red, Math.min(green, blue));
        // A watched one, in a grey of the dark theme.
        if (max >= 0x24 && max <= 0x48 && max - min <= 0x12) return Tint.own(Tone.SEEN, argb);
        if (max < 115 || max - min < 0.4f * max) return argb;
        float range = max - min, hue;
        if (max == red) hue = 60f * (green - blue) / range;
        else if (max == green) hue = 120f + 60f * (blue - red) / range;
        else hue = 240f + 60f * (red - green) / range;
        if (hue < 0f) hue += 360f;

        int alpha = argb & 0xFF000000;
        // The lighter green starts the ring, the darker one ends it.
        if (hue >= 80f && hue <= 165f) return Tint.themed(Tone.FRIENDS, alpha | (max >= 195 ? CLOSE_FRIENDS_START : CLOSE_FRIENDS_END));
        if (hue > 62f && hue < 250f) return argb;
        float from = hue - 255f;
        if (from < -5f) from += 360f;
        return Tint.themed(Tone.RING, alpha | ramp(Math.max(0f, Math.min(1f, from / 160f))));
    }

    /**
     * A colour of one of the pages Instagram's servers lay out, as they arrive: its settings,
     * say. Purple and pink of the brand and the indigo of links and buttons turn cyan, dark
     * greys frosty. Red stays, which means something there, and so does everything else.
     */
    public static int screenColor(int argb) {
        try {
            int red = argb >> 16 & 255, green = argb >> 8 & 255, blue = argb & 255;
            int max = Math.max(red, Math.max(green, blue)), min = Math.min(red, Math.min(green, blue));
            if (blue == max && red < blue && max >= 115 && max - min >= 0.2f * max) {
                float hue = 240f + 60f * (red - green) / (max - min);
                // The brand's purple, as in charts, however dark it is.
                if (hue >= 250f && hue < 262f) return Tint.themed(Tone.LINK, argb & 0xFF000000 | 0x00FFFF);
                if (hue >= 220f && hue < 250f) {
                    int accent = accent(argb & 0xFFFFFF);
                    return Tint.themed(accent == DEEP ? Tone.BUTTON : Tone.LINK, argb & 0xFF000000 | accent);
                }
            }
            if (green == min && red - green >= 0.4f * max && blue - green >= 0.4f * max && blue >= 0.6f * red) return ring(argb);
            return Glass.grey(argb);
        } catch (Throwable t) {
            return argb;
        }
    }

    /** What Instagram writes your messages on, from the top of the screen to its bottom, and the same in cyan. */
    private static final int[] CHAT = {0xD300C5, 0x7638FA, 0x4A5DF9}, MINE = {0x00596E, 0x006B82, 0x00778E};

    /**
     * A colour of a chat's theme, as it is read. Only those of the one every chat starts with are exchanged: a theme
     * somebody picked for a chat keeps its own.
     */
    public static int chatColor(int argb) {
        try {
            for (int i = 0; i < CHAT.length; i++) {
                if ((argb & 0xFFFFFF) == CHAT[i]) return Tint.themed(Tone.MINE, argb & 0xFF000000 | MINE[i]);
            }
        } catch (Throwable ignored) {
            // it stays as it was
        }
        return argb;
    }

    /** What your messages are written on in a chat without a theme. */
    public static int[] chatColors() {
        int[] out = new int[CHAT.length];
        for (int i = 0; i < out.length; i++) out[i] = chatColor(0xFF000000 | CHAT[i]);
        return out;
    }

    /** The indigo of Instagram's main buttons, and what it becomes under white text. */
    private static final int BUTTON = 0x4A5DF9, DEEP = 0x0087A6;

    /** Blues at least this light are drawn on black, as text or marks. */
    private static final double ON_BLACK = 0.2;

    /** Pure cyan for a blue drawn on black; for a darker one a cyan as dark, as white text or a white page needs. */
    private static int accent(int rgb) {
        if (rgb == BUTTON) return DEEP;
        double target = luminance(rgb), low = 0, high = 2;
        if (target >= ON_BLACK) return 0x00FFFF;
        for (int i = 0; i < 20; i++) {
            double middle = (low + high) / 2;
            if (luminance(cyan(middle)) < target) low = middle;
            else high = middle;
        }
        return cyan(high);
    }

    /** Black at 0, pure cyan at 1, white at 2. */
    private static int cyan(double level) {
        double white = Math.max(0, level - 1), full = Math.min(1, level);
        int out = 0;
        for (double part : new double[]{0, 0.82, 1}) {
            out = out << 8 | (int) Math.round((part * full + (1 - part * full) * white) * 255);
        }
        return out;
    }

    private static double luminance(int rgb) {
        double[] weights = {0.0722, 0.7152, 0.2126};
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            double part = (rgb >> 8 * i & 255) / 255.0;
            sum += weights[i] * (part <= 0.04045 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4));
        }
        return sum;
    }

    private static int ramp(float at) {
        int i = 1;
        while (i < STOPS.length - 1 && at > STOPS[i]) i++;
        float part = (at - STOPS[i - 1]) / (STOPS[i] - STOPS[i - 1]);
        int a = RAMP[i - 1], b = RAMP[i], out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int x = a >> shift & 255, y = b >> shift & 255;
            out |= Math.round(x + (y - x) * part) << shift;
        }
        return out;
    }
}
