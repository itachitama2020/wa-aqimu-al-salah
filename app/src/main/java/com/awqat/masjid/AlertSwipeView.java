package com.awqat.masjid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
    private final TextView progress;
    private final float dp;
    private float reach, radius, x, y;
    private static final int REVEAL_DELAY_MS = 50;
    private static final int FADE_MS = 50;
    private long revealStart;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable reveal = this::revealTarget;
    private boolean tracking, waiting, finished, mustLeave;
    private Shader blue, red, handle;

    AlertSwipeView(Context context, int moves, boolean snoozable, TextView progress,
                   Consumer<AlertGesture.Result> action) {
        super(context);
        this.action = action;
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
        int text;
        if (gesture.directChoice()) text = R.string.swipe_choice;
        else if (gesture.total == 1) text = R.string.swipe_stop;
        else if (gesture.step() == 1) text = R.string.swipe_begin;
        else if (!gesture.snoozable) text = gesture.last() ? R.string.swipe_stop : R.string.swipe_continue;
        else text = gesture.last() ? R.string.swipe_final : R.string.swipe_more;
        progress.setVisibility(gesture.total == 1 ? GONE : VISIBLE);
        progress.setText(gesture.total == 1 ? "" : getContext().getString(R.string.swipe_progress,
                DisplayFormat.digits(gesture.step()), DisplayFormat.digits(gesture.total)));
        setContentDescription(getContext().getString(text));
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float side = Math.min(Math.min(w, h), 420 * dp);
        radius = side * .128f;
        reach = side * .354f;
        if (side <= 0) return;
        blue = glow(radius * .76f, 0x882882fc, 0xcc349eff, 0xff9ce3ff, 0x603398ff);
        red = glow(radius * .76f, 0x99dd253c, 0xccff3546, 0xffffafae, 0x70ff2036);
        handle = glow(radius, 0x953162a2, 0x803e9cea, 0xffd6f4ff, 0x60289cff);
        arrow.reset();
        float a = radius * .39f;
        arrow.moveTo(0, a);
        arrow.lineTo(0, -a);
        arrow.moveTo(-a, 0);
        arrow.lineTo(0, -a);
        arrow.lineTo(a, 0);
        reset();
    }

    float topArrowEdge() {
        return getY() + getHeight() * .5f - reach - radius * .76f;
    }

    private void revealTarget() {
        if (!tracking || finished || !waiting) return;
        waiting = false;
        revealStart = SystemClock.uptimeMillis();
        // A finger parked on the hidden target must leave and re-enter it.
        for (int i = 0; i < 4; i++) {
            if (showsArrow(i) && over(i)) mustLeave = true;
        }
        invalidate();
    }

    private boolean over(int i) {
        return Math.hypot(x - reach * X[i], y - reach * Y[i]) <= radius;
    }

    private void complete(AlertGesture.Result result) {
        if (finished) return;
        finished = true;
        tracking = waiting = false;
        main.removeCallbacks(reveal);
        invalidate();
        action.accept(result);
    }

    void retry() {
        finished = false;
        reset();
    }

    void expireSnooze() {
        if (!gesture.snoozable || finished) return;
        gesture.snoozable = false;
        updateHint();
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    }

    @Override protected void onDetachedFromWindow() {
        reset();
        super.onDetachedFromWindow();
    }

    void reset() {
        main.removeCallbacks(reveal);
        if (finished) return;
        tracking = waiting = mustLeave = false;
        x = y = 0;
        gesture.reset();
        updateHint();
    }

    boolean showsArrow(int direction) { return !finished && !waiting && gesture.visible(direction); }

    int arrowOpacity() {
        if (finished || waiting) return 0;
        if (gesture.step() == 1) return 255;
        long elapsed = SystemClock.uptimeMillis() - revealStart;
        return elapsed >= FADE_MS ? 255 : (int) (255 * elapsed / FADE_MS);
    }

    private static Shader glow(float size, int center, int edge, int rim, int haze) {
        return new RadialGradient(0, 0, size * 1.48f,
                new int[]{center, edge, rim, haze, haze & 0xffffff},
                new float[]{0f, .59f, .66f, .69f, 1f}, Shader.TileMode.CLAMP);
    }

    private void disc(Canvas canvas, float size, Shader shader, int opacity) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        paint.setAlpha(opacity);
        paint.setShader(shader);
        canvas.drawCircle(0, 0, size * 1.48f, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.translate(getWidth() * .5f, getHeight() * .5f);
        int opacity = arrowOpacity();
        if (!waiting && !finished && opacity < 255) postInvalidateOnAnimation();
        for (int i = 0; i < 4; i++) {
            if (showsArrow(i)) {
                canvas.save();
                canvas.translate(0, -reach);
                disc(canvas, radius * .76f, gesture.stops(i) ? red : blue, opacity);
                paint.setStrokeWidth(radius * .09f);
                canvas.drawPath(arrow, paint);
                canvas.restore();
            }
            canvas.rotate(90);
        }
        canvas.translate(x, y);
        disc(canvas, radius, handle, 255);
        paint.setStrokeWidth(radius * .065f);
        canvas.drawCircle(0, 0, radius * .31f, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(0, 0, radius * .1f, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (finished) return true;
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
            if (!showsArrow(i)) continue;
            if (!over(i)) {
                mustLeave = false;
                continue;
            }
            if (arrowOpacity() == 0) mustLeave = true;
            if (mustLeave) break;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            AlertGesture.Result hit = gesture.hit(i);
            if (hit != AlertGesture.Result.NONE) {
                complete(hit);
                return true;
            }
            waiting = true;
            main.postDelayed(reveal, REVEAL_DELAY_MS);
            updateHint();
            break;
        }
        if (type == MotionEvent.ACTION_UP) {
            AlertGesture.Result result = gesture.release();
            if (result == AlertGesture.Result.SNOOZE) complete(result);
            else reset();
        }
        return true;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,
                getContext().getString(R.string.timed_alert_dismiss)));
        if (gesture.snoozable) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACCESS_SNOOZE,
                getContext().getString(R.string.timed_alert_snooze)));
    }

    @Override public boolean performAccessibilityAction(int id, Bundle args) {
        if (id != ACCESS_SNOOZE || !gesture.snoozable) return super.performAccessibilityAction(id, args);
        complete(AlertGesture.Result.SNOOZE);
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        complete(AlertGesture.Result.STOP);
        return true;
    }
}
