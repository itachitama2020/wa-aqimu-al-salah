package com.awqat.masjid;

import android.content.Context;
import android.net.Uri;
import android.provider.Settings;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class CueSounds {
    static final String EARLY_DEFAULT = "builtin:DEFAULT";
    static final String ADHAN_DEFAULT = "builtin:ADHAN";
    static final String IQAMA_DEFAULT = "builtin:IQAMA";
    static final String RETIRED_HIJAZI_ADHAN = "builtin:adhan_hijazi";
    private static final String DEVICE = "builtin:PHONE_NOTIFICATION";
    static final String TAKBIR = "builtin:TAKBIR";

    record Sound(int label, AppSettings.ReminderSound reminderSound, String raw) {
        Sound(int label, AppSettings.ReminderSound reminderSound) {
            this(label, reminderSound, null);
        }

        Uri uri(Context context, String key) {
            if (raw != null) return ReminderAudio.bundled(context, raw);
            if (DEVICE.equals(key)) return Settings.System.DEFAULT_NOTIFICATION_URI;
            return ReminderAudio.uri(context, reminderSound, "");
        }
    }

    static final Map<String, Sound> BUILT_IN = builtInSounds();

    private CueSounds() {}

    private static Map<String, Sound> builtInSounds() {
        Map<String, Sound> sounds = new LinkedHashMap<>();
        sounds.put(ADHAN_DEFAULT, new Sound(R.string.prayer_sound_bundled, null, "adhan"));
        sounds.put(IQAMA_DEFAULT, new Sound(R.string.iqama_sound_bundled, null, "iqama"));
        addRecording(sounds, "adhan_qatami", R.string.sound_recording_adhan_qatami);
        addRecording(sounds, "iqama_madinah", R.string.sound_recording_iqama_madinah);
        addRecording(sounds, "iqama_haddad", R.string.sound_recording_iqama_haddad);
        addRecording(sounds, "hayya_makkah", R.string.sound_recording_hayya_makkah);
        addRecording(sounds, "hayya_hijazi", R.string.sound_recording_hayya_hijazi);
        addRecording(sounds, "qamat_makkah", R.string.sound_recording_qamat_makkah);
        addRecording(sounds, "qamat_madinah", R.string.sound_recording_qamat_madinah);
        sounds.put(TAKBIR, new Sound(R.string.sound_recording_takbir_madani, null, "takbir"));
        sounds.put("builtin:TAKBIR_QATAMI", new Sound(R.string.sound_recording_takbir_qatami, null, "takbir_qatami"));
        for (AppSettings.ReminderSound sound : AppSettings.ReminderSound.values()) {
            if (sound == AppSettings.ReminderSound.CUSTOM || sound == AppSettings.ReminderSound.ADHAN) continue;
            String key = sound == AppSettings.ReminderSound.SILENT ? AppSettings.IQAMA_NO_SOUND
                    : "builtin:" + sound.name();
            sounds.putIfAbsent(key, new Sound(ReminderAudio.label(sound), sound));
        }
        sounds.put(DEVICE, new Sound(R.string.preset_sound_device, null));
        return Collections.unmodifiableMap(sounds);
    }

    private static void addRecording(Map<String, Sound> sounds, String raw, int label) {
        sounds.put("builtin:" + raw, new Sound(label, null, raw));
    }

    static String availableSelection(String value) {
        return RETIRED_HIJAZI_ADHAN.equals(value) ? "" : value;
    }

    static boolean offered(String key) {
        return !DEVICE.equals(key);
    }

    static String playbackPath(Context context, String value) {
        value = availableSelection(value);
        Sound sound = BUILT_IN.get(value);
        if (sound == null || AppSettings.IQAMA_NO_SOUND.equals(value)) return value;
        return sound.uri(context, value).toString();
    }
}
