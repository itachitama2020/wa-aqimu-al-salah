package com.awqat.masjid;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.time.Instant;

public final class AlertReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (AlertScheduler.ACTION_ALARM.equals(intent.getAction())) {
            AlertScheduler.deliver(context, intent);
        } else if (PrayerNotifications.ACTION_DISMISS_STATUS.equals(intent.getAction())) {
            PrayerNotifications.dismissStatus(context, intent);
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
                AutoUpdateJob.ensureScheduled(context);
            }
            AlertScheduler.reschedule(context);
            PrayerWidget.refresh(context);
        }
    }
}
