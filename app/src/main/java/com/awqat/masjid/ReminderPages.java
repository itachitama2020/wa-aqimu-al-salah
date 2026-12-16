package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;
import static com.awqat.masjid.Ui.*;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

final class ReminderPages {
    private static final int GRID_MIN_WIDTH = 300;
    private final MainActivity activity;
    private final AppSettings settings;
    private final Ui ui;
    private ReminderEditor editor;
    private AlertDialog deleteDialog;
    private AlertDialog leaveDialog;
    private AlertDialog cardOptions;
    private String deletingId;
    private boolean showingHidden;

    ReminderPages(MainActivity activity) {
        this.activity = activity;
        settings = activity.settings;
        ui = activity.ui;
    }

    void render(LinearLayout page) {
        if (renderEditor(page)) return;
        boolean grid = settings.remindersGrid && fitsGrid();
        if (showingHidden) {
            renderHidden(page, grid);
            return;
        }
        ui.gap(page, 4);
        addCards(page, presetCards(), grid);
        TextView add = ui.button("+", true, () -> openEditor(null, null, false));
        add.setBackground(ui.shape(ACCENT, 24));
        add.setTextColor(BG);
        add.setTextSize(Ui.readableSize(28));
        add.setPadding(0, 0, 0, 0);
        add.setContentDescription(activity.getString(R.string.reminder_add_card));
        LinearLayout.LayoutParams addSize = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        addSize.gravity = Gravity.CENTER_HORIZONTAL;
        addSize.setMargins(0, ui.dp(2), 0, ui.dp(10));
        page.addView(add, addSize);
        addCards(page, personalCards(), grid);
        if (!activity.notificationsAllowed()) {
            ui.gap(page, 7);
            page.addView(ui.button(tr("تفعيل إشعارات التذكير"), false, activity::requestNotifications));
        }
        if (settings.reminderVisibility.hasHiddenCards()) {
            ui.gap(page, 8);
            page.addView(ui.button(activity.getString(R.string.reminder_hidden), false, () -> {
                showingHidden = true;
                activity.render(true);
            }));
        }
    }

    private void renderHidden(LinearLayout page, boolean grid) {
        page.addView(ui.quietButton(activity.getString(R.string.reminder_back_to_main), this::closeHidden));
        ui.title(page, activity.getString(R.string.reminder_hidden));
        activity.note(page, activity.getString(R.string.reminder_hidden_detail));
        ui.gap(page, 10);
        List<View> cards = presetCards();
        cards.addAll(personalCards());
        if (cards.isEmpty()) emptyCards(page, activity.getString(R.string.reminder_hidden_empty));
        else addCards(page, cards, grid);
    }

    private void emptyCards(LinearLayout page, String message) {
        LinearLayout empty = ui.card(page);
        ui.pad(empty, 13, 14, 14);
        empty.addView(ui.text(message, 15, SUB, false));
    }

    boolean showingHidden() { return showingHidden; }

    boolean closeHidden() {
        if (!showingHidden) return false;
        showingHidden = false;
        activity.render(true);
        return true;
    }

    private List<View> presetCards() {
        List<View> cards = new ArrayList<>();
        if (settings.reminderVisibility.isHidden(ReminderVisibility.Preset.FASTING) == showingHidden) {
            cards.add(preset(ReminderVisibility.Preset.FASTING, R.string.reminder_fasting,
                    PresetReminders.fastingEnabled(settings),
                    () -> PresetReminderPages.showFasting(activity, ui::showDialog)));
        }
        if (settings.reminderVisibility.isHidden(ReminderVisibility.Preset.DAILY) == showingHidden) {
            cards.add(preset(ReminderVisibility.Preset.DAILY, R.string.preset_dhikr_title,
                    PresetReminders.dhikrEnabled(settings),
                    () -> PresetReminderPages.showDhikr(activity, ui::showDialog)));
        }
        return cards;
    }

    private List<View> personalCards() {
        List<View> cards = new ArrayList<>();
        for (AppSettings.Reminder reminder : settings.reminders) {
            if (settings.reminderVisibility.isHidden(reminder.id) == showingHidden) {
                cards.add(personal(reminder));
            }
        }
        return cards;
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

    private LinearLayout card(String title, int color, boolean preset, boolean enabled, Consumer<Boolean> change) {
        LinearLayout card = preset ? ui.column() : ui.row();
        card.setMinimumHeight(ui.dp(68));
        var background = ui.shape(ReminderColors.blend(PAPER, color, preset ? 19 : 12), CARD_RADIUS_DP);
        background.setStroke(ui.dp(1), preset ? LINE : color);
        card.setBackground(background);
        card.setClipToOutline(true);
        ui.pad(card, 9, 3, 3);
        TextView name = ui.text(title, 15, INK, true);
        if (preset) {
            name.setTextSize(15);
            name.setLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
        } else {
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
        }
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (preset) card.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
        else ui.weighted(card, name);
        Switch control = new Switch(activity);
        control.setChecked(enabled);
        control.setMinHeight(ui.dp(TOUCH_TARGET_DP));
        control.setMinWidth(ui.dp(TOUCH_TARGET_DP));
        control.setGravity(Gravity.CENTER);
        control.setContentDescription(activity.getString(R.string.reminder_enabled_for, title));
        control.setOnCheckedChangeListener((button, checked) -> change.accept(checked));
        LinearLayout.LayoutParams switchSize = new LinearLayout.LayoutParams(WRAP, WRAP);
        if (preset) switchSize.gravity = Gravity.END;
        card.addView(control, switchSize);
        return card;
    }

    private View preset(ReminderVisibility.Preset preset, int label, boolean enabled, Runnable open) {
        String title = activity.getString(label);
        LinearLayout card = card(title, ReminderColors.PRESET_ACCENT, true, enabled, next -> setPresetEnabled(preset, next));
        cardAction(card, title, open, () -> presetOptions(preset, title));
        return card;
    }

    private View personal(AppSettings.Reminder reminder) {
        String label = activity.getString(R.string.reminder_edit_named, reminder.title);
        LinearLayout card = card(reminder.title, reminder.color, false, reminder.enabled,
                next -> setEnabled(reminder, next));
        cardAction(card, label, () -> openEditor(reminder, activity.today(), reminder.gregorian),
                () -> personalOptions(reminder));
        return card;
    }

    void presetOptions(ReminderVisibility.Preset preset, String title) {
        boolean hidden = settings.reminderVisibility.isHidden(preset);
        options(title, hidden, () -> {
            settings.reminderVisibility.setHidden(preset, !hidden);
            visibilityChanged();
        }, null);
    }

    private void personalOptions(AppSettings.Reminder reminder) {
        boolean hidden = settings.reminderVisibility.isHidden(reminder.id);
        options(reminder.title, hidden, () -> {
            settings.reminderVisibility.setHidden(reminder.id, !hidden);
            visibilityChanged();
        }, () -> remove(reminder));
    }

    private void visibilityChanged() {
        settings.saveReminderVisibility();
        activity.render(false);
    }

    private void options(String title, boolean hidden, Runnable visibility, Runnable delete) {
        String label = activity.getString(hidden ? R.string.reminder_unhide : R.string.reminder_hide);
        String[] labels = delete == null ? new String[]{label} : new String[]{label, tr("حذف")};
        cardOptions = new AlertDialog.Builder(activity).setTitle(title)
                .setItems(labels, (dialog, selected) -> {
                    if (selected == 0) visibility.run();
                    else delete.run();
                }).setNegativeButton(android.R.string.cancel, null).create();
        cardOptions.setOnDismissListener(dialog -> cardOptions = null);
        ui.showDialog(cardOptions);
    }

    private void cardAction(LinearLayout card, String label, Runnable action, Runnable options) {
        TypedValue foreground = new TypedValue();
        if (activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, foreground, true)
                && foreground.resourceId != 0) {
            card.setForeground(activity.getDrawable(foreground.resourceId));
        }
        card.setOnClickListener(view -> action.run());
        card.setOnLongClickListener(view -> {
            options.run();
            return true;
        });
        card.setFocusable(true);
        card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        card.setContentDescription(label);
    }

    private void setPresetEnabled(ReminderVisibility.Preset preset, boolean enabled) {
        if (preset == ReminderVisibility.Preset.FASTING) {
            PresetReminders.Fasting fasting = settings.presetFasting;
            if (enabled && fasting.days() == 0) fasting = fasting.withDays(PresetReminders.Fast.WHITE_DAYS.bit());
            settings.presetFasting = fasting.withEnabled(enabled);
        } else {
            EnumSet<PresetReminders.Kind> dhikr = PresetReminders.dhikrKinds();
            Set<PresetReminders.Kind> rules;
            if (enabled) {
                rules = settings.reminderVisibility.rememberedDailyRules();
                // Older paused groups could include sunrise as their only reminder.
                rules.retainAll(dhikr);
                if (rules.isEmpty()) rules = dhikr;
                settings.reminderVisibility.rememberDailyRules(EnumSet.noneOf(PresetReminders.Kind.class));
            } else {
                EnumSet<PresetReminders.Kind> paused = EnumSet.noneOf(PresetReminders.Kind.class);
                for (PresetReminders.Kind kind : dhikr) {
                    if (settings.presetDaily.get(kind).enabled()) paused.add(kind);
                }
                settings.reminderVisibility.rememberDailyRules(paused);
                rules = paused;
            }
            for (PresetReminders.Kind kind : dhikr) {
                settings.presetDaily.put(kind, settings.presetDaily.get(kind).withEnabled(enabled && rules.contains(kind)));
            }
        }
        activity.changed();
    }

    private void setEnabled(AppSettings.Reminder reminder, boolean enabled) {
        int index = settings.reminders.indexOf(reminder);
        if (index < 0 || reminder.enabled == enabled) return;
        settings.reminders.set(index, new AppSettings.Reminder(reminder.id, reminder.title, reminder.year,
                reminder.month, reminder.day, reminder.hour, reminder.minute, reminder.repeat, reminder.fixedCalendar,
                reminder.gregorian, enabled, reminder.weekdays, reminder.prayer, reminder.prayerOffset,
                reminder.repeatCount, reminder.sound, reminder.customSound, reminder.alertOptions, reminder.color));
        activity.changed();
    }

    void openEditor(AppSettings.Reminder reminder, LocalDate date, boolean gregorian) {
        editor = new ReminderEditor(activity, reminder, date, gregorian, this::complete, () -> leaveEditor(() -> activity.render(true)));
        activity.render(true);
    }

    boolean renderEditor(LinearLayout page) {
        if (editor == null) return false;
        editor.render(page);
        AppSettings.Reminder item = find(editor.editingId());
        if (item != null) page.addView(ui.quietButton(activity.getString(R.string.reminder_options), () ->
                personalOptions(item)));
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
                    if (settings.reminders.remove(reminder)) {
                        if (editor != null && reminder.id.equals(editor.editingId())) dismissEditor();
                        settings.reminderVisibility.setHidden(reminder.id, false);
                        activity.changed();
                    }
                }).setNegativeButton(android.R.string.cancel, null).create();
        deleteDialog.setOnDismissListener(dialog -> {
            deleteDialog = null;
            deletingId = null;
        });
        ui.showDialog(deleteDialog);
    }

    void saveState(Bundle state) {
        state.putBoolean("showingHiddenReminders", showingHidden);
        if (editor != null) state.putBundle("reminderEditor", editor.saveState());
        if (deletingId != null) state.putString("deletingReminder", deletingId);
    }

    void restoreState(Bundle state) {
        showingHidden = state.getBoolean("showingHiddenReminders");
        Bundle draft = state.getBundle("reminderEditor");
        if (draft != null) editor = new ReminderEditor(activity, draft, this::complete, () -> leaveEditor(() -> activity.render(true)));
        deletingId = state.getString("deletingReminder");
    }

    void resumeEditor() {
        if (editor != null) editor.restoreChooser();
        if (deletingId != null) {
            AppSettings.Reminder reminder = find(deletingId);
            if (reminder != null) remove(reminder);
            else deletingId = null;
        }
    }

    void closeDialogs() {
        if (editor != null) editor.closeChooser();
        if (deleteDialog != null) deleteDialog.dismiss();
        if (leaveDialog != null) leaveDialog.dismiss();
        if (cardOptions != null) cardOptions.dismiss();
    }

    void onSoundResult(int resultCode, Intent data) {
        if (editor != null) editor.onSoundResult(resultCode, data);
    }
}
