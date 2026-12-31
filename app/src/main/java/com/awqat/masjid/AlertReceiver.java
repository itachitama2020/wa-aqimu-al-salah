package com.awqat.masjid;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.time.Instant;

public final class AlertReceiver extends BroadcastReceiver {
    private static final java.util.concurrent.Executor DELIVERIES =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "AlertDelivery"));

    @Override
    public void onReceive(Context context, Intent intent) {
        boolean replay = TimedAlerts.isReplay(intent);
        if (replay || AlertScheduler.ACTION_ALARM.equals(intent.getAction())) {
            Context app = context.getApplicationContext();
            int left = replay ? 0 : AlertScheduler.takeScheduled(app, intent);
            if (left < 0) return;
            PendingResult pending = goAsync();
            DELIVERIES.execute(() -> {
                try {
                    if (replay) TimedAlerts.receive(app, intent);
                    else AlertScheduler.deliverReserved(app, intent, System.currentTimeMillis());
                } finally {
                    if (!replay && left < 8) {
                        new Handler(Looper.getMainLooper()).post(() -> {
                            try { AlertScheduler.reschedule(app); }
                            finally { if (pending != null) pending.finish(); }
                        });
                    } else if (pending != null) pending.finish();
                }
            });
            return;
        }
        if (TimedAlerts.receive(context, intent)) return;
        if (PrayerNotifications.ACTION_DISMISS_STATUS.equals(intent.getAction())) {
            restoreAfterSwipe(context, intent);
        } else if (PrayerNotifications.ACTION_REPOST_STATUS.equals(intent.getAction())) {
            PrayerNotifications.repostStatus(context);
        } else if (AlertScheduler.ACTION_STATUS_VISUAL.equals(intent.getAction())) {
            PrayerNotifications.updateStatus(context, new AppSettings(context), Instant.now());
        } else if (AlertScheduler.ACTION_WIDGET_VISUAL.equals(intent.getAction())) {
            PrayerWidget.refreshDayProgress(context);
        } else if (PrayerNotifications.ACTION_RESTORE_PRAYER_STATUS.equals(intent.getAction())) {
            // A notification from before the upgrade must not recreate itself when dismissed.
        } else if (AlertScheduler.ACTION_RETRY.equals(intent.getAction())) {
            AlertScheduler.retrySchedule(context);
        } else {
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
                AppUpdateNotice.clearAvailability(context);
                AutoUpdateJob.ensureScheduled(context);
            }
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
                DriveBackups.get(context).reconcileAutomaticSave();
            }
            AlertScheduler.reschedule(context);
            PrayerWidget.refresh(context);
        }
    }

    private void restoreAfterSwipe(Context context, Intent intent) {
        if (!PrayerNotifications.dismissStatus(context, intent)) return;
        PendingResult result = goAsync();
        Context app = context.getApplicationContext();
        // Use the short broadcast window first. The pending non-wakeup alarm covers process loss.
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                PrayerNotifications.repostStatus(app);
            } finally {
                if (result != null) result.finish();
            }
        }, PrayerNotifications.REPOST_DELAY_MS);
    }
}
