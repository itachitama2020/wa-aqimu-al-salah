package com.awqat.masjid;

import android.Manifest;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.PowerManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.util.DataSource;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AlertPresentationTest {
    private Application app;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        AlertScheduler.registerChannels(app);
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(true);
        shadowOf(app.getSystemService(KeyguardManager.class)).setKeyguardLocked(false);
        ShadowSettings.setCanDrawOverlays(true);
    }

    private void show() {
        AlertPresentation.show(app, "a", "title", "body", 2, 7, null);
    }

    @Test public void directDisplayNeedsPermissionAndAnUnlockedInteractivePhone() {
        ShadowSettings.setCanDrawOverlays(false);
        show();
        assertNull(shadowOf(app).getNextStartedActivity());
        ShadowSettings.setCanDrawOverlays(true);
        shadowOf(app.getSystemService(KeyguardManager.class)).setKeyguardLocked(true);
        show();
        assertNull(shadowOf(app).getNextStartedActivity());
        shadowOf(app.getSystemService(KeyguardManager.class)).setKeyguardLocked(false);
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(false);
        show();
        assertNull(shadowOf(app).getNextStartedActivity());
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(true);
        show();
        var intent = shadowOf(app).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(AdhanScreen.class.getName(), intent.getComponent().getClassName());
        assertEquals(2, intent.getIntExtra("prayer", -1));
        assertEquals(7, intent.getIntExtra("stopMoves", -1));
        try (var controller = Robolectric.buildActivity(AdhanScreen.class, intent).setup()) {
            AlertPresentation.close("other", null);
            assertFalse(controller.get().isFinishing());
            AlertPresentation.close("a", null);
            assertTrue(controller.get().isFinishing());
        }
        app.getSystemService(NotificationManager.class).deleteNotificationChannel(AlertScheduler.POPUP_CHANNEL);
        show();
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test public void oneShotControlHonorsDisplayModeAndActiveToken() {
        Bundle data = new TimedAlerts.Turn("key", 1, 0).control(AlertOptions.LEGACY);
        data.putBoolean("useScreen", true);
        AlertPresentation.show(app, "key", "title", "body", -1, 2, data);
        assertNull(shadowOf(app).getNextStartedActivity());
        app.getSharedPreferences("active_timed_alert", 0).edit()
                .putLong(data.getString("token"), Long.MAX_VALUE).apply();
        data.putBoolean("useScreen", false);
        AlertPresentation.show(app, "key", "title", "body", -1, 2, data);
        assertNull(shadowOf(app).getNextStartedActivity());
        data.putBoolean("useScreen", true);
        data.putInt("stopMoves", 4);
        AlertPresentation.show(app, "key", "title", "body", -1, 2, data);
        var intent = shadowOf(app).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(4, intent.getIntExtra("stopMoves", -1));
        try (var controller = Robolectric.buildActivity(AdhanScreen.class, intent).setup()) {
            AlertPresentation.close("key", new TimedAlerts.Turn("key", 1, 1).control(AlertOptions.DEFAULT));
            assertFalse(controller.get().isFinishing());
            assertTrue(TimedAlerts.complete(app, data, false));
            assertTrue(controller.get().isFinishing());
        }
    }

    private android.net.Uri testSound() {
        var sound = ReminderAudio.bundled(app, "bird_soft");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(app, sound),
                new ShadowMediaPlayer.MediaInfo(3000, 10));
        return sound;
    }

    private android.media.MediaPlayer startMuted(AdhanService service) {
        android.os.Handler worker = org.robolectric.util.ReflectionHelpers.getField(service, "audioHandler");
        shadowOf(worker.getLooper()).idleFor(java.time.Duration.ofMillis(50));
        shadowOf(android.os.Looper.getMainLooper()).idle();
        android.media.MediaPlayer player = org.robolectric.util.ReflectionHelpers.getField(service, "player");
        assertNotNull(player);
        assertTrue(player.isPlaying());
        assertEquals(0f, shadowOf(player).getLeftVolume(), 0f);
        assertEquals(0f, shadowOf(player).getRightVolume(), 0f);
        assertNull(org.robolectric.util.ReflectionHelpers.getField(service, "focus"));
        assertEquals(0, (int) org.robolectric.util.ReflectionHelpers.getField(service, "fadeMillis"));
        return player;
    }

    @Test public void silentPhoneKeepsReminderVisibleWithSnoozeUntilTimeout() {
        app.getSystemService(AudioManager.class).setRingerMode(AudioManager.RINGER_MODE_SILENT);
        var data = new TimedAlerts.Turn("early", 1, 0).control(AlertOptions.DEFAULT);
        data.putBoolean("useScreen", true);
        app.getSharedPreferences("active_timed_alert", 0).edit()
                .putLong(data.getString("token"), Long.MAX_VALUE).apply();
        var play = new android.content.Intent(app, AdhanService.class)
                .putExtra("clipOnly", true).putExtra("earlyClip", true)
                .putExtra("title", "A").putExtra("body", "B").putExtra("key", "early")
                .putExtra("customSound", testSound().toString()).putExtra("fade", 12)
                .putExtra("clipTimeout", 60000L).putExtra(TimedAlerts.SERVICE_DATA, data);
        var service = Robolectric.buildService(AdhanService.class, play).create().startCommand(0, 1);
        try {
            assertFalse(AdhanService.isPrayerAudioActive());
            assertNull(org.robolectric.util.ReflectionHelpers.getField(service.get(), "focus"));
            assertTrue(startMuted(service.get()).isLooping());
            var intent = shadowOf(app).getNextStartedActivity();
            assertNotNull(intent);
            try (var activity = Robolectric.buildActivity(AdhanScreen.class, intent).setup()) {
                var main = shadowOf(android.os.Looper.getMainLooper());
                main.idleFor(java.time.Duration.ofSeconds(59));
                assertFalse(activity.get().isFinishing());
                assertTrue(TimedAlerts.isCurrent(app, data));
                main.idleFor(java.time.Duration.ofSeconds(1));
                assertTrue(activity.get().isFinishing());
                assertEquals(0, data.getInt("snoozes"));
            }
        } finally {
            service.destroy();
        }
    }

    @Test public void vibrateModeKeepsAdhanVisibleUntilClipCompletes() {
        app.getSystemService(AudioManager.class).setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        var screen = android.app.PendingIntent.getActivity(app, 42,
                AlertPresentation.screen(app, "fajr", "A", "B", 0, 1, null),
                android.app.PendingIntent.FLAG_IMMUTABLE);
        assertTrue(AdhanService.play(app, "fajr", "A", "B", testSound().toString(), false,
                AppSettings.Tone.ADHAN, false, 100, 12, screen, 0, 1));
        var service = Robolectric.buildService(AdhanService.class, shadowOf(app).getNextStartedService())
                .create().startCommand(0, 1);
        try {
            var player = startMuted(service.get());
            var intent = shadowOf(app).getNextStartedActivity();
            assertNotNull(intent);
            assertFalse(AdhanService.isPrayerAudioActive());
            try (var activity = Robolectric.buildActivity(AdhanScreen.class, intent).setup()) {
                assertFalse(activity.get().isFinishing());
                shadowOf(player).invokeCompletionListener();
                shadowOf(android.os.Looper.getMainLooper()).idle();
                assertTrue(activity.get().isFinishing());
            }
        } finally {
            service.destroy();
        }
    }

    @Test public void loopingAlertRisesAcrossClipBoundaries() { checkGain(true, 6); }
    @Test public void adhanRisesToSelectedVolume() { checkGain(false, 3); }
    @Test public void disabledFadeStartsAtSelectedVolume() { checkGain(false, 0); }

    private void checkGain(boolean loop, int seconds) {
        var audio = app.getSystemService(AudioManager.class);
        audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 3, 0);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var play = new android.content.Intent(app, AdhanService.class)
                .putExtra("title", "A").putExtra("body", "B").putExtra("key", loop ? "early" : "adhan")
                .putExtra("customSound", testSound().toString()).putExtra("volume", 65).putExtra("fade", seconds);
        if (loop) {
            Bundle data = new TimedAlerts.Turn("early", 1, 0).control(AlertOptions.DEFAULT);
            data.putBoolean("loop", true);
            app.getSharedPreferences("active_timed_alert", 0).edit()
                    .putLong(data.getString("token"), Long.MAX_VALUE).apply();
            play.putExtra("clipOnly", true).putExtra("earlyClip", true)
                    .putExtra("clipTimeout", 60000L).putExtra(TimedAlerts.SERVICE_DATA, data);
        }
        var service = Robolectric.buildService(AdhanService.class, play).create().startCommand(0, 1);
        try {
            android.os.Handler worker = org.robolectric.util.ReflectionHelpers.getField(service.get(), "audioHandler");
            var clock = shadowOf(worker.getLooper());
            clock.idleFor(java.time.Duration.ofMillis(50));
            android.media.MediaPlayer player = org.robolectric.util.ReflectionHelpers.getField(service.get(), "player");
            var track = shadowOf(player);
            assertEquals(seconds == 0 ? .65f : .021f, track.getLeftVolume(), .005f);
            if (seconds > 0) {
                int half = loop ? 3000 : 1125;
                clock.idleFor(java.time.Duration.ofMillis(half));
                assertEquals(.116f, track.getLeftVolume(), .02f);
                clock.idleFor(java.time.Duration.ofMillis(half + 50));
                assertEquals(.65f, track.getRightVolume(), .001f);
            }
        } finally {
            // Directly injected commands don't reserve a launch sequence. Stop the
            // simulated session before destroying it, just as the dismiss action does.
            service.get().onStartCommand(null, 0, 2);
            service.destroy();
        }
        assertEquals(3, audio.getStreamVolume(AudioManager.STREAM_ALARM));
    }

    @Test public void finishedSoundClosesScreenWithoutConsumingSnoozeOrReopeningIt() {
        checkFinishedSound(false);
    }

    @Test public void naturalCompletionClosesScreenBeforeTimeout() {
        checkFinishedSound(true);
    }

    private void checkFinishedSound(boolean natural) {
        AudioManager audio = app.getSystemService(AudioManager.class);
        audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 3, 0);
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        var sound = ReminderAudio.bundled(app, "bird_soft");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(app, sound),
                new ShadowMediaPlayer.MediaInfo(3000, 10));
        Bundle data = new TimedAlerts.Turn("early", 1, 1).control(natural ? AlertOptions.LEGACY : AlertOptions.DEFAULT);
        data.putBoolean("useScreen", true);
        app.getSharedPreferences("active_timed_alert", 0).edit()
                .putLong(data.getString("token"), Long.MAX_VALUE).apply();
        app.getSharedPreferences(AppSettings.STORE, 0).edit()
                .putBoolean(AppSettings.OTHER_NOTIFICATIONS_KEY, true).apply();
        android.content.Intent play = new android.content.Intent(app, AdhanService.class)
                .putExtra("clipOnly", true).putExtra("earlyClip", true)
                .putExtra("title", "A").putExtra("body", "B").putExtra("key", "early")
                .putExtra("customSound", sound.toString())
                .putExtra("clipTimeout", 1000L).putExtra(TimedAlerts.SERVICE_DATA, data);
        var service = Robolectric.buildService(AdhanService.class, play).create().startCommand(0, 1);
        try {
            var screen = AlertPresentation.screen(service.get(), "early", "A", "B", -1, 1, data);
            try (var activity = Robolectric.buildActivity(AdhanScreen.class, screen).setup()) {
                assertFalse(activity.get().isFinishing());
                if (natural) {
                    android.os.Handler worker = org.robolectric.util.ReflectionHelpers.getField(service.get(), "audioHandler");
                    shadowOf(worker.getLooper()).idle();
                    android.media.MediaPlayer player = org.robolectric.util.ReflectionHelpers.getField(service.get(), "player");
                    assertNotNull(player);
                    shadowOf(player).invokeCompletionListener();
                    shadowOf(android.os.Looper.getMainLooper()).idle();
                } else {
                    shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
                }
                assertTrue(activity.get().isFinishing());
                assertTrue(TimedAlerts.isCurrent(app, data));
                assertEquals(1, data.getInt("snoozes"));
                var notice = shadowOf(app.getSystemService(NotificationManager.class))
                        .getAllNotifications().stream()
                        .filter(n -> n.actions != null && n.actions.length == 2)
                        .findFirst().orElseThrow();
                assertEquals(2, notice.actions.length);
                assertNull(notice.fullScreenIntent);
                assertEquals(MainActivity.class.getName(), shadowOf(notice.contentIntent)
                        .getSavedIntent().getComponent().getClassName());
            }
            try (var late = Robolectric.buildActivity(AdhanScreen.class, screen).create()) {
                assertTrue(late.get().isFinishing());
            }
        } finally {
            service.destroy();
        }
    }

    @Test public void delayedAdhanScreenCannotOpenWithoutPlayback() {
        var intent = AlertPresentation.screen(app, "adhan", "A", "B", 0, 1, null)
                .putExtra("playbackScreen", true);
        try (var late = Robolectric.buildActivity(AdhanScreen.class, intent).create()) {
            assertTrue(late.get().isFinishing());
        }
    }

    @Test public void notificationDurationDoesNotRestartOnRotation() {
        assertEquals(1250, NotificationSoundExpiry.remaining(1000, 2000, 1750));
        assertEquals(0, NotificationSoundExpiry.remaining(1000, 2000, 3000));
        assertEquals(0, NotificationSoundExpiry.remaining(1000, 2000, 900));
    }

    @Test public void backgroundAdhanNeverOpensAnActivityEvenWithSpecialAccess() {
        assertTrue(AdhanService.play(app, "fajr", "title", "body", "", false,
                AppSettings.Tone.ADHAN, false, 100, 0, null, 0, 1));
        var playback = shadowOf(app).getNextStartedService();
        var service = Robolectric.buildService(AdhanService.class, playback).create().startCommand(0, 1);
        try {
            assertNull(shadowOf(app).getNextStartedActivity());
        } finally {
            service.destroy();
        }
    }
}
