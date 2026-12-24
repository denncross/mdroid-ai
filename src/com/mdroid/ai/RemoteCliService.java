package com.mdroid.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Foreground service for a Remote CLI session: keeps the app
 * process (and therefore sshd + bore) alive, holds a wake lock,
 * and shows an ongoing notification with a Stop action while the
 * tunnel is open. The session itself lives in RemoteCli.
 */
public class RemoteCliService extends Service {
    private static final String CHANNEL = "code_remote_cli";
    static final int ID = 1011;
    private static final String ACTION_STOP =
            "com.mdroid.ai.REMOTE_CLI_STOP";
    private static final String ACTION_UPDATE =
            "com.mdroid.ai.REMOTE_CLI_UPDATE";
    private PowerManager.WakeLock wakeLock;
    private String currentText = "Remote CLI starting...";

    static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx, RemoteCliService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (Exception ignored) { }
    }

    static void update(Context ctx, String text) {
        try {
            Intent i = new Intent(ctx, RemoteCliService.class);
            i.setAction(ACTION_UPDATE);
            i.putExtra("text", text);
            // The service is already foreground; a plain start
            // delivers the update without FG restrictions.
            ctx.startService(i);
        } catch (Exception ignored) { }
    }

    static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx,
                    RemoteCliService.class));
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags,
                              int startId) {
        if (intent != null
                && ACTION_STOP.equals(intent.getAction())) {
            RemoteCli.stopSession(this, "notification Stop");
            return START_NOT_STICKY;
        }
        if (intent != null
                && ACTION_UPDATE.equals(intent.getAction())) {
            if (!RemoteCli.isActive(this)) {
                // Stale update after the session already ended:
                // do not resurrect the foreground service.
                stopSelf();
                return START_NOT_STICKY;
            }
            String text = intent.getStringExtra("text");
            if (text != null && !text.isEmpty()) {
                currentText = text;
            }
        }
        try {
            startForeground(ID, buildNotification(currentText));
            PowerManager pm = (PowerManager)
                    getSystemService(POWER_SERVICE);
            if (pm != null
                    && (wakeLock == null || !wakeLock.isHeld())) {
                wakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "code:remote-cli");
                wakeLock.setReferenceCounted(false);
                // Longest auto-stop is 120 min; cap the lock a
                // little beyond it so it can never leak forever.
                wakeLock.acquire(130 * 60 * 1000L);
            }
        } catch (Exception ignored) { }
        return START_NOT_STICKY;
    }

    private Notification buildNotification(String text) {
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, "Remote CLI session",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shown while a Remote CLI "
                    + "SSH tunnel session is ON");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, SettingsActivity.class);
        open.putExtra("open_section", "Remote CLI");
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                this, ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Intent stopIntent = new Intent(this,
                RemoteCliService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this, ID + 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setSmallIcon(getResources().getIdentifier(
                        "ic_notification", "drawable",
                        getPackageName()))
                .setContentTitle("Remote CLI")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle()
                        .bigText(text))
                .setContentIntent(openPending)
                .addAction(new Notification.Action.Builder(
                        getResources().getIdentifier(
                                "ic_notification", "drawable",
                                getPackageName()),
                        "Stop session", stopPending).build())
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) { }
        wakeLock = null;
        // If the system tears this service down while a session
        // is still marked active, close the session too rather
        // than leaving sshd + tunnel running without the
        // notification/wake-lock guard. Normal Stop paths mark
        // the session OFF before stopping the service, so this
        // is a no-op then.
        try {
            if (RemoteCli.isActive(this)) {
                RemoteCli.stopSession(this, "service stopped");
            }
        } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
