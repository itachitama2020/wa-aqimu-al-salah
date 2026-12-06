package com.awqat.masjid;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class PrayerNightTest {
    @Test public void midpointAndStartOfLastThirdUseElapsedNightAcrossAClockChange() {
        ZoneId zone = ZoneId.of("America/New_York");
        ZonedDateTime sunset = ZonedDateTime.of(2025, 3, 8, 18, 0, 0, 0, zone);
        ZonedDateTime dawn = ZonedDateTime.of(2025, 3, 9, 6, 0, 0, 0, zone);
        PrayerExtras.Night night = new PrayerExtras.Night(sunset, dawn);

        assertEquals(ZonedDateTime.of(2025, 3, 8, 23, 30, 0, 0, zone), night.middle);
        assertEquals(ZonedDateTime.of(2025, 3, 9, 1, 20, 0, 0, zone), night.lastThird);
    }

    @Test public void todayShowsTheNightAlreadyUnderwayUntilFajrThenTheComingNight() {
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication());
        LocalDate date = LocalDate.of(2026, 12, 6);
        ZonedDateTime dawn = settings.prayerTimes(date).get(PrayerEngine.Prayer.FAJR);
        PrayerExtras.Night previous = PrayerExtras.night(settings, date.minusDays(1));
        PrayerExtras.Night after = PrayerExtras.night(settings, date);

        PrayerExtras.Night beforeFajr = PrayerExtras.nightForDisplay(settings, dawn.minusMinutes(15), dawn);
        assertEquals(previous.middle, beforeFajr.middle);
        assertEquals(previous.lastThird, beforeFajr.lastThird);

        PrayerExtras.Night atFajr = PrayerExtras.nightForDisplay(settings, dawn, dawn);
        assertEquals(after.middle, atFajr.middle);
        assertEquals(after.lastThird, atFajr.lastThird);
    }
}
