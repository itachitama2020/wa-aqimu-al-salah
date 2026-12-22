package com.awqat.masjid;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class ReleaseActions {
    private static final ExecutorService LOOKUPS = new ThreadPoolExecutor(0, 2, 20, TimeUnit.SECONDS,
            new SynchronousQueue<>());

    private final MainActivity activity;
    private final Consumer<AlertDialog> show;
    private final GitHubReleases releases;
    private final AppUpdateInstall install;
    private final Runnable installObserver = this::showInstall;
    private AlertDialog activeCheck;
    private AlertDialog installDialog;
    private UpdateProgressView progress;
    private AppUpdateInstall.State displayed;
    private boolean checkingInBackground;

    ReleaseActions(MainActivity activity, Consumer<AlertDialog> show) {
        this.activity = activity;
        this.show = show;
        String repository = activity.getString(R.string.github_repository);
        releases = GitHubReleases.isValidRepository(repository) ? new GitHubReleases(repository) : null;
        install = AppUpdateInstall.get(activity);
    }

    void share() {
        String[] options = {
            activity.getString(R.string.share_installer),
            activity.getString(R.string.share_latest_link),
            activity.getString(R.string.share_source_link)
        };
        show.accept(new AlertDialog.Builder(activity).setTitle(R.string.share_app)
                .setItems(options, (dialog, choice) -> {
                    switch (choice) {
                        case 0 -> shareInstaller();
                        case 1 -> shareLink(releases == null ? null : releases.latestDownloadUrl(), R.string.share_latest_link);
                        case 2 -> shareLink(releases == null ? null : releases.projectUrl(), R.string.share_source_link);
                    }
                }).setNegativeButton(android.R.string.cancel, null).create());
    }

    private void shareInstaller() {
        Intent share = InstalledApkShare.sendIntent(activity);
        if (share == null) {
            activity.toast(activity.getString(R.string.share_app_unavailable));
            return;
        }
        launch(Intent.createChooser(share, activity.getString(R.string.share_installer)),
                R.string.share_app_no_receiver);
    }

    private void shareLink(String url, int label) {
        if (url == null) {
            activity.toast(activity.getString(R.string.release_link_unavailable));
            return;
        }
        Intent share = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, url);
        launch(Intent.createChooser(share, activity.getString(label)),
                R.string.share_link_no_receiver);
    }

    void openSource() {
        if (releases == null) {
            activity.toast(activity.getString(R.string.release_link_unavailable));
            return;
        }
        launch(new Intent(Intent.ACTION_VIEW, Uri.parse(releases.projectUrl())), R.string.source_browser_unavailable);
    }

    void checkUpdate() {
        AppUpdateNotice.clear(activity);
        if (install.state() != AppUpdateInstall.State.IDLE) {
            install.reveal();
            showInstall();
            return;
        }
        if (releases == null) {
            activity.toast(activity.getString(R.string.release_link_unavailable));
            return;
        }
        if (activeCheck != null && activeCheck.isShowing()) return;
        String installed;
        try {
            installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException unavailable) {
            activity.toast(activity.getString(R.string.update_failed));
            return;
        }

        activeCheck = new AlertDialog.Builder(activity).setTitle(R.string.update_title)
                .setMessage(R.string.update_checking).setNegativeButton(android.R.string.cancel, null).create();
        show.accept(activeCheck);
        if (checkingInBackground) return;

        WeakReference<ReleaseActions> screen = new WeakReference<>(this);
        GitHubReleases source = releases;
        checkingInBackground = true;
        try {
            LOOKUPS.execute(() -> {
                UpdateResult result = lookup(source, installed);
                ReleaseActions current = screen.get();
                if (current != null) current.activity.runOnUiThread(() -> current.showUpdate(result));
            });
        } catch (RejectedExecutionException busy) {
            showUpdate(new UpdateResult(null, R.string.update_failed));
        }
    }

    private static UpdateResult lookup(GitHubReleases source, String installed) {
        try {
            return new UpdateResult(source.latestReleaseAfter(installed), 0);
        } catch (IOException | RuntimeException unavailable) {
            return new UpdateResult(null, AppUpdateInstall.networkFailure(unavailable, R.string.update_failed));
        }
    }

    private void showUpdate(UpdateResult result) {
        checkingInBackground = false;
        AlertDialog checking = activeCheck;
        activeCheck = null;
        if (activity.isDestroyed() || activity.isFinishing() || checking == null || !checking.isShowing()) return;
        checking.dismiss();
        AlertDialog.Builder detail = new AlertDialog.Builder(activity).setTitle(R.string.update_title)
                .setNeutralButton(R.string.source_code, (dialog, which) -> openSource());
        if (result.release != null) {
            String version = "\u2066" + DisplayFormat.releaseLabel(result.release.version()) + "\u2069";
            detail.setMessage(activity.getString(R.string.update_available, version))
                    .setPositiveButton(R.string.update_install_now, (dialog, which) -> install.start(releases, result.release))
                    .setNegativeButton(android.R.string.cancel, null);
        } else if (result.failureMessage != 0) {
            detail.setMessage(result.failureMessage)
                    .setPositiveButton(R.string.update_retry, (dialog, which) -> checkUpdate())
                    .setNeutralButton(R.string.update_download_browser,
                            (dialog, which) -> openUpdateDownload(releases.latestDownloadUrl()))
                    .setNegativeButton(android.R.string.cancel, null);
        } else {
            detail.setMessage(R.string.update_up_to_date).setPositiveButton(android.R.string.ok, null);
        }
        showUpdateDialog(detail.create());
    }

    void resumeInstall() {
        AutoUpdateJob.ensureScheduled(activity);
        install.observe(installObserver);
        install.recover();
        install.resumePermission();
        showInstall();
    }

    void pauseInstall() { install.stopObserving(installObserver); }

    void setReleaseAlerts(boolean enabled) {
        if (!AutoUpdateJob.setAlertsEnabled(activity, enabled)) {
            activity.toast(activity.getString(R.string.update_auto_schedule_failed));
        }
        if (enabled && !activity.notificationsAllowed()) activity.requestNotifications();
    }

    void setAutomatic(boolean enabled) {
        if (!AutoUpdateJob.setEnabled(activity, enabled)) {
            activity.toast(activity.getString(R.string.update_auto_schedule_failed));
        }
        if (!enabled) {
            install.disableAutomatic();
        } else if (AutoUpdateJob.enabled(activity) && !activity.getPackageManager().canRequestPackageInstalls()) {
            showUpdateDialog(new AlertDialog.Builder(activity).setTitle(R.string.update_title)
                    .setMessage(R.string.update_install_permission)
                    .setPositiveButton(R.string.update_open_settings, (dialog, which) -> openInstallSettings())
                    .setNegativeButton(R.string.update_auto_later, null).create());
        }
    }

    private void showInstall() {
        if (activity.isDestroyed() || activity.isFinishing()) return;
        AppUpdateInstall.State state = install.state();
        if (!install.hidden() && state == displayed && installDialog != null && installDialog.isShowing()) {
            if (progress != null) progress.update(install.downloadedBytes(), install.totalBytes(), install.incremental());
            return;
        }
        progress = null;
        if (installDialog != null) {
            installDialog.dismiss();
            installDialog = null;
        }
        displayed = state;
        if (state == AppUpdateInstall.State.IDLE || install.hidden()) return;
        if (state == AppUpdateInstall.State.CONFIRM) {
            Intent confirmation = install.takeConfirmation();
            if (confirmation != null) {
                try {
                    activity.startActivity(confirmation);
                    install.confirmationLaunched();
                } catch (ActivityNotFoundException | SecurityException unavailable) {
                    install.confirmationUnavailable();
                }
            }
            return;
        }
        AlertDialog.Builder detail = new AlertDialog.Builder(activity).setTitle(R.string.update_title);
        switch (state) {
            case PERMISSION -> detail.setMessage(R.string.update_install_permission)
                    .setPositiveButton(R.string.update_open_settings, (dialog, which) -> openInstallSettings())
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> install.dismiss())
                    .setOnCancelListener(dialog -> install.dismiss());
            case CHECKING, DOWNLOADING, INSTALLING -> {
                if (state == AppUpdateInstall.State.DOWNLOADING) {
                    progress = new UpdateProgressView(activity, install.totalBytes());
                    progress.update(install.downloadedBytes(), install.totalBytes(), install.incremental());
                    detail.setView(progress);
                } else {
                    detail.setMessage(state == AppUpdateInstall.State.CHECKING
                            ? R.string.update_checking : R.string.update_install_working);
                }
                detail.setNegativeButton(state == AppUpdateInstall.State.DOWNLOADING
                        ? R.string.update_background : R.string.update_hide, (dialog, which) -> install.hide())
                        .setOnCancelListener(dialog -> install.hide());
            }
            case INVALID, DONE -> detail.setMessage(state == AppUpdateInstall.State.INVALID
                            ? R.string.update_install_invalid : R.string.update_install_done)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> install.dismiss())
                    .setOnCancelListener(dialog -> install.dismiss());
            case DOWNLOAD_FAILED, FAILED, CANCELED -> detail.setMessage(switch (state) {
                        case DOWNLOAD_FAILED -> R.string.update_download_failed;
                        case FAILED -> R.string.update_install_failed;
                        default -> R.string.update_install_canceled;
                    })
                    .setPositiveButton(R.string.update_retry, (dialog, which) -> {
                        if (!install.retry()) checkUpdate();
                    })
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> install.dismiss())
                    .setOnCancelListener(dialog -> install.dismiss());
            default -> { return; }
        }
        if (install.failureMessage() != 0) detail.setMessage(install.failureMessage());
        String browserDownload = install.failedDownloadUrl();
        if (browserDownload != null) {
            detail.setNeutralButton(R.string.update_download_browser, null);
        }
        installDialog = detail.create();
        showUpdateDialog(installDialog);
        if (browserDownload != null) {
            installDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> openUpdateDownload(browserDownload));
        }
    }

    private void showUpdateDialog(AlertDialog dialog) {
        show.accept(dialog);
        for (int action : new int[]{AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            var button = dialog.getButton(action);
            if (button != null) button.setMinHeight(activity.ui.dp(Ui.TOUCH_TARGET_DP));
        }
    }

    private void openInstallSettings() {
        Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", activity.getPackageName(), null));
        try {
            activity.startActivity(settings);
            install.permissionSettingsOpened();
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            install.dismiss();
            activity.toast(activity.getString(R.string.update_install_settings_unavailable));
        }
    }

    private void openUpdateDownload(String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            install.dismiss();
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            activity.toast(activity.getString(R.string.update_browser_unavailable));
        }
    }

    private void launch(Intent intent, int error) {
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            activity.toast(activity.getString(error));
        }
    }

    private record UpdateResult(GitHubReleases.Release release, int failureMessage) {}
}
