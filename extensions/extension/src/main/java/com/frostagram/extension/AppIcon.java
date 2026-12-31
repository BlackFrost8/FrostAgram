package com.frostagram.extension;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;
import android.window.SplashScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * The app's icon and the logo it starts with: in the colour of the theme, or Instagram's own.
 * An icon belongs to an entry of the launcher and cannot be drawn again. So there is one entry for
 * each, all but one of them switched off, and another colour is another entry. That is how
 * Instagram offers icons of its own, and these are its entries.
 */
public final class AppIcon {

    private static final String TAG = "FrostAgram", KEY = "instagram_icon";
    /** The entry that is there unless it is switched off. The others are named after it. */
    private static final String MAIN = "com.instagram.android.activity.MainTabActivity";
    /** One of Instagram's own people, which it switches together with that. */
    private static final String INTERNAL = "com.instagram.android.InternalLauncher";
    private static final String LAUNCH = "frost_launch_";

    private static final class Icon {
        final String name, entry;
        final int color;

        Icon(String name, int color, String entry) {
            this.name = name;
            this.color = color;
            this.entry = entry;
        }

        boolean isMain() {
            return entry.isEmpty();
        }
    }

    /** The one on the main entry first, Instagram's last. Empty without the patch for it. */
    private static final List<Icon> ALL = read(icons());
    /** The one there is by now, as far as is known. */
    private static Icon sNow;

    private AppIcon() {}

    static boolean isAvailable() {
        return !ALL.isEmpty();
    }

    static boolean isInstagrams() {
        return Config.getBlocked(KEY, false);
    }

    /** Takes effect once Instagram is left, as another colour does. */
    static void setInstagrams(boolean on) {
        Config.putBoolean(KEY, on);
    }

    private static Icon wanted() {
        if (isInstagrams()) return ALL.get(ALL.size() - 1);
        int[] colors = new int[ALL.size() - 1];
        for (int i = 0; i < colors.length; i++) colors[i] = ALL.get(i).color;
        return ALL.get(Shade.nearest(Tint.color(), colors));
    }

    /**
     * Nothing of Instagram is on the screen any more. Launchers take a moment for another icon,
     * and it is on them that it shows.
     */
    static void onLeft(Activity activity) {
        if (ALL.isEmpty()) return;
        Icon icon;
        try {
            icon = wanted();
        } catch (Throwable t) {
            Log.w(TAG, "No icon", t);
            return;
        }
        synchronized (ALL) {
            if (icon == sNow) return;
            sNow = icon;
        }
        try {
            if (Build.VERSION.SDK_INT >= 31) activity.getSplashScreen().setSplashScreenTheme(launchTheme(activity, icon));
        } catch (Throwable t) {
            Log.w(TAG, "Launch screen stays as it is", t);
        }
        Context app = activity.getApplicationContext();
        new Thread(() -> {
            try {
                synchronized (AppIcon.class) {
                    show(app, icon);
                }
            } catch (Throwable t) {
                Log.w(TAG, "Icon stays as it is", t);
            }
        }, "frostagram-icon").start();
    }

    private static void show(Context context, Icon icon) {
        PackageManager manager = context.getPackageManager();
        // It first, so that there is always one.
        List<Icon> order = new ArrayList<>(ALL);
        order.remove(icon);
        order.add(0, icon);
        List<Object> together = new ArrayList<>();
        for (Icon one : order) {
            ComponentName name = new ComponentName(context.getPackageName(), one.isMain() ? MAIN : MAIN + "." + one.entry);
            int is = manager.getComponentEnabledSetting(name);
            boolean on = is == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || is == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && one.isMain();
            if (on == (one == icon)) continue;
            int state = one == icon ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            // At once where Android can: a launcher then sees one that changed, not one that came and one that went.
            if (Build.VERSION.SDK_INT >= 33) {
                together.add(new PackageManager.ComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP));
            } else {
                manager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP);
            }
        }
        if (!together.isEmpty()) Together.set(manager, together);
    }

    /** The theme whose logo the launch screen shows, or 0 for the one Instagram has anyway. */
    private static int launchTheme(Context context, Icon icon) {
        return icon.isMain() ? 0
                : context.getResources().getIdentifier(LAUNCH + icon.name, "style", context.getPackageName());
    }

    // --- Called instead of Android's by Instagram --------------------------------------------

    /** Instagram switches its entries back in more than one place, such as after an update. */
    public static void enable(PackageManager manager, ComponentName name, int state, int flags) {
        if (!isEntry(name)) manager.setComponentEnabledSetting(name, state, flags);
    }

    /** The same for several at once. */
    public static void enable(PackageManager manager, List<Object> settings) {
        List<Object> rest = new ArrayList<>();
        for (Object one : settings) if (!isEntry(Together.name(one))) rest.add(one);
        if (!rest.isEmpty()) Together.set(manager, rest);
    }

    private static boolean isEntry(ComponentName name) {
        return name != null && !ALL.isEmpty() && (name.getClassName().startsWith(MAIN) || name.getClassName().equals(INTERNAL));
    }

    /** Instagram has a few launch screens to choose from, all with its own logo, and does so whenever it starts. */
    public static void launchScreen(SplashScreen screen, int theme) {
        try {
            Context app = Config.getAppContext();
            if (!ALL.isEmpty() && app != null) theme = launchTheme(app, wanted());
        } catch (Throwable ignored) {
            // Instagram's, then
        }
        screen.setSplashScreenTheme(theme);
    }

    /** On its own, as older versions of Android do not have it. */
    @android.annotation.TargetApi(33)
    private static final class Together {
        @SuppressWarnings({"unchecked", "rawtypes"})
        static void set(PackageManager manager, List<Object> settings) {
            manager.setComponentEnabledSettings((List) settings);
        }

        static ComponentName name(Object setting) {
            return ((PackageManager.ComponentEnabledSetting) setting).getComponentName();
        }
    }

    // --- Written by the icon patch -------------------------------------------------------------

    /** "cyan:00ffff:;blue:5b9bff:neon;instagram::ricky": what each is called, its colour and its entry. */
    static String icons() {
        return "";
    }

    private static List<Icon> read(String icons) {
        List<Icon> all = new ArrayList<>();
        for (String one : icons.split(";")) {
            String[] parts = one.split(":", -1);
            if (parts.length == 3) all.add(new Icon(parts[0], parts[1].isEmpty() ? 0 : Shade.parse(parts[1]), parts[2]));
        }
        return all;
    }
}
