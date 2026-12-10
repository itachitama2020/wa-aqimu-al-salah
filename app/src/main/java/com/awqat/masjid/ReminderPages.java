package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;
import static com.awqat.masjid.Ui.*;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class ReminderPages {
    private static final int GRID_MIN_WIDTH = 300;
    private final MainActivity activity;
    private final AppSettings settings;
    private final Ui ui;
    private ReminderEditor editor;
    private AlertDialog deleteDialog;
    private AlertDialog leaveDialog;
    private String deletingId;

    ReminderPages(MainActivity activity) {
        this.activity = activity;
        settings = activity.settings;
        ui = activity.ui;
    }

    void render(LinearLayout page) {
        if (renderEditor(page)) return;
        boolean grid = settings.remindersGrid && fitsGrid();
        ui.gap(page, 4);
        addCards(page, List.of(
                preset(R.string.reminder_fasting, PresetReminders.fastingEnabled(settings), grid,
                        () -> PresetReminderPages.showFasting(activity, ui::showDialog)),
                preset(R.string.reminder_dhikr_sunrise, PresetReminders.dhikrAndSunriseEnabled(settings), grid,
                        () -> PresetReminderPages.showDhikrAndSunrise(activity, ui::showDialog))), grid);
        ui.gap(page, 10);
        page.addView(ui.button(tr("إضافة تذكير"), true, () -> openEditor(null, null, false)));
        if (!activity.notificationsAllowed()) {
            ui.gap(page, 7);
            page.addView(ui.button(tr("تفعيل إشعارات التذكير"), false, activity::requestNotifications));
        }
        ui.gap(page, 13);
        ui.title(page, activity.getString(R.string.reminder_personal));
        ui.gap(page, 5);
        if (settings.reminders.isEmpty()) {
            LinearLayout empty = ui.card(page);
            ui.pad(empty, 13, 14, 14);
            empty.addView(ui.text(tr("لا توجد تذكيرات بعد"), 15, SUB, false));
            return;
        }
        List<View> cards = new ArrayList<>();
        Instant now = Instant.now();
        for (AppSettings.Reminder reminder : settings.reminders) cards.add(personal(reminder, now));
        addCards(page, cards, grid);
    }

    private boolean fitsGrid() {
        Configuration config = activity.getResources().getConfiguration();
        return config.screenWidthDp >= GRID_MIN_WIDTH && config.screenWidthDp / config.fontScale >= 285;
    }

    private void addCards(LinearLayout page, List<View> cards, boolean grid) {
        if (!grid) {
            for (View card : cards) {
                page.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
                ui.gap(page, 8);
            }
            return;
        }
        for (int index = 0; index < cards.size();) {
            LinearLayout row = ui.row();
            row.setGravity(Gravity.TOP);
            row.addView(cards.get(index++), new LinearLayout.LayoutParams(0, WRAP, 1));
            row.addView(new View(activity), new LinearLayout.LayoutParams(ui.dp(8), 1));
            View paired = index < cards.size() ? cards.get(index++) : new View(activity);
            row.addView(paired, new LinearLayout.LayoutParams(0, WRAP, 1));
            page.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            ui.gap(page, 8);
        }
    }

    private LinearLayout card() {
        LinearLayout card = ui.column();
        card.setBackground(ui.cardSurface());
        card.setClipToOutline(true);
        ui.pad(card, 11, 10, 10);
        return card;
    }

    private View preset(int label, boolean enabled, boolean grid, Runnable open) {
        LinearLayout card = card();
        card.setMinimumHeight(ui.dp(grid ? 108 : 88));
        card.addView(ui.text(activity.getString(label), 16, INK, true));
        ui.gap(card, 4);
        card.addView(ui.text(enabledLabel(enabled), 13, enabled ? ACCENT : SUB, true));
        for (int index = 0; index < card.getChildCount(); index++) {
            card.getChildAt(index).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        cardAction(card, activity.getString(label) + ". " + enabledLabel(enabled), open);
        return card;
    }

    private View personal(AppSettings.Reminder reminder, Instant now) {
        LinearLayout card = card();
        String label = activity.getString(R.string.reminder_edit_named, reminder.title);
        TextView title = ui.text(reminder.title, 16, INK, true);
        card.addView(title);
        String time = ReminderEditor.timeSummary(activity, reminder.prayer, reminder.prayerOffset,
                reminder.hour, reminder.minute);
        card.addView(ui.text(tr(reminder.repeat.label) + " · " + time, 13, SUB, false));
        ZonedDateTime next = reminder.enabled ? AlertScheduler.nextReminder(settings, reminder, now) : null;
        boolean ended = reminder.enabled && next == null && reminder.repeatCount > 0;
        if (next != null) {
            String date = reminder.gregorian ? DisplayFormat.gregorianLabel(next.toLocalDate(), settings)
                    : DisplayFormat.hijriLabel(reminder.date(next.toLocalDate(), settings));
            ui.gap(card, 4);
            card.addView(ui.text(tr("التالي  •  ") + date + " · " + activity.time(next), 12, ACCENT, false));
        } else if (reminder.enabled && !ended) {
            card.addView(ui.text(tr("لا يوجد موعد قادم"), 12, SUB, false));
        }
        ui.gap(card, 4);
        Switch enabled = new Switch(activity);
        enabled.setText(ended ? activity.getString(R.string.reminder_ended) : enabledLabel(reminder.enabled));
        enabled.setTextColor(INK);
        enabled.setTextSize(Ui.readableSize(14));
        enabled.setMinHeight(ui.dp(TOUCH_TARGET_DP));
        enabled.setChecked(reminder.enabled);
        enabled.setContentDescription(activity.getString(R.string.reminder_enabled_for, reminder.title));
        if (ended && android.os.Build.VERSION.SDK_INT >= 30) {
            enabled.setStateDescription(activity.getString(R.string.reminder_ended));
        }
        enabled.setOnCheckedChangeListener((button, checked) -> setEnabled(reminder, checked));
        card.addView(enabled);
        TextView delete = ui.quietButton(tr("حذف"), () -> remove(reminder));
        delete.setContentDescription(activity.getString(R.string.reminder_delete_named, reminder.title));
        card.addView(delete);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cardAction(card, label, () -> openEditor(reminder, activity.today(), reminder.gregorian));
        return card;
    }

    private void cardAction(LinearLayout card, String label, Runnable action) {
        TypedValue foreground = new TypedValue();
        if (activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, foreground, true)
                && foreground.resourceId != 0) {
            card.setForeground(activity.getDrawable(foreground.resourceId));
        }
        card.setOnClickListener(view -> action.run());
        card.setFocusable(true);
        card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        card.setContentDescription(label);
    }

    private String enabledLabel(boolean enabled) {
        return activity.getString(enabled ? R.string.reminder_on : R.string.reminder_off);
    }

    private void setEnabled(AppSettings.Reminder reminder, boolean enabled) {
        int index = settings.reminders.indexOf(reminder);
        if (index < 0 || reminder.enabled == enabled) return;
        settings.reminders.set(index, new AppSettings.Reminder(reminder.id, reminder.title, reminder.year,
                reminder.month, reminder.day, reminder.hour, reminder.minute, reminder.repeat, reminder.fixedCalendar,
                reminder.gregorian, enabled, reminder.weekdays, reminder.prayer, reminder.prayerOffset,
                reminder.repeatCount, reminder.sound, reminder.customSound));
        activity.changed();
    }

    void openEditor(AppSettings.Reminder reminder, LocalDate date, boolean gregorian) {
        editor = new ReminderEditor(activity, reminder, date, gregorian, this::complete, () -> leaveEditor(() -> activity.render(true)));
        activity.render(true);
    }

    boolean renderEditor(LinearLayout page) {
        if (editor == null) return false;
        editor.render(page);
        return true;
    }

    boolean hasEditor() { return editor != null; }

    boolean leaveEditor(Runnable leave) {
        if (editor == null) return false;
        if (!editor.dirty()) {
            dismissEditor();
            leave.run();
        } else if (leaveDialog == null) {
            leaveDialog = new AlertDialog.Builder(activity).setTitle(R.string.reminder_discard_title)
                    .setPositiveButton(R.string.reminder_discard, (dialog, which) -> {
                        dismissEditor();
                        leave.run();
                    }).setNegativeButton(android.R.string.cancel, null).create();
            leaveDialog.setOnDismissListener(dialog -> leaveDialog = null);
            ui.showDialog(leaveDialog);
        }
        return true;
    }

    private void complete(AppSettings.Reminder saved) {
        AppSettings.Reminder former = find(saved.id);
        if (former == null) settings.reminders.add(saved);
        else settings.reminders.set(settings.reminders.indexOf(former), saved);
        dismissEditor();
        activity.changed();
        activity.openTab(2);
        activity.toast(tr("تم حفظ التذكير"));
    }

    private void dismissEditor() {
        editor.closeChooser();
        editor = null;
    }

    private AppSettings.Reminder find(String id) {
        for (AppSettings.Reminder reminder : settings.reminders) {
            if (reminder.id.equals(id)) return reminder;
        }
        return null;
    }

    private void remove(AppSettings.Reminder reminder) {
        deletingId = reminder.id;
        deleteDialog = new AlertDialog.Builder(activity).setTitle(tr("حذف التذكير؟")).setMessage(reminder.title)
                .setPositiveButton(tr("حذف"), (dialog, which) -> {
                    settings.reminders.remove(reminder);
                    activity.changed();
                }).setNegativeButton(android.R.string.cancel, null).create();
        deleteDialog.setOnDismissListener(dialog -> {
            deleteDialog = null;
            deletingId = null;
        });
        ui.showDialog(deleteDialog);
    }

    void saveState(Bundle state) {
        if (editor != null) state.putBundle("reminderEditor", editor.saveState());
        if (deletingId != null) state.putString("deletingReminder", deletingId);
    }

    void restoreState(Bundle state) {
        Bundle draft = state.getBundle("reminderEditor");
        if (draft != null) editor = new ReminderEditor(activity, draft, this::complete, () -> leaveEditor(() -> activity.render(true)));
        deletingId = state.getString("deletingReminder");
    }

    void resumeEditor() {
        if (editor != null) editor.restoreChooser();
        else if (deletingId != null) {
            AppSettings.Reminder reminder = find(deletingId);
            if (reminder != null) remove(reminder);
            else deletingId = null;
        }
    }

    void closeDialogs() {
        if (editor != null) editor.closeChooser();
        if (deleteDialog != null) deleteDialog.dismiss();
        if (leaveDialog != null) leaveDialog.dismiss();
    }

    void onSoundResult(int resultCode, Intent data) {
        if (editor != null) editor.onSoundResult(resultCode, data);
    }
}
