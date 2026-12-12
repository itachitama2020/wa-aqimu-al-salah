package com.awqat.masjid;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

/** Card preferences. Hidden reminders continue to follow their stored schedule. */
final class ReminderVisibility {
    enum Preset { FASTING, DAILY }

    private final Set<String> personal = new LinkedHashSet<>();
    private final Set<Preset> presets = EnumSet.noneOf(Preset.class);
    private final EnumSet<PresetReminders.Kind> pausedDailyRules = EnumSet.noneOf(PresetReminders.Kind.class);

    boolean isHidden(String id) { return personal.contains(id); }
    boolean isHidden(Preset preset) { return presets.contains(preset); }
    boolean hasHiddenCards() { return !personal.isEmpty() || !presets.isEmpty(); }

    void setHidden(String id, boolean hidden) {
        if (hidden) personal.add(id);
        else personal.remove(id);
    }

    void setHidden(Preset preset, boolean hidden) {
        if (hidden) presets.add(preset);
        else presets.remove(preset);
    }

    void rememberDailyRules(Set<PresetReminders.Kind> rules) {
        pausedDailyRules.clear();
        pausedDailyRules.addAll(rules);
    }

    Set<PresetReminders.Kind> rememberedDailyRules() { return pausedDailyRules.clone(); }

    String encode() {
        try {
            JSONObject value = new JSONObject().put("personal", new JSONArray(personal));
            JSONArray presetNames = new JSONArray();
            for (Preset preset : presets) presetNames.put(preset.name());
            JSONArray dailyNames = new JSONArray();
            for (PresetReminders.Kind kind : pausedDailyRules) dailyNames.put(kind.name());
            return value.put("presets", presetNames).put("pausedDaily", dailyNames).toString();
        } catch (JSONException invalid) {
            throw new IllegalStateException("Could not save reminder visibility", invalid);
        }
    }

    static ReminderVisibility decode(String stored) {
        ReminderVisibility result = new ReminderVisibility();
        try {
            JSONObject value = new JSONObject(stored);
            JSONArray ids = value.optJSONArray("personal");
            if (ids != null) for (int index = 0; index < ids.length(); index++) {
                if (ids.opt(index) instanceof String id && !id.isEmpty()) result.personal.add(id);
            }
            JSONArray names = value.optJSONArray("presets");
            if (names != null) for (int index = 0; index < names.length(); index++) {
                var preset = AppSettings.readEnum(Preset.class, names.optString(index), null);
                if (preset != null) result.presets.add(preset);
            }
            JSONArray daily = value.optJSONArray("pausedDaily");
            if (daily != null) for (int index = 0; index < daily.length(); index++) {
                var kind = AppSettings.readEnum(PresetReminders.Kind.class, daily.optString(index), null);
                if (kind != null) result.pausedDailyRules.add(kind);
            }
        } catch (JSONException malformed) {
            Log.w("AwqatSettings", "Could not read reminder visibility preferences");
        }
        return result;
    }
}
