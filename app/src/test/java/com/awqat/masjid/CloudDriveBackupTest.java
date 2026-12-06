package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.function.Consumer;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class CloudDriveBackupTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private Context context;
    private DriveBackups backups;
    private FakeDrive drive;
    private boolean authorized;

    @Before public void prepare() throws Exception {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit().clear().apply();
        drive = new FakeDrive(temp.newFile("remote.zip"));
        authorized = true;
        backups = new DriveBackups(context, Runnable::run, new DriveAuthorization() {
            @Override public void request(Consumer<Result> callback) {
                callback.accept(authorized ? new Result("local-test", null) : null);
            }
            @Override public Result resolve(Intent data) {
                return authorized ? new Result("local-test", null) : null;
            }
        }, token -> drive);
    }

    @Test public void automaticCreatesOneFileAndManualWaitsForExplicitSave() throws Exception {
        city("First");
        action(DriveBackups.CloudAction.LINK);
        assertTrue(backups.cloudLinked());
        assertNull(drive.record);
        passDebounce();
        assertEquals("First", storedCity());
        String id = drive.record.id;
        city("Automatic update");
        passDebounce();
        assertEquals(id, drive.record.id);
        assertEquals(1, drive.creates);
        assertEquals("Automatic update", storedCity());

        backups.setAutomatic(false);
        city("Manual update");
        passDebounce();
        assertTrue(backups.dirty());
        assertEquals("Automatic update", storedCity());
        action(DriveBackups.CloudAction.SAVE);
        assertEquals(id, drive.record.id);
        assertEquals("Manual update", storedCity());
        assertFalse(backups.dirty());
    }

    @Test public void firstLinkDiscoversExistingDataBeforeAnyWriteAndRestoreUsesSameFile() throws Exception {
        city("Saved on another phone");
        BackupArchive.Header original = BackupArchive.write(context, drive.archive);
        drive.record = drive.metadata("existing", original);
        city("Local settings");

        action(DriveBackups.CloudAction.LINK);
        assertNotNull(backups.candidate());
        passDebounce();
        assertEquals(0, drive.writes);
        backups.cancelRestore();
        passDebounce();
        assertEquals(0, drive.writes);
        assertEquals("Local settings", new AppSettings(context).city);

        action(DriveBackups.CloudAction.LOOK_UP);
        action(DriveBackups.CloudAction.RESTORE);
        assertEquals("Saved on another phone", new AppSettings(context).city);
        assertFalse(backups.dirty());
        city("Next save");
        passDebounce();
        assertEquals("existing", drive.record.id);
        assertEquals("Next save", storedCity());
    }

    @Test public void switchingTheAuthorizedAccountDoesNotUploadOrReplaceLocalData() throws Exception {
        city("Current settings");
        action(DriveBackups.CloudAction.LINK);
        passDebounce();
        long lastSaved = backups.lastSaved();
        drive.account = "different";
        city("Pending change");
        passDebounce();
        assertTrue(backups.accessNeeded());
        assertEquals(R.string.backup_account_mismatch, backups.message());
        assertEquals(lastSaved, backups.lastSaved());
        assertEquals("Current settings", storedCity());
        assertEquals("Pending change", new AppSettings(context).city);
    }

    @Test public void leavingDuringRestoreKeepsTheCurrentData() throws Exception {
        city("Cloud settings");
        drive.record = drive.metadata("existing", BackupArchive.write(context, drive.archive));
        city("Local settings");
        action(DriveBackups.CloudAction.LINK);
        assertNotNull(backups.candidate());

        drive.afterDownload = backups::cancelRestore;
        action(DriveBackups.CloudAction.RESTORE);
        assertFalse(backups.busy());
        assertNull(backups.candidate());
        assertEquals(0, backups.restoreCount());
        assertEquals("Local settings", new AppSettings(context).city);
        passDebounce();
        assertEquals(0, drive.writes);
    }

    private void city(String name) {
        AppSettings settings = new AppSettings(context);
        settings.city = name;
        settings.save();
    }

    private String storedCity() throws IOException {
        return (String) BackupArchive.read(context, drive.archive).data.values.get(AppSettings.STORE).get("city");
    }

    private void action(DriveBackups.CloudAction action) {
        backups.cloud(action, null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static void passDebounce() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
    }

    private static final class FakeDrive implements DriveCloudStorage {
        final File archive;
        DriveAppData.Record record;
        String account = "initial";
        int creates;
        int writes;
        Runnable afterDownload = () -> {};

        FakeDrive(File archive) { this.archive = archive; }

        DriveAppData.Record metadata(String id, BackupArchive.Header header) {
            return new DriveAppData.Record(id, header.revision, header.savedAt, archive.length(), Integer.toString(writes + 1));
        }

        @Override public String accountId() { return account; }
        @Override public DriveAppData.Record find() { return record; }
        @Override public DriveAppData.Record get(String id) {
            return record != null && record.id.equals(id) ? record : null;
        }
        @Override public String newId() { return "remote-id"; }
        @Override public void download(DriveAppData.Record expected, File destination) throws IOException {
            Files.copy(archive.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            afterDownload.run();
        }
        @Override public DriveAppData.Record create(String id, File file, BackupArchive.Header header) throws IOException {
            creates++;
            return replace(id, file, header);
        }
        @Override public DriveAppData.Record write(DriveAppData.Record existing, File file,
                                                   BackupArchive.Header header) throws IOException {
            return replace(existing.id, file, header);
        }
        private DriveAppData.Record replace(String id, File file, BackupArchive.Header header) throws IOException {
            writes++;
            Files.copy(file.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return record = metadata(id, header);
        }
    }
}
