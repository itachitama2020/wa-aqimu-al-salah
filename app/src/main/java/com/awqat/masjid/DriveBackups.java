package com.awqat.masjid;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

final class DriveBackups {
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final long DEBOUNCE_MS = 1_500;
    private static final long RETRY_MS = 60_000;
    private static final long AUTHORIZATION_TIMEOUT_MS = 30_000;
    private static final long TOKEN_TTL_MS = 45 * 60_000L;
    private static DriveBackups instance;

    private final Context app;
    private final ContentResolver files;
    private final SharedPreferences state;
    private final File profilePhotoCache;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor worker;
    private final DriveAuthorization authorization;
    private final Function<String, DriveCloudStorage> cloudStorage;
    private final List<Runnable> observers = new ArrayList<>();
    private final Runnable autoSave = this::runAutoSave;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (preferences, key) -> changed();
    private boolean busy;
    private boolean awaitingConsent;
    private boolean applyingRestore;
    private boolean retried;
    private boolean discardInspection;
    private long generation;
    private int restoreCount;
    private int message;
    private Candidate candidate;
    private Bitmap profilePhoto;
    private boolean profileRequested;
    private boolean photoRequested;
    private String sessionToken;
    private long sessionExpiresAt;
    private long authorizationSequence;
    private Runnable authorizationTimeout;
    enum CloudAction { LINK, LOOK_UP, SAVE, RESTORE }

    static synchronized DriveBackups get(Context context) {
        Context application = context.getApplicationContext();
        if (instance == null || instance.app != application) {
            instance = new DriveBackups(application, Executors.newSingleThreadExecutor());
        }
        return instance;
    }

    DriveBackups(Context app, Executor worker) {
        this(app, worker, DriveAuthorization.create(app));
    }

    DriveBackups(Context app, Executor worker, DriveAuthorization authorization) {
        this(app, worker, authorization, DriveAppData::new);
    }

    DriveBackups(Context app, Executor worker, DriveAuthorization authorization,
                 Function<String, DriveCloudStorage> cloudStorage) {
        this.app = app;
        this.worker = worker;
        this.authorization = authorization;
        this.cloudStorage = cloudStorage;
        files = app.getContentResolver();
        state = app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE);
        if (!state.getBoolean("silentAuthorizationRecovery", false)) {
            SharedPreferences.Editor upgrade = state.edit().putBoolean("silentAuthorizationRecovery", true);
            if (cloudLinked()) upgrade.remove("cloudAccessNeeded");
            upgrade.apply();
        }
        profilePhotoCache = new File(app.getCacheDir(), "drive-linked-avatar.png");
        if (cloudLinked() && profilePhotoCache.isFile()) {
            worker.execute(() -> {
                Bitmap cached = BitmapFactory.decodeFile(profilePhotoCache.getPath());
                main.post(() -> {
                    if (profilePhoto == null && cached != null) {
                        profilePhoto = cached;
                        notifyObservers();
                    }
                });
            });
        }
        for (String name : BackupData.STORES) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(changes);
        }
    }

    boolean automatic() { return state.getBoolean("automatic", true); }
    boolean linked() { return cloudLinked() || legacyLinked(); }
    boolean legacyLinked() { return !state.getString("document", "").isEmpty(); }
    boolean cloudAvailable() { return authorization != null; }
    boolean cloudLinked() { return !state.getString("cloudAccount", "").isEmpty(); }
    boolean accessNeeded() { return state.getBoolean("cloudAccessNeeded", false); }
    boolean busy() { return busy || awaitingConsent; }
    long lastSaved() { return state.getLong("lastSaved", 0L); }
    int restoreCount() { return restoreCount; }
    int message() { return message == 0 && conflict() ? R.string.backup_changed_elsewhere : message; }
    Candidate candidate() { return candidate; }
    boolean dirty() { return state.getBoolean("dirty", false); }
    boolean conflict() { return state.getBoolean("conflict", false); }
    String profileName() { return state.getString("cloudProfileName", ""); }
    Bitmap profilePhoto() { return profilePhoto; }

    void observe(Runnable observer) { observers.add(observer); }
    void removeObserver(Runnable observer) { observers.remove(observer); }

    void resume() {
        if (automatic() && linked() && dirty() && !conflict() && !accessNeeded()) {
            schedule(DEBOUNCE_MS);
        } else if (cloudLinked() && !accessNeeded() && !busy() && !profileRequested
                && (!state.getBoolean("cloudProfileKnown", false)
                || state.getBoolean("cloudProfileHasPhoto", false) && !profilePhotoCache.isFile())) {
            profileRequested = true;
            cloud(CloudAction.LINK, null);
        }
    }

    private void runAutoSave() {
        if (automatic() && dirty() && !busy() && candidate == null && !conflict() && !accessNeeded() && linked()) {
            if (cloudLinked()) cloud(CloudAction.SAVE, null);
            else saveNow();
        }
    }

    void setAutomatic(boolean automatic) {
        if (automatic() == automatic) return;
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
        if (!dirty()) {
            state.edit().putBoolean("dirty", true).apply();
            notifyObservers();
        }
        if (automatic()) schedule(DEBOUNCE_MS);
    }

    private void schedule(long delay) {
        main.removeCallbacks(autoSave);
        main.postDelayed(autoSave, delay);
    }

    void saveManually(Consumer<IntentSender> prompt) {
        if (automatic() || !dirty() || busy() || candidate != null) return;
        if (legacyLinked() && !cloudLinked()) {
            if (conflict()) inspectLinked();
            else saveNow();
        } else if (cloudAvailable()) {
            cloud(CloudAction.SAVE, prompt);
        } else {
            finish(R.string.backup_save_unavailable);
        }
    }

    void saveNow() {
        if (busy || cloudLinked() || !legacyLinked() || candidate != null) return;
        startSave(Uri.parse(state.getString("document", "")), false,
                state.getString("revision", ""), state.getString("pending", ""));
    }

    void inspectLinked() {
        if (legacyLinked()) inspect(Uri.parse(state.getString("document", "")), READ | WRITE);
    }

    void cloud(CloudAction action, Consumer<IntentSender> prompt) {
        if (busy() || !cloudAvailable()) return;
        if (action != CloudAction.RESTORE) discardInspection = false;
        begin();
        if (sessionToken != null && SystemClock.elapsedRealtime() < sessionExpiresAt) {
            cloudWork(action, sessionToken, prompt, true);
            return;
        }
        sessionToken = null;
        requestAuthorization(action, prompt, true);
    }

    private void requestAuthorization(CloudAction action, Consumer<IntentSender> prompt, boolean mayRefresh) {
        long request = waitForAuthorization(action);
        try {
            authorization.request(state.getString("cloudProfileEmail", ""), result -> main.post(() -> {
                if (!completeAuthorizationWait(request)) return;
                if (action == CloudAction.RESTORE && candidate == null) {
                    finish(0);
                    resume();
                    return;
                }
                if (result != null && result.token != null) {
                    acceptToken(action, result.token, prompt, mayRefresh);
                } else if (result != null && result.consent != null && prompt != null && !discardInspection) {
                    awaitingConsent = true;
                    finish(0);
                    prompt.accept(result.consent);
                } else {
                    int status = result == null || result.message == 0 ? R.string.backup_access_required : result.message;
                    if (status == R.string.backup_access_required) state.edit().putBoolean("cloudAccessNeeded", true).apply();
                    if (status == R.string.backup_drive_network) scheduleCloudRetry(action);
                    finish(status);
                }
            }));
        } catch (RuntimeException unavailable) {
            if (completeAuthorizationWait(request)) finish(R.string.backup_drive_network);
        }
    }

    private void acceptToken(CloudAction action, String token, Consumer<IntentSender> prompt, boolean mayRefresh) {
        sessionToken = token;
        sessionExpiresAt = SystemClock.elapsedRealtime() + TOKEN_TTL_MS;
        state.edit().remove("cloudAccessNeeded").apply();
        cloudWork(action, token, prompt, mayRefresh);
    }

    void finishConsent(CloudAction action, Intent data) {
        if (data == null || busy || !cloudAvailable()) return;
        awaitingConsent = false;
        DriveAuthorization.Result result = authorization.resolve(data);
        if (result == null || result.token == null) {
            int status = result == null || result.message == 0 ? R.string.backup_access_required : result.message;
            if (status == R.string.backup_access_required) state.edit().putBoolean("cloudAccessNeeded", true).apply();
            finish(status);
            return;
        }
        begin();
        acceptToken(action, result.token, null, true);
    }

    void cancelConsent() {
        if (!awaitingConsent) return;
        awaitingConsent = false;
        finish(0);
    }

    private void cloudWork(CloudAction action, String token, Consumer<IntentSender> prompt, boolean mayRefresh) {
        long expectedGeneration = generation;
        boolean showConflict = !automatic();
        Candidate selected = candidate;
        worker.execute(() -> {
            try {
                DriveCloudStorage drive = cloudStorage.apply(token);
                DriveProfile profile = drive.profile();
                String account = profile.id();
                String storedAccount = state.getString("cloudAccount", "");
                if (!storedAccount.isEmpty() && !storedAccount.equals(account)) {
                    main.post(() -> {
                        sessionToken = null;
                        state.edit().putBoolean("cloudAccessNeeded", true).apply();
                        finish(R.string.backup_account_mismatch);
                    });
                    return;
                }
                switch (action) {
                    case LINK:
                    case LOOK_UP:
                        DriveAppData.Record record = drive.find();
                        main.post(() -> cloudFound(action, account, record));
                        break;
                    case SAVE:
                        cloudSave(drive, account, expectedGeneration, showConflict);
                        break;
                    case RESTORE:
                        cloudRestore(drive, account, selected, expectedGeneration);
                        break;
                }
                main.post(() -> {
                    if (account.equals(state.getString("cloudAccount", ""))) rememberProfile(profile);
                });
            } catch (DriveAppData.ConflictException changed) {
                main.post(() -> {
                    state.edit().putBoolean("conflict", true).apply();
                    finish(R.string.backup_changed_elsewhere);
                });
            } catch (IOException | RuntimeException failed) {
                if (mayRefresh && failed instanceof DriveAppData.HttpException http && http.status == 401) {
                    main.post(() -> renewToken(action, token, prompt));
                    return;
                }
                int driveError = failed instanceof DriveAppData.HttpException http ? http.backupMessage() : 0;
                main.post(() -> {
                    if (driveError == R.string.backup_access_required) {
                        sessionToken = null;
                        state.edit().putBoolean("cloudAccessNeeded", true).apply();
                    } else if (driveError == R.string.backup_drive_network || driveError == 0 && !(failed instanceof BackupArchive.RecordingUnavailable)) {
                        scheduleCloudRetry(action);
                    }
                    finish(driveError != 0 ? driveError :
                            failed instanceof BackupArchive.RecordingUnavailable ? R.string.backup_audio_unavailable :
                            action == CloudAction.SAVE ? R.string.backup_write_failed : R.string.backup_read_failed);
                });
            }
        });
    }

    private void renewToken(CloudAction action, String rejected, Consumer<IntentSender> prompt) {
        sessionToken = null;
        long clearing = waitForAuthorization(action);
        Runnable authorizeAgain = () -> main.post(() -> {
            if (completeAuthorizationWait(clearing)) requestAuthorization(action, prompt, false);
        });
        try {
            authorization.invalidate(rejected, authorizeAgain);
        } catch (RuntimeException failure) {
            android.util.Log.w("DriveBackups", "Could not clear the rejected Google token");
            authorizeAgain.run();
        }
    }

    private long waitForAuthorization(CloudAction action) {
        long sequence = ++authorizationSequence;
        authorizationTimeout = () -> {
            if (!completeAuthorizationWait(sequence)) return;
            scheduleCloudRetry(action);
            finish(R.string.backup_drive_network);
        };
        main.postDelayed(authorizationTimeout, AUTHORIZATION_TIMEOUT_MS);
        return sequence;
    }

    private boolean completeAuthorizationWait(long sequence) {
        if (sequence != authorizationSequence || authorizationTimeout == null) return false;
        main.removeCallbacks(authorizationTimeout);
        authorizationTimeout = null;
        return true;
    }

    private void scheduleCloudRetry(CloudAction action) {
        if (action == CloudAction.SAVE && automatic() && dirty() && !retried) {
            retried = true;
            schedule(RETRY_MS);
        }
    }

    private void rememberProfile(DriveProfile profile) {
        boolean hasPhoto = DriveProfile.avatarAddress(profile.imageUrl()) != null;
        boolean changed = !profile.displayName().equals(profileName());
        state.edit().putString("cloudProfileName", profile.displayName()).putString("cloudProfileEmail", profile.email())
                .putBoolean("cloudProfileKnown", true).putBoolean("cloudProfileHasPhoto", hasPhoto).apply();
        if (changed) notifyObservers();
        if (!hasPhoto || profilePhoto != null || photoRequested) return;
        photoRequested = true;
        worker.execute(() -> {
            try {
                Bitmap photo = profile.fetchAvatar();
                if (photo == null) return;
                android.util.AtomicFile cache = new android.util.AtomicFile(profilePhotoCache);
                java.io.FileOutputStream stream = cache.startWrite();
                try {
                    if (!photo.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new IOException("Photo cache encoding failed");
                    cache.finishWrite(stream);
                } catch (IOException failure) {
                    cache.failWrite(stream);
                }
                main.post(() -> {
                    if (profile.id().equals(state.getString("cloudAccount", ""))) {
                        profilePhoto = photo;
                        notifyObservers();
                    }
                });
            } catch (IOException | RuntimeException ignored) {
                // Profile images are optional. An unavailable image must not fail an archive transfer.
            } finally {
                main.post(() -> photoRequested = false);
            }
        });
    }

    private void cloudFound(CloudAction action, String account, DriveAppData.Record record) {
        if (discardInspection) {
            finish(0);
            resume();
            return;
        }
        boolean firstLink = !cloudLinked();
        SharedPreferences.Editor link = state.edit().putString("cloudAccount", account).remove("cloudAccessNeeded");
        if (firstLink) {
            link.remove("cloudRevision").remove("cloudFile").remove("cloudPendingId").remove("cloudPendingRevision")
                    .remove("lastSaved").putBoolean("dirty", true);
        }
        if (record != null) {
            boolean changed = !record.revision.equals(state.getString("cloudRevision", ""));
            if (changed) link.putBoolean("conflict", true);
            else link.remove("conflict");
            if (changed || action == CloudAction.LOOK_UP) candidate = new Candidate(record, account);
        } else {
            link.remove("conflict");
        }
        link.apply();
        finish(record == null && action == CloudAction.LOOK_UP ? R.string.backup_not_found : 0);
        if (candidate == null) resume();
    }

    private void cloudSave(DriveCloudStorage drive, String account, long expectedGeneration, boolean showConflict)
            throws IOException {
        boolean knownConflict = conflict();
        if (knownConflict && !showConflict) {
            main.post(() -> finish(R.string.backup_changed_elsewhere));
            return;
        }
        String priorId = state.getString("cloudFile", "");
        String pendingId = state.getString("cloudPendingId", "");
        String revision = state.getString("cloudRevision", "");
        String pendingRevision = state.getString("cloudPendingRevision", "");
        DriveAppData.Record existing = drive.find();
        if (existing == null && !priorId.isEmpty()) existing = drive.get(priorId);
        if (existing == null && !pendingId.isEmpty()) existing = drive.get(pendingId);
        boolean changed = existing != null && !existing.revision.equals(revision) && !existing.revision.equals(pendingRevision);
        if (showConflict && (knownConflict || changed)) {
            DriveAppData.Record found = existing;
            main.post(() -> cloudFound(CloudAction.LOOK_UP, account, found));
            return;
        }
        if (changed) {
            main.post(() -> {
                state.edit().putBoolean("conflict", true).apply();
                finish(R.string.backup_changed_elsewhere);
            });
            return;
        }
        File archive = File.createTempFile("backup-drive-write-", ".zip", app.getCacheDir());
        try {
            BackupArchive.Header header = BackupArchive.write(app, archive);
            String id = existing != null ? existing.id : !pendingId.isEmpty() ? pendingId : drive.newId();
            if (!state.edit().putString("cloudPendingId", id).putString("cloudPendingRevision", header.revision).commit()) {
                throw new IOException("Could not stage a cloud write");
            }
            DriveAppData.Record saved = existing == null ? drive.create(id, archive, header) : drive.write(existing, archive, header);
            main.post(() -> {
                rememberCloud(account, saved, generation != expectedGeneration);
                finish(R.string.backup_saved);
                if (dirty() && automatic()) schedule(DEBOUNCE_MS);
            });
        } finally {
            BackupArchive.discard(archive);
        }
    }

    private void cloudRestore(DriveCloudStorage drive, String account, Candidate selected, long generation) throws IOException {
        if (selected == null || selected.cloud == null || !account.equals(selected.account)) {
            throw new IOException("Cloud restore selection changed");
        }
        File staged = File.createTempFile("backup-drive-read-", ".zip", app.getCacheDir());
        try {
            drive.download(selected.cloud, staged);
            BackupArchive.Restored prepared = BackupArchive.read(app, staged);
            main.post(() -> finishRestore(selected, prepared, generation));
        } finally {
            BackupArchive.discard(staged);
        }
    }

    private void rememberCloud(String account, DriveAppData.Record record, boolean dirty) {
        state.edit().putString("cloudAccount", account).putString("cloudFile", record.id)
                .putString("cloudRevision", record.revision).putLong("lastSaved", record.savedAt)
                .putBoolean("dirty", dirty).remove("cloudAccessNeeded").remove("conflict")
                .remove("cloudPendingId").remove("cloudPendingRevision").apply();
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
        if (busy || candidate == null || candidate.cloud != null) return;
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
        if (candidate != selected) {
            if (restored != null) worker.execute(() -> BackupArchive.discard(restored.folder));
            finish(0);
            resume();
            return;
        }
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
        if (selected.cloud != null) rememberCloud(selected.account, selected.cloud, false);
        else if (keepWritePermission(selected)) replaceLink(selected.uri, restored.header);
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
        final DriveAppData.Record cloud;
        final String account;

        Candidate(Uri uri, int flags, BackupArchive.Header header) {
            this.uri = uri;
            this.flags = flags;
            this.header = header;
            cloud = null;
            account = null;
        }

        Candidate(DriveAppData.Record record, String account) {
            uri = null;
            flags = 0;
            header = new BackupArchive.Header(record.revision, record.savedAt);
            cloud = record;
            this.account = account;
        }
    }
}
