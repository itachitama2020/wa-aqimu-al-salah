package com.awqat.masjid;

import static com.awqat.masjid.PrayerEngine.Prayer.*;
import static org.junit.Assert.*;

import android.content.Context;

import com.awqat.masjid.PrayerEngine.Prayer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class DhikrResumeTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 11);
    private Context context;
    private AppSettings settings;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        settings = new AppSettings(context);
    }

    private DhikrResume at(ZonedDateTime time) {
        return new DhikrResume(context, Clock.fixed(time.toInstant(), ZoneOffset.UTC));
    }

    @Test public void currentChangesAtEachAdjustedPrayerButNeverAtSunrise() {
        settings.savePrayerOffset(DHUHR, 5);
        var day = settings.prayerTimes(DAY);
        Prayer previous = ISHA;
        for (Prayer prayer : PrayerDhikr.PRAYERS) {
            assertEquals(previous, at(day.get(prayer).minusNanos(1)).current());
            assertEquals(prayer, at(day.get(prayer)).current());
            previous = prayer;
        }
        assertEquals(FAJR, at(day.get(SUNRISE)).current());
        assertEquals(ISHA, at(DAY.atStartOfDay(settings.zone())).current());
    }

    @Test public void bookmarkExpiresAtNextObligatoryPrayerAcrossRestartsAndMidnight() {
        var day = settings.prayerTimes(DAY);
        var tomorrow = settings.prayerTimes(DAY.plusDays(1));
        for (Prayer prayer : PrayerDhikr.PRAYERS) {
            var session = at(day.get(prayer));
            int index = PrayerDhikr.PRAYERS.indexOf(prayer);
            ZonedDateTime next = prayer == ISHA ? tomorrow.get(FAJR)
                    : day.get(PrayerDhikr.PRAYERS.get(index + 1));
            String scope = prayer.name();
            assertEquals(next.toInstant().toEpochMilli(), session.expiry(prayer));
            session.save(scope, prayer, "prayer-tasbih", -27, 13);
            assertEquals(new DhikrResume.Position("prayer-tasbih", -27, 13),
                    at(next.minusNanos(1)).load(scope, prayer));
            assertNull(at(next).load(scope, prayer));
            assertNull(session.load(scope, prayer));
        }
    }

    @Test public void nonCurrentPrayerUsesFirstFutureOccurrenceOfItsSuccessor() {
        var day = settings.prayerTimes(DAY);
        var session = at(day.get(ASR));
        assertEquals(settings.prayerTimes(DAY.plusDays(1)).get(DHUHR).toInstant().toEpochMilli(),
                session.expiry(FAJR));
        assertEquals(day.get(ISHA).toInstant().toEpochMilli(), session.expiry(MAGHRIB));
    }

    @Test public void independentSectionsKeepLastPositionAndRejectCorruptData() {
        var session = at(settings.prayerTimes(DAY).get(FAJR));
        session.save("morning", null, "hisn-27-1", -30, 3);
        session.save("morning", null, "hisn-27-2", 19, 0, "MORNING");
        session.save("prayer", FAJR, "prayer-peace", 0, 1);
        assertNull(session.load("prayer", MAGHRIB));
        assertNotNull(session.load("prayer", FAJR));
        context.getSharedPreferences(DhikrResume.STORE, Context.MODE_PRIVATE).edit()
                .putString("prayer", "[bad").apply();
        assertNull(session.load("prayer", FAJR));
        assertEquals(new DhikrResume.Position("hisn-27-2", 19, 0, "MORNING"),
                at(settings.prayerTimes(DAY.plusDays(2)).get(FAJR)).load("morning", null));
        assertFalse(BackupData.capture(context).values.containsKey(DhikrResume.STORE));
        session.clear("morning");
        assertNull(session.load("morning", null));
    }
}
