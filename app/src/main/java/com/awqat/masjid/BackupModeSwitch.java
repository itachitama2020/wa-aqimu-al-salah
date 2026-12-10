package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

final class BackupModeSwitch extends FrameLayout {
    private final View indicator;
    private final TextView manual;
    private final TextView automatic;
    private final int touchSlop;
    private final Consumer<Boolean> setAutomatic;
    private boolean autoSelected;
    private boolean dragging;
    private float downX;
    private float downY;

    BackupModeSwitch(Context context, Ui ui, Consumer<Boolean> setAutomatic) {
        super(context);
        this.setAutomatic = setAutomatic;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        ui.pad(this, 3, 3, 3);
        GradientDrawable track = ui.shape(PAPER, CONTROL_RADIUS_DP);
        track.setStroke(ui.dp(1), LINE);
        setBackground(track);
        indicator = new View(context);
        indicator.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        indicator.setBackground(ui.shape(context.getColor(R.color.metal_gold_light), CONTROL_RADIUS_DP - 2));
        addView(indicator, new LayoutParams(0, MATCH, Gravity.LEFT));
        LinearLayout choices = ui.row();
        choices.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        manual = option(ui, R.string.backup_manual, false);
        automatic = option(ui, R.string.backup_auto, true);
        ui.weighted(choices, manual);
        ui.weighted(choices, automatic);
        addView(choices, new LayoutParams(MATCH, WRAP));
    }

    private TextView option(Ui ui, int title, boolean auto) {
        TextView label = ui.text(getContext().getString(title), 14, INK, true);
        label.setGravity(Gravity.CENTER);
        label.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        ui.action(label, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> setAutomatic.accept(auto));
        return label;
    }

    void update(boolean auto, boolean editable) {
        setEnabled(editable);
        setAlpha(editable ? 1f : 0.65f);
        boolean changed = autoSelected != auto;
        autoSelected = auto;
        style(manual, !auto, editable);
        style(automatic, auto, editable);
        if (changed && isLaidOut()) settleIndicator();
    }

    private void style(TextView option, boolean selected, boolean editable) {
        option.setEnabled(editable);
        option.setSelected(selected);
        option.setTextColor(selected ? getContext().getColor(R.color.metal_gold_ink) : SUB);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        indicator.layout(getPaddingLeft(), getPaddingTop(), getPaddingLeft() + manual.getWidth(), bottom - top - getPaddingBottom());
        if (changed) {
            indicator.animate().cancel();
            indicator.setTranslationX(autoSelected ? manual.getWidth() : 0);
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (!isEnabled()) return super.onInterceptTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            dragging = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            float horizontal = Math.abs(event.getX() - downX);
            if (horizontal > touchSlop && horizontal > Math.abs(event.getY() - downY)) {
                dragging = true;
                indicator.animate().cancel();
                followDrag(event.getX());
                getParent().requestDisallowInterceptTouchEvent(true);
            }
        }
        return dragging;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!dragging) return super.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) followDrag(event.getX());
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            getParent().requestDisallowInterceptTouchEvent(false);
            float horizontal = event.getX() - downX;
            if (action == MotionEvent.ACTION_UP && isEnabled() && Math.abs(horizontal) > touchSlop
                    && Math.abs(horizontal) > Math.abs(event.getY() - downY)) {
                setAutomatic.accept(horizontal > 0);
            }
            settleIndicator();
        }
        return true;
    }

    private void followDrag(float x) {
        int width = manual.getWidth();
        float position = (autoSelected ? width : 0) + x - downX;
        indicator.setTranslationX(Math.max(0, Math.min(width, position)));
    }

    private void settleIndicator() {
        indicator.animate().translationX(autoSelected ? manual.getWidth() : 0).setDuration(160).start();
    }
}
