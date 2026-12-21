package com.awqat.masjid;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Keeps a user-requested transfer alive independently of the settings screen. */
public final class UpdateTransferService extends Service {
    private static final String CHANNEL = "update_transfer";
    static final int ID = 2103;
    private final Runnable listener = this::refresh;
    private AppUpdateInstall install;
    private NotificationManager manager;
    private int last = -1;

    static void begin(Context app) {
        try {
            app.startForegroundService(new Intent(app, UpdateTransferService.class));
        } catch (IllegalStateException | SecurityException denied) {
            android.util.Log.w("UpdateTransfer", "Background execution restricted");
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        install = AppUpdateInstall.get(this);
        manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                L10n.localized(this).getString(R.string.update_install_downloading), NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
        last = percent();
        try {
            startForeground(ID, notification(last));
        } catch (IllegalStateException | SecurityException denied) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        install.observeTransfer(listener);
        refresh();
        return START_NOT_STICKY;
    }

    private long lastTotal;

    private int percent() {
        long total = install.totalBytes();
        return total <= 0 ? 0 : (int) Math.min(100, install.downloadedBytes() * 100L / total);
    }

    private Notification notification(int progress) {
        Context local = L10n.localized(this);
        Intent open = new Intent(this, MainActivity.class).setAction(AppUpdateNotice.ACTION_OPEN)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(local.getString(progress == 100 ? R.string.update_verifying
                        : install.incremental() ? R.string.update_delta : R.string.update_install_downloading))
                .setContentText(DisplayFormat.digits(progress) + "%")
                .setContentIntent(PendingIntent.getActivity(this, ID, open, PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setProgress(100, progress, false);
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    private void refresh() {
        if (install.state() != AppUpdateInstall.State.DOWNLOADING) {
            install.stopObservingTransfer(listener);
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        int next = percent();
        if (last == next && lastTotal == install.totalBytes()) return;
        lastTotal = install.totalBytes();
        last = next;
        try {
            manager.notify(ID, notification(next));
        } catch (SecurityException disabled) {
            // Notification permissions do not control the transfer.
        }
    }

    @Override public void onDestroy() {
        if (install != null) install.stopObservingTransfer(listener);
        super.onDestroy();
    }

    @Override public void onTimeout(int startId, int type) {
        stopSelf(startId);
    }
}
