package com.awqat.masjid;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class DriveBackupTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void roundTripPreservesSettingsHistoryAndRemapsLocalRecordings() throws Exception {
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
        assertEquals("My recording", restored.voices.get(restored.adhanUri));
        assertFalse(localUri.equals(restored.adhanUri));
        assertArrayEquals(bytes, Files.readAllBytes(new File(Uri.parse(restored.adhanUri).getPath()).toPath()));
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

    @Test public void linkingAFileThroughDrivePersistsOnlyTheGrantedDestinationAndWaitsForManualSave() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var file = temp.newFile("drive-document.zip");
        var uri = Uri.parse("content://com.google.android.apps.docs.storage/document/backup");
        var local = Uri.parse("content://com.android.providers.downloads.documents/document/12");
        new TestDocument(context, uri, file);
        var backups = new DriveBackups(context, Runnable::run, null, DriveAppData::new, android.os.SystemClock::elapsedRealtime);
        backups.setAutomatic(false);
        backups.linkDriveDocument(local, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        assertFalse(backups.linked());
        backups.linkDriveDocument(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        assertEquals(R.string.backup_document_permission, backups.message());
        assertFalse(backups.linked());
        backups.linkDriveDocument(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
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

    @Test public void backupPageOffersTheOfficialDocumentPickerAndShowsIncompleteConsent() {
        var app = RuntimeEnvironment.getApplication();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            View root = activity.findViewById(android.R.id.content);
            click(root, activity.getString(R.string.backup_settings));
            root = activity.findViewById(android.R.id.content);
            click(root, activity.getString(R.string.backup_link_document));
            var picker = Shadows.shadowOf(activity).getNextStartedActivityForResult();
            assertEquals(BackupPage.LINK_DRIVE_DOCUMENT, picker.requestCode);
            assertTrue(picker.requestCode != SchedulePages.PICK_REMINDER_SOUND);
            assertTrue(picker.requestCode != PresetReminderPages.SOUND_REQUEST);
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.getAction());
            assertEquals(BackupArchive.FILE_TYPE, picker.intent.getType());
            assertTrue((picker.intent.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0);
            activity.onActivityResult(picker.requestCode, android.app.Activity.RESULT_CANCELED, null);
            DriveBackups.get(app).incompleteConsent();
            assertNotNull(find(root, activity.getString(R.string.backup_consent_incomplete)));
            assertNotNull(find(root, activity.getString(R.string.backup_never)));
        }
    }

    @Test public void explicitSaveThroughDriveWritesOnFileSelectionEvenInManualMode() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var file = temp.newFile("drive-save-now.zip");
        var uri = Uri.parse("content://com.google.android.apps.docs.storage/document/save-now");
        new TestDocument(context, uri, file);
        var backups = new DriveBackups(context, Runnable::run, null, DriveAppData::new, android.os.SystemClock::elapsedRealtime);
        backups.setAutomatic(false);
        var settings = new AppSettings(context);
        settings.city = "Saved on document selection";
        settings.save();

        backups.linkDriveDocument(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION, true);
        idle();

        assertTrue(backups.documentDriveLinked());
        assertEquals(R.string.backup_saved, backups.message());
        assertEquals("Saved on document selection", savedCity(context, file));
        assertFalse(backups.automatic());
        assertFalse(backups.dirty());
    }

    @Test public void saveOffersARetryableSystemPickerWhenGooglePermissionIsPending() {
        var app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit().clear()
                .putBoolean("cloudAccessNeeded", true).apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            click(activity.findViewById(android.R.id.content), activity.getString(R.string.backup_settings));
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(find(root, activity.getString(R.string.backup_drive_permission_pending)));
            click(root, activity.getString(R.string.settings_save));
            var shadow = Shadows.shadowOf(activity);
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, shadow.getNextStartedActivityForResult().intent.getAction());
            assertFalse(find(root, activity.getString(R.string.settings_save)).isEnabled());
            controller.recreate();
            activity = controller.get();
            shadow = Shadows.shadowOf(activity);
            root = activity.findViewById(android.R.id.content);
            assertFalse(find(root, activity.getString(R.string.settings_save)).isEnabled());
            activity.onActivityResult(BackupPage.LINK_DRIVE_DOCUMENT, android.app.Activity.RESULT_CANCELED, null);
            assertTrue(find(root, activity.getString(R.string.settings_save)).isEnabled());
            assertNull(shadow.getNextStartedActivityForResult());
            click(root, activity.getString(R.string.backup_restore));
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, shadow.getNextStartedActivityForResult().intent.getAction());
        }
    }

    @Test public void firstWriteThroughDriveDoesNotOverwriteAFileChangedAfterLinking() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var file = temp.newFile("drive-destination.zip");
        var uri = Uri.parse("content://com.google.android.apps.docs.storage/document/reserved");
        new TestDocument(context, uri, file);
        var backups = new DriveBackups(context, Runnable::run);
        backups.setAutomatic(false);
        backups.linkDriveDocument(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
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
