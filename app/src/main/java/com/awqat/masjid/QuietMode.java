package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.AutomaticZenRule;
import android.app.NotificationManager;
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

    static boolean setActive(Context context, boolean active) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        try {
            if (!manager.isNotificationPolicyAccessGranted()) return false;
            SharedPreferences state = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
            if (Build.VERSION.SDK_INT >= 29) {
                clearLegacyFilter(manager, state);
                return setRuleActive(context, manager, state, active);
            } else {
                setLegacyFilter(manager, state, active);
                return active && manager.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_NONE;
            }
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
                    null, NotificationManager.INTERRUPTION_FILTER_NONE, true);
            ruleId = manager.addAutomaticZenRule(rule);
        }
        if (ruleId == null || !rule.isEnabled()) return false;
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
        if (!state.edit().putInt("legacyPrevious", previous).commit()) {
            state.edit().remove("legacyPrevious").apply();
            Log.w("PrayerQuiet", "Could not save the prior Do Not Disturb state");
            return;
        }
        try {
            manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE);
        } catch (RuntimeException error) {
            int current = manager.getCurrentInterruptionFilter();
            if (current != NotificationManager.INTERRUPTION_FILTER_UNKNOWN && current != NotificationManager.INTERRUPTION_FILTER_NONE) {
                state.edit().remove("legacyPrevious").apply();
            }
            throw error;
        }
    }

    private static void clearLegacyFilter(NotificationManager manager, SharedPreferences state) {
        int previous = state.getInt("legacyPrevious", NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
        if (previous == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return;
        if (Build.VERSION.SDK_INT < 35 && manager.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_NONE) {
            manager.setInterruptionFilter(previous);
        }
        state.edit().remove("legacyPrevious").apply();
    }
}
