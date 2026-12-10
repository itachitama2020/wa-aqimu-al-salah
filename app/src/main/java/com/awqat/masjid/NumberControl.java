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
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.IntConsumer;

final class NumberControl extends LinearLayout {
    private final int minimum;
    private final int maximum;
    private final boolean showPositiveSign;
    private final EditText field;
    private final SeekBar slider;
    private final TextView minus;
    private final TextView plus;
    private IntConsumer valueListener;
    private IntConsumer commitListener;
    private boolean tracking;
    private boolean compactTrack;
    private boolean stepper;
    private boolean positiveBefore;
    private TextView relativeHint;
    private int beforeLabel;
    private int atLabel;
    private int afterLabel;

    NumberControl(Context context, Ui ui, String label, int low, int high, int sliderValue, String initialText) {
        this(context, ui, label, low, high, sliderValue, initialText, false);
    }

    NumberControl(Context context, Ui ui, String label, int low, int high, int sliderValue, String initialText,
                  boolean showPositiveSign) {
        super(context);
        minimum = low;
        maximum = high;
        this.showPositiveSign = showPositiveSign;
        setLayoutDirection(L10n.layout());
        setOrientation(VERTICAL);

        LinearLayout controls = ui.row();
        controls.setGravity(Gravity.CENTER);
        controls.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addView(controls, new LayoutParams(MATCH, WRAP));

        field = new EditText(context);
        field.setSingleLine(true);
        field.setHorizontallyScrolling(false);
        field.setKeyListener(DigitsKeyListener.getInstance(DisplayFormat.numericKeyCharacters() + "−-+"));
        field.setRawInputType(InputType.TYPE_CLASS_NUMBER | (minimum < 0 ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setGravity(Gravity.CENTER);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setSelectAllOnFocus(true);
        field.setTextColor(INK);
        field.setTextSize(17);
        field.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        field.setFontFeatureSettings("tnum");
        field.setContentDescription(label);
        ui.field(field);
        field.setOnFocusChangeListener((view, focused) -> {
            if (!focused) commit();
        });
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(field.getWindowToken(), 0);
            field.clearFocus();
            return true;
        });

        int target = ui.dp(TOUCH_TARGET_DP);
        minus = ui.quietButton("−", () -> step(-1));
        minus.setTextSize(20);
        minus.setPadding(0, 0, 0, 0);
        minus.setContentDescription(context.getString(R.string.number_control_decrease));
        plus = ui.quietButton("+", () -> step(1));
        plus.setTextSize(20);
        plus.setPadding(0, 0, 0, 0);
        plus.setContentDescription(context.getString(R.string.number_control_increase));

        slider = new SeekBar(context);
        ui.keepSliderDrag(slider);
        slider.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        slider.setMax(maximum);
        slider.setMin(minimum);
        slider.setKeyProgressIncrement(1);
        slider.setMinimumWidth(ui.dp(44));
        slider.setContentDescription(context.getString(R.string.number_control_slider,
                label, format(minimum), format(maximum)));
        controls.addView(minus, new LayoutParams(target, target));
        controls.addView(slider, new LayoutParams(0, target, 1));
        int characters = Math.max(format(minimum).length(), format(maximum).length());
        int fieldWidth = Math.max(target, (int) Math.ceil(ui.dp(characters * 11 + 8)
                * Math.max(1f, getResources().getConfiguration().fontScale)));
        controls.addView(field, new LayoutParams(fieldWidth, target));
        controls.addView(plus, new LayoutParams(target, target));

        int start = Math.max(minimum, Math.min(maximum, sliderValue));
        field.setText(initialText == null ? format(start) : initialText);
        Integer entered = value();
        slider.setProgress(entered == null ? start : entered);
        updateButtons();
        connectControls();
    }

    View withLabel(Ui ui, String label) {
        return labeledControl(ui, label, null);
    }

    private View labeledControl(Ui ui, String label, TextView hint) {
        var screen = getResources().getConfiguration();
        boolean narrow = screen.screenWidthDp > 0 && screen.screenWidthDp / screen.fontScale < 310;
        LinearLayout row = narrow ? ui.column() : ui.row();
        TextView title = ui.text(label, 14, INK, true);
        title.setAlpha(isEnabled() ? 1f : .45f);
        View caption = title;
        if (hint != null) {
            LinearLayout labels = ui.column();
            labels.addView(title);
            labels.addView(hint);
            caption = labels;
        }
        caption.setPaddingRelative(ui.dp(4), 0, ui.dp(6), 0);
        row.addView(caption, narrow ? new LayoutParams(MATCH, WRAP) : new LayoutParams(0, WRAP, 1));
        row.addView(this, narrow ? new LayoutParams(MATCH, WRAP) : new LayoutParams(0, WRAP, 2.2f));
        return row;
    }

    View withRelativeLabel(Ui ui, String label, int before, int at, int after) {
        relativeHint = ui.text("", 11, SUB, false);
        setRelativeAccessibility(before, at, after);
        return labeledControl(ui, label, relativeHint);
    }

    void usePositiveBefore() {
        positiveBefore = true;
    }

    void useStepper() {
        stepper = true;
        slider.setVisibility(GONE);
    }

    void useCompactButtons() {
        minus.getLayoutParams().width = dp(32);
        plus.getLayoutParams().width = dp(32);
        int digits = Math.max(format(minimum).length(), format(maximum).length());
        field.getLayoutParams().width = Math.max(dp(40),
                (int) Math.ceil(dp(5 + digits * 9) * Math.max(1f, getResources().getConfiguration().fontScale)));
        requestLayout();
    }

    void setRelativeAccessibility(int before, int at, int after) {
        beforeLabel = before;
        atLabel = at;
        afterLabel = after;
        setBoundLabels(relativeLabel(minimum), relativeLabel(maximum));
        refreshRelativeHint(value());
    }

    void useCompactTrack() {
        compactTrack = true;
        int padding = dp(4);
        slider.setPadding(padding, slider.getPaddingTop(), padding, slider.getPaddingBottom());
        slider.setMinimumWidth(dp(32));
        requestLayout();
    }

    int minimumWidthWithCompactTrack() {
        return minus.getLayoutParams().width + field.getLayoutParams().width + plus.getLayoutParams().width
                + (stepper ? 0 : dp(32));
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (compactTrack && !stepper) {
            int fixedWidth = minus.getLayoutParams().width + field.getLayoutParams().width + plus.getLayoutParams().width;
            int available = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight() - fixedWidth;
            boolean show = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED || available >= dp(32);
            int visibility = show ? VISIBLE : GONE;
            if (slider.getVisibility() != visibility) slider.setVisibility(visibility);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    void onValueChanged(IntConsumer listener) {
        valueListener = listener;
    }

    void onValueCommitted(IntConsumer listener) {
        commitListener = listener;
    }

    void setBoundLabels(String lower, String upper) {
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
        setEnabled(enabled);
        field.setEnabled(enabled);
        slider.setEnabled(enabled);
        setAlpha(enabled ? 1f : .40f);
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
                refreshRelativeHint(entered);
                if (entered != null && valueListener != null) valueListener.accept(entered);
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    display(progress);
                    if (!tracking) commit();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { tracking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                tracking = false;
                commit();
            }
        });
    }

    private void step(int direction) {
        int current = sliderValue();
        int next = current + direction;
        if (next >= minimum && next <= maximum) {
            display(next);
            commit();
        }
    }

    private void commit() {
        if (commitListener == null) return;
        Integer entered = value();
        if (entered != null) commitListener.accept(entered);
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

    private void refreshRelativeHint(Integer value) {
        if (beforeLabel == 0) return;
        String hint = value == null ? null : relativeLabel(value);
        if (relativeHint != null) {
            relativeHint.setVisibility(hint == null ? INVISIBLE : VISIBLE);
            if (hint != null) relativeHint.setText(hint);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            field.setStateDescription(hint);
            if (hint != null) slider.setStateDescription(hint);
        }
    }

    private String relativeLabel(int value) {
        int chronological = positiveBefore ? -value : value;
        return getContext().getString(chronological < 0 ? beforeLabel : chronological > 0 ? afterLabel : atLabel,
                DisplayFormat.digits(Math.abs(value)));
    }

    private String format(int value) {
        String prefix = showPositiveSign && value > 0 ? "+" : "";
        return prefix + DisplayFormat.digits(value).replace('-', '−');
    }
}
