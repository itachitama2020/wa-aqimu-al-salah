package com.awqat.masjid;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

final class AppUpdateInstall {
    enum State { IDLE, CHECKING, PERMISSION, DOWNLOADING, INSTALLING, CONFIRM, INVALID, DOWNLOAD_FAILED, FAILED, CANCELED, DONE }

    private static final long RECOVERY_WAIT_MS = 120_000;
    private static AppUpdateInstall instance;

    private final Context app;
    private final PackageManager packages;
    private final PackageInstaller installer;
    private final SharedPreferences preferences;
    private final Executor worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable observer;
    private Runnable transferObserver;
    void observeTransfer(Runnable listener) { transferObserver = listener; }
    void stopObservingTransfer(Runnable listener) {
        if (transferObserver == listener) transferObserver = null;
    }
    private long downloaded;

    long downloadedBytes() { return downloaded; }
    long totalBytes() { return samples == null ? 0 : samples.size; }
    boolean incremental() { return release != null && totalBytes() < release.size(); }

    // Network callbacks are serialized by the download worker. Publish only useful samples.
    private final class Samples implements java.util.function.LongConsumer {
        private final long size;
        private long previous = -1;
        private long lastTime;

        Samples(long size) { this.size = size; }

        @Override public void accept(long bytes) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (bytes == previous || (previous > 0 && bytes > previous && bytes < size && now - lastTime < 250)) return;
            previous = bytes;
            lastTime = now;
            main.post(() -> {
                if (state != State.DOWNLOADING || samples != this || downloaded == bytes) return;
                downloaded = bytes;
                if (transferObserver != null) transferObserver.run();
                if (observer != null && !hidden) observer.run();
            });
        }
    }

    private Samples samples;
    private State state = State.IDLE;
    private int failureMessage;
    private Intent confirmation;
    private boolean openedPermissionSettings;
    private boolean hidden;
    private GitHubReleases source;
    private GitHubReleases.Release release;
    private AutomaticCheck automaticCheck;
    private boolean automaticPermission;

    static synchronized AppUpdateInstall get(Context context) {
        Context app = context.getApplicationContext();
        if (instance == null || instance.app != app) {
            instance = new AppUpdateInstall(app, Executors.newSingleThreadExecutor());
        }
        return instance;
    }

    AppUpdateInstall(Context app, Executor worker) {
        this.app = app;
        this.worker = worker;
        packages = app.getPackageManager();
        installer = packages.getPackageInstaller();
        preferences = app.getSharedPreferences("app_update_install", Context.MODE_PRIVATE);
    }

    State state() { return state; }
    int failureMessage() { return failureMessage; }
    String failedDownloadUrl() {
        return state == State.DOWNLOAD_FAILED && release != null ? release.downloadUrl().toExternalForm() : null;
    }
    boolean hidden() { return hidden; }
    void hide() { hidden = true; }
    void reveal() { hidden = false; }
    void observe(Runnable observer) {
        this.observer = observer;
        // A manual transfer can finish while the UI is paused and optional notices are disabled.
        if (state == State.CONFIRM && !preferences.getBoolean("automatic", false)) reveal();
    }
    void stopObserving(Runnable observer) { if (this.observer == observer) this.observer = null; }

    void start(GitHubReleases source, GitHubReleases.Release release) {
        if (state != State.IDLE) return;
        automaticPermission = false;
        reveal();
        this.source = source;
        this.release = release;
        if (packages.canRequestPackageInstalls()) download(null);
        else report(State.PERMISSION);
    }

    void permissionSettingsOpened() { openedPermissionSettings = true; }

    void resumePermission() {
        if (!openedPermissionSettings || state != State.PERMISSION) return;
        openedPermissionSettings = false;
        if (packages.canRequestPackageInstalls()) {
            automaticPermission = false;
            AppUpdateNotice.clear(app);
            download(null);
        }
    }

    boolean checkAutomatically(Runnable completed) {
        String repository = app.getString(R.string.github_repository);
        if (!GitHubReleases.isValidRepository(repository)) return false;
        return checkAutomatically(new GitHubReleases(repository), completed);
    }

    boolean checkAutomatically(GitHubReleases github, Runnable completed) {
        if (!AutoUpdateJob.checksEnabled(app)) return false;
        if (state == State.PERMISSION && automaticPermission && hidden) dismiss();
        recover();
        if (state != State.IDLE) return false;
        AutomaticCheck run = new AutomaticCheck(completed);
        automaticCheck = run;
        hide();
        report(State.CHECKING);
        worker.execute(() -> {
            GitHubReleases.Release newest = null;
            try {
                if (!run.stopped && AutoUpdateJob.checksEnabled(app)) {
                    String version = packages.getPackageInfo(app.getPackageName(), 0).versionName;
                    newest = github.latestReleaseAfter(version);
                }
            } catch (IOException | PackageManager.NameNotFoundException | RuntimeException unavailable) {
                android.util.Log.d("AppUpdateInstall", "Scheduled update check could not complete");
            }
            GitHubReleases.Release found = newest;
            main.post(() -> {
                if (found != null && !run.stopped) AppUpdateNotice.showAvailability(app, found.version());
                if (found == null || !automaticAllowed(run)) {
                    finishAutomatic(run, State.IDLE);
                    return;
                }
                source = github;
                release = found;
                if (packages.canRequestPackageInstalls()) download(run);
                else automaticPermissionRequired(run);
            });
        });
        return true;
    }

    void cancelAutomaticCheck() {
        if (automaticCheck != null) automaticCheck.stopped = true;
    }

    void disableAutomatic() {
        if (state != State.CHECKING || !AutoUpdateJob.alertsEnabled(app)) cancelAutomaticCheck();
        if (state == State.PERMISSION && automaticPermission) dismiss();
        if (state == State.CONFIRM && preferences.getBoolean("automatic", false)) {
            int sessionId = trackedSession();
            if (sessionId >= 0) abandon(sessionId);
            clearSession();
            confirmation = null;
            report(State.IDLE);
        }
        AppUpdateNotice.clear(app);
    }

    void recover() {
        int sessionId = trackedSession();
        if (state != State.IDLE || sessionId < 0) return;
        if (installer.getSessionInfo(sessionId) == null) {
            clearSession();
            return;
        }
        if (preferences.getBoolean("automatic", false)) hide();
        if (!preferences.getBoolean("submitted", false) || preferences.getBoolean("awaitingUser", false)) {
            confirmationUnavailable();
            return;
        }
        report(State.INSTALLING);
        main.postDelayed(() -> {
            if (state == State.INSTALLING && trackedSession() == sessionId) confirmationUnavailable();
        }, RECOVERY_WAIT_MS);
    }

    void dismiss() {
        switch (state) {
            case PERMISSION, INVALID, DOWNLOAD_FAILED, FAILED, CANCELED, DONE -> {
                release = null;
                source = null;
                openedPermissionSettings = false;
                automaticPermission = false;
                report(State.IDLE);
            }
            default -> { }
        }
    }

    boolean retry() {
        if (state != State.DOWNLOAD_FAILED && state != State.FAILED && state != State.CANCELED) return false;
        GitHubReleases previousSource = source;
        GitHubReleases.Release previousRelease = release;
        boolean refreshRelease = failureMessage == R.string.update_release_unavailable;
        dismiss();
        if (previousRelease == null || refreshRelease) return false;
        start(previousSource, previousRelease);
        return true;
    }

    Intent takeConfirmation() {
        if (state != State.CONFIRM) return null;
        AppUpdateNotice.clear(app);
        Intent result = confirmation;
        confirmation = null;
        report(State.INSTALLING);
        return result;
    }

    void confirmationLaunched() {
        if (state == State.INSTALLING) preferences.edit().remove("awaitingUser").apply();
    }

    void confirmationUnavailable() {
        int sessionId = trackedSession();
        boolean background = hidden && preferences.getBoolean("automatic", false);
        if (sessionId >= 0) abandon(sessionId);
        clearSession();
        report(background ? State.IDLE : State.FAILED);
    }

    private void download(AutomaticCheck run) {
        GitHubReleases selectedSource = source;
        GitHubReleases.Release selectedRelease = release;
        downloaded = 0;
        Samples current = new Samples(selectedRelease.transferSize());
        samples = current;
        report(State.DOWNLOADING);
        // Scheduled transfers already run under AutoUpdateJob. Only user actions may start this service.
        if (run == null) {
            AppUpdateNotice.clearAvailability(app);
            UpdateTransferService.begin(app);
        }
        worker.execute(() -> {
            File archive = new File(app.getCacheDir(), "github-app-update.apk");
            try {
                if (!automaticAllowed(run)) {
                    main.post(() -> finishAutomatic(run, State.IDLE));
                    return;
                }
                try {
                    Files.deleteIfExists(archive.toPath());
                    Samples full = new Samples(selectedRelease.size());
                    selectedSource.downloadUpdate(selectedRelease, new File(app.getApplicationInfo().sourceDir),
                            archive, () -> automaticAllowed(run), current, full, () -> main.post(() -> {
                                if (samples != current) return;
                                samples = full;
                                downloaded = 0;
                                if (transferObserver != null) transferObserver.run();
                                if (observer != null && !hidden) observer.run();
                            }));
                } catch (IOException | RuntimeException failure) {
                    // Network exceptions can include temporary signed download URLs in their messages.
                    android.util.Log.w("AppUpdateInstall", "Update download failed: " + failure.getClass().getSimpleName());
                    State next = failure instanceof GitHubReleases.RequestFailure request
                            && request.reason == GitHubReleases.Failure.INTEGRITY ? State.INVALID : State.DOWNLOAD_FAILED;
                    main.post(() -> reportFailure(run, next, networkFailure(failure, R.string.update_download_failed)));
                    return;
                }
                if (!automaticAllowed(run)) {
                    main.post(() -> finishAutomatic(run, State.IDLE));
                    return;
                }
                int verificationFailure = verificationFailure(archive, selectedRelease.version());
                if (verificationFailure != 0) {
                    main.post(() -> reportFailure(run, State.INVALID, verificationFailure));
                    return;
                }
                if (!packages.canRequestPackageInstalls()) {
                    main.post(() -> automaticPermissionRequired(run));
                    return;
                }
                int sessionId = stage(archive, run != null);
                main.post(() -> commit(sessionId, run));
            } catch (IOException | RuntimeException failure) {
                main.post(() -> finishAutomatic(run, State.FAILED));
            } finally {
                try {
                    Files.deleteIfExists(archive.toPath());
                } catch (IOException unavailable) {
                    android.util.Log.w("AppUpdateInstall", "Could not remove temporary APK");
                }
            }
        });
    }

    private int verificationFailure(File archive, String version) {
        try {
            return switch (UpdateApk.verify(packages, app.getPackageName(), archive, version)) {
                case VALID -> 0;
                case VERSION -> R.string.update_version_invalid;
                case SIGNATURE -> R.string.update_signature_invalid;
                case PACKAGE -> R.string.update_install_invalid;
            };
        } catch (PackageManager.NameNotFoundException | RuntimeException invalid) {
            return R.string.update_install_invalid;
        }
    }

    static int networkFailure(Throwable failure, int fallback) {
        if (failure instanceof GitHubReleases.RequestFailure request) {
            return switch (request.reason) {
                case RATE_LIMIT -> R.string.update_rate_limited;
                case UNAVAILABLE -> R.string.update_release_unavailable;
                case RESPONSE -> R.string.update_server_failed;
                case STORAGE -> R.string.update_storage_failed;
                case INTEGRITY -> R.string.update_integrity_invalid;
            };
        }
        if (failure instanceof InterruptedIOException) return R.string.update_connection_timeout;
        if (failure instanceof EOFException) return R.string.update_download_incomplete;
        return fallback;
    }

    private int stage(File archive, boolean automatic) throws IOException {
        var params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        params.setSize(archive.length());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        if (Build.VERSION.SDK_INT >= 33) params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE);
        int sessionId = installer.createSession(params);
        try {
            if (!preferences.edit().putInt("session", sessionId).putBoolean("automatic", automatic).commit()) {
                throw new IOException("Could not track update session");
            }
            try (PackageInstaller.Session session = installer.openSession(sessionId);
                 OutputStream output = session.openWrite("base.apk", 0, archive.length())) {
                Files.copy(archive.toPath(), output);
                session.fsync(output);
            }
        } catch (IOException | RuntimeException failed) {
            abandon(sessionId);
            clearSession();
            throw failed;
        }
        return sessionId;
    }

    private void commit(int sessionId, AutomaticCheck run) {
        if (!automaticAllowed(run)) {
            abandon(sessionId);
            clearSession();
            finishAutomatic(run, State.IDLE);
            return;
        }
        if (!packages.canRequestPackageInstalls()) {
            abandon(sessionId);
            clearSession();
            automaticPermissionRequired(run);
            return;
        }
        try (PackageInstaller.Session session = installer.openSession(sessionId)) {
            if (!preferences.edit().putBoolean("submitted", true).commit()) {
                throw new IOException("Could not track submitted update session");
            }
            Intent result = new Intent(app, UpdateInstallReceiver.class)
                    .setData(Uri.fromParts("awqat-update", Integer.toString(sessionId), null));
            // PackageInstaller adds status extras to this explicit, app-private callback.
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            PendingIntent callback = PendingIntent.getBroadcast(app, sessionId, result, flags);
            report(State.INSTALLING);
            session.commit(callback.getIntentSender());
            if (run != null) finishAutomatic(run, State.INSTALLING);
        } catch (IOException | RuntimeException failed) {
            abandon(sessionId);
            clearSession();
            finishAutomatic(run, State.FAILED);
        }
    }

    void onStatus(Intent result) {
        int sessionId = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        if (sessionId < 0 || sessionId != trackedSession() ||
                !Uri.fromParts("awqat-update", Integer.toString(sessionId), null).equals(result.getData())) return;
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        boolean automatic = preferences.getBoolean("automatic", false);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (automatic && !AutoUpdateJob.enabled(app)) {
                abandon(sessionId);
                clearSession();
                confirmation = null;
                AppUpdateNotice.clear(app);
                report(State.IDLE);
                return;
            }
            confirmation = Build.VERSION.SDK_INT >= 33
                    ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmation == null) confirmationUnavailable();
            else {
                preferences.edit().putBoolean("awaitingUser", true).apply();
                if (automatic || hidden || observer == null) {
                    if (automatic) hide();
                    else if (observer != null) reveal();
                    AppUpdateNotice.show(app, R.string.update_auto_confirmation);
                }
                report(State.CONFIRM);
            }
            return;
        }
        clearSession();
        confirmation = null;
        if (automatic) {
            AppUpdateNotice.clear(app);
            report(State.IDLE);
        } else if (status == PackageInstaller.STATUS_SUCCESS) report(State.DONE);
        else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) report(State.CANCELED);
        else reportFailure(null, State.FAILED, switch (status) {
            case PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.update_storage_failed;
            case PackageInstaller.STATUS_FAILURE_BLOCKED -> R.string.update_install_blocked;
            case PackageInstaller.STATUS_FAILURE_CONFLICT -> R.string.update_install_conflict;
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.update_install_incompatible;
            case PackageInstaller.STATUS_FAILURE_INVALID -> R.string.update_install_invalid;
            default -> R.string.update_install_failed;
        });
    }

    private boolean automaticAllowed(AutomaticCheck run) {
        return run == null || (!run.stopped && AutoUpdateJob.enabled(app));
    }

    private void automaticPermissionRequired(AutomaticCheck run) {
        if (run != null && automaticAllowed(run)) {
            automaticPermission = true;
            AppUpdateNotice.show(app, R.string.update_auto_permission);
        }
        finishAutomatic(run, State.PERMISSION);
    }

    private void finishAutomatic(AutomaticCheck run, State next) {
        if (run == null) {
            report(next);
            return;
        }
        if (automaticCheck != run) return;
        automaticCheck = null;
        if (next == State.INSTALLING || automaticAllowed(run) && (next == State.PERMISSION || !hidden)) report(next);
        else report(State.IDLE);
        run.completed.run();
    }

    private int trackedSession() { return preferences.getInt("session", -1); }
    private void clearSession() {
        preferences.edit().remove("session").remove("submitted").remove("awaitingUser").remove("automatic").apply();
    }

    private void abandon(int sessionId) {
        try {
            installer.abandonSession(sessionId);
        } catch (SecurityException | IllegalStateException unavailable) {
            android.util.Log.d("AppUpdateInstall", "Update session is no longer available");
        }
    }

    private void report(State next) {
        if (next != State.DOWNLOAD_FAILED && next != State.FAILED && next != State.INVALID) failureMessage = 0;
        state = next;
        if (transferObserver != null) transferObserver.run();
        if (observer != null) observer.run();
    }

    private void reportFailure(AutomaticCheck run, State next, int message) {
        failureMessage = message;
        finishAutomatic(run, next);
    }

    private static final class AutomaticCheck {
        final Runnable completed;
        volatile boolean stopped;

        AutomaticCheck(Runnable completed) { this.completed = completed; }
    }
}
