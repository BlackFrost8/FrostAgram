package com.frostagram.extension;

import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Instagram's illustrations, such as the one over "Take a break", in the theme's colour. The app has only their names
 * and loads the pictures from its servers, so they are recoloured once they are there. The patches mark their files
 * ({@link #MARK}): photos, stickers and effects come the same way and stay as they are.
 */
public final class Illustrations {

    private static final String ANDROID = "http://schemas.android.com/apk/res/android", TAG = "tag";
    static final String MARK = "frostagram";
    /** Less colour than this is a grey, the first for light ones and the other for dark ones. */
    private static final float LEAST = 0.12f, LEAST_DARK = 14f;

    /** What the illustrations share with their copies. */
    private static final Set<Object> OURS = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<Bitmap, Bitmap> DONE = Collections.synchronizedMap(new WeakHashMap<>());

    private Illustrations() {}

    // --- Called by the patched app --------------------------------------------------------

    /** This picture was asked for by a file with these attributes. */
    public static void mark(Drawable picture, AttributeSet file) {
        try {
            if (MARK.equals(file.getAttributeValue(ANDROID, TAG))) OURS.add(key(picture));
        } catch (Throwable ignored) {
            // it keeps its colours
        }
    }

    /** What to draw for it instead of this, which may still be null. */
    public static Bitmap themed(Drawable picture, Bitmap loaded) {
        try {
            if (loaded == null || !OURS.contains(key(picture))) return loaded;
            Bitmap done = DONE.get(loaded);
            if (done == null) {
                done = recolored(loaded);
                DONE.put(loaded, done);
            }
            return done;
        } catch (Throwable t) {
            return loaded;
        }
    }

    // --- Colours ------------------------------------------------------------------------------

    private static Object key(Drawable picture) {
        Object shared = picture.getConstantState();
        return shared == null ? picture : shared;
    }

    private static Bitmap recolored(Bitmap from) {
        int width = from.getWidth(), height = from.getHeight();
        // Pixels on the graphics chip cannot be read.
        Bitmap out = from.copy(Bitmap.Config.ARGB_8888, true);
        int[] pixels = new int[width * height];
        out.getPixels(pixels, 0, width, 0, 0, width, height);
        int last = 0, became = 0;
        for (int i = 0; i < pixels.length; i++) {
            // Most are like the one before.
            if (pixels[i] != last) {
                last = pixels[i];
                became = Tint.themed((Tone) null, cyan(last));
            }
            pixels[i] = became;
        }
        out.setPixels(pixels, 0, width, 0, 0, width, height);
        return out;
    }

    /** The same shade with cyan for the colour in it, from blue over pink to yellow. Greys, green and cyan stay. */
    static int cyan(int argb) {
        int red = argb >> 16 & 255, green = argb >> 8 & 255, blue = argb & 255;
        int most = Math.max(red, Math.max(green, blue)), least = Math.min(red, Math.min(green, blue)), range = most - least;
        if (argb >>> 24 == 0 || range <= Math.max(LEAST_DARK, LEAST * most)) return argb;
        float hue;
        if (most == red) hue = 60f * (green - blue) / range;
        else if (most == green) hue = 120f + 60f * (blue - red) / range;
        else hue = 240f + 60f * (red - green) / range;
        if (hue > 65f && hue < 195f) return argb;
        return argb & 0xFF000000 | least << 16 | most << 8 | most;
    }
}
