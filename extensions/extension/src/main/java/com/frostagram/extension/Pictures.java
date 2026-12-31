package com.frostagram.extension;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Profile pictures for {@link QuietChatsButton}, from the address Instagram itself was given
 * for them. Small copies stay in the app's cache, so that they are there at once the next time,
 * also before Instagram has loaded the chat. Without any the letter under the picture shows.
 */
final class Pictures {

    private static final int MAX_BYTES = 2 * 1024 * 1024, MOST_FILES = 400;
    /** How long to wait before each new attempt at one that did not load. */
    private static final long[] AGAIN_MS = {800L, 2500L, 6000L, 12000L};
    private static final String FOLDER = "frostagram_faces";
    /** By chat: its picture, and which one that is. */
    private static final LruCache<String, Face> FACES = new LruCache<String, Face>(24 << 20) {
        @Override
        protected int sizeOf(String chat, Face face) {
            return face.picture.getByteCount();
        }
    };
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static ExecutorService sLoader;
    /** The copies there are: the file's name by its first part, which stands for the chat. */
    private static Map<String, String> sFiles;

    private static final class Face {
        final Bitmap picture;
        final String name;

        Face(Bitmap picture, String name) {
            this.picture = picture;
            this.name = name;
        }
    }

    private Pictures() {}

    /**
     * Called on the main thread.
     *
     * @param address where the chat's picture is, or null as long as that is not known
     */
    static void load(ImageView view, String chat, Supplier<String> address, int size) {
        load(view, chat, address, size, 0);
    }

    private static void load(ImageView view, String chat, Supplier<String> address, int size, int attempt) {
        String known = address.get(), url = known != null && known.startsWith("https://") ? known : null, name = url == null ? null : name(url);
        Face face = FACES.get(chat);
        if (face != null) {
            view.setImageBitmap(face.picture);
            // The same one, or nothing to compare it with.
            if (name == null || name.equals(face.name)) return;
        }
        if (sLoader == null) sLoader = Executors.newFixedThreadPool(6);
        Context app = view.getContext().getApplicationContext();
        boolean empty = face == null;
        sLoader.execute(() -> {
            Face kept = empty ? read(app, chat) : null;
            if (kept != null) show(view, chat, kept);
            if (kept != null && (name == null || name.equals(kept.name))) return;
            Bitmap fetched = url == null ? null : fetch(url, size);
            if (fetched != null) {
                show(view, chat, new Face(fetched, name));
                write(app, chat, name, fetched);
            } else if (attempt < AGAIN_MS.length) {
                MAIN.postDelayed(() -> {
                    // The card may be closed by now.
                    if (view.isAttachedToWindow()) load(view, chat, address, size, attempt + 1);
                }, AGAIN_MS[attempt]);
            }
        });
    }

    private static void show(ImageView view, String chat, Face face) {
        FACES.put(chat, face);
        MAIN.post(() -> {
            boolean first = view.getDrawable() == null;
            view.setImageBitmap(face.picture);
            if (!first) return;
            view.setAlpha(0f);
            view.animate().alpha(1f).setDuration(150L).start();
        });
    }

    /** What stays the same about an address: servers and signatures change from one time to the next. */
    static String name(String url) {
        int end = url.indexOf('?');
        String path = end < 0 ? url : url.substring(0, end);
        return hash(path.substring(path.lastIndexOf('/') + 1));
    }

    static String hash(String text) {
        try {
            byte[] sum = MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-8"));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 10; i++) out.append(Character.forDigit(sum[i] >> 4 & 15, 16)).append(Character.forDigit(sum[i] & 15, 16));
            return out.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }

    // --- The copies ---------------------------------------------------------------------------

    private static File folder(Context context) {
        return new File(context.getCacheDir(), FOLDER);
    }

    private static synchronized Map<String, String> files(Context context) {
        if (sFiles != null) return sFiles;
        sFiles = new HashMap<>();
        String[] names = folder(context).list();
        if (names != null) for (String name : names) if (name.indexOf('_') > 0) sFiles.put(name.substring(0, name.indexOf('_')), name);
        return sFiles;
    }

    private static Face read(Context context, String chat) {
        String file;
        synchronized (Pictures.class) {
            file = files(context).get(hash(chat));
        }
        if (file == null) return null;
        // Null once the cache was emptied.
        Bitmap picture = BitmapFactory.decodeFile(new File(folder(context), file).getPath());
        return picture == null ? null : new Face(picture, file.substring(file.indexOf('_') + 1));
    }

    private static void write(Context context, String chat, String name, Bitmap picture) {
        try {
            File folder = folder(context);
            String file = hash(chat) + "_" + name;
            if (!folder.isDirectory() && !folder.mkdirs()) return;
            File next = new File(folder, "new" + file);
            try (FileOutputStream out = new FileOutputStream(next)) {
                picture.compress(Bitmap.CompressFormat.JPEG, 90, out);
            }
            synchronized (Pictures.class) {
                String before = files(context).put(hash(chat), file);
                if (before != null && !before.equals(file)) new File(folder, before).delete();
                if (!next.renameTo(new File(folder, file))) next.delete();
                if (files(context).size() > MOST_FILES) thin(folder);
            }
        } catch (Throwable ignored) {
            // it is loaded again next time
        }
    }

    /** Let go of the oldest half. */
    private static void thin(File folder) {
        File[] all = folder.listFiles();
        if (all == null) return;
        Map<File, Long> times = new HashMap<>();
        for (File file : all) times.put(file, file.lastModified());
        Arrays.sort(all, (a, b) -> Long.compare(times.get(a), times.get(b)));
        for (int i = 0; i < all.length / 2; i++) all[i].delete();
        sFiles = null;
    }

    // --- Loading --------------------------------------------------------------------------------

    private static Bitmap fetch(String url, int size) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    if (out.size() > MAX_BYTES) return null;
                }
            }
            // Read to its end, the connection is used for the next picture as well.
            byte[] data = out.toByteArray();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (Math.min(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= size) {
                options.inSampleSize *= 2;
            }
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (Throwable ignored) {
            if (connection != null) connection.disconnect();
            return null;
        }
    }
}
