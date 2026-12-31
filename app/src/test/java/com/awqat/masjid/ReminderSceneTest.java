package com.awqat.masjid;

import android.app.NotificationManager;
import android.os.Bundle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Locale;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ReminderSceneTest {
    @Test public void qibliBackdropIsReservedForFajrAdhan() {
        Bundle early = new Bundle();
        early.putString("alertKind", "early");
        for (var prayer : PrayerEngine.Prayer.values()) {
            assertEquals(prayer == PrayerEngine.Prayer.FAJR,
                    AdhanScreen.scene(prayer.ordinal()) == R.drawable.alert_fajr);
            assertNotEquals(R.drawable.alert_fajr, AdhanScreen.scene(prayer.ordinal(), early));
        }
        for (var kind : ReminderScene.Kind.values()) assertNotEquals(R.drawable.alert_fajr, kind.drawable);
    }

    @Test public void eachEarlyAlertHasItsOwnResourceSeparateFromAdhan() {
        var ids = new HashSet<Integer>();
        Bundle early = new Bundle();
        early.putString("alertKind", "early");
        for (var prayer : PrayerEngine.Prayer.values()) {
            if (prayer == PrayerEngine.Prayer.SUNRISE) continue;
            assertTrue(ids.add(AdhanScreen.scene(prayer.ordinal())));
            assertTrue(ids.add(AdhanScreen.scene(prayer.ordinal(), early)));
        }
        assertEquals(10, ids.size());
    }

    @Test public void presetsAndUnknownLegacyAlertsHaveStableFallbacks() {
        Bundle data = new Bundle();
        Bundle event = new Bundle();
        event.putBoolean("presetFasting", true);
        ReminderScene.preset(event, PresetReminders.Kind.SUNRISE).write(data);
        assertEquals(R.drawable.alert_fasting, AdhanScreen.scene(-1, data));
        event.clear();
        ReminderScene.preset(event, PresetReminders.Kind.MORNING).write(data);
        assertEquals(R.drawable.alert_dhikr_morning, AdhanScreen.scene(-1, data));
        ReminderScene.preset(event, PresetReminders.Kind.EVENING).write(data);
        assertEquals(R.drawable.alert_dhikr_evening, AdhanScreen.scene(-1, data));
        new ReminderScene(ReminderScene.Kind.SUHOOR, 0).write(data);
        assertEquals(R.drawable.alert_suhoor, AdhanScreen.scene(-1, data));
        data.putString("reminderScene", "unknown");
        assertEquals(R.drawable.alert_isha, AdhanScreen.scene(-1, data));
        assertEquals("", new ReminderScene(ReminderScene.Kind.WEEKLY, 8).weekday(Locale.ENGLISH));
    }

    @Test public void allWhiteDayFastsShowTheFullMoonEvenOnThePreviousEvening() {
        var settings = new AppSettings(RuntimeEnvironment.getApplication());
        settings.calendar = HijriEngine.Calendar.SAUDI;
        settings.hijriAdjustment = 1;
        var first = HijriEngine.gregorian(1448, 7, 13, settings.calendar, settings.hijriAdjustment);
        settings.presetFasting = new PresetReminders.Fasting(true, PresetReminders.Fast.WHITE_DAYS.bit(),
                20 * 60, PresetReminders.Sound.SYSTEM);
        var plan = AlertScheduler.plan(settings, first, true, false, false);
        for (int i = 0; i < 3; i++) {
            var day = first.plusDays(i);
            long at = day.minusDays(1).atTime(20, 0).atZone(settings.zone()).toInstant().toEpochMilli();
            var event = plan.timeline.get(at).stream().filter(e -> e.getBoolean("presetFasting")).findFirst().orElseThrow();
            assertEquals(day.toEpochDay(), event.getLong("fastingDate"));
            Bundle data = new Bundle();
            ReminderScene.preset(event, PresetReminders.Kind.SUNRISE).write(data);
            assertEquals(ReminderScene.Kind.WHITE_DAYS, ReminderScene.read(data).kind());
            assertEquals(15, ReminderScene.read(data).day());
            assertEquals(R.drawable.alert_hijri, AdhanScreen.scene(-1, data));
        }
    }

    @Test public void weeklyNotificationRetainsLocalDeliveryDayAndSnoozeControls() {
        var app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        AlertScheduler.registerChannels(app);
        var settings = new AppSettings(app);
        settings.zoneId = "Asia/Baghdad";
        settings.popupReminders = true;
        var reminder = new AppSettings.Reminder("a", "A", 2026, 1, 1, 0, 30, AppSettings.Repeat.WEEKLY, null, true);
        var turn = new TimedAlerts.Turn("weekly", Instant.parse("2026-01-01T21:30:00Z").toEpochMilli(), 1);
        TimedAlerts.present(app, turn, settings, null, "A", "B", null, AlertScheduler.QUIET_CHANNEL,
                AlertOptions.LEGACY, null, ReminderScene.personal(settings, reminder, turn.origin()));
        var manager = shadowOf(app.getSystemService(NotificationManager.class));
        var notification = manager.getNotification("weekly", AlertScheduler.NOTIFICATION_ID);
        assertNull(notification.fullScreenIntent);
        assertEquals(MainActivity.class.getName(), shadowOf(notification.contentIntent)
                .getSavedIntent().getComponent().getClassName());
        var data = shadowOf(notification.actions[1].actionIntent).getSavedIntent().getBundleExtra(TimedAlerts.SERVICE_DATA);
        assertEquals(1, data.getInt("snoozes"));
        assertEquals(R.drawable.alert_weekly, AdhanScreen.scene(-1, data));
        assertEquals("Friday", ReminderScene.read(data).weekday(Locale.ENGLISH));
        assertEquals("الجمعة", ReminderScene.read(data).weekday(Locale.forLanguageTag("ar")));
        assertEquals("2 January", ReminderScene.read(data).screenBody("Friday, 2 January", Locale.ENGLISH));
        assertEquals("\u2067٢ يناير\u2069", ReminderScene.read(data).screenBody("\u2067الجمعة، ٢ يناير\u2069",
                Locale.forLanguageTag("ar")));
    }

    @Test public void calendarSceneRespectsFixedHijriCalendarAndGregorianChoice() {
        var settings = new AppSettings(RuntimeEnvironment.getApplication());
        settings.hijriAdjustment = 2;
        var date = LocalDate.of(2026, 1, 2);
        long origin = date.atStartOfDay(settings.zone()).toInstant().toEpochMilli();
        var hijri = new AppSettings.Reminder("a", "A", 1447, 1, 1, 0, 0, AppSettings.Repeat.MONTHLY,
                HijriEngine.Calendar.SAUDI);
        var gregorian = new AppSettings.Reminder("b", "B", 2026, 1, 1, 0, 0, AppSettings.Repeat.ONCE, null, true);
        Bundle data = new Bundle();
        ReminderScene.personal(settings, hijri, origin).write(data);
        assertEquals(R.drawable.alert_hijri, AdhanScreen.scene(-1, data));
        assertEquals(HijriEngine.date(date, HijriEngine.Calendar.SAUDI, 0).day, ReminderScene.read(data).day());
        ReminderScene.personal(settings, gregorian, origin).write(data);
        assertEquals(R.drawable.alert_gregorian, AdhanScreen.scene(-1, data));
        assertEquals(0, ReminderScene.read(data).day());
    }
}
