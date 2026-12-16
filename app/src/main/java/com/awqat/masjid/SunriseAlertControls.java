package com.awqat.masjid;

import android.app.AlertDialog;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.function.Supplier;

import static com.awqat.masjid.Ui.*;

/** Each card edits one rule, retaining its weekday mask, playback and any older timing anchor. */
final class SunriseAlertControls {
    private final MainActivity activity;
    private final SettingsPages page;
    private final AppSettings settings;
    private final SunriseAlerts.Slot slot;
    private final LocalDate date;
    private final Supplier<ZonedDateTime> sunrise;
    private final Runnable changed;
    private final String title;
    private final TextView heading, time, sound, days, screen, audio;
    private final NumberControl duration;
    private final TextView reset;

    static void renderAdvanced(MainActivity activity, LinearLayout parent, SunriseAlerts.Slot slot, Runnable changed) {
        Ui ui = activity.ui;
        AppSettings settings = activity.settings;
        SunriseAlerts.Rule rule = settings.sunrise(slot);
        ui.gap(parent, 9);
        LinearLayout card = ui.card(parent);
        ui.pad(card, 9, 5, 8);
        TextView heading = ui.text(activity.getString(slot.title), 16, ACCENT, true);
        heading.setGravity(Gravity.CENTER);
        ui.pad(heading, 4, 5, 6);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        card.addView(heading, new LinearLayout.LayoutParams(MATCH, WRAP));
        ui.line(card);
        new AlertOptionControls(activity, card, rule.alertOptions(), rule.enabled() && !settings.prayersLocked(),
                options -> {
                    SunriseAlerts.Rule current = settings.sunrise(slot);
                    if (!current.enabled() || settings.prayersLocked()) return;
                    settings.setSunrise(slot, current.withAlertOptions(options));
                    changed.run();
                });
    }

    SunriseAlertControls(MainActivity activity, SettingsPages page, LinearLayout parent, SunriseAlerts.Slot slot,
                         LocalDate date, boolean inline, Runnable changed, Supplier<ZonedDateTime> sunrise) {
        this.activity = activity;
        this.page = page;
        this.settings = activity.settings;
        this.slot = slot;
        this.date = date;
        this.sunrise = sunrise;
        this.changed = changed;
        Ui ui = activity.ui;
        title = activity.getString(slot.title);
        ui.gap(parent, 9);
        LinearLayout card = ui.card(parent);
        ui.pad(card, 9, 4, 8);
        LinearLayout header = ui.row();
        heading = ui.text(title, 16, INK, true);
        ui.weighted(header, heading);
        time = ui.number("", 16, ACCENT);
        time.setGravity(Gravity.CENTER);
        ui.pad(time, 5, 0, 0);
        header.addView(time);
        header.addView(page.rowSwitch(title, rule().enabled(), !settings.prayersLocked(),
                enabled -> save(rule().withEnabled(enabled))), new LinearLayout.LayoutParams(
                ui.dp(TOUCH_TARGET_DP), ui.dp(TOUCH_TARGET_DP)));
        card.addView(header);
        if (slot == SunriseAlerts.Slot.AT) {
            duration = null;
        } else {
            String label = activity.getString(R.string.sunrise_alert_minutes);
            duration = page.prayerValue(PrayerEngine.Prayer.SUNRISE, slot.name(), title + " · " + label,
                    rule().minutes(), 1, PresetReminders.MAX_OFFSET, false, !settings.prayersLocked(), inline,
                    minutes -> {
                        settings.setSunrise(slot, rule().withMinutes(minutes));
                        showTime(sunrise.get());
                    });
            card.addView(duration.withLabel(ui, label));
        }
        if (rule().anchor() != PresetReminders.Anchor.SUNRISE) {
            reset = ui.quietButton(activity.getString(R.string.sunrise_alert_reset),
                    () -> save(rule().withAnchor(PresetReminders.Anchor.SUNRISE)));
            card.addView(reset, new LinearLayout.LayoutParams(MATCH, WRAP));
        } else reset = null;

        sound = choice(card, R.string.preset_sound, this::chooseSound);
        days = choice(card, R.string.preset_weekdays, this::chooseDays);
        LinearLayout display = ui.row();
        ui.segments(display);
        screen = ui.segment(activity.getString(R.string.alert_display_screen), rule().popup(), () -> setScreen(true));
        audio = ui.segment(activity.getString(R.string.alert_display_audio), !rule().popup(), () -> setScreen(false));
        screen.setContentDescription(title + " · " + screen.getText());
        audio.setContentDescription(title + " · " + audio.getText());
        ui.weighted(display, screen);
        ui.weighted(display, audio);
        card.addView(display);
        refresh();
    }

    private SunriseAlerts.Rule rule() { return settings.sunrise(slot); }

    private boolean active() { return !settings.prayersLocked() && rule().enabled(); }

    private void save(SunriseAlerts.Rule next) {
        if (settings.prayersLocked() || next.equals(rule())) return;
        settings.setSunrise(slot, next);
        refresh();
        changed.run();
    }

    private void setScreen(boolean popup) {
        if (!active() || popup == rule().popup()) return;
        save(rule().withPopup(popup));
    }

    void showTime(ZonedDateTime at) {
        SunriseAlerts.Rule current = rule();
        if (current.anchor() == PresetReminders.Anchor.CLOCK) {
            time.setText(activity.clockTime(current.clock() / 60, current.clock() % 60));
        } else {
            if (current.anchor() != PresetReminders.Anchor.SUNRISE) {
                at = settings.prayerTimes(date).get(current.anchor().prayer);
            }
            time.setText(at == null ? "—" : activity.time(at.plusMinutes(current.offset())));
        }
    }

    private TextView choice(LinearLayout card, int label, Runnable callback) {
        Ui ui = activity.ui;
        LinearLayout line = ui.row();
        line.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        ui.pad(line, 3, 0, 0);
        line.addView(ui.text(activity.getString(label), 14, INK, true));
        TextView value = ui.text("", 14, ACCENT, false);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setMaxLines(1);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setPaddingRelative(ui.dp(6), 0, 0, 0);
        ui.weighted(line, value);
        ui.action(line, android.graphics.Color.TRANSPARENT, CONTROL_RADIUS_DP, callback);
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        line.getChildAt(0).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ui.line(card);
        card.addView(line);
        return value;
    }

    private void refresh() {
        boolean enabled = active();
        showTime(sunrise.get());
        if (duration != null) duration.setInputEnabled(enabled);
        if (reset != null) {
            boolean legacy = rule().anchor() != PresetReminders.Anchor.SUNRISE;
            heading.setText(legacy ? R.string.sunrise_alert_legacy : slot.title);
            reset.setVisibility(legacy ? View.VISIBLE : View.GONE);
            style(reset, enabled);
        }
        updateChoice(sound, R.string.preset_sound, page.recordingLabel(rule().sound()));
        int mask = rule().days();
        updateChoice(days, R.string.preset_weekdays, dayLabel(mask));
        if (screen.isSelected() != rule().popup()) {
            activity.ui.styleSegment(screen, rule().popup(), () -> setScreen(true));
            activity.ui.styleSegment(audio, !rule().popup(), () -> setScreen(false));
        }
        style(screen, enabled);
        style(audio, enabled);
    }

    private String dayLabel(int mask) {
        if (mask == PresetReminders.ALL_WEEKDAYS) return activity.getString(R.string.preset_weekdays_all);
        if (mask == 0) return activity.getString(R.string.preset_weekdays_none);
        if (Integer.bitCount(mask) > 2) {
            return activity.getString(R.string.preset_weekdays_some, DisplayFormat.digits(Integer.bitCount(mask)));
        }
        var names = new ArrayList<String>();
        for (DayOfWeek day : DayOfWeek.values()) {
            if ((mask & PresetReminders.dayBit(day)) != 0) names.add(day.getDisplayName(TextStyle.SHORT, L10n.locale()));
        }
        return String.join(" · ", names);
    }

    private void updateChoice(TextView value, int label, String text) {
        value.setText(text);
        View row = (View) value.getParent();
        row.setContentDescription(title + " · " + activity.getString(label) + " · " + text);
        style(row, active());
    }

    private void style(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : .4f);
    }

    private void chooseSound() {
        if (!active()) return;
        ArrayList<String> keys = new ArrayList<>();
        for (String key : CueSounds.BUILT_IN.keySet()) if (CueSounds.offered(key)) keys.add(key);
        keys.addAll(settings.voices.keySet());
        if (!keys.contains(rule().sound())) keys.add(rule().sound());
        String[] names = keys.stream().map(page::recordingLabel).toArray(String[]::new);
        page.show(new AlertDialog.Builder(activity).setTitle(title + " · " + activity.getString(R.string.preset_sound))
                .setSingleChoiceItems(names, keys.indexOf(rule().sound()), (dialog, which) -> {
                    dialog.dismiss();
                    if (active()) save(rule().withSound(keys.get(which)));
                }).setNegativeButton(android.R.string.cancel, null).create());
    }

    private void chooseDays() {
        if (!active()) return;
        DayOfWeek[] week = DayOfWeek.values();
        boolean[] checked = new boolean[week.length];
        String[] names = new String[week.length];
        for (int i = 0; i < week.length; i++) {
            checked[i] = (rule().days() & PresetReminders.dayBit(week[i])) != 0;
            names[i] = week[i].getDisplayName(TextStyle.FULL, L10n.locale());
        }
        AlertDialog picker = new AlertDialog.Builder(activity)
                .setTitle(title + " · " + activity.getString(R.string.preset_weekdays))
                .setMultiChoiceItems(names, checked, (dialog, index, selected) -> checked[index] = selected)
                .setPositiveButton(R.string.preset_apply, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        page.show(picker);
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int mask = 0;
            for (int i = 0; i < week.length; i++) if (checked[i]) mask |= PresetReminders.dayBit(week[i]);
            if (mask == 0) {
                activity.toast(activity.getString(R.string.sunrise_alert_missing_day));
                return;
            }
            picker.dismiss();
            if (active()) save(rule().withDays(mask));
        });
    }
}
