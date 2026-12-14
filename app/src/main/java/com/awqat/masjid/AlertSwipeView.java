package com.awqat.masjid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import java.util.Random;
import java.util.function.Consumer;

final class AlertSwipeView extends View {
    private static final int[] X = {0, 1, 0, -1}, Y = {-1, 0, 1, 0};
    private static final int ACCESS_SNOOZE = 0x01020001;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final AlertGesture gesture;
    private final Consumer<AlertGesture.Result> action;
    private final TextView hint, progress;
    private final float dp;
    private float reach, radius, x, y;
    private boolean tracking;

    AlertSwipeView(Context context, int moves, boolean snoozable, TextView hint, TextView progress,
                   Consumer<AlertGesture.Result> action) {
        super(context);
        this.action = action;
        this.hint = hint;
        this.progress = progress;
        gesture = new AlertGesture(moves, snoozable, new Random());
        dp = getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setFocusable(true);
        setClickable(true);
        updateHint();
    }

    private void updateHint() {
        int text = gesture.total == 1 ? R.string.swipe_stop : gesture.step() == 1
                ? R.string.swipe_begin : gesture.last() ? R.string.swipe_final : R.string.swipe_more;
        hint.setText(text);
        progress.setText(gesture.total == 1 ? "" : getContext().getString(R.string.swipe_progress,
                DisplayFormat.digits(gesture.step()), DisplayFormat.digits(gesture.total)));
        setContentDescription(hint.getText());
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float side = Math.min(Math.min(w, h), 420 * dp);
        radius = side * .128f;
        reach = side * .354f;
        arrow.reset();
        float a = radius * .39f;
        arrow.moveTo(0, a);
        arrow.lineTo(0, -a);
        arrow.moveTo(-a, 0);
        arrow.lineTo(0, -a);
        arrow.lineTo(a, 0);
        reset();
    }

    void reset() {
        tracking = false;
        x = y = 0;
        gesture.reset();
        updateHint();
    }

    boolean showsArrow(int direction) { return gesture.visible(direction); }

    @Override protected void onDraw(Canvas canvas) {
        canvas.translate(getWidth() * .5f, getHeight() * .5f);
        int color = gesture.last() ? 0xffed474e : 0xff10965e;
        for (int i = 0; i < 4; i++) {
            if (showsArrow(i)) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                canvas.drawCircle(0, -reach, radius * .76f, paint);
                paint.setColor(0xffffffff);
                paint.setStrokeWidth(radius * .105f);
                paint.setStyle(Paint.Style.STROKE);
                canvas.save();
                canvas.translate(0, -reach);
                canvas.drawPath(arrow, paint);
                canvas.restore();
            }
            canvas.rotate(90);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xfff2d292);
        canvas.drawCircle(x, y, radius, paint);
        paint.setColor(0xff523811);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * .078f);
        canvas.drawCircle(x, y, radius * .32f, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, radius * .1f, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int type = event.getActionMasked();
        float dx = event.getX() - getWidth() * .5f, dy = event.getY() - getHeight() * .5f;
        if (type == MotionEvent.ACTION_DOWN) {
            tracking = radius > 0 && Math.hypot(dx, dy) <= Math.max(radius, 24 * dp);
            return tracking;
        }
        if (!tracking) return false;
        if (type == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
            reset();
            return true;
        }
        if (type != MotionEvent.ACTION_MOVE && type != MotionEvent.ACTION_UP) return true;
        x = dx;
        y = dy;
        invalidate();
        for (int i = 0; i < 4; i++) {
            if (!showsArrow(i) || Math.hypot(dx - reach * X[i], dy - reach * Y[i]) > radius) continue;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (gesture.hit(i) == AlertGesture.Result.STOP) {
                tracking = false;
                action.accept(AlertGesture.Result.STOP);
                return true;
            }
            updateHint();
            break;
        }
        if (type == MotionEvent.ACTION_UP) {
            AlertGesture.Result result = gesture.release();
            reset();
            if (result == AlertGesture.Result.SNOOZE) action.accept(result);
        }
        return true;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,
                getContext().getString(R.string.timed_alert_dismiss)));
        if (gesture.total > 1) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACCESS_SNOOZE,
                getContext().getString(R.string.timed_alert_snooze)));
    }

    @Override public boolean performAccessibilityAction(int id, Bundle args) {
        if (id != ACCESS_SNOOZE || gesture.total == 1) return super.performAccessibilityAction(id, args);
        action.accept(AlertGesture.Result.SNOOZE);
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        action.accept(AlertGesture.Result.STOP);
        return true;
    }
}
