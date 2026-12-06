package com.awqat.masjid;

import java.time.ZonedDateTime;

final class ClockFormat {
    private ClockFormat() {}

    static String time(AppSettings settings, ZonedDateTime time) {
        return clock(settings, time.getHour(), time.getMinute());
    }

    static String clock(AppSettings settings, int hour, int minute) {
        String minuteText = minute < 10 ? "0" + minute : Integer.toString(minute);
        if (settings.use24Hour) {
            String hourText = hour < 10 ? "0" + hour : Integer.toString(hour);
            return formatted(hourText + ":" + minuteText, settings);
        }

        int hourOfPeriod = hour % 12;
        String period = settings.english ? (hour < 12 ? "AM" : "PM") : (hour < 12 ? "ص" : "م");
        return formatted((hourOfPeriod == 0 ? 12 : hourOfPeriod) + ":" + minuteText + "\u00a0" + period,
                settings);
    }

    private static String formatted(String text, AppSettings settings) {
        String localized = DisplayFormat.digits(text, settings.numberStyle);
        return settings.english ? localized : "\u2066" + localized + "\u2069";
    }
}
