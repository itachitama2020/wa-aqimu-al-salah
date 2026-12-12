package com.awqat.masjid;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.zip.ZipFile;

/** One local recovery point. Its timestamp records capture, never a claim of remote upload. */
final class SystemSnapshot {
    // Up to 15 MiB audio, 9 MiB settings and 512 KiB for ZIP entries.
    // The agent also checks the actual transport quota before handing off the file.
    static final long LIMIT = AudioQuota.LIMIT + BackupArchive.DOCUMENT_LIMIT + 512L * 1024;

    private SystemSnapshot() {}

    private static File current(Context context) {
        return new File(context.getNoBackupFilesDir(), SettingsBackupAgent.ARCHIVE);
    }

    static boolean available(Context context) {
        File file = current(context);
        long length = file.length();
        return length > 0 && length <= LIMIT && file.isFile();
    }

    // The timestamp is set from the manifest before publication, so UI reads need only stat().
    static long lastSaved(Context context) {
        return available(context) ? current(context).lastModified() : 0;
    }

    static long save(Context context) throws IOException {
        return save(context, LIMIT);
    }

    private static synchronized long save(Context context, long budget) throws IOException {
        File temp = File.createTempFile("settings-", ".tmp", context.getNoBackupFilesDir());
        try {
            BackupArchive.Header header = BackupArchive.writeWithAudio(context, temp, budget);
            publish(context, temp, header.savedAt);
            return header.savedAt;
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    private static void publish(Context context, File file, long savedAt) throws IOException {
        if (file.length() <= 0 || file.length() > LIMIT) throw new IOException("Invalid snapshot size");
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.size() == 0) throw new IOException("Empty snapshot");
        }
        Files.setLastModifiedTime(file.toPath(), FileTime.fromMillis(savedAt));
        Files.move(file.toPath(), current(context).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static synchronized void stage(Context context, File destination, long budget) throws IOException {
        if (budget <= 0) throw new IOException("No backup quota");
        if (context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).getBoolean("automatic", true)) {
            save(context, Math.min(budget, LIMIT));
        }
        // An empty delivery can replace a valid remote data set. Fail the pass instead.
        File source = current(context);
        if (!available(context) || source.length() > budget) throw new IOException("No eligible saved snapshot");
        try (ZipFile zip = new ZipFile(source)) {
            if (zip.size() == 0) throw new IOException("Invalid saved snapshot");
        }
        Files.copy(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    static synchronized BackupArchive.Restored read(Context context) throws IOException {
        if (!available(context)) throw new IOException("Snapshot unavailable");
        return BackupArchive.read(context, current(context));
    }

    static void restore(Context context) throws IOException {
        apply(context, read(context));
    }

    static synchronized void acceptRestore(Context context, File incoming) throws IOException {
        if (incoming.length() > LIMIT) throw new IOException("Oversized archive");
        if (current(context).getCanonicalFile().equals(incoming.getCanonicalFile())) {
            restore(context);
            return;
        }
        // The caller owns incoming. Validate and apply precisely the copy that will be retained.
        File temp = File.createTempFile("restoring-", ".tmp", context.getNoBackupFilesDir());
        try {
            Files.copy(incoming.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            BackupArchive.Restored snapshot = BackupArchive.read(context, temp);
            apply(context, snapshot);
            publish(context, temp, snapshot.header.savedAt);
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    private static void apply(Context context, BackupArchive.Restored snapshot) throws IOException {
        try {
            snapshot.data.restore(context);
        } catch (IOException | RuntimeException failed) {
            BackupArchive.discard(snapshot.folder);
            throw failed;
        }
    }
}
