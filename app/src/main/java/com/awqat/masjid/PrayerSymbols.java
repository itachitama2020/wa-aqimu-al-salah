package com.awqat.masjid;

final class PrayerSymbols {
    private PrayerSymbols() {}

    static boolean alertsOff(AppSettings settings, PrayerEngine.Prayer prayer) {
        return adhanOff(settings, prayer) && !settings.earlyEnabledFor(prayer) && !settings.iqamaEnabledFor(prayer);
    }

    static boolean adhanOff(AppSettings settings, PrayerEngine.Prayer prayer) {
        return prayer != PrayerEngine.Prayer.SUNRISE && settings.toneFor(prayer) == AppSettings.Tone.OFF;
    }

    static String glyph(PrayerEngine.Prayer prayer, boolean alertsOff) {
        if (alertsOff) return "alerts-blocked";
        return switch (prayer) {
            case FAJR -> "morning-star";
            case SUNRISE -> "sunrise";
            case DHUHR, ASR -> "sun";
            case MAGHRIB -> "sunset";
            case ISHA -> "moon";
        };
    }
}
