package com.awqat.masjid;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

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
    private AlertDialog activeCheck;
    private boolean checkingInBackground;

    ReleaseActions(MainActivity activity, Consumer<AlertDialog> show) {
        this.activity = activity;
        this.show = show;
        String repository = activity.getString(R.string.github_repository);
        releases = GitHubReleases.isValidRepository(repository) ? new GitHubReleases(repository) : null;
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
            showUpdate(new UpdateResult(null, true));
        }
    }

    private static UpdateResult lookup(GitHubReleases source, String installed) {
        try {
            return new UpdateResult(source.latestVersionAfter(installed), false);
        } catch (IOException unavailable) {
            return new UpdateResult(null, true);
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
        if (result.version != null) {
            String version = "\u2066" + DisplayFormat.digits(result.version) + "\u2069";
            detail.setMessage(activity.getString(R.string.update_available, version))
                    .setPositiveButton(R.string.update_download, (dialog, which) ->
                            launch(new Intent(Intent.ACTION_VIEW, Uri.parse(releases.latestDownloadUrl())),
                                    R.string.update_browser_unavailable))
                    .setNegativeButton(android.R.string.cancel, null);
        } else if (result.unavailable) {
            detail.setMessage(R.string.update_failed)
                    .setPositiveButton(R.string.update_retry, (dialog, which) -> checkUpdate())
                    .setNegativeButton(android.R.string.cancel, null);
        } else {
            detail.setMessage(R.string.update_up_to_date).setPositiveButton(android.R.string.ok, null);
        }
        show.accept(detail.create());
    }

    private void launch(Intent intent, int error) {
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            activity.toast(activity.getString(error));
        }
    }

    private static final class UpdateResult {
        final String version;
        final boolean unavailable;

        UpdateResult(String version, boolean unavailable) {
            this.version = version;
            this.unavailable = unavailable;
        }
    }
}
