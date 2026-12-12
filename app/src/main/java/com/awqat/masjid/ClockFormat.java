package com.awqat.masjid;

import java.time.ZonedDateTime;

final class ClockFormat {
    private ClockFormat() {}

    static String time(AppSettings settings, ZonedDateTime time) {
        return time(settings, time, settings.english);
    }

    static String time(AppSettings settings, ZonedDateTime time, boolean english) {
        return clock(settings, time.getHour(), time.getMinute(), english);
    }

    static String clock(AppSettings settings, int hour, int minute) {
        return clock(settings, hour, minute, settings.english);
    }

    private static String clock(AppSettings settings, int hour, int minute, boolean english) {
        String minuteText = minute < 10 ? "0" + minute : Integer.toString(minute);
        if (settings.use24Hour) {
            String hourText = hour < 10 ? "0" + hour : Integer.toString(hour);
            return formatted(hourText + ":" + minuteText, settings, english);
        }

        int hourOfPeriod = hour % 12;
        String period = english ? (hour < 12 ? "AM" : "PM") : (hour < 12 ? "ص" : "م");
        return formatted((hourOfPeriod == 0 ? 12 : hourOfPeriod) + ":" + minuteText + "\u00a0" + period,
                settings, english);
    }

    private static String formatted(String text, AppSettings settings, boolean english) {
        String localized = DisplayFormat.digits(text, settings.numberStyle);
        return english ? localized : "\u2066" + localized + "\u2069";
    }
}
