package com.frostagram.extension;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Profile pictures for {@link QuietChatsButton}, from the address Instagram itself was given
 * for them. Kept in memory only. Without one the letter under the picture shows.
 */
final class Pictures {

    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(120);
    private static ExecutorService sLoader;

    private Pictures() {}

    /** Called on the main thread. */
    static void load(ImageView view, String url, int size) {
        if (url == null || !url.startsWith("https://")) return;
        Bitmap known = CACHE.get(url);
        if (known != null) {
            view.setImageBitmap(known);
            return;
        }
        if (sLoader == null) sLoader = Executors.newFixedThreadPool(4);
        sLoader.execute(() -> {
            // A card opened, closed and opened again asks twice.
            Bitmap bitmap = CACHE.get(url);
            if (bitmap == null) bitmap = fetch(url, size);
            if (bitmap == null) return;
            CACHE.put(url, bitmap);
            final Bitmap loaded = bitmap;
            new Handler(Looper.getMainLooper()).post(() -> {
                view.setAlpha(0f);
                view.setImageBitmap(loaded);
                view.animate().alpha(1f).setDuration(150L).start();
            });
        });
    }

    private static Bitmap fetch(String url, int size) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    if (out.size() > MAX_BYTES) return null;
                }
            }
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
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
