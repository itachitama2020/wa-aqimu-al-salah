package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.accounts.AccountManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentSender;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Instant;
import java.time.ZonedDateTime;

final class BackupPage {
    static final int OPEN_DOCUMENT = 32;
    static final int AUTHORIZE_DRIVE = 33;
    static final int LINK_DRIVE_DOCUMENT = 36;
    static final int CHOOSE_GOOGLE_ACCOUNT = 37;
    private static final String GOOGLE_ACCOUNT = "com.google";
    private static final int DOCUMENT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;

    private final MainActivity activity;
    private final DriveBackups backups;
    private final Ui ui;
    private LinearLayout content;
    private BackupModeSwitch mode;
    private TextView save;
    private TextView restore;
    private TextView last;
    private boolean resumed;
    private DriveBackups.CloudAction pendingConsent;
    private boolean googleChoosesConsentAccount;
    private DriveBackups.CloudAction pendingAccount;
    private boolean pendingDriveDocument;

    BackupPage(MainActivity activity, DriveBackups backups) {
        this.activity = activity;
        this.backups = backups;
        ui = activity.ui;
    }

    void render(LinearLayout page, Runnable back) {
        TextView backButton = ui.quietButton(activity.getString(R.string.backup_back), back);
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(WRAP, WRAP);
        backSize.gravity = Gravity.START;
        page.addView(backButton, backSize);
        ui.gap(page, 5);
        ui.title(page, activity.getString(R.string.backup_title));
        ui.gap(page, 12);
        heading(page, R.string.settings_group_backup_mode);
        mode = new BackupModeSwitch(activity, ui, backups::setAutomatic);
        page.addView(mode, new LinearLayout.LayoutParams(MATCH, WRAP));
        ui.gap(page, 8);
        LinearLayout tools = ui.row();
        save = ui.button(activity.getString(R.string.settings_save), true, this::saveManually);
        restore = ui.button(activity.getString(R.string.backup_restore), false, this::findBackup);
        restore.setContentDescription(activity.getString(R.string.backup_restore_my_data));
        ui.weighted(tools, save);
        View gap = new View(activity);
        tools.addView(gap, new LinearLayout.LayoutParams(ui.dp(8), 1));
        ui.weighted(tools, restore);
        page.addView(tools);
        last = ui.text("", 12, SUB, false);
        ui.pad(last, 2, 5, 7);
        last.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(last);
        content = ui.column();
        page.addView(content);
        refresh();
    }

    void leave() {
        content = null;
        mode = null;
        save = null;
        restore = null;
        last = null;
    }

    void setResumed(boolean value) {
        resumed = value;
        if (value) refresh();
    }

    void refresh() {
        if (content == null) return;
        if (resumed && !activity.isFinishing() && !activity.isDestroyed()
                && pendingConsent == null && pendingAccount == null && !pendingDriveDocument) {
            DriveBackups.ConsentPrompt request = backups.takeConsentPrompt();
            if (request != null) {
                requestConsent(request);
                return;
            }
        }
        content.removeAllViews();
        boolean waitingForDrive = backups.busy() || pendingConsent != null || pendingAccount != null || pendingDriveDocument;
        boolean editable = !waitingForDrive;
        DriveBackups.Candidate found = backups.candidate();
        mode.update(backups.automatic(), editable);
        save.setEnabled(editable && found == null);
        restore.setEnabled(editable && found == null);
        String latest = backups.lastSaved() == 0 ? activity.getString(R.string.backup_never)
                : activity.getString(R.string.backup_last, date(backups.lastSaved()));
        if (!latest.contentEquals(last.getText())) last.setText(latest);
        if (found != null) {
            showFound(content, found, editable);
            return;
        }
        heading(content, R.string.settings_group_backup_actions);
        LinearLayout actions = ui.card(content);
        ui.pad(actions, 12, 9, 3);
        if (!backups.documentDriveLinked()) showAccount(actions);
        int status = backups.message();
        int caption = pendingDriveDocument ? R.string.backup_choose_drive_folder
                : waitingForDrive ? R.string.backup_working : status == 0 ? backupStatus() : status;
        TextView state = ui.text(activity.getString(caption), 13, SUB, false);
        ui.pad(state, 2, 0, 7);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        actions.addView(state);
        if (backups.cloudAvailable() && !backups.documentDriveLinked()
                && (!backups.cloudLinked() || backups.accessNeeded() || status == R.string.backup_drive_forbidden
                || status == R.string.backup_drive_authorization_failed || status == R.string.backup_drive_services)) {
            action(actions, R.string.backup_connect, false, editable,
                    () -> cloud(DriveBackups.CloudAction.LINK));
            if (backups.canChangeUnverifiedAccount()) {
                action(actions, R.string.backup_choose_other_account, false, editable,
                        () -> pickGoogleAccount(DriveBackups.CloudAction.LINK));
            }
        }
        if (backups.automaticPaused()) {
            action(actions, R.string.backup_resume_automatic, false, editable, backups::retryAutomaticSave);
        }
        if ((!backups.cloudLinked() && !backups.documentDriveLinked())
                || backups.accessNeeded() || status == R.string.backup_drive_configuration
                || status == R.string.backup_consent_incomplete || documentFallback(status)
                || status == R.string.backup_document_permission
                || backups.automaticPaused()
                || backups.documentDriveLinked() && (status == R.string.backup_read_failed || status == R.string.backup_write_failed)) {
            action(actions, R.string.backup_link_document, false, editable, this::pickDriveDestination);
        }
    }

    private void showAccount(LinearLayout actions) {
        String name = backups.profileName();
        String email = backups.profileEmail();
        if (!name.isEmpty() && !name.equalsIgnoreCase(email)) {
            actions.addView(ui.text(name, 15, INK, true));
        }
        if (!email.isEmpty()) {
            if (!backups.cloudLinked()) actions.addView(ui.text(activity.getString(R.string.backup_account_selected), 12, SUB, false));
            TextView address = ui.text(email, 13, SUB, false);
            address.setTextDirection(View.TEXT_DIRECTION_LTR);
            actions.addView(address);
        }
    }

    private void heading(LinearLayout page, int title) {
        TextView label = ui.text(activity.getString(title), 14, SUB, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        ui.pad(label, 3, 0, 6);
        page.addView(label);
    }

    private int backupStatus() {
        if (backups.documentDriveLinked() && !backups.dirty()) return R.string.backup_document_linked;
        if (!backups.linked()) {
            return backups.cloudAvailable() ? R.string.backup_drive_permission : R.string.backup_drive_unavailable;
        }
        return backups.dirty() ? R.string.backup_pending : R.string.backup_linked;
    }

    private void showFound(LinearLayout page, DriveBackups.Candidate found, boolean editable) {
        LinearLayout card = ui.card(page);
        ui.pad(card, 14, 13, 10);
        ui.title(card, activity.getString(R.string.backup_found));
        if (found.cloud != null && !backups.profileName().isEmpty()) {
            activity.note(card, backups.profileName());
        }
        activity.note(card, activity.getString(R.string.backup_last, date(found.header.savedAt)));
        activity.note(card, activity.getString(R.string.backup_replace_warning));
        if (backups.busy() || pendingConsent != null) activity.note(card, activity.getString(R.string.backup_working));
        else if (backups.message() != 0) activity.note(card, activity.getString(backups.message()));
        ui.gap(card, 6);
        action(card, R.string.backup_restore, true, editable, () -> {
            if (found.cloud != null) cloud(DriveBackups.CloudAction.RESTORE);
            else backups.restore();
        });
        int status = backups.message();
        if (found.cloud != null && (status == R.string.backup_read_failed || documentFallback(status))) {
            action(card, R.string.backup_restore_file, false, editable, this::pickOldBackup);
        }
        TextView cancel = ui.quietButton(activity.getString(android.R.string.cancel), backups::cancelRestore);
        cancel.setEnabled(!backups.busy() && pendingConsent == null);
        card.addView(cancel);
    }

    private void action(LinearLayout parent, int label, boolean primary, boolean enabled, Runnable action) {
        TextView button = ui.button(activity.getString(label), primary, action);
        button.setEnabled(enabled);
        parent.addView(button);
        ui.gap(parent, 7);
    }

    private void findBackup() {
        int status = backups.message();
        if (backups.documentDriveLinked() && (status == R.string.backup_read_failed || status == R.string.backup_document_permission)) {
            pickOldBackup();
        } else if (documentFallback(status)) {
            pickOldBackup();
        } else if (status == R.string.backup_not_found) {
            if (backups.legacyLinked()) backups.inspectLinked();
            else pickOldBackup();
        } else if (backups.cloudLinked()) {
            cloud(DriveBackups.CloudAction.LOOK_UP);
        } else if (backups.legacyLinked()) {
            backups.inspectLinked();
        } else if (backups.cloudAvailable() && !backups.accessNeeded()
                && status != R.string.backup_access_required
                && status != R.string.backup_consent_incomplete
                && status != R.string.backup_drive_configuration
                && status != R.string.backup_drive_bad_response) {
            cloud(DriveBackups.CloudAction.LOOK_UP);
        } else {
            pickOldBackup();
        }
    }

    private static boolean documentFallback(int status) {
        return status == R.string.backup_drive_bad_response || status == R.string.backup_drive_forbidden
                || status == R.string.backup_drive_configuration || status == R.string.backup_drive_services
                || status == R.string.backup_drive_account_policy || status == R.string.backup_drive_authorization_failed;
    }

    private void cloud(DriveBackups.CloudAction action) {
        if (backups.needsAccountSelection()) pickGoogleAccount(action);
        else backups.cloudInteractive(action);
    }

    private void saveManually() {
        int status = backups.message();
        if (!backups.linked() && (documentFallback(status) || backups.accessNeeded())) {
            pickDriveDestination();
        } else if (backups.cloudAvailable() && backups.needsAccountSelection()
                && (backups.cloudLinked() || !backups.legacyLinked())) {
            pickGoogleAccount(DriveBackups.CloudAction.SAVE_NOW);
        } else backups.saveManuallyInteractive();
    }

    private void pickGoogleAccount(DriveBackups.CloudAction action) {
        if (pendingAccount != null || pendingConsent != null || backups.busy()) return;
        Intent picker = AccountManager.newChooseAccountIntent(null, null, new String[]{GOOGLE_ACCOUNT},
                null, null, null, null);
        pendingAccount = action;
        refresh();
        try {
            activity.startActivityForResult(picker, CHOOSE_GOOGLE_ACCOUNT);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            pendingAccount = null;
            backups.accountPickerFailed();
            refresh();
        }
    }

    private void requestConsent(DriveBackups.ConsentPrompt request) {
        if (activity.isDestroyed() || activity.isFinishing() || content == null || pendingConsent != null) {
            backups.cancelConsent();
            return;
        }
        pendingConsent = request.action();
        googleChoosesConsentAccount = request.googleChoosesAccount();
        refresh();
        try {
            activity.startIntentSenderForResult(request.sender(), AUTHORIZE_DRIVE, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException | RuntimeException unavailable) {
            pendingConsent = null;
            backups.incompleteConsent();
        }
    }

    private void pickOldBackup() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .addFlags(DOCUMENT_FLAGS);
        pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{BackupArchive.FILE_TYPE, "application/octet-stream"});
        try {
            activity.startActivityForResult(pick, OPEN_DOCUMENT);
        } catch (ActivityNotFoundException unavailable) {
            activity.toast(activity.getString(R.string.backup_picker_unavailable));
        }
    }

    private void pickDriveDestination() {
        if (pendingDriveDocument || backups.busy()) return;
        Intent pick = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(BackupArchive.FILE_TYPE)
                .addFlags(DOCUMENT_FLAGS)
                .putExtra(Intent.EXTRA_TITLE, "wa-aqimu-al-salah-backup.zip");
        activity.toast(activity.getString(R.string.backup_choose_drive_folder));
        setDriveDocumentPending(true);
        try {
            activity.startActivityForResult(pick, LINK_DRIVE_DOCUMENT);
        } catch (ActivityNotFoundException unavailable) {
            setDriveDocumentPending(false);
            backups.driveDocumentPickerFailed(R.string.backup_picker_unavailable);
        }
    }

    private void setDriveDocumentPending(boolean pending) {
        pendingDriveDocument = pending;
        backups.setDriveDocumentPickerOpen(pending);
        refresh();
    }

    private boolean googleDriveDocument(Uri uri) {
        if (!DriveBackups.isDriveDocument(uri)) return false;
        var provider = activity.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
        return provider != null && "com.google.android.apps.docs".equals(provider.packageName);
    }

    void saveState(Bundle state) {
        if (pendingAccount != null) state.putString("backupAccountAction", pendingAccount.name());
        if (pendingConsent != null) state.putString("backupConsentAction", pendingConsent.name());
        state.putBoolean("backupGoogleChoosesConsentAccount", googleChoosesConsentAccount);
        state.putBoolean("backupDriveDocumentPending", pendingDriveDocument);
    }

    void restoreState(Bundle state) {
        String accountAction = state.getString("backupAccountAction");
        if (accountAction != null) pendingAccount = DriveBackups.CloudAction.valueOf(accountAction);
        String action = state.getString("backupConsentAction");
        if (action != null) pendingConsent = DriveBackups.CloudAction.valueOf(action);
        googleChoosesConsentAccount = state.getBoolean("backupGoogleChoosesConsentAccount");
        if (state.getBoolean("backupDriveDocumentPending")) setDriveDocumentPending(true);
    }

    void handleConsentResult(boolean approved, Intent data) {
        DriveBackups.CloudAction action = pendingConsent;
        if (action == null) return;
        pendingConsent = null;
        backups.finishConsent(action, approved, data, googleChoosesConsentAccount);
        refresh();
    }

    void handleResult(int request, Intent data) {
        if (request == CHOOSE_GOOGLE_ACCOUNT) {
            DriveBackups.CloudAction action = pendingAccount;
            pendingAccount = null;
            if (action == null) return;
            if (data == null || !GOOGLE_ACCOUNT.equals(data.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE))
                    || !backups.chooseCloudAccount(data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME))) {
                backups.incompleteConsent();
                refresh();
            } else backups.cloudInteractive(action);
        } else if (request == LINK_DRIVE_DOCUMENT) {
            if (!pendingDriveDocument) return;
            setDriveDocumentPending(false);
            if (data == null) return;
            Uri document = data.getData();
            if (!googleDriveDocument(document)) {
                backups.driveDocumentPickerFailed(R.string.backup_choose_drive_folder);
            } else if (backups.busy()) {
                activity.toast(activity.getString(R.string.backup_document_try_again));
            } else {
                backups.linkDriveDocument(document, data.getFlags(), true);
            }
        } else if (data != null && data.getData() != null && content != null) {
            backups.inspect(data.getData(), data.getFlags());
        }
    }

    void cancelPendingRestore() {
        if (content != null) {
            backups.cancelConsent();
            pendingConsent = null;
            pendingAccount = null;
            if (pendingDriveDocument) setDriveDocumentPending(false);
            backups.cancelRestore();
        }
    }

    private String date(long date) {
        ZonedDateTime saved = Instant.ofEpochMilli(date).atZone(activity.settings.zone());
        return DisplayFormat.gregorianLabel(saved.toLocalDate(), activity.settings) + " · " + activity.time(saved);
    }
}
