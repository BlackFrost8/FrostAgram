package com.frostagram.extension;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Instagram's illustrations, as on an empty page or in a dialog, in the frost's colours
 * instead of the yellow, pink and purple of its brand.
 *
 * They are not in the app: it downloads them as they are shown, as a kind of drawing used
 * for nothing else but such art and icons. So each is looked at once it is there, very
 * small, and recoloured if the brand's colours are all the colour it has.
 */
final class FrostArt {

    private static final String KIND = "com.facebook.fbui.drawable.custom.App";
    private static final int SAMPLE = 24, LEAST_DP = 40;
    /** Frames between two looks at a picture still on its way, and how often to try. */
    private static final int EVERY = 15, TRIES = 60;
    private static final long LATER_MS = 250L;

    /** From yellow over pink to purple becomes ice over cyan to deep; black, grey and white stay. */
    private static final float[] FROST = {
            -0.5f, 1.5f, 0f, 0f, 0f,
            0.75f, 0.2f, 0.05f, 0f, 0f,
            0.95f, 0f, 0.05f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
    };

    private static final Set<Drawable> DONE = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<ImageView, Integer> WAITING = new WeakHashMap<>();
    private static final Map<ImageView, WeakReference<Drawable>> FROSTED = new WeakHashMap<>();
    private static Paint sFrost;
    private static int sFrames;

    private FrostArt() {}

    /** Look at every image in a window. */
    static void search(View view) {
        if (view instanceof ImageView) look((ImageView) view);
        if (!(view instanceof ViewGroup)) return;
        for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) search(((ViewGroup) view).getChildAt(i));
    }

    /** An image on a page that was just laid out. */
    static void look(ImageView view) {
        Drawable art = view.getDrawable();
        WeakReference<Drawable> frosted = FROSTED.get(view);
        if (frosted != null && frosted.get() != art) {
            // The view shows something else now, perhaps a photo.
            FROSTED.remove(view);
            view.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        if (art == null || DONE.contains(art) || !art.getClass().getName().startsWith(KIND)) return;
        int least = Settings.dp(view.getContext(), LEAST_DP);
        // Icons are drawn in one colour, which Instagram sets.
        if (view.getWidth() < least || view.getHeight() < least) return;
        if (!WAITING.containsKey(view)) WAITING.put(view, 0);
    }

    private static boolean sPlanned;

    /** The same while the frost stands still and has no frames. */
    static void lookLater() {
        if (WAITING.isEmpty() || sPlanned) return;
        sPlanned = true;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            sPlanned = false;
            lookNow();
            lookLater();
        }, LATER_MS);
    }

    /** With every frame of the frost: whether a picture has arrived. */
    static void lookAgain() {
        if (!WAITING.isEmpty() && ++sFrames % EVERY == 0) lookNow();
    }

    private static void lookNow() {
        List<ImageView> views = new ArrayList<>(WAITING.keySet());
        for (ImageView view : views) {
            Drawable art = view.getDrawable();
            int tries = WAITING.get(view) + 1;
            Boolean brand = art == null ? null : isBrand(art);
            if (brand == null && tries < TRIES) {
                WAITING.put(view, tries);
                continue;
            }
            WAITING.remove(view);
            if (art != null) DONE.add(art);
            // On a layer of the view, as such a drawing need not take a filter itself.
            if (!Boolean.TRUE.equals(brand)) continue;
            FROSTED.put(view, new WeakReference<>(art));
            view.setLayerType(View.LAYER_TYPE_HARDWARE, frost());
        }
    }

    private static Paint frost() {
        if (sFrost == null) {
            sFrost = new Paint();
            sFrost.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(themed(FROST, Tint.started()))));
        }
        return sFrost;
    }

    /**
     * The same in the theme's colour. Of a shade of cyan red is the least of its three parts and blue
     * the most, and {@link Shade} mixes each part of its colour from those two.
     */
    static float[] themed(float[] matrix, int accent) {
        if (accent == Shade.CYAN) return matrix;
        float[] out = matrix.clone();
        for (int row = 0; row < 3; row++) {
            float part = (accent >> 16 - 8 * row & 255) / 255f;
            for (int i = 0; i < 5; i++) out[row * 5 + i] = part * matrix[10 + i] + (1f - part) * matrix[i];
        }
        return out;
    }

    /** Whether a picture has the brand's gradient and no other colour, or null while it is empty. */
    private static Boolean isBrand(Drawable art) {
        Rect bounds = new Rect(art.getBounds());
        try {
            Bitmap small = Bitmap.createBitmap(SAMPLE, SAMPLE, Bitmap.Config.ARGB_8888);
            art.setBounds(0, 0, SAMPLE, SAMPLE);
            art.draw(new Canvas(small));
            int[] pixels = new int[SAMPLE * SAMPLE];
            small.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE);
            return isBrand(pixels);
        } catch (RuntimeException e) {
            // Not something that can be drawn just like that.
            return false;
        } finally {
            art.setBounds(bounds);
        }
    }

    static Boolean isBrand(int[] pixels) {
        int seen = 0, pink = 0, warm = 0, other = 0;
        for (int pixel : pixels) {
            if (Color.alpha(pixel) < 64) continue;
            seen++;
            int red = Color.red(pixel), green = Color.green(pixel), blue = Color.blue(pixel);
            int most = Math.max(red, Math.max(green, blue)), least = Math.min(red, Math.min(green, blue));
            if (most < 0x60 || (most - least) * 10 < most * 4) continue;
            if (red == most && blue <= green + most / 8) warm++;
            else if (green == least) pink++;
            else other++;
        }
        if (seen == 0) return null;
        return pink > 1 && warm > 1 && other * 10 <= pink + warm;
    }
}
