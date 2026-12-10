package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.content.Context;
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
import android.widget.TextView;

import java.util.function.IntConsumer;

final class NumberControl extends LinearLayout {
    private final int minimum;
    private final int maximum;
    private final boolean showPositiveSign;
    private final EditText field;
    private final TextView minus;
    private final TextView plus;
    private IntConsumer valueListener;
    private IntConsumer commitListener;
    private int lastValidValue;
    private final int fieldWidth;
    private Integer legacyValue;
    private boolean positiveBefore;
    private TextView relativeHint;
    private int beforeLabel;
    private int atLabel;
    private int afterLabel;

    NumberControl(Context context, Ui ui, String label, int low, int high, int initialValue, String initialText) {
        this(context, ui, label, low, high, initialValue, initialText, false);
    }

    NumberControl(Context context, Ui ui, String label, int low, int high, int initialValue, String initialText,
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
        String signs = minimum < 0 ? "−-+" : "";
        field.setKeyListener(DigitsKeyListener.getInstance(DisplayFormat.numericKeyCharacters() + signs));
        field.setRawInputType(InputType.TYPE_CLASS_NUMBER | (minimum < 0 ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setGravity(Gravity.CENTER);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setSelectAllOnFocus(true);
        field.setTextColor(INK);
        Ui.numericInput(field, 18);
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
        minus = ui.stepButton("−", R.string.number_control_decrease, () -> step(-1), this::commit);
        plus = ui.stepButton("+", R.string.number_control_increase, () -> step(1), this::commit);
        int measuredCharacters = (int) Math.ceil(Math.max(field.getPaint().measureText(format(minimum)),
                field.getPaint().measureText(format(maximum))));
        fieldWidth = Math.max(target, measuredCharacters + ui.dp(12));
        controls.addView(minus, new LayoutParams(target, target));
        controls.addView(field, new LayoutParams(fieldWidth, WRAP));
        controls.addView(plus, new LayoutParams(target, target));

        lastValidValue = Math.max(minimum, Math.min(maximum, initialValue));
        field.setText(initialText == null ? format(lastValidValue) : initialText);
        Integer entered = value();
        if (entered != null) lastValidValue = entered;
        updateButtons();
        connectControls();
    }

    View withLabel(Ui ui, String label) {
        return labeledControl(ui, caption(ui, label, null));
    }

    private View labeledControl(Ui ui, View caption) {
        var screen = getResources().getConfiguration();
        boolean narrow = screen.screenWidthDp > 0 && screen.screenWidthDp / screen.fontScale < 310;
        LinearLayout row = narrow ? ui.column() : ui.row();
        row.addView(caption, narrow ? new LayoutParams(MATCH, WRAP) : new LayoutParams(0, WRAP, 1));
        row.addView(this, narrow ? new LayoutParams(MATCH, WRAP) : new LayoutParams(0, WRAP, 2.2f));
        return row;
    }

    private View caption(Ui ui, String label, TextView hint) {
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
        return caption;
    }

    View withRelativeLabel(Ui ui, String label, int before, int at, int after) {
        return labeledControl(ui, caption(ui, label, relativeValueHint(ui, before, at, after)));
    }

    TextView relativeValueHint(Ui ui, int before, int at, int after) {
        relativeHint = ui.text("", 11, SUB, false);
        relativeHint.setLines(2);
        relativeHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        setRelativeAccessibility(before, at, after);
        return relativeHint;
    }

    void usePositiveBefore() {
        positiveBefore = true;
    }

    int minimumInlineWidth() {
        return minus.getLayoutParams().width + fieldWidth + plus.getLayoutParams().width;
    }

    void useGoldSteps(Ui ui, int width) {
        LinearLayout controls = (LinearLayout) minus.getParent();
        int height = ui.dp(54);
        controls.setMinimumHeight(height);
        field.setMinimumHeight(height);
        for (TextView button : new TextView[]{minus, plus}) {
            ui.goldStep(button);
            button.setLayoutParams(new LayoutParams(ui.dp(width), MATCH));
        }
    }

    void setRelativeAccessibility(int before, int at, int after) {
        beforeLabel = before;
        atLabel = at;
        afterLabel = after;
        refreshRelativeHint(value());
    }

    void onValueChanged(IntConsumer listener) {
        valueListener = listener;
    }

    void onValueCommitted(IntConsumer listener) {
        commitListener = listener;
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
            if (legacyValue != null && entered == legacyValue) return entered;
            return entered >= minimum && entered <= maximum ? entered : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    int lastValidValue() {
        return lastValidValue;
    }

    void setValue(int value) {
        field.setText(format(Math.max(minimum, Math.min(maximum, value))));
    }

    void restoreLegacyValue(int stored, boolean untouched) {
        lastValidValue = stored;
        if (untouched) {
            legacyValue = stored;
            field.setText(format(stored));
        } else updateButtons();
    }

    void setInputEnabled(boolean enabled) {
        if (enabled == isEnabled()) return;
        int focusPolicy = getDescendantFocusability();
        // Enabling an EditText can focus it automatically and make its parent scroll.
        if (enabled) setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setEnabled(enabled);
        field.setEnabled(enabled);
        if (!enabled) field.clearFocus();
        setAlpha(enabled ? 1f : .40f);
        updateButtons();
        if (enabled) setDescendantFocusability(focusPolicy);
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
                if (entered != null) {
                    lastValidValue = entered;
                    if (entered >= minimum) legacyValue = null;
                } else if (legacyValue != null) {
                    legacyValue = null;
                }
                updateButtons();
                refreshRelativeHint(entered);
                if (entered != null && valueListener != null) valueListener.accept(entered);
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private void step(int direction) {
        setValue(lastValidValue + direction);
        field.setSelection(field.length());
    }

    private void commit() {
        if (commitListener == null) return;
        Integer entered = value();
        if (entered != null) commitListener.accept(entered);
    }

    private void updateButtons() {
        minus.setEnabled(isEnabled() && lastValidValue > minimum);
        plus.setEnabled(isEnabled() && lastValidValue < maximum);
    }

    private void refreshRelativeHint(Integer value) {
        if (beforeLabel == 0) return;
        String hint = value == null ? null : relativeLabel(value);
        if (relativeHint != null) {
            relativeHint.setVisibility(hint == null ? INVISIBLE : VISIBLE);
            if (hint != null) relativeHint.setText(hint);
        }
        if (Build.VERSION.SDK_INT >= 30) field.setStateDescription(hint);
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
