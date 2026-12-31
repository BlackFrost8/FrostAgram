package com.frostagram.extension;

/**
 * Takes the colours out of a picture, so that it can stand in the cellar ({@link CellarArt}) in the
 * theme's. What comes out is how light each point is (as a grey) and how much of it shows (as its
 * alpha). All that can be seen in the picture can still be seen in that: a dark one stays dark, with
 * its folds a little clearer. It has no light of its own, that is the lantern's.
 */
final class StickerFilter {

    /** How far apart two colours of one background can be, by their most different part, and in a black one. */
    private static final int SAME = 34, SAME_BLACK = 12, SOFT = 60;
    /** How light a picture in one tone becomes, and how far apart its tones are at most. */
    private static final float PLAIN = 0.62f;
    private static final int PLAIN_RANGE = 12;
    /** How light one is on the whole: the darkest and the lightest are brought here, as far as that goes without looking like another. */
    private static final float DARKEST = 0.24f, LIGHTEST = 0.6f, MOST_LIFTED = 0.5f, MOST_LOWERED = 2.2f;
    /** How much of its own lightness the darkest tone keeps: red is not black, not even next to white. */
    private static final float OWN = 0.8f;
    /** How much clearer its details get. */
    private static final float CLEARER = 0.55f;
    /** What counts as black, and as a detail in it. */
    private static final int BLACK = 9, DETAIL = 26;

    private StickerFilter() {}

    /** Change these pixels in place. */
    static void frost(int[] pixels, int width, int height) {
        boolean photo = false;
        if (!isFilled(pixels, width, height)) {
            if (isCutFromBlack(pixels, width, height)) fade(pixels, width, height);
        } else if (!cut(pixels, width, height)) {
            round(pixels, width, height);
            photo = true;
        }
        if (!photo) clean(pixels, width, height);

        // Its lightest tone becomes the lightest there is and its darkest comes close to black, but for a few stray points.
        int[] tones = new int[256];
        int all = 0;
        for (int pixel : pixels) {
            if (pixel >>> 24 < 128) continue;
            tones[tone(pixel)]++;
            all++;
        }
        int dark = reach(tones, all * 0.004f), light = reach(tones, all * 0.996f);
        boolean plain = light - dark < PLAIN_RANGE;
        float least = OWN * dark / 255f;
        float[] at = new float[256];
        double mean = 0;
        for (int i = 0; i < 256; i++) {
            at[i] = plain ? PLAIN : least + (1f - least) * clamp((i - dark) / (float) (light - dark));
            if (all > 0) mean += at[i] * tones[i] / all;
        }
        double wanted = Math.max(DARKEST, Math.min(LIGHTEST, mean));
        if (!plain && wanted != mean && mean > 0 && mean < 1) {
            double bend = Math.max(MOST_LIFTED, Math.min(MOST_LOWERED, Math.log(wanted) / Math.log(mean)));
            for (int i = 0; i < 256; i++) at[i] = (float) Math.pow(at[i], bend);
        }

        float[] here = new float[pixels.length], there = new float[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            there[i] = (pixels[i] >>> 24) / 255f;
            here[i] = fine(at, pixels[i]) * there[i];
        }
        int reach = Math.max(2, Math.max(width, height) / 40);
        float[] around = blurred(here, width, height, reach), part = blurred(there, width, height, reach);
        for (int i = 0; i < pixels.length; i++) {
            if (there[i] == 0f) {
                pixels[i] = 0;
                continue;
            }
            float is = fine(at, pixels[i]);
            float clear = clamp(is + CLEARER * (is - around[i] / part[i]));
            pixels[i] = pixels[i] & 0xFF000000 | Math.round(clear * 255f) * 0x010101;
        }
    }

    /** The part of it with anything on it: left, top, right and bottom, or null if there is none. */
    static int[] bounds(int[] pixels, int width, int height) {
        int left = width, top = height, right = 0, bottom = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (pixels[y * width + x] >>> 24 < 12) continue;
                left = Math.min(left, x);
                right = Math.max(right, x + 1);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y + 1);
            }
        }
        return right <= left ? null : new int[]{left, top, right, bottom};
    }

    // --- Pictures that fill their frame ---------------------------------------------------------

    /** Whether it has no see-through surroundings, as a photo or a logo on white. */
    private static boolean isFilled(int[] pixels, int width, int height) {
        int solid = 0, all = 0;
        for (int x = 0; x < width; x++) {
            solid += solid(pixels[x]) + solid(pixels[(height - 1) * width + x]);
            all += 2;
        }
        for (int y = 0; y < height; y++) {
            solid += solid(pixels[y * width]) + solid(pixels[y * width + width - 1]);
            all += 2;
        }
        return solid > all * 0.94f;
    }

    private static int solid(int pixel) {
        return pixel >>> 24 > 240 ? 1 : 0;
    }

    /**
     * Whether this is a very dark picture that is black all along one side. In one that is all black,
     * such as a logo, or has black shoes, that belongs to it.
     */
    private static boolean isCutFromBlack(int[] pixels, int width, int height) {
        int all = 0, dim = 0, light = 0;
        for (int pixel : pixels) {
            if (pixel >>> 24 < 128) continue;
            int tone = tone(pixel);
            all++;
            if (tone > DETAIL) light++;
            else if (tone > BLACK) dim++;
        }
        if (dim < all * 0.03f || light > all * 0.25f) return false;
        int top = 0, bottom = 0, left = 0, right = 0;
        for (int x = 0; x < width; x++) {
            top += black(pixels[x]);
            bottom += black(pixels[(height - 1) * width + x]);
        }
        for (int y = 0; y < height; y++) {
            left += black(pixels[y * width]);
            right += black(pixels[y * width + width - 1]);
        }
        return Math.max(top, bottom) >= width * 0.9f || Math.max(left, right) >= height * 0.9f;
    }

    private static int black(int pixel) {
        return pixel >>> 24 >= 12 && tone(pixel) <= BLACK ? 1 : 0;
    }

    /**
     * What was cut out of a black picture often has some of that left at its foot, which nobody saw on
     * black. From the frame inwards that gets lost, up to where there is something to see.
     */
    private static void fade(int[] pixels, int width, int height) {
        int far = Math.max(3, Math.max(width, height) / 6), count = 0;
        int[] next = new int[pixels.length], steps = new int[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int x = i % width, y = i / width;
            if (x > 0 && y > 0 && x < width - 1 && y < height - 1 || pixels[i] >>> 24 < 12 || tone(pixels[i]) > BLACK) continue;
            steps[i] = 1;
            next[count++] = i;
        }
        for (int done = 0; done < count; done++) {
            int i = next[done], x = i % width;
            if (steps[i] >= far) continue;
            for (int to : new int[]{x > 0 ? i - 1 : -1, x < width - 1 ? i + 1 : -1, i - width, i + width}) {
                if (to < 0 || to >= pixels.length || steps[to] != 0 || pixels[to] >>> 24 < 12 || tone(pixels[to]) > DETAIL) continue;
                steps[to] = steps[i] + 1;
                next[count++] = to;
            }
        }
        for (int done = 0; done < count; done++) {
            int i = next[done];
            float in = (steps[i] - 1) / (float) far, seen = clamp((tone(pixels[i]) - BLACK) / (float) (DETAIL - BLACK));
            float stays = Math.max(in * in * (3f - 2f * in), seen);
            pixels[i] = pixels[i] & 0xFFFFFF | Math.round((pixels[i] >>> 24) * stays) << 24;
        }
    }

    /** Take out a background in one colour, from the frame inwards. False if there is none. */
    private static boolean cut(int[] pixels, int width, int height) {
        int ground = pixels[0], like = 0, frame = 2 * (width + height), same = tone(ground) < 24 ? SAME_BLACK : SAME;
        for (int x = 0; x < width; x++) {
            if (apart(pixels[x], ground) <= same) like++;
            if (apart(pixels[(height - 1) * width + x], ground) <= same) like++;
        }
        for (int y = 0; y < height; y++) {
            if (apart(pixels[y * width], ground) <= same) like++;
            if (apart(pixels[y * width + width - 1], ground) <= same) like++;
        }
        if (like < frame * 0.85f) return false;

        boolean[] out = new boolean[pixels.length];
        int[] next = new int[pixels.length];
        int count = 0;
        for (int i = 0; i < pixels.length; i++) {
            int x = i % width, y = i / width;
            if (x > 0 && y > 0 && x < width - 1 && y < height - 1 || apart(pixels[i], ground) > same) continue;
            out[i] = true;
            next[count++] = i;
        }
        for (int done = 0; done < count; done++) {
            int i = next[done], x = i % width;
            for (int to : new int[]{x > 0 ? i - 1 : -1, x < width - 1 ? i + 1 : -1, i - width, i + width}) {
                if (to < 0 || to >= pixels.length || out[to] || apart(pixels[to], ground) > same) continue;
                out[to] = true;
                next[count++] = to;
            }
        }
        // Nothing but background, or hardly any.
        if (count > pixels.length * 0.98f || count < pixels.length * 0.02f) return false;
        for (int i = 0; i < pixels.length; i++) {
            if (out[i]) {
                pixels[i] = 0;
                continue;
            }
            int x = i % width;
            boolean edge = x > 0 && out[i - 1] || x < width - 1 && out[i + 1]
                    || i >= width && out[i - width] || i + width < pixels.length && out[i + width];
            // Where the two were blended, only part of it is the picture.
            if (edge) {
                float part = clamp((apart(pixels[i], ground) - same) / (float) SOFT);
                pixels[i] = pixels[i] & 0xFFFFFF | Math.round((0.25f + 0.75f * part) * 255f) << 24;
            }
        }
        return true;
    }

    /**
     * The outermost points of what was cut out still have some of what was behind it in them, here or by whoever cut it out:
     * on white that is a thin bright line all around. They get the colour of what is a little farther in.
     */
    private static void clean(int[] pixels, int width, int height) {
        float far = Math.max(2f, Math.max(width, height) * 0.007f);
        float[] deep = new float[pixels.length];
        for (int i = 0; i < pixels.length; i++) deep[i] = pixels[i] >>> 24 > 200 ? Float.MAX_VALUE : 0f;
        for (int i = 0; i < deep.length; i++) deep[i] = nearer(deep, i, width, height, -1);
        for (int i = deep.length - 1; i >= 0; i--) deep[i] = nearer(deep, i, width, height, 1);
        int[] was = pixels.clone();
        for (int i = 0; i < pixels.length; i++) {
            if (was[i] >>> 24 == 0 || deep[i] >= far) continue;
            int at = i;
            for (int steps = 0; deep[at] < far && steps < 2 * far; steps++) {
                int x = at % width, y = at / width, best = at;
                for (int to = 0; to < 9; to++) {
                    int across = x + to % 3 - 1, down = y + to / 3 - 1;
                    if (across < 0 || down < 0 || across >= width || down >= height) continue;
                    if (deep[down * width + across] > deep[best]) best = down * width + across;
                }
                // The middle of something thin.
                if (best == at) break;
                at = best;
            }
            pixels[i] = was[i] & 0xFF000000 | was[at] & 0xFFFFFF;
        }
    }

    private static int apart(int a, int b) {
        return Math.max(Math.abs((a >> 16 & 255) - (b >> 16 & 255)),
                Math.max(Math.abs((a >> 8 & 255) - (b >> 8 & 255)), Math.abs((a & 255) - (b & 255))));
    }

    /** A photo gets round corners and no hard edge. */
    private static void round(int[] pixels, int width, int height) {
        float least = Math.min(width, height), corner = least * 0.16f, soft = Math.max(1.5f, least * 0.02f);
        for (int i = 0; i < pixels.length; i++) {
            float x = Math.abs(i % width + 0.5f - width / 2f) - (width / 2f - corner);
            float y = Math.abs(i / width + 0.5f - height / 2f) - (height / 2f - corner);
            float out = (float) Math.hypot(Math.max(0f, x), Math.max(0f, y)) + Math.min(0f, Math.max(x, y)) - corner;
            int alpha = Math.round((pixels[i] >>> 24) * clamp(-out / soft));
            pixels[i] = pixels[i] & 0xFFFFFF | alpha << 24;
        }
    }

    // --- Soft edges -------------------------------------------------------------------------------

    /** How far a soft edge reaches at most, next to how big the shape is. */
    private static final float SOFTEST = 0.2f;

    /**
     * How much stays of each point, from 0 to 1, when the shape fades towards its edges. Where it is too thin for
     * that, such as a sword or hair, it fades from its own middle outwards, so that it does not go missing.
     *
     * @param soft how far, up to 1
     */
    static float[] edges(int[] pixels, int width, int height, float soft) {
        float[] deep = new float[pixels.length];
        int solid = 0;
        for (int i = 0; i < pixels.length; i++) {
            deep[i] = pixels[i] >>> 24 > 90 ? Float.MAX_VALUE : 0f;
            if (deep[i] > 0f) solid++;
        }
        int reach = Math.max(1, Math.round(soft * SOFTEST * (float) Math.sqrt(solid)));
        // How far it is to the edge, by steps to the side and across. Beyond the frame there is nothing.
        for (int i = 0; i < deep.length; i++) deep[i] = nearer(deep, i, width, height, -1);
        for (int i = deep.length - 1; i >= 0; i--) deep[i] = nearer(deep, i, width, height, 1);
        float[] middle = new float[deep.length];
        for (int i = 0; i < deep.length; i++) middle[i] = Math.min(deep[i], reach);
        // The deepest around each point is how thick it is there.
        middle = blurred(most(middle, width, height, reach / 2 + 1), width, height, reach / 3 + 1);
        float[] stays = new float[deep.length];
        for (int i = 0; i < deep.length; i++) {
            float at = clamp(deep[i] / Math.max(1f, Math.min(reach, middle[i] * 1.15f)));
            stays[i] = at * at * (3f - 2f * at);
        }
        return blurred(stays, width, height, Math.max(1, reach / 8));
    }

    /**
     * How sharp the edge around each point is, from 0 to 1, at half the size: light catches on a sharp one, and would draw a
     * line along one that was made soft.
     */
    static float[] sharp(int[] pixels, int width, int height) {
        int wide = (width + 1) / 2, high = (height + 1) / 2;
        float[] solid = new float[wide * high], empty = new float[solid.length];
        for (int i = 0; i < solid.length; i++) {
            solid[i] = (pixels[i / wide * 2 * width + i % wide * 2] >>> 24) / 255f;
            empty[i] = 1f - solid[i];
        }
        float[] most = most(solid, wide, high, 1), least = most(empty, wide, high, 1);
        for (int i = 0; i < most.length; i++) {
            int x = i % wide, y = i / wide;
            // Beyond the frame there is nothing.
            boolean rim = x == 0 || y == 0 || x == wide - 1 || y == high - 1;
            most[i] = clamp((most[i] - (rim ? 0f : 1f - least[i]) - 0.7f) / 0.25f);
        }
        int around = Math.max(1, Math.round(Math.max(wide, high) * 0.03f));
        return blurred(most(most, wide, high, around), wide, high, Math.max(1, around / 2));
    }

    private static float nearer(float[] deep, int i, int width, int height, int way) {
        if (deep[i] == 0f) return 0f;
        int x = i % width, y = i / width, row = i + way * width;
        boolean side = way < 0 ? x > 0 : x < width - 1, other = way < 0 ? x < width - 1 : x > 0, next = way < 0 ? y > 0 : y < height - 1;
        float least = Math.min(deep[i], (side ? deep[i + way] : 0f) + 1f);
        least = Math.min(least, (next ? deep[row] : 0f) + 1f);
        if (next && side) least = Math.min(least, deep[row + way] + 1.414f);
        if (next && other) least = Math.min(least, deep[row - way] + 1.414f);
        return least;
    }

    /** The most within this many steps of each point, first along the rows and then along the columns. */
    private static float[] most(float[] values, int width, int height, int reach) {
        float[] across = new float[values.length], out = new float[values.length];
        int[] line = new int[Math.max(width, height)];
        for (int y = 0; y < height; y++) most(values, across, y * width, 1, width, reach, line);
        for (int x = 0; x < width; x++) most(across, out, x, width, height, reach, line);
        return out;
    }

    /** One of those, which keeps only the places that can still be the most of what follows. */
    private static void most(float[] values, float[] out, int from, int step, int count, int reach, int[] line) {
        int first = 0, last = 0;
        for (int i = 0; i < count + reach; i++) {
            if (i < count) {
                float value = values[from + i * step];
                while (last > first && values[from + line[last - 1] * step] <= value) last--;
                line[last++] = i;
            }
            int at = i - reach;
            if (at < 0) continue;
            while (line[first] < at - reach) first++;
            out[from + at * step] = values[from + line[first] * step];
        }
    }

    // --- Light ------------------------------------------------------------------------------------

    private static int tone(int pixel) {
        return ((pixel >> 16 & 255) * 54 + (pixel >> 8 & 255) * 183 + (pixel & 255) * 19) >> 8;
    }

    /** What becomes of a point, also between two tones: in a dark picture there are only a few. */
    private static float fine(float[] at, int pixel) {
        int tone = (pixel >> 16 & 255) * 54 + (pixel >> 8 & 255) * 183 + (pixel & 255) * 19, low = tone >> 8;
        return low >= 255 ? at[255] : at[low] + (at[low + 1] - at[low]) * (tone & 255) / 256f;
    }

    /** The tone that this many points are at or below. */
    private static int reach(int[] tones, float points) {
        int passed = 0;
        for (int i = 0; i < 255; i++) {
            passed += tones[i];
            if (passed > points) return i;
        }
        return 255;
    }

    /** What is around each point, on average. Beyond the frame there is nothing. */
    private static float[] blurred(float[] values, int width, int height, int reach) {
        float[] across = new float[values.length], out = new float[values.length];
        for (int y = 0; y < height; y++) {
            int row = y * width;
            double sum = 0;
            for (int x = -reach; x < width; x++) {
                if (x + reach < width) sum += values[row + x + reach];
                if (x - reach - 1 >= 0) sum -= values[row + x - reach - 1];
                if (x >= 0) across[row + x] = (float) (sum / (2 * reach + 1));
            }
        }
        for (int x = 0; x < width; x++) {
            double sum = 0;
            for (int y = -reach; y < height; y++) {
                if (y + reach < height) sum += across[(y + reach) * width + x];
                if (y - reach - 1 >= 0) sum -= across[(y - reach - 1) * width + x];
                if (y >= 0) out[y * width + x] = (float) (sum / (2 * reach + 1));
            }
        }
        return out;
    }

    private static float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
