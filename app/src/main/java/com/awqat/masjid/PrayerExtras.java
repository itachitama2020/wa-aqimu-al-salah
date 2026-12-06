package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;

final class PrayerExtras {
    private PrayerExtras() {}

    static final class Night {
        final ZonedDateTime middle;
        final ZonedDateTime lastThird;

        Night(ZonedDateTime sunset, ZonedDateTime dawn) {
            long seconds = Math.max(0, Duration.between(sunset, dawn).getSeconds());
            middle = sunset.plusSeconds(seconds / 2);
            lastThird = sunset.plusSeconds(seconds * 2 / 3);
        }
    }

    static Night night(AppSettings settings, LocalDate date) {
        ZonedDateTime sunset = PrayerEngine.sunset(date, settings.latitude, settings.longitude, settings.zone())
                .atZone(settings.zone());
        ZonedDateTime dawn = settings.prayerTimes(date.plusDays(1)).get(PrayerEngine.Prayer.FAJR);
        return new Night(sunset, dawn);
    }

    static final class Slot {
        final PrayerEngine.Prayer prayer;
        final LocalDate date;
        final ZonedDateTime at;

        Slot(PrayerEngine.Prayer prayer, LocalDate date, ZonedDateTime at) {
            this.prayer = prayer;
            this.date = date;
            this.at = at;
        }
    }

    static Slot next(AppSettings settings, Instant now, boolean iqama, Map<PrayerEngine.Prayer, ZonedDateTime> todayTimes) {
        LocalDate today = now.atZone(settings.zone()).toLocalDate();
        Slot winner = null;
        for (int offset = -1; offset <= 2; offset++) {
            LocalDate date = today.plusDays(offset);
            Map<PrayerEngine.Prayer, ZonedDateTime> dayTimes = offset == 0 && todayTimes != null
                    ? todayTimes : settings.prayerTimes(date);
            for (Map.Entry<PrayerEngine.Prayer, ZonedDateTime> entry : dayTimes.entrySet()) {
                PrayerEngine.Prayer prayer = entry.getKey();
                if (prayer == PrayerEngine.Prayer.SUNRISE || entry.getValue() == null) continue;
                if (iqama && !settings.iqamaScheduledForDisplay(prayer)) continue;
                ZonedDateTime time = iqama ? entry.getValue().plusMinutes(settings.iqamaMinutesFor(prayer)) : entry.getValue();
                if (time.toInstant().isAfter(now) && (winner == null || time.isBefore(winner.at))) {
                    winner = new Slot(prayer, date, time);
                }
            }
        }
        return winner;
    }

    static String occasion(HijriEngine.Date date) {
        if (date.month == 1 && date.day == 1) return tr("رأس السنة الهجرية");
        if (date.month == 1 && date.day == 10) return tr("عاشوراء");
        if (date.month == 9 && date.day == 1) return tr("بداية رمضان");
        if (date.month == 10 && date.day == 1) return tr("عيد الفطر");
        if (date.month == 12 && date.day == 9) return tr("يوم عرفة");
        if (date.month == 12 && date.day == 10) return tr("عيد الأضحى");
        return "";
    }

    static String recommendedFast(AppSettings settings, LocalDate date, HijriEngine.Date lunar) {
        if (lunar.month == 9 || (lunar.month == 10 && lunar.day == 1)
                || (lunar.month == 12 && lunar.day >= 10 && lunar.day <= 13)) return "";
        if (settings.fastingOccasions) {
            if (lunar.month == 1 && lunar.day == 9) return tr("تاسوعاء");
            if (lunar.month == 1 && lunar.day == 10) return tr("عاشوراء");
            if (lunar.month == 12 && lunar.day == 9) return tr("عرفة لغير الحاج");
        }
        if (settings.fastingWhiteDays && lunar.day >= 13 && lunar.day <= 15) return tr("الأيام البيض");
        if (settings.fastingMondaysAndThursdays) {
            if (date.getDayOfWeek() == DayOfWeek.MONDAY) return tr("صيام الاثنين");
            if (date.getDayOfWeek() == DayOfWeek.THURSDAY) return tr("صيام الخميس");
        }
        return "";
    }
}
