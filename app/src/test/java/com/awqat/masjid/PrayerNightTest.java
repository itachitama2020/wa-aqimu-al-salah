package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class PrayerNightTest {
    @Test @Config(qualifiers = "ar-rIQ-w384dp-h823dp-mdpi")
    public void nightTimesShareTheHeroOnWideScreens() {
        checkNightDisplay();
    }

    @Test @Config(qualifiers = "en-rUS-w280dp-h640dp-mdpi")
    public void nightTimesStayInsideTheHeroOnNarrowScreens() {
        checkNightDisplay();
    }

    private static void checkNightDisplay() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            for (boolean show : new boolean[]{true, false}) {
                activity.settings.showNightTimes = show;
                activity.render(false);
                View root = activity.findViewById(android.R.id.content);
                ArrayList<View> matches = new ArrayList<>();
                root.findViewsWithText(matches, activity.getString(R.string.night_times_title), View.FIND_VIEWS_WITH_TEXT);
                assertTrue(matches.isEmpty());
                for (int id : new int[]{R.string.night_times_midpoint, R.string.night_times_last_third}) {
                    String label = activity.getString(id);
                    matches.clear();
                    root.findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT);
                    assertEquals(show ? 1 : 0, matches.size());
                    if (!show) continue;
                    View slot = (View) matches.get(0).getParent();
                    assertTrue(slot.getContentDescription().toString().startsWith(label + ". "));
                    View ancestor = slot;
                    while (!(ancestor.getBackground() instanceof PrayerHeroArtwork)
                            && ancestor.getParent() instanceof View parent) ancestor = parent;
                    assertTrue(ancestor.getBackground() instanceof PrayerHeroArtwork);
                }
            }
        }
    }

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
