package com.awqat.masjid;

import android.content.Context;
import android.content.ContextWrapper;
import android.database.sqlite.SQLiteCantOpenDatabaseException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AlertDeliveryStoreTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final long now = 1_800_000_000_000L;

    @Test public void duplicateBroadcastConsumesOnlyItsOwnSlot() throws Exception {
        var schedule = app.getSharedPreferences("scheduled_prayer_alarms", 0);
        var slots = new java.util.HashSet<String>();
        long at = System.currentTimeMillis();
        for (int i = 0; i <= 9; i++) slots.add(Long.toString(at + i));
        schedule.edit().putStringSet("times", slots).apply();
        var alarm = new android.content.Intent(AlertScheduler.ACTION_ALARM).putExtra("at", at);
        var event = new android.os.Bundle();
        event.putInt("type", 1);
        event.putInt("prayer", PrayerEngine.Prayer.FAJR.ordinal());
        event.putString("key", "fajr/early");
        event.putString("title", "Early");
        event.putString("body", "Test");
        event.putLong("before", at + 120000);
        alarm.putParcelableArrayListExtra("events", new java.util.ArrayList<>(java.util.List.of(event)));
        app.getSharedPreferences(AppSettings.STORE, 0).edit()
                .putBoolean(AppSettings.OTHER_NOTIFICATIONS_KEY, true).apply();
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication())
                .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        AlertScheduler.registerChannels(app);
        new AlertReceiver().onReceive(app, alarm);
        new AlertReceiver().onReceive(app, alarm);
        slots.remove(Long.toString(at));
        slots.add("new");
        schedule.edit().putStringSet("times", slots).apply();
        java.util.concurrent.Executor worker =
                org.robolectric.util.ReflectionHelpers.getStaticField(AlertReceiver.class, "DELIVERIES");
        var drained = new CountDownLatch(1);
        worker.execute(drained::countDown);
        assertTrue(drained.await(10, TimeUnit.SECONDS));
        assertEquals(slots, schedule.getStringSet("times", null));
        assertFalse(AlertDeliveryStore.claim(app, "fajr/early", at));
    }

    @Test public void simultaneousReceiversClaimAnEventOnlyOnce() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> { start.await(); return AlertDeliveryStore.claim(app, "same", now); });
            var second = pool.submit(() -> { start.await(); return AlertDeliveryStore.claim(app, "same", now); });
            start.countDown();
            assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertFalse(AlertDeliveryStore.claim(app, "same", now + 10));
            assertTrue(AlertDeliveryStore.claim(app, "snooze/same", now + 10));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test public void migrationSurvivesRepeatedImportAndUsesTheEightDayBoundary() {
        var old = app.getSharedPreferences(AlertDeliveryStore.LEGACY, 0);
        old.edit().putLong("recent's", now).putLong("expired", now - AlertDeliveryStore.RETENTION - 1)
                .putString("bad", "not a timestamp").apply();
        assertFalse(AlertDeliveryStore.claim(app, "recent's", now));
        assertTrue(old.getAll().isEmpty());
        assertTrue(AlertDeliveryStore.claim(app, "expired", now));
        old.edit().putLong("recent's", now).apply();
        assertFalse(AlertDeliveryStore.claim(app, "recent's", now + AlertDeliveryStore.RETENTION));
        assertTrue(AlertDeliveryStore.claim(app, "recent's", now + AlertDeliveryStore.RETENTION + 1));
        try (var db = app.openOrCreateDatabase(AlertDeliveryStore.DATABASE, 0, null);
             var rows = db.rawQuery("SELECT event_key FROM deliveries", null)) {
            assertEquals(1, rows.getCount());
            assertTrue(rows.moveToFirst());
            assertEquals("recent's", rows.getString(0));
        }
    }

    private Context unavailableDatabase() {
        return new ContextWrapper(app) {
            @Override public File getDatabasePath(String name) {
                throw new SQLiteCantOpenDatabaseException("Unavailable in test");
            }
        };
    }

    @Test public void successfulClaimSurvivesTemporaryDatabaseFailureAndRecoveryUntilExpiration() {
        var unavailable = unavailableDatabase();
        assertTrue(AlertDeliveryStore.claim(app, "fajr", now));
        assertFalse(AlertDeliveryStore.claim(unavailable, "fajr", now + 1));
        assertTrue(AlertDeliveryStore.claim(unavailable, "isha", now + 2));
        assertFalse(AlertDeliveryStore.claim(app, "fajr", now + 3));
        assertFalse(AlertDeliveryStore.claim(app, "isha", now + 3));
        assertFalse(AlertDeliveryStore.claim(unavailable, "fajr", now + AlertDeliveryStore.RETENTION));
        assertTrue(AlertDeliveryStore.claim(unavailable, "fajr", now + AlertDeliveryStore.RETENTION + 1));
        assertFalse(AlertDeliveryStore.claim(app, "fajr", now + AlertDeliveryStore.RETENTION + 2));
    }

    @Test public void failedOpenKeepsEarlierReceiptsAndImportsTemporaryOnesAfterRecovery() {
        var unavailable = unavailableDatabase();
        var old = app.getSharedPreferences(AlertDeliveryStore.LEGACY, 0);
        old.edit().putLong("old", now).apply();
        assertFalse(AlertDeliveryStore.claim(unavailable, "old", now));
        assertTrue(AlertDeliveryStore.claim(unavailable, "temporary", now));
        assertFalse(AlertDeliveryStore.claim(unavailable, "temporary", now));
        assertTrue(old.contains("old"));
        assertTrue(old.contains("temporary"));
        assertFalse(AlertDeliveryStore.claim(app, "temporary", now));
        assertFalse(AlertDeliveryStore.claim(app, "old", now));
        assertTrue(old.getAll().isEmpty());
    }
}
