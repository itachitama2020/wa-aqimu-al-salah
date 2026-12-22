package com.awqat.masjid;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

final class AppUpdateNotice {
    static final String ACTION_OPEN = "com.awqat.masjid.OPEN_UPDATE";
    private static final String CHANNEL = "app_updates";
    private static final int NOTICE = 2101;
    private static final int AVAILABILITY = 2102;
    private static final String LAST_RELEASE = "last_notified_release";

    private AppUpdateNotice() {}

    static void show(Context context, int message) {
        if (!PrayerNotifications.extraNoticesEnabled(context)) return;
        Context localized = L10n.localized(context);
        post(context, NOTICE, localized.getString(R.string.update_title), localized.getString(message));
    }

    static void showAvailability(Context context, String version) {
        if (!AutoUpdateJob.alertsEnabled(context)) return;
        var preferences = context.getSharedPreferences("app_update_notices", Context.MODE_PRIVATE);
        if (version.equals(preferences.getString(LAST_RELEASE, ""))) return;
        Context localized = L10n.localized(context);
        String number = "\u2066" + DisplayFormat.releaseLabel(version) + "\u2069";
        if (post(context, AVAILABILITY, localized.getString(R.string.update_release_title),
                localized.getString(R.string.update_release_notice, number))) {
            preferences.edit().putString(LAST_RELEASE, version).apply();
        }
    }

    private static boolean post(Context context, int id, String title, String detail) {
        if (!PrayerNotifications.allowed(context)) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        Context localized = L10n.localized(context);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                localized.getString(R.string.settings_group_updates), NotificationManager.IMPORTANCE_DEFAULT));
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        if (id == NOTICE) {
            // The availability notice already opens the same update flow, including pending consent.
            for (var active : manager.getActiveNotifications()) {
                if (active.getId() == AVAILABILITY) return false;
            }
        }
        Intent open = new Intent(context, MainActivity.class).setAction(ACTION_OPEN)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent target = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE);
        Notification notice = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(new Notification.BigTextStyle().bigText(detail))
                .setContentIntent(target)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build();
        try {
            manager.notify(id, notice);
            if (id == AVAILABILITY) manager.cancel(NOTICE);
            return true;
        } catch (SecurityException denied) {
            android.util.Log.d("AppUpdateNotice", "Notifications are disabled");
            return false;
        }
    }

    static void clear(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTICE);
    }

    static void clearAvailability(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(AVAILABILITY);
    }
}
