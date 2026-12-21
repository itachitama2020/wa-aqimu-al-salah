package com.awqat.masjid;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ChannelDndTest {
    @Test public void registrationPreservesAnExistingChannelChoice() {
        Context app = RuntimeEnvironment.getApplication();
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        Shadows.shadowOf(manager).setNotificationPolicyAccessGranted(true);
        String id = AlertScheduler.ADHAN_CHANNEL;
        NotificationChannel current = new NotificationChannel(id, id, NotificationManager.IMPORTANCE_HIGH);
        current.setBypassDnd(true);
        manager.createNotificationChannel(current);
        AlertScheduler.registerChannels(app);
        assertTrue(manager.getNotificationChannel(id).canBypassDnd());
    }

    @Test public void migrationNeverCopiesExceptionsEvenWithPolicyAccess() {
        Context app = RuntimeEnvironment.getApplication();
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        Shadows.shadowOf(manager).setNotificationPolicyAccessGranted(true);
        String[] channels = {"adhan_notification", "iqama_notification", "prayer_early",
                "hijri_reminders", "sunrise_suhoor", "preset_dhikr"};
        for (String id : channels) {
            NotificationChannel old = new NotificationChannel(id, id, NotificationManager.IMPORTANCE_LOW);
            old.setBypassDnd(true);
            old.setSound(null, null);
            manager.createNotificationChannel(old);
            assertTrue(id, manager.getNotificationChannel(id).canBypassDnd());
        }
        AlertScheduler.registerChannels(app);
        AlertScheduler.registerChannels(app);
        for (String id : channels) {
            NotificationChannel current = manager.getNotificationChannel(id + "_v2");
            assertNotNull(id, current);
            assertFalse(id, current.canBypassDnd());
            assertEquals(id, NotificationManager.IMPORTANCE_LOW, current.getImportance());
            assertNull(id, current.getSound());
            assertTrue(id, manager.getNotificationChannel(id).canBypassDnd());
        }
    }
}
