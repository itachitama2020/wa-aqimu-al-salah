package com.awqat.masjid;

import android.os.Build;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static com.awqat.masjid.Ui.*;

final class AlertOptionControls {
    private static final int[] COUNT_CHOICES = {3, 5, 10, AlertOptions.UNLIMITED};

    private final MainActivity activity;
    private final Ui ui;
    private final Consumer<AlertOptions> changed;
    private final Switch timed;
    private final Switch fade;
    private final NumberControl duration;
    private final NumberControl snooze;
    private final NumberControl fadeTime;
    private final TextView countLabel;
    private final TextView[] counts = new TextView[COUNT_CHOICES.length];
    private AlertOptions options;
    private boolean allowed;

    AlertOptionControls(MainActivity activity, LinearLayout card, AlertOptions initial, boolean allowed,
                        Consumer<AlertOptions> changed) {
        this.activity = activity;
        this.ui = activity.ui;
        this.changed = changed;
        this.options = initial;
        this.allowed = allowed;

        timed = addSwitch(card, R.string.alert_timed_playback, initial.timed());
        duration = addNumber(card, R.string.alert_duration_minutes, AlertOptions.MIN_MINUTES, AlertOptions.MAX_MINUTES,
                initial.timed() ? initial.durationMinutes() : AlertOptions.DEFAULT.durationMinutes(),
                duration -> update(options.withDuration(duration)));
        snooze = addNumber(card, R.string.alert_snooze_minutes, AlertOptions.MIN_MINUTES, AlertOptions.MAX_MINUTES,
                initial.snoozeMinutes(), minutes -> update(options.withSnooze(minutes)));

        countLabel = ui.text(activity.getString(R.string.alert_snooze_count), 14, INK, true);
        ui.pad(countLabel, 4, 7, 4);
        card.addView(countLabel, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout choices = ui.row();
        ui.segments(choices);
        for (int index = 0; index < COUNT_CHOICES.length; index++) {
            int choice = COUNT_CHOICES[index];
            String label = choice == AlertOptions.UNLIMITED
                    ? "∞" : DisplayFormat.digits(Integer.toString(choice));
            TextView button = ui.segment(label, initial.snoozeCount() == choice, () -> update(options.withCount(choice)));
            button.setContentDescription(choice == AlertOptions.UNLIMITED
                    ? activity.getString(R.string.alert_unlimited_snoozes) : label);
            counts[index] = button;
            ui.weighted(choices, button);
        }
        card.addView(choices, new LinearLayout.LayoutParams(MATCH, WRAP));

        fade = addSwitch(card, R.string.alert_fade_in, initial.fadeSeconds() > 0);
        fadeTime = addNumber(card, R.string.alert_fade_seconds, AppSettings.MIN_FADE_SECONDS,
                AppSettings.MAX_FADE_SECONDS, Math.max(AppSettings.MIN_FADE_SECONDS, initial.fadeSeconds()),
                seconds -> update(options.withFade(seconds)));
        timed.setOnCheckedChangeListener((view, checked) ->
                update(options.withDuration(checked ? duration.lastValidValue() : 0)));
        fade.setOnCheckedChangeListener((view, checked) ->
                update(options.withFade(checked ? fadeTime.lastValidValue() : 0)));
        setAllowed(allowed);
    }

    private Switch addSwitch(LinearLayout parent, int label, boolean checked) {
        Switch control = new Switch(activity);
        control.setText(label);
        control.setTextColor(INK);
        control.setTextSize(Ui.readableSize(14));
        control.setMinHeight(ui.dp(TOUCH_TARGET_DP));
        control.setChecked(checked);
        ui.pad(control, 4, 3, 4);
        parent.addView(control, new LinearLayout.LayoutParams(MATCH, WRAP));
        return control;
    }

    private NumberControl addNumber(LinearLayout parent, int name, int min, int max, int value, IntConsumer change) {
        String label = activity.getString(name);
        NumberControl control = new NumberControl(activity, ui, label, min, max, value, null);
        View row = control.withLabel(ui, label);
        parent.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        control.onValueChanged(change);
        return control;
    }

    private void update(AlertOptions next) {
        if (!allowed || next.equals(options)) return;
        options = next;
        setAllowed(allowed);
        changed.accept(next);
    }

    void setAllowed(boolean enabled) {
        allowed = enabled;
        boolean playing = enabled && options.timed();
        style(timed, allowed);
        style(fade, playing);
        numberEnabled(duration, playing);
        numberEnabled(snooze, playing);
        numberEnabled(fadeTime, playing && options.fadeSeconds() > 0);
        style(countLabel, playing);
        for (int index = 0; index < COUNT_CHOICES.length; index++) {
            int choice = COUNT_CHOICES[index];
            TextView button = counts[index];
            boolean selected = options.snoozeCount() == choice;
            if (button.isSelected() != selected) {
                ui.styleSegment(button, selected, () -> update(options.withCount(choice)));
            }
            style(button, playing);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            countLabel.setStateDescription(options.snoozeCount() == AlertOptions.UNLIMITED
                    ? activity.getString(R.string.alert_unlimited_snoozes)
                    : DisplayFormat.digits(Integer.toString(options.snoozeCount())));
        }
    }

    private void numberEnabled(NumberControl control, boolean enabled) {
        control.setInputEnabled(enabled);
        ((LinearLayout) control.getParent()).getChildAt(0).setAlpha(enabled ? 1f : .40f);
    }

    private static void style(View control, boolean enabled) {
        control.setEnabled(enabled);
        control.setAlpha(enabled ? 1f : .40f);
    }
}
