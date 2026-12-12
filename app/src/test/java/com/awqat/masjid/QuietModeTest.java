package com.awqat.masjid;

import static com.awqat.masjid.AppSettings.MuteMode.OFF;
import static com.awqat.masjid.AppSettings.MuteMode.SILENT;
import static com.awqat.masjid.AppSettings.MuteMode.VIBRATE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.media.AudioManager;
import android.os.Vibrator;
import android.service.notification.Condition;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class QuietModeTest {
    private Context context;
    private AudioManager audio;
    private NotificationManager notifications;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        audio = context.getSystemService(AudioManager.class);
        notifications = context.getSystemService(NotificationManager.class);
        Shadows.shadowOf(notifications).setNotificationPolicyAccessGranted(true);
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
        Shadows.shadowOf(context.getSystemService(Vibrator.class)).setHasVibrator(true);
        audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
    }

    @Test public void fridayDndLeavesTheRingerAloneAndReleasesOnlyItsOwnWindow() {
        assertTrue(QuietMode.setActive(context, VIBRATE));
        assertTrue(QuietMode.setActive(context, AppSettings.MuteMode.DND));
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.getCurrentInterruptionFilter());
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.getRingerMode());
        assertTrue(QuietMode.setActive(context, AppSettings.MuteMode.DND));
        assertTrue(QuietMode.setActive(context, SILENT));
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.getCurrentInterruptionFilter());
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.getRingerMode());
        assertTrue(QuietMode.setActive(context, OFF));
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
        assertTrue(QuietMode.setActive(context, AppSettings.MuteMode.DND));
        assertFalse(QuietMode.setActive(context, OFF));
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.getCurrentInterruptionFilter());
    }

    @Test public void fridayDndRequiresPermissionAndDoesNotFallbackToRingerMute() {
        Shadows.shadowOf(notifications).setNotificationPolicyAccessGranted(false);
        assertFalse(QuietMode.setActive(context, AppSettings.MuteMode.DND));
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.getCurrentInterruptionFilter());
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.getRingerMode());
    }

    @Test public void circulationBetweenSilentAndVibrateOnlyChangesTheRinger() {
        assertTrue(QuietMode.setActive(context, VIBRATE));
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.getRingerMode());
        assertTrue(QuietMode.setActive(context, SILENT));
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.getRingerMode());
        assertTrue(QuietMode.setActive(context, VIBRATE));
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.getRingerMode());
        assertTrue(QuietMode.setActive(context, OFF));
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.getRingerMode());
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.getCurrentInterruptionFilter());
        assertTrue(notifications.getAutomaticZenRules().isEmpty());
    }

    @Test public void scheduledEndReturnsToNormalEvenIfPhoneWasAlreadyManuallyMuted() {
        audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);
        assertFalse(QuietMode.setActive(context, OFF));
        assertEquals(AudioManager.RINGER_MODE_SILENT, audio.getRingerMode());
        assertTrue(QuietMode.setActive(context, SILENT));
        assertTrue(QuietMode.setActive(context, OFF));
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.getRingerMode());
    }

    @Test public void upgradeRemovesOnlyTheAppsOldPrayerRuleAndFinishesAnInterruptedWindow() {
        String obsolete = addRule("prayer-quiet");
        String other = addRule("other");
        context.getSharedPreferences("prayer_quiet_state", Context.MODE_PRIVATE)
                .edit().putString("ruleId", other).putInt("ringerApplied", AudioManager.RINGER_MODE_SILENT).commit();
        audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);

        assertTrue(QuietMode.setActive(context, OFF));

        assertNull(notifications.getAutomaticZenRule(obsolete));
        assertNotNull(notifications.getAutomaticZenRule(other));
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.getRingerMode());
    }

    @Test public void activeDoNotDisturbIsLeftAlone() {
        assertTrue(QuietMode.setActive(context, VIBRATE));
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);

        assertFalse(QuietMode.setActive(context, OFF));

        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, notifications.getCurrentInterruptionFilter());
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.getRingerMode());

        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
        assertFalse(QuietMode.setActive(context, OFF));
        assertEquals(AudioManager.RINGER_MODE_VIBRATE, audio.getRingerMode());
    }

    @Test
    @Config(shadows = RingerWithZenCoupling.class)
    public void aPlatformThatCouplesMuteToDoNotDisturbRollsBackTheRequest() {
        assertFalse(QuietMode.setActive(context, SILENT));
        assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.getRingerMode());
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, notifications.getCurrentInterruptionFilter());
        assertFalse(QuietMode.setActive(context, OFF));
    }

    private String addRule(String condition) {
        return notifications.addAutomaticZenRule(new AutomaticZenRule("Test rule", null,
                new ComponentName(context, MainActivity.class), Condition.newId(context).appendPath(condition).build(),
                null, NotificationManager.INTERRUPTION_FILTER_PRIORITY, true));
    }

    @Implements(AudioManager.class)
    public static class RingerWithZenCoupling extends ShadowAudioManager {
        @Override @Implementation
        protected void setRingerMode(int mode) {
            super.setRingerMode(mode);
            NotificationManager notifications = RuntimeEnvironment.getApplication().getSystemService(NotificationManager.class);
            notifications.setInterruptionFilter(mode == AudioManager.RINGER_MODE_SILENT
                    ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL);
        }
    }
}
