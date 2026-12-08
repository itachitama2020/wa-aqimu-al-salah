package com.awqat.masjid;

import static com.awqat.masjid.PrayerEngine.Prayer.FAJR;
import static com.awqat.masjid.PrayerEngine.Prayer.SUNRISE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class PrayerSymbolsTest {
    @Test public void sunriseAndFajrStayDistinctAndOnlyFullyDisabledAlertsUseTheBlockedSymbol() {
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication());
        assertEquals("morning-star", PrayerSymbols.glyph(FAJR, PrayerSymbols.alertsOff(settings, FAJR)));
        settings.adhanEnabled = false;
        settings.earlyEnabled = true;
        assertTrue(PrayerSymbols.adhanOff(settings, FAJR));
        assertFalse(PrayerSymbols.alertsOff(settings, FAJR));
        settings.prayerAlertsEnabled = false;
        assertEquals("alerts-blocked", PrayerSymbols.glyph(FAJR, PrayerSymbols.alertsOff(settings, FAJR)));
        assertEquals("sunrise", PrayerSymbols.glyph(SUNRISE, PrayerSymbols.alertsOff(settings, SUNRISE)));
    }
}
