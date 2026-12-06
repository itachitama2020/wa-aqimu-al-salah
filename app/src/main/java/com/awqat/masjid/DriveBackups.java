package com.awqat.masjid;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Tracks saves to one document granted by Android's file picker. This is backup, not live sync. */
final class DriveBackups {
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final long DEBOUNCE_MS = 1_500;
    private static final long RETRY_MS = 60_000;
    private static DriveBackups instance;

    private final Context app;
    private final ContentResolver files;
    private final SharedPreferences state;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor worker;
    private final List<Runnable> observers = new ArrayList<>();
    private final Runnable autoSave = this::runAutoSave;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (preferences, key) -> changed();
    private boolean busy;
    private boolean applyingRestore;
    private boolean retried;
    private boolean discardInspection;
    private long generation;
    private int restoreCount;
    private int message;
    private Candidate candidate;

    static synchronized DriveBackups get(Context context) {
        if (instance == null) instance = new DriveBackups(context.getApplicationContext(),
                Executors.newSingleThreadExecutor());
        return instance;
    }

    DriveBackups(Context app, Executor worker) {
        this.app = app;
        this.worker = worker;
        files = app.getContentResolver();
        state = app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE);
        for (String name : BackupData.STORES) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(changes);
        }
    }

    boolean automatic() { return state.getBoolean("automatic", true); }
    boolean linked() { return !state.getString("document", "").isEmpty(); }
    boolean busy() { return busy; }
    long lastSaved() { return state.getLong("lastSaved", 0L); }
    int restoreCount() { return restoreCount; }
    int message() { return message == 0 && conflict() ? R.string.backup_changed_elsewhere : message; }
    Candidate candidate() { return candidate; }
    boolean dirty() { return state.getBoolean("dirty", false); }
    private boolean conflict() { return state.getBoolean("conflict", false); }

    void observe(Runnable observer) { observers.add(observer); }
    void removeObserver(Runnable observer) { observers.remove(observer); }

    void resume() {
        if (automatic() && linked() && dirty() && !conflict()) schedule(DEBOUNCE_MS);
    }

    private void runAutoSave() {
        if (automatic() && dirty() && !busy() && candidate == null && !conflict() && linked()) saveNow();
    }

    void setAutomatic(boolean automatic) {
        state.edit().putBoolean("automatic", automatic).apply();
        main.removeCallbacks(autoSave);
        if (automatic) resume();
        notifyObservers();
    }

    private void changed() {
        if (applyingRestore) return;
        generation++;
        retried = false;
        if (message == R.string.backup_saved) message = 0;
        if (!dirty()) state.edit().putBoolean("dirty", true).apply();
        if (automatic()) schedule(DEBOUNCE_MS);
    }

    private void schedule(long delay) {
        main.removeCallbacks(autoSave);
        main.postDelayed(autoSave, delay);
    }

    void saveNow() {
        if (busy || !linked() || candidate != null) return;
        startSave(Uri.parse(state.getString("document", "")), false,
                state.getString("revision", ""), state.getString("pending", ""));
    }

    void createAndSave(Uri uri) {
        if (busy || candidate != null || !validDocument(uri)) return;
        startSave(uri, true, "", "");
    }

    private void startSave(Uri uri, boolean newFile, String previousRevision, String priorAttempt) {
        long expectedGeneration = generation;
        begin();
        worker.execute(() -> {
            BackupArchive.Header saved = null;
            int result = R.string.backup_write_failed;
            File staged = null;
            try {
                staged = File.createTempFile("backup-write-", ".zip", app.getCacheDir());
                BackupArchive.Header header = BackupArchive.write(app, staged);
                if (newFile) {
                    files.takePersistableUriPermission(uri, READ | WRITE);
                } else {
                    BackupArchive.Header remote = readHeader(uri);
                    if (!remote.revision.equals(previousRevision) && !remote.revision.equals(priorAttempt)) {
                        result = R.string.backup_changed_elsewhere;
                    }
                }

                if (result != R.string.backup_changed_elsewhere) {
                    if (!newFile && !state.edit().putString("pending", header.revision).commit()) {
                        throw new IOException("Could not record a pending backup write");
                    }
                    try (InputStream input = Files.newInputStream(staged.toPath());
                         OutputStream output = files.openOutputStream(uri, "wt")) {
                        if (output == null) throw new IOException("Backup destination is unavailable");
                        BackupArchive.transfer(input, output, BackupArchive.FILE_LIMIT);
                    }
                    saved = header;
                    result = R.string.backup_saved;
                }
            } catch (IOException | RuntimeException unavailable) {
                if (newFile) releaseIfUnused(uri);
                android.util.Log.w("DriveBackups", "Backup write failed: " + unavailable.getClass().getSimpleName());
            } finally {
                if (staged != null) BackupArchive.discard(staged);
            }
            BackupArchive.Header success = saved;
            int status = result;
            main.post(() -> finishSave(uri, expectedGeneration, success, status));
        });
    }

    private void finishSave(Uri uri, long savedGeneration, BackupArchive.Header saved, int status) {
        if (saved != null) {
            replaceLink(uri, saved);
            state.edit().putBoolean("dirty", generation != savedGeneration)
                    .putLong("lastSaved", System.currentTimeMillis()).apply();
            if (dirty() && automatic()) schedule(DEBOUNCE_MS);
        } else if (status == R.string.backup_changed_elsewhere) {
            state.edit().putBoolean("conflict", true).apply();
        } else if (automatic() && dirty() && linked() && !retried) {
            retried = true;
            schedule(RETRY_MS);
        }
        finish(status);
    }

    void inspect(Uri uri, int flags) {
        if (busy || !validDocument(uri)) return;
        candidate = null;
        discardInspection = false;
        begin();
        worker.execute(() -> {
            BackupArchive.Header header = null;
            try {
                header = readHeader(uri);
            } catch (IOException | RuntimeException unavailable) {
                android.util.Log.w("DriveBackups", "Could not inspect the selected backup");
            }
            BackupArchive.Header found = header;
            main.post(() -> {
                if (discardInspection) {
                    finish(0);
                    resume();
                    return;
                }
                if (found != null) candidate = new Candidate(uri, flags, found);
                finish(found == null ? R.string.backup_read_failed : 0);
                if (found == null) resume();
            });
        });
    }

    private BackupArchive.Header readHeader(Uri uri) throws IOException {
        try (InputStream input = files.openInputStream(uri)) {
            if (input == null) throw new IOException("Backup document is unavailable");
            return BackupArchive.readHeader(input);
        }
    }

    void cancelRestore() {
        discardInspection = true;
        candidate = null;
        notifyObservers();
        resume();
    }

    void restore() {
        if (busy || candidate == null) return;
        Candidate selected = candidate;
        long startGeneration = generation;
        begin();
        worker.execute(() -> {
            File staged = null;
            BackupArchive.Restored restored = null;
            try {
                staged = File.createTempFile("backup-read-", ".zip", app.getCacheDir());
                try (InputStream source = files.openInputStream(selected.uri);
                     OutputStream destination = Files.newOutputStream(staged.toPath())) {
                    if (source == null) throw new IOException("Backup document is unavailable");
                    BackupArchive.transfer(source, destination, BackupArchive.FILE_LIMIT);
                }
                restored = BackupArchive.read(app, staged);
            } catch (IOException | RuntimeException unavailable) {
                android.util.Log.w("DriveBackups", "Could not read backup for restoration");
            } finally {
                if (staged != null) BackupArchive.discard(staged);
            }
            BackupArchive.Restored prepared = restored;
            main.post(() -> finishRestore(selected, prepared, startGeneration));
        });
    }

    private void finishRestore(Candidate selected, BackupArchive.Restored restored, long startGeneration) {
        if (restored == null || !selected.header.revision.equals(restored.header.revision) || startGeneration != generation) {
            if (restored != null) worker.execute(() -> BackupArchive.discard(restored.folder));
            finish(R.string.backup_read_failed);
            return;
        }

        applyingRestore = true;
        try {
            restored.data.restore(app);
        } catch (IOException failed) {
            worker.execute(() -> BackupArchive.discard(restored.folder));
            finish(R.string.backup_read_failed);
            return;
        } finally {
            applyingRestore = false;
        }
        candidate = null;
        if (keepWritePermission(selected)) replaceLink(selected.uri, restored.header);
        else {
            clearLink();
            state.edit().putLong("lastSaved", restored.header.savedAt).apply();
        }
        state.edit().putBoolean("dirty", false).apply();
        restoreCount++;
        finish(R.string.backup_restored);
    }

    private boolean keepWritePermission(Candidate selected) {
        if ((selected.flags & (READ | WRITE)) != (READ | WRITE)) return false;
        try {
            files.takePersistableUriPermission(selected.uri, READ | WRITE);
            return true;
        } catch (SecurityException rejected) {
            return false;
        }
    }

    private void replaceLink(Uri uri, BackupArchive.Header header) {
        String old = state.getString("document", "");
        state.edit().putString("document", uri.toString()).putString("revision", header.revision)
                .putLong("lastSaved", header.savedAt).remove("pending").remove("conflict").apply();
        if (!old.isEmpty()) releaseIfUnused(Uri.parse(old));
    }

    private void clearLink() {
        String old = state.getString("document", "");
        state.edit().remove("document").remove("revision").remove("lastSaved").remove("pending").remove("conflict").apply();
        if (!old.isEmpty()) releaseIfUnused(Uri.parse(old));
    }

    private void releaseIfUnused(Uri uri) {
        if (state.getString("document", "").equals(uri.toString())) return;
        try { files.releasePersistableUriPermission(uri, READ | WRITE); }
        catch (SecurityException alreadyRevoked) {
            android.util.Log.d("DriveBackups", "No unused document grant to release");
        }
    }

    private void begin() {
        busy = true;
        message = 0;
        notifyObservers();
    }

    private void finish(int status) {
        busy = false;
        message = status;
        notifyObservers();
    }

    private void notifyObservers() {
        for (Runnable observer : new ArrayList<>(observers)) observer.run();
    }

    private static boolean validDocument(Uri uri) {
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }

    static final class Candidate {
        final Uri uri;
        final int flags;
        final BackupArchive.Header header;

        Candidate(Uri uri, int flags, BackupArchive.Header header) {
            this.uri = uri;
            this.flags = flags;
            this.header = header;
        }
    }
}
