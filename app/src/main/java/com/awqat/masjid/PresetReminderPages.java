package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class PresetReminderPages {
    static final int SOUND_REQUEST = 35;
    private static final String STATE = "presetReminderDraft";
    private static final Map<MainActivity, Form> FORMS = new IdentityHashMap<>();

    private PresetReminderPages() {}

    static void showFasting(MainActivity activity, Consumer<AlertDialog> presenter) {
        open(activity, presenter, true);
    }

    static void showDhikr(MainActivity activity, Consumer<AlertDialog> presenter) {
        open(activity, presenter, false);
    }

    private static void open(MainActivity activity, Consumer<AlertDialog> presenter, boolean fasting) {
        if (hasForm(activity)) return;
        FORMS.put(activity, new Form(activity, presenter, fasting, null));
        activity.render(true);
    }

    static boolean render(MainActivity activity, LinearLayout page) {
        Form form = FORMS.get(activity);
        if (form == null) return false;
        form.renderInto(page);
        return true;
    }

    static boolean hasForm(MainActivity activity) { return FORMS.containsKey(activity); }

    static boolean leave(MainActivity activity, Runnable after) {
        Form form = FORMS.get(activity);
        if (form == null) return false;
        form.leave(after);
        return true;
    }

    static void destroy(MainActivity activity) {
        Form form = FORMS.remove(activity);
        if (form != null) {
            form.clearOffsetControls();
            if (form.detailDialog != null) form.detailDialog.dismiss();
        }
    }

    static void saveState(MainActivity activity, Bundle state) {
        Form form = FORMS.get(activity);
        if (form != null) state.putBundle(STATE, form.state());
    }

    static void restoreState(MainActivity activity, Bundle state) {
        if (state == null) return;
        Bundle saved = state.getBundle(STATE);
        if (saved != null) {
            FORMS.put(activity, new Form(activity, activity.ui::showDialog, saved.getBoolean("fasting"), saved));
        }
    }

    static void onSoundResult(MainActivity activity, int result, Intent data) {
        Form form = FORMS.get(activity);
        if (form != null) form.soundResult(result, data);
    }

    private static final class Form {
        private final MainActivity activity;
        private final Consumer<AlertDialog> presenter;
        private final Ui ui;
        private final boolean fasting;
        private final AppSettings draft;
        private final Bundle baseline;
        private LinearLayout body;
        private TextView save;
        private AlertDialog detailDialog;
        private AlertDialog timeDialog;
        private TimePicker timePicker;
        private PrayerOffsetControl fastingOffset;
        private PrayerOffsetControl suhoorOffset;
        private final Map<PresetReminders.Kind, PrayerOffsetControl> dailyOffsets =
                new EnumMap<>(PresetReminders.Kind.class);
        private PresetReminders.Kind timingKind;
        private Bundle restoredEditor;
        private String pendingSound;

        Form(MainActivity activity, Consumer<AlertDialog> presenter, boolean fasting, Bundle saved) {
            this.activity = activity;
            this.presenter = presenter;
            ui = activity.ui;
            this.fasting = fasting;
            draft = new AppSettings(activity);
            baseline = draft.snapshot();
            if (saved != null) {
                Bundle changes = saved.getBundle("changes");
                Bundle original = saved.getBundle("original");
                if (changes != null && original != null) {
                    Bundle rehydrated = new Bundle(baseline);
                    if (fasting) {
                        rehydrated.putAll(changes);
                        baseline.putAll(original);
                    } else {
                        // Ignore obsolete sunrise edits from the former combined card.
                        for (PresetReminders.Kind kind : PresetReminders.dhikrKinds()) {
                            if (!changes.containsKey(kind.key)) continue;
                            rehydrated.putString(kind.key, changes.getString(kind.key));
                            baseline.putString(kind.key, original.getString(kind.key));
                        }
                    }
                    draft.restoreSnapshot(rehydrated);
                }
                pendingSound = saved.getString("pendingSound");
                restoredEditor = saved.getBundle("editor");
                String sunrise = PresetReminders.Kind.SUNRISE.name();
                if (sunrise.equals(pendingSound)) pendingSound = null;
                if (restoredEditor != null && sunrise.equals(restoredEditor.getString("kind"))) restoredEditor = null;
            }
        }

        void renderInto(LinearLayout page) {
            TextView back = ui.quietButton(activity.getString(R.string.preset_back), activity::onBackPressed);
            LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(WRAP, WRAP);
            backSize.gravity = Gravity.START;
            page.addView(back, backSize);
            ui.gap(page, 4);
            ui.title(page, activity.getString(fasting ? R.string.preset_fasting_title : R.string.preset_dhikr_title));
            body = ui.card(page);
            ui.pad(body, 8, 4, 10);
            ui.gap(page, 12);
            save = ui.button(activity.getString(R.string.settings_save), true, this::save);
            page.addView(save, new LinearLayout.LayoutParams(MATCH, WRAP));
            page.addView(ui.quietButton(activity.getString(R.string.reminder_options), this::showCardOptions));
            render();
            if (restoredEditor != null) page.post(this::reopenTimingEditor);
        }

        private void showCardOptions() {
            ReminderVisibility.Preset kind = fasting ? ReminderVisibility.Preset.FASTING : ReminderVisibility.Preset.DAILY;
            AppSettings settings = activity.settings;
            boolean hidden = settings.reminderVisibility.isHidden(kind);
            String action = activity.getString(hidden ? R.string.reminder_unhide : R.string.reminder_hide);
            show(new AlertDialog.Builder(activity)
                    .setTitle(fasting ? R.string.reminder_fasting : R.string.preset_dhikr_title)
                    .setItems(new String[]{action}, (dialog, selected) -> {
                        settings.reminderVisibility.setHidden(kind, !hidden);
                        settings.saveReminderVisibility();
                    }).setNegativeButton(android.R.string.cancel, null).create());
        }

        void leave(Runnable after) {
            if (!dirty()) {
                destroy(activity);
                after.run();
                return;
            }
            show(new AlertDialog.Builder(activity).setTitle(R.string.settings_unsaved)
                    .setMessage(R.string.settings_unsaved_body).setPositiveButton(R.string.settings_keep_editing, null)
                    .setNegativeButton(R.string.settings_discard, (dialog, button) -> {
                        destroy(activity);
                        after.run();
                    }).create());
        }

        Bundle state() {
            Bundle state = new Bundle();
            state.putBoolean("fasting", fasting);
            state.putString("pendingSound", pendingSound);
            Bundle changes = draft.draftChanges(baseline);
            Bundle original = new Bundle(baseline);
            for (String key : baseline.keySet()) if (!changes.containsKey(key)) original.remove(key);
            state.putBundle("changes", changes);
            state.putBundle("original", original);
            if (timeDialog != null && timeDialog.isShowing()) {
                Bundle editor = new Bundle();
                editor.putString("kind", timingKind == null ? "fasting" : timingKind.name());
                editor.putInt("clock", timePicker.getHour() * 60 + timePicker.getMinute());
                state.putBundle("editor", editor);
            } else {
                if (fastingOffset != null) captureOffsetState(state, "fasting", fastingOffset);
                if (suhoorOffset != null) captureOffsetState(state, PresetReminders.WHITE_SUHOOR, suhoorOffset);
                for (var entry : dailyOffsets.entrySet()) {
                    captureOffsetState(state, entry.getKey().name(), entry.getValue());
                }
            }
            return state;
        }

        private void captureOffsetState(Bundle state, String kind, PrayerOffsetControl control) {
            Bundle picker = control.editorState();
            if (picker == null) return;
            Bundle editor = new Bundle();
            editor.putString("kind", kind);
            editor.putBundle("offsetPicker", picker);
            state.putBundle("editor", editor);
        }

        private void reopenTimingEditor() {
            Bundle editor = restoredEditor;
            restoredEditor = null;
            if (editor == null) return;
            String target = editor.getString("kind", "fasting");
            if (PresetReminders.WHITE_SUHOOR.equals(target)) {
                if (suhoorOffset != null) suhoorOffset.restoreEditor(editor.getBundle("offsetPicker"));
                return;
            }
            PresetReminders.Kind kind = "fasting".equals(target) ? null : PresetReminders.Kind.valueOf(target);
            if (editor.containsKey("clock")) {
                time(kind, editor.getInt("clock"));
            } else if (editor.containsKey("offsetPicker")) {
                PrayerOffsetControl control = kind == null ? fastingOffset : dailyOffsets.get(kind);
                if (control != null) control.restoreEditor(editor.getBundle("offsetPicker"));
            }
        }

        private boolean dirty() { return !draft.draftChanges(baseline).isEmpty(); }

        private void save() {
            if (!dirty()) return;
            draft.saveChanges(baseline);
            AppSettings persisted = new AppSettings(activity);
            activity.settings.presetFasting = persisted.presetFasting;
            activity.settings.whiteSuhoor = persisted.whiteSuhoor;
            activity.settings.presetDaily = persisted.presetDaily;
            activity.refreshSchedule();
            destroy(activity);
            activity.render(true);
            activity.toast(activity.getString(R.string.settings_saved));
        }

        private void render() {
            clearOffsetControls();
            body.removeAllViews();
            if (fasting) renderFasting();
            else for (PresetReminders.Kind kind : PresetReminders.dhikrKinds()) renderDaily(kind);
            updateSaveVisibility();
        }

        private void updateSaveVisibility() { save.setVisibility(dirty() ? View.VISIBLE : View.GONE); }

        private void clearOffsetControls() {
            if (fastingOffset != null) fastingOffset.dismissEditor();
            fastingOffset = null;
            if (suhoorOffset != null) suhoorOffset.dismissEditor();
            suhoorOffset = null;
            for (PrayerOffsetControl control : dailyOffsets.values()) control.dismissEditor();
            dailyOffsets.clear();
        }

        private void renderFasting() {
            PresetReminders.Fasting value = draft.presetFasting;
            check(R.string.preset_fasting_enabled, value.enabled(), next -> replaceFasting(draft.presetFasting.withEnabled(next)));
            int firstSetting = body.getChildCount();
            heading(R.string.preset_fasting_days);
            for (PresetReminders.Fast day : PresetReminders.Fast.values()) {
                check(day.label, value.included(day), included -> {
                    PresetReminders.Fasting current = draft.presetFasting;
                    int days = included ? current.days() | day.bit() : current.days() & ~day.bit();
                    draft.presetFasting = current.withDays(days);
                    updateSaveVisibility();
                });
            }
            ui.line(body);
            heading(R.string.fasting_selected_reminder);
            action(R.string.preset_anchor, fastingAnchorLabel(value.anchor()), () -> chooseFastingAnchor(draft.presetFasting));
            if (value.anchor() == PresetReminders.FastingAnchor.CLOCK) {
                action(R.string.preset_fasting_time, clock(value.clock()), () -> time(null, value.clock()));
            } else {
                fastingOffset = relativeTime(fastingOffsetLabel(value.anchor()), value.anchor().maxOffset(),
                        value.offset(), minutes -> {
                            draft.presetFasting = draft.presetFasting.withOffset(minutes);
                            updateSaveVisibility();
                        });
                if (value.anchor() != PresetReminders.FastingAnchor.FASTING_FAJR) {
                    activity.note(body, activity.getString(R.string.preset_fasting_previous_offset_hint));
                }
            }
            action(R.string.preset_sound, soundLabel(value.sound()), () -> chooseSound(null, value.sound()));
            if (!value.enabled()) disableFrom(firstSetting);
            new AlertOptionControls(activity, body, value.alertOptions(), value.enabled(), next -> {
                draft.presetFasting = draft.presetFasting.withAlertOptions(next);
                updateSaveVisibility();
            });
            ui.line(body);
            renderWhiteSuhoor(value.enabled());
        }

        private void renderWhiteSuhoor(boolean active) {
            var rule = draft.whiteSuhoor;
            int firstSetting = body.getChildCount();
            check(R.string.white_suhoor_enabled, rule.enabled(), enabled -> {
                draft.whiteSuhoor = draft.whiteSuhoor.withEnabled(enabled);
                render();
            });
            suhoorOffset = relativeTime(R.string.white_suhoor_lead, -1, rule.offset(), minutes -> {
                draft.whiteSuhoor = draft.whiteSuhoor.withOffset(minutes);
                updateSaveVisibility();
            });
            action(R.string.white_suhoor_sound, soundLabel(rule.sound()),
                    () -> chooseSoundFor(PresetReminders.WHITE_SUHOOR, rule.sound()));
            if (!active || !rule.enabled()) disableFrom(active ? firstSetting + 1 : firstSetting);
            new AlertOptionControls(activity, body, rule.alertOptions(), active && rule.enabled(), next -> {
                draft.whiteSuhoor = draft.whiteSuhoor.withAlertOptions(next);
                updateSaveVisibility();
            });
        }

        private void disableFrom(int first) {
            for (int index = first; index < body.getChildCount(); index++) {
                View row = body.getChildAt(index);
                row.setAlpha(.42f);
                disable(row);
            }
        }

        private void disable(View view) {
            view.setEnabled(false);
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) disable(group.getChildAt(i));
            }
        }

        private int fastingOffsetLabel(PresetReminders.FastingAnchor anchor) {
            return anchor == PresetReminders.FastingAnchor.FASTING_FAJR
                    ? R.string.preset_fasting_fajr_offset : R.string.preset_fasting_offset;
        }

        private String fastingAnchorLabel(PresetReminders.FastingAnchor anchor) {
            return switch (anchor) {
                case CLOCK -> activity.getString(R.string.preset_anchor_clock);
                case FASTING_FAJR -> activity.getString(R.string.preset_fasting_day_fajr);
                default -> activity.getString(R.string.preset_fasting_previous_prayer, L10n.tr(anchor.prayer.label));
            };
        }

        private void chooseFastingAnchor(PresetReminders.Fasting value) {
            var anchors = PresetReminders.FastingAnchor.values();
            String[] labels = new String[anchors.length];
            for (int index = 0; index < anchors.length; index++) labels[index] = fastingAnchorLabel(anchors[index]);
            show(timingDialog(R.string.preset_anchor, true)
                    .setSingleChoiceItems(labels, value.anchor().ordinal(), (dialog, index) -> {
                        dialog.dismiss();
                        replaceFasting(value.withAnchor(anchors[index]));
                    }).setNegativeButton(android.R.string.cancel, null).create());
        }

        private void replaceFasting(PresetReminders.Fasting value) {
            draft.presetFasting = value;
            render();
        }

        private void renderDaily(PresetReminders.Kind kind) {
            PresetReminders.Daily value = draft.presetDaily.get(kind);
            if (kind != PresetReminders.Kind.MORNING) ui.line(body);
            check(kind.label, value.enabled(), enabled -> replaceDaily(kind, draft.presetDaily.get(kind).withEnabled(enabled)));
            if (!value.enabled()) return;
            action(R.string.preset_anchor, anchorLabel(value.anchor()), () -> chooseAnchor(kind, draft.presetDaily.get(kind)));
            if (value.anchor() == PresetReminders.Anchor.CLOCK) {
                action(R.string.preset_clock, clock(value.clock()), () ->
                        time(kind, value.clock()));
            } else {
                dailyOffsets.put(kind, relativeTime(R.string.preset_offset, PresetReminders.MAX_OFFSET,
                        value.offset(), minutes -> {
                            PresetReminders.Daily current = draft.presetDaily.get(kind);
                            draft.presetDaily.put(kind, new PresetReminders.Daily(current.enabled(),
                                    current.anchor(), minutes, current.clock(), current.days(), current.sound(),
                                    current.alertOptions()));
                            updateSaveVisibility();
                        }));
            }
            action(R.string.preset_weekdays, daysLabel(value.days()), () -> chooseDays(kind, draft.presetDaily.get(kind)));
            action(R.string.preset_sound, soundLabel(value.sound()), () -> chooseSound(kind, value.sound()));
            new AlertOptionControls(activity, body, value.alertOptions(), true, next -> {
                draft.presetDaily.put(kind, draft.presetDaily.get(kind).withAlertOptions(next));
                updateSaveVisibility();
            });
        }

        private void replaceDaily(PresetReminders.Kind kind, PresetReminders.Daily value) {
            draft.presetDaily.put(kind, value);
            render();
        }

        private void check(int label, boolean value, Consumer<Boolean> changed) {
            CheckBox toggle = new CheckBox(activity);
            toggle.setText(label == R.string.preset_fast_white_days
                    ? activity.getString(label, DisplayFormat.digits("13–15")) : activity.getString(label));
            toggle.setTextColor(INK);
            toggle.setMinHeight(ui.dp(TOUCH_TARGET_DP));
            toggle.setPaddingRelative(ui.dp(8), 0, ui.dp(8), 0);
            toggle.setChecked(value);
            toggle.setOnCheckedChangeListener((button, selected) -> changed.accept(selected));
            body.addView(toggle, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        private void heading(int label) {
            var heading = ui.text(activity.getString(label), 15, INK, true);
            if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            ui.pad(heading, 10, 8, 0);
            body.addView(heading);
        }

        private void action(int title, String value, Runnable action) {
            LinearLayout row = ui.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            ui.pad(row, 10, 8, 8);
            row.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
            LinearLayout labels = ui.column();
            labels.addView(ui.text(activity.getString(title), 15, INK, true));
            labels.addView(ui.text(value, 13, SUB, false));
            labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            ui.weighted(row, labels);
            ui.action(row, PAPER, CONTROL_RADIUS_DP, action);
            row.setContentDescription(activity.getString(title) + ". " + value);
            body.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        private String clock(int minutes) {
            return activity.clockTime(minutes / 60, minutes % 60);
        }

        private void time(PresetReminders.Kind kind, int initial) {
            int title = kind == null ? R.string.preset_fasting_time : R.string.preset_clock;
            TimePicker picker = new TimePicker(activity);
            picker.setIs24HourView(draft.use24Hour);
            picker.setHour(initial / 60);
            picker.setMinute(initial % 60);
            ScrollView viewport = new ScrollView(activity);
            viewport.addView(picker);
            AlertDialog popup = timingDialog(title, kind == null).setView(viewport)
                    .setPositiveButton(R.string.preset_apply, (ignored, button) -> {
                        picker.clearFocus();
                        int at = picker.getHour() * 60 + picker.getMinute();
                        if (kind == null) {
                            replaceFasting(draft.presetFasting.withClock(at));
                        } else {
                            PresetReminders.Daily current = draft.presetDaily.get(kind);
                            replaceDaily(kind, new PresetReminders.Daily(current.enabled(), current.anchor(), current.offset(),
                                    at, current.days(), current.sound(), current.alertOptions()));
                        }
                    }).setNegativeButton(android.R.string.cancel, null).create();
            timingKind = kind;
            timeDialog = popup;
            timePicker = picker;
            show(popup);
        }

        private String anchorLabel(PresetReminders.Anchor anchor) {
            if (anchor == PresetReminders.Anchor.CLOCK) return activity.getString(R.string.preset_anchor_clock);
            return activity.getString(R.string.preset_anchor_prayer, L10n.tr(anchor.prayer.label));
        }

        private void chooseAnchor(PresetReminders.Kind kind, PresetReminders.Daily value) {
            PresetReminders.Anchor[] anchors = PresetReminders.Anchor.values();
            String[] names = new String[anchors.length];
            for (int index = 0; index < anchors.length; index++) names[index] = anchorLabel(anchors[index]);
            show(new AlertDialog.Builder(activity).setTitle(R.string.preset_anchor)
                    .setSingleChoiceItems(names, value.anchor().ordinal(), (choice, index) -> {
                        choice.dismiss();
                        replaceDaily(kind, new PresetReminders.Daily(true, anchors[index], value.offset(),
                                value.clock(), value.days(), value.sound(), value.alertOptions()));
                    }).setNegativeButton(android.R.string.cancel, null).create());
        }

        private PrayerOffsetControl relativeTime(int label, int maximum, int initial, IntConsumer onChanged) {
            LinearLayout section = ui.column();
            ui.pad(section, 10, 6, 6);
            section.addView(ui.text(activity.getString(label), 15, INK, true));
            ui.gap(section, 6);
            PrayerOffsetControl control = new PrayerOffsetControl(activity, -PresetReminders.MAX_OFFSET,
                    maximum, initial, onChanged);
            section.addView(control, new LinearLayout.LayoutParams(MATCH, WRAP));
            body.addView(section, new LinearLayout.LayoutParams(MATCH, WRAP));
            return control;
        }

        private AlertDialog.Builder timingDialog(int heading, boolean fasting) {
            AlertDialog.Builder builder = new AlertDialog.Builder(activity);
            if (!fasting) return builder.setTitle(heading);
            TextView title = ui.text(activity.getString(heading), 20, INK, true);
            title.setGravity(Gravity.START);
            ui.pad(title, 20, 16, 6);
            if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            return builder.setCustomTitle(title);
        }

        private String daysLabel(int days) {
            if (days == PresetReminders.ALL_WEEKDAYS) return activity.getString(R.string.preset_weekdays_all);
            if (days == 0) return activity.getString(R.string.preset_weekdays_none);
            return activity.getString(R.string.preset_weekdays_some, DisplayFormat.digits(Integer.toString(Integer.bitCount(days))));
        }

        private void chooseDays(PresetReminders.Kind kind, PresetReminders.Daily value) {
            DayOfWeek[] days = DayOfWeek.values();
            String[] labels = new String[days.length];
            boolean[] checked = new boolean[days.length];
            for (int index = 0; index < days.length; index++) {
                labels[index] = days[index].getDisplayName(TextStyle.FULL, L10n.locale());
                checked[index] = value.included(days[index]);
            }
            show(new AlertDialog.Builder(activity).setTitle(R.string.preset_weekdays)
                    .setMultiChoiceItems(labels, checked, (choice, index, selected) -> checked[index] = selected)
                    .setPositiveButton(R.string.preset_apply, (choice, button) -> {
                        int mask = 0;
                        for (int index = 0; index < days.length; index++) if (checked[index]) mask |= PresetReminders.dayBit(days[index]);
                        replaceDaily(kind, new PresetReminders.Daily(true, value.anchor(), value.offset(), value.clock(),
                                mask, value.sound(), value.alertOptions()));
                    }).setNegativeButton(android.R.string.cancel, null).create());
        }

        private String soundLabel(PresetReminders.Sound sound) {
            return ReminderSoundPicker.label(activity, sound.type(), sound.custom());
        }

        private void chooseSound(PresetReminders.Kind kind, PresetReminders.Sound value) {
            chooseSoundFor(kind == null ? "fasting" : kind.name(), value);
        }

        private void chooseSoundFor(String target, PresetReminders.Sound value) {
            AppSettings.ReminderSound[] sounds = AppSettings.ReminderSound.values();
            String[] names = new String[sounds.length];
            for (int index = 0; index < sounds.length; index++) names[index] = ReminderSoundPicker.label(activity, sounds[index], "");
            show(new AlertDialog.Builder(activity).setTitle(R.string.preset_sound)
                    .setSingleChoiceItems(names, value.type().ordinal(), (choice, index) -> {
                        choice.dismiss();
                        AppSettings.ReminderSound selected = sounds[index];
                        if (selected == AppSettings.ReminderSound.CUSTOM) {
                            pendingSound = target;
                            try {
                                activity.startActivityForResult(
                                        ReminderSoundPicker.deviceIntent(activity, value.type(), value.custom()), SOUND_REQUEST);
                            } catch (ActivityNotFoundException | SecurityException unavailable) {
                                pendingSound = null;
                                activity.toast(activity.getString(R.string.preset_sound_unavailable));
                            }
                        } else {
                            setSound(target, new PresetReminders.Sound(selected, ""));
                        }
                    }).setNegativeButton(android.R.string.cancel, null).create());
        }

        void soundResult(int result, Intent data) {
            String target = pendingSound;
            pendingSound = null;
            if (target == null || result != Activity.RESULT_OK) return;
            PresetReminders.Sound selected = ReminderSoundPicker.parseResult(data);
            if (selected == null) {
                activity.toast(activity.getString(R.string.preset_orphan_sound));
                return;
            }
            setSound(target, selected);
        }

        private void setSound(String target, PresetReminders.Sound sound) {
            if (PresetReminders.WHITE_SUHOOR.equals(target)) {
                draft.whiteSuhoor = draft.whiteSuhoor.withSound(sound);
                render();
            } else if (target.equals("fasting")) {
                replaceFasting(draft.presetFasting.withSound(sound));
            } else {
                var kind = PresetReminders.Kind.valueOf(target);
                PresetReminders.Daily value = draft.presetDaily.get(kind);
                replaceDaily(kind, new PresetReminders.Daily(value.enabled(), value.anchor(), value.offset(), value.clock(),
                        value.days(), sound, value.alertOptions()));
            }
        }

        private void show(AlertDialog popup) {
            detailDialog = popup;
            presenter.accept(popup);
        }
    }
}
