package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import java.io.IOException;
import java.util.Locale;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "en-rUS")
public final class ClockFormatTest {
    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void defaultsToTwelveHourWithCorrectMidnightNoonAndAfternoon() {
        AppSettings settings = new AppSettings(context);
        assertFalse(settings.use24Hour);
        assertEquals(AppSettings.NumberStyle.SYSTEM, settings.numberStyle);
        assertEquals("\u206612:05\u00a0ص\u2069", ClockFormat.clock(settings, 0, 5));
        assertEquals("\u206612:00\u00a0م\u2069", ClockFormat.clock(settings, 12, 0));
        assertEquals("\u20661:09\u00a0م\u2069", ClockFormat.clock(settings, 13, 9));
        settings.english = true;
        assertEquals("1:09\u00a0PM", ClockFormat.clock(settings, 13, 9));
    }

    @Test public void savesAndUsesExplicitTwentyFourHourSetting() {
        AppSettings settings = new AppSettings(context);
        settings.use24Hour = true;
        settings.numberStyle = AppSettings.NumberStyle.ARABIC;
        settings.save();

        AppSettings restored = new AppSettings(context);
        assertTrue(restored.use24Hour);
        assertEquals("\u2066٠٠:٠٥\u2069", ClockFormat.clock(restored, 0, 5));
        restored.english = true;
        assertEquals("٢٣:٥٩", ClockFormat.clock(restored, 23, 59));
        restored.numberStyle = AppSettings.NumberStyle.ENGLISH;
        assertEquals("23:59", ClockFormat.clock(restored, 23, 59));
    }

    @Test
    @Config(qualifiers = "fa-rIR")
    public void systemStyleUsesPersianDigitsApartFromTheAppLanguage() {
        AppSettings settings = new AppSettings(context);
        settings.english = true;
        assertEquals("۱:۰۹\u00a0PM", ClockFormat.clock(settings, 13, 9));
        assertEquals("۰۱:۲۳", DisplayFormat.digits("01:23"));
        assertEquals("arabext", DisplayFormat.localizedNumberLocale(Locale.ENGLISH, settings.numberStyle)
                .getUnicodeLocaleType("nu"));
        assertEquals("-12.3", DisplayFormat.asciiNumber("\u2066−۱٢٫३\u2069"));
        settings.numberStyle = AppSettings.NumberStyle.ENGLISH;
        assertEquals("1:09\u00a0PM", ClockFormat.clock(settings, 13, 9));
    }

    @Test public void digitChoiceOnlyChangesGlobalDisplayAfterCommitAndReload() {
        AppSettings settings = new AppSettings(context);
        var baseline = settings.snapshot();
        settings.numberStyle = AppSettings.NumberStyle.ARABIC;
        assertEquals("012", DisplayFormat.digits("012"));
        assertEquals("٠١٢", DisplayFormat.digits("012", settings.numberStyle));
        assertEquals("ARABIC", settings.draftChanges(baseline).getString(AppSettings.NUMBER_STYLE_KEY));

        settings.saveChanges(baseline);
        AppSettings restored = new AppSettings(context);
        assertEquals(AppSettings.NumberStyle.ARABIC, restored.numberStyle);
        assertEquals("٠١٢", DisplayFormat.digits("012"));
        assertEquals("arab", DisplayFormat.localizedNumberLocale(Locale.ENGLISH, restored.numberStyle)
                .getUnicodeLocaleType("nu"));
    }

    @Test public void backupRoundTripsDigitChoiceAndAcceptsBackupsWithoutIt() throws Exception {
        AppSettings settings = new AppSettings(context);
        settings.numberStyle = AppSettings.NumberStyle.ENGLISH;
        settings.save();
        var encoded = BackupData.capture(context).encode();
        var section = encoded.getJSONObject(AppSettings.STORE);
        assertEquals("ENGLISH", section.getString(AppSettings.NUMBER_STYLE_KEY));

        section.remove(AppSettings.NUMBER_STYLE_KEY);
        BackupData.decode(encoded).restore(context);
        assertEquals(AppSettings.NumberStyle.SYSTEM, new AppSettings(context).numberStyle);
        section.put(AppSettings.NUMBER_STYLE_KEY, "ENGLISH");
        BackupData.decode(encoded).restore(context);
        assertEquals(AppSettings.NumberStyle.ENGLISH, new AppSettings(context).numberStyle);
        section.put(AppSettings.NUMBER_STYLE_KEY, "INVALID");
        assertThrows(IOException.class, () -> BackupData.decode(encoded));
    }
}
