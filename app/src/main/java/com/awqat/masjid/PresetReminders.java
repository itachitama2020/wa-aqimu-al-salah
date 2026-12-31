package com.awqat.masjid;

import static com.awqat.masjid.AppSettings.ReminderSound.DEFAULT;
import static com.awqat.masjid.L10n.tr;

import android.os.Bundle;

import org.json.JSONException;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

final class PresetReminders {
    private static final String FASTING_KEY = "presetFasting";
    static final String WHITE_SUHOOR = "whiteSuhoor";
    static final int ALL_WEEKDAYS = 0x7f;
    static final int MAX_OFFSET = AppSettings.Reminder.MAX_PRAYER_OFFSET;
    static final int MINUTES_IN_DAY = 24 * 60;

    enum Fast {
        ARAFAH(R.string.preset_fast_arafah, "عرفة لغير الحاج"),
        TASUA(R.string.preset_fast_tasua, "تاسوعاء"),
        ASHURA(R.string.preset_fast_ashura, "عاشوراء"),
        WHITE_DAYS(R.string.preset_fast_white_days, "الأيام البيض"),
        MONDAY(R.string.preset_fast_monday, "صيام الاثنين"),
        THURSDAY(R.string.preset_fast_thursday, "صيام الخميس");

        final int label;
        final String alertName;

        Fast(int label, String alertName) {
            this.label = label;
            this.alertName = alertName;
        }

        int bit() { return 1 << ordinal(); }

        boolean occurs(LocalDate day, HijriEngine.Date lunar) {
            return switch (this) {
                case ARAFAH -> lunar.month == 12 && lunar.day == 9;
                case TASUA -> lunar.month == 1 && lunar.day == 9;
                case ASHURA -> lunar.month == 1 && lunar.day == 10;
                case WHITE_DAYS -> lunar.day >= 13 && lunar.day <= 15;
                case MONDAY -> day.getDayOfWeek() == DayOfWeek.MONDAY;
                case THURSDAY -> day.getDayOfWeek() == DayOfWeek.THURSDAY;
            };
        }
    }

    enum Kind {
        MORNING("presetMorningDhikr", R.string.preset_dhikr_morning, "أذكار الصباح", Anchor.FAJR, 6 * 60),
        EVENING("presetEveningDhikr", R.string.preset_dhikr_evening, "أذكار المساء", Anchor.MAGHRIB, 18 * 60),
        SUNRISE("presetSunrise", R.string.preset_sunrise, "تنبيه الشروق", Anchor.SUNRISE, 7 * 60);

        final String key;
        final int label;
        final String alertName;
        final Anchor defaultAnchor;
        final int defaultClock;

        Kind(String key, int label, String alertName, Anchor defaultAnchor, int defaultClock) {
            this.key = key;
            this.label = label;
            this.alertName = alertName;
            this.defaultAnchor = defaultAnchor;
            this.defaultClock = defaultClock;
        }
    }

    enum Anchor {
        CLOCK(null), FAJR(PrayerEngine.Prayer.FAJR), SUNRISE(PrayerEngine.Prayer.SUNRISE),
        DHUHR(PrayerEngine.Prayer.DHUHR), ASR(PrayerEngine.Prayer.ASR), MAGHRIB(PrayerEngine.Prayer.MAGHRIB),
        ISHA(PrayerEngine.Prayer.ISHA);

        final PrayerEngine.Prayer prayer;

        Anchor(PrayerEngine.Prayer prayer) { this.prayer = prayer; }
    }

    enum FastingAnchor {
        CLOCK(null), PREVIOUS_FAJR(PrayerEngine.Prayer.FAJR), PREVIOUS_DHUHR(PrayerEngine.Prayer.DHUHR),
        PREVIOUS_ASR(PrayerEngine.Prayer.ASR), PREVIOUS_MAGHRIB(PrayerEngine.Prayer.MAGHRIB),
        PREVIOUS_ISHA(PrayerEngine.Prayer.ISHA), FASTING_FAJR(PrayerEngine.Prayer.FAJR);

        final PrayerEngine.Prayer prayer;

        FastingAnchor(PrayerEngine.Prayer prayer) { this.prayer = prayer; }

        int maxOffset() { return this == FASTING_FAJR ? 0 : MAX_OFFSET; }
    }

    record Sound(AppSettings.ReminderSound type, String custom) {
        static final Sound SYSTEM = new Sound(DEFAULT, "");

        boolean valid() {
            return type != null && (type != AppSettings.ReminderSound.CUSTOM || ReminderAudio.validCustomSound(custom));
        }
    }

    record Fasting(boolean enabled, int days, int clock, Sound sound, FastingAnchor anchor, int offset,
                   AlertOptions alertOptions) {
        Fasting(boolean enabled, int days, int clock, Sound sound) {
            this(enabled, days, clock, sound, FastingAnchor.CLOCK, 0);
        }

        Fasting(boolean enabled, int days, int clock, Sound sound, FastingAnchor anchor, int offset) {
            this(enabled, days, clock, sound, anchor, offset, AlertOptions.LEGACY);
        }

        boolean included(Fast type) { return (days & type.bit()) != 0; }

        Fasting withEnabled(boolean enabled) { return new Fasting(enabled, days, clock, sound, anchor, offset, alertOptions); }

        Fasting withDays(int days) { return new Fasting(enabled, days, clock, sound, anchor, offset, alertOptions); }

        Fasting withClock(int clock) { return new Fasting(enabled, days, clock, sound, anchor, offset, alertOptions); }

        Fasting withSound(Sound sound) { return new Fasting(enabled, days, clock, sound, anchor, offset, alertOptions); }

        Fasting withAnchor(FastingAnchor anchor) {
            return new Fasting(enabled, days, clock, sound, anchor, Math.min(offset, anchor.maxOffset()), alertOptions);
        }

        Fasting withOffset(int offset) { return new Fasting(enabled, days, clock, sound, anchor, offset, alertOptions); }

        Fasting withAlertOptions(AlertOptions options) { return new Fasting(enabled, days, clock, sound, anchor, offset, options); }

        String reason(LocalDate day, HijriEngine.Date lunar) {
            if (lunar.month == 9 || lunar.month == 10 && lunar.day == 1
                    || lunar.month == 12 && lunar.day >= 10 && lunar.day <= 13) return "";
            for (Fast type : Fast.values()) {
                if (included(type) && type.occurs(day, lunar)) return tr(type.alertName);
            }
            return "";
        }

        ZonedDateTime time(LocalDate day, AppSettings settings, Map<PrayerEngine.Prayer, ZonedDateTime> previous,
                           ZonedDateTime fastingDawn) {
            if (anchor == FastingAnchor.CLOCK) return fixed(day.minusDays(1), settings, clock);
            ZonedDateTime prayer = anchor == FastingAnchor.FASTING_FAJR ? fastingDawn : previous.get(anchor.prayer);
            if (prayer == null || fastingDawn == null) return null;
            ZonedDateTime at = prayer.plusMinutes(offset);
            return at.isAfter(fastingDawn) ? null : at;
        }
    }

    record Daily(boolean enabled, Anchor anchor, int offset, int clock, int days, Sound sound,
                 AlertOptions alertOptions) {
        Daily(boolean enabled, Anchor anchor, int offset, int clock, int days, Sound sound) {
            this(enabled, anchor, offset, clock, days, sound, AlertOptions.LEGACY);
        }

        Daily withEnabled(boolean value) { return new Daily(value, anchor, offset, clock, days, sound, alertOptions); }

        Daily withAlertOptions(AlertOptions options) { return new Daily(enabled, anchor, offset, clock, days, sound, options); }

        boolean included(DayOfWeek day) { return (days & dayBit(day)) != 0; }

        ZonedDateTime time(LocalDate day, AppSettings settings, Map<PrayerEngine.Prayer, ZonedDateTime> prayers) {
            if (!enabled || !included(day.getDayOfWeek())) return null;
            if (anchor == Anchor.CLOCK) return fixed(day, settings, clock);
            return prayers.get(anchor.prayer).plusMinutes(offset);
        }
    }

    private static final Fast[] FASTS = Fast.values();
    private static final Kind[] DAILY = Kind.values();

    private PresetReminders() {}

    static boolean fastingEnabled(AppSettings settings) { return fastingRuleCount(settings) > 0; }
    static EnumSet<Kind> dhikrKinds() { return EnumSet.of(Kind.MORNING, Kind.EVENING); }
    static boolean dhikrEnabled(AppSettings settings) { return dailyRuleCount(settings) > 0; }
    static boolean dhikrAndSunriseEnabled(AppSettings settings) {
        for (var slot : SunriseAlerts.Slot.values()) {
            var alert = settings.sunrise(slot);
            if (alert.enabled() && alert.days() != 0) return true;
        }
        return dhikrEnabled(settings);
    }
    static int fastingRuleCount(AppSettings settings) {
        if (!settings.presetFasting.enabled) return 0;
        return Integer.bitCount(settings.presetFasting.days) + (settings.whiteSuhoor.enabled ? 1 : 0);
    }

    static int dailyRuleCount(AppSettings settings) {
        int enabled = 0;
        for (Kind kind : dhikrKinds()) {
            Daily preset = settings.presetDaily.get(kind);
            if (preset.enabled && preset.days != 0) enabled++;
        }
        return enabled;
    }

    static int dayBit(DayOfWeek day) { return 1 << (day.getValue() - 1); }

    private static ZonedDateTime fixed(LocalDate day, AppSettings settings, int clock) {
        return day.atTime(clock / 60, clock % 60).atZone(settings.zone());
    }

    static void load(AppSettings settings, AppSettings.Values values) {
        settings.presetFasting = parseFasting(values.getString(FASTING_KEY, ""));
        if (settings.presetFasting == null) {
            int days = 0;
            if (settings.fastingMondaysAndThursdays) days |= Fast.MONDAY.bit() | Fast.THURSDAY.bit();
            if (settings.fastingWhiteDays) days |= Fast.WHITE_DAYS.bit();
            if (settings.fastingOccasions) days |= Fast.ARAFAH.bit() | Fast.TASUA.bit() | Fast.ASHURA.bit();
            int clock = Math.max(0, Math.min(23, settings.fastingHour)) * 60
                    + Math.max(0, Math.min(59, settings.fastingMinute));
            settings.presetFasting = new Fasting(days != 0, days, clock, Sound.SYSTEM);
        }
        settings.whiteSuhoor = parseWhiteSuhoor(values.getString(WHITE_SUHOOR, ""));
        if (settings.whiteSuhoor == null) {
            settings.whiteSuhoor = new Fasting(false, Fast.WHITE_DAYS.bit(), 0,
                    new Sound(AppSettings.ReminderSound.BIRD_SHARP, ""),
                    FastingAnchor.FASTING_FAJR, -35, AlertOptions.DEFAULT);
        }
        EnumMap<Kind, Daily> presets = new EnumMap<>(Kind.class);
        for (Kind kind : DAILY) {
            Daily stored = parseDaily(values.getString(kind.key, ""));
            boolean sunrise = kind == Kind.SUNRISE;
            int offset = sunrise ? -Math.max(0, Math.min(MAX_OFFSET, settings.sunriseMinutes)) : 0;
            presets.put(kind, stored != null ? stored : new Daily(sunrise && settings.sunriseAlarm,
                    kind.defaultAnchor, offset, kind.defaultClock, ALL_WEEKDAYS, Sound.SYSTEM));
        }
        settings.presetDaily = presets;
    }

    private static String encodeFasting(Fasting fasting) throws JSONException {
        return encode(fasting.enabled, fasting.days, fasting.clock, fasting.sound)
                .put("anchor", fasting.anchor.name()).put("offset", fasting.offset)
                .put("alert", fasting.alertOptions.json()).toString();
    }

    static void snapshot(AppSettings settings, Bundle values) {
        try {
            values.putString(FASTING_KEY, encodeFasting(settings.presetFasting));
            values.putString(WHITE_SUHOOR, encodeFasting(settings.whiteSuhoor));
            for (Kind kind : DAILY) {
                Daily daily = settings.presetDaily.get(kind);
                JSONObject data = encode(daily.enabled, daily.days, daily.clock, daily.sound);
                data.put("anchor", daily.anchor.name()).put("offset", daily.offset);
                data.put("alert", daily.alertOptions.json());
                values.putString(kind.key, data.toString());
            }
        } catch (JSONException invalid) {
            throw new IllegalStateException("Could not encode fixed reminders", invalid);
        }
    }

    static boolean isKey(String key) {
        if (key.equals(FASTING_KEY) || key.equals(WHITE_SUHOOR)) return true;
        for (Kind kind : DAILY) if (key.equals(kind.key)) return true;
        return false;
    }

    static boolean validStored(String key, Object stored) {
        if (!(stored instanceof String encoded)) return false;
        if (key.equals(WHITE_SUHOOR)) return parseWhiteSuhoor(encoded) != null;
        return key.equals(FASTING_KEY) ? parseFasting(encoded) != null : parseDaily(encoded) != null;
    }

    private static JSONObject encode(boolean enabled, int days, int clock, Sound sound) throws JSONException {
        return new JSONObject().put("enabled", enabled).put("days", days).put("clock", clock)
                .put("sound", sound.type.name()).put("custom", sound.custom);
    }

    private static Fasting parseWhiteSuhoor(String encoded) {
        Fasting rule = parseFasting(encoded);
        return rule != null && rule.anchor == FastingAnchor.FASTING_FAJR && rule.offset < 0
                && rule.days == Fast.WHITE_DAYS.bit() ? rule : null;
    }

    private static Fasting parseFasting(String encoded) {
        if (encoded.isEmpty() || encoded.length() > 2_048) return null;
        try {
            JSONObject entry = new JSONObject(encoded);
            int days = bounded(entry, "days", 0, (1 << FASTS.length) - 1);
            int clock = bounded(entry, "clock", 0, MINUTES_IN_DAY - 1);
            FastingAnchor anchor = entry.has("anchor")
                    ? FastingAnchor.valueOf(entry.getString("anchor")) : FastingAnchor.CLOCK;
            int offset = entry.has("offset") ? bounded(entry, "offset", -MAX_OFFSET, anchor.maxOffset()) : 0;
            return new Fasting(enabled(entry), days, clock, sound(entry), anchor, offset,
                    AlertOptions.fromJson(entry.optJSONObject("alert")));
        } catch (JSONException | IllegalArgumentException malformed) {
            return null;
        }
    }

    private static Daily parseDaily(String encoded) {
        if (encoded.isEmpty() || encoded.length() > 2_048) return null;
        try {
            JSONObject entry = new JSONObject(encoded);
            int days = bounded(entry, "days", 0, ALL_WEEKDAYS);
            int clock = bounded(entry, "clock", 0, MINUTES_IN_DAY - 1);
            int offset = bounded(entry, "offset", -MAX_OFFSET, MAX_OFFSET);
            return new Daily(enabled(entry), Anchor.valueOf(entry.getString("anchor")), offset, clock, days, sound(entry),
                    AlertOptions.fromJson(entry.optJSONObject("alert")));
        } catch (JSONException | IllegalArgumentException malformed) {
            return null;
        }
    }

    private static int bounded(JSONObject entry, String key, int minimum, int maximum) throws JSONException {
        Object raw = entry.get(key);
        if (!(raw instanceof Integer value) || value < minimum || value > maximum) throw new JSONException(key);
        return value;
    }

    private static boolean enabled(JSONObject entry) throws JSONException {
        Object raw = entry.get("enabled");
        if (!(raw instanceof Boolean value)) throw new JSONException("enabled");
        return value;
    }

    private static Sound sound(JSONObject entry) throws JSONException {
        AppSettings.ReminderSound type = AppSettings.ReminderSound.valueOf(entry.getString("sound"));
        String custom = type == AppSettings.ReminderSound.CUSTOM ? entry.getString("custom") : "";
        Sound stored = new Sound(type, custom);
        if (!stored.valid()) throw new JSONException("sound");
        return stored;
    }
}
