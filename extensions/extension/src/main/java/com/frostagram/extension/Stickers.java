package com.frostagram.extension;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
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
    private static final String KEY = "cellar_stickers", FOLDER = "frostagram_stickers", SOURCE = ".src", GONE = ".gone";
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
        for (Sticker one : all()) if (!PICTURES.containsKey(one.file) && !BROKEN.contains(one.file)) missing.add(one.file);
        if (missing.isEmpty()) return false;
        WAITING.add(then);
        if (sLoading) return true;
        sLoading = true;
        Context app = context.getApplicationContext();
        new Thread(() -> {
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
                // One whose picture is gone would be asked for again and again.
                if (all().removeIf(one -> lost.contains(one.file))) Cellar.save();
                List<Runnable> waiting = new ArrayList<>(WAITING);
                WAITING.clear();
                for (Runnable one : waiting) one.run();
            });
        }, "FrostStickers").start();
        return true;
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
                    Bitmap picture = gone == null ? next.picture : without(new Brushed(next, gone, source, true));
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
        final Bitmap picture;
        /** The part of the copy that it shows. */
        final RectF part;
        /** For all of the copy: black where it is gone. */
        final Bitmap gone;
        /** How big that is next to the copy. */
        final float scale;
        /** Whether anything is gone. */
        boolean any;

        private Brushed(Made made, Bitmap gone, Bitmap source, boolean any) {
            picture = made.picture;
            part = made.part;
            this.gone = gone;
            scale = gone.getWidth() / (float) source.getWidth();
            this.any = any;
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
                            Bitmap.Config.ARGB_8888), before = BitmapFactory.decodeFile(gone(context, sticker).getPath());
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
        Canvas canvas = new Canvas(made);
        canvas.scale(made.getWidth() / one.part.width(), made.getHeight() / one.part.height());
        canvas.translate(-one.part.left, -one.part.top);
        canvas.scale(1f / one.scale, 1f / one.scale);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        canvas.drawBitmap(one.gone, 0f, 0f, paint);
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
