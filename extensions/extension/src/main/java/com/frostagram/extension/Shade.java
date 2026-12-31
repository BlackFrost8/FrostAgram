package com.frostagram.extension;

/**
 * What the shades of cyan FrostAgram is made of become in another colour. Every one of them is
 * some black, some cyan and some white; the cyan in it is exchanged, the rest stays. So the
 * accent itself becomes exactly the colour, a deep one stays deep and a frosty grey a grey.
 */
final class Shade {

    static final int CYAN = 0xFF00FFFF;

    /** How light cyan is, from 0 to 1, and how light the deepest of its fills under white text. */
    private static final double BRIGHT = 0.7874, DEEP = 0.2, DEEP_VIVID = 0.24;
    /** Text and lines in the accent are drawn on black. Below this they could not be read there. */
    static final double READABLE = 0.16;
    /** The other end of the slider, as a step between the pure colour at 1 and white at 2. */
    private static final double PALEST = 1.85;

    /** Close friends in Instagram's own green, for when their blue would look like everyone's. */
    private static final int FRIENDS_START = 0x1CD164, FRIENDS_END = 0x15A24D;

    private Shade() {}

    /** One of FrostAgram's own colours, in a theme with this accent. */
    static int of(int argb, int accent) {
        int rgb = argb & 0xFFFFFF, theme = accent & 0xFFFFFF, alpha = argb & 0xFF000000;
        if (theme == (CYAN & 0xFFFFFF)) return argb;
        if (rgb == FrostColors.CLOSE_FRIENDS_START) return isBlue(theme) ? alpha | FRIENDS_START : argb;
        if (rgb == FrostColors.CLOSE_FRIENDS_END) return isBlue(theme) ? alpha | FRIENDS_END : argb;
        int most = 0, least = 255;
        for (int shift = 0; shift <= 16; shift += 8) {
            most = Math.max(most, rgb >> shift & 255);
            least = Math.min(least, rgb >> shift & 255);
        }
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            double part = (theme >> 8 * i & 255) / 255.0;
            out[i] = part * most + (1 - part) * least;
        }
        // Yellow is far lighter than cyan. What has white text on it, or is only just lighter than
        // the page, must not get lighter for that; the accent itself may.
        double was = luminance(rgb), room = Math.max(0, Math.min(1, (was - DEEP) / (BRIGHT - DEEP)));
        double limit = was * (1 + (Math.max(1, luminance(theme) / BRIGHT) - 1) * room * room * (3 - 2 * room));
        for (int i = 0; i < 2; i++) {
            double is = luminance(join(out));
            if (is <= limit) break;
            double less = Math.pow(limit / is, 1 / 2.2);
            for (int j = 0; j < 3; j++) out[j] *= less;
        }
        return alpha | join(out);
    }

    /** The same with Vibrancy or without. The accent itself is exactly the one picked either way. */
    static int of(int argb, int accent, boolean vivid) {
        int rgb = argb & 0xFFFFFF, out = of(argb, accent);
        return !vivid || rgb == (CYAN & 0xFFFFFF) || rgb == FrostColors.CLOSE_FRIENDS_START || rgb == FrostColors.CLOSE_FRIENDS_END ? out : vivid(out);
    }

    /** What is greyish gets more of its hue, and what is dark gets a little lighter. Greys and white stay. */
    static int vivid(int argb) {
        int red = argb >> 16 & 255, green = argb >> 8 & 255, blue = argb & 255;
        int most = Math.max(red, Math.max(green, blue)), least = Math.min(red, Math.min(green, blue));
        if (most == least) return argb;
        double strength = 1 - Math.pow(least / (double) most, 3), light = 255 * Math.pow(most / 255.0, 1 - 0.2 * strength);
        int out = argb >>> 24;
        for (int part : new int[]{red, green, blue}) {
            out = out << 8 | (int) Math.round(light * (1 - strength * (most - part) / (most - least)));
        }
        // White text is still to be read on what it could be read on.
        double is = luminance(out);
        return is > DEEP_VIVID && luminance(argb) <= DEEP + 0.01 ? out & 0xFF000000 | scaled(out & 0xFFFFFF, Math.pow(DEEP_VIVID / is, 1 / 2.2)) : out;
    }

    /**
     * What a colour becomes that is as light next to {@code main} as this one, once
     * {@code chosen} is there instead. So the main one becomes exactly the one chosen.
     */
    static int like(int argb, int main, int chosen) {
        int alpha = argb & 0xFF000000, rgb = chosen & 0xFFFFFF;
        double was = luminance(argb), light = luminance(main);
        if (Math.abs(was - light) < 0.002) return alpha | rgb;
        return alpha | (was < light ? scaled(rgb, Math.pow(was / light, 1 / 2.2)) : whiter(rgb, (was - light) / (1 - light)));
    }

    /** A colour to be the accent: itself, or as much brighter as it takes to be read on black. */
    static int readable(int color) {
        return within(color, READABLE, 1);
    }

    /** A colour, or as much brighter or darker as it takes to be this light at least and at most. */
    static int within(int color, double least, double greatest) {
        int rgb = color & 0xFFFFFF;
        double light = luminance(rgb);
        // One that was made as light as it may be is that, give or take what rounding does.
        if (light > greatest + 0.004) return 0xFF000000 | step(rgb, lowest(rgb, greatest));
        if (light >= least) return 0xFF000000 | rgb;
        int most = Math.max(rgb >> 16, Math.max(rgb >> 8 & 255, rgb & 255));
        // As bright as it goes, and only from there on paler.
        int full = most == 0 ? 0xFFFFFF : scaled(rgb, 255.0 / most);
        return 0xFF000000 | step(full, lowest(full, least));
    }

    /** Whether text on this accent has to be light instead of dark. */
    static boolean isDark(int accent) {
        return luminance(accent) < 0.19;
    }

    /**
     * A colour from red at 0 around to red at 360, in a shade from 0 to 1: the deepest that can
     * be read on black, over the pure colour, to nearly white.
     */
    static int at(float hue, float shade) {
        return at(hue, 1f, shade, READABLE, 1);
    }

    /**
     * The same between other bounds, and with only some of its hue: a grey as light as it at a
     * strength of 0.
     */
    static int at(float hue, float strength, float shade, double least, double most) {
        int pure = pure(hue);
        double low = lowest(pure, least), high = Math.min(palest(strength), lowest(pure, most));
        int full = step(pure, low + (high - low) * Math.max(0f, Math.min(1f, shade)));
        if (strength >= 1f) return 0xFF000000 | full;
        int out = mixed(grey(luminance(full)), full, strength) & 0xFFFFFF;
        // Half of one and half of the other is not as light as they are.
        double is = luminance(out);
        return 0xFF000000 | (is > 0 ? scaled(out, Math.pow(luminance(full) / is, 1 / 2.2)) : out);
    }

    /** Which shade of its hue a colour is, by how light it is. */
    static float shade(int color) {
        return shade(color, READABLE, 1, PALEST);
    }

    static float shade(int color, double least, double most) {
        return shade(color, least, most, palest(part(color)));
    }

    private static float shade(int color, double least, double most, double palest) {
        int pure = pure(hue(color));
        double low = lowest(pure, least), high = Math.min(palest, lowest(pure, most)), at = lowest(pure, luminance(color));
        return high <= low ? 0f : (float) Math.max(0, Math.min(1, (at - low) / (high - low)));
    }

    /** A grey goes all the way to white, where a colour would no longer be one. */
    private static double palest(float strength) {
        return 2 - (2 - PALEST) * strength;
    }

    /** How much of its hue a colour has, next to the strongest one that is as light, from 0 to 1. */
    static float part(int color) {
        int pure = pure(hue(color)), full = range(step(pure, lowest(pure, luminance(color))));
        return full == 0 ? 0f : Math.min(1f, range(color) / (float) full);
    }

    private static int range(int color) {
        int red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
        return Math.max(red, Math.max(green, blue)) - Math.min(red, Math.min(green, blue));
    }

    /** From one colour at 0 to the other at 1. */
    static int mixed(int from, int to, float part) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int a = from >> shift & 255, b = to >> shift & 255;
            out = out << 8 | Math.round(a + (b - a) * Math.max(0f, Math.min(1f, part)));
        }
        return out;
    }

    private static int grey(double light) {
        int part = (int) Math.round(255 * (light <= 0.0031308 ? light * 12.92 : 1.055 * Math.pow(light, 1 / 2.4) - 0.055));
        return part << 16 | part << 8 | part;
    }

    private static int pure(float hue) {
        int rgb = 0;
        for (int from : new int[]{0, 240, 120}) {
            float away = Math.abs((hue + from) % 360f - 180f) / 60f - 1f;
            rgb = rgb << 8 | Math.round(255f * Math.max(0f, Math.min(1f, away)));
        }
        return rgb;
    }

    /** From black at 0, over the colour at 1, to white at 2. */
    private static int step(int rgb, double at) {
        return at <= 1 ? scaled(rgb, at) : whiter(rgb, at - 1);
    }

    /** The first such step that is this light. */
    private static double lowest(int rgb, double light) {
        double low = 0, high = 2;
        for (int i = 0; i < 16; i++) {
            double middle = (low + high) / 2;
            if (luminance(step(rgb, middle)) < light) low = middle;
            else high = middle;
        }
        return high;
    }

    /**
     * Which of these looks most like a colour. How light it is counts little: a dark blue is a
     * blue rather than a grey.
     */
    static int nearest(int color, int[] among) {
        int at = 0;
        double least = Double.MAX_VALUE;
        double[] own = tone(color);
        for (int i = 0; i < among.length; i++) {
            double[] other = tone(among[i]);
            double light = 0.3 * (own[0] - other[0]), red = own[1] - other[1], yellow = own[2] - other[2];
            double away = light * light + red * red + yellow * yellow;
            if (away >= least) continue;
            least = away;
            at = i;
        }
        return at;
    }

    /** A colour as bright as it goes, as an eye sees it (OKLab): how light, how red, how yellow. */
    private static double[] tone(int color) {
        int rgb = color & 0xFFFFFF, most = Math.max(rgb >> 16, Math.max(rgb >> 8 & 255, rgb & 255));
        if (most > 0) rgb = scaled(rgb, 255.0 / most);
        double red = linear(rgb >> 16 & 255), green = linear(rgb >> 8 & 255), blue = linear(rgb & 255);
        double l = Math.cbrt(0.4122 * red + 0.5363 * green + 0.0514 * blue), m = Math.cbrt(0.2119 * red + 0.6807 * green + 0.1074 * blue),
                s = Math.cbrt(0.0883 * red + 0.2817 * green + 0.63 * blue);
        return new double[]{0.2105 * l + 0.7936 * m - 0.0041 * s, 1.978 * l - 2.4286 * m + 0.4506 * s, 0.0259 * l + 0.7828 * m - 0.8087 * s};
    }

    static float hue(int color) {
        int red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
        int most = Math.max(red, Math.max(green, blue)), range = most - Math.min(red, Math.min(green, blue));
        if (range == 0) return 0f;
        float hue = most == red ? 60f * (green - blue) / range
                : most == green ? 120f + 60f * (blue - red) / range : 240f + 60f * (red - green) / range;
        return hue < 0f ? hue + 360f : hue;
    }

    /** How much of a colour is not white or grey, from 0 to 1. */
    static float strength(int color) {
        int red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
        int most = Math.max(red, Math.max(green, blue));
        return most == 0 ? 0f : 1f - Math.min(red, Math.min(green, blue)) / (float) most;
    }

    /** "#00ffff": in capitals the cellar font is hard to read. */
    static String code(int color) {
        return String.format(java.util.Locale.ROOT, "#%06x", color & 0xFFFFFF);
    }

    /** The colour of such a code, with or without its #, or 0 if it is not one. */
    static int parse(String code) {
        String digits = code.trim();
        if (digits.startsWith("#")) digits = digits.substring(1);
        return digits.matches("[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(digits, 16) : 0;
    }

    private static boolean isBlue(int rgb) {
        float hue = hue(rgb);
        return strength(rgb) > 0.3f && hue > 200f && hue < 262f;
    }

    private static int scaled(int rgb, double by) {
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) out[i] = (rgb >> 8 * i & 255) * by;
        return join(out);
    }

    private static int whiter(int rgb, double part) {
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) out[i] = (rgb >> 8 * i & 255) * (1 - part) + 255 * part;
        return join(out);
    }

    /** Blue first. */
    private static int join(double[] parts) {
        int rgb = 0;
        for (int i = 0; i < 3; i++) rgb |= (int) Math.round(Math.max(0, Math.min(255, parts[i]))) << 8 * i;
        return rgb;
    }

    static double luminance(int rgb) {
        return 0.2126 * linear(rgb >> 16 & 255) + 0.7152 * linear(rgb >> 8 & 255) + 0.0722 * linear(rgb & 255);
    }

    private static double linear(int part) {
        double value = part / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
