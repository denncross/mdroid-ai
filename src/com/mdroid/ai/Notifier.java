package com.mdroid.ai;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Local notifications: agent done/approval, backup, Local Web. */
final class Notifier {
    static final int ID_AGENT = 1001;
    static final int ID_APPROVAL = 1002;
    static final int ID_BACKUP = 1003;
    static final int ID_SERVER = 1004;
    static final int ID_REMOTE = 1005;
    private static final String CHANNEL = "code_events";

    private Notifier() { }

    static void requestPermission(Activity activity) {
        // targetSdk 28 apps get no runtime popup on Android 13+;
        // the user must enable notifications in system settings.
        openSystemSettings(activity);
    }

    static void openSystemSettings(Activity activity) {
        try {
            Intent intent = new Intent(
                    "android.settings.APP_NOTIFICATION_SETTINGS");
            intent.putExtra(
                    "android.provider.extra.APP_PACKAGE",
                    activity.getPackageName());
            activity.startActivity(intent);
        } catch (Exception e) {
            try {
                Intent intent = new Intent(
                        "android.settings.APPLICATION_DETAILS_SETTINGS",
                        android.net.Uri.parse("package:"
                                + activity.getPackageName()));
                activity.startActivity(intent);
            } catch (Exception ignored) { }
        }
    }

    static boolean enabled(Context context) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(
                        "android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager manager = (NotificationManager)
                context.getSystemService(
                        Context.NOTIFICATION_SERVICE);
        return manager != null
                && manager.areNotificationsEnabled();
    }

    static void cancel(Context context, int id) {
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(id);
        } catch (Exception ignored) { }
    }

    static void notify(Context context, int id, String title,
            String text, Class<?> target) {
        // Per-type choices (Settings -> Notifications). The test
        // notification (id 1099) always goes through.
        String pref = id == ID_AGENT ? "notif_agent"
                : id == ID_APPROVAL ? "notif_approval"
                : id == ID_BACKUP ? "notif_backup"
                : id == ID_SERVER ? "notif_server" : null;
        if (pref != null && !context.getSharedPreferences(
                "ai_agent", Context.MODE_PRIVATE)
                .getBoolean(pref, true)) {
            return;
        }
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL, "Mdroid AI events",
                        NotificationManager.IMPORTANCE_DEFAULT);
                channel.setDescription("Agent finished or needs "
                        + "approval, backup done, Local Web server");
                manager.createNotificationChannel(channel);
            }
            Intent intent = new Intent(context, target);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pending = PendingIntent.getActivity(context,
                    id, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder =
                    Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(context,
                                    CHANNEL)
                            : new Notification.Builder(context);
            Notification notification = builder
                    .setSmallIcon(context.getResources().getIdentifier(
                            "ic_notification", "drawable",
                            context.getPackageName()))
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(text))
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .build();
            manager.notify(id, notification);
        } catch (Exception ignored) {
            // Notifications are best-effort; never break the task.
        }
    }

    /** Remote CLI session events (auto-stop, error). Always sent:
     *  the user started the session, so its end is never noise.
     *  Tapping opens Settings -> Remote CLI. */
    static void notifyRemote(Context context, String title,
                             String text) {
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL, "Mdroid AI events",
                        NotificationManager.IMPORTANCE_DEFAULT);
                manager.createNotificationChannel(channel);
            }
            Intent intent = new Intent(context,
                    SettingsActivity.class);
            intent.putExtra("open_section", "Remote CLI");
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pending = PendingIntent.getActivity(
                    context, ID_REMOTE, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder =
                    Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(context,
                                    CHANNEL)
                            : new Notification.Builder(context);
            manager.notify(ID_REMOTE, builder
                    .setSmallIcon(context.getResources()
                            .getIdentifier("ic_notification",
                                    "drawable",
                                    context.getPackageName()))
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(text))
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .build());
        } catch (Exception ignored) { }
    }
}
