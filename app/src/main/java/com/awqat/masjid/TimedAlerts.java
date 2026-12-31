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
    static final String ALARM_CHANNEL = "timed_alarm_screen";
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
            // Keep the event tag for one-shot notifications, but never reuse a control token.
            data.putString("token", UUID.randomUUID() + (options.timed() && !SunriseAlerts.isEvent(key) ? "" : "/" + key));
            data.putString("key", key);
            data.putLong("origin", origin);
            data.putInt("snoozes", snoozes);
            data.putBoolean("loop", options.timed());
            data.putInt("minutes", options.snoozeMinutes());
            data.putInt("limit", options.snoozeCount());
            return data;
        }
    }

    static boolean canSnooze(int used, int limit) {
        return used >= 0 && used < Integer.MAX_VALUE && (limit == 0 || used < limit);
    }

    static boolean canSnooze(Bundle data, long now) {
        return canSnooze(data.getInt("snoozes"), data.getInt("limit"))
                && now + TimeUnit.MINUTES.toMillis(data.getInt("minutes")) < data.getLong("alertDeadline", Long.MAX_VALUE);
    }

    static boolean present(Context context, Turn turn, AppSettings settings, PrayerEngine.Prayer earlyPrayer,
                           String title, String body, Uri path, String fallbackChannel, AlertOptions options) {
        return present(context, turn, settings, earlyPrayer, title, body, path, fallbackChannel, options, null, null);
    }

    static boolean present(Context context, Turn turn, AppSettings settings, PrayerEngine.Prayer earlyPrayer,
                           String title, String body, Uri path, String fallbackChannel, AlertOptions options,
                           SunriseAlerts.Rule sunrise, ReminderScene scene) {
        return present(context, turn, settings, earlyPrayer, title, body, path, fallbackChannel,
                options, sunrise, scene, sunrise == null ? 0L : sunrise.deadline(turn.origin()));
    }

    static boolean present(Context context, Turn turn, AppSettings settings, PrayerEngine.Prayer earlyPrayer,
                           String title, String body, Uri path, String fallbackChannel, AlertOptions options,
                           SunriseAlerts.Rule sunrise, ReminderScene scene, long deadline) {
        if (!PrayerNotifications.allowed(context)) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        var channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            if (options.timed()) return false;
            path = null;
        }
        Bundle data = turn.control(options);
        boolean early = earlyPrayer != null;
        boolean useScreen = early ? settings.popupEarly : settings.popupReminders;
        data.putBoolean("useScreen", useScreen);
        data.putString("alertKind", early ? "early" : "reminder");
        data.putInt("prayer", early ? earlyPrayer.ordinal() : -1);
        data.putInt("stopMoves", early ? settings.earlyStopMoves : settings.stopMoves);
        if (scene != null) scene.write(data);
        if (deadline > 0 && deadline < Long.MAX_VALUE) {
            if (System.currentTimeMillis() >= deadline) return false;
            data.putLong("alertDeadline", deadline);
        }
        if (sunrise != null) {
            data.putString("alertKind", "sunrise");
            data.putString("sunriseSlot", sunrise.slot().name());
            data.putBoolean("useScreen", sunrise.popup());
            data.putInt("prayer", PrayerEngine.Prayer.SUNRISE.ordinal());
        }
        register(context, data.getString("token"));
        // Let Android own the sound and the interruption decision for short notifications.
        // Never start a second player when the system suppresses the notification.
        if (path != null && !settings.soundInSilent && !options.timed() && options.fadeSeconds() == 0
                && isNotificationSound(context, path) && fallbackChannel != null) {
            var base = manager.getNotificationChannel(fallbackChannel);
            String selected = AlertScheduler.QUIET_CHANNEL;
            if (base != null && base.getSound() != null && base.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT
                    && !AdhanService.isPrayerAudioActive()) {
                selected = path.equals(base.getSound()) ? fallbackChannel
                        : ReminderAudio.channelForUri(context, path, fallbackChannel, base.getName().toString());
                if (!path.equals(base.getSound()) && selected.equals(fallbackChannel)) selected = AlertScheduler.QUIET_CHANNEL;
            }
            var soundChannel = manager.getNotificationChannel(selected);
            if (soundChannel == null || soundChannel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
            if (base != null && !AlertScheduler.QUIET_CHANNEL.equals(selected)
                    && data.getBoolean("useScreen") && canShowScreen(manager)
                    && soundChannel.getImportance() == NotificationManager.IMPORTANCE_DEFAULT
                    && (Build.VERSION.SDK_INT < 29 || !soundChannel.hasUserSetImportance() && !base.hasUserSetImportance())
                    && path.equals(soundChannel.getSound()) && !soundChannel.canBypassDnd()) {
                String screenChannel = ReminderAudio.channelForUri(context, path, ALARM_CHANNEL,
                        context.getString(R.string.swipe_channel) + " · " + soundChannel.getName());
                if (!ALARM_CHANNEL.equals(screenChannel)) selected = screenChannel;
            }
            var actual = manager.getNotificationChannel(selected);
            Uri sound = actual == null ? null : actual.getSound();
            data.putBoolean("nativeSound", sound != null && !AlertScheduler.QUIET_CHANNEL.equals(selected));
            if (data.getBoolean("useScreen") && data.getBoolean("nativeSound")) {
                data.putString("screenSound", sound.toString());
                data.putLong("soundPostedAt", android.os.SystemClock.elapsedRealtime());
            }
            return show(context, title, body, data, selected) && data.getBoolean("nativeSound");
        }
        if (path != null && AdhanService.playTimedAlert(context, turn.key(), title, body, path, options, data)) return true;
        show(context, title, body, data, AlertScheduler.QUIET_CHANNEL.equals(fallbackChannel) ? fallbackChannel : CHANNEL);
        return false;
    }

    static boolean isNotificationSound(Context context, Uri path) {
        if (ReminderAudio.validCustomSound(path.toString())) return true;
        if (!"android.resource".equals(path.getScheme()) || !context.getPackageName().equals(path.getAuthority())) return false;
        return switch (String.valueOf(path.getPath())) {
            case "/raw/click_short", "/raw/click_alt", "/raw/click_double", "/raw/click_double_alt",
                    "/raw/bird_sharp", "/raw/bird_soft", "/raw/canary_song", "/raw/birds_water" -> true;
            default -> false;
        };
    }

    static boolean canShowScreen(NotificationManager manager) {
        if (!AlertScheduler.canShowScreen(manager, ALARM_CHANNEL)) return false;
        var original = manager.getNotificationChannel(CHANNEL);
        return original != null && original.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT;
    }

    static Notification build(Context context, String title, String body, Bundle data, boolean audible, String channel) {
        Context localized = L10n.localized(context);
        PendingIntent dismiss = action(context, STOP, data, false);
        boolean useScreen = data.getBoolean("useScreen", true);
        boolean popup = useScreen && audible && canShowScreen(context.getSystemService(NotificationManager.class));
        Notification.Builder builder = PrayerNotifications.builder(context, popup ? ALARM_CHANNEL : channel, title, body)
                .setCategory(Notification.CATEGORY_REMINDER).setOnlyAlertOnce(true)
                .setOngoing(audible).setAutoCancel(false)
                .setDeleteIntent(dismiss)
                .addAction(new Notification.Action.Builder(null, localized.getString(R.string.timed_alert_dismiss),
                        dismiss).build());
        if (useScreen && (audible || data.getBoolean("nativeSound"))) {
            Intent intent = AlertPresentation.screen(context, data.getString("key"), title, body, -1, 0, data);
            PendingIntent screen = PendingIntent.getActivity(context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.setContentIntent(screen);
            if (popup) builder.setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(screen, true);
            else if (data.getBoolean("nativeSound")) {
                NotificationManager manager = context.getSystemService(NotificationManager.class);
                if (canShowScreen(manager) && AlertScheduler.canShowScreen(manager, channel)) {
                    builder.setFullScreenIntent(screen, true);
                }
            }
        }
        if (audible && Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        long now = System.currentTimeMillis();
        if (!audible) builder.setTimeoutAfter(Math.max(1L, Math.min(CONTROL_LIFETIME / 2,
                data.getLong("alertDeadline", Long.MAX_VALUE) - now)));
        if (canSnooze(data, now)) {
            builder.addAction(new Notification.Action.Builder(null, localized.getString(R.string.timed_alert_snooze),
                    action(context, SNOOZE, data, false)).build());
        }
        return builder.build();
    }

    static void showFinished(Context context, String title, String body, Bundle data) {
        if (!isCurrent(context, data) || !PrayerNotifications.allowed(context)
                || !SunriseAlerts.isEvent(data.getString("key")) && !PrayerNotifications.extraNoticesEnabled(context)) return;
        // Keep the snooze action available without re-opening a finished playback.
        Bundle controls = new Bundle(data);
        controls.putBoolean("useScreen", false);
        show(context, title, body, controls, CHANNEL);
    }

    private static int noticeId(String token) {
        return token.contains("/") ? AlertScheduler.NOTIFICATION_ID : NOTICE;
    }

    private static String noticeTag(String token) {
        int separator = token.indexOf('/');
        return separator < 0 ? token : token.substring(separator + 1);
    }

    private static boolean show(Context context, String title, String body, Bundle data, String channel) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        try {
            String selected = channel == null ? CHANNEL : channel;
            String token = data.getString("token");
            manager.notify(noticeTag(token), noticeId(token), build(context, title, body, data, false, selected));
            return true;
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.d("TimedAlerts", "The alert controls could not be shown", unavailable);
            return false;
        }
    }

    static boolean isReplay(Intent intent) { return REPLAY.equals(intent.getAction()); }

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
                if (now - when >= MAX_REPLAY_DELAY || now >= data.getLong("alertDeadline", Long.MAX_VALUE)) return true;
                // Each snooze has its own token. A repeated broadcast must not ring twice.
                if (!AlertDeliveryStore.claim(context, "snooze/" + token, now)) return true;
                AlertScheduler.deliverSnooze(context,
                        new Turn(data.getString("key", ""), data.getLong("origin"), data.getInt("snoozes")), when, now);
            }
            return true;
        }
        if (!complete(context, data, SNOOZE.equals(command))) {
            android.widget.Toast.makeText(L10n.localized(context), R.string.swipe_failed,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private static boolean scheduleSnooze(Context context, Bundle data) {
        int used = data.getInt("snoozes");
        int minutes = data.getInt("minutes");
        long now = System.currentTimeMillis();
        if (!canSnooze(data, now) || minutes <= 0) return false;
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return false;
        long at = now + TimeUnit.MINUTES.toMillis(minutes);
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
        if (manager != null) manager.cancel(noticeTag(token), noticeId(token));
        Bundle data = new Bundle();
        data.putString("token", token);
        AlertPresentation.close(null, data);
        AdhanService.stopTimedAlert(token);
    }

    static void disable(Context context) {
        SharedPreferences store = preferences(context);
        for (String key : store.getAll().keySet()) {
            String token = key.startsWith(SCHEDULED) ? key.substring(SCHEDULED.length()) : key;
            if (SunriseAlerts.isEvent(noticeTag(token))) continue;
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
            store.edit().remove(key).apply();
        }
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

    static boolean complete(Context context, Bundle data, boolean snooze) {
        if (!isCurrent(context, data)) return true;
        if (snooze && !scheduleSnooze(context, data)) return false;
        remove(context, data.getString("token"));
        return true;
    }

    static boolean isCurrent(Context context, Bundle data) {
        String token = data.getString("token");
        long now = System.currentTimeMillis();
        return token != null && now < data.getLong("alertDeadline", Long.MAX_VALUE)
                && preferences(context).getLong(token, 0) > now;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }
}
