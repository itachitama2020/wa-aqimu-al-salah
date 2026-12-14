package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileNotFoundException;
import java.time.LocalDate;
import java.util.ArrayList;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
public final class PrayerShareImageTest {
    @Test public void dayIncludesFridaySunriseCoordinatesAndChosenFormats() {
        var app = RuntimeEnvironment.getApplication();
        var settings = new AppSettings(app);
        settings.city = "بغداد";
        settings.numberStyle = AppSettings.NumberStyle.ARABIC;
        settings.use24Hour = true;
        settings.allPrayerOffset = 9;
        settings.save();
        var context = L10n.localized(app);
        LocalDate friday = LocalDate.of(2026, 12, 11);
        var plan = PrayerShareImage.day(context, settings, friday);
        assertTrue(plan.rtl());
        assertEquals("بغداد", plan.city());
        assertEquals("الجمعة", plan.days().get(0).weekday());
        assertEquals("صلاة الجمعة", plan.days().get(0).labels().get(2));
        assertEquals("الشروق", plan.days().get(0).labels().get(1));
        assertEquals(6, plan.days().get(0).times().size());
        assertTrue(plan.days().get(0).gregorian().contains("١١"));
        assertTrue(plan.method().contains(L10n.method(settings.method)));
        assertTrue(plan.calendar().contains(L10n.calendar(settings.calendar)));
        assertEquals(ClockFormat.time(settings, settings.prayerTimes(friday).get(PrayerEngine.Prayer.FAJR)),
                plan.days().get(0).times().get(0));
    }

    @Test public void wholeGregorianMonthsAndBothHijriLengthsKeepAllDays() {
        var app = RuntimeEnvironment.getApplication();
        var settings = new AppSettings(app);
        settings.english = true;
        settings.numberStyle = AppSettings.NumberStyle.ENGLISH;
        settings.save();
        var context = L10n.localized(app);
        for (LocalDate first : new LocalDate[]{LocalDate.of(2027, 2, 1), LocalDate.of(2028, 2, 1),
                LocalDate.of(2027, 4, 1), LocalDate.of(2027, 1, 1)}) {
            var plan = PrayerShareImage.period(context, settings, first, first.plusMonths(1), false, false);
            assertFalse(plan.rtl());
            assertEquals(8, plan.columns().size());
            assertEquals(first.lengthOfMonth(), plan.days().size());
            assertEquals(first.plusMonths(1).minusDays(1), plan.days().get(first.lengthOfMonth() - 1).date());
            assertTrue(plan.subtitle().contains(" " + first.getYear()));
        }
        boolean saw29 = false;
        boolean saw30 = false;
        LocalDate seed = LocalDate.of(2026, 12, 12);
        LocalDate first = seed.minusDays(HijriEngine.date(seed, settings.calendar, settings.hijriAdjustment).day - 1L);
        for (int count = 0; count < 12 && !(saw29 && saw30); count++) {
            LocalDate after = first.plusDays(29);
            if (HijriEngine.date(after, settings.calendar, settings.hijriAdjustment).day != 1) after = after.plusDays(1);
            var plan = PrayerShareImage.period(context, settings, first, after, true, false);
            int length = plan.days().size();
            String month = L10n.tr(HijriEngine.date(first, settings.calendar, settings.hijriAdjustment).monthLabel);
            assertTrue(plan.days().get(0).hijri().startsWith("1 " + month + " "));
            assertTrue(plan.days().get(length - 1).hijri().startsWith(length + " " + month + " "));
            assertTrue(plan.subtitle().endsWith("AH"));
            saw29 |= length == 29;
            saw30 |= length == 30;
            first = after;
        }
        assertTrue(saw29 && saw30);
    }

    @Test public void dailyCardKeepsArabicLayoutAndChosenDigitsInEnglishApp() {
        var app = RuntimeEnvironment.getApplication();
        var settings = new AppSettings(app);
        settings.english = true;
        settings.numberStyle = AppSettings.NumberStyle.ENGLISH;
        settings.use24Hour = false;
        settings.save();
        var context = L10n.localized(app);
        var day = PrayerShareImage.day(context, settings, LocalDate.of(2026, 12, 11));
        assertTrue(day.rtl());
        assertEquals("مواقيت الصلاة", day.title());
        assertEquals("صلاة الجمعة", day.days().get(0).labels().get(2));
        assertTrue(day.days().get(0).gregorian().contains("2026"));
        assertTrue(day.days().get(0).times().get(0).contains("ص"));
        assertEquals("Prayer times", context.getString(R.string.share_prayer_times));
    }

    @Test public void pngShareGrantsOnlyReadForGeneratedScheduleImage() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        var context = L10n.localized(app);
        var plan = PrayerShareImage.day(context, new AppSettings(app), LocalDate.of(2026, 12, 11));
        String authority = app.getPackageName() + ".prayer-images";
        var provider = Robolectric.setupContentProvider(PrayerShareFiles.class, authority);
        var share = PrayerShareFiles.createIntent(context, plan);
        Uri uri = share.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
        assertNotNull(uri);
        assertEquals(Intent.ACTION_SEND, share.getAction());
        assertEquals("image/png", share.getType());
        assertEquals(uri, share.getClipData().getItemAt(0).getUri());
        assertEquals(authority, uri.getAuthority());
        assertTrue((share.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        assertFalse((share.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0);
        assertThrows(FileNotFoundException.class, () -> provider.openFile(uri, "rw"));
        assertThrows(FileNotFoundException.class, () -> provider.openFile(uri.buildUpon().appendPath("other").build(), "r"));
        assertThrows(FileNotFoundException.class,
                () -> provider.openFile(uri.buildUpon().path("/png/../" + uri.getLastPathSegment()).build(), "r"));
        try (var metadata = provider.query(uri, null, null, null, null)) {
            assertNotNull(metadata);
            assertTrue(metadata.moveToFirst());
            assertEquals(uri.getLastPathSegment(), metadata.getString(metadata.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)));
            assertTrue(metadata.getLong(metadata.getColumnIndexOrThrow(OpenableColumns.SIZE)) > 0);
        }
        try (var stream = new ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(uri, "r"))) {
            assertTrue(stream.read() >= 0);
        }
    }

    @Test public void selectedDayShareIsDiscoverableOnHomeAndCalendar() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            assertShareDayAction(activity);
            activity.openTab(1);
            assertShareDayAction(activity);
        }
    }

    private static void assertShareDayAction(MainActivity activity) {
        var matches = new ArrayList<View>();
        activity.getWindow().getDecorView().findViewsWithText(matches, activity.getString(R.string.share_day),
                View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertTrue(matches.stream().anyMatch(View::isClickable));
    }
}
