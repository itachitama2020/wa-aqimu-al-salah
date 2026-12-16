package com.awqat.masjid;

import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.app.NotificationManager.Policy;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Vibrator;
import android.service.notification.Condition;
import android.util.Log;

final class QuietMode {
    private static final String STORE = "prayer_quiet_state";
    private static final String FRIDAY_DND = "fridayDndActive";
    private static final String WINDOW_ACTIVE = "ringerWindowActive";
    private static final String OLD_RULE_REMOVED = "oldPrayerRuleRemoved";

    private QuietMode() {}

    static boolean ownsDnd(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getBoolean(FRIDAY_DND, false);
    }

    static synchronized boolean setActive(Context context, AppSettings.MuteMode mode) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        if (audio == null || notifications == null) return false;
        SharedPreferences state = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        try {
            removeOldPrayerDnd(context, notifications, state);
        } catch (RuntimeException migrationFailed) {
            Log.w("PrayerQuiet", "Could not remove the old prayer mode", migrationFailed);
        }
        try {
            boolean wasActive = state.getBoolean(WINDOW_ACTIVE, false) || state.contains("ringerApplied");
            if (mode == AppSettings.MuteMode.DND) {
                // A Friday window can start during a different prayer's ringer window.
                if (wasActive && notifications.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL
                        && changeRingerMode(audio, notifications, AudioManager.RINGER_MODE_NORMAL)) {
                    clearRingerWindow(state);
                }
                return enterFridayDnd(notifications, state);
            }
            boolean leftDnd = leaveFridayDnd(notifications, state);
            if (mode == AppSettings.MuteMode.OFF && !wasActive) return leftDnd;
            if (audio.isVolumeFixed()) return false;
            if (notifications.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) {
                if (mode == AppSettings.MuteMode.OFF) clearRingerWindow(state);
                return false;
            }

            Vibrator vibrator = context.getSystemService(Vibrator.class);
            if (mode == AppSettings.MuteMode.VIBRATE && (vibrator == null || !vibrator.hasVibrator())) return false;
            int target = switch (mode) {
                case OFF -> AudioManager.RINGER_MODE_NORMAL;
                case DND -> throw new IllegalStateException("DND is not a ringer mode");
                case SILENT -> AudioManager.RINGER_MODE_SILENT;
                case VIBRATE -> AudioManager.RINGER_MODE_VIBRATE;
            };
            if (mode != AppSettings.MuteMode.OFF && !wasActive
                    && !state.edit().putBoolean(WINDOW_ACTIVE, true).commit()) return false;
            boolean applied = changeRingerMode(audio, notifications, target);
            if (mode == AppSettings.MuteMode.OFF ? applied : !applied && !wasActive) clearRingerWindow(state);
            return applied;
        } catch (RuntimeException rejected) {
            Log.w("PrayerQuiet", "Could not change the phone sound mode", rejected);
            return false;
        }
    }

    private static boolean enterFridayDnd(NotificationManager manager, SharedPreferences state) {
        if (!manager.isNotificationPolicyAccessGranted()) return false;
        int filter = manager.getCurrentInterruptionFilter();
        // Never take ownership of a mode started by the user or another app.
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            return filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
        }
        if (state.getBoolean(FRIDAY_DND, false)) return false; // User turned it off mid-window.
        if (!state.edit().putBoolean(FRIDAY_DND, true).commit()) return false;
        try {
            manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            return true;
        } catch (RuntimeException rejected) {
            state.edit().remove(FRIDAY_DND).apply();
            throw rejected;
        }
    }

    private static boolean leaveFridayDnd(NotificationManager manager, SharedPreferences state) {
        if (!state.getBoolean(FRIDAY_DND, false) || !manager.isNotificationPolicyAccessGranted()) return false;
        // Android 15+ releases only this app's implicit rule. On older devices avoid
        // undoing an intervening change to the global filter.
        boolean owned = Build.VERSION.SDK_INT >= 35
                || manager.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_PRIORITY;
        if (owned) manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
        state.edit().remove(FRIDAY_DND).apply();
        return owned;
    }

    private static void clearRingerWindow(SharedPreferences state) {
        state.edit().remove(WINDOW_ACTIVE).remove("ringerApplied").remove("ringerPrevious")
                .remove("ringerUserOverride").apply();
    }

    private static boolean changeRingerMode(AudioManager audio, NotificationManager notifications, int target) {
        int before = audio.getRingerMode();
        if (before == target) return true;
        try {
            audio.setRingerMode(target);
            int current = audio.getRingerMode();
            int filter = notifications.getCurrentInterruptionFilter();
            if (filter == NotificationManager.INTERRUPTION_FILTER_ALL) return current == target;

            // Some Android implementations couple the public ringtone change to a Zen transition.
            // Undo our own silent transition through the sound API and leave other modes alone.
            if (target == AudioManager.RINGER_MODE_SILENT && current == target
                    && filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                audio.setRingerMode(before);
            }
        } catch (RuntimeException rejected) {
            Log.w("PrayerQuiet", "Android did not accept the requested sound mode", rejected);
        }
        return false;
    }

    private static void removeOldPrayerDnd(Context context, NotificationManager manager, SharedPreferences state) {
        if (state.getBoolean(OLD_RULE_REMOVED, false) || !manager.isNotificationPolicyAccessGranted()) return;
        if (Build.VERSION.SDK_INT >= 29) {
            Uri conditionId = Condition.newId(context).appendPath("prayer-quiet").build();
            ComponentName configuration = new ComponentName(context, MainActivity.class);
            boolean removed = true;
            for (var entry : manager.getAutomaticZenRules().entrySet()) {
                AutomaticZenRule rule = entry.getValue();
                if (!conditionId.equals(rule.getConditionId())
                        || !configuration.equals(rule.getConfigurationActivity())) continue;
                if (!manager.removeAutomaticZenRule(entry.getKey())) removed = false;
            }
            if (!removed) return;
        } else {
            restoreOldGlobalPolicy(manager, state);
        }
        state.edit().putBoolean(OLD_RULE_REMOVED, true)
                .remove("ruleId").remove("ruleMode").remove("conditionActive").remove("legacyMode")
                .remove("legacyPrevious").remove("legacyPolicyCategories").remove("legacyPolicyCallSenders")
                .remove("legacyPolicyMessageSenders").remove("legacyPolicyVisuals").apply();
    }

    private static void restoreOldGlobalPolicy(NotificationManager manager, SharedPreferences state) {
        int previous = state.getInt("legacyPrevious", NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
        if (previous == NotificationManager.INTERRUPTION_FILTER_UNKNOWN || !state.contains("legacyMode")
                || manager.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_PRIORITY) return;
        Policy current = manager.getNotificationPolicy();
        int expected = Policy.PRIORITY_CATEGORY_ALARMS;
        if (AppSettings.MuteMode.VIBRATE.name().equals(state.getString("legacyMode", ""))) {
            expected |= Policy.PRIORITY_CATEGORY_CALLS | Policy.PRIORITY_CATEGORY_MESSAGES
                    | Policy.PRIORITY_CATEGORY_EVENTS | Policy.PRIORITY_CATEGORY_REMINDERS
                    | Policy.PRIORITY_CATEGORY_REPEAT_CALLERS;
        }
        if (current == null || current.priorityCategories != expected
                || current.priorityCallSenders != Policy.PRIORITY_SENDERS_ANY
                || current.priorityMessageSenders != Policy.PRIORITY_SENDERS_ANY) return;
        if (state.contains("legacyPolicyCategories")) {
            manager.setNotificationPolicy(new Policy(state.getInt("legacyPolicyCategories", 0),
                    state.getInt("legacyPolicyCallSenders", Policy.PRIORITY_SENDERS_ANY),
                    state.getInt("legacyPolicyMessageSenders", Policy.PRIORITY_SENDERS_ANY),
                    state.getInt("legacyPolicyVisuals", 0)));
        }
        manager.setInterruptionFilter(previous);
    }
}
