package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

final class NumberControl extends LinearLayout {
    private final int minimum;
    private final int maximum;
    private final EditText field;
    private final SeekBar slider;
    private final TextView minus;
    private final TextView plus;
    private TextView lowerBound;
    private TextView upperBound;

    NumberControl(Context context, Ui ui, String label, int low, int high, int sliderValue, String initialText) {
        this(context, ui, label, low, high, sliderValue, initialText, true);
    }

    NumberControl(Context context, Ui ui, String label, int low, int high, int sliderValue, String initialText,
                  boolean showBounds) {
        this(context, ui, label, low, high, sliderValue, initialText, showBounds, false);
    }

    static NumberControl inline(Context context, Ui ui, String label, int low, int high, int sliderValue,
                                String initialText) {
        return new NumberControl(context, ui, label, low, high, sliderValue, initialText, true, true);
    }

    private NumberControl(Context context, Ui ui, String label, int low, int high, int sliderValue, String initialText,
                          boolean showBounds, boolean showLabel) {
        super(context);
        minimum = low;
        maximum = high;
        setLayoutDirection(L10n.layout());
        setOrientation(VERTICAL);

        if (showLabel) {
            TextView title = ui.text(label, 15, INK, true);
            title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ui.pad(title, 2, 2, 5);
            addView(title);
        }
        LinearLayout controls = ui.row();
        controls.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addView(controls, new LayoutParams(MATCH, WRAP));

        field = new EditText(context);
        field.setSingleLine(true);
        field.setKeyListener(DigitsKeyListener.getInstance(DisplayFormat.numericKeyCharacters() + "−-+"));
        field.setRawInputType(InputType.TYPE_CLASS_NUMBER | (minimum < 0 ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        field.setGravity(Gravity.CENTER);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setSelectAllOnFocus(true);
        field.setTextColor(INK);
        field.setTextSize(showLabel ? 18 : 24);
        field.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        field.setFontFeatureSettings("tnum");
        field.setContentDescription(label);
        ui.field(field, true);

        int target = ui.dp(TOUCH_TARGET_DP);
        minus = ui.button("−", false, () -> step(-1));
        minus.setTextSize(20);
        minus.setContentDescription(context.getString(R.string.number_control_decrease));
        plus = ui.button("+", false, () -> step(1));
        plus.setTextSize(20);
        plus.setContentDescription(context.getString(R.string.number_control_increase));
        controls.addView(minus, new LayoutParams(target, WRAP));
        LayoutParams fieldSize = new LayoutParams(0, WRAP, 1);
        fieldSize.setMargins(ui.dp(8), 0, ui.dp(8), 0);
        controls.addView(field, fieldSize);
        controls.addView(plus, new LayoutParams(target, WRAP));

        slider = new SeekBar(context);
        slider.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        slider.setMax(maximum);
        slider.setMin(minimum);
        slider.setKeyProgressIncrement(1);
        slider.setContentDescription(context.getString(R.string.number_control_slider,
                label, format(minimum), format(maximum)));
        addView(slider, new LayoutParams(MATCH, target));

        if (showBounds) addBounds(ui);

        int start = Math.max(minimum, Math.min(maximum, sliderValue));
        field.setText(initialText == null ? format(start) : initialText);
        Integer entered = value();
        slider.setProgress(entered == null ? start : entered);
        updateButtons();
        connectControls();
    }

    private void addBounds(Ui ui) {
        LinearLayout bounds = ui.row();
        bounds.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int labelInset = ui.dp(12);
        bounds.setPadding(labelInset, 0, labelInset, 0);
        lowerBound = ui.number(format(minimum), 12, SUB);
        upperBound = ui.number(format(maximum), 12, SUB);
        lowerBound.setGravity(Gravity.LEFT);
        upperBound.setGravity(Gravity.RIGHT);
        ui.weighted(bounds, lowerBound);
        ui.weighted(bounds, upperBound);
        bounds.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(bounds);
    }

    void setBoundLabels(String lower, String upper) {
        if (lowerBound == null) return;
        lowerBound.setText(lower);
        upperBound.setText(upper);
        slider.setContentDescription(getContext().getString(R.string.number_control_slider,
                field.getContentDescription(), lower, upper));
    }

    String text() {
        return field.getText().toString();
    }

    EditText field() {
        return field;
    }

    Integer value() {
        try {
            int entered = Integer.parseInt(DisplayFormat.asciiNumber(text()));
            return entered >= minimum && entered <= maximum ? entered : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    int sliderValue() {
        return slider.getProgress();
    }

    void setInputEnabled(boolean enabled) {
        if (!enabled) field.clearFocus();
        field.setEnabled(enabled);
        slider.setEnabled(enabled);
        setAlpha(enabled ? 1f : .55f);
        updateButtons();
    }

    void restoreSelection(int start, int end) {
        if (start < 0 || end < 0) return;
        field.requestFocus();
        int length = field.length();
        field.setSelection(Math.min(start, length), Math.min(end, length));
    }

    private void connectControls() {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                if (field.getError() != null) field.setError(null);
                Integer entered = value();
                if (entered != null) slider.setProgress(entered);
                updateButtons();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) display(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
    }

    private void step(int direction) {
        int current = sliderValue();
        int next = current + direction;
        if (next >= minimum && next <= maximum) display(next);
    }

    private void display(int value) {
        field.setText(format(value));
        field.setSelection(field.length());
    }

    private void updateButtons() {
        int current = sliderValue();
        minus.setEnabled(slider.isEnabled() && current > minimum);
        plus.setEnabled(slider.isEnabled() && current < maximum);
        if (Build.VERSION.SDK_INT >= 30) slider.setStateDescription(format(current));
    }

    private static String format(int value) {
        return DisplayFormat.digits(value).replace('-', '−');
    }
}
