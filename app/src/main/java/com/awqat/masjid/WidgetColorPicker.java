package com.awqat.masjid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.function.IntConsumer;

final class WidgetColorPicker extends LinearLayout {
    private final float[] hsv = new float[3];
    private final IntConsumer update;
    private final ColorPlane plane;
    private final NumberControl hue;
    private final EditText code;
    private final TextView codeReadout;
    private int color;
    private boolean synchronizing;

    WidgetColorPicker(Context context, Ui ui, int initial, IntConsumer update) {
        super(context);
        this.update = update;
        color = initial | Color.BLACK;
        Color.colorToHSV(color, hsv);
        setOrientation(VERTICAL);
        plane = new ColorPlane(context, ui);
        LayoutParams square = new LayoutParams(Ui.MATCH, Ui.WRAP);
        square.gravity = Gravity.CENTER;
        addView(plane, square);
        String hueLabel = context.getString(R.string.widget_day_hue);
        hue = new NumberControl(context, ui, hueLabel, 0, 359, Math.round(hsv[0]) % 360, null);
        hue.setId(R.id.widget_color_hue);
        addView(hue.withLabel(ui, hueLabel), new LayoutParams(Ui.MATCH, Ui.WRAP));
        code = new EditText(context);
        code.setId(R.id.widget_color_hex);
        code.setSaveEnabled(false);
        code.setSingleLine(true);
        code.setGravity(Gravity.CENTER);
        code.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        code.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7), new InputFilter.AllCaps()});
        code.setSelectAllOnFocus(true);
        code.setContentDescription(context.getString(R.string.widget_day_hex));
        code.setTextColor(Ui.INK);
        code.setTextSize(Ui.readableSize(16));
        ui.field(code);
        code.setText(hex(color));
        code.setVisibility(GONE);
        codeReadout = ui.number(hex(color), 16, Ui.INK);
        codeReadout.setGravity(Gravity.CENTER);
        ui.field(codeReadout);
        codeReadout.setFocusable(true);
        codeReadout.setOnClickListener(view -> showCodeEditor());
        var label = ui.text(context.getString(R.string.widget_day_hex), 13, Ui.SUB, false);
        label.setLabelFor(code.getId());
        addView(label);
        addView(codeReadout, new LayoutParams(Ui.MATCH, Ui.WRAP));
        addView(code, new LayoutParams(Ui.MATCH, Ui.WRAP));
        updateReadout();
        hue.onValueChanged(value -> {
            if (synchronizing) return;
            hsv[0] = value;
            selectFromPlane();
        });
        hue.field().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (synchronizing || hue.value() != null) return;
                hue.field().setError(context.getString(R.string.prayer_inline_number_range,
                        DisplayFormat.digits(0), DisplayFormat.digits(359)));
                update.accept(color);
            }
        });
        code.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (synchronizing) return;
                if (validHex()) {
                    String digits = s.toString().replaceFirst("^#", "");
                    color = Color.BLACK | Integer.parseInt(digits, 16);
                    Color.colorToHSV(color, hsv);
                    synchronizeHue();
                }
                updateReadout();
                update.accept(color);
            }
        });
    }

    int color() { return color; }

    boolean isValid() { return validHex() && hue.value() != null; }

    private boolean validHex() { return code.getText().toString().matches("#?[0-9A-Fa-f]{6}"); }

    static String hex(int color) { return String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF); }

    Bundle saveState() {
        Bundle state = new Bundle();
        state.putInt("color", color);
        state.putFloat("hue", hsv[0]);
        state.putString("hueInput", hue.text());
        state.putString("code", code.getText().toString());
        state.putBoolean("editing", code.getVisibility() == VISIBLE);
        return state;
    }

    void restoreState(Bundle state) {
        color = state.getInt("color", color);
        Color.colorToHSV(color, hsv);
        hsv[0] = state.getFloat("hue", hsv[0]);
        synchronizeHue();
        if (state.containsKey("hueInput")) {
            synchronizing = true;
            hue.field().setText(state.getString("hueInput"));
            synchronizing = false;
        }
        setCode(state.getString("code", hex(color)));
        if (state.getBoolean("editing")) {
            codeReadout.setVisibility(GONE);
            code.setVisibility(VISIBLE);
        }
        update.accept(color);
    }

    private void synchronizeHue() {
        synchronizing = true;
        hue.setValue(Math.round(hsv[0]) % 360);
        synchronizing = false;
        plane.invalidate();
    }

    private void selectFromPlane() {
        color = Color.HSVToColor(hsv);
        setCode(hex(color));
        plane.invalidate();
        update.accept(color);
    }

    private void setCode(String value) {
        synchronizing = true;
        code.setText(value);
        synchronizing = false;
        updateReadout();
    }

    private void showCodeEditor() {
        codeReadout.setVisibility(GONE);
        code.setVisibility(VISIBLE);
        code.requestFocus();
        code.selectAll();
        InputMethodManager keyboard = getContext().getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.showSoftInput(code, InputMethodManager.SHOW_IMPLICIT);
    }

    private void updateReadout() {
        String selected = hex(color);
        codeReadout.setText(selected);
        codeReadout.setContentDescription(getContext().getString(R.string.widget_day_hex) + " " + selected);
    }

    private final class ColorPlane extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF square = new RectF();
        private final int maxSide, edge, marker;
        private final float[] pureHue = {0, 1, 1};

        ColorPlane(Context context, Ui ui) {
            super(context);
            maxSide = ui.dp(224);
            edge = ui.dp(8);
            marker = ui.dp(6);
            setId(R.id.widget_color_plane);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = Math.min(MeasureSpec.getSize(widthSpec), maxSide + edge * 2);
            setMeasuredDimension(width, width);
        }

        @Override protected void onDraw(Canvas canvas) {
            square.set(edge, edge, getWidth() - edge, getWidth() - edge);
            if (square.isEmpty()) return;
            pureHue[0] = hsv[0];
            paint.setShader(new LinearGradient(square.left, square.top, square.right, square.top,
                    Color.WHITE, Color.HSVToColor(pureHue), Shader.TileMode.CLAMP));
            canvas.drawRect(square, paint);
            paint.setShader(new LinearGradient(square.left, square.top, square.left, square.bottom,
                    Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
            canvas.drawRect(square, paint);
            paint.setShader(null);
            float x = square.left + hsv[1] * square.width();
            float y = square.top + (1f - hsv[2]) * square.height();
            paint.setColor(Color.BLACK);
            canvas.drawCircle(x, y, marker, paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(x, y, marker * .75f, paint);
            paint.setColor(color);
            canvas.drawCircle(x, y, marker * .43f, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (event.getY() > square.bottom + edge) return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    break;
                case MotionEvent.ACTION_MOVE:
                    break;
                case MotionEvent.ACTION_UP:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    performClick();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                default:
                    return false;
            }
            if (!square.isEmpty()) {
                if (hue.value() == null) synchronizeHue();
                hsv[1] = clamp((event.getX() - square.left) / square.width());
                hsv[2] = 1f - clamp((event.getY() - square.top) / square.height());
                selectFromPlane();
            }
            return true;
        }

        @Override public boolean performClick() { return super.performClick(); }

        private float clamp(float fraction) { return Math.max(0f, Math.min(1f, fraction)); }
    }
}
