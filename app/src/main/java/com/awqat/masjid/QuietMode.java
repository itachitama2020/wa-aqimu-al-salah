package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.app.NotificationManager.Policy;
import android.service.notification.ZenPolicy;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.service.notification.Condition;
import android.util.Log;

import java.util.Map;

final class QuietMode {
    private static final String STORE = "prayer_quiet_state";
    private static final String NAME = "صمت أوقات الصلاة";

    private QuietMode() {}

    static synchronized boolean setActive(Context context, boolean active) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        try {
            if (!manager.isNotificationPolicyAccessGranted()) return false;
            SharedPreferences state = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
            boolean applied;
            if (Build.VERSION.SDK_INT >= 29) {
                clearLegacyFilter(manager, state);
                applied = setRuleActive(context, manager, state, active);
            } else {
                setLegacyFilter(manager, state, active);
                applied = active && manager.getCurrentInterruptionFilter() == legacyFilter();
            }
            return applied;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException error) {
            Log.w("PrayerQuiet", "Could not update the prayer Do Not Disturb rule", error);
            return false;
        }
    }

    private static boolean setRuleActive(Context context, NotificationManager manager, SharedPreferences state, boolean active) {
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
                    alarmSafePolicy(), NotificationManager.INTERRUPTION_FILTER_PRIORITY, true);
            ruleId = manager.addAutomaticZenRule(rule);
        }
        if (ruleId == null || !rule.isEnabled()) return false;
        rule.setZenPolicy(alarmSafePolicy());
        rule.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
        if (!manager.updateAutomaticZenRule(ruleId, rule)) return false;
        state.edit().putString("ruleId", ruleId).apply();
        manager.setAutomaticZenRuleState(ruleId,
                new Condition(conditionId, tr(NAME), active ? Condition.STATE_TRUE : Condition.STATE_FALSE));
        return active;
    }

    private static void setLegacyFilter(NotificationManager manager, SharedPreferences state, boolean active) {
        if (!active) {
            clearLegacyFilter(manager, state);
            return;
        }
        if (state.contains("legacyPrevious")) return;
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
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                manager.setNotificationPolicy(new Policy(Policy.PRIORITY_CATEGORY_ALARMS,
                        Policy.PRIORITY_SENDERS_ANY, Policy.PRIORITY_SENDERS_ANY,
                        previousPolicy == null ? 0 : previousPolicy.suppressedVisualEffects));
            }
            manager.setInterruptionFilter(legacyFilter());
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

    private static ZenPolicy alarmSafePolicy() {
        return new ZenPolicy.Builder().disallowAllSounds().allowAlarms(true).build();
    }

    private static int legacyFilter() {
        return NotificationManager.INTERRUPTION_FILTER_PRIORITY;
    }
}
