package com.awqat.masjid;

import static com.awqat.masjid.PrayerEngine.Prayer.*;
import static org.junit.Assert.*;

import android.app.Notification;
import android.app.NotificationManager;
import android.view.View;
import android.widget.FrameLayout;
import java.time.LocalDate;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class SunriseProgressTest {
    @Test public void sunriseFollowsFajrIqamaOnBothBarsAndLockScreen() {
        var app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        var settings = new AppSettings(app);
        settings.ongoingPrayer = settings.ongoingOnLockScreen = true;
        settings.iqamaMinutes = 15;
        settings.save();
        AlertScheduler.registerChannels(app);
        var date = LocalDate.of(2026, 12, 11);
        var times = settings.prayerTimes(date);
        var start = times.get(FAJR).plusMinutes(15).toInstant();
        var sunrise = times.get(SUNRISE).toInstant();
        for (boolean widget : new boolean[]{true, false}) {
            var before = widget ? PrayerStatusWindow.forWidget(settings, start.minusSeconds(1))
                    : PrayerStatusWindow.forTime(settings, start.minusSeconds(1));
            assertTrue(before.iqama);
            var rising = widget ? PrayerStatusWindow.forWidget(settings, start)
                    : PrayerStatusWindow.forTime(settings, start);
            assertEquals(SUNRISE, rising.slot.prayer);
            assertEquals(sunrise, rising.until);
            assertEquals(100, rising.progress);
            assertFalse(rising.iqama);
            var noon = widget ? PrayerStatusWindow.forWidget(settings, sunrise)
                    : PrayerStatusWindow.forTime(settings, sunrise);
            assertEquals(DHUHR, noon.slot.prayer);
            assertEquals(100, noon.progress);
            assertFalse(noon.iqama);
        }
        var near = PrayerStatusWindow.forTime(settings, sunrise.minusSeconds(60));
        assertEquals(PrayerStatusWindow.YELLOW, near.phase);
        assertTrue(near.progress < 100);
        PrayerNotifications.updateStatus(app, settings, start);
        var notice = Shadows.shadowOf(app.getSystemService(NotificationManager.class))
                .getNotification(PrayerNotifications.STATUS_ID);
        for (var n : new Notification[]{notice, notice.publicVersion}) {
            assertEquals("الشروق", n.extras.getCharSequence(Notification.EXTRA_TITLE));
            assertEquals(sunrise.toEpochMilli(), n.when);
            assertFalse(n.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("الصلاة القادمة"));
        }
        var day = PrayerDayWidget.render(app, settings, start, 320, 360, 711).apply(app, new FrameLayout(app));
        assertEquals(View.VISIBLE, day.findViewById(R.id.widget_day_sunrise_progress).getVisibility());
        assertEquals(View.INVISIBLE, day.findViewById(R.id.widget_day_fajr_progress).getVisibility());
        PrayerNotifications.updateStatus(app, settings, sunrise);
        assertEquals("صلاة الجمعة", Shadows.shadowOf(app.getSystemService(NotificationManager.class))
                .getNotification(PrayerNotifications.STATUS_ID).extras.getCharSequence(Notification.EXTRA_TITLE));
    }

    @Test public void sunriseRequiresOnlyVisualUpdatesAndHasNoIqama() {
        var settings = new AppSettings(RuntimeEnvironment.getApplication());
        var date = LocalDate.of(2026, 12, 10);
        var sunrise = settings.prayerTimes(date).get(SUNRISE);
        long at = sunrise.toInstant().toEpochMilli();
        assertEquals(sunrise, PrayerStatusWindow.iqamaAt(settings, SUNRISE, sunrise));
        for (boolean widget : new boolean[]{false, true}) {
            for (boolean status : new boolean[]{false, true}) {
                var plan = AlertScheduler.plan(settings, date, false, widget, status);
                assertEquals((widget ? 1 : 0) + (status ? 1 : 0),
                        plan.timeline.containsKey(at) ? plan.timeline.get(at).size() : 0);
            }
        }
    }
}
