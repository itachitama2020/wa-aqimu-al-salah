package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AppUpdateInstallTest {
    private Context app;
    private final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
    private AppUpdateInstall install;
    private GitHubReleases releases;
    private GitHubReleases.Release release;

    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        var packages = shadowOf(app.getPackageManager());
        var installed = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
        installed.versionName = "1.0.44";
        packages.installPackage(installed);
        AutoUpdateJob.setEnabled(app, false);
        app.getSharedPreferences("app_update_install", Context.MODE_PRIVATE).edit().clear().commit();
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(false);
        install = new AppUpdateInstall(app, jobs::add);
        releases = new GitHubReleases("owner/project");
        // The repository rejects this destination before it opens any connection.
        release = new GitHubReleases.Release("9.0.0", new URL("https://example.test/update.apk"), 100);
    }

    @Test public void progressTracksBytesAndDistinguishesVerification() {
        var panel = new UpdateProgressView(app, 7621393);
        var bar = (android.widget.ProgressBar) panel.getChildAt(2);
        var status = (android.widget.TextView) panel.getChildAt(0);
        panel.update(1284096);
        assertEquals(168, bar.getProgress());
        assertEquals(app.getString(R.string.update_install_downloading), status.getText().toString());
        panel.update(0);
        assertEquals(0, bar.getProgress());
        panel.update(7621393);
        assertEquals(bar.getMax(), bar.getProgress());
        assertEquals(app.getString(R.string.update_verifying), status.getText().toString());
    }

    @Test public void foregroundTransferFollowsHiddenDownloadAndStopsOnFailure() {
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
        var prior = AppUpdateInstall.get(app);
        var service = org.robolectric.Robolectric.buildService(UpdateTransferService.class).create();
        try {
            org.robolectric.util.ReflectionHelpers.setStaticField(AppUpdateInstall.class, "instance", install);
            install.start(releases, release);
            install.hide();
            Intent started = shadowOf((android.app.Application) app).getNextStartedService();
            assertEquals(UpdateTransferService.class.getName(), started.getComponent().getClassName());
            service.get().onStartCommand(started, 0, 1);
            var manager = app.getSystemService(NotificationManager.class);
            var notification = shadowOf(manager).getNotification(UpdateTransferService.ID);
            assertEquals(0, notification.extras.getInt(Notification.EXTRA_PROGRESS));
            assertEquals(AppUpdateNotice.ACTION_OPEN, shadowOf(notification.contentIntent).getSavedIntent().getAction());
            assertNull(manager.getNotificationChannel(notification.getChannelId()).getSound());
            jobs.remove().run();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(shadowOf(service.get()).isStoppedBySelf());
            assertNull(shadowOf(manager).getNotification(UpdateTransferService.ID));
        } finally {
            service.destroy();
            org.robolectric.util.ReflectionHelpers.setStaticField(AppUpdateInstall.class, "instance", prior);
        }
    }

    @Test public void hiddenTransferRetainsProgressWithoutRestarting() throws Exception {
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
        var asset = new GitHubReleases.Release("9.0.0", new URL(
                "https://github.com/owner/project/releases/download/v9.0.0/wa-aqimu-al-salah.apk"), 100);
        var client = new GitHubReleases("owner/project", url -> new HttpURLConnection(url) {
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public int getResponseCode() { return HTTP_OK; }
            @Override public InputStream getInputStream() {
                return new ByteArrayInputStream(new byte[100]) {
                    @Override public int read(byte[] bytes, int off, int len) {
                        if (pos == 40) {
                            shadowOf(Looper.getMainLooper()).idle();
                            assertTrue(install.hidden());
                            assertEquals(40, install.downloadedBytes());
                            install.reveal();
                            assertEquals(100, install.totalBytes());
                            assertEquals(AppUpdateInstall.State.DOWNLOADING, install.state());
                            install.start(releases, release);
                            assertTrue(jobs.isEmpty());
                        }
                        return super.read(bytes, off, pos == 0 ? 40 : len);
                    }
                };
            }
        });
        install.start(client, asset);
        install.hide();
        jobs.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(install.hidden());
        assertEquals(100, install.downloadedBytes());
        assertEquals(AppUpdateInstall.State.INVALID, install.state());
    }

    @Test public void permissionReturnRechecksTheGrantAndStartsExactlyOnce() {
        install.start(releases, release);
        assertEquals(AppUpdateInstall.State.PERMISSION, install.state());
        assertTrue(jobs.isEmpty());

        install.permissionSettingsOpened();
        install.resumePermission();
        assertEquals(AppUpdateInstall.State.PERMISSION, install.state());
        assertTrue(jobs.isEmpty());

        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
        install.resumePermission();
        assertTrue(jobs.isEmpty());
        install.permissionSettingsOpened();
        install.resumePermission();
        install.start(releases, release);
        assertEquals(AppUpdateInstall.State.DOWNLOADING, install.state());
        assertEquals(1, jobs.size());
    }

    @Test public void failedDownloadDeletesTheTemporaryFileAndCanRetry() throws Exception {
        File temporary = new File(app.getCacheDir(), "github-app-update.apk");
        assertTrue(temporary.createNewFile());
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
        install.start(releases, release);
        install.hide();
        jobs.remove().run();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(AppUpdateInstall.State.DOWNLOAD_FAILED, install.state());
        assertFalse(temporary.exists());
        assertTrue(install.hidden());
        assertTrue(install.retry());
        assertFalse(install.hidden());
        assertEquals(1, jobs.size());
    }

    @Test public void removedAssetRequestsFreshMetadataWhenTheUserRetries() throws Exception {
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
        var github = new GitHubReleases("owner/project", url -> new HttpURLConnection(url) {
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public int getResponseCode() { return HTTP_NOT_FOUND; }
        });
        var selected = new GitHubReleases.Release("9.0.0",
                new URL(github.releasesUrl() + "/download/v9.0.0/" + GitHubReleases.APK_ASSET), 100);
        install.start(github, selected);
        jobs.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(AppUpdateInstall.State.DOWNLOAD_FAILED, install.state());
        assertEquals(R.string.update_release_unavailable, install.failureMessage());
        assertFalse(install.retry());
        assertEquals(AppUpdateInstall.State.IDLE, install.state());
        assertEquals(0, install.failureMessage());
        assertTrue(jobs.isEmpty());
    }

    @Test public void systemStorageAndPolicyRejectionsHaveSpecificMessages() {
        var preferences = app.getSharedPreferences("app_update_install", Context.MODE_PRIVATE);
        preferences.edit().putInt("session", 41).commit();
        install.onStatus(result(41, PackageInstaller.STATUS_FAILURE_STORAGE));
        assertEquals(AppUpdateInstall.State.FAILED, install.state());
        assertEquals(R.string.update_storage_failed, install.failureMessage());
        install.dismiss();
        preferences.edit().putInt("session", 42).commit();
        install.onStatus(result(42, PackageInstaller.STATUS_FAILURE_BLOCKED));
        assertEquals(AppUpdateInstall.State.FAILED, install.state());
        assertEquals(R.string.update_install_blocked, install.failureMessage());
    }

    @Test public void confirmationAndFinalStatusBelongOnlyToTheTrackedSession() {
        app.getSharedPreferences("app_update_install", Context.MODE_PRIVATE).edit().putInt("session", 41).commit();
        install.onStatus(result(42, PackageInstaller.STATUS_SUCCESS));
        assertEquals(AppUpdateInstall.State.IDLE, install.state());
        install.onStatus(result(41, PackageInstaller.STATUS_SUCCESS).setData(Uri.parse("awqat-update:42")));
        assertEquals(AppUpdateInstall.State.IDLE, install.state());

        Intent consent = new Intent("test.confirm");
        install.onStatus(result(41, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, consent));
        assertEquals(AppUpdateInstall.State.CONFIRM, install.state());
        assertSame(consent, install.takeConfirmation());
        assertEquals(AppUpdateInstall.State.INSTALLING, install.state());
        assertNull(install.takeConfirmation());
        var saved = app.getSharedPreferences("app_update_install", Context.MODE_PRIVATE);
        assertTrue(saved.getBoolean("awaitingUser", false));
        install.confirmationLaunched();
        assertFalse(saved.getBoolean("awaitingUser", false));

        install.onStatus(result(41, PackageInstaller.STATUS_FAILURE_ABORTED));
        assertEquals(AppUpdateInstall.State.CANCELED, install.state());
        install.onStatus(result(41, PackageInstaller.STATUS_SUCCESS));
        assertEquals(AppUpdateInstall.State.CANCELED, install.state());
    }

    @Test public void scheduledChecksStayHiddenAndStopAfterOptOut() {
        var completions = new java.util.concurrent.atomic.AtomicInteger();
        assertFalse(install.checkAutomatically(completions::incrementAndGet));
        assertTrue(jobs.isEmpty());
        assertTrue(AutoUpdateJob.setEnabled(app, true));
        assertTrue(install.checkAutomatically(completions::incrementAndGet));
        assertFalse(install.checkAutomatically(completions::incrementAndGet));
        assertEquals(AppUpdateInstall.State.CHECKING, install.state());
        assertTrue(install.hidden());
        assertEquals(1, jobs.size());

        AutoUpdateJob.setEnabled(app, false);
        install.disableAutomatic();
        jobs.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(AppUpdateInstall.State.IDLE, install.state());
        assertEquals(1, completions.get());
    }

    @Test public void hiddenManualConfirmationReturnsWhenScreenResumesWithoutExtraNotices() {
        app.getSharedPreferences("app_update_install", Context.MODE_PRIVATE).edit()
                .putInt("session", 58).putBoolean("automatic", false).commit();
        install.hide();
        Intent confirm = new Intent("test.confirm");
        install.onStatus(result(58, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirm));
        assertTrue(install.hidden());
        install.observe(() -> {});
        assertFalse(install.hidden());
        assertSame(confirm, install.takeConfirmation());
    }

    @Test public void automaticConfirmationWaitsForTheUserAndIsDiscardedOnOptOut() {
        assertTrue(AutoUpdateJob.setEnabled(app, true));
        var preferences = app.getSharedPreferences("app_update_install", Context.MODE_PRIVATE);
        preferences.edit().putInt("session", 54).putBoolean("automatic", true).commit();
        install.onStatus(result(54, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, new Intent("test.confirm")));
        assertEquals(AppUpdateInstall.State.CONFIRM, install.state());
        assertTrue(install.hidden());

        AutoUpdateJob.setEnabled(app, false);
        install.disableAutomatic();
        assertFalse(preferences.contains("session"));
        assertEquals(AppUpdateInstall.State.IDLE, install.state());
        assertNull(install.takeConfirmation());
    }

    @Test public void alertsOnlyLookupPostsOncePerVersionAndNeverStartsInstallation() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        var manager = app.getSystemService(NotificationManager.class);
        assertFalse(PrayerNotifications.extraNoticesEnabled(app));
        assertTrue(AutoUpdateJob.setAlertsEnabled(app, true));
        var github = availableVersion("9.0.0");
        runScheduledCheck(github);
        assertEquals(AppUpdateInstall.State.IDLE, install.state());
        assertTrue(jobs.isEmpty());
        assertEquals(1, manager.getActiveNotifications().length);
        var notice = manager.getActiveNotifications()[0].getNotification();
        assertEquals(L10n.localized(app).getString(R.string.update_release_title),
                notice.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertEquals(AppUpdateNotice.ACTION_OPEN, shadowOf(notice.contentIntent).getSavedIntent().getAction());
        AlertScheduler.clearExtraNotices(app);
        assertEquals(1, manager.getActiveNotifications().length);

        manager.cancelAll();
        runScheduledCheck(github);
        assertEquals(0, manager.getActiveNotifications().length);
        runScheduledCheck(availableVersion("9.0.1"));
        assertEquals(1, manager.getActiveNotifications().length);
        AutoUpdateJob.setAlertsEnabled(app, false);
        assertEquals(0, manager.getActiveNotifications().length);
    }

    @Test public void turningOffAutoDuringLookupStillAllowsAnAlertAfterPermissionIsGranted() {
        var manager = app.getSystemService(NotificationManager.class);
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        assertTrue(AutoUpdateJob.setEnabled(app, true));
        assertTrue(AutoUpdateJob.setAlertsEnabled(app, true));
        var github = availableVersion("9.0.0");
        assertTrue(install.checkAutomatically(github, () -> {}));
        AutoUpdateJob.setEnabled(app, false);
        install.disableAutomatic();
        jobs.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(AppUpdateInstall.State.IDLE, install.state());
        assertEquals(0, manager.getActiveNotifications().length);

        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        assertTrue(AutoUpdateJob.setEnabled(app, true));
        assertTrue(install.checkAutomatically(github, () -> {}));
        AutoUpdateJob.setEnabled(app, false);
        install.disableAutomatic();
        jobs.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(AppUpdateInstall.State.IDLE, install.state());
        assertEquals(1, manager.getActiveNotifications().length);
    }

    private void runScheduledCheck(GitHubReleases github) {
        assertTrue(install.checkAutomatically(github, () -> {}));
        jobs.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static GitHubReleases availableVersion(String version) {
        String metadata = """
                {"draft":false,"prerelease":false,"tag_name":"v%1$s","assets":[
                  {"name":"%2$s","state":"uploaded","size":100,
                   "browser_download_url":"https://github.com/owner/project/releases/download/v%1$s/%2$s"}]}
                """.formatted(version, GitHubReleases.APK_ASSET);
        return new GitHubReleases("owner/project", url -> new HttpURLConnection(url) {
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public int getResponseCode() { return HTTP_OK; }
            @Override public InputStream getInputStream() {
                return new ByteArrayInputStream(metadata.getBytes(StandardCharsets.UTF_8));
            }
        });
    }

    private Intent result(int sessionId, int status) {
        return new Intent(app, UpdateInstallReceiver.class)
                .setData(Uri.fromParts("awqat-update", Integer.toString(sessionId), null))
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
                .putExtra(PackageInstaller.EXTRA_STATUS, status);
    }
}
