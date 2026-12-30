package com.frostagram.extension;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

/**
 * Notifications without a sound while everyone is quiet ({@link QuietChats#isEveryone}): they
 * arrive in the list, but neither ring, vibrate nor drop down over the screen. Calls still ring.
 *
 * Whether a notification may be heard is up to its channel, which only the user can change. One
 * that belongs to a group may leave that to the group's summary, though, and a group without a
 * summary stays silent. This is what Android's own library does for a silent notification.
 */
public final class FocusSound {

    private static final String GROUP = "frostagram_quiet";

    private FocusSound() {}

    /** Takes the place of {@link NotificationManager#notify(String, int, Notification)} all over Instagram. */
    public static void notify(NotificationManager manager, String tag, int id, Notification notification) {
        manager.notify(tag, id, quiet(notification));
    }

    /** The same without a tag. */
    public static void notify(NotificationManager manager, int id, Notification notification) {
        manager.notify(id, quiet(notification));
    }

    private static Notification quiet(Notification notification) {
        try {
            if (notification == null || Build.VERSION.SDK_INT < 26 || !Config.isFocusSilent()
                    || rings(notification.category, notification.flags, notification.fullScreenIntent != null)
                    || !QuietChats.isEveryone()) return notification;
            Context context = Config.getAppContext();
            if (context == null) return notification;
            boolean summary = (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
            Notification.Builder builder = Notification.Builder.recoverBuilder(context, notification)
                    .setGroupAlertBehavior(summary ? Notification.GROUP_ALERT_CHILDREN : Notification.GROUP_ALERT_SUMMARY);
            if (notification.getGroup() == null) builder.setGroup(GROUP);
            return builder.build();
        } catch (Throwable ignored) {
            // Better heard than lost.
            return notification;
        }
    }

    /** Calls, and what only shows that something is running, such as an upload. */
    static boolean rings(String category, int flags, boolean fullScreen) {
        return fullScreen || Notification.CATEGORY_CALL.equals(category)
                || (flags & (Notification.FLAG_FOREGROUND_SERVICE | Notification.FLAG_ONGOING_EVENT)) != 0;
    }
}
