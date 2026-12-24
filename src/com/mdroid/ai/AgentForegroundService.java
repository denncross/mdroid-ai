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

/** Keeps the process alive while an agent task runs, so closing
 *  the UI does not kill the work. Best-effort: any failure here
 *  must never break the agent flow. */
public class AgentForegroundService extends Service {
    private static final String CHANNEL = "code_agent_work";
    private static final int ID = 1010;
    private PowerManager.WakeLock wakeLock;

    static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx,
                    AgentForegroundService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (Exception ignored) { }
    }

    static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx,
                    AgentForegroundService.class));
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags,
                              int startId) {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL, "Agent working",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Shown while your agent "
                        + "works in the background");
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(this,
                    AiAgentActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pending = PendingIntent.getActivity(
                    this, ID, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b =
                    Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(this,
                                    CHANNEL)
                            : new Notification.Builder(this);
            Notification n = b
                    .setSmallIcon(getResources().getIdentifier(
                            "ic_notification", "drawable",
                            getPackageName()))
                    .setContentTitle("Agent working")
                    .setContentText("Mdroid AI agent is "
                            + "working. Tap to open.")
                    .setContentIntent(pending)
                    .setOngoing(true)
                    .build();
            startForeground(ID, n);
            PowerManager pm = (PowerManager)
                    getSystemService(POWER_SERVICE);
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "code:agent");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(60 * 60 * 1000L);
            }
        } catch (Exception ignored) { }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) { }
        wakeLock = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
