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
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

final class AppUpdateInstall {
    enum State { IDLE, PERMISSION, DOWNLOADING, INSTALLING, CONFIRM, INVALID, DOWNLOAD_FAILED, FAILED, CANCELED, DONE }

    private static final long RECOVERY_WAIT_MS = 120_000;
    private static AppUpdateInstall instance;

    private final Context app;
    private final PackageManager packages;
    private final PackageInstaller installer;
    private final SharedPreferences preferences;
    private final Executor worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable observer;
    private State state = State.IDLE;
    private Intent confirmation;
    private boolean openedPermissionSettings;
    private boolean hidden;
    private GitHubReleases source;
    private GitHubReleases.Release release;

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
    boolean hidden() { return hidden; }
    void hide() { hidden = true; }
    void reveal() { hidden = false; }
    void observe(Runnable observer) { this.observer = observer; }
    void stopObserving(Runnable observer) { if (this.observer == observer) this.observer = null; }

    void start(GitHubReleases source, GitHubReleases.Release release) {
        if (state != State.IDLE) return;
        reveal();
        this.source = source;
        this.release = release;
        if (packages.canRequestPackageInstalls()) download();
        else report(State.PERMISSION);
    }

    void permissionSettingsOpened() { openedPermissionSettings = true; }

    void resumePermission() {
        if (!openedPermissionSettings || state != State.PERMISSION) return;
        openedPermissionSettings = false;
        if (packages.canRequestPackageInstalls()) download();
    }

    void recover() {
        int sessionId = trackedSession();
        if (state != State.IDLE || sessionId < 0) return;
        if (installer.getSessionInfo(sessionId) == null) {
            clearSession();
            return;
        }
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
                report(State.IDLE);
            }
            default -> { }
        }
    }

    boolean retry() {
        if (state != State.DOWNLOAD_FAILED && state != State.FAILED && state != State.CANCELED) return false;
        GitHubReleases previousSource = source;
        GitHubReleases.Release previousRelease = release;
        dismiss();
        if (previousRelease == null) return false;
        start(previousSource, previousRelease);
        return true;
    }

    Intent takeConfirmation() {
        if (state != State.CONFIRM) return null;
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
        if (sessionId >= 0) abandon(sessionId);
        clearSession();
        report(State.FAILED);
    }

    private void download() {
        GitHubReleases selectedSource = source;
        GitHubReleases.Release selectedRelease = release;
        report(State.DOWNLOADING);
        worker.execute(() -> {
            File archive = new File(app.getCacheDir(), "github-app-update.apk");
            try {
                try {
                    Files.deleteIfExists(archive.toPath());
                    selectedSource.download(selectedRelease, archive);
                } catch (IOException | RuntimeException failure) {
                    main.post(() -> report(State.DOWNLOAD_FAILED));
                    return;
                }
                if (!matches(archive, selectedRelease.version())) {
                    main.post(() -> report(State.INVALID));
                    return;
                }
                if (!packages.canRequestPackageInstalls()) {
                    main.post(() -> report(State.PERMISSION));
                    return;
                }
                int sessionId = stage(archive);
                main.post(() -> commit(sessionId));
            } catch (IOException | RuntimeException failure) {
                main.post(() -> report(State.FAILED));
            } finally {
                try {
                    Files.deleteIfExists(archive.toPath());
                } catch (IOException unavailable) {
                    android.util.Log.w("AppUpdateInstall", "Could not remove temporary APK");
                }
            }
        });
    }

    private boolean matches(File archive, String version) {
        try {
            return UpdateApk.matches(packages, app.getPackageName(), archive, version);
        } catch (PackageManager.NameNotFoundException | RuntimeException invalid) {
            return false;
        }
    }

    private int stage(File archive) throws IOException {
        var params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        params.setSize(archive.length());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        if (Build.VERSION.SDK_INT >= 33) params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE);
        int sessionId = installer.createSession(params);
        try {
            if (!preferences.edit().putInt("session", sessionId).commit()) {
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

    private void commit(int sessionId) {
        if (!packages.canRequestPackageInstalls()) {
            abandon(sessionId);
            clearSession();
            report(State.PERMISSION);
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
        } catch (IOException | RuntimeException failed) {
            abandon(sessionId);
            clearSession();
            report(State.FAILED);
        }
    }

    void onStatus(Intent result) {
        int sessionId = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        if (sessionId < 0 || sessionId != trackedSession() ||
                !Uri.fromParts("awqat-update", Integer.toString(sessionId), null).equals(result.getData())) return;
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            confirmation = Build.VERSION.SDK_INT >= 33
                    ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmation == null) confirmationUnavailable();
            else {
                preferences.edit().putBoolean("awaitingUser", true).apply();
                report(State.CONFIRM);
            }
            return;
        }
        clearSession();
        confirmation = null;
        if (status == PackageInstaller.STATUS_SUCCESS) report(State.DONE);
        else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) report(State.CANCELED);
        else report(State.FAILED);
    }

    private int trackedSession() { return preferences.getInt("session", -1); }
    private void clearSession() { preferences.edit().remove("session").remove("submitted").remove("awaitingUser").apply(); }

    private void abandon(int sessionId) {
        try {
            installer.abandonSession(sessionId);
        } catch (SecurityException | IllegalStateException unavailable) {
            android.util.Log.d("AppUpdateInstall", "Update session is no longer available");
        }
    }

    private void report(State next) {
        state = next;
        if (observer != null) observer.run();
    }
}
