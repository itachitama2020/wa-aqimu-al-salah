package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Bundle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AlertOptionsTest {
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
