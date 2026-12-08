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

    private AppUpdateNotice() {}

    static void show(Context context, int message) {
        if (!PrayerNotifications.extraNoticesEnabled(context)) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return;
        Context localized = L10n.localized(context);
        String title = localized.getString(R.string.update_title);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(context, MainActivity.class).setAction(ACTION_OPEN)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent target = PendingIntent.getActivity(context, NOTICE, open, PendingIntent.FLAG_IMMUTABLE);
        String detail = localized.getString(message);
        Notification notice = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(new Notification.BigTextStyle().bigText(detail))
                .setContentIntent(target)
                .setGroup("awqat.app.update")
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build();
        try {
            manager.notify(NOTICE, notice);
        } catch (SecurityException denied) {
            android.util.Log.d("AppUpdateNotice", "Notifications are disabled");
        }
    }

    static void clear(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTICE);
    }
}
