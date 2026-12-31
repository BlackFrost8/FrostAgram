package com.frostagram.extension;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Development-only ADB bridge: drives FrostAgram's settings from a shell instead
 * of from the on-screen panel.
 *
 * Only compiled into the APK when the build enables the "Debug bridge" patch
 * ({@code ./build.sh … --debug}); nothing calls {@link #install} otherwise, so a
 * release build carries the class but never registers anything.
 *
 * It registers an exported {@link BroadcastReceiver} on the application context,
 * so every command is one {@code adb shell am broadcast}. Because {@code am}
 * passes a result receiver, the broadcast is ordered and {@link #setResultData}
 * comes straight back on stdout — no logcat scraping, no screenshots, no taps:
 *
 * <pre>
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.DUMP
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.SET \
 *     --es key block_ads --ez value true
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.SET \
 *     --es key landing_page --es value search
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.NAV
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.TREE \
 *     --es id direct_inbox_action_bar --ei depth 3
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.TRACE --ez value true
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.UPDATE
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.WHATSNEW
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.INTRO
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.RESET
 * adb shell am broadcast -p com.instagram.android.feurstagram.dev -a com.frostagram.debug.RESTART
 * </pre>
 *
 * The receiver is dynamic, so it only exists while the app process is alive —
 * launch Instagram before sending commands.
 */
public final class DebugBridge {

    public static final String TAG = "FrostDebug";

    private static final String PREFIX = "com.frostagram.debug.";

    /** Same store {@link Config} writes to. */
    private static final String PREFS = "feurstagram_prefs";

    private static final String LANDING_KEY = "landing_page";

    private static final String[] ACTIONS = {
            "SET", "GET", "REMOVE", "DUMP", "NAV", "TRACE", "UPDATE", "WHATSNEW", "RESET", "RESTART", "SETTINGS", "PING",
            "TREE", "INTRO", "CLICK", "TOUCH", "FIELDS", "NETSTATS", "CAPTURE", "FLIGHT", "LOOK", "BLUR", "JARS", "OUT",
    };

    private static boolean sInstalled;

    /**
     * Whether {@link Block} logs every request path it sees. Off even in a debug
     * build until TRACE turns it on, because the feed alone is hundreds of lines a
     * minute. Only this class ever sets it, and only a debug build installs this
     * class, so a release build reads a field that is always false.
     */
    private static volatile boolean sNetworkTrace;

    private static final Map<String, long[]> NETWORK_STATS = new java.util.LinkedHashMap<>();

    /** Debug-only aggregates, including hidden responses completed before TRACE is enabled. */
    static void recordResponse(String path, int status, long received, long delivered, int removed) {
        if (!sInstalled) return;
        String surface = path.contains("/feed/timeline/") ? "timeline"
                : path.contains("/feed/reels_tray") ? "stories"
                : path.contains("/discover/topical_explore") ? "explore"
                : path.contains("/clips/") ? "reels" : "other";
        synchronized (NETWORK_STATS) {
            long[] counts = NETWORK_STATS.get(surface);
            if (counts == null) NETWORK_STATS.put(surface, counts = new long[5]);
            counts[0]++;
            if (status >= 200 && status < 300) counts[1]++;
            counts[2] += received; counts[3] += delivered; counts[4] += removed;
        }
    }

    private static String networkStats(boolean reset) {
        StringBuilder out = new StringBuilder("surface completed success received delivered removed\n");
        synchronized (NETWORK_STATS) {
            for (Map.Entry<String, long[]> entry : NETWORK_STATS.entrySet()) {
                out.append(entry.getKey());
                for (long value : entry.getValue()) out.append(' ').append(value);
                out.append('\n');
            }
            if (reset) NETWORK_STATS.clear();
        }
        return out.toString();
    }

    /**
     * Path fragment whose next responses are saved, as received, under the app's
     * cache dir ({@code frost-capture-N.json}); null when off. Debug builds only.
     */
    private static volatile String sCapture;
    private static volatile int sCaptureLeft;

    /** Whether the response to {@code path} should be saved; counts it down. */
    static synchronized boolean shouldCapture(String path) {
        String wanted = sCapture;
        if (wanted == null || path == null || !path.contains(wanted) || sCaptureLeft <= 0) return false;
        if (--sCaptureLeft == 0) sCapture = null;
        return true;
    }

    private static int sCaptureIndex;

    static void saveCapture(String path, byte[] body) {
        try {
            Context context = Config.getAppContext();
            if (context == null) return;
            java.io.File out = new java.io.File(context.getCacheDir(), "frost-capture-" + (sCaptureIndex++) + ".json");
            java.io.FileOutputStream stream = new java.io.FileOutputStream(out);
            stream.write(body);
            stream.close();
            Log.i(TAG, "captured " + path + " -> " + out.getName() + " (" + body.length + " bytes)");
        } catch (Throwable t) {
            Log.w(TAG, "capture failed", t);
        }
    }

    /** @see #sNetworkTrace */
    public static boolean isNetworkTraceEnabled() {
        return sNetworkTrace;
    }

    /**
     * Version {@link UpdateChecker} should believe is installed, or null to use the
     * real one. A debug build reports something older than any release so the whole
     * update flow — notes, download progress, install prompt — can be exercised
     * against the live GitHub release instead of waiting for a new one to exist.
     * Null in a release build, because nothing installs this class there.
     */
    private static final String PRETEND_VERSION = "0.9";

    /** @see #PRETEND_VERSION */
    public static String pretendInstalledVersion() {
        return sInstalled ? PRETEND_VERSION : null;
    }

    /** The tab bar, for the actions that need a live view (SETTINGS, NAV). */
    private static WeakReference<ViewGroup> sTabBar = new WeakReference<>(null);

    private DebugBridge() {}

    /**
     * Register the receiver. Called from the tab-bar hook by the Debug bridge
     * patch, so it runs once the user is past the login screens. Re-entrant: the
     * hook fires on every tab-bar build, only the first one registers.
     */
    public static void install(ViewGroup tabBar) {
        sTabBar = new WeakReference<>(tabBar);
        if (sInstalled) return;
        Context context = Config.getAppContext();
        if (context == null) return;
        try {
            IntentFilter filter = new IntentFilter();
            for (String action : ACTIONS) filter.addAction(PREFIX + action);
            if (Build.VERSION.SDK_INT >= 26) {
                // Context.RECEIVER_EXPORTED (0x2), spelled as a literal so the
                // extension still compiles against an older compileSdk. Required
                // from Android 14 on for a receiver `adb shell am` can reach.
                context.registerReceiver(new Receiver(), filter, 2);
            } else {
                context.registerReceiver(new Receiver(), filter);
            }
            sInstalled = true;
            Log.i(TAG, "debug bridge ready (" + PREFIX + "…)");
        } catch (Throwable t) {
            Log.w(TAG, "debug bridge registration failed", t);
        }
    }

    private static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null || !action.startsWith(PREFIX)) return;
            String command = action.substring(PREFIX.length());
            String reply;
            try {
                reply = handle(context, command, intent);
            } catch (Throwable t) {
                reply = "ERROR " + t;
            }
            Log.i(TAG, command + " -> " + reply);
            if (isOrderedBroadcast()) setResultData(reply);
        }
    }

    private static String handle(Context context, String command, Intent intent) {
        switch (command) {
            case "PING":
                return "ok";
            case "NETSTATS":
                return networkStats(intent.getBooleanExtra("reset", false));
            case "SET":
                return set(intent);
            case "GET":
                return get(intent);
            case "REMOVE":
                String key = intent.getStringExtra("key");
                if (key == null) return "ERROR missing --es key";
                SharedPreferences store = prefs();
                if (store == null) return "ERROR no context";
                store.edit().remove(key).apply();
                Config.setNeedsRestart();
                return key + "=<unset>";
            case "DUMP":
                return dump();
            case "NAV":
                return nav();
            case "TREE":
                return tree(intent);
            case "CLICK":
                return click(intent);
            case "TOUCH":
                return touch(intent);
            case "LOOK":
                return look(intent);
            case "BLUR":
                if (Build.VERSION.SDK_INT < 31 || MessagesPage.page() == null) return "ERROR cannot blur";
                blur(MessagesPage.page(), MessagesPage.list(), intent.getBooleanExtra("on", true));
                return "ok";
            case "OUT": {
                // The quiet chat with the oldest message, as if it had a jar: out, or back in.
                java.util.List<String> resting = QuietChats.resting();
                if (resting.isEmpty()) return "ERROR nobody is quiet";
                if (!intent.getBooleanExtra("back", false)) return "" + QuietChats.tap(resting.get(resting.size() - 1));
                QuietChats.onLeft();
                return "ok";
            }
            case "JARS":
                return CellarScene.jars(intent.getBooleanExtra("glow", true));
            case "FLIGHT":
                return flight(intent);
            case "FIELDS":
                return fields(intent);
            case "UPDATE":
                return update();
            case "WHATSNEW":
                return whatsNew();
            case "INTRO":
                return intro();
            case "TRACE":
                sNetworkTrace = intent.getBooleanExtra("value", !sNetworkTrace);
                return "network trace " + (sNetworkTrace ? "on (logcat -s FrostNet:I)" : "off");
            case "CAPTURE":
                sCapture = intent.getStringExtra("path");
                sCaptureLeft = intent.getIntExtra("count", 1);
                return sCapture == null ? "capture off" : "capturing next " + sCaptureLeft + " " + sCapture;
            case "RESET":
                return reset();
            case "RESTART":
                return restart(context);
            case "SETTINGS":
                return settings(intent);
            default:
                return "unknown command " + command;
        }
    }

    /**
     * {@code --es key <pref> --ez value <bool>} (or {@code --es value <string>}
     * for {@code landing_page}). Writes go through {@link Config} so the
     * permanent lock is honoured exactly as it is from the UI; add
     * {@code --ez force true} to write straight to the store and bypass it.
     */
    private static String set(Intent intent) {
        String key = intent.getStringExtra("key");
        if (key == null) return "ERROR missing --es key";
        boolean force = intent.getBooleanExtra("force", false);

        // --es value writes a string, --ez value a boolean. The landing page is the
        // one string that goes through Config, so its own rules still apply.
        String text = intent.getStringExtra("value");
        // A switch is never text: read as one it would fail.
        if ("true".equals(text) || "false".equals(text)) return "ERROR a switch takes --ez value";
        if (text != null) {
            if (LANDING_KEY.equals(key) && !force) {
                Config.setLandingPage(text);
                Config.setNeedsRestart();
                return LANDING_KEY + "=" + Config.getLandingPage();
            }
            SharedPreferences prefs = prefs();
            if (prefs == null) return "ERROR no context";
            prefs.edit().putString(key, text).apply();
            Config.setNeedsRestart();
            return key + "=" + text;
        }

        if (!intent.hasExtra("value")) return "ERROR missing --ez value (or --es value)";
        boolean value = intent.getBooleanExtra("value", false);
        if (force) {
            SharedPreferences prefs = prefs();
            if (prefs == null) return "ERROR no context";
            prefs.edit().putBoolean(key, value).apply();
        } else {
            Config.setBlocked(key, value);
        }
        Config.setNeedsRestart();
        return key + "=" + Config.getBlocked(key, value);
    }

    private static String get(Intent intent) {
        String key = intent.getStringExtra("key");
        if (key == null) return "ERROR missing --es key";
        SharedPreferences prefs = prefs();
        if (prefs == null) return "ERROR no context";
        if (!prefs.contains(key)) return key + "=<unset>";
        Object value = prefs.getAll().get(key);
        return key + "=" + value;
    }

    /** Every stored preference, one {@code key=value} per line, sorted. */
    private static String dump() {
        SharedPreferences prefs = prefs();
        if (prefs == null) return "ERROR no context";
        Map<String, ?> all = prefs.getAll();
        List<String> keys = new ArrayList<>(all.keySet());
        Collections.sort(keys);
        StringBuilder out = new StringBuilder();
        for (String key : keys) {
            out.append(key).append('=').append(all.get(key)).append('\n');
        }
        // Effective values matter as much as stored ones: an unset key still has
        // a default, and getLandingPage() can override what is on disk.
        out.append("--- effective ---\n");
        out.append("landing_page=").append(Config.getLandingPage()).append('\n');
        out.append("hardcore_mode=").append(Config.isHardcoreMode()).append('\n');
        out.append("pretend_installed_version=").append(pretendInstalledVersion()).append('\n');
        return out.toString();
    }

    /**
     * The bottom tab bar and the swipe pager as the code sees them: every tab
     * child with its resolved resource name, index and visibility, plus the
     * pager's current page and page count. This is the mapping
     * {@link HiddenTabSwipeSkipper} works from.
     */
    private static String nav() {
        ViewGroup tabBar = sTabBar.get();
        if (tabBar == null) return "ERROR no tab bar (open the app first)";
        Context context = tabBar.getContext();
        View root = tabBar.getRootView();
        View bar = Hiders.tabBar(tabBar);
        StringBuilder out = new StringBuilder();

        if (bar instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) bar;
            out.append("tab_bar children=").append(group.getChildCount()).append('\n');
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                out.append("  [").append(i).append("] ")
                        .append(nameOf(context, child.getId()))
                        .append(" visibility=").append(visibilityOf(child))
                        .append(" selected=").append(child.isSelected())
                        .append('\n');
            }
        } else {
            out.append("tab_bar not found\n");
        }

        View pager = root.findViewById(Hiders.resolveId(context, "swipeable_tab_view_pager"));
        if (pager == null) {
            out.append("pager not found\n");
        } else {
            out.append("pager class=").append(pager.getClass().getName()).append('\n');
            out.append("pager currentItem=").append(invokeInt(pager, "getCurrentItem"))
                    .append(" scrollState=").append(invokeInt(pager, "getScrollState"))
                    .append('\n');
        }
        return out.toString();
    }

    /**
     * {@code [--ei rest <ms>] [--ez up true]}: everyone is back in the inbox for that long and then quiet again, to see
     * {@link QuietFlight} with real chats. The list is blurred until it is over. Only while everyone is quiet.
     */
    private static String flight(Intent intent) {
        final ViewGroup page = MessagesPage.page(), list = MessagesPage.list();
        if (page == null || list == null || !QuietChats.isEveryone()) return "ERROR no page, or not everyone is quiet";
        if (Build.VERSION.SDK_INT < 31) return "ERROR cannot blur";
        final long rest = intent.getIntExtra("rest", 2500);
        blur(page, list, true);
        QuietChats.setEveryone(false);
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        if (intent.getBooleanExtra("up", false)) main.postDelayed(() -> QuietFlight.lift(list), 900L);
        main.postDelayed(() -> {
            Log.i(TAG, "flight " + QuietFlight.state(list));
            blur(page, list, true);
            QuietChats.setEveryone(true);
        }, rest);
        main.postDelayed(() -> Log.i(TAG, "flight " + QuietFlight.state(list)), rest + 700L);
        main.postDelayed(() -> blur(page, list, false), rest + 4000L);
        return "ok";
    }

    /**
     * {@code --es names <drawable,drawable,…> [--es behind <drawable>] [--ei ms <ms>]}: Instagram's own drawings on the Messages
     * page for a while, as Instagram loads them, and what your messages are written on. To see their colours without the
     * pages and chats they are in.
     */
    private static String look(Intent intent) {
        final ViewGroup page = MessagesPage.page();
        if (page == null) return "ERROR no page";
        Context context = page.getContext();
        android.widget.LinearLayout all = new android.widget.LinearLayout(context);
        all.setOrientation(android.widget.LinearLayout.VERTICAL);
        all.setGravity(android.view.Gravity.CENTER);
        all.setBackgroundColor(0xFF000000);
        String behind = intent.getStringExtra("behind");
        if (behind != null) all.setBackground(context.getDrawable(drawable(context, behind)));
        android.graphics.drawable.GradientDrawable bubble = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, FrostColors.chatColors());
        bubble.setCornerRadius(Settings.dp(context, 20));
        android.widget.TextView text = new android.widget.TextView(context);
        text.setText("One of your messages");
        text.setTextColor(0xFFFFFFFF);
        text.setTextSize(16f);
        text.setPadding(Settings.dp(context, 16), Settings.dp(context, 60), Settings.dp(context, 16), Settings.dp(context, 60));
        text.setBackground(bubble);
        all.addView(text, new android.widget.LinearLayout.LayoutParams(-2, -2));
        StringBuilder out = new StringBuilder();
        for (String name : intent.getStringExtra("names").split(",")) {
            int id = drawable(context, name);
            out.append(name).append(id == 0 ? " missing; " : " ok; ");
            if (id == 0) continue;
            android.widget.ImageView picture = new android.widget.ImageView(context);
            picture.setImageDrawable(context.getDrawable(id));
            all.addView(picture, new android.widget.LinearLayout.LayoutParams(Settings.dp(context, 110), Settings.dp(context, 110)));
        }
        page.addView(all, new android.widget.FrameLayout.LayoutParams(-1, -1));
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> page.removeView(all), intent.getIntExtra("ms", 6000));
        return out.toString();
    }

    private static int drawable(Context context, String name) {
        int id = context.getResources().getIdentifier(name, "drawable", context.getPackageName());
        return id != 0 ? id : context.getResources().getIdentifier(name, "drawable", "com.instagram.android");
    }

    private static void blur(ViewGroup page, View list, boolean on) {
        android.graphics.RenderEffect blur = on ? android.graphics.RenderEffect.createBlurEffect(22f, 22f, android.graphics.Shader.TileMode.CLAMP) : null;
        list.setRenderEffect(blur);
        for (int i = 0; i < page.getChildCount(); i++) if (page.getChildAt(i) instanceof QuietFlight) page.getChildAt(i).setRenderEffect(blur);
    }

    /**
     * {@code --es id <name> [--ei depth <n>] [--ei up <n>]}: every view of the
     * window with that resource name, each with its ancestors ({@code up} levels,
     * 6 by default) and its subtree ({@code depth} levels, 2 by default) — class,
     * id, on-screen bounds and visibility. Without an id, the window's subtree.
     * Reading an Instagram screen this way beats uiautomator, which skips views
     * that are off screen (a pager page the user is not on).
     */
    private static String tree(Intent intent) {
        ViewGroup tabBar = sTabBar.get();
        if (tabBar == null) return "ERROR no tab bar (open the app first)";
        Context context = tabBar.getContext();
        View root = debugRoot(tabBar);
        int depth = intent.getIntExtra("depth", 2);
        int up = intent.getIntExtra("up", 6);
        String name = intent.getStringExtra("id");
        StringBuilder out = new StringBuilder();
        if (name == null) {
            describe(context, root, 0, depth, out);
            return out.toString();
        }
        int id = Hiders.resolveId(context, name);
        if (id == 0) return "ERROR no resource id " + name;
        List<View> found = new ArrayList<>();
        collectById(root, id, found);
        out.append(name).append(" x").append(found.size()).append('\n');
        for (View view : found) {
            List<View> chain = new ArrayList<>();
            for (Object p = view.getParent(); p instanceof View && chain.size() < up; p = ((View) p).getParent()) {
                chain.add(0, (View) p);
            }
            for (int i = 0; i < chain.size(); i++) {
                out.append(indent(i)).append("^ ").append(line(context, chain.get(i))).append('\n');
            }
            describe(context, view, chain.size(), chain.size() + depth, out);
            out.append('\n');
        }
        return out.toString();
    }

    /**
     * performClick() on the view {@link #target} picks, as a tap would, but on
     * views that are off screen too.
     */
    private static String click(Intent intent) {
        Object target = target(intent);
        if (target instanceof String) return (String) target;
        View view = (View) target;
        return "performClick=" + view.performClick() + " " + line(view.getContext(), view);
    }

    /**
     * A tap (down, then up) at the centre of the view {@link #target} picks,
     * dispatched to that view directly: for views driven by touch listeners
     * rather than click listeners, on screen or not.
     */
    private static String touch(Intent intent) {
        Object target = target(intent);
        if (target instanceof String) return (String) target;
        final View view = (View) target;
        final float x = view.getWidth() / 2f;
        final float y = view.getHeight() / 2f;
        final long down = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent press = android.view.MotionEvent.obtain(down, down,
                android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        boolean handled = view.dispatchTouchEvent(press);
        press.recycle();
        view.postDelayed(() -> {
            long now = android.os.SystemClock.uptimeMillis();
            android.view.MotionEvent release = android.view.MotionEvent.obtain(down, now,
                    android.view.MotionEvent.ACTION_UP, x, y, 0);
            view.dispatchTouchEvent(release);
            release.recycle();
        }, 60);
        return "touch down handled=" + handled + " " + line(view.getContext(), view);
    }

    /**
     * Same target as {@link #click}: every field of the view, from its class up to
     * View, with the value's class (and size and element classes for collections).
     * Instagram's androidx is obfuscated, so this is how its listeners and adapters
     * are told apart.
     */
    private static String fields(Intent intent) {
        Object target = target(intent);
        if (target instanceof String) return (String) target;
        View view = (View) target;
        StringBuilder out = new StringBuilder(line(view.getContext(), view)).append('\n');
        // --es field "A0E/A03": follow those fields from the view first (a list
        // element by index: "A0P/2"), and dump the object found there instead.
        String fieldPath = intent.getStringExtra("field");
        if (fieldPath != null) {
            Object object = view;
            for (String step : fieldPath.split("/")) {
                object = step(object, step);
                if (object == null) return out.append("null at ").append(step).toString();
            }
            out.append(fieldPath).append(" = ").append(object.getClass().getName()).append('\n');
            if (object instanceof java.util.List) {
                java.util.List<?> items = (java.util.List<?>) object;
                for (int i = 0; i < items.size(); i++) {
                    Object item = items.get(i);
                    out.append("  [").append(i).append("] ")
                            .append(item == null ? "null" : item.getClass().getName()).append('\n');
                }
                return out.toString();
            }
            if (object instanceof java.util.Map) {
                for (java.util.Map.Entry<?, ?> entry : ((java.util.Map<?, ?>) object).entrySet()) {
                    out.append("  ").append(describe(entry.getKey())).append(" -> ")
                            .append(describe(entry.getValue())).append('\n');
                }
                return out.toString();
            }
            if (object instanceof android.util.SparseArray) {
                android.util.SparseArray<?> array = (android.util.SparseArray<?>) object;
                for (int i = 0; i < array.size(); i++) {
                    out.append("  ").append(array.keyAt(i)).append(" -> ")
                            .append(describe(array.valueAt(i))).append('\n');
                }
                return out.toString();
            }
            for (Class<?> c = object.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                appendFields(c, object, out);
            }
            return out.toString();
        }
        for (Class<?> c = view.getClass(); c != null && c != View.class; c = c.getSuperclass()) {
            appendFields(c, view, out);
        }
        // The listeners a view carries live in View's hidden ListenerInfo.
        try {
            java.lang.reflect.Field info = View.class.getDeclaredField("mListenerInfo");
            info.setAccessible(true);
            Object listeners = info.get(view);
            if (listeners != null) appendFields(listeners.getClass(), listeners, out);
        } catch (Throwable t) {
            out.append("  (no ListenerInfo: ").append(t.getClass().getSimpleName()).append(")\n");
        }
        return out.toString();
    }

    /** A value as its class, or the class it names, for the FIELDS listings. */
    private static String describe(Object value) {
        if (value == null) return "null";
        if (value instanceof Class) return "class " + ((Class<?>) value).getName();
        if (value instanceof Number || value instanceof String) return value.toString();
        return value.getClass().getName();
    }

    /** One step of a field path: a field of {@code owner} (any class up), or a list index. */
    private static Object step(Object owner, String name) {
        if (owner instanceof java.util.List && name.matches("\\d+")) {
            java.util.List<?> list = (java.util.List<?>) owner;
            int index = Integer.parseInt(name);
            return index < list.size() ? list.get(index) : null;
        }
        for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(owner);
            } catch (NoSuchFieldException ignored) {
                // look in the superclass
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static void appendFields(Class<?> c, Object owner, StringBuilder out) {
        {
            for (java.lang.reflect.Field field : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                if (field.getType().isPrimitive()) continue;
                Object value;
                try {
                    field.setAccessible(true);
                    value = field.get(owner);
                } catch (Throwable t) {
                    continue;
                }
                if (value == null) continue;
                out.append("  ").append(c.getSimpleName()).append('.').append(field.getName())
                        .append(" = ").append(value.getClass().getName());
                if (value instanceof java.util.Collection) {
                    java.util.Collection<?> items = (java.util.Collection<?>) value;
                    out.append(" size=").append(items.size());
                    for (Object item : items) {
                        out.append(' ').append(item == null ? "null" : item.getClass().getName());
                    }
                }
                out.append('\n');
            }
        }
    }

    private static View debugRoot(View fallback) {
        // Creation and music screens have their own activity, outside the tab bar's window.
        try {
            Class<?> manager = Class.forName("android.view.WindowManagerGlobal");
            Object instance = manager.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field views = manager.getDeclaredField("mViews");
            views.setAccessible(true);
            for (Object candidate : (List<?>) views.get(instance)) {
                if (candidate instanceof View && ((View) candidate).hasWindowFocus()) return (View) candidate;
            }
        } catch (Throwable ignored) {
        }
        return fallback.getRootView();
    }

    /**
     * {@code --es id <name> [--ei index <n>] [--es path <i/j/...>]}: the n-th view
     * with that resource name, up by {@code --ei up}, then the child the path leads to. A String is an
     * error message.
     */
    private static Object target(Intent intent) {
        ViewGroup tabBar = sTabBar.get();
        if (tabBar == null) return "ERROR no tab bar (open the app first)";
        Context context = tabBar.getContext();
        String name = intent.getStringExtra("id");
        if (name == null) return "ERROR missing --es id";
        int id = Hiders.resolveId(context, name);
        if (id == 0) return "ERROR no resource id " + name;
        List<View> found = new ArrayList<>();
        collectById(debugRoot(tabBar), id, found);
        int index = intent.getIntExtra("index", 0);
        if (index >= found.size()) return "ERROR only " + found.size() + " " + name;
        View view = found.get(index);
        int up = intent.getIntExtra("up", 0);
        for (int i = 0; i < up; i++) {
            if (!(view.getParent() instanceof View)) return "ERROR no parent";
            view = (View) view.getParent();
        }
        String path = intent.getStringExtra("path");
        if (path != null) {
            for (String step : path.split("/")) {
                if (!(view instanceof ViewGroup)) return "ERROR path leaves the tree at " + step;
                view = ((ViewGroup) view).getChildAt(Integer.parseInt(step));
                if (view == null) return "ERROR no child " + step;
            }
        }
        return view;
    }

    private static void collectById(View view, int id, List<View> out) {
        if (view.getId() == id) out.add(view);
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) collectById(group.getChildAt(i), id, out);
    }

    private static void describe(Context context, View view, int level, int maxLevel, StringBuilder out) {
        out.append(indent(level)).append(line(context, view)).append('\n');
        if (level >= maxLevel || !(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            describe(context, group.getChildAt(i), level + 1, maxLevel, out);
        }
    }

    private static String line(Context context, View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        String cls = view.getClass().getName();
        if (!cls.startsWith("androidx.")) cls = view.getClass().getSimpleName();
        StringBuilder line = new StringBuilder(cls)
                .append(' ').append(view.getId() == View.NO_ID ? "-" : nameOf(context, view.getId()))
                .append(" [").append(at[0]).append(',').append(at[1]).append(' ')
                .append(view.getWidth()).append('x').append(view.getHeight()).append(']');
        if (view.getVisibility() != View.VISIBLE) line.append(' ').append(visibilityOf(view));
        if (!view.isAttachedToWindow()) line.append(" detached");
        if (view.hasOnClickListeners()) line.append(" onClick");
        if (view.getPaddingTop() != 0 || view.getPaddingBottom() != 0) {
            line.append(" padding=").append(view.getPaddingTop()).append('/').append(view.getPaddingBottom());
        }
        if (view.getTranslationY() != 0) line.append(" ty=").append(view.getTranslationY());
        if (view.getAlpha() != 1f) line.append(" alpha=").append(view.getAlpha());
        if (view instanceof ViewGroup) line.append(" children=").append(((ViewGroup) view).getChildCount());
        if (view.getBackground() != null) line.append(" bg=").append(paint(view.getBackground()));
        if (view.getForeground() != null) line.append(" fg=").append(paint(view.getForeground()));
        return line.toString();
    }

    /** What a background is made of, and the colour in its middle. */
    private static String paint(android.graphics.drawable.Drawable drawable) {
        StringBuilder out = new StringBuilder(drawable.getClass().getSimpleName());
        if (drawable instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable layers = (android.graphics.drawable.LayerDrawable) drawable;
            out.append('(');
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                if (layers.getDrawable(i) != null) out.append(i == 0 ? "" : ",").append(paint(layers.getDrawable(i)));
            }
            return out.append(')').toString();
        }
        if (drawable instanceof android.graphics.drawable.ColorDrawable) {
            if (drawable.toString().startsWith("Tile")) out.append('(').append(drawable).append(')');
            return out.append(String.format("#%08x", ((android.graphics.drawable.ColorDrawable) drawable).getColor())).toString();
        }
        if (drawable instanceof android.graphics.drawable.GradientDrawable) {
            android.content.res.ColorStateList own = ((android.graphics.drawable.GradientDrawable) drawable).getColor();
            out.append(own == null ? "(no colour)" : String.format("(#%08x)", own.getDefaultColor()));
            if (drawable.getColorFilter() != null) out.append("filtered ");
        }
        try {
            android.graphics.Rect bounds = new android.graphics.Rect(drawable.getBounds());
            android.graphics.Bitmap small = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, 200, 200);
            drawable.draw(new android.graphics.Canvas(small));
            drawable.setBounds(bounds);
            drawable.invalidateSelf();
            out.append(String.format("#%08x corner #%08x edge #%08x", small.getPixel(100, 100), small.getPixel(0, 0), small.getPixel(100, 0)));
        } catch (Throwable t) {
            out.append(" not drawn: ").append(t.getClass().getSimpleName());
        }
        return out.toString();
    }

    private static String indent(int level) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < level; i++) out.append("  ");
        return out.toString();
    }

    private static String nameOf(Context context, int id) {
        if (id == View.NO_ID) return "<no id>";
        try {
            return context.getResources().getResourceEntryName(id);
        } catch (Throwable t) {
            return "0x" + Integer.toHexString(id);
        }
    }

    private static String visibilityOf(View view) {
        switch (view.getVisibility()) {
            case View.VISIBLE: return "VISIBLE";
            case View.INVISIBLE: return "INVISIBLE";
            default: return "GONE";
        }
    }

    private static String invokeInt(Object target, String method) {
        try {
            return String.valueOf(target.getClass().getMethod(method).invoke(target));
        } catch (Throwable t) {
            return "?";
        }
    }

    /**
     * Wipe every stored preference, permanent lock included, so a lock-related
     * test can be run again without reinstalling the app.
     */
    private static String reset() {
        SharedPreferences prefs = prefs();
        if (prefs == null) return "ERROR no context";
        int count = prefs.getAll().size();
        prefs.edit().clear().apply();
        Config.setNeedsRestart();
        return "cleared " + count + " preferences";
    }

    private static String restart(Context context) {
        ViewGroup tabBar = sTabBar.get();
        final Context target = tabBar != null ? Settings.getActivityContext(tabBar) : context;
        // The cleaner force-stops the process, so answer before it runs.
        new android.os.Handler(android.os.Looper.getMainLooper())
                .postDelayed(() -> CacheCleaner.clearAndRestart(target), 300);
        return "restarting";
    }

    /**
     * Run the update check the way the Settings button does. It has to go through
     * the tab bar's Activity: the prompt is a Dialog, and a Dialog on the
     * application context has no window token.
     */
    private static String update() {
        ViewGroup tabBar = sTabBar.get();
        if (tabBar == null) return "ERROR no tab bar (open the app first)";
        tabBar.post(() -> {
            Context activity = Settings.getActivityContext(tabBar);
            if (activity != null) UpdateChecker.checkNow(activity);
        });
        return "update check started (pretending " + PRETEND_VERSION + " is installed)";
    }

    /**
     * Show the "What's new" card for the latest published release. The real one
     * only fires when the installed version changes, which can't be staged on a
     * device, so this drives the same card straight from the newest release.
     */
    /** Show the card presenting Cold Cellar mode, whether or not it is due. */
    private static String intro() {
        ViewGroup tabBar = sTabBar.get();
        if (tabBar == null) return "ERROR no tab bar (open the app first)";
        tabBar.post(() -> {
            Context activity = Settings.getActivityContext(tabBar);
            if (activity != null) QuoicouviewIntro.showNow(activity);
        });
        return "showing the Cold Cellar card";
    }

    private static String whatsNew() {
        ViewGroup tabBar = sTabBar.get();
        if (tabBar == null) return "ERROR no tab bar (open the app first)";
        tabBar.post(() -> {
            Context activity = Settings.getActivityContext(tabBar);
            if (activity != null) UpdateChecker.showLatestNotes(activity);
        });
        return "showing latest release notes";
    }

    /**
     * Open the settings as the long-press does. {@code --ez detached true} opens
     * them from a view built on the application context and never attached, as
     * Instagram's pre-inflated layouts are: the owner must still be found.
     */
    private static String settings(Intent intent) {
        ViewGroup tabBar = sTabBar.get();
        if (tabBar == null) return "ERROR no tab bar (open the app first)";
        boolean detached = intent.getBooleanExtra("detached", false);
        tabBar.post(() -> {
            View from = detached ? new View(Config.getAppContext()) : tabBar;
            Context activity = Settings.getActivityContext(from);
            if (activity != null) Settings.show(activity);
        });
        return "opening settings" + (detached ? " from a detached view" : "");
    }

    private static SharedPreferences prefs() {
        Context context = Config.getAppContext();
        return context == null ? null : context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
