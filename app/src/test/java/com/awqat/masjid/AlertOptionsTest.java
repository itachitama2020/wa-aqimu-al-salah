package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.NotificationManager;
import android.content.Context;
import android.os.Bundle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AlertOptionsTest {
    @org.robolectric.annotation.Implements(NotificationManager.class)
    public static class FullScreenManager extends org.robolectric.shadows.ShadowNotificationManager {
        @org.robolectric.annotation.Implementation
        protected boolean canUseFullScreenIntent() { return true; }
    }

    @Config(shadows = FullScreenManager.class)
    @Test public void birdUsesSystemNotificationWithControlsAndNeverStartsAPlayer() {
        var app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        AlertScheduler.registerChannels(app);
        var manager = app.getSystemService(NotificationManager.class);
        var settings = new AppSettings(app);
        settings.popupEarly = true;
        settings.popupReminders = false;
        var bird = ReminderAudio.uri(app, AppSettings.ReminderSound.BIRD_SHARP, "");
        for (boolean early : new boolean[]{true, false}) {
            String key = early ? "bird-early" : "bird-reminder";
            var turn = new TimedAlerts.Turn(key, 1L, 0);
            TimedAlerts.present(app, turn, settings, early ? PrayerEngine.Prayer.FAJR : null,
                    "A", "B", bird, early ? AlertScheduler.EARLY_CHANNEL : AlertScheduler.REMINDER_CHANNEL,
                    AlertOptions.LEGACY);
            var notice = Shadows.shadowOf(manager).getNotification(key, AlertScheduler.NOTIFICATION_ID);
            var actual = manager.getNotificationChannel(notice.getChannelId());
            assertEquals(bird, actual.getSound());
            assertFalse(actual.canBypassDnd());
            assertEquals(android.app.Notification.CATEGORY_REMINDER, notice.category);
            assertEquals(2, notice.actions.length);
            assertEquals(early, notice.fullScreenIntent != null);
            assertNull(Shadows.shadowOf(app).getNextStartedService());
        }
    }

    @Test public void independentModesAndMoveCountsSurvivePartialSavesAndBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = context.getSharedPreferences(AppSettings.STORE, 0);
        prefs.edit().putInt("stopMoves", 7).apply();
        var settings = new AppSettings(context);
        assertEquals(7, settings.stopMoves);
        assertEquals(7, settings.earlyStopMoves);
        assertEquals(1, settings.adhanStopMoves);
        var baseline = settings.snapshot();
        settings.stopMoves = 4;
        settings.popupReminders = false;
        settings.saveChanges(baseline);
        settings = new AppSettings(context);
        assertEquals(7, settings.earlyStopMoves);
        assertTrue(settings.popupEarly);
        assertFalse(settings.popupReminders);
        settings.earlyStopMoves = 11;
        settings.adhanStopMoves = 6;
        settings.setAdhanBehaviorForAll(AppSettings.PrayerOption.POPUP, true);
        settings.save();
        var data = BackupData.decode(BackupData.capture(context).encode());
        prefs.edit().clear().apply();
        data.restore(context);
        settings = new AppSettings(context);
        assertEquals(4, settings.stopMoves);
        assertEquals(10, settings.earlyStopMoves);
        assertEquals(6, settings.adhanStopMoves);
        assertTrue(settings.popupAdhan);
        assertTrue(settings.popupEarly);
        assertFalse(settings.popupReminders);
    }

    @Test public void notificationOnlyUsesSystemActionsWhileOtherCategoryKeepsSwipeScreen() {
        var app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        AlertScheduler.registerChannels(app);
        var settings = new AppSettings(app);
        settings.popupEarly = false;
        settings.popupReminders = true;
        settings.stopMoves = 5;
        var early = new TimedAlerts.Turn("early", 123L, 0);
        var reminder = new TimedAlerts.Turn("reminder", 234L, 0);
        TimedAlerts.present(app, early, settings, PrayerEngine.Prayer.ASR, "A", "B", null,
                AlertScheduler.QUIET_CHANNEL, AlertOptions.LEGACY);
        TimedAlerts.present(app, reminder, settings, null, "C", "D",
                ReminderAudio.bundled(app, "bird_soft"), AlertScheduler.REMINDER_CHANNEL, AlertOptions.LEGACY);
        var manager = Shadows.shadowOf(app.getSystemService(NotificationManager.class));
        var first = manager.getNotification("early", AlertScheduler.NOTIFICATION_ID);
        assertEquals(2, first.actions.length);
        assertNull(first.fullScreenIntent);
        assertEquals(MainActivity.class.getName(), Shadows.shadowOf(first.contentIntent)
                .getSavedIntent().getComponent().getClassName());
        var second = manager.getNotification("reminder", AlertScheduler.NOTIFICATION_ID);
        var intent = Shadows.shadowOf(second.contentIntent).getSavedIntent();
        var controls = intent.getBundleExtra(TimedAlerts.SERVICE_DATA);
        assertEquals(ReminderAudio.bundled(app, "bird_soft").toString(), controls.getString("screenSound"));
        assertTrue(controls.containsKey("soundPostedAt"));
        assertEquals(AdhanScreen.class.getName(), intent.getComponent().getClassName());
        assertEquals("reminder", intent.getStringExtra("alertKind"));
        assertEquals(5, intent.getIntExtra("stopMoves", -1));
        assertEquals(-1, intent.getIntExtra("prayer", 0));
    }

    @Test public void elapsedPlaybackDoesNotChangeSnoozeCountAndActionsReflectTheLimit() {
        Context context = RuntimeEnvironment.getApplication();
        var settings = new AlertOptions(60, 6, 3, 12);
        Bundle active = new TimedAlerts.Turn("fajr", 1L, 2).control(settings);
        var playing = TimedAlerts.build(context, "Reminder", "Fajr", active, true, TimedAlerts.CHANNEL);
        var finished = TimedAlerts.build(context, "Reminder", "Fajr", active, false, TimedAlerts.CHANNEL);
        assertEquals(2, playing.actions.length);
        assertEquals(2, finished.actions.length);
        assertEquals(2, active.getInt("snoozes"));
        assertEquals(1, TimedAlerts.build(context, "Reminder", "Fajr",
                new TimedAlerts.Turn("fajr", 1L, 3).control(settings), true, TimedAlerts.CHANNEL).actions.length);
        assertTrue(TimedAlerts.canSnooze(999, AlertOptions.UNLIMITED));
    }

    @Test public void invalidStoredOptionsAreBoundedAndAbsentOptionsPreserveOneShotAlerts() {
        AlertOptions legacy = AlertOptions.decode(null);
        assertFalse(legacy.timed());
        assertEquals(legacy, AlertOptions.decode("malformed"));
        AlertOptions bounded = new AlertOptions(999, 0, 8, 2);
        assertEquals(new AlertOptions(60, 1, 3, 3), bounded);
        assertEquals(bounded, AlertOptions.decode(bounded.encode()));
        assertEquals(AlertOptions.UNLIMITED, bounded.withCount(AlertOptions.UNLIMITED).snoozeCount());
        assertFalse(AlertOptions.validStored(bounded.encode().replace("\"snoozeCount\":3", "\"snoozeCount\":4")));
    }

    @Test public void eachPrayerAndReminderOwnsItsOptionsAndBacksThemUp() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        AlertOptions fajr = new AlertOptions(10, 2, 5, 12);
        AlertOptions reminder = new AlertOptions(40, 8, AlertOptions.UNLIMITED, 0);
        settings.profile(PrayerEngine.Prayer.FAJR).earlyAlertOptions = fajr;
        settings.profile(PrayerEngine.Prayer.ISHA).earlyAlertOptions = reminder;
        settings.reminders.add(new AppSettings.Reminder("own", "Test", 2026, 12, 12, 12, 30,
                AppSettings.Repeat.DAILY, null, true, true, 0, null, 0, 1,
                AppSettings.ReminderSound.DEFAULT, "", reminder, 0xff468ab1));
        settings.presetFasting = settings.presetFasting.withAlertOptions(reminder);
        PresetReminders.Kind morning = PresetReminders.Kind.MORNING;
        settings.presetDaily.put(morning, settings.presetDaily.get(morning).withAlertOptions(fajr));
        settings.save();

        AppSettings restored = new AppSettings(context);
        assertEquals(fajr, restored.earlyAlertOptions(PrayerEngine.Prayer.FAJR));
        assertEquals(reminder, restored.earlyAlertOptions(PrayerEngine.Prayer.ISHA));
        assertFalse(restored.earlyAlertOptions(PrayerEngine.Prayer.ASR).timed());
        assertEquals(reminder, restored.reminders.get(0).alertOptions);
        assertEquals(0xff468ab1, restored.reminders.get(0).color);
        assertEquals(reminder, restored.presetFasting.alertOptions());
        assertEquals(fajr, restored.presetDaily.get(morning).withEnabled(false).alertOptions());

        var data = BackupData.capture(context).values.get(AppSettings.STORE);
        assertEquals(fajr.encode(), data.get("profile_FAJR_earlyAlert"));
        assertTrue(data.get("reminders").toString().contains("snoozeMinutes"));
    }
}
