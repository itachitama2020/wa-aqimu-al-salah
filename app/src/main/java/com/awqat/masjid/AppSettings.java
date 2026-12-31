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
    static final String HIDDEN_REMINDER_CARDS_KEY = "hiddenReminderCards";
    static final int MAX_PRAYER_OFFSET = 60;
    static final int MAX_ALERT_OFFSET = 180;
    static final int MAX_QUIET_OFFSET = 360;
    static final int MAX_QUIET_DURATION = 2 * MAX_QUIET_OFFSET;
    static final int MIN_FADE_SECONDS = 3;
    static final int MAX_FADE_SECONDS = 60;
    private static final int DEFAULT_FADE_SECONDS = 5;
    static final String FRIDAY_QUIET_START_KEY = "fridayQuietStartOffset";
    static final String FRIDAY_QUIET_END_KEY = "fridayQuietEndOffset";
    static final String FRIDAY_QUIET_DURATION_KEY = "fridayQuietDuration";
    static final String TARAWIH_QUIET_DURATION_KEY = "tarawihQuietDuration";

    enum NumberStyle {
        SYSTEM, ARABIC, ENGLISH;

        static NumberStyle fromStored(String value) {
            return value == null ? SYSTEM : readEnum(SYSTEM, value);
        }
    }

    enum ThemeMode {
        SYSTEM(R.string.theme_mode_system), LIGHT(R.string.theme_mode_light), DARK(R.string.theme_mode_dark),
        CALM(R.string.theme_mode_calm);

        final int label;

        ThemeMode(int label) { this.label = label; }

        boolean isDark(Configuration configuration) {
            return this == DARK || this == CALM || this == SYSTEM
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
        IQAMA_ENABLED, IQAMA_MINUTES, QUIET_ENABLED, QUIET_BEFORE, QUIET_AFTER, QUIET_DURATION, FADE_ENABLED
    }

    enum MuteMode {
        OFF, VIBRATE, SILENT, DND;

        MuteMode next(boolean friday) {
            return switch (this) {
                case OFF -> VIBRATE;
                case VIBRATE -> SILENT;
                case SILENT -> friday ? DND : OFF;
                case DND -> OFF;
            };
        }
    }

    static final class PrayerProfile {
        final Map<PrayerOption, Integer> overrides = new EnumMap<>(PrayerOption.class);
        Tone tone = Tone.DEFAULT;
        String recording;
        String iqamaSound = "";
        String earlySound = "";
        AlertOptions earlyAlertOptions = AlertOptions.LEGACY;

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

    public enum ReminderSound {
        DEFAULT, SINGLE_CLICK_ALT, DOUBLE_CLICK, DOUBLE_CLICK_ALT, BIRD_SHARP, BIRD_SOFT, CANARY, BIRDS_WATER,
        SILENT, ADHAN, TAKBIR, TAKBIR_QATAMI, CUSTOM
    }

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
        final AlertOptions alertOptions;
        final int color;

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
            this(id, title, year, month, day, hour, minute, repeat, fixedCalendar, gregorian, enabled, weekdays,
                    prayer, prayerOffset, repeatCount, sound, customSound, AlertOptions.LEGACY, ReminderColors.DEFAULT_ACCENT);
        }

        Reminder(String id, String title, int year, int month, int day, int hour, int minute, Repeat repeat,
                 HijriEngine.Calendar fixedCalendar, boolean gregorian, boolean enabled, int weekdays,
                 PrayerEngine.Prayer prayer, int prayerOffset, int repeatCount, ReminderSound sound,
                 String customSound, AlertOptions alertOptions, int color) {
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
            this.alertOptions = alertOptions == null ? AlertOptions.LEGACY : alertOptions;
            this.color = ReminderColors.opaque(color);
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
    int allPrayerOffset;
    boolean quietEnabled;
    private MuteMode globalQuietModeOverride;
    private final Map<QuietCueType, String> quietCues = new EnumMap<>(QuietCueType.class);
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
    int stopMoves;
    int adhanStopMoves;
    int earlyStopMoves;
    boolean popupEarly;
    boolean popupReminders;
    static final String SOUND_IN_SILENT_KEY = "soundInSilent";
    boolean soundInSilent;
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
    PresetReminders.Fasting whiteSuhoor;
    Map<PresetReminders.Kind, PresetReminders.Daily> presetDaily;
    private EnumMap<SunriseAlerts.Slot, SunriseAlerts.Rule> sunriseRules;
    ThemeMode themeMode;
    public boolean english;
    public boolean use24Hour;
    NumberStyle numberStyle;
    static final String FRIDAY_MODE_KEY = "fridayQuietMode";
    public boolean quietFriday;
    private MuteMode fridayMode;
    public boolean quietTarawih;
    public int quietBeforeMinutes;
    public int quietAfterMinutes;
    public int fridayHour;
    public int fridayMinute;
    int fridayQuietBeforeMinutes;
    int fridayQuietAfterMinutes;
    private Integer fridayQuietStartOffset;
    private Integer fridayQuietEndOffset;
    private Integer fridayQuietDuration;
    private Integer tarawihQuietDuration;
    public int tarawihDelayMinutes;
    public int tarawihDurationMinutes;
    int tarawihQuietBeforeMinutes;
    public final List<Reminder> reminders = new ArrayList<>();
    ReminderVisibility reminderVisibility = new ReminderVisibility();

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
        globalQuietModeOverride = storedQuietMode == MuteMode.DND ? null : storedQuietMode;
        for (QuietCueType type : QuietCueType.values()) {
            String legacy = values.getString(type.entering ? "quietStartSound" : "quietEndSound", "");
            quietCues.put(type, values.getString(type.key, type.fromLegacy(legacy)));
        }
        boolean readIndividualProfiles = values.getBoolean("customPrayerSettings", false);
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
                    if (parsed != null && parsed != MuteMode.DND) quickQuiet.put(prayer, parsed);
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
                    if (readIndividualProfiles && value instanceof Integer number
                            && (option != PrayerOption.QUIET_ENABLED || number >= 0 && number <= 2)) {
                        profile.overrides.put(option, number);
                    }
                }
                if (readIndividualProfiles) {
                    profile.tone = readEnum(Tone.DEFAULT, values.getString(profileKey(prayer, "tone"), ""));
                    profile.recording = CueSounds.availableSelection(values.getString(profileKey(prayer, "recording"), null));
                    profile.iqamaSound = CueSounds.availableSelection(values.getString(profileKey(prayer, "iqamaSound"), ""));
                    profile.earlySound = CueSounds.availableSelection(values.getString(profileKey(prayer, "earlySound"), ""));
                    profile.earlyAlertOptions = AlertOptions.decode(values.getString(profileKey(prayer, "earlyAlert"), ""));
                }
            } else {
                readLegacyPrayerProfile(values, prayer, profile);
            }
        }
        prayersLocked = values.getBoolean(PRAYERS_LOCKED_KEY, oldLock);
        earlyEnabled = values.getBoolean("earlyEnabled", false);
        adhanEnabled = values.getBoolean("adhanEnabled", true);
        prayerAlertsEnabled = values.getBoolean("prayerAlertsEnabled", true);
        iqamaEnabled = values.getBoolean("iqamaEnabled", false);
        earlyMinutes = values.getInt("earlyMinutes", 15);
        iqamaMinutes = values.getInt("iqamaMinutes", 15);
        adhanUri = CueSounds.availableSelection(values.getString("adhanUri", ""));
        defaultTone = readEnum(Tone.ADHAN, values.getString("defaultTone", ""));
        audioVolume = values.getInt("audioVolume", 100);
        fadeSeconds = values.getInt("fadeSeconds", 0);
        showNightTimes = values.getBoolean("showNightTimes", false);
        remindersGrid = values.getBoolean("remindersGrid", true);
        widgetGregorianMonthName = values.getBoolean("widgetGregorianMonthName", false);
        // Keep the legacy key read-only so a partial save of one category cannot change another.
        int legacyMoves = values.getInt("stopMoves", 1);
        stopMoves = AlertGesture.alertLimit(values.getInt("reminderStopMoves", legacyMoves));
        earlyStopMoves = AlertGesture.alertLimit(values.getInt("earlyStopMoves", legacyMoves));
        adhanStopMoves = AlertGesture.limit(values.getInt("adhanStopMoves", 1));
        popupEarly = values.getBoolean("popupEarly", true);
        popupReminders = values.getBoolean("popupReminders", true);
        soundInSilent = values.getBoolean(SOUND_IN_SILENT_KEY, false);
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
        sunriseRules = SunriseAlerts.load(this, values);
        themeMode = ThemeMode.fromStored(values.getString(THEME_MODE_KEY, null), values.get("darkTheme"));
        english = values.getBoolean("english", false);
        use24Hour = values.getBoolean("use24Hour", false);
        numberStyle = NumberStyle.fromStored(values.getString(NUMBER_STYLE_KEY, null));
        fridayMode = readEnum(MuteMode.class, values.getString(FRIDAY_MODE_KEY, ""), null);
        quietFriday = fridayMode == null ? values.getBoolean("quietFriday", false) : fridayMode != MuteMode.OFF;
        quietTarawih = values.getBoolean("quietTarawih", false);
        quietBeforeMinutes = values.getInt("quietBeforeMinutes", 0);
        quietAfterMinutes = values.getInt("quietAfterMinutes", 30);
        fridayHour = values.getInt("fridayHour", -1);
        fridayMinute = values.getInt("fridayMinute", 0);
        fridayQuietBeforeMinutes = values.getInt("fridayQuietBeforeMinutes", -1);
        fridayQuietAfterMinutes = values.getInt("fridayQuietAfterMinutes", -1);
        fridayQuietStartOffset = values.get(FRIDAY_QUIET_START_KEY) instanceof Integer start ? start : null;
        fridayQuietEndOffset = values.get(FRIDAY_QUIET_END_KEY) instanceof Integer end ? end : null;
        fridayQuietDuration = values.get(FRIDAY_QUIET_DURATION_KEY) instanceof Integer duration ? duration : null;
        // Previously the ordinary Dhuhr window also ran on Fridays. Preserve it once
        // when there was no enabled Friday-specific rule, then keep both independent.
        if (fridayMode == null && !quietFriday && quickQuietModeFor(PrayerEngine.Prayer.DHUHR) != MuteMode.OFF
                && fridayHour < 0 && fridayQuietStartOffset == null && fridayQuietDuration == null
                && fridayQuietEndOffset == null && fridayQuietBeforeMinutes < 0 && fridayQuietAfterMinutes < 0) {
            fridayMode = quickQuietModeFor(PrayerEngine.Prayer.DHUHR);
            quietFriday = true;
            fridayQuietStartOffset = -quietLeadFor(PrayerEngine.Prayer.DHUHR);
            fridayQuietDuration = quietDurationFor(PrayerEngine.Prayer.DHUHR);
        }
        tarawihQuietDuration = values.get(TARAWIH_QUIET_DURATION_KEY) instanceof Integer duration ? duration : null;
        tarawihDelayMinutes = values.getInt("tarawihDelayMinutes", 20);
        tarawihDurationMinutes = values.getInt("tarawihDurationMinutes", 60);
        tarawihQuietBeforeMinutes = values.getInt("tarawihQuietBeforeMinutes", 0);
        reminders.clear();
        places.clear();
        voices.clear();
        SettingsCollections.readReminders(values.getString("reminders", "[]"), reminders);
        reminderVisibility = ReminderVisibility.decode(values.getString(HIDDEN_REMINDER_CARDS_KEY, "{}"));
        SettingsCollections.readPlaces(values.getString("savedPlaces", "[]"), places);
        SettingsCollections.readVoices(values.getString("voiceLibrary", "{}"), voices);
        voices.remove(CueSounds.RETIRED_HIJAZI_ADHAN);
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
        values.putInt("reminderStopMoves", AlertGesture.alertLimit(stopMoves));
        values.putInt("earlyStopMoves", AlertGesture.alertLimit(earlyStopMoves));
        values.putInt("adhanStopMoves", AlertGesture.limit(adhanStopMoves));
        values.putBoolean("popupEarly", popupEarly);
        values.putBoolean("popupReminders", popupReminders);
        values.putBoolean(SOUND_IN_SILENT_KEY, soundInSilent);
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
        SunriseAlerts.snapshot(this, values);
        values.putString(THEME_MODE_KEY, themeMode.name());
        values.putBoolean("english", english);
        values.putBoolean("use24Hour", use24Hour);
        values.putString(NUMBER_STYLE_KEY, numberStyle.name());
        values.putBoolean("customPrayerSettings", true);
        values.putBoolean(PRAYERS_LOCKED_KEY, prayersLocked);
        values.putInt("allPrayerOffset", allPrayerOffset);
        values.putBoolean("quietEnabled", quietEnabled);
        values.putString("quietMuteMode", globalQuietMode().name());
        for (QuietCueType type : QuietCueType.values()) values.putString(type.key, quietCue(type));
        values.putBoolean("quietFriday", quietFriday);
        values.putString(FRIDAY_MODE_KEY, fridayQuietMode().name());
        values.putBoolean("quietTarawih", quietTarawih);
        values.putInt("quietBeforeMinutes", quietBeforeMinutes);
        values.putInt("quietAfterMinutes", quietAfterMinutes);
        values.putInt("fridayHour", fridayHour);
        values.putInt("fridayMinute", fridayMinute);
        values.putInt("fridayQuietBeforeMinutes", fridayQuietBeforeMinutes);
        values.putInt("fridayQuietAfterMinutes", fridayQuietAfterMinutes);
        if (fridayQuietStartOffset == null) values.putString(FRIDAY_QUIET_START_KEY, null);
        else values.putInt(FRIDAY_QUIET_START_KEY, fridayQuietStartOffset);
        if (fridayQuietEndOffset == null) values.putString(FRIDAY_QUIET_END_KEY, null);
        else values.putInt(FRIDAY_QUIET_END_KEY, fridayQuietEndOffset);
        if (fridayQuietDuration == null) values.putString(FRIDAY_QUIET_DURATION_KEY, null);
        else values.putInt(FRIDAY_QUIET_DURATION_KEY, fridayQuietDuration);
        if (tarawihQuietDuration == null) values.putString(TARAWIH_QUIET_DURATION_KEY, null);
        else values.putInt(TARAWIH_QUIET_DURATION_KEY, tarawihQuietDuration);
        values.putInt("tarawihDelayMinutes", tarawihDelayMinutes);
        values.putInt("tarawihDurationMinutes", tarawihDurationMinutes);
        values.putInt("tarawihQuietBeforeMinutes", tarawihQuietBeforeMinutes);
        values.putString("reminders", SettingsCollections.writeReminders(reminders));
        values.putString(HIDDEN_REMINDER_CARDS_KEY, reminderVisibility.encode());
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
        values.putString(profileKey(prayer, "iqamaSound"), profile.iqamaSound.isEmpty() ? null : profile.iqamaSound);
        values.putString(profileKey(prayer, "earlySound"), profile.earlySound.isEmpty() ? null : profile.earlySound);
        values.putString(profileKey(prayer, "earlyAlert"),
                profile.earlyAlertOptions.equals(AlertOptions.LEGACY) ? null : profile.earlyAlertOptions.encode());
    }

    public void save() {
        SharedPreferences.Editor edit = preferences.edit();
        Bundle values = snapshot();
        for (String key : values.keySet()) writeValue(edit, key, bundleValue(values, key));
        edit.apply();
    }

    void saveReminderVisibility() {
        preferences.edit().putString(HIDDEN_REMINDER_CARDS_KEY, reminderVisibility.encode()).apply();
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
        // Freeze inherited choices before the former master switches can change them.
        if (changes.containsKey(OTHER_NOTIFICATIONS_KEY) || changes.containsKey("popupReminders")) {
            for (var slot : SunriseAlerts.Slot.values()) {
                if (!preferences.contains(slot.key)) changes.putString(slot.key, sunrise(slot).encode());
            }
        }
        for (String key : changes.keySet()) writeValue(edit, key, bundleValue(changes, key));
        edit.apply();
    }

    private void migrateLegacyProfiles(SharedPreferences.Editor edit) {
        Map<String, ?> stored = preferences.getAll();
        if (Boolean.TRUE.equals(stored.get("customPrayerSettings"))) return;
        Bundle migrated = new Bundle();
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            PrayerProfile profile = new PrayerProfile();
            if (!stored.containsKey("customPrayerSettings")) readLegacyPrayerProfile(stored::get, prayer, profile);
            writeProfile(migrated, prayer, profile);
        }
        migrated.putBoolean("customPrayerSettings", true);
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
            int minutes = prayerOffset(prayer);
            if (minutes != 0) offsets.put(prayer, minutes);
        }
        int saudiAdjustment = calendar == HijriEngine.Calendar.SAUDI ? hijriAdjustment : 0;
        return PrayerEngine.calculate(date, latitude, longitude, zone(), method, hanafi, highLatitude, offsets,
                saudiAdjustment, angles);
    }

    int prayerOffset(PrayerEngine.Prayer prayer) {
        return prayerOffsets[prayer.ordinal()] + legacyAdjustment(prayer);
    }

    private int legacyAdjustment(PrayerEngine.Prayer prayer) {
        return prayer == PrayerEngine.Prayer.SUNRISE ? 0 : allPrayerOffset;
    }

    int baselinePrayerOffset(PrayerEngine.Prayer prayer, Bundle baseline) {
        if (baseline == null) return prayerOffset(prayer);
        int shared = prayer == PrayerEngine.Prayer.SUNRISE ? 0 : baseline.getInt("allPrayerOffset");
        return baseline.getInt(offsetKey(prayer)) + shared;
    }

    boolean setPrayerOffset(PrayerEngine.Prayer prayer, int offset, int baseline) {
        if (prayer == null || prayersLocked) return false;
        int minimum = Math.min(baseline, -MAX_PRAYER_OFFSET);
        int maximum = Math.max(baseline, MAX_PRAYER_OFFSET);
        int adjusted = Math.max(minimum, Math.min(maximum, offset));
        if (adjusted == prayerOffset(prayer)) return false;
        prayerOffsets[prayer.ordinal()] = adjusted - legacyAdjustment(prayer);
        return true;
    }

    void savePrayerOffset(PrayerEngine.Prayer prayer, int offset) {
        if (prayer == null || !setPrayerOffset(prayer, offset, prayerOffset(prayer))) return;
        preferences.edit().putInt(offsetKey(prayer), prayerOffsets[prayer.ordinal()]).apply();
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

    MuteMode fridayQuietMode() {
        if (!quietFriday) return MuteMode.OFF;
        return fridayMode == null || fridayMode == MuteMode.OFF ? MuteMode.SILENT : fridayMode;
    }

    boolean setFridayQuietMode(MuteMode mode) {
        if (prayersLocked || mode == null || mode == fridayQuietMode()) return false;
        fridayMode = mode;
        quietFriday = mode != MuteMode.OFF;
        return true;
    }

    MuteMode quickQuietModeFor(PrayerEngine.Prayer prayer, LocalDate day) {
        return prayer != null && prayer.isFridayPrayer(day) ? fridayQuietMode() : quickQuietModeFor(prayer);
    }

    boolean toggleQuickQuiet(PrayerEngine.Prayer prayer, LocalDate day) {
        if (prayer == null || !prayer.isFridayPrayer(day)) return toggleQuickQuiet(prayer);
        return setFridayQuietMode(fridayQuietMode().next(true));
    }

    boolean toggleQuickQuiet(PrayerEngine.Prayer prayer) {
        if (prayersLocked || !canLockPrayer(prayer)) return false;
        MuteMode next = quickQuietModeFor(prayer).next(false);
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

    boolean setPrayerQuietMode(PrayerEngine.Prayer prayer, MuteMode mode) {
        if (prayersLocked || !canLockPrayer(prayer) || mode == null || mode == MuteMode.DND) return false;
        PrayerProfile profile = profile(prayer);
        MuteMode current = configuredQuietMode(prayer);
        if (current == mode && !quickQuiet.containsKey(prayer)) return false;
        profile.overrides.put(PrayerOption.QUIET_ENABLED, quietModeValue(mode));
        quickQuiet.remove(prayer);
        return true;
    }

    private MuteMode configuredQuietMode(PrayerEngine.Prayer prayer) {
        Integer override = profile(prayer).overrides.get(PrayerOption.QUIET_ENABLED);
        return override == null ? globalQuietMode() : quietModeFromValue(override);
    }

    private static int quietModeValue(MuteMode mode) {
        return switch (mode) {
            case OFF -> 0;
            case SILENT -> 1;
            case VIBRATE -> 2;
            case DND -> throw new IllegalArgumentException("DND is only available for Friday");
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
        return Math.max(0, -earlyOffsetFor(prayer));
    }

    int earlyOffsetFor(PrayerEngine.Prayer prayer) {
        return timingOffsetFor(prayer, PrayerOption.EARLY_MINUTES);
    }

    int timingOffsetFor(PrayerEngine.Prayer prayer, PrayerOption option) {
        return signedPrayerValue(option, optionFor(prayer, option));
    }

    public boolean earlyEnabledFor(PrayerEngine.Prayer prayer) {
        return prayerAlertsEnabledFor(prayer) && optionFor(prayer, PrayerOption.EARLY_ENABLED) != 0;
    }

    public int iqamaMinutesFor(PrayerEngine.Prayer prayer) {
        return timingOffsetFor(prayer, PrayerOption.IQAMA_MINUTES);
    }

    public boolean iqamaEnabledFor(PrayerEngine.Prayer prayer) {
        return prayerAlertsEnabledFor(prayer) && optionFor(prayer, PrayerOption.IQAMA_ENABLED) != 0;
    }

    boolean iqamaScheduledForDisplay(PrayerEngine.Prayer prayer) {
        if (!prayerAlertsEnabledFor(prayer)) return false;
        Integer override = profile(prayer).overrides.get(PrayerOption.IQAMA_ENABLED);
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
        Tone individual = prayer != null ? profile(prayer).tone : Tone.DEFAULT;
        return individual == Tone.DEFAULT ? defaultTone : individual;
    }

    String adhanUriFor(PrayerEngine.Prayer prayer) {
        PrayerProfile profile = prayer == null ? null : profile(prayer);
        if (profile != null && profile.tone == Tone.ADHAN) {
            return profile.recording == null ? "" : profile.recording;
        }
        String recording = profile == null ? null : profile.recording;
        return recording == null ? adhanUri : recording;
    }

    void selectAdhanSound(PrayerEngine.Prayer prayer, Tone tone, String recording) {
        if (prayersLocked) return;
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

    static final String IQAMA_NO_SOUND = "silent";
    static final String EARLY_NO_SOUND = IQAMA_NO_SOUND;

    SunriseAlerts.Rule sunrise(SunriseAlerts.Slot slot) {
        var rule = sunriseRules.get(slot);
        return usableSunriseSound(rule.sound()) ? rule : rule.withSound(CueSounds.EARLY_DEFAULT);
    }

    private boolean usableSunriseSound(String sound) {
        return sound != null && !sound.isEmpty() && CueSounds.offered(sound)
                && (availableEarlySound(sound) || ReminderAudio.validCustomSound(sound));
    }

    void setSunrise(SunriseAlerts.Slot slot, SunriseAlerts.Rule rule) {
        if (!prayersLocked && rule.slot() == slot && usableSunriseSound(rule.sound())) sunriseRules.put(slot, rule);
    }

    String quietCue(QuietCueType type) {
        String sound = quietCues.get(type);
        if (sound == null || sound.isEmpty() || !availableEarlySound(sound) || !CueSounds.offered(sound)) {
            return type.fromLegacy("");
        }
        return sound;
    }

    void setQuietCue(QuietCueType type, String sound) {
        if (!prayersLocked && availableEarlySound(sound) && !sound.isEmpty() && CueSounds.offered(sound)) {
            quietCues.put(type, sound);
        }
    }

    String earlySoundFor(PrayerEngine.Prayer prayer) {
        String sound = canLockPrayer(prayer) ? profile(prayer).earlySound : "";
        return availableEarlySound(sound) ? sound : "";
    }

    AlertOptions earlyAlertOptions(PrayerEngine.Prayer prayer) {
        return canLockPrayer(prayer) ? profile(prayer).earlyAlertOptions : AlertOptions.LEGACY;
    }

    void selectEarlySound(PrayerEngine.Prayer prayer, String sound) {
        if (!prayersLocked && canLockPrayer(prayer) && availableEarlySound(sound)) {
            profile(prayer).earlySound = sound;
        }
    }

    private boolean availableEarlySound(String sound) {
        return sound != null && (sound.isEmpty() || CueSounds.BUILT_IN.containsKey(sound) || voices.containsKey(sound));
    }

    String iqamaSoundFor(PrayerEngine.Prayer prayer) {
        return prayer == null ? "" : profile(prayer).iqamaSound;
    }

    void selectIqamaSound(PrayerEngine.Prayer prayer, String sound) {
        if (!prayersLocked && canLockPrayer(prayer)) profile(prayer).iqamaSound = sound;
    }

    int volumeFor(PrayerEngine.Prayer prayer) {
        return Math.max(1, Math.min(100, optionFor(prayer, PrayerOption.VOLUME)));
    }

    int fadeFor(PrayerEngine.Prayer prayer) {
        return fadeEnabledFor(prayer) ? fadeDurationFor(prayer) : 0;
    }

    boolean fadeEnabledFor(PrayerEngine.Prayer prayer) {
        Integer enabled = prayerOverride(prayer, PrayerOption.FADE_ENABLED);
        return enabled == null ? optionFor(prayer, PrayerOption.FADE) > 0 : enabled == 1;
    }

    int fadeDurationFor(PrayerEngine.Prayer prayer) {
        int seconds = optionFor(prayer, PrayerOption.FADE);
        return seconds > 0 ? clampFadeSeconds(seconds) : DEFAULT_FADE_SECONDS;
    }

    void setFadeEnabled(PrayerEngine.Prayer prayer, boolean enabled) {
        if (prayersLocked || !canLockPrayer(prayer)) return;
        profile(prayer).overrides.put(PrayerOption.FADE_ENABLED, enabled ? 1 : 0);
    }

    void setFadeDuration(PrayerEngine.Prayer prayer, int seconds) {
        if (prayersLocked || !canLockPrayer(prayer)) return;
        setFadeEnabled(prayer, fadeEnabledFor(prayer));
        profile(prayer).overrides.put(PrayerOption.FADE, clampFadeSeconds(seconds));
    }

    static int clampFadeSeconds(int seconds) {
        return Math.max(MIN_FADE_SECONDS, Math.min(MAX_FADE_SECONDS, seconds));
    }

    boolean popupFor(PrayerEngine.Prayer prayer) {
        return optionFor(prayer, PrayerOption.POPUP) != 0;
    }

    boolean flipFor(PrayerEngine.Prayer prayer) {
        return optionFor(prayer, PrayerOption.FLIP) != 0;
    }

    boolean hasMixedAdhanBehavior(PrayerOption option) {
        boolean first = optionFor(PrayerEngine.Prayer.FAJR, option) != 0;
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            if (canLockPrayer(prayer) && (optionFor(prayer, option) != 0) != first) return true;
        }
        return false;
    }

    void setAdhanBehaviorForAll(PrayerOption option, boolean enabled) {
        if (prayersLocked) return;
        switch (option) {
            case POPUP -> popupAdhan = enabled;
            case FLIP -> flipToSilence = enabled;
            default -> throw new IllegalArgumentException("Not a shared adhan setting");
        }
        for (PrayerProfile profile : prayerProfiles.values()) profile.overrides.remove(option);
    }

    boolean quietFor(PrayerEngine.Prayer prayer) {
        return prayer != PrayerEngine.Prayer.SUNRISE && optionFor(prayer, PrayerOption.QUIET_ENABLED) != 0;
    }

    boolean hasQuietWindows() {
        if (quietFriday || quietTarawih) return true;
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) if (quietFor(prayer)) return true;
        return false;
    }

    int quietLeadFor(PrayerEngine.Prayer prayer) {
        return -timingOffsetFor(prayer, PrayerOption.QUIET_BEFORE);
    }

    int quietDurationFor(PrayerEngine.Prayer prayer) {
        Integer storedDuration = prayerOverride(prayer, PrayerOption.QUIET_DURATION);
        // Legacy preferences stored the end relative to adhan, so derive the length before changing either bound.
        return storedDuration == null ? durationBetween(quietLeadFor(prayer), timingOffsetFor(prayer, PrayerOption.QUIET_AFTER))
                : clampQuietDuration(storedDuration);
    }

    void setQuietLead(PrayerEngine.Prayer prayer, int lead) {
        if (prayersLocked || !canLockPrayer(prayer)) return;
        setQuietDuration(prayer, quietDurationFor(prayer));
        profile(prayer).overrides.put(PrayerOption.QUIET_BEFORE, clampOffset(lead, MAX_QUIET_OFFSET));
    }

    void setQuietDuration(PrayerEngine.Prayer prayer, int duration) {
        if (prayersLocked || !canLockPrayer(prayer)) return;
        profile(prayer).overrides.put(PrayerOption.QUIET_DURATION, clampQuietDuration(duration));
    }

    int fridayQuietBefore() {
        return fridayQuietBeforeMinutes < 0 ? quietBeforeMinutes : fridayQuietBeforeMinutes;
    }

    int fridayQuietAfter() {
        return fridayQuietAfterMinutes < 0 ? quietAfterMinutes : fridayQuietAfterMinutes;
    }

    int fridayQuietOffset(boolean starting) {
        Integer signed = starting ? fridayQuietStartOffset : fridayQuietEndOffset;
        if (signed != null) return clampOffset(signed, MAX_QUIET_OFFSET);
        PrayerOption option = starting ? PrayerOption.QUIET_BEFORE : PrayerOption.QUIET_AFTER;
        return signedPrayerValue(option, starting ? fridayQuietBefore() : fridayQuietAfter());
    }

    void setFridayQuietOffset(boolean starting, int offset) {
        fridayQuietDuration = null;
        int signed = clampOffset(offset, MAX_QUIET_OFFSET);
        if (starting) {
            fridayQuietStartOffset = signed;
            fridayQuietBeforeMinutes = Math.max(0, -signed);
        } else {
            fridayQuietEndOffset = signed;
            fridayQuietAfterMinutes = Math.max(0, signed);
        }
    }

    int fridayQuietLead() {
        return -fridayQuietOffset(true);
    }

    int fridayQuietDuration() {
        return fridayQuietDuration == null ? durationBetween(fridayQuietLead(), fridayQuietOffset(false))
                : clampQuietDuration(fridayQuietDuration);
    }

    void setFridayQuietLead(int lead) {
        if (prayersLocked) return;
        int previousDuration = fridayQuietDuration();
        setFridayQuietOffset(true, -clampOffset(lead, MAX_QUIET_OFFSET));
        fridayQuietDuration = previousDuration;
    }

    void setFridayQuietDuration(int duration) {
        if (!prayersLocked) fridayQuietDuration = clampQuietDuration(duration);
    }

    // Isha on this civil date belongs to the Hijri night of the following day.
    boolean isTarawihNight(LocalDate day) {
        return HijriEngine.date(day.plusDays(1), calendar, hijriAdjustment).month == 9;
    }

    int tarawihStartOffset() {
        return clampOffset(tarawihDelayMinutes, MAX_ALERT_OFFSET);
    }

    int tarawihQuietOffset(boolean starting) {
        PrayerOption option = starting ? PrayerOption.QUIET_BEFORE : PrayerOption.QUIET_AFTER;
        return signedPrayerValue(option, starting ? tarawihQuietBeforeMinutes : tarawihDurationMinutes);
    }

    void setTarawihQuietOffset(boolean starting, int offset) {
        tarawihQuietDuration = null;
        if (starting) tarawihQuietBeforeMinutes = storedPrayerValue(PrayerOption.QUIET_BEFORE, offset);
        else tarawihDurationMinutes = storedPrayerValue(PrayerOption.QUIET_AFTER, offset);
    }

    int tarawihQuietLead() {
        return -tarawihQuietOffset(true);
    }

    int tarawihQuietDuration() {
        return tarawihQuietDuration == null ? durationBetween(tarawihQuietLead(), tarawihQuietOffset(false))
                : clampQuietDuration(tarawihQuietDuration);
    }

    void setTarawihQuietLead(int lead) {
        if (prayersLocked) return;
        int previousDuration = tarawihQuietDuration();
        setTarawihQuietOffset(true, -clampOffset(lead, MAX_QUIET_OFFSET));
        tarawihQuietDuration = previousDuration;
    }

    void setTarawihQuietDuration(int duration) {
        if (!prayersLocked) tarawihQuietDuration = clampQuietDuration(duration);
    }

    private static int durationBetween(int lead, int oldEndOffset) {
        return clampQuietDuration(lead + oldEndOffset);
    }

    private static int clampQuietDuration(int minutes) {
        return Math.max(0, Math.min(MAX_QUIET_DURATION, minutes));
    }

    int suhoorOffset() {
        return signedPrayerValue(PrayerOption.EARLY_MINUTES, suhoorMinutes);
    }

    static boolean isSignedPrayerOption(PrayerOption option) {
        return switch (option) {
            case EARLY_MINUTES, IQAMA_MINUTES, QUIET_BEFORE, QUIET_AFTER -> true;
            default -> false;
        };
    }

    static int signedPrayerLimit(PrayerOption option) {
        return switch (option) {
            case EARLY_MINUTES, IQAMA_MINUTES -> MAX_ALERT_OFFSET;
            case QUIET_BEFORE, QUIET_AFTER -> MAX_QUIET_OFFSET;
            default -> throw new IllegalArgumentException(option.name());
        };
    }

    static int signedPrayerValue(PrayerOption option, int stored) {
        if (!isSignedPrayerOption(option)) return stored;
        int bounded = clampOffset(stored, signedPrayerLimit(option));
        return option == PrayerOption.EARLY_MINUTES || option == PrayerOption.QUIET_BEFORE ? -bounded : bounded;
    }

    static int storedPrayerValue(PrayerOption option, int signed) {
        // The earlier option keys stored magnitudes for early alerts and quiet starts.
        return signedPrayerValue(option, signed);
    }

    private static int clampOffset(int value, int limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    boolean hasPrayerAlerts() {
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            if (prayer != PrayerEngine.Prayer.SUNRISE && prayerAlertsEnabledFor(prayer)
                    && (toneFor(prayer) != Tone.OFF || iqamaEnabledFor(prayer)
                    || (earlyEnabledFor(prayer) && earlyOffsetFor(prayer) != 0))) return true;
        }
        return false;
    }

    PrayerProfile profile(PrayerEngine.Prayer prayer) {
        return prayerProfiles.get(prayer);
    }

    int optionFor(PrayerEngine.Prayer prayer, PrayerOption option) {
        if (option == PrayerOption.QUIET_DURATION) return quietDurationFor(prayer);
        if (option == PrayerOption.FADE_ENABLED) return fadeEnabledFor(prayer) ? 1 : 0;
        Integer override = prayerOverride(prayer, option);
        return override == null ? legacyPrayerDefault(option) : override;
    }

    Integer prayerOverride(PrayerEngine.Prayer prayer, PrayerOption option) {
        if (option == PrayerOption.QUIET_ENABLED && quickQuiet.containsKey(prayer)) {
            return quietModeValue(quickQuiet.get(prayer));
        }
        return prayer != null ? profile(prayer).overrides.get(option) : null;
    }

    private int legacyPrayerDefault(PrayerOption option) {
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
