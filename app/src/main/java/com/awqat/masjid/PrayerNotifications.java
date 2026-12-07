package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.util.TypedValue;
import android.widget.RemoteViews;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

final class PrayerNotifications {
    static final String ACTION_DISMISS_STATUS = "com.awqat.masjid.DISMISS_PRAYER_STATUS";
    static final String ACTION_RESTORE_PRAYER_STATUS = "com.awqat.masjid.RESTORE_PRAYER_STATUS";
    static final String STATUS_CHANNEL = "next_prayer_status";
    private static final int STATUS_ID = 702;
    private static final String STORE = "prayer_status";
    private static final String PRAYER_KEY = "com.awqat.masjid.STATUS_PRAYER";
    private static final String DISMISSED = "dismissed_prayer";
    private static final String STATUS_GROUP = "awqat.prayer.status";

    private PrayerNotifications() {}

    static boolean allowed(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        try {
            return manager != null && manager.areNotificationsEnabled()
                    && (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                            == PackageManager.PERMISSION_GRANTED);
        } catch (SecurityException | IllegalStateException restricted) {
            return false;
        }
    }

    static Notification.Builder builder(Context context, String channel, String title, String body) {
        return new Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title).setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(openApp(context)).setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
    }

    static String eventGroup(String key) {
        return "awqat.event/" + key;
    }

    static void dismissStatus(Context context, Intent intent) {
        String prayer = intent.getStringExtra(PRAYER_KEY);
        if (prayer == null) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        try {
            for (StatusBarNotification active : manager.getActiveNotifications()) {
                if (active.getId() != STATUS_ID || active.getTag() != null) continue;
                if (!prayer.equals(active.getNotification().extras.getString(PRAYER_KEY))) return;
                // A visual update may have reached Android just before the swipe callback.
                manager.cancel(STATUS_ID);
            }
            context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putString(DISMISSED, prayer).apply();
            AlertScheduler.scheduleStatusVisualUpdate(context, null);
        } catch (SecurityException | IllegalStateException restricted) {
            Log.w("PrayerAlerts", "Android did not accept the prayer-status dismissal", restricted);
        }
    }

    static boolean updateStatus(Context context, AppSettings settings, Instant now) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        try {
            SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
            if (!settings.ongoingPrayer && store.contains(DISMISSED)) store.edit().remove(DISMISSED).apply();
            if (!settings.ongoingPrayer || !allowed(context)) {
                return cancelStatus(context, manager);
            }
            NotificationChannel channel = manager.getNotificationChannel(STATUS_CHANNEL);
            if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                return cancelStatus(context, manager);
            }
            PrayerStatusWindow window = PrayerStatusWindow.forTime(settings, now);
            if (window == null) return cancelStatus(context, manager);
            String prayer = window.dismissalKey();
            if (prayer.equals(store.getString(DISMISSED, null))) return true;

            Intent dismissed = new Intent(context, AlertReceiver.class).setAction(ACTION_DISMISS_STATUS)
                    .setData(new Uri.Builder().scheme("awqat-status").authority(context.getPackageName()).appendPath(prayer).build())
                    .putExtra(PRAYER_KEY, prayer);
            PendingIntent rememberDismissal = PendingIntent.getBroadcast(context, STATUS_ID, dismissed, PendingIntent.FLAG_IMMUTABLE);
            Context localized = statusContext(context, settings.english);
            String phase = localized.getString(window.iqamaReached ? R.string.status_iqama_reached
                    : window.iqama ? R.string.status_iqama : R.string.status_next_prayer);
            String time = ClockFormat.time(settings, window.until.atZone(settings.zone()));
            String title = tr(window.slot.prayer.label);
            String details = phase + " · " + time;
            String withCity = settings.city.isEmpty() ? details : details + " · " + L10n.city(settings.city);
            Bitmap progress = progressBar(localized, window);
            long elapsedTarget = SystemClock.elapsedRealtime() + Duration.between(now, window.until).toMillis();
            Notification.Builder full = countdown(localized, title, withCity, window, elapsedTarget, progress)
                    .setDeleteIntent(rememberDismissal);
            if (settings.ongoingOnLockScreen) {
                full.setPublicVersion(countdown(localized, title, details, window, elapsedTarget, progress)
                        .setVisibility(Notification.VISIBILITY_PUBLIC).build());
            } else {
                full.setVisibility(Notification.VISIBILITY_SECRET);
            }
            Notification status = full.build();
            status.extras.putString(PRAYER_KEY, prayer);
            status.flags |= Notification.FLAG_NO_CLEAR;
            manager.notify(STATUS_ID, status);
            AlertScheduler.scheduleStatusVisualUpdate(context, window.nextVisualUpdate);
            return true;
        } catch (SecurityException | IllegalStateException | IllegalArgumentException restricted) {
            Log.w("PrayerAlerts", "Android did not accept the prayer-status notification", restricted);
            return false;
        }
    }

    private static boolean cancelStatus(Context context, NotificationManager manager) {
        manager.cancel(STATUS_ID);
        AlertScheduler.scheduleStatusVisualUpdate(context, null);
        return false;
    }

    private static Context statusContext(Context context, boolean english) {
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(english ? Locale.ENGLISH : Locale.forLanguageTag("ar"));
        return context.createConfigurationContext(config);
    }

    private static Notification.Builder countdown(Context context, String title, String details,
            PrayerStatusWindow window, long elapsedTarget, Bitmap progress) {
        return builder(context, STATUS_CHANNEL, title, details).setWhen(window.until.toEpochMilli()).setShowWhen(false)
                .setGroup(STATUS_GROUP).setCategory(Notification.CATEGORY_STATUS)
                .setUsesChronometer(!window.iqamaReached).setChronometerCountDown(true).setOnlyAlertOnce(true).setOngoing(true)
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(countdownView(context, title, details, elapsedTarget, progress, window.iqamaReached));
    }

    private static RemoteViews countdownView(Context context, String title, String details, long elapsedTarget,
            Bitmap progress, boolean reached) {
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.prayer_status_compact);
        view.setInt(R.id.prayer_status_root, "setLayoutDirection", L10n.layout());
        view.setTextViewText(R.id.prayer_status_title, title);
        view.setTextViewText(R.id.prayer_status_detail, details);
        if (context.getResources().getConfiguration().fontScale > 1f) {
            // Android gives this single custom notification layout a fixed collapsed area.
            view.setTextViewTextSize(R.id.prayer_status_title, TypedValue.COMPLEX_UNIT_DIP, 19);
            view.setTextViewTextSize(R.id.prayer_status_countdown, TypedValue.COMPLEX_UNIT_DIP, 21);
            view.setTextViewTextSize(R.id.prayer_status_detail, TypedValue.COMPLEX_UNIT_DIP, 13);
        }
        view.setViewVisibility(R.id.prayer_status_countdown, reached ? android.view.View.GONE : android.view.View.VISIBLE);
        view.setChronometer(R.id.prayer_status_countdown, elapsedTarget, null, !reached);
        view.setChronometerCountDown(R.id.prayer_status_countdown, true);
        view.setImageViewBitmap(R.id.prayer_status_progress, progress);
        return view;
    }

    private static Bitmap progressBar(Context context, PrayerStatusWindow window) {
        int color = PrayerProgressBar.color(window, context.getColor(R.color.status_bar_green),
                context.getColor(R.color.status_bar_yellow), context.getColor(R.color.status_bar_red));
        return PrayerProgressBar.render(window.progress, color, context.getColor(R.color.status_bar_track), !L10n.english());
    }

    static PendingIntent openApp(Context context) {
        return PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
