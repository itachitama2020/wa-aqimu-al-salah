package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.accounts.AccountManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Instant;
import java.time.ZonedDateTime;

final class BackupPage {
    static final int OPEN_DOCUMENT = 32;
    static final int AUTHORIZE_DRIVE = 33;
    static final int CHOOSE_GOOGLE_ACCOUNT = 37;
    private static final String GOOGLE_ACCOUNT = "com.google";
    private static final int DOCUMENT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;

    private final MainActivity activity;
    private final DriveBackups backups;
    private final Ui ui;
    private final ScriptSetup scriptSetup;
    private LinearLayout content;
    private BackupModeSwitch mode;
    private TextView save;
    private TextView restore;
    private TextView last;
    private boolean resumed;
    private Boolean linkedOnEntry;
    private boolean alternate;
    private DriveBackups.CloudAction pendingConsent;
    private boolean googleChoosesConsentAccount;
    private DriveBackups.CloudAction pendingAccount;

    BackupPage(MainActivity activity, DriveBackups backups) {
        this.activity = activity;
        this.backups = backups;
        ui = activity.ui;
        scriptSetup = new ScriptSetup(activity, ui, backups);
    }

    void render(LinearLayout page, Runnable back) {
        if (linkedOnEntry == null) linkedOnEntry = backups.linked() || backups.candidate() != null
                || pendingConsent != null || pendingAccount != null;
        boolean advanced = alternate != linkedOnEntry;
        TextView backButton = ui.quietButton(activity.getString(alternate
                ? R.string.backup_back_overview : R.string.backup_back), back);
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(WRAP, WRAP);
        backSize.gravity = Gravity.START;
        page.addView(backButton, backSize);
        ui.gap(page, 5);
        ui.title(page, activity.getString(advanced ? R.string.backup_title : R.string.backup_phone_title));
        ui.gap(page, 12);
        if (!advanced) {
            LinearLayout card = ui.card(page);
            ui.pad(card, 14, 12, 6);
            card.addView(ui.text(activity.getString(R.string.backup_phone_description), 15, INK, false));
            ui.gap(card, 10);
            action(card, R.string.backup_phone_open, true, true, this::openPhoneSettings);
            card.addView(ui.text(activity.getString(R.string.backup_phone_restore), 14, SUB, false));
            ui.gap(card, 6);
            if (!alternate) {
                ui.gap(page, 12);
                action(page, R.string.backup_advanced, false, true, this::showAlternate);
            }
            return;
        }
        page.addView(ui.text(activity.getString(R.string.backup_description), 14, SUB, false));
        ui.gap(page, 8);
        heading(page, R.string.settings_group_backup_mode);
        mode = new BackupModeSwitch(activity, ui, this::setAutomatic);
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

    private void openPhoneSettings() {
        try {
            activity.startActivity(new Intent("com.android.settings.BACKUP_SETTINGS")
                    .setPackage("com.android.settings"));
            return;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            // Some manufacturers only expose backup controls through the Settings app.
        }
        try {
            activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            // The same instructions also apply if Settings is restricted on a managed device.
        }
        activity.toast(activity.getString(R.string.backup_phone_search));
    }

    private void showAlternate() {
        alternate = true;
        activity.render(true);
    }

    boolean backToOverview() {
        if (!alternate) return false;
        cancelActions();
        alternate = false;
        activity.render(true);
        return true;
    }

    void leave() {
        if (content != null) scriptSetup.dispose();
        content = null;
        mode = null;
        save = null;
        restore = null;
        last = null;
    }

    Object retainDraft() { return scriptSetup.retainDraft(); }

    void setResumed(boolean value) {
        resumed = value;
        if (value) refresh();
    }

    void refresh() {
        if (content == null) return;
        if (resumed && !activity.isFinishing() && !activity.isDestroyed()
                && pendingConsent == null && pendingAccount == null) {
            DriveBackups.ConsentPrompt request = backups.takeConsentPrompt();
            if (request != null) {
                requestConsent(request);
                return;
            }
        }
        content.removeAllViews();
        boolean waitingForDrive = backups.busy() || pendingConsent != null || pendingAccount != null;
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
        if (!backups.documentDriveLinked() && !backups.scriptLinked()) showAccount(actions);
        int status = backups.message();
        int caption = waitingForDrive ? R.string.backup_working : status == 0 ? backupStatus() : status;
        TextView state = ui.text(activity.getString(caption), 13, SUB, false);
        ui.pad(state, 2, 0, 7);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        actions.addView(state);
        boolean documentNeedsConnection = backups.documentDriveLinked() && (status == R.string.backup_document_permission
                || status == R.string.backup_read_failed || status == R.string.backup_write_failed);
        if (!backups.scriptLinked() && backups.cloudAvailable() && (documentNeedsConnection || !backups.documentDriveLinked()
                && (!backups.cloudLinked() || backups.accessNeeded() || documentFallback(status)))) {
            action(actions, R.string.backup_connect, false, editable,
                    () -> cloud(DriveBackups.CloudAction.CONNECT));
            if (backups.canChangeUnverifiedAccount()) {
                action(actions, R.string.backup_choose_other_account, false, editable,
                        () -> pickGoogleAccount(DriveBackups.CloudAction.CONNECT));
            }
        }
        if (backups.automaticPaused()) {
            action(actions, R.string.backup_resume_automatic, false, editable, backups::retryAutomaticSave);
        }
        if (!backups.linked() || backups.scriptLinked()) scriptSetup.render(content, editable);
        if (!alternate) action(content, R.string.backup_phone_title, false, editable, this::showAlternate);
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
        if (backups.cloudLinked() && !backups.automatic() && backups.lastSaved() == 0) return R.string.backup_first_manual;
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
        if (found.cloud != null && !backups.scriptLinked() && (status == R.string.backup_read_failed || documentFallback(status))) {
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
        if (backups.scriptLinked()) {
            cloud(DriveBackups.CloudAction.LOOK_UP);
        } else if (backups.documentDriveLinked() && (status == R.string.backup_read_failed || status == R.string.backup_document_permission)) {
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
        backups.cloudInteractive(action);
    }

    private void saveManually() {
        backups.saveManuallyInteractive();
    }

    private void setAutomatic(boolean automatic) {
        boolean turnedOn = automatic && !backups.automatic();
        backups.setAutomatic(automatic);
        if (turnedOn && backups.cloudAvailable() && !backups.linked() && scriptSetup.retainDraft() == null) {
            cloud(DriveBackups.CloudAction.CONNECT);
        }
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

    void saveState(Bundle state) {
        if (linkedOnEntry != null) state.putBoolean("backupLinkedOnEntry", linkedOnEntry);
        state.putBoolean("backupAlternate", alternate);
        if (pendingAccount != null) state.putString("backupAccountAction", pendingAccount.name());
        if (pendingConsent != null) state.putString("backupConsentAction", pendingConsent.name());
        state.putBoolean("backupGoogleChoosesConsentAccount", googleChoosesConsentAccount);
    }

    void restoreState(Bundle state) {
        if (state.containsKey("backupLinkedOnEntry")) linkedOnEntry = state.getBoolean("backupLinkedOnEntry");
        alternate = state.getBoolean("backupAlternate");
        String accountAction = state.getString("backupAccountAction");
        if (accountAction != null) pendingAccount = DriveBackups.CloudAction.valueOf(accountAction);
        String action = state.getString("backupConsentAction");
        if (action != null) pendingConsent = DriveBackups.CloudAction.valueOf(action);
        googleChoosesConsentAccount = state.getBoolean("backupGoogleChoosesConsentAccount");
    }

    void handleConsentResult(boolean approved, Intent data) {
        DriveBackups.CloudAction action = pendingConsent;
        if (action == null) return;
        pendingConsent = null;
        if (backups.finishConsent(action, approved, data, googleChoosesConsentAccount) && content != null) {
            pickGoogleAccount(action);
        } else {
            refresh();
        }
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
        } else if (data != null && data.getData() != null && content != null) {
            backups.inspect(data.getData(), data.getFlags());
        }
    }

    void cancelPendingRestore() {
        linkedOnEntry = null;
        alternate = false;
        cancelActions();
    }

    private void cancelActions() {
        if (content != null) {
            backups.cancelConsent();
            pendingConsent = null;
            pendingAccount = null;
            backups.cancelRestore();
        }
    }

    private String date(long date) {
        ZonedDateTime saved = Instant.ofEpochMilli(date).atZone(activity.settings.zone());
        return DisplayFormat.gregorianLabel(saved.toLocalDate(), activity.settings) + " · " + activity.time(saved);
    }
}
