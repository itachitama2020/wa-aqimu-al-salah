package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Portable preferences and recording references. System state stays on its original Android device. */
final class BackupData {
    static final String COMPANION = "companion";
    static final String READER = DhikrLibrary.STORE;
    private static final String DAY = "prayer_day_widgets", COMPACT = "prayer_widget_instances",
            INTERACTION = "home_widget_interaction";
    static final List<String> STORES = Collections.unmodifiableList(Arrays.asList(
            AppSettings.STORE, COMPANION, READER, DAY, COMPACT, INTERACTION));
    static final String RESTORED_AUDIO = "backup_audio";
    private static final Set<String> BOOLEANS = names("hanafi", "quietEnabled", "prayerAlertsEnabled",
            "customPrayerSettings", "earlyEnabled", "adhanEnabled", "iqamaEnabled", "showNightTimes", "popupAdhan",
            "popupEarly", "popupReminders", AppSettings.SOUND_IN_SILENT_KEY,
            "ongoingPrayer", "otherNotifications", "ongoingOnLockScreen", "flipToSilence", "sunriseAlarm", "suhoorAlarm", "fastingWeekdays",
            "fastingWhiteDays", "fastingOccasions", "darkTheme", "english", "use24Hour", "quietFriday", "quietTarawih",
            "quietFajr", "quietDhuhr", "quietAsr", "quietMaghrib", "quietIsha", "remindersGrid", "widgetGregorianMonthName",
            AppSettings.PRAYERS_LOCKED_KEY);
    private static final Set<String> INTEGERS = names("stopMoves", "reminderStopMoves", "earlyStopMoves",
            "adhanStopMoves", "hijriAdjustment", "allPrayerOffset", "earlyMinutes",
            "iqamaMinutes", "audioVolume", "fadeSeconds", "sunriseMinutes", "suhoorMinutes", "fastingHour", "fastingMinute",
            "quietBeforeMinutes", "quietAfterMinutes", "fridayHour", "fridayMinute", "fridayQuietBeforeMinutes",
            "fridayQuietAfterMinutes", "tarawihDelayMinutes", "tarawihDurationMinutes", "tarawihQuietBeforeMinutes",
            AppSettings.FRIDAY_QUIET_START_KEY, AppSettings.FRIDAY_QUIET_END_KEY,
            AppSettings.FRIDAY_QUIET_DURATION_KEY, AppSettings.TARAWIH_QUIET_DURATION_KEY);
    private static final Set<String> STRINGS = names("city", "zone", "method", "highLatitude", "calendar", "fajrAngle",
            "ishaAngle", "maghribAngle", "adhanUri", "defaultTone", "quietMuteMode", "quietStartSound", "quietEndSound",
            QuietCueType.START.key, QuietCueType.END.key, QuietCueType.BEFORE_DND.key, QuietCueType.AFTER_DND.key,
            "reminders", "savedPlaces", "voiceLibrary", AppSettings.HIDDEN_REMINDER_CARDS_KEY);
    private static final Set<String> COUNTERS = names("tasbih", "tahmid", "takbir", "freeDhikr");

    private static Set<String> names(String... keys) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(keys)));
    }

    final Map<String, Map<String, Object>> values;

    private BackupData(Map<String, Map<String, Object>> values) {
        this.values = values;
    }

    static BackupData capture(Context context) {
        Map<String, Map<String, Object>> snapshot = new LinkedHashMap<>();
        for (String name : STORES) {
            Map<String, Object> entries = new LinkedHashMap<>();
            prefs(context, name).getAll().forEach((key, value) -> {
                if (valid(name, key, value)) entries.put(key, value);
            });
            snapshot.put(name, entries);
        }
        return new BackupData(snapshot);
    }

    static BackupData captureSettingsOnly(Context context) throws JSONException, IOException {
        BackupData data = capture(context);
        data.removeDeviceAudio();
        return data;
    }

    void removeDeviceAudio() throws JSONException, IOException {
        Map<String, Object> settings = values.get(AppSettings.STORE);
        settings.remove("voiceLibrary");
        remapAudio(path -> "");
    }

    // System picker URIs belong to one phone and are not part of the app's imported library.
    private static void clearDevicePickerSounds(Map<String, Object> settings) throws JSONException {
        if (settings.containsKey("reminders")) {
            JSONArray reminders = new JSONArray((String) settings.get("reminders"));
            for (int i = 0; i < reminders.length(); i++) {
                JSONObject reminder = reminders.optJSONObject(i);
                if (reminder != null) resetCustomSound(reminder, "customSound");
            }
            settings.put("reminders", reminders.toString());
        }
        for (var entry : settings.entrySet()) {
            if (!PresetReminders.isKey(entry.getKey())) continue;
            JSONObject preset = new JSONObject((String) entry.getValue());
            resetCustomSound(preset, "custom");
            entry.setValue(preset.toString());
        }
    }

    private static void resetCustomSound(JSONObject entry, String key) throws JSONException {
        if ("CUSTOM".equals(entry.optString("sound"))) entry.put("sound", "DEFAULT");
        entry.put(key, "");
    }

    JSONObject encode() throws JSONException {
        JSONObject encoded = new JSONObject();
        for (String store : values.keySet()) {
            JSONObject entries = new JSONObject();
            for (Map.Entry<String, Object> entry : values.get(store).entrySet()) {
                Object value = entry.getValue();
                entries.put(entry.getKey(), value instanceof Long ? value.toString() : value);
            }
            encoded.put(store, entries);
        }
        return encoded;
    }

    static BackupData decode(JSONObject encoded) throws JSONException, IOException {
        Map<String, Map<String, Object>> decoded = new LinkedHashMap<>();
        for (String store : STORES) {
            // Older backups did not carry widget preferences. Leave those stores intact.
            if (!encoded.has(store) && widgetStore(store)) continue;
            JSONObject entries = encoded.getJSONObject(store);
            Map<String, Object> section = new LinkedHashMap<>();
            for (var keys = entries.keys(); keys.hasNext();) {
                String key = keys.next();
                Object value = entries.get(key);
                if (store.equals(AppSettings.STORE) && key.equals("settingsLocked") && value instanceof Boolean) continue;
                if (store.equals(AppSettings.STORE) && (key.equals("latitude") || key.equals("longitude"))) {
                    try {
                        value = Long.parseLong(entries.getString(key));
                    } catch (NumberFormatException invalidCoordinate) {
                        throw new IOException("Invalid coordinate bits", invalidCoordinate);
                    }
                }
                if (!valid(store, key, value)) throw new IOException("Unsupported backup preference");
                section.put(key, value);
            }
            decoded.put(store, section);
        }
        return new BackupData(decoded);
    }

    void restore(Context context) throws IOException {
        Map<String, Map<String, ?>> previous = new LinkedHashMap<>();
        List<String> touched = new ArrayList<>();
        for (String name : values.keySet()) {
            SharedPreferences preferences = prefs(context, name);
            previous.put(name, preferences.getAll());
            touched.add(name);
            Map<String, Object> incoming = new LinkedHashMap<>(values.get(name));
            if (name.equals(AppSettings.STORE) && !incoming.containsKey("voiceLibrary")
                    && previous.get(name).get("voiceLibrary") instanceof String library) {
                incoming.put("voiceLibrary", library);
            }
            if (!replace(preferences, incoming)) {
                for (String rollback : touched) replace(prefs(context, rollback), previous.get(rollback));
                throw new IOException("Could not restore preferences");
            }
        }
    }

    private static boolean replace(SharedPreferences preferences, Map<String, ?> values) {
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
        }
        return editor.commit();
    }

    private static SharedPreferences prefs(Context context, String name) {
        return context.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    private static boolean widgetStore(String store) {
        return DAY.equals(store) || COMPACT.equals(store) || INTERACTION.equals(store);
    }

    private static boolean widgetValue(String store, String key, Object value) {
        if (INTERACTION.equals(store)) return key.equals("tap_action") && value instanceof String;
        int dot = key.indexOf('.');
        if (dot < 1 || dot > 10 || !key.substring(0, dot).matches("[0-9]+")) return false;
        String option = key.substring(dot + 1);
        if (COMPACT.equals(store)) return switch (option) {
            case "background", "opacity", "date_size", "title_size", "value_size", "detail_size",
                    "name_size", "time_size" -> value instanceof Integer;
            case "tap" -> value instanceof String;
            case "hijri", "gregorian", "title", "value", "detail", "city", "prayer_names",
                    "prayer_times", "live" -> value instanceof Boolean;
            default -> false;
        };
        return switch (option) {
            case "palette", "font_size", "title", "hijri_size", "gregorian_size", "gregorian_month",
                    "hijri_month", "tap_action" -> value instanceof String;
            case "show_title", "hijri_visible", "gregorian_visible", "prayer_names_bold",
                    "prayer_times_bold", "gregorian_bold", "hijri_bold", "countdown_bold" -> value instanceof Boolean;
            case "prayer_time_size", "prayer_name_size", "hijri_text_size", "gregorian_text_size",
                    "transparency", "background_rgb", "prayer_time_sp", "prayer_name_sp", "hijri_sp",
                    "gregorian_sp", "row_vertical_inset_dp", "horizontal_external_margin_dp",
                    "countdown_text_size" -> value instanceof Integer;
            default -> false;
        };
    }

    private static boolean valid(String store, String key, Object value) {
        if (widgetStore(store)) return widgetValue(store, key, value);
        if (store.equals(COMPANION)) return value instanceof Integer && (COUNTERS.contains(key)
                || key.matches("prayers_\\d{4}-\\d{2}-\\d{2}"));
        if (store.equals(READER)) return DhikrLibrary.validPreference(key, value);
        if (PresetReminders.isKey(key)) return PresetReminders.validStored(key, value);
        var sunrise = SunriseAlerts.forKey(key);
        if (sunrise != null) return SunriseAlerts.decode(sunrise, value) != null;
        if (key.equals(AppSettings.NUMBER_STYLE_KEY)) {
            return value instanceof String && AppSettings.NumberStyle.fromStored((String) value).name().equals(value);
        }
        if (key.equals(AppSettings.THEME_MODE_KEY)) {
            return value instanceof String mode && AppSettings.readEnum(AppSettings.ThemeMode.class, mode, null) != null;
        }
        if (key.equals(AppSettings.FRIDAY_MODE_KEY)) {
            return value instanceof String mode && AppSettings.readEnum(AppSettings.MuteMode.class, mode, null) != null;
        }
        if (BOOLEANS.contains(key)) return value instanceof Boolean;
        if (INTEGERS.contains(key) || key.matches("(offset|early|iqama|volume)_(FAJR|SUNRISE|DHUHR|ASR|MAGHRIB|ISHA)")) {
            if (!(value instanceof Integer)) return false;
            int number = (int) value;
            if (key.equals("fridayHour")) return number >= -1 && number <= 23;
            if (key.equals("fastingHour")) return number >= 0 && number <= 23;
            if (key.equals("fridayMinute") || key.equals("fastingMinute")) return number >= 0 && number <= 59;
            if (key.equals(AppSettings.FRIDAY_QUIET_DURATION_KEY) || key.equals(AppSettings.TARAWIH_QUIET_DURATION_KEY)) {
                return number >= 0 && number <= AppSettings.MAX_QUIET_DURATION;
            }
            return Math.abs((long) number) <= 10_000;
        }
        if (key.equals("latitude") || key.equals("longitude")) {
            return value instanceof Long && Math.abs(Double.longBitsToDouble((Long) value)) <= (key.equals("latitude") ? 90 : 180);
        }
        if (STRINGS.contains(key) || key.matches("tone_(FAJR|SUNRISE|DHUHR|ASR|MAGHRIB|ISHA)")) {
            if (!(value instanceof String)) return false;
            if (key.equals("zone")) {
                try { ZoneId.of((String) value); }
                catch (DateTimeException invalidZone) { return false; }
            }
            if (key.equals("quietMuteMode")) {
                return !AppSettings.MuteMode.DND.name().equals(value)
                        && AppSettings.readEnum(AppSettings.MuteMode.class, (String) value, null) != null;
            }
            return true;
        }
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            if (AppSettings.canLockPrayer(prayer)
                    && (AppSettings.lockKey(prayer).equals(key) || AppSettings.quickQuietKey(prayer).equals(key))) {
                return value instanceof Boolean;
            }
            if (AppSettings.canLockPrayer(prayer) && AppSettings.quickQuietModeKey(prayer).equals(key)) {
                return value instanceof String && !AppSettings.MuteMode.DND.name().equals(value)
                        && AppSettings.readEnum(AppSettings.MuteMode.class, (String) value, null) != null;
            }
            String prefix = "profile_" + prayer.name() + "_";
            if (!key.startsWith(prefix)) continue;
            String field = key.substring(prefix.length());
            if (field.equals("earlyAlert")) return AlertOptions.validStored(value);
            if (field.equals("tone") || field.equals("recording") || field.equals("iqamaSound") || field.equals("earlySound")) {
                return value instanceof String;
            }
            if (field.equals(AppSettings.PrayerOption.QUIET_ENABLED.name())) {
                return value instanceof Integer && (Integer) value >= 0 && (Integer) value <= 2;
            }
            if (field.equals(AppSettings.PrayerOption.FADE_ENABLED.name())) {
                return value instanceof Integer number && (number == 0 || number == 1);
            }
            if (field.equals(AppSettings.PrayerOption.QUIET_DURATION.name())) {
                return value instanceof Integer number && number >= 0 && number <= AppSettings.MAX_QUIET_DURATION;
            }
            for (AppSettings.PrayerOption option : AppSettings.PrayerOption.values()) {
                if (option.name().equals(field)) return value instanceof Integer && Math.abs((long) (int) value) <= 10_000;
            }
        }
        return false;
    }

    interface AudioNames {
        String translate(String value) throws IOException;
    }

    void remapAudio(AudioNames names) throws JSONException, IOException {
        Map<String, Object> settings = values.get(AppSettings.STORE);
        clearDevicePickerSounds(settings);
        for (var entry : settings.entrySet()) {
            String key = entry.getKey();
            if (SunriseAlerts.forKey(key) != null) {
                entry.setValue(SunriseAlerts.remapAudio((String) entry.getValue(), names));
                continue;
            }
            if (key.equals("adhanUri") || QuietCueType.isSelection(key) || key.startsWith("profile_")
                    && (key.endsWith("_recording") || key.endsWith("_iqamaSound") || key.endsWith("_earlySound"))) {
                String path = (String) entry.getValue();
                if (CueSounds.RETIRED_HIJAZI_ADHAN.equals(path)) {
                    entry.setValue("");
                    continue;
                }
                if (CueSounds.BUILT_IN.containsKey(path)) continue;
                if (!path.isEmpty()) entry.setValue(names.translate(path));
            }
        }
        JSONObject library = new JSONObject((String) settings.getOrDefault("voiceLibrary", "{}"));
        JSONObject remapped = new JSONObject();
        for (var keys = library.keys(); keys.hasNext();) {
            String path = keys.next();
            if (path.isEmpty() || CueSounds.RETIRED_HIJAZI_ADHAN.equals(path)) continue;
            String mapped = names.translate(path);
            if (!mapped.isEmpty()) remapped.put(mapped, library.getString(path));
        }
        if (settings.containsKey("voiceLibrary")) settings.put("voiceLibrary", remapped.toString());
    }

    static InputStream openAudio(Context context, String path) throws IOException {
        Uri uri = Uri.parse(path);
        if ("content".equals(uri.getScheme())) {
            boolean granted = context.getContentResolver().getPersistedUriPermissions().stream()
                    .anyMatch(permission -> permission.isReadPermission() && uri.equals(permission.getUri()));
            if (granted) {
                InputStream input = context.getContentResolver().openInputStream(uri);
                if (input != null) return input;
            }
        } else if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            File file = new File(uri.getPath()).getCanonicalFile();
            for (String folder : Arrays.asList("prayer_voices", RESTORED_AUDIO)) {
                File allowed = new File(context.getFilesDir(), folder).getCanonicalFile();
                if (file.toPath().startsWith(allowed.toPath()) && file.isFile()) {
                    return java.nio.file.Files.newInputStream(file.toPath());
                }
            }
        }
        throw new IOException("A saved recording is unavailable");
    }
}
