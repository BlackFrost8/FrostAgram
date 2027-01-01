package com.frostagram.extension;

import android.annotation.TargetApi;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.util.Log;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The colour of the theme: cyan, or whichever one was picked under Theme ({@link ThemeSettings}).
 *
 * FrostAgram's own pages ask for each colour as they are drawn ({@link #of}). Instagram's were
 * made cyan as the app was built, in two ways. Those in its code come by {@link #themed} on
 * their way. Those among its resources are replaced by a table with other values
 * ({@link TintTable}), which Android lays over the app's own. That has to happen before
 * Instagram makes its first use of a screen's resources, so {@link #load} is called as each one
 * gets its context. All of it takes effect with a restart, and with cyan none of it happens.
 *
 * An element ({@link Tone}) can have a colour of its own as well, picked under Advanced
 * ({@link ToneSettings}). It comes before the theme's, until another one is picked for that.
 *
 * Vibrancy has all shades of the theme's colour stronger ({@link Shade#vivid}), cyan's too.
 */
public final class Tint {

    private static final String TAG = "FrostAgram", KEY = "theme_color", TONES = "theme_tones", VIVID = "theme_vivid";
    /** What an attempt to start with another colour leaves behind if it does not survive. */
    private static final String START = "start", SCREEN = "screen";
    private static final int ATTEMPTS = 2;
    private static final long SETTLED_MS = 3000L;

    /** What FrostAgram's own pages are drawn in, and what Instagram was started with. */
    private static volatile int sColor = Shade.CYAN, sStarted = Shade.CYAN;
    private static volatile boolean sVivid, sVividStarted;
    /** The stronger greys and the bubbles Instagram got: they come by again, and are not to change once more. */
    private static final Set<Integer> GREYS = ConcurrentHashMap.newKeySet();
    /** The elements' own colours by their number, 0 for one without: the same two. */
    private static final int[] sOwn = new int[Tone.values().length], sOwnStarted = new int[Tone.values().length];
    /** Whether Instagram was started as the patches made it. */
    private static volatile boolean sPlain = true;
    private static boolean sRead, sSettled;

    private Tint() {}

    // --- Called by the patched app --------------------------------------------------------

    /** The app, or one of its screens, is about to get this context. */
    public static void load(Context context) {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            while (context instanceof ContextWrapper && ((ContextWrapper) context).getBaseContext() != null) {
                context = ((ContextWrapper) context).getBaseContext();
            }
            if (context == null) return;
            synchronized (Tint.class) {
                read(context);
                if (!sPlain) Table.lay(context);
            }
        } catch (Throwable t) {
            // Instagram's resources stay cyan
            Log.w(TAG, "Theme colour not applied", t);
        }
    }

    /** The same for a screen, of which one that does not get far leaves a trace. */
    public static void screen(Context context) {
        load(context);
        onScreen(context);
    }

    /** One of the colours FrostAgram put into Instagram's code: the gradient, as in story rings. */
    public static int themed(int argb) {
        return themed(Tone.RING, argb);
    }

    /** The same where a colour is a long. */
    public static long themed(long argb) {
        return themed((int) argb) & 0xFFFFFFFFL;
    }

    /** The same for a single link, mark or tick. */
    public static int link(int argb) {
        return themed(Tone.LINK, argb);
    }

    public static long link(long argb) {
        return link((int) argb) & 0xFFFFFFFFL;
    }

    /** And for what has white text on it. */
    public static int button(int argb) {
        return themed(Tone.BUTTON, argb);
    }

    public static long button(long argb) {
        return button((int) argb) & 0xFFFFFFFFL;
    }

    /** And as Compose packs one: ARGB in the upper half. The lower one says which element it is for, or 0. */
    public static long packed(long color) {
        int number = (int) color & 0xFF, argb = (int) (color >>> 32);
        return (long) (number == 0 ? Shade.of(argb, sStarted, sVividStarted) : themed(Tone.values()[number - 1], argb)) << 32;
    }

    /** A whole gradient, in place. */
    public static void themed(int[] colors) {
        if (colors == null || sPlain) return;
        for (int i = 0; i < colors.length; i++) colors[i] = themed(colors[i]);
    }

    /** What one of Instagram's elements is drawn in instead of this. */
    static int themed(Tone tone, int argb) {
        if (sPlain) return argb;
        if (tone == null) return Shade.of(argb, sStarted, sVividStarted);
        int own = sOwnStarted[tone.ordinal()];
        if (own != 0) return Shade.like(argb, tone.base, own);
        if (!tone.follows) return argb;
        int out = Shade.of(argb, sStarted, sVividStarted);
        // Not the light theme's, which would count as dark ones then.
        if (sVividStarted && (tone == Tone.SHEET || tone == Tone.FIELD) && Shade.luminance(out) < 0.12) GREYS.add(out);
        return out;
    }

    /** The same for a colour that is only changed if the element has one of its own. */
    static int own(Tone tone, int argb) {
        int own = sOwnStarted[tone.ordinal()];
        return own == 0 ? argb : Shade.like(argb, tone.base, own);
    }

    /** What a note is written on: a smoke with only a hint of the theme, so that it goes with any. */
    static int bubble() {
        int out = color(Tone.BUBBLES);
        GREYS.add(out);
        return out;
    }

    /** Whether this is what sheets, fields or bubbles are in already, so that it is not exchanged once more. */
    static boolean isPicked(int argb) {
        return argb == sOwnStarted[Tone.SHEET.ordinal()] || argb == sOwnStarted[Tone.FIELD.ordinal()]
                || GREYS.contains(argb);
    }

    // --- FrostAgram's own pages ---------------------------------------------------------------

    /** One of FrostAgram's own colours, which are written down in cyan. */
    static int of(int argb) {
        return Shade.of(argb, sColor, sVivid);
    }

    /** The same for one that may have a colour of its own. */
    static int of(Tone tone, int argb) {
        int own = sOwn[tone.ordinal()];
        return own != 0 ? Shade.like(argb, tone.base, own) : tone.follows ? Shade.of(argb, sColor, sVivid) : argb;
    }

    static int color() {
        return sColor;
    }

    static boolean isVivid() {
        return sVivid;
    }

    /** The element's own colour, or 0 while it follows the theme. */
    static int own(Tone tone) {
        return sOwn[tone.ordinal()];
    }

    /** What the element is in now. */
    static int color(Tone tone) {
        return 0xFF000000 | (tone == Tone.PANEL || tone == Tone.SHEET ? window(tone) : of(tone, tone.base));
    }

    /**
     * What a window over a page is made of, a card of FrostAgram's ({@link Tone#PANEL}) or one of
     * Instagram's sheets ({@link Tone#SHEET}): the page's own colour, unless one was picked for it.
     */
    static int window(Tone tone) {
        int own = own(tone);
        return own != 0 ? own : color(Tone.GLOW);
    }

    static boolean hasOwn() {
        for (int own : sOwn) if (own != 0) return true;
        return false;
    }

    /** What Instagram itself shows until it restarts. */
    static int started() {
        return sStarted;
    }

    /** Android takes colours from outside the app since version 11. */
    static boolean isAvailable() {
        return Build.VERSION.SDK_INT >= 30 && !names().isEmpty();
    }

    /** Whether Instagram has to restart to look like FrostAgram's pages do. */
    static boolean isChanged() {
        if (sColor != sStarted || sVivid != sVividStarted) return true;
        for (Tone tone : Tone.values()) {
            int at = tone.ordinal();
            if (tone.place == Tone.Place.INSTAGRAM && sOwn[at] != sOwnStarted[at]) return true;
        }
        return false;
    }

    /**
     * Draw FrostAgram's pages in this colour from now on.
     *
     * @param all whether the elements with a colour of their own take it as well, and lose that
     */
    static void show(int color, boolean all) {
        if (color == sColor && !(all && hasOwn())) return;
        sColor = color;
        if (all) Arrays.fill(sOwn, 0);
        repaint();
    }

    /** All colours as they are now. */
    static Preset now() {
        return new Preset(sColor, sOwn, sVivid);
    }

    /** Draw everything in these from now on. */
    static void take(Preset one) {
        sColor = one.color;
        System.arraycopy(one.own(), 0, sOwn, 0, sOwn.length);
        sVivid = one.vivid;
        repaint();
        save();
    }

    /** With stronger shades, or without. */
    static void vivid(boolean on) {
        sVivid = on;
        repaint();
        save();
    }

    /** Give an element this colour, or 0 for the theme's again. */
    static void show(Tone tone, int color) {
        if (color == sOwn[tone.ordinal()]) return;
        sOwn[tone.ordinal()] = color;
        repaint();
    }

    /** Have all of them follow the theme again. */
    static void reset() {
        Arrays.fill(sOwn, 0);
        repaint();
        save();
    }

    private static void repaint() {
        Settings.repaint();
        CellarArt.repaint();
        Frost.repaint();
    }

    /** Keep the colours they are drawn in. */
    static void save() {
        Config.putLong(KEY, sColor & 0xFFFFFFFFL);
        Config.putString(TONES, Tone.write(sOwn));
        Config.putBoolean(VIVID, sVivid);
        MessagesPage.recolor();
    }

    // --- Starting ---------------------------------------------------------------------------

    private static void read(Context context) {
        if (sRead) return;
        // Not Config's way: there is no application yet to ask.
        SharedPreferences prefs = context.getSharedPreferences(Config.PREFS, Context.MODE_PRIVATE);
        FirstRun.settle(prefs);
        int color = Shade.readable((int) prefs.getLong(KEY, Shade.CYAN & 0xFFFFFFFFL));
        int[] own = Tone.read(prefs.getString(TONES, ""));
        boolean vivid = prefs.getBoolean(VIVID, false);
        sRead = true;
        boolean plain = color == Shade.CYAN && !vivid;
        for (Tone tone : Tone.values()) plain &= tone.place != Tone.Place.INSTAGRAM || own[tone.ordinal()] == 0;
        if (!plain && (attempts(context, START) >= ATTEMPTS || attempts(context, SCREEN) >= ATTEMPTS)) {
            // It did not get far twice in a row. Without this the settings could not be reached to undo it.
            Log.w(TAG, "Back to cyan: the app did not start with " + Shade.code(color) + " " + Tone.write(own));
            for (Tone tone : Tone.values()) if (tone.place == Tone.Place.INSTAGRAM) own[tone.ordinal()] = 0;
            prefs.edit().remove(KEY).remove(VIVID).putString(TONES, Tone.write(own)).apply();
            survived(context, START);
            survived(context, SCREEN);
            color = Shade.CYAN;
            vivid = false;
            plain = true;
        }
        System.arraycopy(own, 0, sOwn, 0, own.length);
        System.arraycopy(own, 0, sOwnStarted, 0, own.length);
        sPlain = plain;
        sColor = sStarted = color;
        sVivid = sVividStarted = vivid;
    }

    /** The first screen is about to be built. */
    private static void onScreen(Context context) {
        if (context == null || sSettled || sPlain) return;
        sSettled = true;
        attempt(context, SCREEN);
        Context known = context.getApplicationContext(), app = known != null ? known : context;
        new Handler(Looper.getMainLooper()).postDelayed(() -> survived(app, SCREEN), SETTLED_MS);
    }

    /** Leaving Instagram in time is no sign of trouble either. */
    static void onLeft(Context context) {
        if (!sPlain) survived(context, SCREEN);
    }

    private static File trace(Context context, String step) {
        // Each of the app's processes starts by itself.
        int process = Build.VERSION.SDK_INT >= 28 ? Application.getProcessName().hashCode() : 0;
        return new File(context.getNoBackupFilesDir(), "frostagram_theme_" + step + "_" + Integer.toHexString(process));
    }

    private static long attempts(Context context, String step) {
        return trace(context, step).length();
    }

    private static void attempt(Context context, String step) {
        try (FileOutputStream out = new FileOutputStream(trace(context, step), true)) {
            out.write(1);
        } catch (Throwable ignored) {
            // then without that safety
        }
    }

    private static void survived(Context context, String step) {
        try {
            trace(context, step).delete();
        } catch (Throwable ignored) {
            // it is looked at again next time
        }
    }

    /** Apart from {@link Tint}, since these types do not exist before Android 11. */
    @TargetApi(30)
    private static final class Table {
        private static ResourcesLoader sLoader;
        private static boolean sMade;

        static void lay(Context context) throws Exception {
            Resources resources = context.getResources();
            if (sMade) {
                if (sLoader != null) resources.addLoaders(sLoader);
                return;
            }
            sMade = true;
            TreeMap<Integer, TintTable.Entry> colors = collect(resources, context.getPackageName());
            if (colors.isEmpty()) return;
            attempt(context, START);
            sLoader = open(TintTable.write(resources.getResourcePackageName(colors.firstKey()), colors));
            resources.addLoaders(sLoader);
            // Android reads it for the first time here, if not before.
            int first = colors.firstKey(), color = resources.getColor(first, null);
            if (color != colors.get(first).color) Log.w(TAG, "Theme colour has no effect");
            survived(context, START);
        }

        /** What becomes of each colour the patches changed. */
        private static TreeMap<Integer, TintTable.Entry> collect(Resources resources, String packageName) {
            TreeMap<Integer, TintTable.Entry> colors = new TreeMap<>();
            for (String part : names().split(";")) {
                int from = part.indexOf(':');
                // Without an element of its own: only the theme's.
                Tone tone = Tone.named(part.substring(0, from));
                if (tone == null ? !isThemed() : !isNew(tone)) continue;
                for (String name : part.substring(from + 1).split(",")) {
                    int id = resources.getIdentifier(name, "color", packageName);
                    if (id == 0) id = resources.getIdentifier(name, "color", "com.instagram.android");
                    if (id == 0 || !colors.isEmpty() && (id ^ colors.firstKey()) >>> 16 != 0) continue;
                    colors.put(id, new TintTable.Entry(name, themed(tone, resources.getColor(id, null))));
                }
            }
            return colors;
        }

        /** Whether an element looks any different from how the patches made it. */
        private static boolean isNew(Tone tone) {
            return sOwnStarted[tone.ordinal()] != 0 || tone.follows && isThemed();
        }

        private static boolean isThemed() {
            return sStarted != Shade.CYAN || sVividStarted;
        }

        private static ResourcesLoader open(byte[] table) throws Exception {
            FileDescriptor file = Os.memfd_create("frostagram.arsc", 0);
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(table);
                try (ParcelFileDescriptor copy = ParcelFileDescriptor.dup(file)) {
                    ResourcesLoader loader = new ResourcesLoader();
                    loader.addProvider(ResourcesProvider.loadFromTable(copy, null));
                    return loader;
                }
            } finally {
                Os.close(file);
            }
        }
    }

    // --- Rewritten by the theme patch --------------------------------------------

    /** The names of the colours among Instagram's resources by the element they are for: "link:a,b;text:c,d;theme:e". */
    static String names() {
        return "";
    }
}
