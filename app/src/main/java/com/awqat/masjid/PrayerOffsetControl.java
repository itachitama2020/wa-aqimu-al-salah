package com.awqat.masjid;

import static com.awqat.masjid.Ui.INK;
import static com.awqat.masjid.Ui.MATCH;
import static com.awqat.masjid.Ui.SUB;
import static com.awqat.masjid.Ui.TOUCH_TARGET_DP;
import static com.awqat.masjid.Ui.WRAP;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.IntConsumer;

/** Adjusts a duration relative to a prayer or another calculated time. */
final class PrayerOffsetControl extends LinearLayout {
    private static final int MINUTES_PER_HOUR = 60;
    private final MainActivity activity;
    private final Ui ui;
    private final int minimum;
    private final int maximum;
    private final IntConsumer onChanged;
    private final TextView earlier;
    private final TextView duration;
    private final TextView later;
    private final SeekBar slider;
    private Editor editor;
    private int value;

    PrayerOffsetControl(MainActivity activity, int minimum, int maximum, int initial, IntConsumer onChanged) {
        super(activity);
        this.activity = activity;
        ui = activity.ui;
        this.minimum = minimum;
        this.maximum = maximum;
        this.onChanged = onChanged;
        setOrientation(VERTICAL);

        LinearLayout buttons = ui.row();
        buttons.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int touchTarget = ui.dp(TOUCH_TARGET_DP);
        earlier = ui.button("−", false, () -> change(value - 1));
        earlier.setTextSize(18);
        earlier.setContentDescription(activity.getString(R.string.prayer_offset_move_earlier));
        later = ui.button("+", false, () -> change(value + 1));
        later.setTextSize(18);
        later.setContentDescription(activity.getString(R.string.prayer_offset_move_later));
        duration = ui.button("", false, () -> restoreEditor(null));
        duration.setTextSize(16);
        duration.setFontFeatureSettings("tnum");
        buttons.addView(earlier, new LayoutParams(touchTarget, WRAP));
        LayoutParams numberSize = new LayoutParams(0, WRAP, 1);
        numberSize.setMargins(ui.dp(8), 0, ui.dp(8), 0);
        buttons.addView(duration, numberSize);
        buttons.addView(later, new LayoutParams(touchTarget, WRAP));
        addView(buttons, new LayoutParams(MATCH, WRAP));

        slider = new SeekBar(activity);
        ui.keepSliderDrag(slider);
        slider.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        slider.setMax(maximum - minimum);
        slider.setKeyProgressIncrement(1);
        slider.setContentDescription(activity.getString(R.string.prayer_offset_slider));
        addView(slider, new LayoutParams(MATCH, touchTarget));
        LinearLayout bounds = ui.row();
        bounds.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView start = ui.text(label(activity, minimum), 12, SUB, false);
        start.setGravity(Gravity.LEFT | Gravity.TOP);
        TextView end = ui.text(label(activity, maximum), 12, SUB, false);
        end.setGravity(Gravity.RIGHT | Gravity.TOP);
        ui.weighted(bounds, start);
        ui.weighted(bounds, end);
        bounds.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(bounds, new LayoutParams(MATCH, WRAP));

        refreshValue(initial);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) change(progress + minimum);
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
    }

    static String label(Context context, int minutes) {
        if (minutes == 0) return context.getString(R.string.prayer_offset_exact);
        return context.getString(minutes < 0 ? R.string.prayer_offset_before : R.string.prayer_offset_after,
                duration(context, minutes));
    }

    static String duration(Context context, int minutes) {
        int magnitude = Math.abs(minutes);
        String hours = DisplayFormat.digits(magnitude / MINUTES_PER_HOUR);
        String remaining = DisplayFormat.digits(String.format(Locale.ROOT, "%02d", magnitude % MINUTES_PER_HOUR));
        return context.getString(R.string.prayer_offset_duration_format, hours, remaining);
    }

    int value() { return value; }

    void refreshValue(int minutes) {
        value = Math.max(minimum, Math.min(maximum, minutes));
        String current = label(activity, value);
        duration.setText(value == 0 ? duration(activity, 0) + "\n" + current : current);
        duration.setContentDescription(activity.getString(R.string.prayer_offset_edit, current));
        earlier.setEnabled(value > minimum);
        later.setEnabled(value < maximum);
        slider.setProgress(value - minimum);
        if (Build.VERSION.SDK_INT >= 30) slider.setStateDescription(current);
    }

    private void change(int minutes) {
        int previous = value;
        refreshValue(minutes);
        if (previous != value) onChanged.accept(value);
    }

    Bundle editorState() {
        return editor == null ? null : editor.state();
    }

    void restoreEditor(Bundle saved) {
        if (editor == null) editor = new Editor(saved);
    }

    void dismissEditor() {
        if (editor != null) editor.dialog.dismiss();
    }

    private final class Editor {
        private final NumberPicker hours = picker(R.string.prayer_offset_hours);
        private final NumberPicker minutes = picker(R.string.prayer_offset_minutes);
        private final AlertDialog dialog;
        private TextView before;
        private TextView after;
        private boolean earlierThanPrayer;

        Editor(Bundle saved) {
            earlierThanPrayer = minimum < 0 && (maximum == 0 || (saved == null
                    ? value <= 0 : saved.getBoolean("before")));
            int magnitude = Math.abs(value);
            LinearLayout form = ui.column();
            ui.pad(form, 16, 6, 2);
            if (minimum < 0 && maximum > 0) {
                LinearLayout directions = ui.row();
                ui.segments(directions);
                before = ui.segment(activity.getString(R.string.prayer_offset_direction_before),
                        earlierThanPrayer, () -> setDirection(true));
                after = ui.segment(activity.getString(R.string.prayer_offset_direction_after),
                        !earlierThanPrayer, () -> setDirection(false));
                ui.weighted(directions, before);
                ui.weighted(directions, after);
                form.addView(directions, new LayoutParams(MATCH, WRAP));
            }
            hours.setOnValueChangedListener((picker, oldHours, newHours) -> limitMinutes(minutes.getValue()));
            setWheels(saved == null ? magnitude / MINUTES_PER_HOUR : saved.getInt("hours"),
                    saved == null ? magnitude % MINUTES_PER_HOUR : saved.getInt("minutes"));

            LinearLayout wheels = ui.row();
            wheels.setGravity(Gravity.TOP);
            ui.weighted(wheels, wheel(hours, R.string.prayer_offset_hours));
            ui.weighted(wheels, wheel(minutes, R.string.prayer_offset_minutes));
            form.addView(wheels, new LayoutParams(MATCH, WRAP));
            ScrollView viewport = new ScrollView(activity);
            viewport.addView(form);
            TextView title = ui.text(activity.getString(R.string.prayer_offset_title), 20, INK, true);
            ui.pad(title, 20, 16, 6);
            if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            dialog = new AlertDialog.Builder(activity).setCustomTitle(title).setView(viewport)
                    .setPositiveButton(R.string.preset_apply, (ignored, which) -> {
                        int total = hours.getValue() * MINUTES_PER_HOUR + minutes.getValue();
                        change(earlierThanPrayer ? -total : total);
                    }).setNegativeButton(android.R.string.cancel, null).create();
            dialog.setOnDismissListener(ignored -> {
                if (editor == this) editor = null;
            });
            ui.showDialog(dialog);
        }

        private NumberPicker picker(int label) {
            NumberPicker picker = new NumberPicker(activity);
            picker.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            picker.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            picker.setWrapSelectorWheel(false);
            picker.setContentDescription(activity.getString(label));
            picker.setFormatter(number -> DisplayFormat.digits(number));
            return picker;
        }

        private LinearLayout wheel(NumberPicker picker, int label) {
            LinearLayout column = ui.column();
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView caption = ui.text(activity.getString(label), 14, SUB, true);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ui.pad(caption, 0, 10, 0);
            column.addView(caption, new LayoutParams(WRAP, WRAP));
            column.addView(picker, new LayoutParams(WRAP, WRAP));
            return column;
        }

        private void setDirection(boolean beforePrayer) {
            earlierThanPrayer = beforePrayer;
            ui.styleSegment(before, beforePrayer, () -> setDirection(true));
            ui.styleSegment(after, !beforePrayer, () -> setDirection(false));
            setWheels(hours.getValue(), minutes.getValue());
        }

        private void setWheels(int hour, int minute) {
            int limit = earlierThanPrayer ? -minimum : maximum;
            hours.setMaxValue(limit / MINUTES_PER_HOUR);
            hours.setValue(Math.min(hour, hours.getMaxValue()));
            limitMinutes(minute);
        }

        private void limitMinutes(int minute) {
            int limit = earlierThanPrayer ? -minimum : maximum;
            int remaining = limit - hours.getValue() * MINUTES_PER_HOUR;
            minutes.setMaxValue(Math.min(MINUTES_PER_HOUR - 1, remaining));
            minutes.setValue(Math.min(minute, minutes.getMaxValue()));
        }

        private Bundle state() {
            Bundle saved = new Bundle();
            saved.putBoolean("before", earlierThanPrayer);
            saved.putInt("hours", hours.getValue());
            saved.putInt("minutes", minutes.getValue());
            return saved;
        }
    }
}
