package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class PrayerWidgetTest {
    private static final Instant SAMPLE = Instant.parse("2026-12-06T22:12:00Z");

    @Test public void allWidgetsUseThePrayerCityDateAndAlwaysKeepTheHijriMonthName() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.zoneId = "Asia/Baghdad";
        settings.english = true;
        settings.numberStyle = AppSettings.NumberStyle.ENGLISH;
        settings.save();
        AppSettings persisted = new AppSettings(context);
        LocalDate date = SAMPLE.atZone(persisted.zone()).toLocalDate();
        HijriEngine.Date hijri = HijriEngine.date(date, persisted.calendar, persisted.hijriAdjustment);
        String expectedHijri = DisplayFormat.hijriLabel(hijri);

        for (Class<?> provider : new Class<?>[]{
                PrayerWidget.class, PrayerWidget.Countdown.class, PrayerWidget.Clock.class,
                PrayerWidget.Iqama.class, PrayerWidget.Date.class, PrayerWidget.Qibla.class}) {
            persisted.widgetGregorianMonthName = false;
            View numeric = widget(context, persisted, provider);
            assertEquals(expectedHijri, text(numeric, R.id.widget_hijri_date));
            assertEquals("07/12/2026", text(numeric, R.id.widget_gregorian_date));
            persisted.widgetGregorianMonthName = true;
            View named = widget(context, persisted, provider);
            assertEquals(expectedHijri, text(named, R.id.widget_hijri_date));
            assertEquals("7 December 2026", text(named, R.id.widget_gregorian_date));
        }
    }

    @Test public void dailyWidgetContainsFiveIndividualTimesAndFocusedWidgetsKeepTheirLiveControls() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        View daily = widget(context, settings, PrayerWidget.class);
        for (int id : new int[]{R.id.widget_fajr_time, R.id.widget_dhuhr_time, R.id.widget_asr_time,
                R.id.widget_maghrib_time, R.id.widget_isha_time}) {
            String time = text(daily, id);
            assertNotEquals("—", time);
            assertTrue(time.contains(":"));
        }
        View compact = PrayerWidget.views(context, PrayerWidget.Countdown.class, settings, SAMPLE, 90).apply(context, null);
        assertEquals(View.GONE, compact.findViewById(R.id.widget_focus_title).getVisibility());
        assertEquals(View.VISIBLE, compact.findViewById(R.id.widget_countdown).getVisibility());
        assertEquals(View.VISIBLE, widget(context, settings, PrayerWidget.Clock.class)
                .findViewById(R.id.widget_clock).getVisibility());
        View shortcut = widget(context, settings, PrayerWidget.Qibla.class);
        assertTrue(text(shortcut, R.id.widget_focus_value).contains("°"));
        assertEquals(View.GONE, shortcut.findViewById(R.id.widget_countdown).getVisibility());
        assertTrue(shortcut.isClickable());
    }

    private static View widget(Context context, AppSettings settings, Class<?> provider) {
        return PrayerWidget.views(context, provider, settings, SAMPLE).apply(context, null);
    }

    private static String text(View widget, int id) {
        return ((TextView) widget.findViewById(id)).getText().toString();
    }
}
