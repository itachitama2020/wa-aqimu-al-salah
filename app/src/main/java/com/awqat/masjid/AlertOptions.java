package com.awqat.masjid;

import org.json.JSONException;
import org.json.JSONObject;

/** Playback and snooze controls for one scheduled alert. */
record AlertOptions(int durationMinutes, int snoozeMinutes, int snoozeCount, int fadeSeconds) {
    static final int MIN_MINUTES = 1;
    static final int MAX_MINUTES = 60;
    static final int UNLIMITED = 0;
    static final AlertOptions LEGACY = new AlertOptions(0, 5, 3, 0);
    static final AlertOptions DEFAULT = new AlertOptions(1, 5, 3, 0);
    private static final String DURATION = "durationMinutes";
    private static final String SNOOZE = "snoozeMinutes";
    private static final String COUNT = "snoozeCount";
    private static final String FADE = "fadeSeconds";

    AlertOptions {
        durationMinutes = bound(0, durationMinutes);
        snoozeMinutes = bound(MIN_MINUTES, snoozeMinutes);
        if (snoozeCount != UNLIMITED && snoozeCount != 3 && snoozeCount != 5 && snoozeCount != 10) snoozeCount = 3;
        fadeSeconds = fadeSeconds <= 0 ? 0 : AppSettings.clampFadeSeconds(fadeSeconds);
    }

    private static int bound(int minimum, int value) {
        return Math.max(minimum, Math.min(MAX_MINUTES, value));
    }

    boolean timed() { return durationMinutes > 0; }

    AlertOptions withDuration(int value) { return new AlertOptions(value, snoozeMinutes, snoozeCount, fadeSeconds); }
    AlertOptions withSnooze(int value) { return new AlertOptions(durationMinutes, value, snoozeCount, fadeSeconds); }
    AlertOptions withCount(int value) { return new AlertOptions(durationMinutes, snoozeMinutes, value, fadeSeconds); }
    AlertOptions withFade(int value) { return new AlertOptions(durationMinutes, snoozeMinutes, snoozeCount, value); }

    JSONObject json() throws JSONException {
        return new JSONObject().put(DURATION, durationMinutes).put(SNOOZE, snoozeMinutes)
                .put(COUNT, snoozeCount).put(FADE, fadeSeconds);
    }

    String encode() {
        try {
            return json().toString();
        } catch (JSONException impossible) {
            throw new IllegalStateException("Cannot encode alert options", impossible);
        }
    }

    static AlertOptions fromJson(JSONObject entry) {
        if (entry == null) return LEGACY;
        return new AlertOptions(entry.optInt(DURATION, LEGACY.durationMinutes), entry.optInt(SNOOZE, LEGACY.snoozeMinutes),
                entry.optInt(COUNT, LEGACY.snoozeCount), entry.optInt(FADE, LEGACY.fadeSeconds));
    }

    static AlertOptions decode(String value) {
        if (value == null || value.length() > 512) return LEGACY;
        try {
            return fromJson(new JSONObject(value));
        } catch (JSONException malformed) {
            return LEGACY;
        }
    }

    static boolean validStored(Object value) {
        if (!(value instanceof String encoded) || encoded.length() > 512) return false;
        try {
            JSONObject json = new JSONObject(encoded);
            AlertOptions options = fromJson(json);
            return matches(json, DURATION, options.durationMinutes) && matches(json, SNOOZE, options.snoozeMinutes)
                    && matches(json, COUNT, options.snoozeCount) && matches(json, FADE, options.fadeSeconds);
        } catch (JSONException malformed) {
            return false;
        }
    }

    private static boolean matches(JSONObject entry, String key, int expected) {
        return entry.opt(key) instanceof Integer number && number == expected;
    }
}
