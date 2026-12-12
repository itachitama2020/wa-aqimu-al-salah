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
import java.util.function.LongSupplier;

final class DriveBackups {
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final long BUSY_RECHECK_MS = 60_000;
    private static final String DIRTY_SINCE = "dirtySince";
    private static final String AUTOMATIC_ATTEMPT = "automaticAttempt";
    private static final String AUTOMATIC_PAUSED = "automaticPaused";
    private static final String LOCAL_SAVE_AT = "localSaveAt";
    private static final String SCRIPT_PAIR = "sealedScriptPairV1";
    private static final long AUTHORIZATION_TIMEOUT_MS = 30_000;
    private static final long TOKEN_TTL_MS = 45 * 60_000L;
    private static DriveBackups instance;

    private final Context app;
    private final ContentResolver files;
    private final SharedPreferences state;
    private final File profilePhotoCache;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable requestAfterChanges = () -> {
        if (automatic() && !linked()) requestSystemBackup();
    };
    private final Executor worker;
    private final DriveAuthorization authorization;
    private final Function<String, DriveCloudStorage> cloudStorage;
    private final LongSupplier wallTime;
    private final ScriptVault vault;
    private final Function<ScriptVault.Pair, DriveCloudStorage> scriptStorage;
    private final List<Runnable> observers = new ArrayList<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (preferences, key) -> changed();
    private boolean busy;
    private boolean awaitingConsent;
    private ConsentPrompt queuedConsent;
    private boolean applyingRestore;
    private Runnable automaticCompletion;
    private boolean retryAutomatic;
    private long automaticGeneration;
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
    private boolean retryWithGoogleAccountPicker;
    enum CloudAction { LINK, CONNECT, LOOK_UP, SAVE, RESTORE, SAVE_NOW }
    record ConsentPrompt(CloudAction action, IntentSender sender, boolean googleChoosesAccount) {}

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
        this(app, worker, authorization, cloudStorage, System::currentTimeMillis);
    }

    DriveBackups(Context app, Executor worker, DriveAuthorization authorization,
                 Function<String, DriveCloudStorage> cloudStorage, LongSupplier wallTime) {
        this(app, worker, authorization, cloudStorage, wallTime, new ScriptVault(), ScriptVault.Pair::storage);
    }

    DriveBackups(Context app, Executor worker, DriveAuthorization authorization,
                 Function<String, DriveCloudStorage> cloudStorage, LongSupplier wallTime,
                 ScriptVault vault, Function<ScriptVault.Pair, DriveCloudStorage> scriptStorage) {
        this.app = app;
        this.vault = vault;
        this.scriptStorage = scriptStorage;
        this.worker = worker;
        this.authorization = authorization;
        this.cloudStorage = cloudStorage;
        this.wallTime = wallTime;
        files = app.getContentResolver();
        state = app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE);
        if (!state.getBoolean("silentAuthorizationRecovery", false)) {
            SharedPreferences.Editor upgrade = state.edit().putBoolean("silentAuthorizationRecovery", true);
            if (cloudLinked()) upgrade.remove("cloudAccessNeeded");
            upgrade.apply();
        }
        profilePhotoCache = new File(app.getCacheDir(), "drive-linked-avatar.png");
        if (cloudLinked() && !scriptLinked() && profilePhotoCache.isFile()) {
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
    boolean cloudAvailable() { return scriptLinked() || authorization != null; }
    boolean scriptLinked() { return state.contains(SCRIPT_PAIR); }

    String scriptRecoveryKey() { return scriptField(true); }
    String scriptUrl() { return scriptField(false); }

    private String scriptField(boolean key) {
        if (!scriptLinked()) return "";
        try {
            ScriptVault.Pair pair = vault.open(state.getString(SCRIPT_PAIR, ""));
            return key ? pair.key : pair.url;
        } catch (java.security.GeneralSecurityException | IOException | RuntimeException unavailable) {
            message = R.string.backup_script_secret_error;
            return "";
        }
    }

    boolean connectScript(String url, String recoveryKey) {
        if (busy() || linked() || candidate != null) return false;
        ScriptVault.Pair pair;
        try {
            pair = new ScriptVault.Pair(url, recoveryKey);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        discardInspection = false;
        begin();
        worker.execute(() -> {
            String sealed;
            try {
                sealed = vault.seal(pair);
            } catch (java.security.GeneralSecurityException | IOException | RuntimeException unavailable) {
                main.post(() -> finish(R.string.backup_script_secret_error));
                return;
            }
            try {
                DriveCloudStorage drive = scriptStorage.apply(pair);
                DriveProfile profile = drive.profile();
                // A signed read must succeed before saving the pairing or enabling automatic writes.
                DriveAppData.Record found = drive.find();
                main.post(() -> {
                    if (!discardInspection) sessionToken = null;
                    cloudFound(CloudAction.CONNECT, profile, found, sealed);
                });
            } catch (IOException | RuntimeException failed) {
                int reason = failed instanceof ScriptDriveStorage.Failure failure
                        ? failure.message : R.string.backup_script_connection_error;
                main.post(() -> finish(reason));
            }
        });
        return true;
    }

    boolean disconnectScript() {
        if (busy() || candidate != null || !scriptLinked()) return false;
        state.edit().remove(SCRIPT_PAIR).remove("cloudAccount").remove("cloudFile")
                .remove("cloudRevision").remove("cloudProfileKnown").remove("cloudProfileHasPhoto")
                .remove("cloudProfileName").remove("cloudPendingAccount").remove("cloudPendingId")
                .remove("cloudPendingRevision").remove("conflict").remove("lastSaved")
                .remove(AUTOMATIC_PAUSED).remove(AUTOMATIC_ATTEMPT).remove(LOCAL_SAVE_AT)
                .putBoolean("dirty", true).apply();
        profileRequested = false;
        finish(0);
        return true;
    }
    boolean needsAccountSelection() { return authorizationEmail().isEmpty(); }
    boolean canChangeUnverifiedAccount() {
        return state.getString("cloudProfileEmail", "").isEmpty() && !needsAccountSelection();
    }
    boolean cloudLinked() { return !documentDriveLinked() && !state.getString("cloudAccount", "").isEmpty(); }
    boolean documentDriveLinked() { return legacyLinked() && state.getBoolean("driveDocumentSelected", false); }
    boolean accessNeeded() { return state.getBoolean("cloudAccessNeeded", false); }
    boolean busy() { return busy || awaitingConsent; }
    long lastSaved() { return state.getLong("lastSaved", 0L); }
    int restoreCount() { return restoreCount; }
    int message() {
        if (message != 0) return message;
        if (conflict()) return R.string.backup_changed_elsewhere;
        if (accessNeeded()) return R.string.backup_drive_permission_pending;
        return automaticPaused() ? R.string.backup_automatic_paused : 0;
    }
    Candidate candidate() { return candidate; }
    boolean dirty() { return state.getBoolean("dirty", false); }
    boolean conflict() { return state.getBoolean("conflict", false); }
    boolean automaticPaused() { return automatic() && dirty() && state.getBoolean(AUTOMATIC_PAUSED, false); }
    String profileName() { return state.getString("cloudProfileName", ""); }
    String profileEmail() { return authorizationEmail(); }
    Bitmap profilePhoto() { return profilePhoto; }

    private String authorizationEmail() {
        String verified = state.getString("cloudProfileEmail", "");
        return verified.isEmpty() ? state.getString("cloudChosenEmail", "") : verified;
    }

    private boolean hasAccountReference() {
        return !authorizationEmail().isEmpty() || !state.getString("cloudAccount", "").isEmpty();
    }

    boolean chooseCloudAccount(String email) {
        if (busy() || email == null || email.isBlank() || email.length() > 254) return false;
        sessionToken = null;
        state.edit().putString("cloudChosenEmail", email).apply();
        return true;
    }

    ConsentPrompt takeConsentPrompt() {
        ConsentPrompt pending = queuedConsent;
        queuedConsent = null;
        return pending;
    }

    private void queueConsent(ConsentPrompt consent) {
        queuedConsent = consent;
        notifyObservers();
    }

    void cloudInteractive(CloudAction action) {
        cloud(action, this::queueConsent);
    }

    void saveManuallyInteractive() {
        saveManually(this::queueConsent);
    }

    void observe(Runnable observer) { observers.add(observer); }
    void removeObserver(Runnable observer) { observers.remove(observer); }

    void resume() {
        reconcileAutomaticSave();
        if (!automaticSavePending() && !automaticPaused()
                && cloudLinked() && !scriptLinked() && !accessNeeded() && !busy() && !profileRequested
                && (!state.getBoolean("cloudProfileKnown", false)
                || state.getBoolean("cloudProfileHasPhoto", false) && !profilePhotoCache.isFile())) {
            profileRequested = true;
            cloud(CloudAction.LINK, null);
        }
    }

    boolean automaticSavePending() {
        return automatic() && dirty() && candidate == null && !conflict() && !accessNeeded()
                && !automaticPaused() && (cloudLinked() ? cloudAvailable() : legacyLinked());
    }

    void retryAutomaticSave() {
        if (!automaticPaused() || busy()) return;
        state.edit().remove(AUTOMATIC_PAUSED).apply();
        message = 0;
        reconcileAutomaticSave();
        notifyObservers();
    }

    boolean startAutomaticSave(Runnable finished) {
        if (!automaticSavePending() || busy() || wallTime.getAsLong() < automaticDueAt()) return false;
        if (!state.edit().putLong(AUTOMATIC_ATTEMPT, wallTime.getAsLong()).commit()) return false;
        automaticCompletion = finished;
        retryAutomatic = false;
        automaticGeneration = generation;
        if (cloudLinked()) cloud(CloudAction.SAVE, null);
        else saveNow();
        return true;
    }

    void reconcileAutomaticSave() {
        if (automaticCompletion != null) return;
        if (automaticSavePending()) scheduleAutomaticAt(automaticDueAt(), false);
        else {
            if (!dirty() && state.contains(DIRTY_SINCE)) {
                state.edit().remove(DIRTY_SINCE).remove(AUTOMATIC_PAUSED).apply();
            }
            DriveBackupJobService.cancel(app);
        }
    }

    void rescheduleIncompleteAutomaticSave() {
        if (automaticCompletion == null && automaticSavePending()) {
            long due = Math.max(automaticDueAt(), wallTime.getAsLong() + BUSY_RECHECK_MS);
            scheduleAutomaticAt(due, true);
        }
    }

    private void scheduleAutomaticAt(long due, boolean replacePending) {
        DriveBackupJobService.schedule(app, due, due - wallTime.getAsLong(), replacePending);
    }

    private long automaticDueAt() {
        long since = state.getLong(DIRTY_SINCE, -1L);
        if (since < 0) {
            since = wallTime.getAsLong();
            state.edit().putLong(DIRTY_SINCE, since).apply();
        }
        return Math.max(since, Math.max(state.getLong(LOCAL_SAVE_AT, 0L), state.getLong(AUTOMATIC_ATTEMPT, 0L)))
                + DriveBackupJobService.INTERVAL_MS;
    }

    void setAutomatic(boolean automatic) {
        if (automatic() == automatic) return;
        state.edit().putBoolean("automatic", automatic).remove(AUTOMATIC_PAUSED).apply();
        if (automatic) resume();
        else reconcileAutomaticSave();
        if (automatic && !linked()) requestSystemBackup();
        notifyObservers();
    }

    private void requestSystemBackup() {
        try {
            new android.app.backup.BackupManager(app).dataChanged();
        } catch (RuntimeException unavailable) {
            android.util.Log.w("DriveBackups", "System backup scheduling unavailable");
        }
    }

    void saveSnapshot() {
        if (linked() || busy() || candidate != null) return;
        long start = generation;
        begin();
        worker.execute(() -> {
            try {
                SystemSnapshot.save(app);
                main.post(() -> {
                    if (generation == start) state.edit().putBoolean("dirty", false).apply();
                    requestSystemBackup();
                    finish(R.string.backup_snapshot_saved);
                });
            } catch (IOException | RuntimeException failed) {
                main.post(() -> finish(R.string.backup_write_failed));
            }
        });
    }

    void restoreSnapshot() {
        if (linked() || busy() || candidate != null) return;
        long start = generation;
        begin();
        worker.execute(() -> {
            try {
                BackupArchive.Restored snapshot = SystemSnapshot.read(app);
                main.post(() -> {
                    if (start != generation || linked()) {
                        worker.execute(() -> BackupArchive.discard(snapshot.folder));
                        finish(R.string.backup_read_failed);
                        return;
                    }
                    if (!applySnapshot(snapshot)) return;
                    state.edit().putBoolean("dirty", false).apply();
                    restoreCount++;
                    finish(R.string.backup_restored);
                });
            } catch (IOException | RuntimeException failed) {
                main.post(() -> finish(SystemSnapshot.available(app)
                        ? R.string.backup_read_failed : R.string.backup_snapshot_unavailable));
            }
        });
    }

    private void changed() {
        if (applyingRestore) return;
        generation++;
        if (message == R.string.backup_saved || message == R.string.backup_already_current
                || message == R.string.backup_snapshot_saved) message = 0;
        boolean firstChange = !dirty();
        boolean retryingAfterChange = state.contains(AUTOMATIC_PAUSED);
        if (firstChange) {
            state.edit().putBoolean("dirty", true).putLong(DIRTY_SINCE, wallTime.getAsLong())
                    .remove(AUTOMATIC_PAUSED).apply();
            notifyObservers();
        } else if (retryingAfterChange) {
            state.edit().remove(AUTOMATIC_PAUSED).apply();
            message = 0;
            notifyObservers();
        }
        if ((firstChange || retryingAfterChange) && automatic() && linked()) reconcileAutomaticSave();
        if (automatic() && !linked()) {
            main.removeCallbacks(requestAfterChanges);
            main.postDelayed(requestAfterChanges, 1500);
        }
    }

    void saveManually(Consumer<ConsentPrompt> prompt) {
        if (busy() || candidate != null) return;
        if (legacyLinked() && !cloudLinked()) {
            if (conflict()) inspectLinked();
            else if (!dirty() && !state.getString("revision", "").isEmpty()) verifySavedDocument();
            else saveNow();
        } else if (cloudAvailable()) {
            cloud(CloudAction.SAVE_NOW, prompt);
        } else {
            finish(R.string.backup_save_unavailable);
        }
    }

    private void verifySavedDocument() {
        Uri document = Uri.parse(state.getString("document", ""));
        String revision = state.getString("revision", "");
        long expectedGeneration = generation;
        discardInspection = false;
        begin();
        worker.execute(() -> {
            try {
                BackupArchive.Header header = readHeader(document);
                main.post(() -> {
                    if (revision.equals(header.revision)) {
                        finish(generation == expectedGeneration ? R.string.backup_already_current : 0);
                    } else {
                        state.edit().putBoolean("conflict", true).apply();
                        if (!discardInspection) candidate = new Candidate(document, READ | WRITE, header);
                        finish(R.string.backup_changed_elsewhere);
                    }
                });
            } catch (IOException | RuntimeException unreadable) {
                main.post(() -> finish(R.string.backup_read_failed));
            }
        });
    }

    void saveNow() {
        if (busy || cloudLinked() || !legacyLinked() || candidate != null) return;
        startSave(Uri.parse(state.getString("document", "")), state.getBoolean("driveDocumentEmpty", false),
                state.getString("revision", ""), state.getString("pending", ""));
    }

    void inspectLinked() {
        if (legacyLinked()) inspect(Uri.parse(state.getString("document", "")), READ | WRITE);
    }

    void cloud(CloudAction action, Consumer<ConsentPrompt> prompt) {
        if (busy() || !cloudAvailable() || action == CloudAction.SAVE_NOW && candidate != null) return;
        if (action != CloudAction.RESTORE) discardInspection = false;
        begin();
        if (scriptLinked()) {
            cloudWork(action, null, null, false);
            return;
        }
        if (sessionToken != null && SystemClock.elapsedRealtime() < sessionExpiresAt) {
            cloudWork(action, sessionToken, prompt, true);
            return;
        }
        sessionToken = null;
        requestAuthorization(action, prompt, true);
    }

    private void requestAuthorization(CloudAction action, Consumer<ConsentPrompt> prompt, boolean mayRefresh) {
        String account = authorizationEmail();
        if (prompt != null && retryWithGoogleAccountPicker) {
            retryWithGoogleAccountPicker = false;
            account = "";
        }
        requestAuthorization(action, prompt, mayRefresh, account);
    }

    private void requestAuthorization(CloudAction action, Consumer<ConsentPrompt> prompt, boolean mayRefresh, String account) {
        long request = waitForAuthorization(action);
        boolean chooseAccount = prompt != null && !hasAccountReference();
        try {
            authorization.request(account, chooseAccount, result -> main.post(() -> {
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
                    prompt.accept(new ConsentPrompt(action, result.consent, account.isEmpty()));
                } else {
                    int status = result == null || result.message == 0 ? R.string.backup_drive_permission_pending : result.message;
                    if (status == R.string.backup_drive_services && prompt != null && !account.isEmpty() && !discardInspection) {
                        // Let Google choose the account once. cloudWork still validates the originally selected account.
                        requestAuthorization(action, prompt, mayRefresh, "");
                        return;
                    }
                    if (requiresAccountAccess(status)) state.edit().putBoolean("cloudAccessNeeded", true).apply();
                    if (status == R.string.backup_drive_network) scheduleCloudRetry(action);
                    finish(status);
                }
            }));
        } catch (RuntimeException unavailable) {
            if (completeAuthorizationWait(request)) finish(R.string.backup_drive_network);
        }
    }

    private void acceptToken(CloudAction action, String token, Consumer<ConsentPrompt> prompt, boolean mayRefresh) {
        retryWithGoogleAccountPicker = false;
        sessionToken = token;
        sessionExpiresAt = SystemClock.elapsedRealtime() + TOKEN_TTL_MS;
        state.edit().remove("cloudAccessNeeded").apply();
        cloudWork(action, token, prompt, mayRefresh);
    }

    // Returns true when the original operation needs an explicitly selected account before it can resume.
    boolean finishConsent(CloudAction action, boolean approved, Intent data, boolean googleChoosesAccount) {
        if (busy || !cloudAvailable()) return false;
        awaitingConsent = false;
        queuedConsent = null;
        DriveAuthorization.Result result = data == null ? null : authorization.resolve(data);
        int status = result == null || result.message == 0 ? R.string.backup_consent_incomplete : result.message;
        if (approved && result != null && result.token != null) {
            begin();
            acceptToken(action, result.token, null, true);
            return false;
        }
        if (status == R.string.backup_drive_services) retryWithGoogleAccountPicker = true;
        if (approved && (status == R.string.backup_consent_incomplete || status == R.string.backup_drive_services
                || status == R.string.backup_drive_permission_pending)) {
            // The Google flow can report success without returning an access token to this activity.
            if (!hasAccountReference()) {
                state.edit().putBoolean("cloudAccessNeeded", true).apply();
                finish(R.string.backup_drive_permission_pending);
                return true;
            }
            begin();
            requestAuthorization(action, null, true, googleChoosesAccount ? "" : authorizationEmail());
            return false;
        }
        if (requiresAccountAccess(status) || status == R.string.backup_consent_incomplete) {
            state.edit().putBoolean("cloudAccessNeeded", true).apply();
        }
        finish(status);
        return false;
    }

    void incompleteConsent() {
        if (busy) return;
        awaitingConsent = false;
        queuedConsent = null;
        if (cloudLinked()) state.edit().putBoolean("cloudAccessNeeded", true).apply();
        finish(R.string.backup_consent_incomplete);
    }

    void accountPickerFailed() {
        if (!busy()) finish(R.string.backup_account_picker_failed);
    }

    void cancelConsent() {
        if (!awaitingConsent) return;
        awaitingConsent = false;
        queuedConsent = null;
        finish(0);
    }

    private void cloudWork(CloudAction action, String token, Consumer<ConsentPrompt> prompt, boolean mayRefresh) {
        long expectedGeneration = generation;
        String expectedEmail = authorizationEmail();
        Candidate selected = candidate;
        String sealed = state.getString(SCRIPT_PAIR, null);
        worker.execute(() -> {
            try {
                DriveCloudStorage drive;
                if (sealed != null) {
                    try {
                        drive = scriptStorage.apply(vault.open(sealed));
                    } catch (java.security.GeneralSecurityException | IOException | RuntimeException unavailable) {
                        main.post(() -> finish(R.string.backup_script_secret_error));
                        return;
                    }
                } else drive = cloudStorage.apply(token);
                DriveProfile profile = drive.profile();
                String account = profile.id();
                String storedAccount = state.getString("cloudAccount", "");
                boolean wrongAccount = !storedAccount.isEmpty() && !storedAccount.equals(account)
                        || storedAccount.isEmpty() && !expectedEmail.isEmpty()
                        && !expectedEmail.equalsIgnoreCase(profile.email());
                if (wrongAccount) {
                    main.post(() -> {
                        sessionToken = null;
                        state.edit().putBoolean("cloudAccessNeeded", true).apply();
                        finish(R.string.backup_account_mismatch);
                    });
                    return;
                }
                switch (action) {
                    case LINK:
                    case CONNECT:
                    case LOOK_UP:
                        DriveAppData.Record record = drive.find();
                        main.post(() -> cloudFound(action, profile, record));
                        break;
                    case SAVE:
                    case SAVE_NOW:
                        cloudSave(drive, profile, expectedGeneration, action == CloudAction.SAVE_NOW);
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
                if (sealed == null && mayRefresh && hasAccountReference() && failed instanceof DriveAppData.HttpException http && http.rejectedToken()) {
                    main.post(() -> renewToken(action, token, prompt));
                    return;
                }
                int driveError = failed instanceof DriveAppData.HttpException http ? http.backupMessage()
                        : failed instanceof ScriptDriveStorage.Failure failure ? failure.message : 0;
                if (failed instanceof DriveAppData.HttpException http) {
                    android.util.Log.w("DriveBackups", action.name() + " failed with Drive HTTP status " + http.status);
                }
                main.post(() -> {
                    if (requiresAccountAccess(driveError)) {
                        sessionToken = null;
                        state.edit().putBoolean("cloudAccessNeeded", true).apply();
                    } else if (driveError == R.string.backup_drive_network || driveError == 0) {
                        scheduleCloudRetry(action);
                    }
                    finish(driveError != 0 ? driveError :
                            action == CloudAction.SAVE || action == CloudAction.SAVE_NOW
                                    ? R.string.backup_write_failed : R.string.backup_read_failed);
                });
            }
        });
    }

    private static boolean requiresAccountAccess(int status) {
        return status == R.string.backup_access_required || status == R.string.backup_drive_permission_pending
                || status == R.string.backup_drive_scope_required
                || status == R.string.backup_drive_account_required || status == R.string.backup_drive_session_expired;
    }

    private void renewToken(CloudAction action, String rejected, Consumer<ConsentPrompt> prompt) {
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
        if (action == CloudAction.SAVE) retryAutomatic = true;
    }

    private void rememberProfile(DriveProfile profile) {
        boolean hasPhoto = DriveProfile.avatarAddress(profile.imageUrl()) != null;
        boolean changed = !profile.displayName().equals(profileName());
        state.edit().putString("cloudProfileName", profile.displayName())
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

    private void cloudFound(CloudAction action, DriveProfile profile, DriveAppData.Record record) {
        cloudFound(action, profile, record, null);
    }

    private void cloudFound(CloudAction action, DriveProfile profile, DriveAppData.Record record, String sealedPair) {
        if (discardInspection) {
            finish(0);
            resume();
            return;
        }
        boolean firstLink = state.getString("cloudAccount", "").isEmpty();
        boolean leavingDocument = action == CloudAction.CONNECT && documentDriveLinked();
        String account = profile.id();
        boolean pendingForAccount = account.equals(state.getString("cloudPendingAccount", ""));
        SharedPreferences.Editor link = state.edit().putString("cloudAccount", account).remove("cloudAccessNeeded");
        if (sealedPair != null) {
            link.putString(SCRIPT_PAIR, sealedPair).remove("cloudChosenEmail").remove("cloudProfileEmail")
                    .remove("cloudProfileName").remove("cloudProfileKnown").remove("cloudProfileHasPhoto");
        } else storeVerifiedEmail(link, profile);
        link.remove("driveDocumentSelected");
        if (firstLink) {
            if (!pendingForAccount) link.remove("cloudPendingId").remove("cloudPendingRevision").remove("cloudPendingAccount");
            link.remove("cloudRevision").remove("cloudFile");
        }
        if (firstLink || leavingDocument) {
            link.remove("lastSaved").remove(AUTOMATIC_PAUSED).putBoolean("dirty", true)
                    .putLong(DIRTY_SINCE, wallTime.getAsLong());
        }
        if (action == CloudAction.CONNECT && record != null && pendingForAccount
                && record.revision.equals(state.getString("cloudPendingRevision", ""))) {
            rememberCloud(link, account, record, true);
            finish(R.string.backup_saved);
            return;
        }
        if (record != null) {
            boolean changed = !record.revision.equals(state.getString("cloudRevision", ""));
            if (changed) link.putBoolean("conflict", true);
            else {
                link.remove("conflict");
                if (leavingDocument) link.putLong("lastSaved", record.savedAt);
            }
            if (changed || action == CloudAction.LOOK_UP) candidate = new Candidate(record, account);
        } else {
            link.remove("conflict");
        }
        link.apply();
        if (action == CloudAction.CONNECT && record == null && automatic() && dirty() && lastSaved() == 0) {
            cloudWork(CloudAction.SAVE_NOW, sessionToken, null, true);
            return;
        }
        finish(record == null && action == CloudAction.LOOK_UP ? R.string.backup_not_found : 0);
        if (candidate == null) resume();
    }

    private void cloudSave(DriveCloudStorage drive, DriveProfile profile, long expectedGeneration, boolean showConflict)
            throws IOException {
        String account = profile.id();
        boolean knownConflict = conflict();
        if (knownConflict && !showConflict) {
            main.post(() -> finish(R.string.backup_changed_elsewhere));
            return;
        }
        String priorId = state.getString("cloudFile", "");
        String pendingAccount = state.getString("cloudPendingAccount", state.getString("cloudAccount", ""));
        String pendingId = account.equals(pendingAccount) ? state.getString("cloudPendingId", "") : "";
        String revision = state.getString("cloudRevision", "");
        String pendingRevision = pendingId.isEmpty() ? "" : state.getString("cloudPendingRevision", "");
        DriveAppData.Record existing = drive.find();
        if (existing == null && !priorId.isEmpty()) existing = drive.get(priorId);
        if (existing == null && !pendingId.isEmpty()) existing = drive.get(pendingId);
        boolean changed = existing != null && !existing.revision.equals(revision) && !existing.revision.equals(pendingRevision);
        if (showConflict && (knownConflict || changed)) {
            DriveAppData.Record found = existing;
            main.post(() -> cloudFound(CloudAction.LOOK_UP, profile, found));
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
            if (!state.edit().putString("cloudPendingId", id).putString("cloudPendingRevision", header.revision)
                    .putString("cloudPendingAccount", account).commit()) {
                throw new IOException("Could not stage a cloud write");
            }
            DriveAppData.Record saved = existing == null ? drive.create(id, archive, header) : drive.write(existing, archive, header);
            main.post(() -> {
                SharedPreferences.Editor update = state.edit();
                storeVerifiedEmail(update, profile);
                rememberCloud(update, account, saved, generation != expectedGeneration);
                finish(R.string.backup_saved);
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
        rememberCloud(state.edit(), account, record, dirty);
    }

    private void rememberCloud(SharedPreferences.Editor update, String account, DriveAppData.Record record,
                               boolean dirty) {
        update.putString("cloudAccount", account).putString("cloudFile", record.id)
                .putString("cloudRevision", record.revision).putLong("lastSaved", record.savedAt)
                .putBoolean("dirty", dirty).remove("cloudAccessNeeded").remove("conflict").remove("driveDocumentSelected")
                .remove("cloudPendingId").remove("cloudPendingRevision").remove("cloudPendingAccount").apply();
    }

    private void storeVerifiedEmail(SharedPreferences.Editor editor, DriveProfile profile) {
        String email = profile.email().isEmpty() ? authorizationEmail() : profile.email();
        if (!email.isEmpty()) editor.putString("cloudProfileEmail", email).remove("cloudChosenEmail");
    }

    void createAndSave(Uri uri) {
        if (busy || candidate != null || !validDocument(uri)) return;
        startSave(uri, true, "", "");
    }

    private void startSave(Uri uri, boolean newFile, String previousRevision, String priorAttempt) {
        long expectedGeneration = generation;
        boolean driveDocument = documentDriveLinked();
        begin();
        worker.execute(() -> {
            BackupArchive.Header saved = null;
            int result = R.string.backup_write_failed;
            File staged = null;
            try {
                staged = File.createTempFile("backup-write-", ".zip", app.getCacheDir());
                BackupArchive.Header header = BackupArchive.write(app, staged);
                if (newFile && !driveDocument) {
                    files.takePersistableUriPermission(uri, READ | WRITE);
                } else if (!newFile) {
                    BackupArchive.Header remote = readHeader(uri);
                    if (!remote.revision.equals(previousRevision) && !remote.revision.equals(priorAttempt)) {
                        result = R.string.backup_changed_elsewhere;
                    }
                } else {
                    BackupArchive.Header remote = readInitialHeader(uri);
                    if (remote != null && !remote.revision.equals(priorAttempt)) {
                        result = R.string.backup_changed_elsewhere;
                    }
                }

                if (result != R.string.backup_changed_elsewhere) {
                    if ((!newFile || driveDocument) && !state.edit().putString("pending", header.revision).commit()) {
                        throw new IOException("Could not record a pending backup write");
                    }
                    try (InputStream input = Files.newInputStream(staged.toPath());
                         OutputStream output = files.openOutputStream(uri, "wt")) {
                        if (output == null) throw new IOException("Backup destination is unavailable");
                        BackupArchive.transfer(input, output, BackupArchive.FILE_LIMIT);
                    }
                    if (driveDocument && !readHeader(uri).revision.equals(header.revision)) {
                        throw new IOException("Drive document did not confirm the saved content");
                    }
                    saved = header;
                    result = R.string.backup_saved;
                }
            } catch (IOException | RuntimeException unavailable) {
                if (newFile && !driveDocument) releaseIfUnused(uri);
                if (driveDocument && (unavailable instanceof SecurityException
                        || unavailable instanceof java.io.FileNotFoundException)) result = R.string.backup_document_permission;
                android.util.Log.w("DriveBackups", "Backup write failed: " + unavailable.getClass().getSimpleName());
            } finally {
                if (staged != null) BackupArchive.discard(staged);
            }
            BackupArchive.Header success = saved;
            int status = result;
            main.post(() -> finishSave(uri, expectedGeneration, success, status));
        });
    }

    private BackupArchive.Header readInitialHeader(Uri uri) throws IOException {
        try (InputStream source = files.openInputStream(uri)) {
            if (source == null) throw new IOException("Backup document is unavailable");
            var buffered = new java.io.BufferedInputStream(source);
            buffered.mark(1);
            if (buffered.read() == -1) return null;
            buffered.reset();
            return BackupArchive.readHeader(buffered);
        }
    }

    private void finishSave(Uri uri, long savedGeneration, BackupArchive.Header saved, int status) {
        if (saved != null) {
            replaceLink(uri, saved);
            state.edit().putBoolean("dirty", generation != savedGeneration)
                    .putLong("lastSaved", System.currentTimeMillis()).apply();
        } else if (status == R.string.backup_changed_elsewhere) {
            state.edit().putBoolean("conflict", true).apply();
        } else if (status == R.string.backup_write_failed) {
            scheduleCloudRetry(CloudAction.SAVE);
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

        if (!applySnapshot(restored)) return;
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

    private boolean applySnapshot(BackupArchive.Restored restored) {
        applyingRestore = true;
        try {
            restored.data.restore(app);
            return true;
        } catch (IOException | RuntimeException failed) {
            worker.execute(() -> BackupArchive.discard(restored.folder));
            finish(R.string.backup_read_failed);
            return false;
        } finally {
            applyingRestore = false;
        }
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
        var edit = state.edit().putString("document", uri.toString()).putString("revision", header.revision)
                .putLong("lastSaved", header.savedAt).remove("pending").remove("conflict").remove("driveDocumentEmpty");
        if (isDriveDocument(uri)) edit.putBoolean("driveDocumentSelected", true);
        else edit.remove("driveDocumentSelected");
        edit.apply();
        if (!old.isEmpty()) releaseIfUnused(Uri.parse(old));
    }

    private void clearLink() {
        String old = state.getString("document", "");
        state.edit().remove("document").remove("revision").remove("lastSaved").remove("pending").remove("conflict")
                .remove("driveDocumentSelected").remove("driveDocumentEmpty").apply();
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
        if (status == R.string.backup_saved) state.edit().putLong(LOCAL_SAVE_AT, wallTime.getAsLong()).apply();
        Runnable completed = automaticCompletion;
        automaticCompletion = null;
        if (completed != null) {
            if (status != R.string.backup_saved && status != R.string.backup_drive_network && !retryAutomatic
                    && automaticGeneration == generation
                    && automaticSavePending()) {
                state.edit().putBoolean(AUTOMATIC_PAUSED, true).apply();
            }
            completed.run();
        }
        reconcileAutomaticSave();
        notifyObservers();
    }

    private void notifyObservers() {
        for (Runnable observer : new ArrayList<>(observers)) observer.run();
    }

    private static boolean validDocument(Uri uri) {
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }

    static boolean isDriveDocument(Uri uri) {
        if (!validDocument(uri)) return false;
        String authority = uri.getAuthority();
        return "com.google.android.apps.docs.storage".equals(authority)
                || "com.google.android.apps.docs.storage.legacy".equals(authority);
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
