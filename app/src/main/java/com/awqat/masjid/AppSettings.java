package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;

import org.json.JSONObject;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class AppSettings {
    static final String STORE = "prayer_settings";
    static final String NUMBER_STYLE_KEY = "numberStyle";
    static final String THEME_MODE_KEY = "themeMode";
    static final int MAX_PRAYER_OFFSET = 60;

    enum NumberStyle {
        SYSTEM, ARABIC, ENGLISH;

        static NumberStyle fromStored(String value) {
            return value == null ? SYSTEM : readEnum(SYSTEM, value);
        }
    }

    enum ThemeMode {
        SYSTEM(R.string.theme_mode_system), LIGHT(R.string.theme_mode_light), DARK(R.string.theme_mode_dark);

        final int label;

        ThemeMode(int label) { this.label = label; }

        boolean isDark(Configuration configuration) {
            return this == DARK || this == SYSTEM
                    && (configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        }

        static ThemeMode fromStored(String value, Object legacy) {
            ThemeMode fallback = legacy instanceof Boolean dark ? (dark ? DARK : LIGHT) : SYSTEM;
            return value == null ? fallback : readEnum(fallback, value);
        }
    }

    public enum Repeat {
        ONCE("مرة واحدة"), DAILY("كل يوم"), WEEKLY("كل أسبوع"),
        MONTHLY("كل شهر"), YEARLY("كل عام");

        public final String label;

        Repeat(String label) {
            this.label = label;
        }
    }

    public enum Tone {
        DEFAULT("إعداد التطبيق"), ADHAN("أذان"), TAKBIR("تكبير"), SYSTEM("صوت النظام"),
        SILENT("إشعار صامت"), OFF("إيقاف");

        public final String label;

        Tone(String label) {
            this.label = label;
        }
    }

    enum PrayerOption {
        ALERTS_ENABLED, EARLY_ENABLED, EARLY_MINUTES, ADHAN_ENABLED, VOLUME, FADE, POPUP, FLIP,
        IQAMA_ENABLED, IQAMA_MINUTES, QUIET_ENABLED, QUIET_BEFORE, QUIET_AFTER
    }

    enum MuteMode { OFF, VIBRATE, SILENT }

    static final class PrayerProfile {
        final Map<PrayerOption, Integer> overrides = new EnumMap<>(PrayerOption.class);
        Tone tone = Tone.DEFAULT;
        String recording;

        boolean customized() {
            return !overrides.isEmpty() || tone != Tone.DEFAULT || recording != null;
        }
    }

    static final class SavedPlace {
        final String name;
        final double latitude;
        final double longitude;
        final String zone;

        SavedPlace(String name, double latitude, double longitude, String zone) {
            this.name = name;
            this.latitude = latitude;
            this.longitude = longitude;
            this.zone = zone;
        }
    }

    public enum ReminderSound { DEFAULT, SINGLE_CLICK_ALT, DOUBLE_CLICK, DOUBLE_CLICK_ALT, BIRD_SHARP, BIRD_SOFT, CANARY, BIRDS_WATER, SILENT, ADHAN, TAKBIR, CUSTOM }

    public static final class Reminder {
        static final int WEEKDAY_MASK = 0x7f;
        static final int MAX_PRAYER_OFFSET = 12 * 60;
        static final int MAX_REPEAT_COUNT = 999;

        public final String id;
        public final String title;
        public final int year;
        public final int month;
        public final int day;
        public final int hour;
        public final int minute;
        public final Repeat repeat;
        public final HijriEngine.Calendar fixedCalendar;
        public final boolean gregorian;
        public final boolean enabled;
        public final int weekdays;
        public final PrayerEngine.Prayer prayer;
        public final int prayerOffset;
        public final int repeatCount;
        public final ReminderSound sound;
        public final String customSound;

        public Reminder(String id, String title, int year, int month, int day, int hour, int minute, Repeat repeat) {
            this(id, title, year, month, day, hour, minute, repeat, null);
        }

        public Reminder(String id, String title, int year, int month, int day, int hour, int minute, Repeat repeat,
                        HijriEngine.Calendar fixedCalendar) {
            this(id, title, year, month, day, hour, minute, repeat, fixedCalendar, false);
        }

        public Reminder(String id, String title, int year, int month, int day, int hour, int minute, Repeat repeat,
                        HijriEngine.Calendar fixedCalendar, boolean gregorian) {
            this(id, title, year, month, day, hour, minute, repeat, fixedCalendar, gregorian, true, 0, null, 0, 0,
                    ReminderSound.DEFAULT, "");
        }

        public Reminder(String id, String title, int year, int month, int day, int hour, int minute, Repeat repeat,
                        HijriEngine.Calendar fixedCalendar, boolean gregorian, boolean enabled, int weekdays,
                        PrayerEngine.Prayer prayer, int prayerOffset, int repeatCount, ReminderSound sound,
                        String customSound) {
            this.id = id;
            this.title = title;
            this.year = year;
            this.month = month;
            this.day = day;
            this.hour = hour;
            this.minute = minute;
            this.repeat = repeat;
            this.fixedCalendar = gregorian ? null : fixedCalendar;
            this.gregorian = gregorian;
            this.enabled = enabled;
            this.weekdays = repeat == Repeat.WEEKLY || repeat == Repeat.DAILY ? weekdays & WEEKDAY_MASK : 0;
            this.prayer = prayer;
            this.prayerOffset = prayer == null ? 0 : Math.max(-MAX_PRAYER_OFFSET, Math.min(MAX_PRAYER_OFFSET, prayerOffset));
            this.repeatCount = repeat == Repeat.ONCE ? 1 : Math.max(0, Math.min(MAX_REPEAT_COUNT, repeatCount));
            this.sound = sound == null || (sound == ReminderSound.CUSTOM && !ReminderAudio.validCustomSound(customSound))
                    ? ReminderSound.DEFAULT : sound;
            this.customSound = this.sound == ReminderSound.CUSTOM ? customSound : "";
        }

        HijriEngine.Calendar calendar(AppSettings settings) {
            return fixedCalendar == null ? settings.calendar : fixedCalendar;
        }

        int adjustment(AppSettings settings) {
            return fixedCalendar == null ? settings.hijriAdjustment : 0;
        }

        LocalDate start(AppSettings settings) {
            return inMonth(year, month, settings);
        }

        LocalDate inMonth(int candidateYear, int candidateMonth, AppSettings settings) {
            if (!gregorian) {
                return HijriEngine.gregorian(candidateYear, candidateMonth, day, calendar(settings), adjustment(settings));
            }
            try {
                return LocalDate.of(candidateYear, candidateMonth, day);
            } catch (DateTimeException invalidDate) {
                return null;
            }
        }

        HijriEngine.Date date(LocalDate date, AppSettings settings) {
            return HijriEngine.date(date, calendar(settings), adjustment(settings));
        }

    }

    private final SharedPreferences preferences;
    public String city;
    public double latitude;
    public double longitude;
    public String zoneId;
    public PrayerEngine.Method method;
    public PrayerEngine.Angles angles;
    public boolean hanafi;
    public PrayerEngine.HighLatitude highLatitude;
    public HijriEngine.Calendar calendar;
    public int hijriAdjustment;
    public final int[] prayerOffsets = new int[PrayerEngine.Prayer.values().length];
    static final String PRAYERS_LOCKED_KEY = "prayersLocked";
    private boolean prayersLocked;
    private final Map<PrayerEngine.Prayer, MuteMode> quickQuiet = new EnumMap<>(PrayerEngine.Prayer.class);
    boolean customPrayerSettings;
    int allPrayerOffset;
    boolean quietEnabled;
    private MuteMode globalQuietModeOverride;
    ReminderSound quietStartSound = ReminderSound.DEFAULT;
    ReminderSound quietEndSound = ReminderSound.SINGLE_CLICK_ALT;
    private final Map<PrayerEngine.Prayer, PrayerProfile> prayerProfiles = new EnumMap<>(PrayerEngine.Prayer.class);
    public boolean earlyEnabled;
    public boolean adhanEnabled;
    public boolean prayerAlertsEnabled = true;
    public boolean iqamaEnabled;
    public int earlyMinutes;
    public int iqamaMinutes;
    public String adhanUri;
    public Tone defaultTone;
    public int audioVolume;
    public int fadeSeconds;
    public final Map<String, String> voices = new LinkedHashMap<>();
    public final List<SavedPlace> places = new ArrayList<>();
    public boolean showNightTimes;
    boolean remindersGrid;
    boolean widgetGregorianMonthName;
    public boolean popupAdhan;
    public boolean ongoingPrayer;
    static final String OTHER_NOTIFICATIONS_KEY = "otherNotifications";
    boolean otherNotifications;
    public boolean ongoingOnLockScreen;
    public boolean flipToSilence;
    public boolean sunriseAlarm;
    public int sunriseMinutes;
    public boolean suhoorAlarm;
    public int suhoorMinutes;
    public boolean fastingMondaysAndThursdays;
    public boolean fastingWhiteDays;
    public boolean fastingOccasions;
    public int fastingHour;
    public int fastingMinute;
    PresetReminders.Fasting presetFasting;
    Map<PresetReminders.Kind, PresetReminders.Daily> presetDaily;
    ThemeMode themeMode;
    public boolean english;
    public boolean use24Hour;
    NumberStyle numberStyle;
    public boolean quietFriday;
    public boolean quietTarawih;
    public int quietBeforeMinutes;
    public int quietAfterMinutes;
    public int fridayHour;
    public int fridayMinute;
    int fridayQuietBeforeMinutes;
    int fridayQuietAfterMinutes;
    public int tarawihDelayMinutes;
    public int tarawihDurationMinutes;
    int tarawihQuietBeforeMinutes;
    public final List<Reminder> reminders = new ArrayList<>();

    @FunctionalInterface
    interface Values {
        Object get(String key);

        default String getString(String key, String fallback) {
            Object value = get(key);
            return value instanceof String ? (String) value : fallback;
        }

        default int getInt(String key, int fallback) {
            Object value = get(key);
            return value instanceof Integer ? (Integer) value : fallback;
        }

        default long getLong(String key, long fallback) {
            Object value = get(key);
            return value instanceof Long ? (Long) value : fallback;
        }

        default boolean getBoolean(String key, boolean fallback) {
            Object value = get(key);
            return value instanceof Boolean ? (Boolean) value : fallback;
        }
    }

    public AppSettings(Context context) {
        preferences = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        reload();
        DisplayFormat.setup(numberStyle);
        L10n.setup(context, english);
    }

    void reload() {
        Map<String, ?> stored = preferences.getAll();
        readValues(stored::get, !stored.containsKey("customPrayerSettings"));
        if (!adhanUri.isEmpty()) voices.putIfAbsent(adhanUri, "الصوت المخصص السابق");
    }

    void restoreSnapshot(Bundle snapshot) {
        readValues(key -> bundleValue(snapshot, key), false);
    }

    private void readValues(Values values, boolean legacyProfileMode) {
        city = values.getString("city", "بغداد");
        latitude = Double.longBitsToDouble(values.getLong("latitude", Double.doubleToLongBits(33.3152)));
        longitude = Double.longBitsToDouble(values.getLong("longitude", Double.doubleToLongBits(44.3661)));
        zoneId = values.getString("zone", "Asia/Baghdad");
        method = readEnum(PrayerEngine.Method.UMM_AL_QURA, values.getString("method", ""));
        try {
            angles = new PrayerEngine.Angles(
                    Double.parseDouble(values.getString("fajrAngle", "18")),
                    Double.parseDouble(values.getString("ishaAngle", "17")),
                    Double.parseDouble(values.getString("maghribAngle", "0")));
        } catch (IllegalArgumentException invalidAngles) {
            angles = new PrayerEngine.Angles(18, 17, 0);
        }
        hanafi = values.getBoolean("hanafi", false);
        highLatitude = readEnum(PrayerEngine.HighLatitude.MIDDLE, values.getString("highLatitude", ""));
        calendar = readEnum(HijriEngine.Calendar.SAUDI, values.getString("calendar", ""));
        hijriAdjustment = values.getInt("hijriAdjustment", 0);
        allPrayerOffset = values.getInt("allPrayerOffset", 0);
        quietEnabled = values.getBoolean("quietEnabled", false);
        MuteMode storedQuietMode = readEnum(MuteMode.class, values.getString("quietMuteMode", ""), null);
        globalQuietModeOverride = storedQuietMode;
        quietStartSound = readEnum(ReminderSound.DEFAULT, values.getString("quietStartSound", ""));
        quietEndSound = readEnum(ReminderSound.SINGLE_CLICK_ALT, values.getString("quietEndSound", ""));
        customPrayerSettings = values.getBoolean("customPrayerSettings", false);
        prayerProfiles.clear();
        boolean oldLock = false;
        quickQuiet.clear();
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            prayerOffsets[prayer.ordinal()] = values.getInt(offsetKey(prayer), 0);
            if (canLockPrayer(prayer)) {
                oldLock |= values.getBoolean(lockKey(prayer), false);
                Object mode = values.get(quickQuietModeKey(prayer));
                if (mode instanceof String name) {
                    MuteMode parsed = readEnum(MuteMode.class, name, null);
                    if (parsed != null) quickQuiet.put(prayer, parsed);
                } else {
                    Object legacyQuiet = values.get(quickQuietKey(prayer));
                    if (legacyQuiet instanceof Boolean enabled) {
                        quickQuiet.put(prayer, enabled ? MuteMode.SILENT : MuteMode.OFF);
                    }
                }
            }
            PrayerProfile profile = new PrayerProfile();
            prayerProfiles.put(prayer, profile);
            if (!legacyProfileMode) {
                for (PrayerOption option : PrayerOption.values()) {
                    String key = profileKey(prayer, option.name());
                    Object value = values.get(key);
                    if (value instanceof Integer number
                            && (option != PrayerOption.QUIET_ENABLED || number >= 0 && number <= 2)) {
                        profile.overrides.put(option, number);
                    }
                }
                profile.tone = readEnum(Tone.DEFAULT, values.getString(profileKey(prayer, "tone"), ""));
                profile.recording = values.getString(profileKey(prayer, "recording"), null);
            } else {
                readLegacyPrayerProfile(values, prayer, profile);
                customPrayerSettings |= profile.customized();
            }
        }
        prayersLocked = values.getBoolean(PRAYERS_LOCKED_KEY, oldLock);
        earlyEnabled = values.getBoolean("earlyEnabled", false);
        adhanEnabled = values.getBoolean("adhanEnabled", true);
        prayerAlertsEnabled = values.getBoolean("prayerAlertsEnabled", true);
        iqamaEnabled = values.getBoolean("iqamaEnabled", false);
        earlyMinutes = values.getInt("earlyMinutes", 15);
        iqamaMinutes = values.getInt("iqamaMinutes", 15);
        adhanUri = values.getString("adhanUri", "");
        defaultTone = readEnum(Tone.ADHAN, values.getString("defaultTone", ""));
        audioVolume = values.getInt("audioVolume", 100);
        fadeSeconds = values.getInt("fadeSeconds", 0);
        showNightTimes = values.getBoolean("showNightTimes", false);
        remindersGrid = values.getBoolean("remindersGrid", true);
        widgetGregorianMonthName = values.getBoolean("widgetGregorianMonthName", false);
        popupAdhan = values.getBoolean("popupAdhan", false);
        ongoingPrayer = values.getBoolean("ongoingPrayer", true);
        otherNotifications = values.getBoolean(OTHER_NOTIFICATIONS_KEY, false);
        ongoingOnLockScreen = values.getBoolean("ongoingOnLockScreen", true);
        flipToSilence = values.getBoolean("flipToSilence", false);
        sunriseAlarm = values.getBoolean("sunriseAlarm", false);
        sunriseMinutes = values.getInt("sunriseMinutes", 0);
        suhoorAlarm = values.getBoolean("suhoorAlarm", false);
        suhoorMinutes = values.getInt("suhoorMinutes", 35);
        fastingMondaysAndThursdays = values.getBoolean("fastingWeekdays", false);
        fastingWhiteDays = values.getBoolean("fastingWhiteDays", false);
        fastingOccasions = values.getBoolean("fastingOccasions", false);
        fastingHour = values.getInt("fastingHour", 20);
        fastingMinute = values.getInt("fastingMinute", 0);
        PresetReminders.load(this, values);
        themeMode = ThemeMode.fromStored(values.getString(THEME_MODE_KEY, null), values.get("darkTheme"));
        english = values.getBoolean("english", false);
        use24Hour = values.getBoolean("use24Hour", false);
        numberStyle = NumberStyle.fromStored(values.getString(NUMBER_STYLE_KEY, null));
        quietFriday = values.getBoolean("quietFriday", false);
        quietTarawih = values.getBoolean("quietTarawih", false);
        quietBeforeMinutes = values.getInt("quietBeforeMinutes", 0);
        quietAfterMinutes = values.getInt("quietAfterMinutes", 30);
        fridayHour = values.getInt("fridayHour", -1);
        fridayMinute = values.getInt("fridayMinute", 0);
        fridayQuietBeforeMinutes = values.getInt("fridayQuietBeforeMinutes", -1);
        fridayQuietAfterMinutes = values.getInt("fridayQuietAfterMinutes", -1);
        tarawihDelayMinutes = values.getInt("tarawihDelayMinutes", 20);
        tarawihDurationMinutes = values.getInt("tarawihDurationMinutes", 60);
        tarawihQuietBeforeMinutes = values.getInt("tarawihQuietBeforeMinutes", 0);
        reminders.clear();
        places.clear();
        voices.clear();
        SettingsCollections.readReminders(values.getString("reminders", "[]"), reminders);
        SettingsCollections.readPlaces(values.getString("savedPlaces", "[]"), places);
        SettingsCollections.readVoices(values.getString("voiceLibrary", "{}"), voices);
    }

    private static void readLegacyPrayerProfile(Values values, PrayerEngine.Prayer prayer, PrayerProfile profile) {
        String name = prayer.name();
        int early = values.getInt("early_" + name, -1);
        int iqama = values.getInt("iqama_" + name, -1);
        int volume = values.getInt("volume_" + name, -1);
        if (early >= 0) profile.overrides.put(PrayerOption.EARLY_MINUTES, early);
        if (iqama >= 0) profile.overrides.put(PrayerOption.IQAMA_MINUTES, iqama);
        if (iqama == -2) profile.overrides.put(PrayerOption.IQAMA_ENABLED, 0);
        if (volume >= 0) profile.overrides.put(PrayerOption.VOLUME, volume);
        profile.tone = readEnum(Tone.DEFAULT, values.getString("tone_" + name, ""));
        String legacyQuiet = "quiet" + name.charAt(0) + name.substring(1).toLowerCase(java.util.Locale.ROOT);
        if (values.getBoolean(legacyQuiet, false)) profile.overrides.put(PrayerOption.QUIET_ENABLED, 1);
    }

    Bundle snapshot() {
        Bundle values = new Bundle();
        values.putString("city", city);
        values.putLong("latitude", Double.doubleToLongBits(latitude));
        values.putLong("longitude", Double.doubleToLongBits(longitude));
        values.putString("zone", zoneId);
        values.putString("method", method.name());
        values.putBoolean("hanafi", hanafi);
        values.putString("highLatitude", highLatitude.name());
        values.putString("calendar", calendar.name());
        values.putInt("hijriAdjustment", hijriAdjustment);
        values.putBoolean("earlyEnabled", earlyEnabled);
        values.putBoolean("adhanEnabled", adhanEnabled);
        values.putBoolean("prayerAlertsEnabled", prayerAlertsEnabled);
        values.putBoolean("iqamaEnabled", iqamaEnabled);
        values.putInt("earlyMinutes", earlyMinutes);
        values.putInt("iqamaMinutes", iqamaMinutes);
        values.putString("adhanUri", adhanUri);
        values.putString("defaultTone", defaultTone.name());
        values.putInt("audioVolume", audioVolume);
        values.putInt("fadeSeconds", fadeSeconds);
        values.putString("voiceLibrary", new JSONObject(voices).toString());
        values.putString("savedPlaces", SettingsCollections.writePlaces(places));
        values.putString("fajrAngle", Double.toString(angles.fajr));
        values.putString("ishaAngle", Double.toString(angles.isha));
        values.putString("maghribAngle", Double.toString(angles.maghrib));
        values.putBoolean("showNightTimes", showNightTimes);
        values.putBoolean("remindersGrid", remindersGrid);
        values.putBoolean("widgetGregorianMonthName", widgetGregorianMonthName);
        values.putBoolean("popupAdhan", popupAdhan);
        values.putBoolean("ongoingPrayer", ongoingPrayer);
        values.putBoolean(OTHER_NOTIFICATIONS_KEY, otherNotifications);
        values.putBoolean("ongoingOnLockScreen", ongoingOnLockScreen);
        values.putBoolean("flipToSilence", flipToSilence);
        values.putBoolean("sunriseAlarm", sunriseAlarm);
        values.putInt("sunriseMinutes", sunriseMinutes);
        values.putBoolean("suhoorAlarm", suhoorAlarm);
        values.putInt("suhoorMinutes", suhoorMinutes);
        values.putBoolean("fastingWeekdays", fastingMondaysAndThursdays);
        values.putBoolean("fastingWhiteDays", fastingWhiteDays);
        values.putBoolean("fastingOccasions", fastingOccasions);
        values.putInt("fastingHour", fastingHour);
        values.putInt("fastingMinute", fastingMinute);
        PresetReminders.snapshot(this, values);
        values.putString(THEME_MODE_KEY, themeMode.name());
        values.putBoolean("english", english);
        values.putBoolean("use24Hour", use24Hour);
        values.putString(NUMBER_STYLE_KEY, numberStyle.name());
        values.putBoolean("customPrayerSettings", customPrayerSettings);
        values.putBoolean(PRAYERS_LOCKED_KEY, prayersLocked);
        values.putInt("allPrayerOffset", allPrayerOffset);
        values.putBoolean("quietEnabled", quietEnabled);
        values.putString("quietMuteMode", globalQuietMode().name());
        values.putString("quietStartSound", quietStartSound.name());
        values.putString("quietEndSound", quietEndSound.name());
        values.putBoolean("quietFriday", quietFriday);
        values.putBoolean("quietTarawih", quietTarawih);
        values.putInt("quietBeforeMinutes", quietBeforeMinutes);
        values.putInt("quietAfterMinutes", quietAfterMinutes);
        values.putInt("fridayHour", fridayHour);
        values.putInt("fridayMinute", fridayMinute);
        values.putInt("fridayQuietBeforeMinutes", fridayQuietBeforeMinutes);
        values.putInt("fridayQuietAfterMinutes", fridayQuietAfterMinutes);
        values.putInt("tarawihDelayMinutes", tarawihDelayMinutes);
        values.putInt("tarawihDurationMinutes", tarawihDurationMinutes);
        values.putInt("tarawihQuietBeforeMinutes", tarawihQuietBeforeMinutes);
        values.putString("reminders", SettingsCollections.writeReminders(reminders));
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            values.putInt(offsetKey(prayer), prayerOffsets[prayer.ordinal()]);
            if (canLockPrayer(prayer)) {
                MuteMode quiet = quickQuiet.get(prayer);
                values.putString(quickQuietKey(prayer), null);
                if (quiet == null) values.putString(quickQuietModeKey(prayer), null);
                else values.putString(quickQuietModeKey(prayer), quiet.name());
            }
            writeProfile(values, prayer, profile(prayer));
        }
        return values;
    }

    private static void writeProfile(Bundle values, PrayerEngine.Prayer prayer, PrayerProfile profile) {
        for (PrayerOption option : PrayerOption.values()) {
            String key = profileKey(prayer, option.name());
            Integer value = profile.overrides.get(option);
            if (value == null) values.putString(key, null);
            else values.putInt(key, value);
        }
        values.putString(profileKey(prayer, "tone"), profile.tone.name());
        values.putString(profileKey(prayer, "recording"), profile.recording);
    }

    public void save() {
        SharedPreferences.Editor edit = preferences.edit();
        Bundle values = snapshot();
        for (String key : values.keySet()) writeValue(edit, key, bundleValue(values, key));
        edit.apply();
    }

    Bundle draftChanges(Bundle baseline) {
        Bundle changes = snapshot();
        for (String key : new ArrayList<>(changes.keySet())) {
            if (Objects.equals(bundleValue(changes, key), bundleValue(baseline, key))) {
                changes.remove(key);
            }
        }
        return changes;
    }

    void saveChanges(Bundle baseline) {
        Bundle changes = draftChanges(baseline);
        if (changes.isEmpty()) return;
        SharedPreferences.Editor edit = preferences.edit();
        migrateLegacyProfiles(edit);
        for (String key : changes.keySet()) writeValue(edit, key, bundleValue(changes, key));
        edit.apply();
    }

    private void migrateLegacyProfiles(SharedPreferences.Editor edit) {
        Map<String, ?> stored = preferences.getAll();
        if (stored.containsKey("customPrayerSettings")) return;
        Bundle migrated = new Bundle();
        boolean customized = false;
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            PrayerProfile profile = new PrayerProfile();
            readLegacyPrayerProfile(stored::get, prayer, profile);
            writeProfile(migrated, prayer, profile);
            customized |= profile.customized();
        }
        migrated.putBoolean("customPrayerSettings", customized);
        for (String key : migrated.keySet()) writeValue(edit, key, bundleValue(migrated, key));
    }

    @SuppressWarnings("deprecation")
    private static Object bundleValue(Bundle values, String key) {
        return values.get(key);
    }

    private static void writeValue(SharedPreferences.Editor editor, String key, Object value) {
        if (value == null) editor.remove(key);
        else if (value instanceof String) editor.putString(key, (String) value);
        else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
        else if (value instanceof Integer) editor.putInt(key, (Integer) value);
        else if (value instanceof Long) editor.putLong(key, (Long) value);
        else throw new IllegalArgumentException("Unsupported settings type for " + key);
    }

    public ZoneId zone() {
        try {
            return ZoneId.of(zoneId);
        } catch (DateTimeException error) {
            return ZoneId.of("Asia/Baghdad");
        }
    }

    public Map<PrayerEngine.Prayer, ZonedDateTime> prayerTimes(LocalDate date) {
        Map<PrayerEngine.Prayer, Integer> offsets = new EnumMap<>(PrayerEngine.Prayer.class);
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            int minutes = prayerOffsets[prayer.ordinal()] + (prayer == PrayerEngine.Prayer.SUNRISE ? 0 : allPrayerOffset);
            if (minutes != 0) offsets.put(prayer, minutes);
        }
        int saudiAdjustment = calendar == HijriEngine.Calendar.SAUDI ? hijriAdjustment : 0;
        return PrayerEngine.calculate(date, latitude, longitude, zone(), method, hanafi, highLatitude, offsets,
                saudiAdjustment, angles);
    }

    int prayerOffset(PrayerEngine.Prayer prayer) {
        return prayer == null ? allPrayerOffset : prayerOffsets[prayer.ordinal()];
    }

    static int steppedPrayerOffset(int original, int step) {
        return Math.max(-MAX_PRAYER_OFFSET, Math.min(MAX_PRAYER_OFFSET, original + step));
    }

    boolean adjustPrayerOffset(PrayerEngine.Prayer prayer, int step) {
        if (prayersLocked) return false;
        int original = prayerOffset(prayer);
        int adjusted = steppedPrayerOffset(original, step);
        if (original == adjusted) return false;
        if (prayer == null) allPrayerOffset = adjusted;
        else prayerOffsets[prayer.ordinal()] = adjusted;
        return true;
    }

    void savePrayerOffset(PrayerEngine.Prayer prayer, int offset) {
        if (prayer == null || prayersLocked || offset == prayerOffset(prayer)) return;
        int minutes = steppedPrayerOffset(offset, 0);
        prayerOffsets[prayer.ordinal()] = minutes;
        preferences.edit().putInt(offsetKey(prayer), minutes).apply();
    }

    static boolean canLockPrayer(PrayerEngine.Prayer prayer) {
        return prayer != null && prayer != PrayerEngine.Prayer.SUNRISE;
    }

    boolean prayersLocked() {
        return prayersLocked;
    }

    void savePrayersLocked(boolean locked) {
        if (locked == prayersLocked) return;
        prayersLocked = locked;
        preferences.edit().putBoolean(PRAYERS_LOCKED_KEY, locked).apply();
    }

    boolean toggleQuickQuiet(PrayerEngine.Prayer prayer) {
        if (prayersLocked || !canLockPrayer(prayer)) return false;
        MuteMode next = switch (quickQuietModeFor(prayer)) {
            case OFF -> MuteMode.VIBRATE;
            case VIBRATE -> MuteMode.SILENT;
            case SILENT -> MuteMode.OFF;
        };
        MuteMode configured = configuredQuietMode(prayer);
        if (next == configured) quickQuiet.remove(prayer);
        else quickQuiet.put(prayer, next);
        return true;
    }

    void clearQuickQuiet(PrayerEngine.Prayer prayer) {
        quickQuiet.remove(prayer);
    }

    boolean hasQuickQuietOverride(PrayerEngine.Prayer prayer) {
        return quickQuiet.containsKey(prayer);
    }

    MuteMode quickQuietModeFor(PrayerEngine.Prayer prayer) {
        if (prayer == null || prayer == PrayerEngine.Prayer.SUNRISE) return MuteMode.OFF;
        MuteMode override = quickQuiet.get(prayer);
        return override == null ? configuredQuietMode(prayer) : override;
    }

    MuteMode globalQuietMode() {
        if (globalQuietModeOverride != null) return globalQuietModeOverride;
        return quietEnabled ? MuteMode.SILENT : MuteMode.OFF;
    }

    MuteMode prayerQuietMode(PrayerEngine.Prayer prayer) {
        return configuredQuietMode(prayer);
    }

    MuteMode effectiveQuietMode(PrayerEngine.Prayer prayer) {
        return quickQuietModeFor(prayer);
    }

    boolean setGlobalQuietMode(MuteMode mode) {
        if (prayersLocked || mode == null) return false;
        if (globalQuietMode() == mode) return false;
        quietEnabled = mode != MuteMode.OFF;
        globalQuietModeOverride = mode;
        return true;
    }

    boolean setPrayerQuietMode(PrayerEngine.Prayer prayer, MuteMode mode) {
        if (prayersLocked || !customPrayerSettings || !canLockPrayer(prayer) || mode == null) return false;
        PrayerProfile profile = profile(prayer);
        MuteMode current = configuredQuietMode(prayer);
        if (current == mode && !quickQuiet.containsKey(prayer)) return false;
        if (mode == globalQuietMode()) profile.overrides.remove(PrayerOption.QUIET_ENABLED);
        else profile.overrides.put(PrayerOption.QUIET_ENABLED, quietModeValue(mode));
        quickQuiet.remove(prayer);
        return true;
    }

    boolean clearPrayerQuietMode(PrayerEngine.Prayer prayer) {
        if (prayersLocked || !customPrayerSettings || !canLockPrayer(prayer)) return false;
        PrayerProfile profile = profile(prayer);
        boolean changed = profile.overrides.remove(PrayerOption.QUIET_ENABLED) != null;
        changed |= quickQuiet.remove(prayer) != null;
        return changed;
    }

    boolean hasPrayerQuietModeOverride(PrayerEngine.Prayer prayer) {
        return customPrayerSettings && canLockPrayer(prayer)
                && profile(prayer).overrides.containsKey(PrayerOption.QUIET_ENABLED);
    }

    private MuteMode configuredQuietMode(PrayerEngine.Prayer prayer) {
        Integer override = customPrayerSettings ? profile(prayer).overrides.get(PrayerOption.QUIET_ENABLED) : null;
        return override == null ? globalQuietMode() : quietModeFromValue(override);
    }

    private static int quietModeValue(MuteMode mode) {
        return switch (mode) {
            case OFF -> 0;
            case SILENT -> 1;
            case VIBRATE -> 2;
        };
    }

    private static MuteMode quietModeFromValue(int value) {
        return switch (value) {
            case 0 -> MuteMode.OFF;
            case 2 -> MuteMode.VIBRATE;
            default -> MuteMode.SILENT;
        };
    }

    public int earlyMinutesFor(PrayerEngine.Prayer prayer) {
        return Math.max(0, Math.min(180, optionFor(prayer, PrayerOption.EARLY_MINUTES)));
    }

    public boolean earlyEnabledFor(PrayerEngine.Prayer prayer) {
        return prayerAlertsEnabledFor(prayer) && optionFor(prayer, PrayerOption.EARLY_ENABLED) != 0;
    }

    public int iqamaMinutesFor(PrayerEngine.Prayer prayer) {
        return Math.max(0, Math.min(180, optionFor(prayer, PrayerOption.IQAMA_MINUTES)));
    }

    public boolean iqamaEnabledFor(PrayerEngine.Prayer prayer) {
        return prayerAlertsEnabledFor(prayer) && optionFor(prayer, PrayerOption.IQAMA_ENABLED) != 0;
    }

    boolean iqamaScheduledForDisplay(PrayerEngine.Prayer prayer) {
        if (!prayerAlertsEnabledFor(prayer)) return false;
        Integer override = customPrayerSettings ? profile(prayer).overrides.get(PrayerOption.IQAMA_ENABLED) : null;
        return override == null || override != 0;
    }

    public Tone toneFor(PrayerEngine.Prayer prayer) {
        if (!prayerAlertsEnabledFor(prayer) || optionFor(prayer, PrayerOption.ADHAN_ENABLED) == 0) return Tone.OFF;
        return selectedToneFor(prayer);
    }

    boolean prayerAlertsEnabledFor(PrayerEngine.Prayer prayer) {
        return optionFor(prayer, PrayerOption.ALERTS_ENABLED) != 0;
    }

    Tone selectedToneFor(PrayerEngine.Prayer prayer) {
        Tone individual = customPrayerSettings && prayer != null ? profile(prayer).tone : Tone.DEFAULT;
        return individual == Tone.DEFAULT ? defaultTone : individual;
    }

    String adhanUriFor(PrayerEngine.Prayer prayer) {
        String recording = customPrayerSettings && prayer != null ? profile(prayer).recording : null;
        return recording == null ? adhanUri : recording;
    }

    boolean usesSharedAdhanSound(PrayerEngine.Prayer prayer) {
        if (prayer == null) return false;
        PrayerProfile profile = profile(prayer);
        return !customPrayerSettings || profile.tone == Tone.DEFAULT && profile.recording == null;
    }

    void selectAdhanSound(PrayerEngine.Prayer prayer, Tone tone, String recording) {
        if (prayersLocked || prayer != null && !customPrayerSettings) return;
        if (prayer == null) {
            defaultTone = tone;
            if (tone == Tone.ADHAN) adhanUri = recording;
        } else {
            PrayerProfile profile = profile(prayer);
            profile.tone = tone;
            if (tone == Tone.DEFAULT) profile.recording = null;
            else if (tone == Tone.ADHAN) profile.recording = recording;
        }
    }

    int volumeFor(PrayerEngine.Prayer prayer) {
        return Math.max(1, Math.min(100, optionFor(prayer, PrayerOption.VOLUME)));
    }

    int fadeFor(PrayerEngine.Prayer prayer) {
        return Math.max(0, Math.min(45, optionFor(prayer, PrayerOption.FADE)));
    }

    boolean popupFor(PrayerEngine.Prayer prayer) {
        return optionFor(prayer, PrayerOption.POPUP) != 0;
    }

    boolean flipFor(PrayerEngine.Prayer prayer) {
        return optionFor(prayer, PrayerOption.FLIP) != 0;
    }

    boolean quietFor(PrayerEngine.Prayer prayer) {
        return prayer != PrayerEngine.Prayer.SUNRISE && optionFor(prayer, PrayerOption.QUIET_ENABLED) != 0;
    }

    boolean hasQuietWindows() {
        if (quietFriday || quietTarawih) return true;
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) if (quietFor(prayer)) return true;
        return false;
    }

    int fridayQuietBefore() {
        return fridayQuietBeforeMinutes < 0 ? quietBeforeMinutes : fridayQuietBeforeMinutes;
    }

    int fridayQuietAfter() {
        return fridayQuietAfterMinutes < 0 ? quietAfterMinutes : fridayQuietAfterMinutes;
    }

    boolean hasPrayerAlerts() {
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            if (prayer != PrayerEngine.Prayer.SUNRISE && prayerAlertsEnabledFor(prayer)
                    && (toneFor(prayer) != Tone.OFF || iqamaEnabledFor(prayer)
                    || (earlyEnabledFor(prayer) && earlyMinutesFor(prayer) > 0))) return true;
        }
        return false;
    }

    PrayerProfile profile(PrayerEngine.Prayer prayer) {
        return prayerProfiles.get(prayer);
    }

    int optionFor(PrayerEngine.Prayer prayer, PrayerOption option) {
        Integer override = prayerOverride(prayer, option);
        return override == null ? generalOption(option) : override;
    }

    Integer prayerOverride(PrayerEngine.Prayer prayer, PrayerOption option) {
        if (option == PrayerOption.QUIET_ENABLED && quickQuiet.containsKey(prayer)) {
            return quietModeValue(quickQuiet.get(prayer));
        }
        return customPrayerSettings && prayer != null ? profile(prayer).overrides.get(option) : null;
    }

    int generalOption(PrayerOption option) {
        switch (option) {
            case ALERTS_ENABLED: return prayerAlertsEnabled ? 1 : 0;
            case EARLY_ENABLED: return earlyEnabled ? 1 : 0;
            case EARLY_MINUTES: return earlyMinutes;
            case ADHAN_ENABLED: return adhanEnabled ? 1 : 0;
            case VOLUME: return audioVolume;
            case FADE: return fadeSeconds;
            case POPUP: return popupAdhan ? 1 : 0;
            case FLIP: return flipToSilence ? 1 : 0;
            case IQAMA_ENABLED: return iqamaEnabled ? 1 : 0;
            case IQAMA_MINUTES: return iqamaMinutes;
            case QUIET_ENABLED: return quietModeValue(globalQuietMode());
            case QUIET_BEFORE: return quietBeforeMinutes;
            case QUIET_AFTER: return quietAfterMinutes;
            default: throw new AssertionError(option);
        }
    }

    void setGeneralOption(PrayerOption option, int value) {
        switch (option) {
            case ALERTS_ENABLED: prayerAlertsEnabled = value != 0; break;
            case EARLY_ENABLED: earlyEnabled = value != 0; break;
            case EARLY_MINUTES: earlyMinutes = value; break;
            case ADHAN_ENABLED: adhanEnabled = value != 0; break;
            case VOLUME: audioVolume = value; break;
            case FADE: fadeSeconds = value; break;
            case POPUP: popupAdhan = value != 0; break;
            case FLIP: flipToSilence = value != 0; break;
            case IQAMA_ENABLED: iqamaEnabled = value != 0; break;
            case IQAMA_MINUTES: iqamaMinutes = value; break;
            case QUIET_ENABLED:
                quietEnabled = value != 0;
                globalQuietModeOverride = null;
                break;
            case QUIET_BEFORE: quietBeforeMinutes = value; break;
            case QUIET_AFTER: quietAfterMinutes = value; break;
            default: throw new AssertionError(option);
        }
    }

    private static String profileKey(PrayerEngine.Prayer prayer, String field) {
        return "profile_" + prayer.name() + "_" + field;
    }

    private static String offsetKey(PrayerEngine.Prayer prayer) {
        return "offset_" + prayer.name();
    }

    static String lockKey(PrayerEngine.Prayer prayer) {
        return "prayerLocked_" + prayer.name();
    }

    static String quickQuietKey(PrayerEngine.Prayer prayer) {
        return "quickQuiet_" + prayer.name();
    }

    static String quickQuietModeKey(PrayerEngine.Prayer prayer) {
        return "quickQuietMode_" + prayer.name();
    }

    static <E extends Enum<E>> E readEnum(E fallback, String name) {
        return readEnum(fallback.getDeclaringClass(), name, fallback);
    }

    static <E extends Enum<E>> E readEnum(Class<E> enumType, String name, E fallback) {
        try {
            return Enum.valueOf(enumType, name);
        } catch (IllegalArgumentException error) {
            return fallback;
        }
    }
}
