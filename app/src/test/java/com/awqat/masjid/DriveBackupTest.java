package com.awqat.masjid;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class DriveBackupTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void systemBackupPreparesOfflineAfterChangesWithoutAnActivity() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        var clock = new AtomicLong(10_000);
        var backups = new DriveBackups(app, Runnable::run, null, DriveAppData::new, clock::get);
        var scheduler = app.getSystemService(JobScheduler.class);
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putString("city", "Baghdad").commit();
        idle();
        JobInfo first = scheduler.getPendingJob(DriveBackupJobService.JOB_ID);
        assertNotNull(first);
        assertTrue(first.isPersisted());
        assertEquals(JobInfo.NETWORK_TYPE_NONE, first.getNetworkType());
        assertEquals(DriveBackupJobService.INTERVAL_MS, first.getMinLatencyMillis());
        clock.addAndGet(DriveBackupJobService.INTERVAL_MS - 1);
        prefs.edit().putString("city", "Basra").commit();
        idle();
        assertFalse(backups.startAutomaticSave(() -> {}));
        assertFalse(SystemSnapshot.available(app));
        // The service may be the only component running after Android restarts the process.
        var restarted = new DriveBackups(app, Runnable::run, null, DriveAppData::new, clock::get);
        clock.incrementAndGet();
        AtomicInteger completions = new AtomicInteger();
        assertTrue(restarted.startAutomaticSave(completions::incrementAndGet));
        assertFalse(restarted.startAutomaticSave(completions::incrementAndGet));
        idle();
        assertEquals(1, completions.get());
        assertFalse(restarted.dirty());
        assertEquals("Basra", SystemSnapshot.read(app).data.values.get(AppSettings.STORE).get("city"));
        assertNull(scheduler.getPendingJob(DriveBackupJobService.JOB_ID));
        clock.addAndGet(DriveBackupJobService.INTERVAL_MS);
        assertFalse(restarted.startAutomaticSave(completions::incrementAndGet));
    }

    @Test public void manualModeCancelsPendingOfflineWorkAndKeepsTheFrozenSnapshot() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        var clock = new AtomicLong(10_000);
        var backups = new DriveBackups(app, Runnable::run, null, DriveAppData::new, clock::get);
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        var scheduler = app.getSystemService(JobScheduler.class);
        prefs.edit().putString("city", "Baghdad").commit();
        idle();
        backups.saveSnapshot();
        idle();
        assertNull(scheduler.getPendingJob(DriveBackupJobService.JOB_ID));
        prefs.edit().putString("city", "Basra").commit();
        idle();
        assertNotNull(scheduler.getPendingJob(DriveBackupJobService.JOB_ID));
        backups.setAutomatic(false);
        assertNull(scheduler.getPendingJob(DriveBackupJobService.JOB_ID));
        clock.addAndGet(DriveBackupJobService.INTERVAL_MS);
        assertFalse(backups.startAutomaticSave(() -> {}));
        assertEquals("Baghdad", SystemSnapshot.read(app).data.values.get(AppSettings.STORE).get("city"));
        backups.setAutomatic(true);
        assertTrue(backups.startAutomaticSave(() -> {}));
        idle();
        assertEquals("Basra", SystemSnapshot.read(app).data.values.get(AppSettings.STORE).get("city"));
    }

    @Test public void roundTripPreservesSettingsAndRemindersWithoutLocalRecordings() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        var history = context.getSharedPreferences(BackupData.COMPANION, Context.MODE_PRIVATE);
        var reader = context.getSharedPreferences(BackupData.READER, Context.MODE_PRIVATE);
        File directory = new File(context.getFilesDir(), "prayer_voices");
        Files.createDirectories(directory.toPath());
        File sound = new File(directory, "test-source.ogg");
        byte[] bytes = {79, 103, 103, 83, 7};
        Files.write(sound.toPath(), bytes);
        String localUri = Uri.fromFile(sound).toString();
        var settings = new AppSettings(context);
        settings.latitude = 33.123456789;
        settings.use24Hour = true;
        settings.adhanUri = localUri;
        settings.voices.put(localUri, "My recording");
        settings.reminders.add(new AppSettings.Reminder("r1", "My reminder", 2027, 10, 5, 13, 15,
                AppSettings.Repeat.YEARLY, null, true));
        settings.reminderVisibility.setHidden("r1", true);
        settings.reminderVisibility.setHidden(ReminderVisibility.Preset.DAILY, true);
        settings.save();
        history.edit().putInt("prayers_2026-12-06", 7).putInt("freeDhikr", 42).commit();
        reader.edit().putInt("font", 30).putBoolean("meanings", true).commit();
        context.getSharedPreferences("prayer_quiet_state", Context.MODE_PRIVATE).edit().putString("ruleId", "device-only").commit();
        File archive = temp.newFile("backup.zip");
        BackupArchive.Header written = BackupArchive.write(context, archive);

        preferences.edit().clear().commit();
        history.edit().clear().commit();
        reader.edit().clear().commit();
        Files.delete(sound.toPath());
        BackupArchive.Restored read = BackupArchive.read(context, archive);
        assertEquals(written.revision, read.header.revision);
        read.data.restore(context);

        var restored = new AppSettings(context);
        assertEquals(settings.latitude, restored.latitude, 0);
        assertTrue(restored.use24Hour);
        assertEquals("My reminder", restored.reminders.get(0).title);
        assertTrue(restored.reminderVisibility.isHidden("r1"));
        assertTrue(restored.reminderVisibility.isHidden(ReminderVisibility.Preset.DAILY));
        assertTrue(restored.voices.isEmpty());
        assertFalse(localUri.equals(restored.adhanUri));
        try (var zip = new java.util.zip.ZipFile(archive)) { assertEquals(1, zip.size()); }
        assertEquals(7, history.getInt("prayers_2026-12-06", 0));
        assertEquals(42, history.getInt("freeDhikr", 0));
        assertEquals(30, reader.getInt("font", 0));
        assertTrue(reader.getBoolean("meanings", false));
        assertFalse(read.data.values.containsKey("prayer_quiet_state"));
    }

    @Test public void truncatedBackupCannotReplaceUserData() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var settings = new AppSettings(context);
        settings.city = "مدينة الاختبار";
        settings.save();
        File archive = temp.newFile("broken.zip");
        BackupArchive.write(context, archive);
        byte[] bytes = Files.readAllBytes(archive.toPath());
        Files.write(archive.toPath(), Arrays.copyOf(bytes, bytes.length - 19));
        assertThrows(IOException.class, () -> BackupArchive.read(context, archive));
        assertEquals("مدينة الاختبار", new AppSettings(context).city);
    }

    @Test public void retiringFullHijaziAdhanPreservesTheExcerptInSettingsAndBackups() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        new AppSettings(context).save();
        String retired = CueSounds.RETIRED_HIJAZI_ADHAN;
        String excerpt = "builtin:hayya_hijazi";
        var prefs = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putBoolean("customPrayerSettings", true)
                .putString("adhanUri", retired).putString("profile_FAJR_tone", "ADHAN")
                .putString("profile_FAJR_recording", retired).putString("profile_FAJR_earlySound", excerpt)
                .putString("profile_FAJR_iqamaSound", retired)
                .putString("voiceLibrary", new org.json.JSONObject().put(retired, "old").toString()).commit();

        var current = new AppSettings(context);
        assertEquals("", current.adhanUri);
        assertEquals("", current.adhanUriFor(PrayerEngine.Prayer.FAJR));
        assertEquals(excerpt, current.earlySoundFor(PrayerEngine.Prayer.FAJR));
        assertFalse(current.voices.containsKey(retired));

        BackupData backup = BackupData.decode(BackupData.capture(context).encode());
        backup.remapAudio(path -> { throw new IOException("Unexpected lookup for " + path); });
        var restored = backup.values.get(AppSettings.STORE);
        assertEquals("", restored.get("adhanUri"));
        assertEquals("", restored.get("profile_FAJR_recording"));
        assertEquals("", restored.get("profile_FAJR_iqamaSound"));
        assertEquals(excerpt, restored.get("profile_FAJR_earlySound"));
        assertEquals("{}", restored.get("voiceLibrary"));
    }

    @Test public void automaticIsDefaultAndManualCanBeSelectedWithoutLinking() {
        RuntimeEnvironment.getApplication().getSharedPreferences("drive_backup", Context.MODE_PRIVATE)
                .edit().clear().apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            click(activity.findViewById(android.R.id.content), activity.getString(R.string.backup_settings));
            DriveBackups backups = DriveBackups.get(activity);
            assertTrue(backups.automatic());
            assertFalse(backups.linked());
            click(activity.findViewById(android.R.id.content), activity.getString(R.string.backup_manual));
            assertFalse(backups.automatic());
            controller.recreate();
            activity = controller.get();
            assertFalse(DriveBackups.get(activity).automatic());
            assertNotNull(find(activity.findViewById(android.R.id.content), activity.getString(R.string.settings_save)));
        }
    }

    @Test public void localRestoreRequiresConfirmationAcrossRotationAndCanBeCancelled() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit().clear()
                .putBoolean("automatic", false).commit();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putString("city", "Saved city").commit();
        long savedAt = SystemSnapshot.save(app);
        prefs.edit().putString("city", "Current city").commit();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            View root = activity.findViewById(android.R.id.content);
            click(root, activity.getString(R.string.backup_settings));
            var savedDate = java.time.Instant.ofEpochMilli(savedAt).atZone(activity.settings.zone());
            String displayed = activity.getString(R.string.backup_snapshot_last,
                    DisplayFormat.gregorianLabel(savedDate.toLocalDate(), activity.settings) + " · " + activity.time(savedDate));
            assertNotNull(find(root, displayed));
            click(root, activity.getString(R.string.backup_restore));
            assertNotNull(find(root, activity.getString(R.string.backup_snapshot_restore_prompt)));
            assertFalse(find(root, activity.getString(R.string.settings_save)).isEnabled());
            assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
            controller.recreate();
            activity = controller.get();
            root = activity.findViewById(android.R.id.content);
            assertNotNull(find(root, activity.getString(R.string.backup_snapshot_restore_yes)));
            click(root, activity.getString(R.string.backup_snapshot_restore_cancel));
            assertNull(find(root, activity.getString(R.string.backup_snapshot_restore_prompt)));
            assertNotNull(find(root, displayed));
            assertTrue(find(root, activity.getString(R.string.settings_save)).isEnabled());
            assertEquals("Current city", prefs.getString("city", ""));
        }
    }

    @Test public void legacyDriveDestinationIsReusedWithoutPromptingForAPath() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var file = temp.newFile("drive-document.zip");
        var uri = Uri.parse("content://com.google.android.apps.docs.storage/document/backup");
        new TestDocument(context, uri, file);
        seedLegacyDriveDestination(context, uri);
        var backups = new DriveBackups(context, Runnable::run, null, DriveAppData::new, android.os.SystemClock::elapsedRealtime);
        backups.setAutomatic(false);
        assertTrue(backups.documentDriveLinked());
        assertTrue(backups.dirty());
        assertEquals(0L, file.length());
        assertEquals(0L, backups.lastSaved());

        var settings = new AppSettings(context);
        settings.city = "Saved to the selected Google Drive file";
        settings.save();
        backups.saveManually(null);
        idle();
        assertEquals("Saved to the selected Google Drive file", savedCity(context, file));
        assertFalse(backups.dirty());
        assertEquals(R.string.backup_saved, backups.message());
        assertTrue(backups.lastSaved() > 0L);

        long savedAt = backups.lastSaved();
        byte[] saved = Files.readAllBytes(file.toPath());
        backups.setAutomatic(true);
        backups.saveManually(null);
        idle();
        assertEquals(R.string.backup_already_current, backups.message());
        assertEquals(savedAt, backups.lastSaved());
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));
    }

    @Test public void localButtonsDoNotRequestGoogleOrDocumentPickerWhenOldConsentWasPending() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit().clear()
                .putBoolean("cloudAccessNeeded", true).apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            View root = activity.findViewById(android.R.id.content);
            click(root, activity.getString(R.string.backup_settings));
            assertNull(find(root, activity.getString(R.string.backup_drive_permission_pending)));
            click(root, activity.getString(R.string.backup_restore));
            assertNull(find(root, activity.getString(R.string.backup_snapshot_restore_prompt)));
            click(root, activity.getString(R.string.settings_save));
            for (int i = 0; i < 200 && DriveBackups.get(app).busy(); i++) {
                Thread.sleep(10);
                idle();
            }
            assertTrue(SystemSnapshot.lastSaved(app) > 0);
            assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        }
    }

    @Test public void firstWriteThroughDriveDoesNotOverwriteAFileChangedAfterLinking() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var file = temp.newFile("drive-destination.zip");
        var uri = Uri.parse("content://com.google.android.apps.docs.storage/document/reserved");
        new TestDocument(context, uri, file);
        seedLegacyDriveDestination(context, uri);
        var backups = new DriveBackups(context, Runnable::run);
        backups.setAutomatic(false);
        BackupArchive.write(context, file);
        byte[] original = Files.readAllBytes(file.toPath());
        backups.saveManually(null);
        idle();
        assertEquals(R.string.backup_changed_elsewhere, backups.message());
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
        assertTrue(backups.dirty());
    }

    @Test public void linkedFileReceivesAutomaticChangesAndManualModeWaitsForSaveNow() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var file = temp.newFile("drive-backup.zip");
        var uri = Uri.parse("content://backup-test/document/test");
        var provider = new TestDocument(context, uri, file);
        var backups = new DriveBackups(context, Runnable::run, null, DriveAppData::new, android.os.SystemClock::elapsedRealtime);
        var settings = new AppSettings(context);
        settings.city = "Initial city";
        settings.save();
        backups.createAndSave(uri);
        idle();
        assertTrue("Expected an accepted write, got status " + backups.message(), backups.linked());
        assertTrue(backups.lastSaved() > 0);
        assertEquals("Initial city", savedCity(context, file));

        settings.city = "Updated automatically";
        settings.save();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(15));
        assertTrue(backups.startAutomaticSave(() -> {}));
        idle();
        assertEquals("Updated automatically", savedCity(context, file));

        backups.setAutomatic(false);
        settings.city = "Manual change";
        settings.save();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertFalse(backups.startAutomaticSave(() -> {}));
        assertEquals("Updated automatically", savedCity(context, file));
        backups.saveNow();
        idle();
        assertEquals("Manual change", savedCity(context, file));

        long lastSave = backups.lastSaved();
        provider.rejectWrites = true;
        settings.city = "Pending change";
        settings.save();
        backups.saveNow();
        idle();
        assertEquals(R.string.backup_write_failed, backups.message());
        assertEquals(lastSave, backups.lastSaved());
        assertTrue(backups.dirty());
        assertEquals("Manual change", savedCity(context, file));
    }

    @Test public void inspectsAnExistingBackupWithoutWritingUntilTheUserRestores() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var file = temp.newFile("previous-device.zip");
        var settings = new AppSettings(context);
        settings.city = "Other device";
        settings.save();
        BackupArchive.write(context, file);
        byte[] original = Files.readAllBytes(file.toPath());
        settings.city = "This device";
        settings.save();
        var backups = new DriveBackups(context, Runnable::run);
        var uri = Uri.parse("content://backup-test/document/test");
        new TestDocument(context, uri, file);

        backups.inspect(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        idle();
        assertNotNull(backups.candidate());
        assertFalse(backups.linked());
        assertEquals("This device", new AppSettings(context).city);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));

        backups.restore();
        idle();
        assertEquals(R.string.backup_restored, backups.message());
        assertEquals("Other device", new AppSettings(context).city);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
    }

    private static void seedLegacyDriveDestination(Context context, Uri uri) {
        context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit()
                .putString("document", uri.toString()).putBoolean("driveDocumentSelected", true)
                .putBoolean("driveDocumentEmpty", true).putBoolean("dirty", true).apply();
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static Object savedCity(Context context, File file) throws IOException {
        return BackupArchive.read(context, file).data.values.get(AppSettings.STORE).get("city");
    }

    private static final class TestDocument {
        boolean rejectWrites;

        TestDocument(Context context, Uri uri, File document) {
            var resolver = Shadows.shadowOf(context.getContentResolver());
            resolver.registerInputStreamSupplier(uri, () -> {
                try { return Files.newInputStream(document.toPath()); }
                catch (IOException unavailable) { throw new UncheckedIOException(unavailable); }
            });
            resolver.registerOutputStreamSupplier(uri, () -> {
                if (rejectWrites) throw new SecurityException("test write rejection");
                try { return Files.newOutputStream(document.toPath()); }
                catch (IOException unavailable) { throw new UncheckedIOException(unavailable); }
            });
        }
    }

    private static void click(View root, String text) {
        View view = find(root, text);
        while (view != null && !view.isClickable()) view = view.getParent() instanceof View ? (View) view.getParent() : null;
        assertTrue(view != null && view.performClick());
    }

    private static View find(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), text);
                if (result != null) return result;
            }
        }
        return null;
    }
}
