package com.awqat.masjid;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;

final class PrayerStatusWindow {
    private static final Duration YELLOW_WINDOW = Duration.ofMinutes(30);
    private static final Duration COLOR_STEP = Duration.ofMinutes(3);
    private static final Duration IQAMA_DISPLAY = Duration.ofMinutes(1);
    static final int GREEN = 0;
    static final int YELLOW = 1;
    static final int RED = 2;
    static final int MAX_PROGRESS = 100;
    final PrayerExtras.Slot slot;
    final Instant until;
    final Instant nextVisualUpdate;
    final boolean iqama;
    final boolean iqamaReached;
    final int phase;
    final int progress;
    final float yellowAmount;

    private PrayerStatusWindow(PrayerExtras.Slot slot, Instant start, Instant until, Instant now,
                               boolean iqama, Instant reachedEnd, int progressSteps) {
        this.slot = slot;
        this.until = until;
        this.iqama = iqama;
        this.iqamaReached = reachedEnd != null;
        long totalMillis = Math.max(1, Duration.between(start, until).toMillis());
        long elapsedMillis = Math.min(totalMillis, Math.max(0, Duration.between(start, now).toMillis()));
        Instant yellowStart = until.minus(YELLOW_WINDOW);
        phase = iqama ? RED : now.isBefore(yellowStart) ? GREEN : YELLOW;
        yellowAmount = phase == YELLOW ? Math.min(1f, Duration.between(yellowStart, now).toMillis()
                / (float) YELLOW_WINDOW.toMillis()) : 0f;
        progress = iqamaReached ? MAX_PROGRESS
                : (int) (((totalMillis - elapsedMillis) * MAX_PROGRESS + totalMillis - 1) / totalMillis);
        if (iqamaReached) nextVisualUpdate = reachedEnd;
        else if (phase == YELLOW) {
            Instant next = now.plus(COLOR_STEP);
            nextVisualUpdate = next.isBefore(until) ? next : null;
        } else {
            long nextStep = (elapsedMillis * progressSteps / totalMillis) + 1;
            Instant next = start.plusMillis((totalMillis * nextStep + progressSteps - 1) / progressSteps);
            if (phase == GREEN && next.isAfter(yellowStart)) next = yellowStart;
            nextVisualUpdate = next.isAfter(now) && next.isBefore(until) ? next : null;
        }
    }

    static PrayerStatusWindow forTime(AppSettings settings, Instant now) {
        return forSurface(settings, now, false);
    }

    static PrayerStatusWindow forWidget(AppSettings settings, Instant now) {
        return forSurface(settings, now, true);
    }

    private static PrayerStatusWindow forSurface(AppSettings settings, Instant now, boolean widget) {
        LocalDate today = now.atZone(settings.zone()).toLocalDate();
        PrayerExtras.Slot recent = null;
        PrayerExtras.Slot upcoming = null;
        for (int day = -2; day <= 2; day++) {
            LocalDate date = today.plusDays(day);
            for (Map.Entry<PrayerEngine.Prayer, ZonedDateTime> entry : settings.prayerTimes(date).entrySet()) {
                PrayerEngine.Prayer prayer = entry.getKey();
                ZonedDateTime adhan = entry.getValue();
                if (adhan == null) continue;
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
        if (recent != null && (previousEnd.isBefore(recent.at.toInstant())
                || widget && recent.prayer != PrayerEngine.Prayer.SUNRISE
                && !settings.iqamaScheduledForDisplay(recent.prayer))) {
            previousEnd = recent.at.toInstant();
        }
        int progressSteps = widget ? 10 : 4;
        if (previousEnd != null && previousEnd.isAfter(recent.at.toInstant())) {
            if (previousEnd.isAfter(now)) {
                return new PrayerStatusWindow(recent, recent.at.toInstant(), previousEnd, now, true, null, progressSteps);
            }
            Instant reachedEnd = previousEnd.plus(IQAMA_DISPLAY);
            if (upcoming != null && upcoming.at.toInstant().isBefore(reachedEnd)) reachedEnd = upcoming.at.toInstant();
            if (!widget && reachedEnd.isAfter(now)
                    && (upcoming == null || upcoming.prayer != PrayerEngine.Prayer.SUNRISE)) {
                return new PrayerStatusWindow(recent, recent.at.toInstant(), previousEnd, now, true, reachedEnd, progressSteps);
            }
        }
        if (upcoming == null) return null;
        Instant adhan = upcoming.at.toInstant();
        Instant start = previousEnd == null ? adhan.minus(Duration.ofDays(1)) : previousEnd;
        return new PrayerStatusWindow(upcoming, start, adhan, now, false, null, progressSteps);
    }

    static ZonedDateTime iqamaAt(AppSettings settings, PrayerEngine.Prayer prayer, ZonedDateTime adhan) {
        if (prayer == PrayerEngine.Prayer.SUNRISE) return adhan;
        return adhan.plusMinutes(settings.iqamaMinutesFor(prayer));
    }

    String dismissalKey() {
        return slot.date + "/" + slot.prayer.name();
    }
}
