package com.frostagram.extension;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The stickers in the cellar: pictures from the gallery, picked with {@link StickerPicker}, put in
 * place with {@link CellarSettings} and drawn by {@link CellarArt}. Of each picture two are kept, in a folder
 * of FrostAgram's own that {@link CacheCleaner} leaves alone: a small copy as it was, to crop it
 * from ({@link StickerCrop}), and what {@link StickerFilter} makes of that. What was brushed away of its edge
 * ({@link StickerBrush}) is a third one, as big as the copy or smaller, and already taken out of the sticker.
 */
final class Stickers {

    static final int MOST = 12;
    private static final String KEY = "cellar_stickers", FOLDER = "frostagram_stickers", SOURCE = ".src", GONE = ".gone",
            CUT_AGAIN = "stickers_cut_again";
    /** The longer side of a sticker and of the copy it is made from, and the most of a file that is read. */
    private static final int SIDE = 640, SOURCE_SIDE = 1280, GONE_SIDE = 512, MOST_BYTES = 60 << 20;

    private static List<Sticker> sAll;
    private static final Map<String, Bitmap> PICTURES = new ConcurrentHashMap<>();
    /** Those whose picture is there but cannot be read right now: not asked for again until the app starts anew. */
    private static final Set<String> BROKEN = ConcurrentHashMap.newKeySet();
    /** Who waits for the pictures being loaded. */
    private static final List<Runnable> WAITING = new ArrayList<>();
    private static boolean sLoading;
    /** Changes the files, one after the other. */
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor(run -> new Thread(run, "FrostStickers"));

    private Stickers() {}

    /** All of them. What each stands behind is up to {@link Cellar}. For the main thread. */
    static List<Sticker> all() {
        if (sAll == null) sAll = Sticker.read(Config.getString(KEY, ""));
        return sAll;
    }

    static boolean any() {
        return !all().isEmpty();
    }

    /** Only for {@link Cellar#save}, which has numbered their layers. */
    static void write() {
        Config.putString(KEY, Sticker.write(all()));
    }

    static void remove(Context context, Sticker sticker) {
        all().remove(sticker);
        PICTURES.remove(sticker.file);
        Cellar.save();
        FILES.execute(() -> {
            new File(folder(context), sticker.file).delete();
            source(context, sticker).delete();
            gone(context, sticker).delete();
        });
    }

    /** Its picture, or null as long as that is not loaded. */
    static Bitmap picture(Sticker sticker) {
        return PICTURES.get(sticker.file);
    }

    /** Load the pictures that are missing, and then run this. False if there is nothing to wait for. */
    static boolean load(Context context, Runnable then) {
        List<String> missing = new ArrayList<>();
        boolean again = !Config.getBlocked(CUT_AGAIN, false);
        Map<Sticker, float[]> old = new LinkedHashMap<>();
        for (Sticker one : all()) if (!PICTURES.containsKey(one.file) && !BROKEN.contains(one.file)) {
            missing.add(one.file);
            if (again) old.put(one, one.crop);
        }
        if (missing.isEmpty()) return false;
        WAITING.add(then);
        if (sLoading) return true;
        sLoading = true;
        Context app = context.getApplicationContext();
        new Thread(() -> {
            for (Map.Entry<Sticker, float[]> one : old.entrySet()) cutAgain(app, one.getKey(), one.getValue());
            List<String> lost = new ArrayList<>();
            for (String file : missing) {
                Bitmap picture = null;
                try {
                    picture = BitmapFactory.decodeFile(new File(folder(app), file).getPath());
                } catch (Throwable t) {
                    Log.w("FrostAgram", "Sticker not loaded", t);
                }
                if (picture != null) PICTURES.put(file, picture);
                else if (new File(folder(app), file).exists()) BROKEN.add(file);
                else lost.add(file);
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                sLoading = false;
                if (again) Config.putBoolean(CUT_AGAIN, true);
                // One whose picture is gone would be asked for again and again.
                if (all().removeIf(one -> lost.contains(one.file))) Cellar.save();
                List<Runnable> waiting = new ArrayList<>(WAITING);
                WAITING.clear();
                for (Runnable one : waiting) one.run();
            });
        }, "FrostStickers").start();
        return true;
    }

    /** Those from an earlier version still have a thin line around them. */
    private static void cutAgain(Context context, Sticker sticker, float[] crop) {
        try {
            Bitmap source = BitmapFactory.decodeFile(source(context, sticker).getPath()), gone = BitmapFactory.decodeFile(gone(context, sticker).getPath());
            Made made = source == null ? null : make(source, crop);
            if (made == null) return;
            Bitmap picture = gone == null ? made.picture : without(new Brushed(made, gone.copy(Bitmap.Config.ARGB_8888, true), source, true));
            write(picture, new File(folder(context), sticker.file));
        } catch (Throwable t) {
            Log.w("FrostAgram", "Sticker stays as it was cut", t);
        }
    }

    // --- New ones ---------------------------------------------------------------------------

    /** Make a sticker of this picture, away from the main thread. The name of what was kept, or null. */
    @TargetApi(28)
    static String keep(Context context, InputStream in) throws Exception {
        ByteArrayOutputStream read = new ByteArrayOutputStream();
        byte[] part = new byte[1 << 16];
        for (int count; (count = in.read(part)) > 0; ) {
            read.write(part, 0, count);
            if (read.size() > MOST_BYTES) return null;
        }
        // This one also turns photos the way they were taken.
        Bitmap whole = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(read.toByteArray())), (decoder, info, source) -> {
            int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight()), sample = 1;
            while (longest / (sample * 2) >= SOURCE_SIDE) sample *= 2;
            decoder.setTargetSampleSize(sample);
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
        });
        // Without what is empty around it.
        int[] bounds = StickerFilter.bounds(pixels(whole), whole.getWidth(), whole.getHeight());
        if (bounds == null) return null;
        Bitmap source = part(whole, bounds, SOURCE_SIDE);
        Made first = make(source, null);
        if (first == null) return null;
        Bitmap made = first.picture;
        String name = Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 46656), 36), file = name + ".png";
        File copy = new File(folder(context), name + SOURCE);
        if (!write(source, copy) || !write(made, new File(folder(context), file))) {
            copy.delete();
            return null;
        }
        PICTURES.put(file, made);
        return file;
    }

    /** A sticker, and which part of the picture it was made from it is, in that one's pixels. */
    private static final class Made {
        final Bitmap picture;
        final RectF part;

        Made(Bitmap picture, RectF part) {
            this.picture = picture;
            this.part = part;
        }
    }

    /** A sticker from this part of a picture, or null if nothing is left there. */
    private static Made make(Bitmap source, float[] crop) {
        int width = source.getWidth(), height = source.getHeight(), left = 0, top = 0;
        if (crop != null) {
            left = Math.round(crop[0] * width);
            top = Math.round(crop[1] * height);
            source = Bitmap.createBitmap(source, left, top, Math.max(1, Math.round(crop[2] * width) - left), Math.max(1, Math.round(crop[3] * height) - top));
        }
        int[] bounds = StickerFilter.bounds(pixels(source), source.getWidth(), source.getHeight());
        if (bounds == null) return null;
        Bitmap small = part(source, bounds, SIDE);
        float scale = (bounds[3] - bounds[1]) / (float) small.getHeight(), across = (bounds[2] - bounds[0]) / (float) small.getWidth();
        left += bounds[0];
        top += bounds[1];
        width = small.getWidth();
        height = small.getHeight();
        int[] pixels = pixels(small);
        StickerFilter.frost(pixels, width, height);
        // A background may have been taken out: what is left can be smaller than the frame.
        bounds = StickerFilter.bounds(pixels, width, height);
        if (bounds == null) return null;
        return new Made(Bitmap.createBitmap(pixels, bounds[1] * width + bounds[0], width, bounds[2] - bounds[0], bounds[3] - bounds[1], Bitmap.Config.ARGB_8888),
                new RectF(left + bounds[0] * across, top + bounds[1] * scale, left + bounds[2] * across, top + bounds[3] * scale));
    }

    /** What is between these bounds, no bigger than this. */
    private static Bitmap part(Bitmap whole, int[] bounds, int side) {
        int width = bounds[2] - bounds[0], height = bounds[3] - bounds[1];
        Bitmap cut = Bitmap.createBitmap(whole, bounds[0], bounds[1], width, height);
        float less = Math.min(1f, side / (float) Math.max(width, height));
        return Bitmap.createScaledBitmap(cut, Math.max(1, Math.round(width * less)), Math.max(1, Math.round(height * less)), true);
    }

    private static int[] pixels(Bitmap bitmap) {
        int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
        return pixels;
    }

    /** All of it or nothing: what was there before stays until then. */
    private static boolean write(Bitmap bitmap, File file) throws Exception {
        File next = new File(file.getPath() + ".new");
        try (FileOutputStream out = new FileOutputStream(next)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return false;
        }
        return next.renameTo(file);
    }

    // --- Cropping ---------------------------------------------------------------------------

    /** The copy of the picture as it was. Stickers from before there was one do not have it. */
    static File source(Context context, Sticker sticker) {
        return new File(folder(context), sticker.file.replace(".png", SOURCE));
    }

    /** Load that, and hand it over on the main thread: null if there is none. */
    static void source(Context context, Sticker sticker, Consumer<Bitmap> then) {
        File file = source(context, sticker);
        new Thread(() -> {
            Bitmap picture = null;
            try {
                picture = BitmapFactory.decodeFile(file.getPath());
            } catch (Throwable t) {
                Log.w("FrostAgram", "Picture not loaded", t);
            }
            Bitmap loaded = picture;
            new Handler(Looper.getMainLooper()).post(() -> then.accept(loaded));
        }, "FrostStickers").start();
    }

    /** Leave only this part of the picture, as big as it was and where it stood. */
    static void crop(Context context, Sticker sticker, Bitmap source, float[] crop, Consumer<Boolean> then) {
        float[] before = sticker.crop;
        File file = new File(folder(context), sticker.file);
        FILES.execute(() -> {
            Bitmap made = null;
            float bigger = 1f;
            try {
                Made next = make(source, crop), was = make(source, before);
                if (next != null && was != null) {
                    Bitmap gone = BitmapFactory.decodeFile(gone(context, sticker).getPath());
                    Bitmap picture = gone == null ? next.picture : without(new Brushed(next, gone.copy(Bitmap.Config.ARGB_8888, true), source, true));
                    bigger = next.part.height() / was.part.height();
                    if (write(picture, file)) made = picture;
                }
            } catch (Throwable t) {
                Log.w("FrostAgram", "Sticker not cropped", t);
            }
            Bitmap done = made;
            float times = bigger;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (done != null && all().contains(sticker)) {
                    PICTURES.put(sticker.file, done);
                    sticker.cropTo(crop);
                    sticker.resize(sticker.size * times);
                    Cellar.save();
                }
                then.accept(done != null);
            });
        });
    }

    // --- Brushing its edge --------------------------------------------------------------------

    /** A sticker with all of its edge, and what was brushed away of that. */
    static final class Brushed {
        private static final float ENOUGH = 0.92f;
        /** How wide the edge itself is, as {@link StickerFilter#edges} has it, and how many times faster that goes. */
        private static final float EDGE = 0.2f, FASTER = 3f;
        final Bitmap picture;
        /** The part of the copy that it shows. */
        final RectF part;
        /** For all of the copy: black where it is gone. */
        final Bitmap gone;
        /** Whether anything is gone. */
        boolean any;
        /** How big that is next to the copy: both sides are whole numbers, so not quite the same. */
        private final float across, down;
        private final Canvas mask;
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.FILTER_BITMAP_FLAG), out = new Paint(Paint.FILTER_BITMAP_FLAG),
                fast = new Paint(Paint.FILTER_BITMAP_FLAG), only = new Paint(Paint.FILTER_BITMAP_FLAG), takes = new Paint();
        /** Black along the edge of the sticker, and less and less farther in. */
        private final Bitmap edge;
        private final Matrix place = new Matrix();

        private Brushed(Made made, Bitmap gone, Bitmap source, boolean any) {
            picture = made.picture;
            part = made.part;
            this.gone = gone;
            across = gone.getWidth() / (float) source.getWidth();
            down = gone.getHeight() / (float) source.getHeight();
            this.any = any;
            mask = new Canvas(gone);
            // All of it in the middle, and less and less towards its rim.
            int[] colors = new int[9];
            for (int i = 0; i < colors.length; i++) {
                float in = 1f - i / (colors.length - 1f);
                colors[i] = Math.round(255f * in * in * (3f - 2f * in)) << 24;
            }
            brush.setShader(new RadialGradient(0f, 0f, 1f, colors, null, Shader.TileMode.CLAMP));
            // Each stroke takes a part of what the last one left, so a trace would always stay: that little counts as gone.
            out.setColorFilter(times(1f / ENOUGH));
            out.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            fast.setColorFilter(times(FASTER));
            only.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            takes.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            int width = picture.getWidth(), height = picture.getHeight();
            int[] pixels = pixels(picture);
            float[] inside = StickerFilter.edges(pixels, width, height, EDGE);
            for (int i = 0; i < pixels.length; i++) pixels[i] = Math.round(255f * Math.min(1f, (1f - inside[i]) * 1.1f)) << 24;
            edge = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        }

        private static ColorMatrixColorFilter times(float alpha) {
            float[] matrix = new float[20];
            matrix[18] = alpha;
            return new ColorMatrixColorFilter(matrix);
        }

        /**
         * Put the brush down once.
         *
         * @param x     where, from the left of the sticker, in the copy's pixels like the next two
         * @param reach how far it goes
         * @param much  how much of what is there it takes, or brings back
         */
        void stamp(float x, float y, float reach, float much, boolean restores) {
            brush.setAlpha(Math.max(2, Math.round(255f * much)));
            brush.setXfermode(restores ? new PorterDuffXfermode(PorterDuff.Mode.DST_OUT) : null);
            reach = Math.max(reach, 0.75f / Math.min(across, down));
            mask.save();
            mask.scale(across, down);
            mask.translate(part.left + x, part.top + y);
            mask.scale(reach, reach);
            mask.drawCircle(0f, 0f, 1f, brush);
            mask.restore();
            if (!restores) any = true;
        }

        /** Take away what does not stay, for each point of the sticker from 0 to 1. */
        void fade(float[] stays) {
            int[] pixels = new int[stays.length];
            for (int i = 0; i < pixels.length; i++) pixels[i] = Math.round(255f * (1f - stays[i])) << 24;
            int width = picture.getWidth(), height = picture.getHeight();
            BitmapShader shader = new BitmapShader(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            place.setScale(part.width() / width * across, part.height() / height * down);
            place.postTranslate(part.left * across, part.top * down);
            shader.setLocalMatrix(place);
            fill.setShader(shader);
            // A little farther than the sticker, or a line would stay where that ends between two points.
            mask.drawRect(part.left * across - 1.5f, part.top * down - 1.5f, part.right * across + 1.5f, part.bottom * down + 1.5f, fill);
            any = true;
        }

        void clear() {
            gone.eraseColor(0);
            any = false;
        }

        /** Go back to what was gone before. */
        void reset(Bitmap before) {
            clear();
            mask.drawBitmap(before, 0f, 0f, null);
            any = true;
        }

        /** Take what is gone out of the sticker, which was drawn into this box. */
        void cut(Canvas canvas, RectF box) {
            // It goes on past its own last row, or that of the sticker would stay as a thin line.
            BitmapShader shader = new BitmapShader(gone, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            place.setScale(1f / across, 1f / down);
            place.postTranslate(-part.left, -part.top);
            place.postScale(box.width() / part.width(), box.height() / part.height());
            place.postTranslate(box.left, box.top);
            shader.setLocalMatrix(place);
            out.setShader(shader);
            fast.setShader(shader);
            float left = box.left - 1f, top = box.top - 1f, right = box.right + 1f, bottom = box.bottom + 1f;
            canvas.drawRect(left, top, right, bottom, out);
            // Half gone, its outline would still be there, half as strong. So that goes first wherever the brush was.
            canvas.saveLayer(left, top, right, bottom, takes);
            canvas.drawRect(left, top, right, bottom, fast);
            canvas.drawBitmap(edge, null, box, only);
            canvas.restore();
        }
    }

    private static File gone(Context context, Sticker sticker) {
        return new File(folder(context), sticker.file.replace(".png", GONE));
    }

    /** Get a sticker ready to be brushed over, and hand it over on the main thread: null if that is not possible. */
    static void brushed(Context context, Sticker sticker, Consumer<Brushed> then) {
        float[] crop = sticker.crop;
        FILES.execute(() -> {
            Brushed ready = null;
            try {
                Bitmap source = BitmapFactory.decodeFile(source(context, sticker).getPath());
                Made made = source == null ? null : make(source, crop);
                if (made != null) {
                    float less = Math.min(1f, GONE_SIDE / (float) Math.max(source.getWidth(), source.getHeight()));
                    Bitmap gone = Bitmap.createBitmap(Math.max(1, Math.round(source.getWidth() * less)), Math.max(1, Math.round(source.getHeight() * less)),
                            // Finer than usual: a light brush could not take away the last quarter of anything otherwise.
                            Bitmap.Config.RGBA_F16), before = BitmapFactory.decodeFile(gone(context, sticker).getPath());
                    if (before != null) new Canvas(gone).drawBitmap(before, 0f, 0f, null);
                    ready = new Brushed(made, gone, source, before != null);
                }
            } catch (Throwable t) {
                Log.w("FrostAgram", "Sticker not loaded to brush it", t);
            }
            Brushed done = ready;
            new Handler(Looper.getMainLooper()).post(() -> then.accept(done));
        });
    }

    /** Have it look like that from now on. */
    static void brush(Context context, Sticker sticker, Brushed one) {
        if (!all().contains(sticker)) return;
        Bitmap picture = one.any ? without(one) : one.picture, gone = one.any ? one.gone.copy(Bitmap.Config.ARGB_8888, false) : null;
        PICTURES.put(sticker.file, picture);
        Cellar.save();
        FILES.execute(() -> {
            try {
                File file = gone(context, sticker);
                if (gone == null) file.delete();
                else write(gone, file);
                write(picture, new File(folder(context), sticker.file));
            } catch (Throwable t) {
                Log.w("FrostAgram", "Brushed sticker not kept", t);
            }
        });
    }

    /** The sticker without what is gone. It stays as big as it was, or it would move in the cellar. */
    private static Bitmap without(Brushed one) {
        Bitmap made = one.picture.copy(Bitmap.Config.ARGB_8888, true);
        one.cut(new Canvas(made), new RectF(0f, 0f, made.getWidth(), made.getHeight()));
        return made;
    }

    /** Put new ones in the cellar. */
    static void add(List<String> files) {
        if (files.isEmpty()) return;
        for (String file : files) if (all().size() < MOST) all().add(Sticker.of(file, all().size()));
        Cellar.save();
        CellarSettings.onAdded();
    }

    private static File folder(Context context) {
        return context.getDir(FOLDER, Context.MODE_PRIVATE);
    }
}
