package com.awqat.masjid;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.res.Configuration;

import java.util.Locale;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlarmManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class MainActivityTest {
    @Test
    public void coldLaunchCreatesItsWindow() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertTrue(controller.get().findViewById(android.R.id.content).isShown());
        }
    }

    @Test
    public void applicationLabelKeepsExactArabicNameInEnglish() {
        var app = RuntimeEnvironment.getApplication();
        var configuration = new Configuration(app.getResources().getConfiguration());
        configuration.setLocale(Locale.ENGLISH);
        var localized = app.createConfigurationContext(configuration);
        assertEquals("وَأَقِيمُوا الصَّلَاةَ", localized.getString(R.string.app_name));
        assertEquals(R.string.app_name, app.getApplicationInfo().labelRes);
    }

    @Test
    @Config(shadows = RejectingAlarms.class)
    public void coldLaunchSurvivesUnavailableAlarmScheduling() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication())
                .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertTrue(controller.get().findViewById(android.R.id.content).isShown());
            assertTrue(RejectingAlarms.attemptedExact);
            assertTrue(RejectingAlarms.attemptedFallback);
        }
    }

    @Implements(AlarmManager.class)
    public static class RejectingAlarms extends ShadowAlarmManager {
        static boolean attemptedExact;
        static boolean attemptedFallback;

        @Override @Implementation protected boolean canScheduleExactAlarms() {
            return true;
        }

        @Override @Implementation protected void setAlarmClock(AlarmManager.AlarmClockInfo info, PendingIntent operation) {
            attemptedExact = true;
            throw new SecurityException("Exact alarm permission changed");
        }

        @Override @Implementation protected void setAndAllowWhileIdle(int type, long time, PendingIntent operation) {
            if ("com.awqat.masjid.ALERT_ALARM".equals(Shadows.shadowOf(operation).getSavedIntent().getAction())) {
                attemptedFallback = true;
                throw new IllegalStateException("Alarm service rejected the fallback");
            }
        }
    }
}
