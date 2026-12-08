package com.tfnews.studio;

/*
 * Keeps the app alive for a while after the user switches to another app (Gemini, the browser, the
 * gallery …). Without it Android often kills the big news-studio page in the background, and coming back
 * means the whole page has to load again: a long white screen. With a quiet foreground notification the
 * page stays in memory, so coming back is instant. Stops itself as soon as the app is opened again,
 * or after 20 minutes.
 */

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

public class TFKeepService extends Service {

    private static final String CH = "tf_keep";
    private static final int ID = 7320;
    private static final long MAX_MS = 20L * 60 * 1000;

    static volatile boolean running = false;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable stopper = this::stopSelf;

    /** Called when the app leaves the screen. Never throws. */
    static void start(Context c) {
        if (running) return;
        try {
            Intent i = new Intent(c, TFKeepService.class);
            androidx.core.content.ContextCompat.startForegroundService(c, i);
        } catch (Throwable ignored) { }
    }

    /** Called when the app is on the screen again. */
    static void stop(Context c) {
        if (!running) return;
        try { c.stopService(new Intent(c, TFKeepService.class)); } catch (Throwable ignored) { }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        running = true;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "অ্যাপ চালু রাখা", NotificationManager.IMPORTANCE_MIN);
                ch.setDescription("অন্য অ্যাপে গেলে কাজ যেন হারিয়ে না যায়");
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (open == null) open = new Intent();
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent pi = PendingIntent.getActivity(this, 31, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle("TF News Studio চালু আছে")
                .setContentText("ফিরে এলে কাজ যেখানে ছিল সেখানেই পাবেন")
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, n);
        } catch (Throwable e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        h.removeCallbacks(stopper);
        h.postDelayed(stopper, MAX_MS);
        return START_NOT_STICKY;
    }

    /* Android 15+: the system may end a dataSync service; no @Override so it still builds with compileSdk 34 */
    public void onTimeout(int startId) {
        stopSelf();
    }

    @Override
    public void onDestroy() {
        h.removeCallbacks(stopper);
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        } catch (Throwable ignored) { }
        running = false;
        super.onDestroy();
    }
}
