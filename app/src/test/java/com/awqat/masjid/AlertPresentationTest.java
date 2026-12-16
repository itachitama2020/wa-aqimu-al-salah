package com.awqat.masjid;

import android.Manifest;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.NotificationManager;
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
