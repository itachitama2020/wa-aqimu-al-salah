package com.awqat.masjid;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.ZonedDateTime;

import static com.awqat.masjid.SunriseAlerts.Slot.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class SunriseAlertsTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final SharedPreferences prefs = app.getSharedPreferences(AppSettings.STORE, 0);
    private final LocalDate monday = LocalDate.of(2027, 1, 4);

    @Test public void oldClockAndPickerSoundKeepTheirDayAndNeverCreateAnotherEvent() throws Exception {
        String uri = "content://media/external/audio/media/314";
        var options = new AlertOptions(6, 4, 10, 3);
        var legacy = new JSONObject().put("anchor", "CLOCK").put("clock", 423).put("days", 1)
                .put("offset", 12).put("sound", "CUSTOM").put("custom", uri)
                .put("alert", options.json()).put("enabled", true);
        prefs.edit().putString("presetSunrise", legacy.toString())
                .putBoolean("popupReminders", false).putBoolean("otherNotifications", true).apply();
        var settings = new AppSettings(app);
        var alert = settings.sunrise(AT);
        assertEquals(PresetReminders.Anchor.CLOCK, alert.anchor());
        assertEquals(423, alert.clock());
        assertEquals(uri, alert.sound());
        assertEquals(options, alert.alertOptions());
        assertFalse(alert.popup());
        assertTrue(alert.enabled());
        assertFalse(PresetReminders.dhikrEnabled(settings));
        assertNull(alert.time(monday.plusDays(1), settings, settings.prayerTimes(monday.plusDays(1))));
        settings.save();
        settings.reload();
        assertEquals(alert, settings.sunrise(AT));
        var plan = AlertScheduler.plan(settings, monday, true, false, false);
        long at = monday.atTime(7, 3).atZone(settings.zone()).toInstant().toEpochMilli();
        assertEquals(1, plan.timeline.values().stream().flatMap(java.util.Collection::stream)
                .filter(e -> "SUNRISE".equals(e.getString("presetKind"))).count());
        assertTrue(plan.timeline.get(at).stream().anyMatch(e -> (monday + "/sunrise").equals(e.getString("key"))));
        var reset = alert.withAnchor(PresetReminders.Anchor.SUNRISE);
        assertEquals(0, reset.offset());
        assertEquals(uri, reset.sound());
    }

    @Test public void mutedLegacyBeforeDoesNotTurnItselfOnWhenOtherNotificationsChange() {
        prefs.edit().putBoolean("sunriseAlarm", true).putInt("sunriseMinutes", 25).apply();
        var settings = new AppSettings(app);
        assertFalse(settings.sunrise(BEFORE).enabled());
        assertEquals(-25, settings.sunrise(BEFORE).offset());
        var baseline = settings.snapshot();
        settings.otherNotifications = true;
        settings.saveChanges(baseline);
        settings.reload();
        assertFalse(settings.sunrise(BEFORE).enabled());
        assertFalse(PresetReminders.dhikrAndSunriseEnabled(settings));
    }

    @Test public void independentRulesUseAdjustedSunriseAndRespectTheWeekdayAcrossMidnight() {
        prefs.edit().putInt("offset_SUNRISE", 18).apply();
        var settings = new AppSettings(app);
        for (var slot : values()) {
            settings.setSunrise(slot, settings.sunrise(slot).withEnabled(true).withMinutes(1000).withDays(1));
        }
        var sunrise = settings.prayerTimes(monday).get(PrayerEngine.Prayer.SUNRISE);
        var plan = AlertScheduler.plan(settings, monday, true, false, false);
        for (var slot : values()) {
            int offset = slot == AT ? 0 : slot == BEFORE ? -720 : 720;
            long at = sunrise.plusMinutes(offset).toInstant().toEpochMilli();
            var event = plan.timeline.get(at).stream().filter(e -> slot.name().equals(e.getString("sunriseSlot")))
                    .findFirst().orElseThrow();
            assertEquals(settings.sunrise(slot), SunriseAlerts.current(settings, event, at));
            settings.setSunrise(slot, settings.sunrise(slot).withEnabled(false));
            assertNull(SunriseAlerts.current(settings, event, at));
        }
    }

    @Test public void librarySoundsAreRemappedAndSettingsOnlyBackupsKeepTheTiming() throws Exception {
        var settings = new AppSettings(app);
        String original = "file:///prayer_voices/test.ogg";
        String restored = "file:///backup_audio/test.ogg";
        settings.voices.put(original, "test");
        settings.setSunrise(BEFORE, settings.sunrise(BEFORE).withMinutes(27).withEnabled(true)
                .withPopup(false).withSound(original).withAlertOptions(AlertOptions.DEFAULT));
        settings.setSunrise(AFTER, settings.sunrise(AFTER).withSound("builtin:hayya_makkah"));
        settings.save();
        var archive = BackupData.capture(app);
        archive.remapAudio(name -> name.equals(original) ? restored : "");
        BackupData.decode(archive.encode()).restore(app);
        settings.reload();
        assertEquals(restored, settings.sunrise(BEFORE).sound());
        assertEquals("builtin:hayya_makkah", settings.sunrise(AFTER).sound());
        var noAudio = BackupData.captureSettingsOnly(app);
        BackupData.decode(noAudio.encode()).restore(app);
        settings.reload();
        assertEquals(CueSounds.EARLY_DEFAULT, settings.sunrise(BEFORE).sound());
        assertEquals(27, settings.sunrise(BEFORE).minutes());
        assertFalse(settings.sunrise(BEFORE).popup());
        assertEquals(AlertOptions.DEFAULT, settings.sunrise(BEFORE).alertOptions());
    }

    @Test public void screenAndBackgroundReachServiceWithOtherNoticesOffAndSnoozeSurvivesReschedule() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        var settings = new AppSettings(app);
        assertFalse(settings.otherNotifications);
        settings.setSunrise(AT, settings.sunrise(AT).withEnabled(true).withPopup(true)
                .withSound("builtin:hayya_makkah").withAlertOptions(AlertOptions.DEFAULT));
        settings.setSunrise(AFTER, settings.sunrise(AFTER).withEnabled(true).withPopup(false).withMinutes(12)
                .withAlertOptions(AlertOptions.DEFAULT));
        settings.save();
        ZonedDateTime sunrise = settings.prayerTimes(monday).get(PrayerEngine.Prayer.SUNRISE);
        Bundle data = deliver(sunrise, AT);
        assertTrue(data.getBoolean("useScreen"));
        AlertScheduler.clearExtraNotices(app);
        assertTrue(TimedAlerts.isCurrent(app, data));
        assertTrue(TimedAlerts.complete(app, data, true));
        AlertScheduler.clearExtraNotices(app);
        assertTrue(app.getSharedPreferences("active_timed_alert", 0).contains("scheduled/" + data.getString("token")));
        assertFalse(deliver(sunrise.plusMinutes(12), AFTER).getBoolean("useScreen"));
    }

    @Test public void beforeSunriseUsesOriginalDeadlineAndRejectsLateSnoozes() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        var settings = new AppSettings(app);
        var options = new AlertOptions(60, 5, AlertOptions.UNLIMITED, 0);
        var before = settings.sunrise(BEFORE).withEnabled(true).withMinutes(10).withAlertOptions(options);
        settings.setSunrise(BEFORE, before);
        settings.save();
        long now = System.currentTimeMillis();
        long origin = now - 8 * 60_000L;
        long deadline = now + 2 * 60_000L;
        assertEquals(deadline, before.deadline(origin));
        assertEquals(0L, settings.sunrise(AT).deadline(origin));
        assertEquals(0L, settings.sunrise(AFTER).deadline(origin));
        String key = SunriseAlerts.key(settings, monday, BEFORE);
        AlertScheduler.registerChannels(app);
        var turn = new TimedAlerts.Turn(key, origin, 2);
        assertTrue(TimedAlerts.present(app, turn, settings, null, "A", "B",
                ReminderAudio.bundled(app, "bird_soft"), null, options, before, null));
        var playback = shadowOf(app).getNextStartedService();
        assertNotNull(playback);
        assertEquals(deadline, playback.getLongExtra("clipDeadline", 0));
        var data = playback.getBundleExtra(TimedAlerts.SERVICE_DATA);
        assertEquals(deadline, data.getLong("alertDeadline"));
        assertTrue(TimedAlerts.canSnooze(data, deadline - 300_001L));
        assertFalse(TimedAlerts.canSnooze(data, deadline - 300_000L));
        assertFalse(TimedAlerts.complete(app, data, true));
        assertFalse(app.getSharedPreferences("active_timed_alert", 0).contains("scheduled/" + data.getString("token")));
        assertEquals(1, TimedAlerts.build(app, "A", "B", data, true, TimedAlerts.CHANNEL).actions.length);
        var service = Robolectric.buildService(AdhanService.class, playback).create().startCommand(0, 1);
        service.destroy();
    }

    @Test public void openScreenDropsSnoozeArrowsWhenNextSnoozeWouldCrossSunrise() {
        var data = new TimedAlerts.Turn("sunrise", 1, 0).control(AlertOptions.DEFAULT);
        data.putLong("alertDeadline", System.currentTimeMillis() + 305_000L);
        app.getSharedPreferences("active_timed_alert", 0).edit()
                .putLong(data.getString("token"), Long.MAX_VALUE).apply();
        var intent = AlertPresentation.screen(app, "sunrise", "A", "B", -1, 1, data);
        intent.putExtra("stopMoves", 1);
        try (var activity = Robolectric.buildActivity(AdhanScreen.class, intent).setup()) {
            AlertSwipeView swipe = org.robolectric.util.ReflectionHelpers.getField(activity.get(), "swipe");
            for (int i = 0; i < 4; i++) assertTrue(swipe.showsArrow(i));
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6));
            int visible = 0;
            for (int i = 0; i < 4; i++) if (swipe.showsArrow(i)) visible++;
            assertEquals(1, visible);
            assertFalse(activity.get().isFinishing());
        }
    }

    @Test public void delayedReplayCannotRevivePreSunriseAlertAtSunrise() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        var settings = new AppSettings(app);
        settings.setSunrise(BEFORE, settings.sunrise(BEFORE).withEnabled(true).withMinutes(10));
        settings.save();
        long sunrise = settings.prayerTimes(monday).get(PrayerEngine.Prayer.SUNRISE).toInstant().toEpochMilli();
        AlertScheduler.registerChannels(app);
        var turn = new TimedAlerts.Turn(SunriseAlerts.key(settings, monday, BEFORE), sunrise - 600_000L, 1);
        AlertScheduler.deliverSnooze(app, turn, sunrise - 500, sunrise);
        assertNull(shadowOf(app).getNextStartedService());
        assertNull(shadowOf(app.getSystemService(android.app.NotificationManager.class))
                .getNotification(turn.key(), AlertScheduler.NOTIFICATION_ID));
    }

    @Test public void silentAndExpiredSunriseDoNotStartPlayback() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        var settings = new AppSettings(app);
        settings.setSunrise(AT, settings.sunrise(AT).withEnabled(true).withSound(AppSettings.EARLY_NO_SOUND));
        settings.setSunrise(BEFORE, settings.sunrise(BEFORE).withEnabled(true).withMinutes(2));
        settings.save();
        long at = settings.prayerTimes(monday).get(PrayerEngine.Prayer.SUNRISE).toInstant().toEpochMilli();
        AlertScheduler.reschedule(app, false, at - 180_000);
        var alarms = shadowOf(app.getSystemService(AlarmManager.class)).getScheduledAlarms();
        var previous = alarms.stream().filter(a -> a.triggerAtTime == at - 120_000).findFirst().orElseThrow();
        var current = alarms.stream().filter(a -> a.triggerAtTime == at).findFirst().orElseThrow();
        AlertScheduler.deliver(app, shadowOf(previous.operation).getSavedIntent(), at);
        AlertScheduler.deliver(app, shadowOf(current.operation).getSavedIntent(), at);
        assertNull(shadowOf(app).getNextStartedService());
        var notifications = shadowOf(app.getSystemService(android.app.NotificationManager.class));
        assertNull(notifications.getNotification(monday + "/sunrise/BEFORE", AlertScheduler.NOTIFICATION_ID));
        var silent = notifications.getNotification(monday + "/sunrise", AlertScheduler.NOTIFICATION_ID);
        assertNotNull(silent);
        assertEquals(AlertScheduler.QUIET_CHANNEL, silent.getChannelId());
        assertNull(silent.fullScreenIntent);
    }

    private Bundle deliver(ZonedDateTime time, SunriseAlerts.Slot slot) {
        long at = time.toInstant().toEpochMilli();
        AlertScheduler.reschedule(app, false, at - 10_000);
        var alarm = shadowOf(app.getSystemService(AlarmManager.class)).getScheduledAlarms().stream()
                .filter(a -> a.triggerAtTime == at).findFirst().orElseThrow();
        Intent event = shadowOf(alarm.operation).getSavedIntent();
        AlertScheduler.deliver(app, event, at);
        AlertScheduler.deliver(app, event, at);
        Intent playback = shadowOf(app).getNextStartedService();
        assertNotNull(playback);
        assertNull(shadowOf(app).getNextStartedService());
        var service = Robolectric.buildService(AdhanService.class, playback).create();
        try {
            service.startCommand(0, 1);
            Bundle data = playback.getBundleExtra(TimedAlerts.SERVICE_DATA);
            assertEquals("sunrise", data.getString("alertKind"));
            assertEquals(slot.name(), data.getString("sunriseSlot"));
            assertEquals(PrayerEngine.Prayer.SUNRISE.ordinal(), data.getInt("prayer"));
            if (slot == AT) assertTrue(playback.getStringExtra("customSound").endsWith("/raw/hayya_makkah"));
            return data;
        } finally {
            service.destroy();
        }
    }
}
