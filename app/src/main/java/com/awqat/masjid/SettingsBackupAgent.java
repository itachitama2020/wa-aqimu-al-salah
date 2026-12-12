package com.awqat.masjid;

import android.app.backup.BackupAgentHelper;
import android.app.backup.FullBackupDataOutput;
import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Android receives one frozen archive, including widget options. Legacy restores remain supported. */
public final class SettingsBackupAgent extends BackupAgentHelper {
    static final String SNAPSHOT = "portable-settings-v1.json";
    static final String ARCHIVE = "portable-settings-v2.zip";
    private static final int MAX_BYTES = BackupArchive.DOCUMENT_LIMIT;
    private static final long WIDGET_AND_TRANSPORT_RESERVE = 128L * 1024;
    private boolean restored;

    @Override public void onFullBackup(FullBackupDataOutput output) throws IOException {
        File snapshot = stage(this, output.getQuota());
        try {
            // Traversing live widget stores would leak changes made after a manual save.
            fullBackupFile(snapshot, output);
        } finally {
            Files.deleteIfExists(snapshot.toPath());
        }
    }

    static File stage(Context context, long quotaBytes) throws IOException {
        File archive = new File(context.getFilesDir(), ARCHIVE);
        File snapshot = new File(context.getFilesDir(), SNAPSHOT);
        // Both paths are allowlisted, so remove leftovers even after an interrupted backup.
        Files.deleteIfExists(archive.toPath());
        Files.deleteIfExists(snapshot.toPath());
        long budget = quotaBytes < 0 ? SystemSnapshot.LIMIT
                : Math.min(SystemSnapshot.LIMIT, quotaBytes - WIDGET_AND_TRANSPORT_RESERVE);
        try {
            SystemSnapshot.stage(context, archive, budget);
            return archive;
        } catch (IOException failed) {
            Files.deleteIfExists(archive.toPath());
            throw failed;
        }
    }

    @Override public void onRestoreFile(ParcelFileDescriptor data, long size, File destination,
                                       int type, long mode, long mtime) throws IOException {
        File target = destination.getCanonicalFile();
        boolean audio = new File(getFilesDir(), ARCHIVE).getCanonicalFile().equals(target);
        if (!audio && !new File(getFilesDir(), SNAPSHOT).getCanonicalFile().equals(target)) {
            // The framework enforces the widget allowlist in both versions of the XML rules.
            super.onRestoreFile(data, size, destination, type, mode, mtime);
            return;
        }
        if (restored || type != TYPE_FILE || size <= 0 || size > (audio ? SystemSnapshot.LIMIT : MAX_BYTES)) {
            throw new IOException("Invalid or duplicate snapshot");
        }
        Files.deleteIfExists(target.toPath());
        try {
            super.onRestoreFile(data, size, destination, type, mode, mtime);
            if (target.length() != size) throw new IOException("Incomplete settings snapshot");
            if (audio) restoreArchive(this, target);
            else {
                restore(this, Files.readAllBytes(target.toPath()));
                SystemSnapshot.save(this);
            }
            restored = true;
        } finally {
            Files.deleteIfExists(target.toPath());
        }
    }

    static void restoreArchive(Context context, File archive) throws IOException {
        SystemSnapshot.acceptRestore(context, archive);
    }

    @Override public void onRestoreFinished() {
        super.onRestoreFinished();
        if (!restored) return;
        try {
            AlertScheduler.reschedule(this);
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.w("SettingsBackupAgent", "Scheduling deferred until the app opens");
        }
    }

    static byte[] encode(Context context) throws IOException {
        try {
            JSONObject settings = BackupData.captureSettingsOnly(context).encode();
            byte[] result = new JSONObject().put("format", 1).put("settings", settings)
                    .toString().getBytes(StandardCharsets.UTF_8);
            if (result.length > MAX_BYTES) throw new IOException("Oversized settings snapshot");
            return result;
        } catch (JSONException invalid) {
            throw new IOException("Invalid settings", invalid);
        }
    }

    static void restore(Context context, byte[] bytes) throws IOException {
        if (bytes.length > MAX_BYTES) throw new IOException("Oversized settings snapshot");
        try {
            JSONObject snapshot = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            if (!Integer.valueOf(1).equals(snapshot.get("format"))) throw new IOException("Unknown snapshot");
            BackupData data = BackupData.decode(snapshot.getJSONObject("settings"));
            data.removeDeviceAudio();
            data.restore(context);
        } catch (JSONException invalid) {
            throw new IOException("Invalid settings snapshot", invalid);
        }
    }
}
