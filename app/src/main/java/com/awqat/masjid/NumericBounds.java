package com.awqat.masjid;

import android.text.Editable;
import android.text.Selection;
import android.text.TextWatcher;
import android.widget.EditText;

/** Cap only overshoots. A sign, decimal separator, zero or a prefix such as 1 in 17 must stay editable. */
final class NumericBounds implements TextWatcher {
    private final int minimum;
    private final int maximum;
    private final boolean plus;

    static void attach(EditText field, int minimum, int maximum, boolean plus) {
        NumericBounds bounds = new NumericBounds(minimum, maximum, plus);
        field.addTextChangedListener(bounds);
        bounds.afterTextChanged(field.getText());
    }

    private NumericBounds(int minimum, int maximum, boolean plus) {
        this.minimum = minimum;
        this.maximum = maximum;
        this.plus = plus;
    }

    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

    @Override public void afterTextChanged(Editable text) {
        if (text.length() == 0) return;
        double value;
        try {
            value = Double.parseDouble(DisplayFormat.asciiNumber(text.toString()));
        } catch (NumberFormatException incomplete) {
            return;
        }
        int bound;
        if (value > maximum) bound = maximum;
        else if (minimum < 0 && value < minimum) bound = minimum;
        else return;
        String capped = (plus && bound > 0 ? "+" : "") + DisplayFormat.digits(bound).replace('-', '−');
        text.replace(0, text.length(), capped);
        Selection.setSelection(text, text.length());
    }
}
