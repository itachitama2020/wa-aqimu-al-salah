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

/** Android Auto Backup receives a portable snapshot and the three widget stores only. */
public final class SettingsBackupAgent extends BackupAgentHelper {
    static final String SNAPSHOT = "portable-settings-v1.json";
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private boolean restored;

    @Override public void onFullBackup(FullBackupDataOutput output) throws IOException {
        File snapshot = new File(getFilesDir(), SNAPSHOT);
        try {
            Files.write(snapshot.toPath(), encode(this));
            super.onFullBackup(output);
        } finally {
            Files.deleteIfExists(snapshot.toPath());
        }
    }

    @Override public void onRestoreFile(ParcelFileDescriptor data, long size, File destination,
                                       int type, long mode, long mtime) throws IOException {
        File snapshot = new File(getFilesDir(), SNAPSHOT);
        if (!snapshot.getCanonicalFile().equals(destination.getCanonicalFile())) {
            // The framework enforces the widget allowlist in both versions of the XML rules.
            super.onRestoreFile(data, size, destination, type, mode, mtime);
            return;
        }
        if (type != TYPE_FILE || size <= 0 || size > MAX_BYTES) throw new IOException("Invalid snapshot");
        Files.deleteIfExists(snapshot.toPath());
        try {
            super.onRestoreFile(data, size, destination, type, mode, mtime);
            if (snapshot.length() != size) throw new IOException("Incomplete settings snapshot");
            restore(this, Files.readAllBytes(snapshot.toPath()));
            restored = true;
        } finally {
            Files.deleteIfExists(snapshot.toPath());
        }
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
