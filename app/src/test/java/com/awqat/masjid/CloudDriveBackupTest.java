package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Looper;
import android.os.SystemClock;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class CloudDriveBackupTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private Context context;
    private DriveBackups backups;
    private FakeDrive drive;
    private boolean authorized;
    private int authorizationRequests;
    private final java.util.List<String> requestedAccounts = new java.util.ArrayList<>();
    private final java.util.List<Boolean> accountSelectionRequests = new java.util.ArrayList<>();
    private int tokensCleared;
    private boolean holdAuthorization;
    private boolean playRejectsPinnedAccount;
    private int consentError;
    private Consumer<DriveAuthorization.Result> pendingAuthorization;
    private IntentSender consent;

    @Before public void prepare() throws Exception {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit().clear().apply();
        drive = new FakeDrive(temp.newFile("remote.zip"));
        authorized = true;
        backups = newBackupController();
    }

    private DriveBackups newBackupController() {
        return new DriveBackups(context, Runnable::run, new DriveAuthorization() {
            @Override public void request(Consumer<Result> callback) {
                request("", callback);
            }
            @Override public void request(String email, Consumer<Result> callback) {
                request(email, false, callback);
            }
            @Override public void request(String email, boolean chooseAccount, Consumer<Result> callback) {
                requestedAccounts.add(email);
                accountSelectionRequests.add(chooseAccount);
                authorizationRequests++;
                if (holdAuthorization) {
                    pendingAuthorization = callback;
                    return;
                }
                if (playRejectsPinnedAccount && !email.isEmpty()) callback.accept(new Result(null, null, R.string.backup_drive_services));
                else if (authorized) callback.accept(new Result("local-test-" + authorizationRequests, null));
                else callback.accept(consent == null ? null : new Result(null, consent));
            }
            @Override public Result resolve(Intent data) {
                if (consentError != 0) return new Result(null, null, consentError);
                return authorized ? new Result("local-test", null) : null;
            }
            @Override public void invalidate(String token, Runnable finished) {
                tokensCleared++;
                drive.findFailure = null;
                finished.run();
            }
        }, token -> drive, SystemClock::elapsedRealtime);
    }

    @Test public void accountChoiceSurvivesAnInterruptedLinkAndPinsLaterAuthorization() {
        assertTrue(backups.needsAccountSelection());
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        authorized = false;
        action(DriveBackups.CloudAction.LINK);
        assertFalse(backups.cloudLinked());
        assertFalse(backups.needsAccountSelection());
        backups = newBackupController();
        authorized = true;
        action(DriveBackups.CloudAction.LINK);
        assertTrue(backups.cloudLinked());
        assertEquals(java.util.List.of("user@example.test", "user@example.test"), requestedAccounts);
        assertNull(drive.record);
    }

    @Test public void tokenForTheWrongChosenAccountCannotInspectOrOverwriteABackup() throws Exception {
        city("Original cloud data");
        drive.record = drive.metadata("existing", BackupArchive.write(context, drive.archive));
        assertTrue(backups.chooseCloudAccount("another@example.test"));
        action(DriveBackups.CloudAction.LINK);
        assertFalse(backups.cloudLinked());
        assertNull(backups.candidate());
        assertEquals(R.string.backup_account_mismatch, backups.message());
        assertEquals("Original cloud data", storedCity());
        assertEquals(0, drive.writes);
    }

    @Test public void pinnedGoogleFailureRetriesOnceAndSavesWithTheVerifiedAccount() throws Exception {
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        playRejectsPinnedAccount = true;
        city("Saved after Google retries");
        backups.saveManually(sender -> {});
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(java.util.List.of("user@example.test", ""), requestedAccounts);
        assertEquals(R.string.backup_saved, backups.message());
        assertEquals("Saved after Google retries", storedCity());
    }

    @Test public void googleRetryRejectsAnotherAccountOrAnUnverifiedEmailBeforeWriting() {
        assertTrue(backups.chooseCloudAccount("another@example.test"));
        playRejectsPinnedAccount = true;
        backups.saveManually(sender -> {});
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(R.string.backup_account_mismatch, backups.message());
        assertEquals(0, drive.writes);

        assertTrue(backups.chooseCloudAccount("user@example.test"));
        drive.email = "";
        backups.saveManually(sender -> {});
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(R.string.backup_account_mismatch, backups.message());
        assertFalse(backups.linked());
        assertEquals(0, drive.writes);
    }

    @Test public void registrationFailureDoesNotReopenConsentOrWrite() {
        assertTrue(DriveAuthorization.registrationRejected("Unknown error [status=UNREGISTERED_ON_API_CONSOLE]"));
        assertFalse(DriveAuthorization.registrationRejected("Internal error"));
        assertFalse(DriveAuthorization.registrationRejected(null));
        assertFalse(DriveAuthorization.grantsAppData(null));
        consentError = R.string.backup_drive_configuration;
        assertFalse(backups.finishConsent(DriveBackups.CloudAction.SAVE_NOW, true, new Intent(), true));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(R.string.backup_drive_configuration, backups.message());
        assertEquals(0, backups.lastSaved());
        assertTrue(requestedAccounts.isEmpty());
    }

    @Test public void playFailureAfterConsentUsesGoogleAccountSelectionOnTheNextExplicitSave() throws Exception {
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        consentError = R.string.backup_drive_services;
        backups.finishConsent(DriveBackups.CloudAction.SAVE_NOW, false, new Intent(), false);
        assertEquals(R.string.backup_drive_services, backups.message());
        city("Saved after consent recovery");
        backups.saveManually(sender -> {});
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(java.util.List.of(""), requestedAccounts);
        assertEquals("Saved after consent recovery", storedCity());
    }

    @Test public void authorizationPromptCanWaitForTheCurrentScreenAndIsConsumedOnce() {
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        authorized = false;
        consent = PendingIntent.getActivity(context, 901, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE).getIntentSender();
        backups.cloudInteractive(DriveBackups.CloudAction.LINK);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(backups.busy());
        DriveBackups.ConsentPrompt request = backups.takeConsentPrompt();
        assertNotNull(request);
        assertEquals(DriveBackups.CloudAction.LINK, request.action());
        assertEquals(consent, request.sender());
        assertNull(backups.takeConsentPrompt());
        backups.incompleteConsent();
        assertFalse(backups.busy());
        assertFalse(backups.cloudLinked());
        assertFalse(backups.needsAccountSelection());
    }

    @Test public void approvedConsentWithoutResultDataContinuesOriginalManualSaveWithTheSameAccount() throws Exception {
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        city("Saved after Google approval");
        authorized = false;
        consent = PendingIntent.getActivity(context, 902, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE).getIntentSender();
        backups.saveManuallyInteractive();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(backups.takeConsentPrompt());

        authorized = true;
        backups.finishConsent(DriveBackups.CloudAction.SAVE_NOW, true, null, false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(java.util.List.of("user@example.test", "user@example.test"), requestedAccounts);
        assertEquals("Saved after Google approval", storedCity());
    }

    @Test public void approvedGoogleAccountPickerResumesWithoutReusingTheRejectedPinnedRequest() throws Exception {
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        city("Saved after approval through Google account selection");
        playRejectsPinnedAccount = true;
        authorized = false;
        consent = PendingIntent.getActivity(context, 904, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE).getIntentSender();
        backups.saveManuallyInteractive();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        var prompt = backups.takeConsentPrompt();
        assertNotNull(prompt);
        assertTrue(prompt.googleChoosesAccount());

        authorized = true;
        consentError = R.string.backup_drive_services;
        backups.finishConsent(prompt.action(), true, new Intent(), prompt.googleChoosesAccount());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(java.util.List.of("user@example.test", "", ""), requestedAccounts);
        assertEquals("Saved after approval through Google account selection", storedCity());
    }

    @Test public void canceledConsentNeverStartsAnotherAuthorizationOrWrite() {
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        city("Unsaved local settings");
        backups.finishConsent(DriveBackups.CloudAction.SAVE_NOW, false, new Intent(), false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, authorizationRequests);
        assertEquals(0, drive.writes);
        assertTrue(backups.dirty());
        assertTrue(backups.accessNeeded());
    }

    @Test public void approvalThatStillNeedsConsentWaitsForAnExplicitRetry() {
        assertTrue(backups.chooseCloudAccount("user@example.test"));
        authorized = false;
        consent = PendingIntent.getActivity(context, 903, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE).getIntentSender();
        backups.finishConsent(DriveBackups.CloudAction.SAVE_NOW, true, null, false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, authorizationRequests);
        assertNull(backups.takeConsentPrompt());
        assertEquals(R.string.backup_drive_permission_pending, backups.message());
        assertTrue(backups.accessNeeded());
        assertEquals(0, drive.writes);
    }

    @Test public void connectingAnEmptyDriveCreatesAndReusesThePrivateBackupAutomatically() throws Exception {
        city("First settings");
        action(DriveBackups.CloudAction.CONNECT);
        assertTrue(backups.cloudLinked());
        assertEquals(R.string.backup_saved, backups.message());
        assertEquals("First settings", storedCity());
        String id = drive.record.id;
        assertEquals(1, drive.allocatedIds);

        city("Next settings");
        assertFalse(backups.startAutomaticSave(() -> {}));
        passBackupInterval();
        assertEquals(id, drive.record.id);
        assertEquals(1, drive.creates);
        assertEquals("Next settings", storedCity());
    }

    @Test public void firstConnectionLetsGoogleChooseTheAccountOnceAndThenSaves() throws Exception {
        city("First automatic backup after consent");
        authorized = false;
        consent = PendingIntent.getActivity(context, 905, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE).getIntentSender();
        backups.cloudInteractive(DriveBackups.CloudAction.CONNECT);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        var prompt = backups.takeConsentPrompt();
        assertNotNull(prompt);
        assertEquals(DriveBackups.CloudAction.CONNECT, prompt.action());
        assertEquals(0, drive.writes);

        authorized = true;
        assertFalse(backups.finishConsent(prompt.action(), true, new Intent(), prompt.googleChoosesAccount()));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(java.util.List.of(true), accountSelectionRequests);
        assertEquals("First automatic backup after consent", storedCity());
    }

    @Test public void firstApprovalWithoutATokenWaitsForAConfirmedAccountBeforeSaving() throws Exception {
        city("Save only to the chosen account");
        drive.email = "default@example.test";
        assertTrue(backups.finishConsent(DriveBackups.CloudAction.CONNECT, true, null, true));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, authorizationRequests);
        assertEquals(0, drive.writes);
        assertFalse(backups.cloudLinked());

        assertTrue(backups.chooseCloudAccount("user@example.test"));
        action(DriveBackups.CloudAction.CONNECT);
        assertEquals(R.string.backup_account_mismatch, backups.message());
        assertEquals(0, drive.writes);

        drive.email = "user@example.test";
        action(DriveBackups.CloudAction.CONNECT);
        assertEquals("Save only to the chosen account", storedCity());
    }

    @Test public void expiredTokenDuringFirstLinkDoesNotSilentlyAuthorizeAnUnknownAccount() {
        drive.findFailure = new DriveAppData.HttpException(401);
        action(DriveBackups.CloudAction.CONNECT);
        assertEquals(1, authorizationRequests);
        assertEquals(0, tokensCleared);
        assertEquals(0, drive.writes);
        assertEquals(R.string.backup_drive_session_expired, backups.message());
        assertFalse(backups.cloudLinked());
    }

    @Test public void connectingInManualModeWaitsForSave() throws Exception {
        backups.setAutomatic(false);
        city("Manual settings");
        action(DriveBackups.CloudAction.CONNECT);
        passBackupInterval();
        assertTrue(backups.cloudLinked());
        assertEquals(0, drive.writes);
        manualSave();
        assertEquals("Manual settings", storedCity());
    }

    @Test public void reconnectingAnOlderFileBackupStartsTheFirstPrivateBackup() throws Exception {
        var state = context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE);
        String oldFile = "content://com.google.android.apps.docs.storage/document/old";
        state.edit().putString("cloudAccount", drive.account).putString("document", oldFile)
                .putBoolean("driveDocumentSelected", true).putLong("lastSaved", 1).putBoolean("dirty", false).apply();
        assertTrue(backups.documentDriveLinked());
        action(DriveBackups.CloudAction.CONNECT);

        assertTrue(backups.cloudLinked());
        assertEquals(1, drive.creates);
        assertEquals(oldFile, state.getString("document", ""));
        assertEquals(drive.record.savedAt, backups.lastSaved());
    }

    @Test public void connectingWithAnExistingArchiveShowsRestoreBeforeTheFirstAutomaticWrite() throws Exception {
        city("Already on Drive");
        drive.record = drive.metadata("existing", BackupArchive.write(context, drive.archive));
        city("Local settings");
        byte[] previous = Files.readAllBytes(drive.archive.toPath());
        action(DriveBackups.CloudAction.CONNECT);
        passBackupInterval();
        assertNotNull(backups.candidate());
        assertEquals(0, drive.writes);
        assertTrue(java.util.Arrays.equals(previous, Files.readAllBytes(drive.archive.toPath())));
    }

    @Test public void reconnectReusesReservedIdWhenFirstUploadSucceedsWithoutAResponse() throws Exception {
        city("Already uploaded");
        drive.loseCreateResponse = true;
        manualSave();
        assertEquals(1, drive.creates);
        assertFalse(backups.cloudLinked());
        assertEquals(0L, backups.lastSaved());
        String id = drive.record.id;

        drive.hideRecordFromList = true;
        action(DriveBackups.CloudAction.CONNECT);
        assertEquals(1, drive.allocatedIds);
        assertEquals(1, drive.creates);
        assertEquals(id, drive.record.id);
        assertEquals(R.string.backup_saved, backups.message());
        assertEquals("Already uploaded", storedCity());
    }

    @Test public void failedFirstAutomaticUploadStaysLinkedAndRetriesTheReservedFile() throws Exception {
        city("Pending first backup");
        drive.createFailure = new IOException("Network disconnected before upload");
        action(DriveBackups.CloudAction.CONNECT);
        assertTrue(backups.cloudLinked());
        assertTrue(backups.dirty());
        assertEquals(0L, backups.lastSaved());
        assertFalse(backups.startAutomaticSave(() -> {}));

        drive.createFailure = null;
        passBackupInterval();
        assertEquals(1, drive.allocatedIds);
        assertEquals(1, drive.creates);
        assertEquals("Pending first backup", storedCity());
    }

    @Test public void failedUpdateKeepsTheExistingArchiveAndDoesNotCreateAnother() throws Exception {
        city("Saved settings");
        action(DriveBackups.CloudAction.LINK);
        passBackupInterval();
        String id = drive.record.id;
        byte[] previous = Files.readAllBytes(drive.archive.toPath());
        city("Unsaved settings");
        drive.writeFailure = new IOException("Interrupted before Drive accepted the file");
        passBackupInterval();
        assertEquals(id, drive.record.id);
        assertEquals(1, drive.creates);
        assertTrue(java.util.Arrays.equals(previous, Files.readAllBytes(drive.archive.toPath())));
        assertTrue(backups.dirty());
    }

    @Test public void automaticCreatesOneFileAndManualWaitsForExplicitSave() throws Exception {
        city("First");
        action(DriveBackups.CloudAction.LINK);
        assertTrue(backups.cloudLinked());
        assertNull(drive.record);
        passBackupInterval();
        assertEquals("First", storedCity());
        String id = drive.record.id;
        city("Automatic update");
        passBackupInterval();
        assertEquals(id, drive.record.id);
        assertEquals(1, drive.creates);
        assertEquals("Automatic update", storedCity());

        backups.setAutomatic(false);
        city("Manual update");
        passBackupInterval();
        assertTrue(backups.dirty());
        assertEquals("Automatic update", storedCity());
        manualSave();
        assertEquals(id, drive.record.id);
        assertEquals("Manual update", storedCity());
        assertFalse(backups.dirty());
        assertEquals(2, authorizationRequests);
    }

    @Test public void automaticJobPersistsCoalescesAndDoesNotWriteBeforeFifteenMinutes() throws Exception {
        action(DriveBackups.CloudAction.LINK);
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        JobInfo initial = scheduler.getPendingJob(DriveBackupJobService.JOB_ID);
        assertNotNull(initial);
        assertTrue(initial.isPersisted());
        assertFalse(initial.isPeriodic());
        assertEquals(JobInfo.NETWORK_TYPE_ANY, initial.getNetworkType());
        assertEquals(DriveBackupJobService.INTERVAL_MS, initial.getMinLatencyMillis(), 100);

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5));
        city("Last change before backup");
        assertEquals(initial.getMinLatencyMillis(), scheduler.getPendingJob(DriveBackupJobService.JOB_ID).getMinLatencyMillis());
        backups = newBackupController();
        backups.reconcileAutomaticSave();

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(9).plusSeconds(59));
        AtomicInteger completions = new AtomicInteger();
        assertFalse(backups.startAutomaticSave(completions::incrementAndGet));
        assertNull(drive.record);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertTrue(backups.startAutomaticSave(completions::incrementAndGet));
        assertFalse(backups.startAutomaticSave(completions::incrementAndGet));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, completions.get());
        assertEquals("Last change before backup", storedCity());
        assertNull(scheduler.getPendingJob(DriveBackupJobService.JOB_ID));
        assertFalse(backups.startAutomaticSave(completions::incrementAndGet));
    }

    @Test public void failedLookupDoesNotBindAProfileAndTransientSaveRetriesWithoutRelinking() throws Exception {
        drive.findFailure = new DriveAppData.HttpException(503);
        action(DriveBackups.CloudAction.LINK);
        assertFalse(backups.cloudLinked());
        assertEquals("", backups.profileName());
        assertFalse(backups.accessNeeded());

        drive.findFailure = null;
        action(DriveBackups.CloudAction.LINK);
        assertEquals("Drive User", backups.profileName());
        drive.findFailure = new DriveAppData.HttpException(403, "userRateLimitExceeded");
        passBackupInterval();
        assertFalse(backups.accessNeeded());
        assertTrue(backups.dirty());
        assertNull(drive.record);
        drive.findFailure = null;
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(62));
        assertFalse(backups.startAutomaticSave(() -> {}));
        assertNull(drive.record);
        passBackupInterval();
        assertNotNull(drive.record);
        assertTrue(backups.lastSaved() > 0L);
        assertFalse(backups.dirty());
    }

    @Test public void aPausedAutomaticBackupCanBeRetriedAfterProcessRestartWithoutSkippingTheInterval() {
        action(DriveBackups.CloudAction.LINK);
        drive.findFailure = new DriveAppData.HttpException(403, "storageQuotaExceeded");
        passBackupInterval();
        assertTrue(backups.automaticPaused());
        assertEquals(R.string.backup_drive_quota, backups.message());
        assertTrue(backups.dirty());
        assertNull(context.getSystemService(JobScheduler.class).getPendingJob(DriveBackupJobService.JOB_ID));

        backups = newBackupController();
        assertEquals(R.string.backup_automatic_paused, backups.message());
        backups.resume();
        assertTrue(backups.automaticPaused());
        backups.retryAutomaticSave();
        assertFalse(backups.automaticPaused());
        assertFalse(backups.startAutomaticSave(() -> {}));
        drive.findFailure = null;
        passBackupInterval();
        assertNotNull(drive.record);
        assertFalse(backups.dirty());
    }

    @Test public void firstLinkDiscoversExistingDataBeforeAnyWriteAndRestoreUsesSameFile() throws Exception {
        city("Saved on another phone");
        BackupArchive.Header original = BackupArchive.write(context, drive.archive);
        drive.record = drive.metadata("existing", original);
        city("Local settings");

        action(DriveBackups.CloudAction.LINK);
        assertNotNull(backups.candidate());
        passBackupInterval();
        assertEquals(0, drive.writes);
        backups.cancelRestore();
        passBackupInterval();
        assertEquals(0, drive.writes);
        assertEquals("Local settings", new AppSettings(context).city);

        action(DriveBackups.CloudAction.LOOK_UP);
        action(DriveBackups.CloudAction.RESTORE);
        assertEquals("Saved on another phone", new AppSettings(context).city);
        assertFalse(backups.dirty());
        city("Next save");
        passBackupInterval();
        assertEquals("existing", drive.record.id);
        assertEquals("Next save", storedCity());
    }

    @Test public void firstManualSaveLinksTheAccountAndCreatesAnEmptyAccountBackup() throws Exception {
        backups.setAutomatic(false);
        city("Local settings");
        assertFalse(backups.cloudLinked());
        passBackupInterval();
        assertEquals(0, drive.writes);

        manualSave();
        assertTrue(backups.cloudLinked());
        assertFalse(backups.dirty());
        assertEquals(1, drive.creates);
        assertEquals("Local settings", storedCity());
    }

    @Test public void firstManualSaveWaitsForTheRequestedGoogleConsent() throws Exception {
        backups.setAutomatic(false);
        city("Local settings");
        authorized = false;
        consent = PendingIntent.getActivity(context, 1,
                new Intent("com.awqat.masjid.TEST_GOOGLE_CONSENT").setPackage(context.getPackageName()),
                PendingIntent.FLAG_IMMUTABLE).getIntentSender();
        AtomicReference<IntentSender> requested = new AtomicReference<>();
        backups.saveManually(prompt -> requested.set(prompt.sender()));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(consent, requested.get());
        assertFalse(backups.cloudLinked());
        assertEquals(0, drive.writes);

        authorized = true;
        backups.finishConsent(DriveBackups.CloudAction.SAVE_NOW, true, new Intent(), false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(backups.cloudLinked());
        assertEquals("Local settings", storedCity());
    }

    @Test public void firstManualSaveOffersToRestoreAnExistingBackupWithoutOverwritingIt() throws Exception {
        backups.setAutomatic(false);
        city("Cloud settings");
        drive.record = drive.metadata("existing", BackupArchive.write(context, drive.archive));
        city("Local settings");

        manualSave();
        assertTrue(backups.cloudLinked());
        assertNotNull(backups.candidate());
        assertEquals(0, drive.writes);
        assertEquals("Cloud settings", storedCity());
        assertEquals("Local settings", new AppSettings(context).city);

        backups.cancelRestore();
        manualSave();
        assertNotNull(backups.candidate());
        assertEquals(0, drive.writes);
    }

    @Test public void saveNowWorksInAutomaticModeWhenCleanAndKeepsOneCloudFile() throws Exception {
        city("Initial backup");
        manualSave();
        assertTrue(backups.automatic());
        assertFalse(backups.dirty());
        assertEquals(1, drive.creates);
        String id = drive.record.id;

        manualSave();
        assertEquals(id, drive.record.id);
        assertEquals(1, drive.creates);
        assertEquals(2, drive.writes);
        passBackupInterval();
        assertEquals(2, drive.writes);
        assertEquals("Initial backup", storedCity());
    }

    @Test public void saveNowInAutomaticModeShowsExistingBackupBeforeWriting() throws Exception {
        city("Cloud settings");
        drive.record = drive.metadata("existing", BackupArchive.write(context, drive.archive));
        city("Local settings");
        manualSave();
        assertTrue(backups.automatic());
        assertNotNull(backups.candidate());
        assertEquals(0, drive.writes);
        assertEquals("Cloud settings", storedCity());
    }

    @Test public void manualSaveCanRetryAfterAccessIsRestored() throws Exception {
        city("Original settings");
        action(DriveBackups.CloudAction.LINK);
        passBackupInterval();
        backups.setAutomatic(false);
        city("Local changes");
        authorized = false;
        drive.findFailure = new DriveAppData.HttpException(401);

        manualSave();
        assertTrue(backups.accessNeeded());
        assertTrue(backups.dirty());
        assertEquals("Original settings", storedCity());

        authorized = true;
        manualSave();
        assertFalse(backups.accessNeeded());
        assertFalse(backups.dirty());
        assertEquals("Local changes", storedCity());
    }

    @Test public void expiredTokenIsClearedAndRenewedSilentlyWithoutAnotherConsent() throws Exception {
        city("First");
        action(DriveBackups.CloudAction.LINK);
        passBackupInterval();
        assertEquals(1, authorizationRequests);
        drive.findFailure = new DriveAppData.HttpException(401);
        city("Saved after silent renewal");
        passBackupInterval();
        assertEquals(1, tokensCleared);
        assertEquals(2, authorizationRequests);
        assertFalse(backups.accessNeeded());
        assertFalse(backups.dirty());
        assertEquals("Saved after silent renewal", storedCity());
        assertEquals(1, drive.creates);
    }

    @Test public void rejectedBackupScopeRefreshesTheSameAccountWithoutCreatingAnotherFile() throws Exception {
        backups.chooseCloudAccount("user@example.test");
        city("Original settings");
        manualSave();
        String id = drive.record.id;
        drive.findFailure = new DriveAppData.HttpException(403, "ACCESS_TOKEN_SCOPE_INSUFFICIENT");

        city("Settings after renewal");
        manualSave();

        assertEquals(1, tokensCleared);
        assertEquals(java.util.List.of("user@example.test", "user@example.test"), requestedAccounts);
        assertEquals(id, drive.record.id);
        assertEquals("Settings after renewal", storedCity());
    }

    @Test public void anExpiredAuthorizationRequestCannotOverrideTheNewAttempt() {
        holdAuthorization = true;
        action(DriveBackups.CloudAction.LINK);
        assertTrue(backups.busy());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31));
        assertFalse(backups.busy());
        assertEquals(R.string.backup_drive_network, backups.message());
        assertFalse(backups.accessNeeded());
        Consumer<DriveAuthorization.Result> stale = pendingAuthorization;

        holdAuthorization = false;
        action(DriveBackups.CloudAction.LINK);
        assertTrue(backups.cloudLinked());
        stale.accept(null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(backups.accessNeeded());
        assertTrue(backups.cloudLinked());
    }

    @Test public void switchingTheAuthorizedAccountDoesNotUploadOrReplaceLocalData() throws Exception {
        city("Current settings");
        action(DriveBackups.CloudAction.LINK);
        passBackupInterval();
        long lastSaved = backups.lastSaved();
        drive.account = "different";
        city("Pending change");
        passBackupInterval();
        assertTrue(backups.accessNeeded());
        assertEquals(R.string.backup_account_mismatch, backups.message());
        assertEquals(lastSaved, backups.lastSaved());
        assertEquals("Current settings", storedCity());
        assertEquals("Pending change", new AppSettings(context).city);
    }

    @Test public void leavingDuringRestoreKeepsTheCurrentData() throws Exception {
        city("Cloud settings");
        drive.record = drive.metadata("existing", BackupArchive.write(context, drive.archive));
        city("Local settings");
        action(DriveBackups.CloudAction.LINK);
        assertNotNull(backups.candidate());

        drive.afterDownload = backups::cancelRestore;
        action(DriveBackups.CloudAction.RESTORE);
        assertFalse(backups.busy());
        assertNull(backups.candidate());
        assertEquals(0, backups.restoreCount());
        assertEquals("Local settings", new AppSettings(context).city);
        passBackupInterval();
        assertEquals(0, drive.writes);
    }

    private static final String SCRIPT = "https://script.google.com/macros/s/abcdefghijklmnopqrstuvwxy/exec";

    private DriveBackups scriptController(ScriptVault vault) {
        return new DriveBackups(context, Runnable::run, null,
                ignored -> { throw new AssertionError("OAuth should not be used by a paired script"); },
                SystemClock::elapsedRealtime, vault, pair -> drive);
    }

    private static ScriptVault testVault() throws Exception {
        javax.crypto.KeyGenerator generator = javax.crypto.KeyGenerator.getInstance("AES");
        generator.init(256);
        javax.crypto.SecretKey key = generator.generateKey();
        return new ScriptVault(create -> key);
    }

    @Test public void scriptVaultRandomizesCiphertextAndRejectsWrongDeviceAndInvalidKeys() throws Exception {
        ScriptVault vault = testVault();
        String key = ScriptVault.newKey();
        assertEquals(43, key.length());
        assertEquals(64, ScriptVault.authKey(key).length());
        assertFalse(ScriptVault.validKey(key + "="));
        assertFalse(ScriptVault.validKey(ScriptVault.authKey(key)));
        ScriptVault.Pair pair = new ScriptVault.Pair(SCRIPT, key);
        String sealed = vault.seal(pair);
        assertFalse(sealed.equals(vault.seal(pair)));
        assertEquals(key, vault.open(sealed).key);
        assertEquals(SCRIPT, vault.open(sealed).url);
        ScriptVault differentDevice = testVault();
        org.junit.Assert.assertThrows(java.security.GeneralSecurityException.class,
                () -> differentDevice.open(sealed));
    }

    @Test public void scriptPairingRejectsInvalidEndpointAndFailedProbeWithoutLinking() throws Exception {
        backups = scriptController(testVault());
        String key = ScriptVault.newKey();
        assertFalse(backups.connectScript(SCRIPT + "?leak=true", key));
        assertFalse(backups.connectScript(SCRIPT, "bad"));
        drive.findFailure = new IOException("No network");
        assertTrue(backups.connectScript(SCRIPT, key));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(backups.linked());
        assertFalse(backups.scriptLinked());
        assertEquals(R.string.backup_script_connection_error, backups.message());
        assertEquals(0, drive.creates);
    }

    @Test public void scriptPairingReusesOneFileAndRequiresApprovalBeforeRestoring() throws Exception {
        ScriptVault vault = testVault();
        backups = scriptController(vault);
        String key = ScriptVault.newKey();
        city("City A");
        assertTrue(backups.connectScript(SCRIPT, key));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(backups.scriptLinked());
        assertEquals(1, drive.creates);
        assertEquals("City A", storedCity());
        assertFalse(BackupData.STORES.contains("drive_backup"));
        String state = context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).getAll().toString();
        assertFalse(state.contains(key));
        assertFalse(state.contains(SCRIPT));
        backups = scriptController(vault);
        assertEquals(key, backups.scriptRecoveryKey());
        assertEquals(SCRIPT, backups.scriptUrl());
        city("City B");
        backups.saveManuallyInteractive();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, drive.creates);
        assertEquals(2, drive.writes);
        assertEquals("City B", storedCity());
        assertTrue(backups.disconnectScript());
        assertFalse(backups.linked());
        city("City C");
        assertTrue(backups.connectScript(SCRIPT, key));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(backups.candidate());
        assertEquals(2, drive.writes);
        assertEquals("City C", new AppSettings(context).city);
        backups.cloudInteractive(DriveBackups.CloudAction.RESTORE);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("City B", new AppSettings(context).city);
    }

    @Test public void scriptManualModeAndKeystoreFailureNeverWriteWithoutAuthorization() throws Exception {
        backups = scriptController(testVault());
        backups.setAutomatic(false);
        assertTrue(backups.connectScript(SCRIPT, ScriptVault.newKey()));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, drive.creates);
        backups = scriptController(testVault());
        backups.saveManuallyInteractive();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(R.string.backup_script_secret_error, backups.message());
        assertEquals(0, drive.creates);
    }

    @Test public void scriptScheduleCoalescesChangesAndUsesExistingEncryptedPairing() throws Exception {
        backups = scriptController(testVault());
        city("Initial");
        assertTrue(backups.connectScript(SCRIPT, ScriptVault.newKey()));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, drive.writes);
        city("First change");
        city("Second change");
        assertTrue(backups.automaticSavePending());
        assertFalse(backups.startAutomaticSave(() -> {}));
        passBackupInterval();
        assertEquals(2, drive.writes);
        assertEquals("Second change", storedCity());
        assertFalse(backups.automaticSavePending());
        passBackupInterval();
        assertEquals(2, drive.writes);
        assertEquals(0, authorizationRequests);
    }

    private void city(String name) {
        AppSettings settings = new AppSettings(context);
        settings.city = name;
        settings.save();
    }

    private String storedCity() throws IOException {
        return (String) BackupArchive.read(context, drive.archive).data.values.get(AppSettings.STORE).get("city");
    }

    private void action(DriveBackups.CloudAction action) {
        backups.cloud(action, null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void manualSave() {
        backups.saveManually(null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void passBackupInterval() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(15));
        backups.startAutomaticSave(() -> {});
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class FakeDrive implements DriveCloudStorage {
        final File archive;
        DriveAppData.Record record;
        String account = "initial";
        String email = "user@example.test";
        int creates;
        int writes;
        int allocatedIds;
        boolean loseCreateResponse;
        boolean hideRecordFromList;
        Runnable afterDownload = () -> {};
        IOException findFailure;
        IOException writeFailure;
        IOException createFailure;

        FakeDrive(File archive) { this.archive = archive; }

        DriveAppData.Record metadata(String id, BackupArchive.Header header) {
            return new DriveAppData.Record(id, header.revision, header.savedAt, archive.length(), Integer.toString(writes + 1));
        }

        @Override public String accountId() { return account; }
        @Override public DriveProfile profile() { return new DriveProfile(account, "Drive User", email, ""); }
        @Override public DriveAppData.Record find() throws IOException {
            if (findFailure != null) throw findFailure;
            return hideRecordFromList ? null : record;
        }
        @Override public DriveAppData.Record get(String id) {
            return record != null && record.id.equals(id) ? record : null;
        }
        @Override public String newId() { return "remote-id-" + ++allocatedIds; }
        @Override public void download(DriveAppData.Record expected, File destination) throws IOException {
            Files.copy(archive.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            afterDownload.run();
        }
        @Override public DriveAppData.Record create(String id, File file, BackupArchive.Header header) throws IOException {
            if (createFailure != null) throw createFailure;
            creates++;
            DriveAppData.Record saved = replace(id, file, header);
            if (loseCreateResponse) throw new IOException("Response lost after Drive created the file");
            return saved;
        }
        @Override public DriveAppData.Record write(DriveAppData.Record existing, File file,
                                                   BackupArchive.Header header) throws IOException {
            if (writeFailure != null) throw writeFailure;
            return replace(existing.id, file, header);
        }
        private DriveAppData.Record replace(String id, File file, BackupArchive.Header header) throws IOException {
            writes++;
            Files.copy(file.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return record = metadata(id, header);
        }
    }
}
