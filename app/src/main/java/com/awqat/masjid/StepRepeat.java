package com.awqat.masjid;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.function.BooleanSupplier;

final class StepRepeat implements View.OnTouchListener, View.OnAttachStateChangeListener {
    private static final int[] INTERVALS_MS = {450, 360, 300, 240, 200};
    private final View button;
    private final Runnable step;
    private final Runnable finish;
    private final BooleanSupplier canContinue;
    private final Runnable nextStep = this::repeat;
    private final int touchSlop;
    private int pointer = -1;
    private int interval;
    private boolean repeating;

    StepRepeat(View button, Runnable step, Runnable finish, BooleanSupplier canContinue) {
        this.button = button;
        this.step = step;
        this.finish = finish;
        this.canContinue = canContinue;
        touchSlop = ViewConfiguration.get(button.getContext()).getScaledTouchSlop();
        button.setOnClickListener(view -> {
            step.run();
            if (finish != null) finish.run();
        });
        button.setOnLongClickListener(view -> {
            if (pointer == -1 || !view.isPressed()) return false;
            interval = 0;
            repeating = true;
            repeat();
            return true;
        });
        button.setOnTouchListener(this);
        button.addOnAttachStateChangeListener(this);
    }

    @Override public boolean onTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> pointer = event.getPointerId(0);
            case MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.getActionIndex()) == pointer) stop();
            }
            case MotionEvent.ACTION_MOVE -> {
                int index = event.findPointerIndex(pointer);
                if (index >= 0 && !inside(event.getX(index), event.getY(index))) stop();
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stop();
            default -> { }
        }
        return false;
    }

    private boolean inside(float x, float y) {
        return x >= -touchSlop && x < button.getWidth() + touchSlop
                && y >= -touchSlop && y < button.getHeight() + touchSlop;
    }

    private void repeat() {
        if (!repeating || !button.isPressed() || !button.isEnabled()) {
            stop();
            return;
        }
        step.run();
        if (!button.isEnabled() || !canContinue.getAsBoolean()) {
            stop();
            return;
        }
        button.postDelayed(nextStep, INTERVALS_MS[interval]);
        interval = Math.min(interval + 1, INTERVALS_MS.length - 1);
    }

    private void stop() {
        pointer = -1;
        button.removeCallbacks(nextStep);
        if (!repeating) return;
        repeating = false;
        if (finish != null) finish.run();
    }

    @Override public void onViewAttachedToWindow(View view) {}

    @Override public void onViewDetachedFromWindow(View view) { stop(); }
}
