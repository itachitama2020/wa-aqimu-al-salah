package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.app.NotificationManager.Policy;
import android.media.AudioManager;
import android.service.notification.ZenPolicy;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.service.notification.Condition;
import android.util.Log;

import java.util.Map;
import java.util.Objects;

final class QuietMode {
    private static final String STORE = "prayer_quiet_state";
    private static final String NAME = "صمت أوقات الصلاة";

    private QuietMode() {}

    static synchronized boolean setActive(Context context, boolean active) {
        return setActive(context, active ? AppSettings.MuteMode.SILENT : AppSettings.MuteMode.OFF);
    }

    static synchronized boolean setActive(Context context, AppSettings.MuteMode mode) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        try {
            if (!manager.isNotificationPolicyAccessGranted()) return false;
            SharedPreferences state = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
            boolean active = mode != AppSettings.MuteMode.OFF;
            if (!active) {
                boolean applied = Build.VERSION.SDK_INT >= 29
                        ? setRuleActive(context, manager, state, AppSettings.MuteMode.OFF)
                        : clearLegacyAndCheck(context, manager, state);
                restoreRingerMode(context, state);
                return applied;
            }

            if (mode == AppSettings.MuteMode.VIBRATE) {
                // Keep the safe alarm-only policy until Android confirms vibration mode.
                if (isRingerMode(context, AudioManager.RINGER_MODE_VIBRATE)) {
                    boolean applied = applyQuietPolicy(context, manager, state, AppSettings.MuteMode.VIBRATE);
                    if (!applied) return false;
                    return applyRingerMode(context, state, mode);
                }
                boolean safePolicyApplied = applyQuietPolicy(context, manager, state, AppSettings.MuteMode.SILENT);
                if (!safePolicyApplied) return false;
                boolean ringerReady = applyRingerMode(context, state, mode);
                if (ringerReady) applyQuietPolicy(context, manager, state, mode);
                return true;
            }

            boolean applied = applyQuietPolicy(context, manager, state, AppSettings.MuteMode.SILENT);
            if (!applied) return false;
            applyRingerMode(context, state, AppSettings.MuteMode.SILENT);
            return true;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException error) {
            Log.w("PrayerQuiet", "Could not update the prayer Do Not Disturb rule", error);
            return false;
        }
    }

    private static boolean applyQuietPolicy(Context context, NotificationManager manager, SharedPreferences state,
                                            AppSettings.MuteMode mode) {
        if (Build.VERSION.SDK_INT >= 29) {
            clearLegacyFilter(manager, state);
            return setRuleActive(context, manager, state, mode);
        }
        setLegacyFilter(manager, state, mode);
        return manager.getCurrentInterruptionFilter() == legacyFilter();
    }

    private static boolean clearLegacyAndCheck(Context context, NotificationManager manager, SharedPreferences state) {
        boolean wasActive = state.contains("legacyPrevious")
                && manager.getCurrentInterruptionFilter() == legacyFilter();
        int previousFilter = state.getInt("legacyPrevious", NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
        Policy previousPolicy = previousPolicy(state);
        clearLegacyFilter(manager, state);
        restoreRingerMode(context, state);
        if (wasActive && previousFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
            if (previousPolicy != null) manager.setNotificationPolicy(previousPolicy);
            manager.setInterruptionFilter(previousFilter);
        }
        return wasActive;
    }

    private static Policy previousPolicy(SharedPreferences state) {
        if (!state.contains("legacyPolicyCategories")) return null;
        return new Policy(state.getInt("legacyPolicyCategories", 0),
                state.getInt("legacyPolicyCallSenders", Policy.PRIORITY_SENDERS_ANY),
                state.getInt("legacyPolicyMessageSenders", Policy.PRIORITY_SENDERS_ANY),
                state.getInt("legacyPolicyVisuals", 0));
    }

    private static boolean setRuleActive(Context context, NotificationManager manager, SharedPreferences state,
                                         AppSettings.MuteMode mode) {
        boolean active = mode != AppSettings.MuteMode.OFF;
        Uri conditionId = Condition.newId(context).appendPath("prayer-quiet").build();
        String ruleId = state.getString("ruleId", null);
        AutomaticZenRule rule = ruleId == null ? null : manager.getAutomaticZenRule(ruleId);
        if (rule == null) {
            for (Map.Entry<String, AutomaticZenRule> entry : manager.getAutomaticZenRules().entrySet()) {
                if (!conditionId.equals(entry.getValue().getConditionId())) continue;
                ruleId = entry.getKey();
                rule = entry.getValue();
                break;
            }
        }
        if (rule == null) {
            if (!active) return false;
            rule = new AutomaticZenRule(tr(NAME), null, new ComponentName(context, MainActivity.class), conditionId,
                    policy(mode), NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            ruleId = manager.addAutomaticZenRule(rule);
        }
        if (ruleId == null || !rule.isEnabled()) return false;
        boolean ruleAlreadyConfigured = ruleId.equals(state.getString("ruleId", null))
                && mode.name().equals(state.getString("ruleMode", null))
                && rule.getInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_PRIORITY
                && Objects.equals(rule.getZenPolicy(), policy(mode));
        if (!ruleAlreadyConfigured) {
            rule.setZenPolicy(policy(mode));
            rule.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            if (!manager.updateAutomaticZenRule(ruleId, rule)) return false;
        }
        state.edit().putString("ruleId", ruleId).apply();
        if (!state.contains("conditionActive") || state.getBoolean("conditionActive", false) != active) {
            manager.setAutomaticZenRuleState(ruleId,
                    new Condition(conditionId, tr(NAME), active ? Condition.STATE_TRUE : Condition.STATE_FALSE));
            state.edit().putBoolean("conditionActive", active).apply();
        }
        state.edit().putString("ruleMode", mode.name()).apply();
        return active;
    }

    private static void setLegacyFilter(NotificationManager manager, SharedPreferences state, AppSettings.MuteMode mode) {
        boolean active = mode != AppSettings.MuteMode.OFF;
        if (!active) {
            clearLegacyFilter(manager, state);
            return;
        }
        if (!state.contains("legacyPrevious")) {
            int previous = manager.getCurrentInterruptionFilter();
            if (previous == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return;
            SharedPreferences.Editor saved = state.edit().putInt("legacyPrevious", previous);
            Policy previousPolicy = manager.getNotificationPolicy();
            if (Build.VERSION.SDK_INT >= 28 && previousPolicy != null) {
                saved.putInt("legacyPolicyCategories", previousPolicy.priorityCategories)
                        .putInt("legacyPolicyCallSenders", previousPolicy.priorityCallSenders)
                        .putInt("legacyPolicyMessageSenders", previousPolicy.priorityMessageSenders)
                        .putInt("legacyPolicyVisuals", previousPolicy.suppressedVisualEffects);
            }
            if (!saved.commit()) {
                state.edit().remove("legacyPrevious").apply();
                Log.w("PrayerQuiet", "Could not save the prior Do Not Disturb state");
                return;
            }
        }
        try {
            Policy currentPolicy = manager.getNotificationPolicy();
            Policy desiredPolicy = legacyPolicy(mode, currentPolicy);
            if (manager.getCurrentInterruptionFilter() != legacyFilter()
                    || !samePolicy(currentPolicy, desiredPolicy)) {
                manager.setNotificationPolicy(desiredPolicy);
                manager.setInterruptionFilter(legacyFilter());
            }
            state.edit().putString("legacyMode", mode.name()).apply();
        } catch (RuntimeException error) {
            int current = manager.getCurrentInterruptionFilter();
            if (current != legacyFilter()) {
                restoreLegacyPolicy(manager, state);
                clearLegacySnapshot(state);
            }
            throw error;
        }
    }

    private static void clearLegacyFilter(NotificationManager manager, SharedPreferences state) {
        int previous = state.getInt("legacyPrevious", NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
        if (previous == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return;
        if (Build.VERSION.SDK_INT < 35 && manager.getCurrentInterruptionFilter() == legacyFilter()) {
            restoreLegacyPolicy(manager, state);
            manager.setInterruptionFilter(previous);
        }
        clearLegacySnapshot(state);
    }

    private static void restoreLegacyPolicy(NotificationManager manager, SharedPreferences state) {
        if (Build.VERSION.SDK_INT >= 28 && state.contains("legacyPolicyCategories")) {
            manager.setNotificationPolicy(new Policy(
                    state.getInt("legacyPolicyCategories", 0),
                    state.getInt("legacyPolicyCallSenders", Policy.PRIORITY_SENDERS_ANY),
                    state.getInt("legacyPolicyMessageSenders", Policy.PRIORITY_SENDERS_ANY),
                    state.getInt("legacyPolicyVisuals", 0)));
        }
    }

    private static void clearLegacySnapshot(SharedPreferences state) {
        state.edit().remove("legacyPrevious").remove("legacyPolicyCategories")
                .remove("legacyPolicyCallSenders").remove("legacyPolicyMessageSenders")
                .remove("legacyPolicyVisuals").apply();
    }

    private static Policy legacyPolicy(AppSettings.MuteMode mode, Policy previousPolicy) {
        int categories = Policy.PRIORITY_CATEGORY_ALARMS;
        if (mode == AppSettings.MuteMode.VIBRATE) {
            categories |= Policy.PRIORITY_CATEGORY_CALLS | Policy.PRIORITY_CATEGORY_MESSAGES
                    | Policy.PRIORITY_CATEGORY_EVENTS | Policy.PRIORITY_CATEGORY_REMINDERS
                    | Policy.PRIORITY_CATEGORY_REPEAT_CALLERS;
            if (Build.VERSION.SDK_INT >= 30) categories |= Policy.PRIORITY_CATEGORY_CONVERSATIONS;
        }
        int visuals = previousPolicy == null ? 0 : previousPolicy.suppressedVisualEffects;
        if (Build.VERSION.SDK_INT >= 30) {
            return new Policy(categories, Policy.PRIORITY_SENDERS_ANY, Policy.PRIORITY_SENDERS_ANY, visuals,
                    mode == AppSettings.MuteMode.VIBRATE ? Policy.CONVERSATION_SENDERS_ANYONE
                            : Policy.CONVERSATION_SENDERS_NONE);
        }
        return new Policy(categories, Policy.PRIORITY_SENDERS_ANY, Policy.PRIORITY_SENDERS_ANY, visuals);
    }

    private static boolean samePolicy(Policy left, Policy right) {
        return left != null && right != null
                && left.priorityCategories == right.priorityCategories
                && left.priorityCallSenders == right.priorityCallSenders
                && left.priorityMessageSenders == right.priorityMessageSenders
                && left.suppressedVisualEffects == right.suppressedVisualEffects;
    }

    private static ZenPolicy policy(AppSettings.MuteMode mode) {
        ZenPolicy.Builder builder = new ZenPolicy.Builder().disallowAllSounds().allowAlarms(true);
        if (mode == AppSettings.MuteMode.VIBRATE) {
            builder.allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
                    .allowMessages(ZenPolicy.PEOPLE_TYPE_ANYONE)
                    .allowEvents(true)
                    .allowReminders(true)
                    .allowRepeatCallers(true);
            if (Build.VERSION.SDK_INT >= 30) builder.allowConversations(ZenPolicy.CONVERSATION_SENDERS_ANYONE);
        }
        return builder.build();
    }

    private static boolean applyRingerMode(Context context, SharedPreferences state, AppSettings.MuteMode mode) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null) return false;
        if (!state.contains("ringerPrevious")) {
            int previous = audio.getRingerMode();
            if (!state.edit().putInt("ringerPrevious", previous).commit()) {
                Log.w("PrayerQuiet", "Could not save the prior ringer mode");
                return false;
            }
        }
        int target = mode == AppSettings.MuteMode.VIBRATE
                ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_SILENT;
        if (state.getBoolean("ringerUserOverride", false)) return audio.getRingerMode() == target;
        int lastApplied = state.getInt("ringerApplied", Integer.MIN_VALUE);
        if (lastApplied != Integer.MIN_VALUE && audio.getRingerMode() != lastApplied) {
            state.edit().putBoolean("ringerUserOverride", true).apply();
            return audio.getRingerMode() == target;
        }
        try {
            if (audio.getRingerMode() != target) audio.setRingerMode(target);
            boolean applied = audio.getRingerMode() == target;
            if (applied) state.edit().putInt("ringerApplied", target).apply();
            return applied;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException error) {
            Log.w("PrayerQuiet", "Could not apply the selected ringer mode", error);
            return false;
        }
    }

    private static void restoreRingerMode(Context context, SharedPreferences state) {
        if (!state.contains("ringerPrevious")) return;
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null) return;
        int previous = state.getInt("ringerPrevious", AudioManager.RINGER_MODE_NORMAL);
        try {
            int applied = state.getInt("ringerApplied", Integer.MIN_VALUE);
            // Restore only if the phone still has the ringer mode this app last applied.
            // A different current mode means the user changed it while the quiet window was active.
            if (applied != Integer.MIN_VALUE && audio.getRingerMode() == applied && applied != previous) {
                audio.setRingerMode(previous);
            }
            if (applied == Integer.MIN_VALUE || audio.getRingerMode() != applied
                    || audio.getRingerMode() == previous) {
                state.edit().remove("ringerPrevious").remove("ringerApplied")
                        .remove("ringerUserOverride").apply();
            }
        } catch (SecurityException | IllegalArgumentException | IllegalStateException error) {
            Log.w("PrayerQuiet", "Could not restore the previous ringer mode", error);
        }
    }

    private static boolean isRingerMode(Context context, int mode) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        return audio != null && audio.getRingerMode() == mode;
    }

    private static int legacyFilter() {
        return NotificationManager.INTERRUPTION_FILTER_PRIORITY;
    }
}
