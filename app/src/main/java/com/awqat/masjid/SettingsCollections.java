package com.awqat.masjid;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** Reads and writes the established collection formats in local preferences. */
final class SettingsCollections {
    private static final String TAG = "AwqatSettings";

    private SettingsCollections() {}

    static void readPlaces(String stored, List<AppSettings.SavedPlace> places) {
        JSONArray entries = readArray(stored, "saved locations");
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String name = entry.optString("name").trim();
            double latitude = entry.optDouble("lat");
            double longitude = entry.optDouble("lon");
            String zone = entry.optString("zone");
            if (name.isEmpty() || !Double.isFinite(latitude) || Math.abs(latitude) > 90
                    || !Double.isFinite(longitude) || Math.abs(longitude) > 180) continue;
            try {
                ZoneId.of(zone);
                places.add(new AppSettings.SavedPlace(name, latitude, longitude, zone));
            } catch (DateTimeException invalidZone) {
                Log.w(TAG, "Skipped a saved location with an invalid time zone");
            }
        }
    }

    static void readVoices(String stored, Map<String, String> voices) {
        try {
            JSONObject entries = new JSONObject(stored);
            java.util.Iterator<String> paths = entries.keys();
            while (paths.hasNext()) {
                String path = paths.next();
                Object title = entries.opt(path);
                if (!path.isEmpty() && title instanceof String) voices.put(path, (String) title);
            }
        } catch (JSONException malformedLibrary) {
            Log.w(TAG, "Could not decode the saved recording library");
        }
    }

    static void readReminders(String stored, List<AppSettings.Reminder> reminders) {
        JSONArray entries = readArray(stored, "reminders");
        for (int i = 0; i < entries.length(); i++) {
            JSONObject item = entries.optJSONObject(i);
            if (item == null || item.optString("id").isEmpty()) continue;
            boolean gregorian = item.optBoolean("gregorian");
            int year = item.optInt("year");
            int month = item.optInt("month");
            int day = item.optInt("day");
            if (year < 1 || year > 9999 || month < 1 || month > 12 || day < 1 || day > (gregorian ? 31 : 30)) continue;
            int hour = Math.max(0, Math.min(23, item.optInt("hour", 9)));
            int minute = Math.max(0, Math.min(59, item.optInt("minute")));
            reminders.add(new AppSettings.Reminder(item.optString("id"), item.optString("title"), year, month, day,
                    hour, minute, AppSettings.readEnum(AppSettings.Repeat.ONCE, item.optString("repeat")),
                    AppSettings.readEnum(HijriEngine.Calendar.class, item.optString("calendar"), null), gregorian,
                    item.optBoolean("enabled", true), item.optInt("weekdays"),
                    AppSettings.readEnum(PrayerEngine.Prayer.class, item.optString("prayer"), null),
                    item.optInt("prayerOffset"), item.optInt("repeatCount"),
                    AppSettings.readEnum(AppSettings.ReminderSound.DEFAULT, item.optString("sound")),
                    item.optString("customSound"), AlertOptions.fromJson(item.optJSONObject("alert")),
                    item.optInt("color", ReminderColors.DEFAULT_ACCENT)));
        }
    }

    static String writePlaces(List<AppSettings.SavedPlace> places) {
        JSONArray items = new JSONArray();
        try {
            for (AppSettings.SavedPlace place : places) {
                items.put(new JSONObject().put("name", place.name).put("lat", place.latitude)
                        .put("lon", place.longitude).put("zone", place.zone));
            }
        } catch (JSONException invalidPlace) {
            throw new IllegalStateException("Cannot save prayer location", invalidPlace);
        }
        return items.toString();
    }

    static String writeReminders(List<AppSettings.Reminder> reminders) {
        JSONArray items = new JSONArray();
        try {
            for (AppSettings.Reminder reminder : reminders) {
                items.put(new JSONObject().put("id", reminder.id).put("title", reminder.title)
                        .put("year", reminder.year).put("month", reminder.month).put("day", reminder.day)
                        .put("hour", reminder.hour).put("minute", reminder.minute).put("repeat", reminder.repeat.name())
                        .put("calendar", reminder.fixedCalendar == null ? "" : reminder.fixedCalendar.name())
                        .put("gregorian", reminder.gregorian).put("enabled", reminder.enabled)
                        .put("weekdays", reminder.weekdays).put("prayer", reminder.prayer == null ? "" : reminder.prayer.name())
                        .put("prayerOffset", reminder.prayerOffset).put("repeatCount", reminder.repeatCount)
                        .put("sound", reminder.sound.name()).put("customSound", reminder.customSound)
                        .put("alert", reminder.alertOptions.json()).put("color", reminder.color));
            }
        } catch (JSONException invalidReminder) {
            throw new IllegalStateException("Cannot save reminder", invalidReminder);
        }
        return items.toString();
    }

    private static JSONArray readArray(String stored, String collection) {
        try {
            return new JSONArray(stored);
        } catch (JSONException malformedArray) {
            Log.w(TAG, "Could not decode " + collection);
            return new JSONArray();
        }
    }
}
