package com.awqat.masjid;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class TimedAlerts {
    static final String CHANNEL = "timed_prayer_reminders";
    static final String SERVICE_DATA = "timedAlert";
    private static final String STORE = "active_timed_alert";
    private static final String STOP = "com.awqat.masjid.STOP_TIMED_ALERT";
    private static final String SNOOZE = "com.awqat.masjid.SNOOZE_TIMED_ALERT";
    private static final String REPLAY = "com.awqat.masjid.REPLAY_TIMED_ALERT";
    private static final String SCHEDULED = "scheduled/";
    private static final int NOTICE = 704;
    private static final long MAX_REPLAY_DELAY = TimeUnit.HOURS.toMillis(8);
    private static final long CONTROL_LIFETIME = TimeUnit.DAYS.toMillis(1);

    private TimedAlerts() {}

    record Turn(String key, long origin, int snoozes) {
        Bundle control(AlertOptions options) {
            Bundle data = new Bundle();
            data.putString("token", UUID.randomUUID().toString());
            data.putString("key", key);
            data.putLong("origin", origin);
            data.putInt("snoozes", snoozes);
            data.putInt("minutes", options.snoozeMinutes());
            data.putInt("limit", options.snoozeCount());
            return data;
        }
    }

    static boolean canSnooze(int used, int limit) {
        return used >= 0 && used < Integer.MAX_VALUE && (limit == 0 || used < limit);
    }

    static boolean present(Context context, Turn turn, String title, String body, Uri path,
                           String fallbackChannel, AlertOptions options) {
        if (!PrayerNotifications.allowed(context)) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        var channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        Bundle data = turn.control(options);
        register(context, data.getString("token"));
        if (path != null && AdhanService.playTimedAlert(context, turn.key(), title, body, path, options, data)) return true;
        show(context, title, body, data, AdhanService.isPrayerAudioActive() ? CHANNEL : fallbackChannel);
        return false;
    }

    static Notification build(Context context, String title, String body, Bundle data, boolean audible, String channel) {
        Context localized = L10n.localized(context);
        PendingIntent dismiss = action(context, STOP, data, false);
        Notification.Builder builder = PrayerNotifications.builder(context, channel, title, body)
                .setCategory(Notification.CATEGORY_REMINDER).setOnlyAlertOnce(true)
                .setOngoing(audible).setAutoCancel(false)
                .setDeleteIntent(dismiss)
                .addAction(new Notification.Action.Builder(null, localized.getString(R.string.timed_alert_dismiss),
                        dismiss).build());
        if (audible && Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        if (!audible) builder.setTimeoutAfter(CONTROL_LIFETIME / 2);
        if (canSnooze(data.getInt("snoozes"), data.getInt("limit"))) {
            builder.addAction(new Notification.Action.Builder(null, localized.getString(R.string.timed_alert_snooze),
                    action(context, SNOOZE, data, false)).build());
        }
        return builder.build();
    }

    static void showFinished(Context context, String title, String body, Bundle data) {
        if (!isCurrent(context, data) || !PrayerNotifications.allowed(context)
                || !PrayerNotifications.extraNoticesEnabled(context)) return;
        show(context, title, body, data, CHANNEL);
    }

    private static void show(Context context, String title, String body, Bundle data, String channel) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        try {
            String selected = channel == null ? CHANNEL : channel;
            manager.notify(data.getString("token"), NOTICE, build(context, title, body, data, false, selected));
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.d("TimedAlerts", "The alert controls could not be shown", unavailable);
        }
    }

    static boolean receive(Context context, Intent intent) {
        String command = intent.getAction();
        if (!STOP.equals(command) && !SNOOZE.equals(command) && !REPLAY.equals(command)) return false;
        Bundle data = intent.getBundleExtra(SERVICE_DATA);
        if (data == null) return true;
        String token = data.getString("token");
        if (token == null) return true;
        if (REPLAY.equals(command)) {
            long when = data.getLong("scheduledAt");
            long now = System.currentTimeMillis();
            String scheduled = SCHEDULED + token;
            SharedPreferences store = preferences(context);
            if (when > 0 && store.getLong(scheduled, 0) == when && now >= when - 1_000) {
                store.edit().remove(scheduled).apply();
                if (now - when >= MAX_REPLAY_DELAY) return true;
                AlertScheduler.deliverSnooze(context,
                        new Turn(data.getString("key", ""), data.getLong("origin"), data.getInt("snoozes")), when, now);
            }
            return true;
        }
        if (!isCurrent(context, data)) return true;
        if (SNOOZE.equals(command) && !scheduleSnooze(context, data)) return true;
        remove(context, token);
        return true;
    }

    private static boolean scheduleSnooze(Context context, Bundle data) {
        int used = data.getInt("snoozes");
        int limit = data.getInt("limit");
        int minutes = data.getInt("minutes");
        if (!canSnooze(used, limit) || minutes <= 0) return false;
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return false;
        long at = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(minutes);
        Bundle next = new Bundle(data);
        next.putInt("snoozes", used + 1);
        next.putLong("scheduledAt", at);
        PendingIntent pending = action(context, REPLAY, next, PendingIntent.FLAG_ONE_SHOT);
        String scheduled = SCHEDULED + data.getString("token");
        SharedPreferences store = preferences(context);
        try {
            if (AlertScheduler.hasExactPermission(context)) {
                try {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
                    store.edit().putLong(scheduled, at).apply();
                    return true;
                } catch (SecurityException permissionChanged) {
                    Log.d("TimedAlerts", "Exact alarm permission changed", permissionChanged);
                }
            }
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            store.edit().putLong(scheduled, at).apply();
            return true;
        } catch (SecurityException | IllegalStateException unavailable) {
            pending.cancel();
            Log.d("TimedAlerts", "The snooze could not be scheduled", unavailable);
            return false;
        }
    }

    private static PendingIntent action(Context context, String command, Bundle data, boolean oneShot) {
        return action(context, command, data, oneShot ? PendingIntent.FLAG_ONE_SHOT : 0);
    }

    private static PendingIntent action(Context context, String command, Bundle data, int flags) {
        Intent intent = new Intent(context, AlertReceiver.class).setAction(command)
                .setData(Uri.parse("awqat-timed://" + context.getPackageName()).buildUpon()
                        .appendPath(data.getString("token")).build())
                .putExtra(SERVICE_DATA, data);
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE | flags);
    }

    private static void remove(Context context, String token) {
        preferences(context).edit().remove(token).apply();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(token, NOTICE);
        AdhanService.stopTimedAlert(token);
    }

    static void disable(Context context) {
        SharedPreferences store = preferences(context);
        for (String key : store.getAll().keySet()) {
            if (!key.startsWith(SCHEDULED)) {
                remove(context, key);
                continue;
            }
            Bundle data = new Bundle();
            data.putString("token", key.substring(SCHEDULED.length()));
            PendingIntent alarm = action(context, REPLAY, data, PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_NO_CREATE);
            if (alarm != null) {
                AlarmManager manager = context.getSystemService(AlarmManager.class);
                if (manager != null) manager.cancel(alarm);
                alarm.cancel();
            }
        }
        store.edit().clear().apply();
    }

    private static void register(Context context, String token) {
        SharedPreferences store = preferences(context);
        SharedPreferences.Editor edit = store.edit();
        long now = System.currentTimeMillis();
        for (var entry : store.getAll().entrySet()) {
            long cutoff = entry.getKey().startsWith(SCHEDULED) ? now - MAX_REPLAY_DELAY : now;
            if (!(entry.getValue() instanceof Long expiration) || expiration <= cutoff) edit.remove(entry.getKey());
        }
        edit.putLong(token, now + CONTROL_LIFETIME).apply();
    }

    private static boolean isCurrent(Context context, Bundle data) {
        String token = data.getString("token");
        return token != null && preferences(context).getLong(token, 0) > System.currentTimeMillis();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }
}
