package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.awqat.masjid.AppSettings.NumberStyle;
import com.awqat.masjid.PrayerDayWidgetOptions.MonthFormat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.text.Bidi;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class HijriDisplayTest {
    @Test public void arabicDatesReadDayThenMonthThenYearInsideEitherHostDirection() {
        var app = RuntimeEnvironment.getApplication();
        var settings = new AppSettings(app);
        settings.english = false;
        L10n.setup(app, false);
        var day = HijriEngine.gregorian(1448, 5, 24, settings.calendar, 0);
        var h = HijriEngine.date(day, settings.calendar, 0);
        for (var digits : new NumberStyle[]{NumberStyle.ARABIC, NumberStyle.ENGLISH}) {
            settings.numberStyle = digits;
            DisplayFormat.setup(digits);
            String expected = DisplayFormat.hijriLabel(h);
            assertTrue(expected.contains("جمادى الأولى"));
            assertEquals(expected, PrayerShareImage.day(app, settings, day).days().get(0).hijri());
            assertEquals(expected, PrayerShareImage.period(app, settings, day, day.plusDays(7), true, true)
                    .days().get(0).hijri());
            for (MonthFormat style : MonthFormat.values()) {
                app.getSharedPreferences("prayer_day_widgets", 0).edit().putString("89.hijri_month", style.name()).apply();
                var options = PrayerDayWidgetOptions.load(app, 89);
                assertEquals(style, options.hijriMonthFormat());
                String date = options.hijriLabel(settings, h);
                if (style == MonthFormat.NAME) assertEquals(expected, date);
                int d = date.indexOf(DisplayFormat.digits(24));
                int m = date.indexOf(style == MonthFormat.NUMBER ? DisplayFormat.digits("05") : h.monthLabel);
                int y = date.indexOf(DisplayFormat.digits(1448));
                assertTrue(date, d >= 0 && m > d && y > m);
                for (int direction : new int[]{Bidi.DIRECTION_LEFT_TO_RIGHT, Bidi.DIRECTION_RIGHT_TO_LEFT}) {
                    Bidi bidi = new Bidi(date, direction);
                    byte[] levels = new byte[date.length()];
                    Integer[] positions = new Integer[date.length()];
                    for (int i = 0; i < date.length(); i++) {
                        levels[i] = (byte) bidi.getLevelAt(i);
                        positions[i] = i;
                    }
                    Bidi.reorderVisually(levels, 0, positions, 0, positions.length);
                    var order = Arrays.asList(positions);
                    assertTrue(date, order.indexOf(d) > order.indexOf(m) && order.indexOf(m) > order.indexOf(y));
                    assertEquals(order.indexOf(d) + 1, order.indexOf(d + 1));
                    assertEquals(order.indexOf(y) + 3, order.indexOf(y + 3));
                }
            }
        }
    }
}
