package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class AlertScheduler {
    static final String ACTION_ALARM = "com.awqat.masjid.ALERT_ALARM";
    static final String ADHAN_CHANNEL = "adhan_notification_v2";
    static final String IQAMA_CHANNEL = "iqama_notification_v2";
    static final String PLAYBACK_CHANNEL = "playing_prayer_audio";
    static final String EARLY_CHANNEL = "prayer_early_v2";
    static final String REMINDER_CHANNEL = "hijri_reminders_v2";
    private static final String WAKE_CHANNEL = "sunrise_suhoor_v2";
    private static final String DHIKR_CHANNEL = "preset_dhikr_v2";
    static final String POPUP_CHANNEL = "adhan_screen";
    static final String QUIET_CHANNEL = "prayer_quiet_notifications";
    private static final String STORE = "scheduled_prayer_alarms";
    static final int NOTIFICATION_ID = 700;
    private static final int MAX_SCHEDULED_TIMES = 240;
    private static final long MINUTE_MS = 60_000L;
    private static final int EARLY = 1;
    private static final int ADHAN = 2;
    private static final int IQAMA = 3;
    private static final int REMINDER = 4;
    static final int QUIET_BOUNDARY = 5;
    private static final int WAKE = 6;
    private static final int WIDGET_BOUNDARY = 7;
    private static final int STATUS_BOUNDARY = 8;
    private static final int PRESET = 9;
    private static final int DND_WARNING = 10;
    static final long DND_LEAD_MS = 5_000L;
    private static final String ACTION_REFRESH = "com.awqat.masjid.REFRESH_PRAYER_SCHEDULE";
    static final String ACTION_RETRY = "com.awqat.masjid.RETRY_PRAYER_SCHEDULE";
    static final String ACTION_STATUS_VISUAL = "com.awqat.masjid.PAINT_PRAYER_STATUS";
    static final String ACTION_WIDGET_VISUAL = "com.awqat.masjid.PAINT_PRAYER_WIDGET";
    private static final String ACTION_QUIET_CHECK = "com.awqat.masjid.CHECK_PRAYER_QUIET";
    private static final long REGISTRATION_RETRY_MS = 15 * MINUTE_MS;

    private AlertScheduler() {}

    public static boolean hasExactPermission(Context context) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        try {
            return manager != null && (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms());
        } catch (SecurityException | IllegalStateException restricted) {
            return false;
        }
    }

    public static boolean hasQuietPermission(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        try {
            return manager != null && manager.isNotificationPolicyAccessGranted();
        } catch (SecurityException | IllegalStateException restricted) {
            return false;
        }
    }

    public static boolean previewTone(Context context, String uri, AppSettings.Tone tone, int volume, int fade) {
        if (tone == AppSettings.Tone.SILENT || tone == AppSettings.Tone.OFF) return false;
        return AdhanService.play(context, null, tr("معاينة صوت الصلاة"), tr("تشغيل صوت التنبيه"), uri, false, tone, false,
                volume, fade, null);
    }

    public static void stopAdhan(Context context) {
        context.stopService(new Intent(context, AdhanService.class));
    }

    public static ZonedDateTime nextReminder(AppSettings settings, AppSettings.Reminder reminder, Instant after) {
        return ReminderSchedule.next(settings, reminder, after);
    }

    public static void reschedule(Context suppliedContext) {
        reschedule(suppliedContext, true, System.currentTimeMillis());
    }

    static void retrySchedule(Context context) {
        reschedule(context, false, System.currentTimeMillis());
    }

    static void reschedule(Context suppliedContext, boolean allowRetry, long now) {
        Context context = suppliedContext.getApplicationContext();
        AppSettings settings = new AppSettings(context);
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        if (alarmManager == null) return;
        if (!settings.otherNotifications) clearExtraNotices(context);
        registerChannels(context);
        boolean notificationsEnabled = PrayerNotifications.allowed(context);
        LocalDate today = Instant.ofEpochMilli(now).atZone(settings.zone()).toLocalDate();
        Instant instant = Instant.ofEpochMilli(now);
        boolean status = PrayerNotifications.updateStatus(context, settings, instant);
        boolean widget = PrayerWidget.hasChangingWidgets(context);
        PrayerWidget.scheduleDayProgress(context, settings, instant);
        Plan plan = plan(settings, today, notificationsEnabled, widget, status);
        synchronizeQuiet(context, plan, now);
        long horizon = epoch(today.plusDays(3).atStartOfDay(settings.zone()));
        TreeMap<Long, ArrayList<Bundle>> timeline = plan.timeline;
        boolean refreshNeeded = settings.hasPrayerAlerts() ||
                settings.reminders.stream().anyMatch(reminder -> reminder.enabled) || settings.hasQuietWindows() || widget || status ||
                settings.suhoorAlarm || PresetReminders.fastingEnabled(settings)
                || PresetReminders.dhikrAndSunriseEnabled(settings);
        long refresh = refreshNeeded ? epoch(today.plusDays(1).atTime(0, 7).atZone(settings.zone())) : 0;
        inexactCheck(context, alarmManager, ACTION_REFRESH, refresh);

        SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        Set<String> oldTimes = new HashSet<>(store.getStringSet("times", Collections.emptySet()));
        Set<String> desiredTimes = new HashSet<>();
        Set<String> newTimes = new HashSet<>();
        boolean exact = hasExactPermission(context);
        RuntimeException firstRejection = null;
        for (Map.Entry<Long, ArrayList<Bundle>> entry : timeline.entrySet()) {
            long at = entry.getKey();
            if (at <= now || at >= horizon) continue;
            if (desiredTimes.size() == MAX_SCHEDULED_TIMES) break;
            String stamp = Long.toString(at);
            desiredTimes.add(stamp);
            ArrayList<Bundle> events = entry.getValue();
            try {
                PendingIntent pending = alarmIntent(context, at, events, PendingIntent.FLAG_UPDATE_CURRENT);
                boolean adhanAlarm = includes(events, ADHAN) || includes(events, WAKE) || hasPresetWakeup(events)
                        || includes(events, DND_WARNING);
                try {
                    schedule(alarmManager, pending, exact, adhanAlarm, at, context);
                } catch (SecurityException permissionChanged) {
                    if (!exact) throw permissionChanged;
                    exact = false;
                    schedule(alarmManager, pending, false, false, at, context);
                }
                newTimes.add(stamp);
            } catch (SecurityException | IllegalStateException | IllegalArgumentException restricted) {
                if (firstRejection == null) firstRejection = restricted;
                // A rejected replacement does not remove a still-desired prior registration.
                if (oldTimes.contains(stamp)) newTimes.add(stamp);
            }
        }
        if (firstRejection != null) Log.w("PrayerAlerts", "Android rejected one or more alarm registrations", firstRejection);
        inexactCheck(context, alarmManager, ACTION_RETRY, firstRejection != null && allowRetry ? now + REGISTRATION_RETRY_MS : 0);
        oldTimes.removeAll(desiredTimes);
        for (String removed : oldTimes) {
            try {
                PendingIntent pending = alarmIntent(context, Long.parseLong(removed), null, PendingIntent.FLAG_NO_CREATE);
                if (pending != null) {
                    alarmManager.cancel(pending);
                    pending.cancel();
                }
            } catch (IllegalArgumentException | SecurityException | IllegalStateException unavailable) {
                Log.w("PrayerAlerts", "Could not remove an old alarm", unavailable);
            }
        }
        store.edit().putStringSet("times", newTimes).apply();
    }

    private static void schedule(AlarmManager manager, PendingIntent pending, boolean exact,
                                 boolean adhanAlarm, long at, Context context) {
        if (!exact) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
        } else if (adhanAlarm) {
            manager.setAlarmClock(new AlarmManager.AlarmClockInfo(at, PrayerNotifications.openApp(context)), pending);
        } else {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
        }
    }

    private static PendingIntent alarmIntent(Context context, long at, ArrayList<Bundle> events, int flags) {
        Intent intent = new Intent(context, AlertReceiver.class).setAction(ACTION_ALARM)
                .setData(Uri.parse("awqat-alarm://" + context.getPackageName() + "/" + at))
                .putExtra("at", at);
        if (events != null) intent.putParcelableArrayListExtra("events", events);
        return PendingIntent.getBroadcast(context, 0, intent, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void inexactCheck(Context context, AlarmManager manager, String action, long at) {
        try {
            Intent intent = new Intent(context, AlertReceiver.class).setAction(action);
            int flags = at > 0 ? PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_NO_CREATE;
            PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent, flags | PendingIntent.FLAG_IMMUTABLE);
            if (pending == null) return;
            if (at > 0) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            } else {
                manager.cancel(pending);
                pending.cancel();
            }
        } catch (SecurityException | IllegalStateException | IllegalArgumentException restricted) {
            Log.w("PrayerAlerts", "Android did not accept a schedule check", restricted);
        }
    }

    static void scheduleStatusVisualUpdate(Context context, Instant when) {
        scheduleVisualUpdate(context, ACTION_STATUS_VISUAL, AlarmManager.RTC, when == null ? 0 : when.toEpochMilli());
    }

    static void scheduleStatusRepost(Context context, long elapsedWhen) {
        scheduleVisualUpdate(context, PrayerNotifications.ACTION_REPOST_STATUS, AlarmManager.ELAPSED_REALTIME, elapsedWhen);
    }

    static void scheduleWidgetVisualUpdate(Context context, Instant when) {
        scheduleVisualUpdate(context, ACTION_WIDGET_VISUAL, AlarmManager.RTC, when == null ? 0 : when.toEpochMilli());
    }

    private static void scheduleVisualUpdate(Context context, String action, int timeBase, long at) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (manager == null) return;
        Intent intent = new Intent(context, AlertReceiver.class).setAction(action);
        int flags = at > 0 ? PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_NO_CREATE;
        try {
            PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent, flags | PendingIntent.FLAG_IMMUTABLE);
            if (pending == null) return;
            if (at <= 0) {
                manager.cancel(pending);
                pending.cancel();
                return;
            }
            // Prayer boundaries use the main schedule. Changes to color and length never wake the device.
            if (hasExactPermission(context)) {
                try {
                    manager.setExact(timeBase, at, pending);
                    return;
                } catch (SecurityException permissionChanged) {
                    // Exact alarm access can change between checking it and registering.
                }
            }
            manager.set(timeBase, at, pending);
        } catch (SecurityException | IllegalStateException | IllegalArgumentException restricted) {
            Log.w("PrayerAlerts", "Android did not accept a prayer status or progress update", restricted);
        }
    }

    private static boolean synchronizeQuiet(Context context, Plan plan, long now) {
        long quietEnd = plan.quietSafetyCheck(now);
        AppSettings.MuteMode mode = plan.quietModeAt(now);
        boolean applied = QuietMode.setActive(context, mode);
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (manager != null) inexactCheck(context, manager, ACTION_QUIET_CHECK, quietEnd);
        return mode != AppSettings.MuteMode.OFF && applied;
    }

    // Consume the scheduled slot on the same thread as settings-driven rescheduling.
    static int takeScheduled(Context context, Intent intent) {
        long at = intent.getLongExtra("at", 0L);
        SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        Set<String> scheduled = new HashSet<>(store.getStringSet("times", Collections.emptySet()));
        if (!scheduled.remove(Long.toString(at))) return -1;
        store.edit().putStringSet("times", scheduled).apply();
        PendingIntent fired = alarmIntent(context, at, null, PendingIntent.FLAG_NO_CREATE);
        if (fired != null) fired.cancel();
        return scheduled.size();
    }

    static void deliver(Context context, Intent intent, long now) {
        int left = takeScheduled(context, intent);
        if (left < 0) return;
        deliverReserved(context, intent, now);
        if (left < 8) reschedule(context);
    }

    static void deliverReserved(Context context, Intent intent, long now) {
        long at = intent.getLongExtra("at", 0L);
        ArrayList<Bundle> events = intent.getParcelableArrayListExtra("events");
        if (events == null) return;
        AppSettings settings = new AppSettings(context);
        LocalDate today = Instant.ofEpochMilli(now).atZone(settings.zone()).toLocalDate();
        Plan quietPlan = settings.hasQuietWindows() ? plan(settings, today, false, false, false) : new Plan();
        boolean ownedDnd = QuietMode.ownsDnd(context);
        boolean quiet = synchronizeQuiet(context, quietPlan, now);
        boolean audioAvailable = now - at <= 5 * MINUTE_MS;
        events.sort(Comparator.comparingInt(event -> switch (event.getInt("type")) {
            case ADHAN -> 0;
            case IQAMA -> 1;
            case WAKE -> 2;
            default -> event.getBoolean(PresetReminders.WHITE_SUHOOR) ? 2 : 3;
        }));
        for (Bundle event : events) {
            int type = event.getInt("type");
            if (type == QUIET_BOUNDARY || type == DND_WARNING || type == WIDGET_BOUNDARY || type == STATUS_BOUNDARY || !isTimely(event, at, now)) continue;
            if (showAlert(context, settings, event, quiet, audioAvailable, at, now)) audioAvailable = false;
        }
        boolean prayerBoundary = includes(events, ADHAN) || includes(events, IQAMA);
        QuietCueType cue = quietPlan.transitionCue(events, at, now, quiet, ownedDnd && !QuietMode.ownsDnd(context));
        if (cue != null) {
            String sound = settings.quietCue(cue);
            if (cue != QuietCueType.BEFORE_DND || canWarnBeforeDnd(context)) {
                AdhanService.playQuietTransition(context, sound, cue, at + DND_LEAD_MS);
            }
        }
        boolean widgetBoundary = includes(events, WIDGET_BOUNDARY);
        Instant instant = Instant.ofEpochMilli(now);
        if (widgetBoundary || prayerBoundary) {
            PrayerWidget.refresh(context, settings, instant);
            PrayerWidget.scheduleDayProgress(context, settings, instant);
        }
        if (widgetBoundary || prayerBoundary || includes(events, STATUS_BOUNDARY)) {
            PrayerNotifications.updateStatus(context, settings, instant);
        }
    }

    private static boolean canWarnBeforeDnd(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        return manager != null && manager.isNotificationPolicyAccessGranted()
                && manager.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL;
    }

    private static boolean isTimely(Bundle event, long at, long now) {
        if (now + 1_000 < at) return false;
        switch (event.getInt("type")) {
            case EARLY: return now < event.getLong("before", Long.MAX_VALUE) && now - at < 90 * MINUTE_MS;
            case ADHAN:
            case IQAMA: return now - at < 75 * MINUTE_MS;
            case WAKE: return now - at < 20 * MINUTE_MS;
            case PRESET:
                if (event.getBoolean("presetWake")) return now - at < 20 * MINUTE_MS
                        && now < event.getLong("presetDeadline", Long.MAX_VALUE);
                return now < event.getLong("presetDeadline", Long.MAX_VALUE) && now - at < 8 * 60 * MINUTE_MS;
            case REMINDER: return now - at < 8 * 60 * MINUTE_MS;
            default: return false;
        }
    }

    static void deliverSnooze(Context context, TimedAlerts.Turn turn, long at, long now) {
        if (turn.origin() <= 0 || turn.key().isEmpty()
                || !SunriseAlerts.isEvent(turn.key()) && !PrayerNotifications.extraNoticesEnabled(context)) return;
        AppSettings settings = new AppSettings(context);
        LocalDate originDay = Instant.ofEpochMilli(turn.origin()).atZone(settings.zone()).toLocalDate();
        ArrayList<Bundle> original = plan(settings, originDay, true, false, false).timeline.get(turn.origin());
        if (original == null) return;
        for (Bundle event : original) {
            int type = event.getInt("type");
            if ((type == EARLY || type == PRESET || type == WAKE || type == REMINDER) && turn.key().equals(event.getString("key"))) {
                LocalDate today = Instant.ofEpochMilli(now).atZone(settings.zone()).toLocalDate();
                Plan quietPlan = settings.hasQuietWindows() ? plan(settings, today, false, false, false) : new Plan();
                showAlert(context, settings, event, synchronizeQuiet(context, quietPlan, now),
                        now - at <= 5 * MINUTE_MS, turn.origin(), now, turn);
                return;
            }
        }
    }

    private static boolean showAlert(Context context, AppSettings settings, Bundle event, boolean quiet,
                                     boolean timelyAudio, long at, long now) {
        return showAlert(context, settings, event, quiet, timelyAudio, at, now, null);
    }

    private static boolean showAlert(Context context, AppSettings settings, Bundle event, boolean quiet,
                                     boolean timelyAudio, long at, long now, TimedAlerts.Turn snooze) {
        int type = event.getInt("type");
        boolean sunrise = type == PRESET && PresetReminders.Kind.SUNRISE.name().equals(event.getString("presetKind"));
        if (!settings.otherNotifications && type != ADHAN && type != IQAMA && !sunrise) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        String key = event.getString("key", "");
        SunriseAlerts.Rule sunriseRule = sunrise ? SunriseAlerts.current(settings, event, at) : null;
        if (sunrise && sunriseRule == null) return false;
        if (type == EARLY && now >= event.getLong("before", Long.MAX_VALUE)) return false;
        if ((sunrise || type == WAKE || event.getBoolean(PresetReminders.WHITE_SUHOOR))
                && now >= event.getLong("presetDeadline", Long.MAX_VALUE)) return false;
        AppSettings.Reminder personal = null;
        if (type == REMINDER && key.startsWith("hijri/")) {
            personal = currentReminder(settings, key, at);
            if (personal == null) return false;
        }
        if (snooze == null && !AlertDeliveryStore.claim(context, key, now)) return false;
        TimedAlerts.Turn turn = snooze == null ? new TimedAlerts.Turn(key, at, 0) : snooze;
        String title = event.getString("title", "");
        String body = event.getString("body", "");
        if (sunriseRule != null) {
            var base = manager.getNotificationChannel(WAKE_CHANNEL);
            if (base == null || base.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
            int label = sunriseRule.anchor() == PresetReminders.Anchor.SUNRISE
                    ? sunriseRule.slot().title : R.string.preset_sunrise;
            title = L10n.localized(context).getString(label);
            Uri source = null;
            if (!quiet && timelyAudio && !AppSettings.EARLY_NO_SOUND.equals(sunriseRule.sound())
                    && playableChannelSound(manager, base, WAKE_CHANNEL) != null) {
                source = Uri.parse(CueSounds.playbackPath(context, sunriseRule.sound()));
            }
            return TimedAlerts.present(context, turn, settings, null, title, body, source, source == null ? QUIET_CHANNEL : WAKE_CHANNEL,
                    sunriseRule.alertOptions(), sunriseRule, null);
        }
        if (type == PRESET) {
            if (event.containsKey("fastingDate")) {
                LocalDate fastingDate = LocalDate.ofEpochDay(event.getLong("fastingDate"));
                LocalDate notificationDate = Instant.ofEpochMilli(now).atZone(settings.zone()).toLocalDate();
                title = fastingTitle(context, fastingDate, notificationDate);
            }
            return showPresetAlert(context, manager, settings, event, turn, title, body, quiet, timelyAudio);
        }
        boolean prayerAudio = type == ADHAN || type == IQAMA;
        String channel = channel(type);
        NotificationChannel selected = manager.getNotificationChannel(channel);
        if (selected == null || selected.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        if (personal != null) {
            String personalChannel = quiet || !timelyAudio ? QUIET_CHANNEL : ReminderAudio.channel(context, personal.sound,
                    personal.customSound, channel, tr("التذكيرات"));
            Uri source = reminderPlayback(manager, selected, personalChannel, timelyAudio);
            return TimedAlerts.present(context, turn, settings, null, title, body, source,
                    source == null && personal.alertOptions.timed() ? null : personalChannel, personal.alertOptions,
                    null, ReminderScene.personal(settings, personal, turn.origin()));
        }
        PrayerEngine.Prayer prayer = null;
        AppSettings.Tone tone = AppSettings.Tone.ADHAN;
        if ((prayerAudio || type == EARLY) && event.containsKey("prayer")) {
            int position = event.getInt("prayer");
            PrayerEngine.Prayer[] prayers = PrayerEngine.Prayer.values();
            if (position >= 0 && position < prayers.length) {
                prayer = prayers[position];
                if (type == ADHAN) tone = settings.toneFor(prayer);
            }
        }
        if (type == EARLY) {
            String recording = settings.earlySoundFor(prayer);
            AlertOptions options = settings.earlyAlertOptions(prayer);
            boolean silent = quiet || !timelyAudio || AppSettings.EARLY_NO_SOUND.equals(recording);
            Uri source = !silent && timelyAudio
                    ? playableChannelSound(manager, selected, channel) : null;
            if (source != null && !recording.isEmpty()) {
                String path = CueSounds.playbackPath(context, recording);
                if (!path.isEmpty()) source = Uri.parse(path);
            }
            return TimedAlerts.present(context, turn, settings, prayer, title, body, source,
                    source == null && options.timed() ? null : silent ? QUIET_CHANNEL : channel, options,
                    null, null, event.getLong("before"));
        }
        if (type == WAKE || type == REMINDER) {
            String fallback = quiet || !timelyAudio ? QUIET_CHANNEL : channel;
            Uri source = reminderPlayback(manager, selected, fallback, timelyAudio);
            return TimedAlerts.present(context, turn, settings, null, title, body, source, fallback, AlertOptions.LEGACY,
                    null, type == WAKE ? new ReminderScene(ReminderScene.Kind.SUHOOR, 0) : null,
                    type == WAKE ? event.getLong("presetDeadline") : 0L);
        }
        if (tone == AppSettings.Tone.OFF) return false;
        String recording = type == ADHAN ? settings.adhanUriFor(prayer) : settings.iqamaSoundFor(prayer);
        if (type == IQAMA && AppSettings.IQAMA_NO_SOUND.equals(recording)) tone = AppSettings.Tone.SILENT;
        if (type == IQAMA || tone == AppSettings.Tone.ADHAN) recording = CueSounds.playbackPath(context, recording);
        boolean audioAllowed = !quiet && timelyAudio && tone != AppSettings.Tone.SILENT;
        PendingIntent screen = type == ADHAN && prayer != null && audioAllowed && settings.popupFor(prayer)
                ? adhanScreenIntent(context, manager, key, title, body, prayer, settings.adhanStopMoves) : null;
        if (prayerAudio && audioAllowed &&
                selected.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT) {
            if (!AdhanService.play(context, key, title, body, recording,
                    type == IQAMA, tone, type == ADHAN && settings.flipFor(prayer),
                    type == ADHAN ? settings.volumeFor(prayer) : 100, type == ADHAN ? settings.fadeFor(prayer) : 0, screen,
                    prayer == null ? -1 : prayer.ordinal(), settings.adhanStopMoves)) {
                notify(context, key, title, body, QUIET_CHANNEL, screen);
            }
            return true;
        }
        boolean silent = quiet || tone == AppSettings.Tone.SILENT || ((prayerAudio || type == WAKE) && !timelyAudio);
        notify(context, key, title, body, silent ? QUIET_CHANNEL : channel, screen);
        return false;
    }

    private static PendingIntent adhanScreenIntent(Context context, NotificationManager manager,
                                                   String key, String title, String body,
                                                   PrayerEngine.Prayer prayer, int moves) {
        NotificationChannel popup = manager.getNotificationChannel(POPUP_CHANNEL);
        if (popup == null || popup.getImportance() == NotificationManager.IMPORTANCE_NONE) return null;
        Intent screen = AlertPresentation.screen(context, key, title, body, prayer.ordinal(), moves, null)
                .putExtra("playbackScreen", true);
        return PendingIntent.getActivity(context, 0, screen,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static boolean canShowScreen(NotificationManager manager, String channel) {
        if (manager == null) return false;
        NotificationChannel selected = manager.getNotificationChannel(channel);
        return selected != null && selected.getImportance() >= NotificationManager.IMPORTANCE_HIGH
                && (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent());
    }

    private static boolean showPresetAlert(Context context, NotificationManager manager, AppSettings settings,
                                           Bundle event, TimedAlerts.Turn turn, String title, String body,
                                           boolean quiet, boolean timelyAudio) {
        boolean wake = event.getBoolean("presetWake");
        boolean fasting = event.getBoolean("presetFasting");
        String base = wake ? WAKE_CHANNEL : fasting ? REMINDER_CHANNEL : DHIKR_CHANNEL;
        NotificationChannel main = manager.getNotificationChannel(base);
        if (main == null || main.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        AppSettings.ReminderSound sound = AppSettings.readEnum(AppSettings.ReminderSound.DEFAULT,
                event.getString("presetSound", "DEFAULT"));
        String customSound = event.getString("presetCustomSound", "");
        PresetReminders.Kind kind = AppSettings.readEnum(PresetReminders.Kind.SUNRISE, event.getString("presetKind", ""));
        boolean whiteWake = event.getBoolean(PresetReminders.WHITE_SUHOOR);
        AlertOptions options = whiteWake ? settings.whiteSuhoor.alertOptions() : fasting ? settings.presetFasting.alertOptions()
                : event.containsKey("presetKind") ? settings.presetDaily.get(kind).alertOptions() : AlertOptions.LEGACY;
        String channel = quiet || !timelyAudio || sound == AppSettings.ReminderSound.SILENT
                ? QUIET_CHANNEL : ReminderAudio.channel(context, sound, customSound, base, fasting ? main.getName().toString() : title);
        Uri source = reminderPlayback(manager, main, channel, timelyAudio);
        return TimedAlerts.present(context, turn, settings, null, title, body, source,
                source == null && options.timed() ? null : channel, options, null, ReminderScene.preset(event, kind),
                whiteWake ? event.getLong("presetDeadline") : 0);
    }

    // Resolve the user's channel before deciding how to deliver the alert.
    private static Uri reminderPlayback(NotificationManager manager, NotificationChannel base, String channel,
                                        boolean timelyAudio) {
        if (!timelyAudio || QUIET_CHANNEL.equals(channel)) return null;
        return playableChannelSound(manager, base, channel);
    }

    private static Uri playableChannelSound(NotificationManager manager, NotificationChannel base, String selected) {
        NotificationChannel channel = base.getId().equals(selected) ? base : manager.getNotificationChannel(selected);
        return base.getSound() != null && base.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT
                && channel != null && channel.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT ? channel.getSound() : null;
    }

    static void clearAdhanScreen(Context context, String key) {
        if (key == null) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(key + "/screen", NOTIFICATION_ID);
            manager.cancel(key, NOTIFICATION_ID);
        }
    }

    private static String channel(int type) {
        switch (type) {
            case EARLY: return EARLY_CHANNEL;
            case ADHAN: return ADHAN_CHANNEL;
            case IQAMA: return IQAMA_CHANNEL;
            case WAKE: return WAKE_CHANNEL;
            default: return REMINDER_CHANNEL;
        }
    }

    static void notify(Context context, String key, String title, String body, String channel) {
        notify(context, key, title, body, channel, null);
    }

    private static void notify(Context context, String key, String title, String body, String channel, PendingIntent screen) {
        if (screen == null && !PrayerNotifications.extraNoticesEnabled(context)) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return;
        try {
            Notification.Builder notice = PrayerNotifications.builder(context, channel, title, body)
                    .setGroup(PrayerNotifications.eventGroup(key)).setAutoCancel(true);
            if (screen != null) {
                notice.setCategory(Notification.CATEGORY_ALARM).setContentIntent(screen);
                if (canShowScreen(manager, POPUP_CHANNEL)) notice.setFullScreenIntent(screen, true);
            }
            manager.notify(key, NOTIFICATION_ID, notice.build());
        } catch (SecurityException ignored) {
            // Notification permission may change while an alarm is being delivered.
        }
    }

    static void clearExtraNotices(Context context) {
        TimedAlerts.disable(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        try {
            for (android.service.notification.StatusBarNotification notification : manager.getActiveNotifications()) {
                if (notification.getId() == NOTIFICATION_ID && notification.getTag() != null
                        && !SunriseAlerts.isEvent(notification.getTag())) {
                    manager.cancel(notification.getTag(), NOTIFICATION_ID);
                }
            }
            AppUpdateNotice.clear(context);
        } catch (SecurityException | IllegalStateException restricted) {
            Log.w("PrayerAlerts", "Android did not clear previous event notices", restricted);
        }
    }

    static void registerChannels(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel adhan = new NotificationChannel(ADHAN_CHANNEL, tr("الأذان"), NotificationManager.IMPORTANCE_HIGH);
        NotificationChannel iqama = new NotificationChannel(IQAMA_CHANNEL, tr("الإقامة"), NotificationManager.IMPORTANCE_HIGH);
        adhan.setSound(null, null);
        Uri click = Uri.parse("android.resource://" + context.getPackageName() + "/raw/click_short");
        AudioAttributes clickAttributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build();
        iqama.setSound(click, clickAttributes);
        NotificationChannel playback = new NotificationChannel(PLAYBACK_CHANNEL, tr("تشغيل صوت الصلاة"), NotificationManager.IMPORTANCE_LOW);
        playback.setSound(null, null);
        NotificationChannel silent = new NotificationChannel(QUIET_CHANNEL, tr("تنبيهات الصلاة الصامتة"), NotificationManager.IMPORTANCE_LOW);
        silent.setSound(null, null);
        List<NotificationChannel> channels = new ArrayList<>();
        channels.add(adhan);
        channels.add(iqama);
        channels.add(playback);
        channels.add(silent);
        NotificationChannel timed = new NotificationChannel(TimedAlerts.CHANNEL,
                L10n.localized(context).getString(R.string.timed_alert_channel), NotificationManager.IMPORTANCE_DEFAULT);
        timed.setSound(null, null);
        timed.enableVibration(false);
        channels.add(timed);
        NotificationChannel alarm = new NotificationChannel(TimedAlerts.ALARM_CHANNEL,
                L10n.localized(context).getString(R.string.swipe_channel), NotificationManager.IMPORTANCE_HIGH);
        alarm.setSound(null, null);
        alarm.enableVibration(false);
        channels.add(alarm);
        NotificationChannel early = new NotificationChannel(EARLY_CHANNEL, tr("التنبيه المبكر"), NotificationManager.IMPORTANCE_DEFAULT);
        early.setSound(click, clickAttributes);
        channels.add(early);
        NotificationChannel reminder = new NotificationChannel(REMINDER_CHANNEL, tr("التذكيرات"), NotificationManager.IMPORTANCE_DEFAULT);
        reminder.setSound(click, clickAttributes);
        channels.add(reminder);
        NotificationChannel dhikr = new NotificationChannel(DHIKR_CHANNEL, tr("أذكار الصباح والمساء"), NotificationManager.IMPORTANCE_DEFAULT);
        dhikr.setSound(click, clickAttributes);
        channels.add(dhikr);
        NotificationChannel wake = new NotificationChannel(WAKE_CHANNEL, tr("السحور والشروق"), NotificationManager.IMPORTANCE_HIGH);
        wake.setSound(click, clickAttributes);
        channels.add(wake);
        NotificationChannel popup = new NotificationChannel(POPUP_CHANNEL, tr("شاشة الأذان"), NotificationManager.IMPORTANCE_HIGH);
        popup.setSound(null, null);
        channels.add(popup);
        NotificationChannel status = new NotificationChannel(PrayerNotifications.STATUS_CHANNEL, tr("إشعار الصلاة القادمة"), NotificationManager.IMPORTANCE_LOW);
        status.setSound(null, null);
        inheritChannelPreferences(manager, status, PrayerNotifications.LEGACY_STATUS_CHANNEL);
        status.setImportance(status.getImportance() == NotificationManager.IMPORTANCE_NONE
                ? NotificationManager.IMPORTANCE_NONE : NotificationManager.IMPORTANCE_LOW);
        status.setBypassDnd(false);
        status.enableVibration(false);
        status.setShowBadge(false);
        channels.add(status);
        inheritChannelPreferences(manager, adhan, "adhan_notification");
        inheritChannelPreferences(manager, iqama, "iqama_notification");
        inheritChannelPreferences(manager, early, "prayer_early");
        inheritChannelPreferences(manager, reminder, "hijri_reminders");
        inheritChannelPreferences(manager, wake, "sunrise_suhoor");
        inheritChannelPreferences(manager, dhikr, "preset_dhikr");
        try {
            manager.createNotificationChannels(channels);
        } catch (SecurityException | IllegalStateException | IllegalArgumentException restricted) {
            Log.w("PrayerAlerts", "Android did not accept notification channels", restricted);
        }
    }

    private static void inheritChannelPreferences(NotificationManager manager, NotificationChannel target, String oldId) {
        NotificationChannel previous = manager.getNotificationChannel(oldId);
        if (previous == null) return;
        target.setImportance(previous.getImportance());
        if (previous.getSound() == null) target.setSound(null, null);
        // DND exceptions belong to the specific channel chosen in Android settings.
        // Keep the default for new channels and never reapply an exception on registration.
        target.setShowBadge(previous.canShowBadge());
        target.setLockscreenVisibility(previous.getLockscreenVisibility());
        target.enableLights(previous.shouldShowLights());
        target.enableVibration(previous.shouldVibrate());
        long[] pattern = previous.getVibrationPattern();
        if (pattern != null) target.setVibrationPattern(pattern);
    }

    static Plan plan(AppSettings settings, LocalDate today, boolean includeNotifications, boolean widget, boolean status) {
        Plan plan = new Plan();
        ZoneId zone = settings.zone();
        if (includeNotifications) addReminders(plan.timeline, settings, today, today.plusDays(3));
        boolean fastingEnabled = includeNotifications && PresetReminders.fastingEnabled(settings);
        Map<PrayerEngine.Prayer, ZonedDateTime> previousPrayers =
                fastingEnabled ? settings.prayerTimes(today.minusDays(3)) : Map.of();
        for (int offset = -2; offset <= 3; offset++) {
            LocalDate day = today.plusDays(offset);
            Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(day);
            for (Map.Entry<PrayerEngine.Prayer, ZonedDateTime> slot : times.entrySet()) {
                PrayerEngine.Prayer prayer = slot.getKey();
                if (prayer == PrayerEngine.Prayer.SUNRISE) {
                    // Display boundary only. Sunrise alerts are scheduled independently.
                    if (widget) addWidgetEvent(plan.timeline, slot.getValue());
                    if (status) addStatusBoundary(plan.timeline, slot.getValue());
                    continue;
                }
                if (includeNotifications) addPrayerEvents(plan.timeline, settings, day, prayer, slot.getValue());
                AppSettings.MuteMode quietMode = settings.quickQuietModeFor(prayer);
                if (!prayer.isFridayPrayer(day) && quietMode != AppSettings.MuteMode.OFF) {
                    addPrayerQuiet(plan, slot.getValue(), settings.quietLeadFor(prayer),
                            settings.quietDurationFor(prayer), quietMode);
                }
                if (widget) {
                    addWidgetEvent(plan.timeline, slot.getValue());
                    if (settings.iqamaScheduledForDisplay(prayer)) {
                        int delay = settings.iqamaMinutesFor(prayer);
                        if (delay != 0) addWidgetEvent(plan.timeline, slot.getValue().plusMinutes(delay));
                    }
                }
                if (status) {
                    addStatusBoundary(plan.timeline, slot.getValue());
                    ZonedDateTime iqama = PrayerStatusWindow.iqamaAt(settings, prayer, slot.getValue());
                    if (iqama.isAfter(slot.getValue())) addStatusBoundary(plan.timeline, iqama);
                }
            }
            if (settings.quietFriday && day.getDayOfWeek() == DayOfWeek.FRIDAY) {
                ZonedDateTime friday = settings.fridayHour < 0 ? times.get(PrayerEngine.Prayer.DHUHR) :
                        day.atTime(Math.min(23, settings.fridayHour), clampMinute(settings.fridayMinute)).atZone(zone);
                addPrayerQuiet(plan, friday, settings.fridayQuietLead(), settings.fridayQuietDuration(),
                        settings.fridayQuietMode());
            }
            // The Ramadan night begins at sunset before the next displayed civil Hijri day.
            if (settings.quietTarawih && settings.isTarawihNight(day)) {
                ZonedDateTime start = times.get(PrayerEngine.Prayer.ISHA).plusMinutes(settings.tarawihStartOffset());
                addPrayerQuiet(plan, start, settings.tarawihQuietLead(), settings.tarawihQuietDuration(),
                        AppSettings.MuteMode.SILENT);
            }
            if (includeNotifications) {
                addCalendarExtras(plan.timeline, settings, day, times, previousPrayers);
            }
            if (widget && offset >= 0) addWidgetEvent(plan.timeline, day.atStartOfDay(zone));
            previousPrayers = times;
        }
        if (fastingEnabled && settings.presetFasting.anchor() != PresetReminders.FastingAnchor.CLOCK) {
            // An alert twelve hours before a previous-day prayer can appear two days before the fast.
            LocalDate day = today.plusDays(4);
            addCalendarExtras(plan.timeline, settings, day, settings.prayerTimes(day), previousPrayers);
        }
        plan.addQuietBoundaries();
        return plan;
    }

    private static void addPrayerEvents(TreeMap<Long, ArrayList<Bundle>> timeline, AppSettings settings, LocalDate day,
                                        PrayerEngine.Prayer prayer, ZonedDateTime start) {
        String key = day + "/" + prayer.name();
        String location = settings.city.isEmpty() ? "" : tr(" في ") + L10n.city(settings.city);
        String displayTime = ClockFormat.time(settings, start);
        int earlyOffset = settings.earlyOffsetFor(prayer);
        if (settings.earlyEnabledFor(prayer) && earlyOffset != 0) {
            String title = earlyOffset < 0 ? tr("اقترب موعد صلاة ") : tr("تذكير بصلاة ");
            Bundle alert = event(EARLY, key + "/early", title + tr(prayer.shortLabel(day)),
                    tr("أذان ") + tr(prayer.shortLabel(day)) + location + tr(" الساعة ") + displayTime);
            alert.putInt("prayer", prayer.ordinal());
            if (earlyOffset < 0) alert.putLong("before", epoch(start));
            add(timeline, epoch(start.plusMinutes(earlyOffset)), alert);
        }
        if (settings.toneFor(prayer) != AppSettings.Tone.OFF) {
            Bundle alert = event(ADHAN, key + "/adhan", tr("أذان ") + tr(prayer.shortLabel(day)),
                    tr("موعد صلاة ") + tr(prayer.shortLabel(day)) + location + tr(" الساعة ") + displayTime);
            alert.putInt("prayer", prayer.ordinal());
            add(timeline, epoch(start), alert);
        }
        if (settings.iqamaEnabledFor(prayer)) {
            ZonedDateTime iqama = start.plusMinutes(settings.iqamaMinutesFor(prayer));
            Bundle alert = event(IQAMA, key + "/iqama", tr("إقامة صلاة ") + tr(prayer.shortLabel(day)),
                    tr("الإقامة حسب المدة التي اخترتها، الساعة ") + ClockFormat.time(settings, iqama));
            alert.putInt("prayer", prayer.ordinal());
            add(timeline, epoch(iqama), alert);
        }
    }

    private static void addWidgetEvent(TreeMap<Long, ArrayList<Bundle>> timeline, ZonedDateTime time) {
        Bundle update = new Bundle();
        update.putInt("type", WIDGET_BOUNDARY);
        add(timeline, epoch(time), update);
    }

    private static void addStatusBoundary(TreeMap<Long, ArrayList<Bundle>> timeline, ZonedDateTime time) {
        Bundle update = new Bundle();
        update.putInt("type", STATUS_BOUNDARY);
        add(timeline, epoch(time), update);
    }

    private static void addCalendarExtras(TreeMap<Long, ArrayList<Bundle>> timeline, AppSettings settings,
            LocalDate day, Map<PrayerEngine.Prayer, ZonedDateTime> times,
            Map<PrayerEngine.Prayer, ZonedDateTime> previousPrayers) {
        for (PresetReminders.Kind kind : PresetReminders.dhikrKinds()) {
            PresetReminders.Daily preset = settings.presetDaily.get(kind);
            ZonedDateTime at = preset.time(day, settings, times);
            if (at == null) continue;
            String key = day + "/dhikr/" + kind.name();
            Bundle alert = presetEvent(key, tr(kind.alertName), ClockFormat.time(settings, at), preset.sound(), false, false);
            alert.putString("presetKind", kind.name());
            add(timeline, epoch(at), alert);
        }
        for (var slot : SunriseAlerts.Slot.values()) {
            var rule = settings.sunrise(slot);
            ZonedDateTime at = rule.time(day, settings, times);
            if (at == null) continue;
            ZonedDateTime sunrise = times.get(PrayerEngine.Prayer.SUNRISE);
            String details = tr("شروق الشمس الساعة ") + ClockFormat.time(settings, sunrise);
            Bundle alert = event(PRESET, SunriseAlerts.key(settings, day, slot), tr("تنبيه الشروق"), details);
            alert.putString("presetKind", PresetReminders.Kind.SUNRISE.name());
            alert.putString("sunriseSlot", slot.name());
            alert.putBoolean("presetWake", true);
            if (AppSettings.EARLY_NO_SOUND.equals(rule.sound())) {
                alert.putString("presetSound", AppSettings.ReminderSound.SILENT.name());
            }
            if (slot == SunriseAlerts.Slot.BEFORE) alert.putLong("presetDeadline", epoch(sunrise));
            add(timeline, epoch(at), alert);
        }
        if (!settings.suhoorAlarm && !PresetReminders.fastingEnabled(settings)) return;
        HijriEngine.Date lunar = HijriEngine.date(day, settings.calendar, settings.hijriAdjustment);
        PresetReminders.Fasting fasting = settings.presetFasting;
        String fast = fasting.reason(day, lunar);
        ZonedDateTime dawn = times.get(PrayerEngine.Prayer.FAJR);
        var suhoor = settings.whiteSuhoor;
        ZonedDateTime wakeAt = fasting.enabled() && suhoor.enabled() && !suhoor.reason(day, lunar).isEmpty()
                ? suhoor.time(day, settings, previousPrayers, dawn) : null;
        if (wakeAt != null) {
            Bundle wake = presetEvent(day + "/whiteSuhoor", tr("وقت السحور") + " · " + tr("الأيام البيض"),
                    tr("الفجر الساعة ") + ClockFormat.time(settings, dawn), suhoor.sound(), true, true);
            wake.putBoolean(PresetReminders.WHITE_SUHOOR, true);
            wake.putLong("presetDeadline", epoch(dawn));
            add(timeline, epoch(wakeAt), wake);
        }
        if (fasting.enabled() && !fast.isEmpty()) {
            ZonedDateTime at = fasting.time(day, settings, previousPrayers, dawn);
            if (at != null && !at.equals(wakeAt)) {
                Bundle alert = presetEvent(day + "/fasting", "", fast, fasting.sound(), true, false);
                alert.putLong("fastingDate", day.toEpochDay());
                // Use the fast itself, even if its reminder rings the previous evening.
                var white = PresetReminders.Fast.WHITE_DAYS;
                alert.putBoolean("whiteDays", fasting.included(white) && white.occurs(day, lunar));
                if (fasting.anchor() != PresetReminders.FastingAnchor.CLOCK) {
                    long grace = at.isEqual(dawn) ? MINUTE_MS : 0;
                    alert.putLong("presetDeadline", epoch(dawn) + grace);
                }
                add(timeline, epoch(at), alert);
            }
        }
        if (settings.suhoorAlarm && dawn != null && (lunar.month == 9 || !fast.isEmpty())
                && !dawn.plusMinutes(settings.suhoorOffset()).equals(wakeAt)) {
            int offset = settings.suhoorOffset();
            String title = tr(offset < 0 ? "وقت السحور" : "تذكير بالسحور");
            Bundle wake = event(WAKE, day + "/suhoor", title, tr("الفجر الساعة ") + ClockFormat.time(settings, dawn));
            if (offset < 0) wake.putLong("presetDeadline", epoch(dawn));
            add(timeline, epoch(dawn.plusMinutes(offset)), wake);
        }
    }

    private static String fastingTitle(Context context, LocalDate fastingDate, LocalDate notificationDate) {
        if (fastingDate.equals(notificationDate.plusDays(1))) return tr("تذكير بصيام الغد");
        int title = fastingDate.equals(notificationDate)
                ? R.string.preset_fasting_today_alert : R.string.preset_fasting_generic_alert;
        return L10n.localized(context).getString(title);
    }

    private static Bundle presetEvent(String key, String title, String body, PresetReminders.Sound sound,
                                      boolean fasting, boolean wake) {
        Bundle alert = event(PRESET, key, title, body);
        alert.putString("presetSound", sound.type().name());
        alert.putString("presetCustomSound", sound.custom());
        alert.putBoolean("presetFasting", fasting);
        alert.putBoolean("presetWake", wake);
        return alert;
    }

    private static void addReminders(TreeMap<Long, ArrayList<Bundle>> timeline, AppSettings settings,
                                     LocalDate start, LocalDate end) {
        Instant from = start.atStartOfDay(settings.zone()).toInstant().minusNanos(1);
        Instant until = end.atStartOfDay(settings.zone()).toInstant();
        for (AppSettings.Reminder reminder : settings.reminders) {
            ReminderSchedule.Occurrence occurrence = ReminderSchedule.nextOccurrence(settings, reminder, from);
            while (occurrence != null && occurrence.time().toInstant().isBefore(until)) {
                LocalDate date = occurrence.date();
                ZonedDateTime time = occurrence.time();
                LocalDate deliveryDate = time.toLocalDate();
                String label = reminder.gregorian ? DisplayFormat.gregorianLabel(deliveryDate, settings)
                        : DisplayFormat.hijriLabel(reminder.date(deliveryDate, settings));
                add(timeline, epoch(time), event(REMINDER, reminderKey(reminder, date),
                        reminder.title.isEmpty() ? tr("تذكير") : reminder.title, label + " • " + ClockFormat.time(settings, time)));
                occurrence = ReminderSchedule.nextOccurrence(settings, reminder, time.toInstant());
            }
        }
    }

    private static AppSettings.Reminder currentReminder(AppSettings settings, String key, long at) {
        int end = key.lastIndexOf('/');
        if (end <= "hijri/".length()) return null;
        String id = key.substring("hijri/".length(), end);
        Instant before = Instant.ofEpochMilli(at).minusNanos(1);
        for (AppSettings.Reminder reminder : settings.reminders) {
            if (!id.equals(reminder.id)) continue;
            ReminderSchedule.Occurrence next = ReminderSchedule.nextOccurrence(settings, reminder, before);
            if (next != null && epoch(next.time()) == at && key.equals(reminderKey(reminder, next.date()))) return reminder;
        }
        return null;
    }

    private static String reminderKey(AppSettings.Reminder reminder, LocalDate date) {
        // Keep the deduplication key on the recurrence date even when a prayer offset crosses midnight.
        return "hijri/" + reminder.id + "/" + date;
    }

    private static void addPrayerQuiet(Plan plan, ZonedDateTime time, int lead, int duration, AppSettings.MuteMode mode) {
        if (time == null || duration <= 0) return;
        ZonedDateTime start = time.minusMinutes(lead);
        plan.addQuiet(start, start.plusMinutes(duration), mode);
    }

    private static int clampMinute(int minute) {
        return Math.max(0, Math.min(59, minute));
    }

    private static long epoch(ZonedDateTime time) {
        return time.toInstant().toEpochMilli();
    }

    private static Bundle event(int type, String key, String title, String body) {
        Bundle result = new Bundle();
        result.putInt("type", type);
        result.putString("key", key);
        result.putString("title", title);
        result.putString("body", body);
        return result;
    }

    private static void add(TreeMap<Long, ArrayList<Bundle>> timeline, long at, Bundle event) {
        timeline.computeIfAbsent(at, ignored -> new ArrayList<>()).add(event);
    }

    private static boolean includes(List<Bundle> events, int type) {
        for (Bundle event : events) {
            if (event.getInt("type") == type) return true;
        }
        return false;
    }

    static Boolean quietBoundaryTarget(List<Bundle> events) {
        for (Bundle event : events) {
            if (event.getInt("type") == QUIET_BOUNDARY && event.containsKey("quietActive")) {
                return event.getBoolean("quietActive");
            }
        }
        return null;
    }

    private static boolean hasPresetWakeup(List<Bundle> events) {
        for (Bundle event : events) {
            if (event.getBoolean("presetWake")
                    && !AppSettings.ReminderSound.SILENT.name().equals(event.getString("presetSound"))) return true;
        }
        return false;
    }

    static final class Plan {
        final TreeMap<Long, ArrayList<Bundle>> timeline = new TreeMap<>();
        final List<QuietWindow> quietWindows = new ArrayList<>();

        void addQuiet(ZonedDateTime start, ZonedDateTime end, AppSettings.MuteMode mode) {
            if (mode != AppSettings.MuteMode.OFF && end.isAfter(start)) {
                quietWindows.add(new QuietWindow(epoch(start), epoch(end), mode));
            }
        }

        void addQuietBoundaries() {
            for (QuietWindow window : quietWindows) {
                for (long boundary : new long[]{window.start, window.end}) {
                    AppSettings.MuteMode before = quietModeAt(boundary - 1);
                    AppSettings.MuteMode at = quietModeAt(boundary);
                    if (before == at) continue;

                    ArrayList<Bundle> events = timeline.computeIfAbsent(boundary, ignored -> new ArrayList<>());
                    if (includes(events, QUIET_BOUNDARY)) continue;
                    Bundle boundaryEvent = event(QUIET_BOUNDARY, "", "", "");
                    // Only actual entry/exit from quiet mode has a start/end sound.
                    // VIBRATE <-> SILENT still needs resynchronization, but no false boundary cue.
                    if (at == AppSettings.MuteMode.DND) {
                        timeline.computeIfAbsent(boundary - DND_LEAD_MS, ignored -> new ArrayList<>())
                                .add(event(DND_WARNING, "", "", ""));
                    } else if (before != AppSettings.MuteMode.DND
                            && (before == AppSettings.MuteMode.OFF) != (at == AppSettings.MuteMode.OFF)) {
                        boundaryEvent.putBoolean("quietActive", at != AppSettings.MuteMode.OFF);
                    }
                    events.add(boundaryEvent);
                }
            }
        }

        QuietCueType transitionCue(List<Bundle> events, long at, long now, boolean quiet, boolean releasedDnd) {
            if (now < at - 1_000L || now - at >= 5 * MINUTE_MS) return null;
            if (includes(events, DND_WARNING) && now < at + DND_LEAD_MS
                    && quietModeAt(at + DND_LEAD_MS - 1) != AppSettings.MuteMode.DND
                    && quietModeAt(at + DND_LEAD_MS) == AppSettings.MuteMode.DND) {
                return QuietCueType.BEFORE_DND;
            }
            if (!includes(events, QUIET_BOUNDARY)) return null;
            var before = quietModeAt(at - 1);
            var after = quietModeAt(at);
            if (before == after || after == AppSettings.MuteMode.DND) return null;
            if (before == AppSettings.MuteMode.DND) return releasedDnd ? QuietCueType.AFTER_DND : null;
            Boolean target = quietBoundaryTarget(events);
            if (target == null || target != quiet || target != (after != AppSettings.MuteMode.OFF)) return null;
            return target ? QuietCueType.START : QuietCueType.END;
        }

        boolean isQuietAt(long time) {
            return quietModeAt(time) != AppSettings.MuteMode.OFF;
        }

        AppSettings.MuteMode quietModeAt(long time) {
            AppSettings.MuteMode selected = AppSettings.MuteMode.OFF;
            for (QuietWindow window : quietWindows) {
                if (time < window.start || time >= window.end) continue;
                if (window.mode == AppSettings.MuteMode.DND) return AppSettings.MuteMode.DND;
                if (window.mode == AppSettings.MuteMode.SILENT || selected == AppSettings.MuteMode.OFF) {
                    selected = window.mode;
                }
            }
            return selected;
        }

        long quietSafetyCheck(long time) {
            long end = quietEnd(time);
            // Give the actual boundary alarm first chance to restore the phone and
            // play the exit cue. This backup only recovers a missed boundary.
            return end == 0 ? 0 : end + 10_000L;
        }

        long quietEnd(long time) {
            long end = time;
            boolean advanced;
            do {
                advanced = false;
                for (QuietWindow window : quietWindows) {
                    if (window.start <= end && window.end > end) {
                        end = window.end;
                        advanced = true;
                    }
                }
            } while (advanced);
            return end > time ? end : 0;
        }
    }

    private static final class QuietWindow {
        final long start;
        final long end;
        final AppSettings.MuteMode mode;

        QuietWindow(long start, long end, AppSettings.MuteMode mode) {
            this.start = start;
            this.end = end;
            this.mode = mode;
        }
    }
}
