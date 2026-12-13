package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;

import com.awqat.masjid.PrayerEngine.Prayer;

import org.json.JSONArray;
import org.json.JSONException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Device-local reading progress. This transient store is deliberately outside BackupData. */
final class DhikrResume {
    static final String STORE = "dhikr_resume";
    record Position(String id, int top, int count, String section) {
        Position(String id, int top, int count) { this(id, top, count, ""); }
    }
    private record Event(long at, Prayer prayer) {}

    private final SharedPreferences preferences;
    private final Clock clock;
    private final AppSettings settings;
    private final List<Event> timetable = new ArrayList<>();
    private LocalDate cachedDay;

    DhikrResume(Context context) {
        this(context, Clock.systemUTC());
    }

    DhikrResume(Context context, Clock clock) {
        this.clock = clock;
        settings = new AppSettings(context);
        preferences = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    // Use the application's local calendar, including adjusted times that cross midnight.
    private void prepare(long now) {
        LocalDate day = Instant.ofEpochMilli(now).atZone(settings.zone()).toLocalDate();
        if (day.equals(cachedDay)) return;
        timetable.clear();
        for (int offset = -2; offset <= 2; offset++) {
            var times = settings.prayerTimes(day.plusDays(offset));
            for (Prayer prayer : PrayerDhikr.PRAYERS) {
                timetable.add(new Event(times.get(prayer).toInstant().toEpochMilli(), prayer));
            }
        }
        timetable.sort(Comparator.comparingLong(Event::at));
        cachedDay = day;
    }

    Prayer current() {
        long now = clock.millis();
        prepare(now);
        Prayer latest = Prayer.ISHA;
        for (Event event : timetable) {
            if (event.at() > now) break;
            latest = event.prayer();
        }
        return latest;
    }

    long expiry(Prayer prayer) {
        if (prayer == null) return Long.MAX_VALUE;
        var prayers = PrayerDhikr.PRAYERS;
        int selected = prayers.indexOf(prayer);
        if (selected < 0) throw new IllegalArgumentException("Not a daily prayer");
        Prayer next = prayers.get((selected + 1) % prayers.size());
        long now = clock.millis();
        prepare(now);
        for (Event event : timetable) {
            if (event.at() > now && event.prayer() == next) return event.at();
        }
        return now;
    }

    void save(String scope, Prayer prayer, String entryId, int top, int count) {
        save(scope, prayer, entryId, top, count, "");
    }

    void save(String scope, Prayer prayer, String entryId, int top, int count, String section) {
        if (!DhikrLibrary.validEntryId(entryId) || count < 0) return;
        JSONArray row = new JSONArray().put(prayer == null ? "" : prayer.name())
                .put(entryId).put(top).put(count).put(expiry(prayer)).put(section);
        preferences.edit().putString(scope, row.toString()).apply();
    }

    Position load(String scope, Prayer prayer) {
        Object stored = preferences.getAll().get(scope);
        if (stored == null) return null;
        if (stored instanceof String raw && raw.length() <= 256) {
            try {
                JSONArray row = new JSONArray(raw);
                if (row.length() == 6 && row.get(0) instanceof String name
                        && row.get(1) instanceof String id && DhikrLibrary.validEntryId(id)
                        && row.get(2) instanceof Integer top && row.get(3) instanceof Integer count
                        && count >= 0 && row.get(4) instanceof Long deadline && clock.millis() < deadline) {
                    if (!name.equals(prayer == null ? "" : prayer.name())) return null;
                    return new Position(id, top, count, row.getString(5));
                }
            } catch (JSONException malformed) {
                // Discard the damaged bookmark only.
            }
        }
        clear(scope);
        return null;
    }

    void clear(String scope) {
        preferences.edit().remove(scope).apply();
    }
}
