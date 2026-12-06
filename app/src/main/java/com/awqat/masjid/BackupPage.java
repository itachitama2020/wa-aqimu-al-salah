package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.function.Consumer;

final class BackupPage {
    static final int CREATE_DOCUMENT = 31;
    static final int OPEN_DOCUMENT = 32;

    private final MainActivity activity;
    private final DriveBackups backups;
    private final Ui ui;
    private LinearLayout content;
    private Boolean draftAutomatic;
    private Consumer<Boolean> chooseMode;

    BackupPage(MainActivity activity, DriveBackups backups) {
        this.activity = activity;
        this.backups = backups;
        ui = activity.ui;
    }

    void render(LinearLayout page, Runnable back, Boolean draftAutomatic, Consumer<Boolean> chooseMode) {
        this.draftAutomatic = draftAutomatic;
        this.chooseMode = chooseMode;
        TextView backButton = ui.quietButton(activity.getString(R.string.backup_back), back);
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(WRAP, WRAP);
        backSize.gravity = Gravity.START;
        page.addView(backButton, backSize);
        ui.gap(page, 5);
        ui.title(page, activity.getString(R.string.backup_title));
        activity.note(page, activity.getString(R.string.backup_description));
        if (activity.settings.settingsLocked) activity.note(page, activity.getString(R.string.backup_locked));
        ui.gap(page, 8);
        content = ui.column();
        page.addView(content);
        refresh();
    }

    void leave() {
        content = null;
        chooseMode = null;
    }

    void saveMode(boolean automatic) { backups.setAutomatic(automatic); }

    boolean savedMode() { return backups.automatic(); }

    void refresh() {
        if (content == null) return;
        content.removeAllViews();
        boolean editable = !backups.busy() && !activity.settings.settingsLocked;
        LinearLayout modes = ui.card(content);
        ui.pad(modes, 12, 4, 5);
        choice(modes, R.string.backup_auto, R.string.backup_auto_body, true, editable);
        String latest = backups.lastSaved() == 0 ? activity.getString(R.string.backup_never)
                : activity.getString(R.string.backup_last, date(backups.lastSaved()));
        TextView last = ui.text(latest, 12, SUB, false);
        ui.pad(last, 8, 0, 9);
        last.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        modes.addView(last);
        ui.line(modes);
        choice(modes, R.string.backup_manual, R.string.backup_manual_body, false, editable);

        ui.gap(content, 14);
        DriveBackups.Candidate found = backups.candidate();
        if (found != null) {
            showFound(content, found, editable);
            return;
        }
        int status = backups.message();
        String caption = activity.getString(backups.busy() ? R.string.backup_working : status != 0 ? status
                : !backups.linked() ? R.string.backup_choose_drive : backups.dirty()
                ? R.string.backup_pending : R.string.backup_linked);
        TextView state = ui.text(caption, 13, SUB, false);
        ui.pad(state, 2, 0, 7);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(state);
        if (backups.linked()) {
            action(content, R.string.backup_save_now, true, !backups.busy(), backups::saveNow);
            action(content, R.string.backup_new, false, editable, () -> pick(true));
        } else {
            action(content, R.string.backup_new, true, editable, () -> pick(true));
        }
        action(content, R.string.backup_restore_my_data, false, editable, () -> pick(false));
    }

    private void choice(LinearLayout parent, int title, int detail, boolean automatic, boolean editable) {
        boolean selected = (draftAutomatic == null ? backups.automatic() : draftAutomatic) == automatic;
        LinearLayout row = ui.row();
        ui.pad(row, 8, 7, 5);
        row.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        row.setSelected(selected);
        LinearLayout labels = ui.column();
        labels.addView(ui.text(activity.getString(title), 16, selected ? ACCENT : INK, true));
        labels.addView(ui.text(activity.getString(detail), 12, SUB, false));
        ui.weighted(row, labels);
        TextView check = ui.text(selected ? "✓" : "○", 21, ACCENT, true);
        check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(check);
        if (editable) {
            ui.action(row, selected ? SOFT : android.graphics.Color.TRANSPARENT, CONTROL_RADIUS_DP,
                    () -> chooseMode.accept(automatic));
            row.setContentDescription(activity.getString(title) + ". "
                    + activity.getString(selected ? R.string.backup_selected : R.string.backup_not_selected)
                    + ". " + activity.getString(detail));
            labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        } else if (selected) {
            row.setBackground(ui.shape(SOFT, CONTROL_RADIUS_DP));
        }
        parent.addView(row);
    }

    private void showFound(LinearLayout page, DriveBackups.Candidate found, boolean editable) {
        LinearLayout card = ui.card(page);
        ui.pad(card, 14, 13, 10);
        ui.title(card, activity.getString(R.string.backup_found));
        activity.note(card, date(found.header.savedAt));
        activity.note(card, activity.getString(R.string.backup_replace_warning));
        if (backups.busy()) activity.note(card, activity.getString(R.string.backup_working));
        else if (backups.message() != 0) activity.note(card, activity.getString(backups.message()));
        ui.gap(card, 6);
        action(card, R.string.backup_restore, true, editable, backups::restore);
        TextView cancel = ui.quietButton(activity.getString(android.R.string.cancel), backups::cancelRestore);
        cancel.setEnabled(!backups.busy());
        card.addView(cancel);
    }

    private void action(LinearLayout parent, int label, boolean primary, boolean enabled, Runnable action) {
        TextView button = ui.button(activity.getString(label), primary, action);
        button.setEnabled(enabled);
        parent.addView(button);
        ui.gap(parent, 7);
    }

    private void pick(boolean create) {
        Intent pick = new Intent(create ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(create ? BackupArchive.FILE_TYPE : "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if (create) pick.putExtra(Intent.EXTRA_TITLE, BackupArchive.DEFAULT_NAME);
        else pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{BackupArchive.FILE_TYPE, "application/octet-stream"});
        try {
            activity.startActivityForResult(pick, create ? CREATE_DOCUMENT : OPEN_DOCUMENT);
        } catch (ActivityNotFoundException unavailable) {
            activity.toast(activity.getString(R.string.backup_picker_unavailable));
        }
    }

    void handleResult(int request, Intent data) {
        if (data.getData() == null || activity.settings.settingsLocked) return;
        if (request == CREATE_DOCUMENT) backups.createAndSave(data.getData());
        else backups.inspect(data.getData(), data.getFlags());
    }

    void cancelPendingRestore() {
        if (content != null) backups.cancelRestore();
    }

    private String date(long date) {
        ZonedDateTime saved = Instant.ofEpochMilli(date).atZone(activity.settings.zone());
        return DisplayFormat.gregorianLabel(saved.toLocalDate()) + " · " + activity.time(saved);
    }
}
