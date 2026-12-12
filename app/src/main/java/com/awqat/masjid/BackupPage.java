package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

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
    static final int AUTHORIZE_DRIVE = 33;

    private final MainActivity activity;
    private final DriveBackups backups;
    private final Ui ui;
    private LinearLayout content;
    private BackupModeSwitch mode;
    private TextView save;
    private TextView restore;
    private TextView last;
    private boolean resumed;
    private long confirmingSnapshot;
    private DriveBackups.CloudAction pendingConsent;
    private boolean googleChoosesConsentAccount;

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
        last = ui.text("", 14, SUB, false);
        ui.pad(last, 2, 5, 7);
        last.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(last);
        content = ui.column();
        page.addView(content);
        boolean linked = backups.linked();
        page.addView(ui.text(activity.getString(linked ? R.string.backup_description
                : R.string.backup_phone_description), 14, SUB, false));
        if (!linked) {
            ui.gap(page, 6);
            page.addView(ui.text(activity.getString(R.string.backup_phone_restore), 14, SUB, false));
            page.addView(ui.quietButton(activity.getString(R.string.backup_phone_open), this::openPhoneSettings));
        }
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
                && pendingConsent == null) {
            DriveBackups.ConsentPrompt request = backups.takeConsentPrompt();
            if (request != null) {
                requestConsent(request);
                return;
            }
        }
        content.removeAllViews();
        boolean linked = backups.linked();
        boolean editable = !backups.busy() && pendingConsent == null;
        DriveBackups.Candidate found = backups.candidate();
        long savedAt = linked ? backups.lastSaved() : SystemSnapshot.lastSaved(activity);
        if (linked || confirmingSnapshot != savedAt) confirmingSnapshot = 0;
        boolean confirming = found != null || confirmingSnapshot != 0;
        mode.update(backups.automatic(), editable && !confirming);
        save.setEnabled(editable && !confirming);
        restore.setEnabled(editable && !confirming);
        String latest = savedAt == 0
                ? activity.getString(linked ? R.string.backup_never : R.string.backup_snapshot_never)
                : activity.getString(linked ? R.string.backup_last : R.string.backup_snapshot_last, date(savedAt));
        if (!latest.contentEquals(last.getText())) last.setText(latest);
        if (confirming) showConfirmation(found, editable);
        int message = editable ? backups.message() : R.string.backup_working;
        if (!linked && message == R.string.backup_drive_permission_pending) message = 0;
        if (message != 0 && (!confirming || !editable || found != null)) {
            TextView status = ui.text(activity.getString(message), 14, INK, false);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            ui.pad(status, 2, 0, 8);
            content.addView(status);
        }
    }

    private void showConfirmation(DriveBackups.Candidate found, boolean editable) {
        LinearLayout card = ui.card(content);
        ui.pad(card, 12, 10, 8);
        if (found != null) activity.note(card, activity.getString(R.string.backup_last, date(found.header.savedAt)));
        card.addView(ui.text(activity.getString(found == null
                ? R.string.backup_snapshot_restore_prompt : R.string.backup_replace_warning), 15, INK, true));
        ui.gap(card, 8);
        LinearLayout actions = ui.row();
        TextView confirm = ui.button(activity.getString(R.string.backup_snapshot_restore_yes), true,
                () -> confirmRestore(found));
        TextView cancel = ui.quietButton(activity.getString(R.string.backup_snapshot_restore_cancel), () -> {
            confirmingSnapshot = 0;
            if (found != null) backups.cancelRestore();
            refresh();
        });
        confirm.setEnabled(editable);
        cancel.setEnabled(editable);
        ui.weighted(actions, confirm);
        ui.weighted(actions, cancel);
        card.addView(actions);
        ui.gap(content, 10);
    }

    private void confirmRestore(DriveBackups.Candidate found) {
        if (backups.busy() || backups.candidate() != found) return;
        if (found != null) {
            if (found.cloud != null) backups.cloudInteractive(DriveBackups.CloudAction.RESTORE);
            else backups.restore();
        } else if (!backups.linked() && confirmingSnapshot != 0
                && confirmingSnapshot == SystemSnapshot.lastSaved(activity)) {
            confirmingSnapshot = 0;
            backups.restoreSnapshot();
        } else {
            refresh();
        }
    }

    private void findBackup() {
        if (backups.cloudLinked()) {
            if (backups.cloudAvailable()) backups.cloudInteractive(DriveBackups.CloudAction.LOOK_UP);
            else activity.toast(activity.getString(R.string.backup_drive_unavailable));
        } else if (backups.legacyLinked()) {
            backups.inspectLinked();
        } else {
            confirmingSnapshot = SystemSnapshot.lastSaved(activity);
            if (confirmingSnapshot == 0) activity.toast(activity.getString(R.string.backup_snapshot_unavailable));
            refresh();
        }
    }

    private void saveManually() {
        if (backups.linked()) backups.saveManuallyInteractive();
        else backups.saveSnapshot();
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

    void saveState(Bundle state) {
        state.putLong("confirmingSnapshot", confirmingSnapshot);
        if (pendingConsent != null) state.putString("backupConsentAction", pendingConsent.name());
        state.putBoolean("backupGoogleChoosesConsentAccount", googleChoosesConsentAccount);
    }

    void restoreState(Bundle state) {
        confirmingSnapshot = state.getLong("confirmingSnapshot");
        String action = state.getString("backupConsentAction");
        if (action != null) pendingConsent = DriveBackups.CloudAction.valueOf(action);
        googleChoosesConsentAccount = state.getBoolean("backupGoogleChoosesConsentAccount");
    }

    void handleConsentResult(boolean approved, Intent data) {
        DriveBackups.CloudAction action = pendingConsent;
        if (action == null) return;
        pendingConsent = null;
        backups.finishConsent(action, approved, data, googleChoosesConsentAccount);
        refresh();
    }

    void cancelPendingRestore() {
        confirmingSnapshot = 0;
        if (content != null) {
            backups.cancelConsent();
            pendingConsent = null;
            backups.cancelRestore();
        }
    }

    private String date(long date) {
        ZonedDateTime saved = Instant.ofEpochMilli(date).atZone(activity.settings.zone());
        return DisplayFormat.gregorianLabel(saved.toLocalDate(), activity.settings) + " · " + activity.time(saved);
    }
}
