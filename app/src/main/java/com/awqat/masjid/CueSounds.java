package com.awqat.masjid;

import android.content.Context;
import android.net.Uri;
import android.provider.Settings;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class CueSounds {
    static final String EARLY_DEFAULT = "builtin:DEFAULT";
    static final String IQAMA_DEFAULT = "builtin:IQAMA";
    private static final String DEVICE = "builtin:PHONE_NOTIFICATION";

    record Sound(int label, AppSettings.ReminderSound reminderSound) {
        Uri uri(Context context, String key) {
            if (IQAMA_DEFAULT.equals(key)) return ReminderAudio.bundled(context, "iqama");
            if (DEVICE.equals(key)) return Settings.System.DEFAULT_NOTIFICATION_URI;
            return ReminderAudio.uri(context, reminderSound, "");
        }
    }

    static final Map<String, Sound> BUILT_IN = builtInSounds();

    private CueSounds() {}

    private static Map<String, Sound> builtInSounds() {
        Map<String, Sound> sounds = new LinkedHashMap<>();
        for (AppSettings.ReminderSound sound : AppSettings.ReminderSound.values()) {
            if (sound == AppSettings.ReminderSound.CUSTOM) continue;
            String key = sound == AppSettings.ReminderSound.SILENT ? AppSettings.IQAMA_NO_SOUND
                    : "builtin:" + sound.name();
            sounds.put(key, new Sound(ReminderAudio.label(sound), sound));
        }
        sounds.put(IQAMA_DEFAULT, new Sound(R.string.iqama_sound_bundled, null));
        sounds.put(DEVICE, new Sound(R.string.preset_sound_device, null));
        return Collections.unmodifiableMap(sounds);
    }

    static String playbackPath(Context context, String value) {
        Sound sound = BUILT_IN.get(value);
        if (sound == null || AppSettings.IQAMA_NO_SOUND.equals(value)) return value;
        return sound.uri(context, value).toString();
    }
}
