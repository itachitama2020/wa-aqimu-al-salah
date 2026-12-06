package com.awqat.masjid;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;

final class PrayerStatusWindow {
    private static final int BAR_PHASES = 4;
    static final int GREEN = 0;
    static final int YELLOW = 1;
    static final int ORANGE = 2;
    static final int RED = 3;
    static final int MAX_PROGRESS = 100;
    final PrayerExtras.Slot slot;
    final Instant until;
    final Instant nextVisualUpdate;
    final boolean iqama;
    final int phase;
    final int progress;

    private PrayerStatusWindow(PrayerExtras.Slot slot, Instant start, Instant until, Instant now, boolean iqama) {
        this.slot = slot;
        this.until = until;
        this.iqama = iqama;
        long totalMillis = Math.max(1, Duration.between(start, until).toMillis());
        long elapsedMillis = Math.max(0, Duration.between(start, now).toMillis());
        int quarter = (int) (elapsedMillis * BAR_PHASES / totalMillis);
        phase = iqama ? RED : switch (quarter) {
            case 0, 1 -> GREEN;
            case 2 -> YELLOW;
            default -> ORANGE;
        };
        long nextPhaseMillis = (totalMillis * (quarter + 1) + BAR_PHASES - 1) / BAR_PHASES;
        nextVisualUpdate = quarter + 1 < BAR_PHASES ? start.plusMillis(nextPhaseMillis) : null;
        progress = (int) (((totalMillis - elapsedMillis) * MAX_PROGRESS + totalMillis - 1) / totalMillis);
    }

    static PrayerStatusWindow forTime(AppSettings settings, Instant now) {
        LocalDate today = now.atZone(settings.zone()).toLocalDate();
        PrayerExtras.Slot recent = null;
        PrayerExtras.Slot upcoming = null;
        for (int day = -2; day <= 2; day++) {
            LocalDate date = today.plusDays(day);
            for (Map.Entry<PrayerEngine.Prayer, ZonedDateTime> entry : settings.prayerTimes(date).entrySet()) {
                PrayerEngine.Prayer prayer = entry.getKey();
                ZonedDateTime adhan = entry.getValue();
                if (prayer == PrayerEngine.Prayer.SUNRISE || adhan == null) continue;
                if (adhan.toInstant().isAfter(now)) {
                    if (upcoming == null || adhan.isBefore(upcoming.at)) {
                        upcoming = new PrayerExtras.Slot(prayer, date, adhan);
                    }
                } else if (recent == null || adhan.isAfter(recent.at)) {
                    recent = new PrayerExtras.Slot(prayer, date, adhan);
                }
            }
        }
        Instant previousEnd = recent == null ? null : iqamaAt(settings, recent.prayer, recent.at).toInstant();
        if (previousEnd != null && previousEnd.isAfter(now)) {
            return new PrayerStatusWindow(recent, recent.at.toInstant(), previousEnd, now, true);
        }
        if (upcoming == null) return null;
        Instant adhan = upcoming.at.toInstant();
        Instant start = previousEnd == null ? adhan.minus(Duration.ofDays(1)) : previousEnd;
        return new PrayerStatusWindow(upcoming, start, adhan, now, false);
    }

    static ZonedDateTime iqamaAt(AppSettings settings, PrayerEngine.Prayer prayer, ZonedDateTime adhan) {
        return adhan.plusMinutes(settings.iqamaMinutesFor(prayer));
    }

    String dismissalKey() {
        return slot.date + "/" + slot.prayer.name();
    }
}
