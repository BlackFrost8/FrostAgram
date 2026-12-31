package com.frostagram.extension;

import android.app.Dialog;
import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;
import java.util.Set;
import java.util.Collections;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asks GitHub for a newer FrostAgram release, says what changed and installs it, without a browser.
 *
 * It does so by itself once a day, and shows a new release once, on a card with its own notes.
 * After that there is only the dot on the settings button and a row in the settings. Whoever wants
 * it gets a page with the download's progress, and then Android's own question.
 *
 * The download is done here rather than handed to the system
 * {@code DownloadManager} so its progress can be shown in the page and cancelled;
 * it lives on a background thread tied to the application context, so leaving the
 * page (back gesture included) does not stop it — it carries on behind an ongoing
 * notification that mirrors the same progress and offers the same Cancel. Staging
 * goes through {@link PackageInstaller}. Anything that goes wrong falls back to
 * opening the release page.
 *
 * None of it happens while the project publishes no releases ({@link Project#hasReleases}).
 */
public final class UpdateChecker implements Runnable {

    private static final String LATEST_API = "https://api.github.com/repos/" + Project.REPO + "/releases/latest";
    private static final String LATEST_PAGE = "https://github.com/" + Project.REPO + "/releases/latest";
    private static final String RELEASE_BY_TAG = "https://api.github.com/repos/" + Project.REPO + "/releases/tags/";
    private static final String USER_AGENT = "FrostAgram-UpdateCheck";
    private static final String ASSET_URL = "\"browser_download_url\"";

    /** How long before it looks again by itself. */
    private static final long CHECK_EVERY_MS = 24 * 60 * 60 * 1000L;

    /** Action prefix for the per-session PackageInstaller status callback. */
    private static final String INSTALL_ACTION = "com.frostagram.extension.INSTALL_STATUS";

    /** Where the download lands (app-specific external dir, no permission needed). */
    private static final String UPDATE_FILE_NAME = "frostagram-update.apk";

    private static boolean launchWatcherInstalled;
    private static final AtomicBoolean automaticCheckRunning = new AtomicBoolean();
    private static WeakReference<Activity> foregroundActivity = new WeakReference<>(null);
    private static WeakReference<Dialog> availablePrompt = new WeakReference<>(null);
    private static boolean whatsNewChecked;

    /**
     * One update at a time, process-wide. Without this a second run can create a
     * second installer session, and Android then queues a second confirmation
     * dialog behind the first — which is what made an install look like it failed
     * right after succeeding.
     */
    private static volatile boolean updateInFlight;

    /** Android's question whether to install it, for when the app is on the screen again. */
    private static volatile Intent installPrompt;
    private static final String READY_CHANNEL = "frostagram_update_ready";
    private static final int READY_ID = 0x4645_5553;

    private final Context context;
    /** Manual checks always run and report the outcome (up-to-date / failure). */
    private final boolean manual;

    private UpdateChecker(Context context, boolean manual) {
        this.context = context;
        this.manual = manual;
    }

    /** Install launch observation once, including returns to a still-running app. */
    public static void check(Context context) {
        if (!(context instanceof Activity) || launchWatcherInstalled || !Project.hasReleases()) return;
        try {
            watch((Activity) context);
        } catch (Throwable t) {
            // This runs while the app starts, which matters more.
            Log.w("FrostUpdate", "No look for updates", t);
        }
    }

    private static void watch(Activity activity) {
        launchWatcherInstalled = true;
        foregroundActivity = new WeakReference<>(activity);
        activity.getApplication().registerActivityLifecycleCallbacks(new LaunchWatcher(activity));
        Context app = activity.getApplicationContext();
        new Thread(() -> clearDownload(app), "FrostAgram-update-clear").start();
        checkAutomatically(activity);
    }

    /** An update ends the app it is installed over, before that can delete the download. So the new one does. */
    private static void clearDownload(Context context) {
        try {
            if (!updateInFlight) downloadIn(context).delete();
        } catch (Throwable ignored) {
            // no storage at the moment
        }
    }

    private static File downloadIn(Context context) {
        File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) throw new IllegalStateException("no download dir");
        return new File(dir, UPDATE_FILE_NAME);
    }

    private static void checkAutomatically(Activity activity) {
        // The very first start belongs to the tutorial.
        if (!Config.isAutoUpdateEnabled() || !Config.isOnboardingDone()) return;
        long since = System.currentTimeMillis() - Config.getUpdateCheckedAt();
        if (since >= 0 && since < CHECK_EVERY_MS || !automaticCheckRunning.compareAndSet(false, true)) return;
        if (DebugBridge.isNetworkTraceEnabled()) Log.i("FrostUpdate", "automatic check started");
        new Thread(new UpdateChecker(activity, false), "FrostAgram-update-check").start();
    }

    private static final class LaunchWatcher implements Application.ActivityLifecycleCallbacks {
        private final Set<Activity> started = Collections.newSetFromMap(new WeakHashMap<>());
        private boolean foreground = true;
        private boolean checkOnResume;

        LaunchWatcher(Activity initial) {
            // The tab-bar hook may run before or after the first onStart. A set
            // avoids counting that same activity twice in either ordering.
            started.add(initial);
        }

        @Override public void onActivityStarted(Activity activity) {
            if (!foreground && started.isEmpty()) {
                foreground = true;
                checkOnResume = true;
            }
            started.add(activity);
        }

        @Override public void onActivityResumed(Activity activity) {
            foregroundActivity = new WeakReference<>(activity);
            Intent confirm = installPrompt;
            if (confirm != null) {
                forgetPrompt(activity.getApplicationContext());
                ask(activity, confirm);
            }
            if (checkOnResume) {
                checkOnResume = false;
                checkAutomatically(activity);
            }
        }

        @Override public void onActivityPaused(Activity activity) {
            if (foregroundActivity.get() == activity) foregroundActivity.clear();
        }

        @Override public void onActivityStopped(Activity activity) {
            started.remove(activity);
            if (started.isEmpty() && !activity.isChangingConfigurations()) foreground = false;
        }

        @Override public void onActivityDestroyed(Activity activity) { started.remove(activity); }
        @Override public void onActivityCreated(Activity activity, Bundle state) {}
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    }

    /**
     * Run an on-demand check (from the settings menu), regardless of the
     * auto-update toggle or whether a check already ran this process. Always
     * tells the user the result.
     */
    public static void checkNow(Context context) {
        if (context == null || !Project.hasReleases()) return;
        new Thread(new UpdateChecker(context, true)).start();
    }

    @Override
    public void run() {
        Handler ui = new Handler(Looper.getMainLooper());
        try {
            String body = fetch(LATEST_API);

            String tag = extractTagName(body);
            if (tag == null) {
                if (manual) ui.post(() -> toast("Update check failed"));
                return;
            }

            Config.setUpdateCheckedAt(System.currentTimeMillis());
            String version = normalize(tag);
            boolean newer = isNewer(version, installedVersion());
            // Remembered for the dot on the settings button, whatever happens next.
            Config.setLatestKnownRelease(newer ? tag : null);
            ProfileSettingsButton.refreshBadges();
            if (newer && (manual || !tag.equals(Config.getAnnouncedUpdate()))) {
                // The APK of a release is this very app, and not one that was built under another name.
                boolean canInstall = Project.PACKAGE.equals(context.getPackageName());
                Release release = new Release(tag, version, extractReleaseBody(body),
                        canInstall ? extractApkUrl(body) : null, canInstall ? extractApkSize(body) : -1);
                ui.post(() -> {
                    // The settings are not always built on the screen they are over.
                    Activity target = manual ? Activities.forContext(context) : foregroundActivity.get();
                    if (Activities.isUsable(target)) showAvailable(target, release);
                });
            } else if (manual) {
                ui.post(() -> toast("You have the latest version"));
            }
        } catch (Throwable t) {
            // Network/parse failures are non-fatal: silent for auto checks,
            // reported for manual ones.
            if (manual) ui.post(() -> toast("Update check failed"));
        } finally {
            if (!manual) {
                automaticCheckRunning.set(false);
                if (DebugBridge.isNetworkTraceEnabled()) Log.i("FrostUpdate", "automatic check finished");
            }
        }
    }

    private static String fetch(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control", "no-cache");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        try (InputStream input = connection.getInputStream();
             Scanner scanner = new Scanner(input, "UTF-8").useDelimiter("\\A")) {
            return scanner.hasNext() ? scanner.next() : "";
        } finally {
            connection.disconnect();
        }
    }

    private void toast(String message) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
    }

    /** Everything the prompt and the download need about the release on offer. */
    private static final class Release {
        final String tag;
        final String version;
        final String notes;
        final String apkUrl;
        final long size;

        Release(String tag, String version, String notes, String apkUrl, long size) {
            this.tag = tag;
            this.version = version;
            this.notes = notes;
            this.apkUrl = apkUrl;
            this.size = size;
        }
    }

    // --- Release JSON -------------------------------------------------------

    /** Pull the first "tag_name":"..." value out of the release JSON. */
    private static String extractTagName(String json) {
        return stringField(json, "\"tag_name\"", 0);
    }

    /** The release description (Markdown), unescaped, or null. */
    static String extractReleaseBody(String json) {
        String raw = stringField(json, "\"body\"", 0);
        return raw == null || raw.trim().isEmpty() ? null : raw;
    }

    /**
     * Read the JSON string value that follows {@code key} at or after {@code from},
     * decoding the backslash escapes GitHub actually emits: newline, carriage
     * return, tab, quote, backslash, slash and 4-digit hex code points.
     * Returns null when the key is absent or the value isn't a string.
     */
    private static String stringField(String json, String key, int from) {
        if (json == null) return null;
        int at = json.indexOf(key, from);
        if (at < 0) return null;
        int colon = json.indexOf(':', at + key.length());
        if (colon < 0) return null;
        int open = colon + 1;
        while (open < json.length() && Character.isWhitespace(json.charAt(open))) open++;
        if (open >= json.length() || json.charAt(open) != '"') return null;

        StringBuilder out = new StringBuilder();
        for (int i = open + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') return out.toString();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (++i >= json.length()) break;
            char escape = json.charAt(i);
            switch (escape) {
                case 'n': out.append('\n'); break;
                case 'r': break;               // CRLF -> LF
                case 't': out.append('\t'); break;
                case 'b': case 'f': break;
                case 'u':
                    if (i + 4 < json.length()) {
                        try {
                            out.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                        } catch (Throwable ignored) {
                        }
                        i += 4;
                    }
                    break;
                default: out.append(escape); break; // " \ /
            }
        }
        return out.toString();
    }

    /** Where the release's APK is, or null if it has none. */
    static String extractApkUrl(String json) {
        int at = apkAt(json);
        return at < 0 ? null : stringField(json, ASSET_URL, at);
    }

    /** Where in the JSON its address begins, or -1. */
    private static int apkAt(String json) {
        int at = json == null ? -1 : json.indexOf(ASSET_URL);
        while (at >= 0) {
            String url = stringField(json, ASSET_URL, at);
            if (url != null && url.endsWith(".apk")) return at;
            at = json.indexOf(ASSET_URL, at + 1);
        }
        return -1;
    }

    /**
     * Byte size of the asset this build would download, or -1. Used to show a
     * total before the first byte arrives; the server's Content-Length wins once
     * the download starts.
     */
    static long extractApkSize(String json) {
        int at = apkAt(json);
        if (at < 0) return -1;
        // "size" belongs to the same asset object, and GitHub emits it before
        // browser_download_url — so search backwards from this asset's start.
        int assetStart = json.lastIndexOf('{', at);
        int size = assetStart < 0 ? -1 : json.indexOf("\"size\"", assetStart);
        if (size < 0 || size > at) return -1;
        int colon = json.indexOf(':', size), end = colon + 1;
        while (end < json.length() && json.charAt(end) == ' ') end++;
        while (end < json.length() && Character.isDigit(json.charAt(end))) end++;
        try {
            return Long.parseLong(json.substring(colon + 1, end).trim());
        } catch (Throwable t) {
            return -1;
        }
    }

    /** "v1.1" -> "1.1", to compare with {@link Project#VERSION}. */
    static String normalize(String tag) {
        if (tag == null) return "";
        String value = tag.trim();
        if (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1);
        }
        return value;
    }

    /** A debug build says a very old one, so that the whole way can be tried with the real release. */
    private static String installedVersion() {
        String pretend = DebugBridge.pretendInstalledVersion();
        return pretend != null ? pretend : Project.VERSION;
    }

    /**
     * Whether the last check (automatic or manual) found a release newer than the
     * one running. Read from the stored tag, so it holds across launches without a
     * network call, and goes false by itself once that release is installed.
     */
    static boolean isUpdatePending() {
        // One remembered from another project's releases is none of ours.
        if (!Project.hasReleases()) return false;
        String latest = Config.getLatestKnownRelease();
        return latest != null && isNewer(normalize(latest), installedVersion());
    }

    /** The pending release's version ("1.1"), or null when up to date. */
    static String pendingVersion() {
        return isUpdatePending() ? normalize(Config.getLatestKnownRelease()) : null;
    }

    /** Show the pending release again, from the settings. */
    static void openPendingUpdate(Context context) {
        if (context == null) return;
        new Thread(new UpdateChecker(context, true), "FrostAgram-update-open").start();
    }

    /** True if dotted version `latest` is strictly greater than `installed`. */
    static boolean isNewer(String latest, String installed) {
        String[] a = latest.split("\\.");
        String[] b = installed.split("\\.");
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int x = i < a.length ? parse(a[i]) : 0;
            int y = i < b.length ? parse(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int parse(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    // --- "What's new" after an update -------------------------------------------

    /**
     * Show the release notes of the version that is running, once, the first time
     * the app starts after it changed. A fresh install shows nothing — there is no
     * "new" to report — it just records where it started from.
     *
     * The notes are GitHub's as well, so whoever does not want it asked is not shown them.
     */
    public static void checkWhatsNew(final Context context) {
        if (context == null || whatsNewChecked) return;
        whatsNewChecked = true;
        final String installed = Project.VERSION;
        String seen = Config.getLastSeenVersion();
        if (seen == null) {
            Config.setLastSeenVersion(installed);
            return;
        }
        if (seen.equals(installed)) return;
        if (!Project.hasReleases() || !Config.isAutoUpdateEnabled()) {
            Config.setLastSeenVersion(installed);
            return;
        }
        new Thread(() -> loadNotes(context, "v" + installed, installed, true),
                "frostagram-whatsnew").start();
    }

    /**
     * Fetch one release's notes by tag and show them.
     *
     * @param markSeen record the version afterwards so this only ever runs once.
     *                 A missing release (a self-built APK, a version never
     *                 published) counts as done; a network failure does not, so
     *                 the next launch tries again.
     */
    private static void loadNotes(Context context, String tag, String version, boolean markSeen) {
        Handler ui = new Handler(Looper.getMainLooper());
        try {
            String json = fetch(RELEASE_BY_TAG + tag);
            final String notes = extractReleaseBody(json);
            if (notes != null) {
                ui.post(() -> showWhatsNew(context, version, notes));
            }
            if (markSeen) Config.setLastSeenVersion(version);
        } catch (java.io.FileNotFoundException missing) {
            // No release published under that tag: nothing to show, ever.
            if (markSeen) Config.setLastSeenVersion(version);
        } catch (Throwable t) {
            // Offline or rate-limited: leave it for the next launch.
        }
    }

    /** Development hook: show the latest release's notes on demand. */
    static void showLatestNotes(final Context context) {
        new Thread(() -> {
            try {
                String json = fetch(LATEST_API);
                String tag = extractTagName(json);
                String notes = extractReleaseBody(json);
                if (notes == null) return;
                new Handler(Looper.getMainLooper())
                        .post(() -> showWhatsNew(context, normalize(tag), notes));
            } catch (Throwable ignored) {
            }
        }, "frostagram-whatsnew-debug").start();
    }

    private static void showWhatsNew(Context context, String version, String notes) {
        try {
            Dialog dialog = new Dialog(context);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

            FrameLayout frame = Settings.cardFrame(context);
            LinearLayout card = Settings.addCard(context, frame);

            TextView title = new TextView(context);
            title.setText("What's new");
            Settings.titleLarge(title);
            card.addView(title);

            TextView subtitle = new TextView(context);
            subtitle.setText("FrostAgram " + version);
            Settings.body(subtitle);
            subtitle.setPadding(0, Settings.dp(context, 4), 0, 0);
            card.addView(subtitle);

            ScrollView scroll = new ScrollView(context);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setVerticalFadingEdgeEnabled(true);
            scroll.setFadingEdgeLength(Settings.dp(context, 24));
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            renderNotes(context, body, notes);
            scroll.addView(body);
            card.addView(scroll, marginParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 8));
            Settings.boundToFrame(frame, card, scroll);

            Button done = Settings.makeButton(context, "Got it", Settings.PRIMARY, Settings.ON_PRIMARY, true);
            done.setOnClickListener(v -> dialog.dismiss());
            card.addView(done, marginParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 20));

            dialog.setContentView(frame);
            dialog.setCanceledOnTouchOutside(true);
            Settings.styleWindow(dialog, 0, Settings.QUESTION_DIM);
            dialog.show();
        } catch (Throwable ignored) {
        }
    }

    // --- "Update available" -----------------------------------------------------

    /** A card with the version, the release's notes and the button for it. */
    private static void showAvailable(Activity context, Release release) {
        try {
            Dialog existing = availablePrompt.get();
            if (updateInFlight || Activities.isUp(existing)) return;
            final Dialog dialog = new Dialog(context);
            dialog.setOwnerActivity(context);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            final boolean[] accepted = {false};
            dialog.setOnDismissListener(d -> {
                if (availablePrompt.get() == dialog) availablePrompt.clear();
                if (!accepted[0]) Config.setAnnouncedUpdate(release.tag);
            });

            FrameLayout frame = Settings.cardFrame(context);
            LinearLayout card = Settings.addCard(context, frame);

            TextView title = new TextView(context);
            title.setText("Update available");
            Settings.titleLarge(title);
            card.addView(title);

            TextView subtitle = new TextView(context);
            subtitle.setText("FrostAgram " + release.version + (release.apkUrl != null && release.size > 0 ? ", " + human(release.size) : "")
                    + ". You have " + installedVersion() + ".");
            Settings.body(subtitle);
            subtitle.setPadding(0, Settings.dp(context, 4), 0, 0);
            card.addView(subtitle);

            // The release's notes, scrollable and the one part allowed to shrink, so
            // the buttons stay on screen however long the notes are.
            if (release.notes != null) {
                ScrollView scroll = new ScrollView(context);
                scroll.setVerticalScrollBarEnabled(false);
                scroll.setVerticalFadingEdgeEnabled(true);
                scroll.setFadingEdgeLength(Settings.dp(context, 24));
                LinearLayout notes = new LinearLayout(context);
                notes.setOrientation(LinearLayout.VERTICAL);
                renderNotes(context, notes, release.notes);
                scroll.addView(notes);
                card.addView(scroll, marginParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 8));
                Settings.boundToFrame(frame, card, scroll);
            }

            LinearLayout buttons = new LinearLayout(context);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            card.addView(buttons, marginParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 24));

            Button later = Settings.makeButton(context, "Later", 0, Settings.ON_SURFACE, false);
            later.setBackground(Settings.outlined(context, Settings.OUTLINE_VARIANT));
            later.setOnClickListener(v -> dialog.dismiss());
            buttons.addView(later, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            buttons.addView(new View(context), new LinearLayout.LayoutParams(Settings.dp(context, 8), 1));

            Button update = Settings.makeButton(context,
                    release.apkUrl != null ? "Update" : "Release page", Settings.PRIMARY, Settings.ON_PRIMARY, true);
            update.setOnClickListener(v -> proceed(context, release, dialog, accepted));
            buttons.addView(update, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            dialog.setContentView(frame);
            dialog.setCanceledOnTouchOutside(true);
            Settings.styleWindow(dialog, 0, Settings.QUESTION_DIM);
            dialog.show();
            availablePrompt = new WeakReference<>(dialog);
        } catch (Throwable ignored) {
        }
    }

    /** Its Update button. */
    private static void proceed(Context context, Release release, Dialog dialog, boolean[] accepted) {
        if (release.apkUrl == null) {
            dialog.dismiss();
            openReleasePage(context);
            return;
        }
        // The system installer needs "install unknown apps" for this app. Send the
        // user to grant it and let them tap Update again, keeping the dialog up so
        // the flow can resume.
        if (!canRequestInstall(context)) {
            requestInstallPermission(context);
            Toast.makeText(context,
                    "Allow installing apps, then tap Update again.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        accepted[0] = true;
        dialog.dismiss();
        Updater.start(context, release);
    }

    private static LinearLayout.LayoutParams marginParams(Context context, int width, int height, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.setMargins(0, Settings.dp(context, topDp), 0, 0);
        return lp;
    }

    /**
     * Render the release's Markdown as a small stack of text views: headings in
     * the surface colour, everything else in the muted one, bullets normalised.
     * Deliberately shallow — this is a changelog, not a document viewer. Where it lists
     * what changed, the rest is for the page: how to download and install the app.
     */
    static void renderNotes(Context context, LinearLayout parent, String markdown) {
        boolean isList = ("\n" + markdown).contains("\n- ");
        for (String rawLine : markdown.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("---")) continue;
            // A code fence's own lines ("```txt") are syntax, not text.
            if (line.startsWith("```")) continue;

            boolean heading = line.startsWith("#");
            if (isList && !heading && !line.startsWith("- ")) continue;
            while (line.startsWith("#")) line = line.substring(1);
            line = line.trim();
            if (line.startsWith("- ") || line.startsWith("* ")) {
                line = "•  " + line.substring(2);
            }
            line = stripInline(line);
            if (line.isEmpty()) continue;

            TextView view = new TextView(context);
            view.setText(line);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, heading ? 16f : 14f);
            view.setTextColor(heading ? Settings.ON_SURFACE : Settings.ON_SURFACE_VARIANT);
            view.setLineSpacing(0f, 1.15f);
            if (heading) {
                view.setTypeface(Settings.titleTypeface(context));
                view.setLetterSpacing(-0.01f);
            }
            view.setPadding(0, Settings.dp(context, heading ? 16 : 6), 0, 0);
            parent.addView(view);
        }
    }

    /** Drop the inline Markdown syntax that would otherwise show up as noise. */
    static String stripInline(String line) {
        String out = line.replace("**", "").replace("`", "");
        // [label](url) -> label
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (c != '[') {
                sb.append(c);
                continue;
            }
            int close = out.indexOf(']', i);
            if (close < 0 || close + 1 >= out.length() || out.charAt(close + 1) != '(') {
                sb.append(c);
                continue;
            }
            int end = out.indexOf(')', close);
            if (end < 0) {
                sb.append(c);
                continue;
            }
            sb.append(out, i + 1, close);
            i = end;
        }
        return sb.toString().trim();
    }

    // --- Download + install -------------------------------------------------

    /**
     * Owns one update attempt: the progress card, the download thread, and the
     * handover to {@link PackageInstaller}. One instance exists at a time, guarded
     * by {@link #updateInFlight}.
     */
    private static final class Updater {

        /** Ongoing-download notification. One at a time, so one id is enough. */
        private static final int NOTIFICATION_ID = 0x4645_5552;
        private static final String CHANNEL_ID = "frostagram_update";
        private static final String CANCEL_ACTION = "com.frostagram.extension.UPDATE_CANCEL";

        private final Context context;
        private final Context app;
        private final Release release;
        private final Handler ui = new Handler(Looper.getMainLooper());

        private Dialog dialog;
        private ProgressBar bar;
        private TextView status;
        private TextView detail;

        private BroadcastReceiver cancelReceiver;
        private long lastNotified;

        private volatile boolean cancelled;

        private Updater(Context context, Release release) {
            this.context = context;
            this.app = context.getApplicationContext();
            this.release = release;
        }

        static void start(Context context, Release release) {
            if (updateInFlight) {
                Toast.makeText(context, "An update is already in progress", Toast.LENGTH_SHORT).show();
                return;
            }
            updateInFlight = true;
            Updater updater = new Updater(context, release);
            updater.registerCancelAction();
            updater.showProgressPage();
            new Thread(updater::download, "frostagram-update").start();
        }

        /** Tear down everything on-screen and in the shade. */
        private void finish() {
            updateInFlight = false;
            try {
                NotificationManager manager = app.getSystemService(NotificationManager.class);
                if (manager != null) manager.cancel(NOTIFICATION_ID);
            } catch (Throwable ignored) {
            }
            if (cancelReceiver != null) {
                try {
                    app.unregisterReceiver(cancelReceiver);
                } catch (Throwable ignored) {
                }
                cancelReceiver = null;
            }
            ui.post(this::dismissPage);
        }

        private void dismissPage() {
            if (dialog == null) return;
            try {
                dialog.dismiss();
            } catch (Throwable ignored) {
            }
            dialog = null;
            bar = null;
            status = null;
            detail = null;
        }

        // --- the progress page ---

        private void showProgressPage() {
            try {
                Settings.Page page = Settings.newPage(context);
                Settings.addPageTitle(page, "Updating FrostAgram",
                        "FrostAgram " + release.version);

                LinearLayout block = new LinearLayout(context);
                block.setOrientation(LinearLayout.VERTICAL);
                block.setBackground(Settings.roundedRect(Settings.SURFACE_CONTAINER, 24f, context));
                int pad = Settings.dp(context, 24);
                block.setPadding(pad, pad, pad, pad);
                page.content.addView(block, marginParams(context,
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 20));

                status = new TextView(context);
                status.setText("Starting download…");
                Settings.titleLarge(status);
                status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
                block.addView(status);

                bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(1000);
                bar.setIndeterminate(true);
                bar.setProgressDrawable(progressTrack(context));
                bar.setIndeterminateTintList(ColorStateList.valueOf(Settings.PRIMARY));
                block.addView(bar, marginParams(context, ViewGroup.LayoutParams.MATCH_PARENT,
                        Settings.dp(context, 10), 20));

                detail = new TextView(context);
                detail.setText(release.size > 0 ? "0 B / " + human(release.size) : "");
                Settings.body(detail);
                detail.setPadding(0, Settings.dp(context, 14), 0, 0);
                block.addView(detail);

                TextView hint = new TextView(context);
                hint.setText("You can leave this page, but stay in the app.");
                Settings.body(hint);
                page.content.addView(hint, marginParams(context,
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 20));

                Button cancel = Settings.makeButton(context, "Cancel download", 0, Settings.ON_SURFACE, false);
                cancel.setBackground(Settings.outlined(context, Settings.OUTLINE_VARIANT));
                cancel.setOnClickListener(v -> requestCancel());
                page.addAction(cancel);

                Dialog d = Settings.newPageDialog(context, page.root);
                // Leaving the page only detaches the UI: the thread and the
                // notification carry the download on.
                d.setOnCancelListener(x -> {
                    dismissPage();
                    if (!cancelled) {
                        Toast.makeText(app, "Download continues in the notification",
                                Toast.LENGTH_SHORT).show();
                    }
                });
                d.show();
                dialog = d;
            } catch (Throwable ignored) {
                // No window to attach to: the download still runs, with the
                // notification as its only surface.
            }
        }

        /** A monochrome M3-style track: rounded, white fill. */
        private static Drawable progressTrack(Context context) {
            Drawable track = Settings.roundedRect(Settings.OUTLINE_VARIANT, 8f, context);
            Drawable fill = Settings.roundedRect(Settings.PRIMARY, 8f, context);
            ClipDrawable clip = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);
            LayerDrawable layers = new LayerDrawable(new Drawable[]{track, clip});
            layers.setId(0, android.R.id.background);
            layers.setId(1, android.R.id.progress);
            return layers;
        }

        // --- the notification the download survives behind ---

        private void requestCancel() {
            cancelled = true;
            ui.post(() -> {
                if (status != null) status.setText("Cancelling…");
            });
        }

        /** A Cancel the user can reach from the shade once the page is gone. */
        private void registerCancelAction() {
            try {
                cancelReceiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context c, Intent intent) {
                        requestCancel();
                    }
                };
                IntentFilter filter = new IntentFilter(CANCEL_ACTION);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.registerReceiver(cancelReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    app.registerReceiver(cancelReceiver, filter);
                }
            } catch (Throwable ignored) {
                cancelReceiver = null;
            }
        }

        private void notifyProgress(String text, long done, long total, boolean force) {
            long now = android.os.SystemClock.uptimeMillis();
            if (!force && now - lastNotified < 500) return;
            lastNotified = now;
            try {
                NotificationManager manager = app.getSystemService(NotificationManager.class);
                if (manager == null) return;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                            "FrostAgram updates", NotificationManager.IMPORTANCE_LOW);
                    channel.setShowBadge(false);
                    manager.createNotificationChannel(channel);
                }
                Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? new Notification.Builder(app, CHANNEL_ID)
                        : new Notification.Builder(app);
                builder.setContentTitle("Updating FrostAgram")
                        .setContentText(text)
                        .setSmallIcon(android.R.drawable.stat_sys_download)
                        .setOngoing(true)
                        .setOnlyAlertOnce(true)
                        .setProgress(1000, total > 0 ? (int) (done * 1000L / total) : 0, total <= 0);

                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    flags |= PendingIntent.FLAG_IMMUTABLE;
                }
                PendingIntent cancel = PendingIntent.getBroadcast(app, 0,
                        new Intent(CANCEL_ACTION).setPackage(app.getPackageName()), flags);
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancel);

                manager.notify(NOTIFICATION_ID, builder.build());
            } catch (Throwable ignored) {
                // Notifications may be denied; the page (if open) still shows progress.
            }
        }

        private void setStatus(String text) {
            ui.post(() -> {
                if (status != null) status.setText(text);
            });
            notifyProgress(text, 0, 0, true);
        }

        private void setProgress(long done, long total) {
            final String text = total > 0
                    ? human(done) + " / " + human(total) + "  ·  " + (done * 100L / total) + "%"
                    : human(done);
            ui.post(() -> {
                if (bar == null || detail == null) return;
                if (total > 0 && bar.isIndeterminate()) bar.setIndeterminate(false);
                if (total > 0) bar.setProgress((int) (done * 1000L / total));
                detail.setText(text);
            });
            notifyProgress(text, done, total, false);
        }

        private void fail(String message) {
            finish();
            ui.post(() -> {
                Toast.makeText(app, message + " Opening release page…", Toast.LENGTH_LONG).show();
                openReleasePage(app);
            });
        }

        // --- download ---

        /** How often it tries again without getting any further, and how long it waits before that. */
        private static final int TRIES = 6;
        private static final long PAUSE_MS = 2500L;

        private void download() {
            File dest = null;
            try {
                dest = downloadIn(app);
                if (dest.exists() && !dest.delete()) {
                    throw new IllegalStateException("could not clear previous download");
                }
                setStatus("Downloading update…");
                // No connection outlasts a change of network, or an app that Android puts to sleep.
                for (int failed = 0; !cancelled; ) {
                    long before = dest.length();
                    try {
                        downloadRest(dest);
                        break;
                    } catch (IOException e) {
                        failed = dest.length() > before ? 1 : failed + 1;
                        if (failed >= TRIES) throw e;
                        Thread.sleep(PAUSE_MS);
                    }
                }
                if (cancelled) {
                    dest.delete();
                    finish();
                    ui.post(() -> Toast.makeText(app, "Update cancelled", Toast.LENGTH_SHORT).show());
                    return;
                }
            } catch (Throwable t) {
                if (dest != null) dest.delete();
                fail("Update download failed.");
                return;
            }
            setStatus("Preparing installation…");
            stage(dest);
        }

        /** What the file does not have yet, which is all of it at first. */
        private void downloadRest(File dest) throws IOException {
            long done = dest.length();
            HttpURLConnection connection = (HttpURLConnection) new URL(release.apkUrl).openConnection();
            try {
                connection.setRequestProperty("User-Agent", USER_AGENT);
                // As it is, or the part asked for would be one of something packed.
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (done > 0) connection.setRequestProperty("Range", "bytes=" + done + "-");
                connection.setInstanceFollowRedirects(true);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) throw new IOException("HTTP " + code);
                if (code == HttpURLConnection.HTTP_OK) done = 0;

                long rest = connection.getContentLengthLong();
                long total = rest > 0 ? done + rest : release.size;
                long lastPost = done;
                byte[] buffer = new byte[131072];
                try (InputStream in = connection.getInputStream();
                     OutputStream out = new FileOutputStream(dest, done > 0)) {
                    int n;
                    while (!cancelled && (n = in.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                        done += n;
                        // Repainting on every 128 KB chunk would post hundreds of
                        // runnables a second; a percent of the file is plenty.
                        if (total <= 0 || done - lastPost >= Math.max(total / 200, 262144L)) {
                            lastPost = done;
                            setProgress(done, total);
                        }
                    }
                }
                if (cancelled) return;
                if (total > 0 && done < total) throw new IOException("ended early");
                setProgress(done, done);
            } finally {
                connection.disconnect();
            }
        }

        // --- staging + install ---

        /**
         * Write the APK into a {@link PackageInstaller} session and commit it, which
         * makes Android show its install confirmation.
         *
         * Any session left over from an earlier attempt is abandoned first. A stale
         * one re-raises its own confirmation dialog, which is what produced the
         * second "update failed" prompt right after a successful install.
         */
        private void stage(File apk) {
            PackageInstaller installer = app.getPackageManager().getPackageInstaller();
            abandonStaleSessions(installer);

            PackageInstaller.Session session = null;
            boolean committed = false;
            try {
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                int sessionId = installer.createSession(params);
                session = installer.openSession(sessionId);

                long length = apk.length();
                long written = 0;
                try (InputStream in = new FileInputStream(apk);
                     OutputStream out = session.openWrite("frostagram", 0, length)) {
                    byte[] buffer = new byte[131072];
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                        written += n;
                        setProgress(written, length);
                    }
                    session.fsync(out);
                }

                setStatus("Waiting for Android's install prompt…");

                String action = INSTALL_ACTION + "." + sessionId;
                registerInstallReceiver(app, action, apk);

                Intent intent = new Intent(action).setPackage(app.getPackageName());
                int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    flags |= android.app.PendingIntent.FLAG_MUTABLE;
                }
                android.app.PendingIntent pending =
                        android.app.PendingIntent.getBroadcast(app, sessionId, intent, flags);
                session.commit(pending.getIntentSender());
                committed = true;
                // The card's job ends here: Android's own confirmation takes over.
                finish();
            } catch (Throwable t) {
                if (session != null) {
                    try {
                        session.abandon();
                    } catch (Throwable ignored) {
                    }
                }
                apk.delete();
                fail("Install failed.");
            } finally {
                if (session != null && committed) {
                    session.close();
                }
            }
        }

        private void abandonStaleSessions(PackageInstaller installer) {
            try {
                for (PackageInstaller.SessionInfo info : installer.getMySessions()) {
                    try {
                        installer.abandonSession(info.getSessionId());
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes / 1024.0;
        if (value < 1024) return String.format(Locale.US, "%.0f KB", value);
        value /= 1024.0;
        if (value < 1024) return String.format(Locale.US, "%.1f MB", value);
        return String.format(Locale.US, "%.2f GB", value / 1024.0);
    }

    /**
     * Bridge Android's install status back to the user.
     *
     * {@code STATUS_PENDING_USER_ACTION} is handled <em>once</em>: the platform can
     * re-deliver it (and a leftover session delivers its own), and every delivery
     * used to start another confirmation activity — the second one surfacing after
     * the first install had already succeeded, reporting a failure for an APK that
     * was no longer there.
     */
    private static void registerInstallReceiver(Context app, String action, File apk) {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            private boolean promptShown;

            @Override
            public void onReceive(Context c, Intent intent) {
                int statusCode = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
                if (statusCode == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    if (promptShown) return; // never raise a second confirmation
                    Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm == null) return;
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    promptShown = true;
                    // Android shows nothing of an app that is not on the screen, and does not say so.
                    if (foregroundActivity.get() == null) {
                        installPrompt = confirm;
                        notifyReady(app, confirm);
                    } else {
                        ask(app, confirm);
                    }
                    return;
                }
                // Terminal status: clean up.
                try {
                    c.unregisterReceiver(this);
                } catch (Throwable ignored) {
                }
                updateInFlight = false;
                forgetPrompt(app);
                apk.delete();
                if (statusCode == PackageInstaller.STATUS_SUCCESS) return;
                // A cancelled install is a choice, not an error worth a stack of
                // toasts; anything else gets the platform's own message.
                String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(c,
                        statusCode == PackageInstaller.STATUS_FAILURE_ABORTED
                                ? "Update cancelled"
                                : "Update failed" + (message == null ? "" : ": " + message),
                        Toast.LENGTH_LONG).show();
            }
        };
        IntentFilter filter = new IntentFilter(action);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            app.registerReceiver(receiver, filter);
        }
    }

    private static void ask(Context context, Intent confirm) {
        try {
            context.startActivity(confirm);
        } catch (Throwable t) {
            Log.w("FrostUpdate", "Android does not ask", t);
        }
    }

    /** Android's question, as a notification: a tap on one may open it from anywhere. */
    private static void notifyReady(Context app, Intent confirm) {
        try {
            NotificationManager manager = app.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(READY_CHANNEL, "FrostAgram updates to install",
                    NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(app, 0, confirm, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            manager.notify(READY_ID, new Notification.Builder(app, READY_CHANNEL)
                    .setContentTitle("The update is ready").setContentText("Tap to install it.")
                    .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentIntent(open).setAutoCancel(true).build());
        } catch (Throwable ignored) {
            // Then the app asks as soon as it is open again.
        }
    }

    private static void forgetPrompt(Context app) {
        installPrompt = null;
        try {
            app.getSystemService(NotificationManager.class).cancel(READY_ID);
        } catch (Throwable ignored) {
            // it goes with a tap
        }
    }

    /** Whether this app may install packages (API 26+ gates on a per-app toggle). */
    private static boolean canRequestInstall(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        try {
            return context.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Open the per-app "install unknown apps" settings screen. */
    private static void requestInstallPermission(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable t) {
            try {
                Intent intent = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void openReleasePage(Context context) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(LATEST_PAGE));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(context, "No browser available", Toast.LENGTH_LONG).show();
        }
    }
}
