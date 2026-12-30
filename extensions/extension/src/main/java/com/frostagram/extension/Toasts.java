package com.frostagram.extension;

import android.content.Context;
import android.content.pm.PackageManager;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Popup suppression, invoked from Instagram's own Toast subclass (the rounded
 * pill) right before it reaches the window manager.
 *
 * Blocking a surface makes Instagram see a failed request, and it answers with a
 * popup ("Couldn't refresh feed", "Impossible d'actualiser le fil", ...) every
 * single time. Those are pure noise in a mod whose whole point is that the
 * surface stays empty, so they are dropped by default.
 *
 * Every popup goes, not just the error ones: telling them apart would mean
 * matching the text, and Instagram's user-facing strings are neither in the APK
 * resources nor exhaustively in its bundled language packs (those are ~1400-entry
 * bootstrap packs; the real ones are downloaded at runtime, per locale). Any
 * keyword list would therefore be a guess that silently misses whole languages,
 * so the choice is deliberately dumb and complete instead.
 */
public final class Toasts {

    private Toasts() {}

    /**
     * Hook: true drops the popup (Instagram's {@code show()} returns before
     * touching the window). Anything unexpected shows it, so a change in
     * Instagram's toast internals can never hide a working popup path.
     */
    public static boolean shouldSuppress() {
        try {
            return Config.arePopupsHidden();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Hook: true drops the bar Instagram is about to show at the bottom ("Something went wrong",
     * with Retry). The same bar says that something was sent or saved and lets one undo it, so
     * only what follows from a page hidden just now goes.
     */
    public static boolean shouldSuppressBar() {
        try {
            return shouldSuppress() && Block.hidPageJustNow();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Hook: whether a page Instagram is about to open is one of its "Set up on new
     * device" pages, which ask for the contacts and the location. Its server sends them
     * again at every launch until it hears they were shown, and that report travels with
     * the telemetry. Access can still be given in Android's settings.
     *
     * @param page what to open; one of its texts is the page's name, such as
     *             {@code com.bloks.www.bloks.ig.ndx.ci.entry.screen} for the contacts
     */
    public static boolean isSetupPage(Object page) {
        try {
            if (page == null || !shouldSuppress()) return false;
            for (Field field : page.getClass().getDeclaredFields()) {
                if (field.getType() != String.class || Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                String text = (String) field.get(page);
                // "New device experience".
                if (text != null && text.startsWith("com.bloks.") && text.contains(".ndx.")) return true;
            }
        } catch (Throwable ignored) {
            // the page opens as usual
        }
        return false;
    }

    /** Suppress permission nags only while access is denied in Android settings. */
    public static boolean shouldSuppressPermission(String permission) {
        try {
            Context context = Config.getAppContext();
            return shouldSuppress() && context != null
                    && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
                    && (!"android.permission.ACCESS_FINE_LOCATION".equals(permission)
                        || context.checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION")
                            != PackageManager.PERMISSION_GRANTED);
        } catch (Throwable t) {
            return false;
        }
    }
}
