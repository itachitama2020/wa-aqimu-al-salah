package com.awqat.masjid;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

/** Presentation-only preferences for reminder cards. The scheduler uses all reminder definitions. */
final class ReminderVisibility {
    enum Preset { FASTING, DAILY }

    private final Set<String> personal = new LinkedHashSet<>();
    private final Set<Preset> presets = EnumSet.noneOf(Preset.class);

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

    String encode() {
        try {
            JSONObject value = new JSONObject().put("personal", new JSONArray(personal));
            JSONArray presetNames = new JSONArray();
            for (Preset preset : presets) presetNames.put(preset.name());
            return value.put("presets", presetNames).toString();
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
        } catch (JSONException malformed) {
            Log.w("AwqatSettings", "Could not read reminder visibility preferences");
        }
        return result;
    }
}
