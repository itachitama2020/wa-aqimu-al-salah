package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.LinearLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ-w384dp-h823dp-300dpi")
public class NumberControlTest {
    @Test public void localizedOverflowClampsImmediatelyAndSurvivesRecreation() {
        NumberControl control = control(-15, 15, 4, "−۰۷");
        assertEquals(Integer.valueOf(-7), control.value());
        control.field().setText("+١٢");
        assertEquals(12, control.lastValidValue());
        assertEquals(Integer.valueOf(12), control.value());
        control.field().setText("١٢٢");
        assertEquals("١٥", control.text());
        assertEquals(Integer.valueOf(15), control.value());
        assertEquals(15, control.lastValidValue());

        NumberControl recreated = control(-15, 15, control.lastValidValue(), control.text());
        assertEquals("١٥", recreated.text());
        assertEquals(Integer.valueOf(15), recreated.value());
        assertEquals(15, recreated.lastValidValue());
        assertTrue(button(recreated, 0).performClick());
        assertEquals("١٤", recreated.text());
        assertEquals(Integer.valueOf(14), recreated.value());
        recreated.field().setText("−");
        assertNull(recreated.value());
        recreated.field().append("۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹۹");
        assertEquals("−١٥", recreated.text());
        assertFalse(button(recreated, 0).isEnabled());
    }

    @Test public void repeatedNinesStopAtSixtyAndPartialNumbersRemainEditable() {
        NumberControl fade = control(3, 60, 7, null);
        fade.field().setText("١");
        assertEquals("١", fade.text());
        fade.field().append("٨");
        assertEquals(Integer.valueOf(18), fade.value());
        fade.field().setText("٩");
        for (int i = 0; i < 5; i++) {
            fade.field().append("٩");
            assertEquals("٦٠", fade.text());
            assertEquals(2, fade.field().getSelectionStart());
        }
        NumberControl goal = control(0, DhikrLibrary.MAX_REPETITIONS, 1, null);
        goal.field().setText("0");
        assertEquals(Integer.valueOf(0), goal.value());
        goal.field().setText("10000");
        assertEquals(Integer.valueOf(DhikrLibrary.MAX_REPETITIONS), goal.value());
    }

    @Test public void decimalsPreserveFractionAndPartialSignUntilAnActualOverflow() {
        var input = new android.widget.EditText(RuntimeEnvironment.getApplication());
        NumericBounds.attach(input, -90, 90, false);
        input.setText("−٠٫");
        input.append("٥");
        assertEquals("−٠٫٥", input.getText().toString());
        input.setText("-90.1");
        assertEquals("-90", DisplayFormat.asciiNumber(input.getText().toString()));
        input.setText("+٨٩٫٩");
        assertEquals("+٨٩٫٩", input.getText().toString());
        input.setText("٩١");
        assertEquals("90", DisplayFormat.asciiNumber(input.getText().toString()));
    }

    @Test public void buttonsHonorBoundsAndKeepTheEditableValueBetweenTheirTouchTargets() {
        NumberControl control = control(-2, 2, -2, null);
        View minus = button(control, 0);
        View plus = button(control, 2);
        Ui ui = new Ui(control.getContext());
        int target = ui.dp(Ui.TOUCH_TARGET_DP);
        layout(control, ui.dp(320));
        assertEquals(target, minus.getLayoutParams().width);
        assertEquals(target, plus.getLayoutParams().width);
        assertEquals(ui.dp(Ui.STEP_HEIGHT_DP), minus.getMeasuredHeight());
        assertEquals(minus.getMeasuredHeight(), plus.getMeasuredHeight());
        assertEquals(control.field(), button(control, 1));
        assertEquals(minus.getRight(), control.field().getLeft());
        assertEquals(control.field().getRight(), plus.getLeft());
        assertEquals("−٢", control.text());
        assertFalse(minus.isEnabled());
        assertTrue(plus.isEnabled());
        for (int i = 0; i < 4; i++) assertTrue(plus.performClick());
        assertEquals(Integer.valueOf(2), control.value());
        assertTrue(minus.isEnabled());
        assertFalse(plus.isEnabled());
    }

    @Test public void holdingAcceleratesToFiveStepsAndCommitsOnceWhenReleased() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            NumberControl control = control(0, 200, 0, null);
            List<Integer> commits = new ArrayList<>();
            control.onValueCommitted(commits::add);
            controller.get().setContentView(control);
            controller.visible();
            layout(control, 480);
            View plus = button(control, 2);
            timePasses(1);

            long tap = SystemClock.uptimeMillis();
            touch(plus, MotionEvent.ACTION_DOWN, tap);
            timePasses(50);
            touch(plus, MotionEvent.ACTION_UP, tap);
            timePasses(1);
            assertEquals(1, control.lastValidValue());
            assertEquals(List.of(1), commits);

            long hold = SystemClock.uptimeMillis();
            touch(plus, MotionEvent.ACTION_DOWN, hold);
            timePasses(ViewConfiguration.getLongPressTimeout() + 1L);
            assertEquals(2, control.lastValidValue());
            timePasses(449);
            assertEquals(3, control.lastValidValue());
            timePasses(2_000);
            int steady = control.lastValidValue();
            timePasses(1_000);
            assertEquals(5, control.lastValidValue() - steady);
            assertEquals(List.of(1), commits);
            int released = control.lastValidValue();
            touch(plus, MotionEvent.ACTION_UP, hold);
            timePasses(1_500);
            assertEquals(released, control.lastValidValue());
            assertEquals(List.of(1, released), commits);
        }
    }

    @Test public void pressStopsAtBoundAndOnTouchCancellation() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            NumberControl control = control(0, 2, 0, null);
            List<Integer> commits = new ArrayList<>();
            control.onValueCommitted(commits::add);
            controller.get().setContentView(control);
            controller.visible();
            layout(control, 480);
            View plus = button(control, 2);
            long hold = SystemClock.uptimeMillis();
            touch(plus, MotionEvent.ACTION_DOWN, hold);
            timePasses(ViewConfiguration.getLongPressTimeout() + 1_000L);
            assertFalse(plus.isEnabled());
            touch(plus, MotionEvent.ACTION_UP, hold);
            assertEquals(List.of(2), commits);

            View minus = button(control, 0);
            hold = SystemClock.uptimeMillis();
            touch(minus, MotionEvent.ACTION_DOWN, hold);
            timePasses(ViewConfiguration.getLongPressTimeout() + 1L);
            touch(minus, MotionEvent.ACTION_CANCEL, hold);
            timePasses(1_000);
            assertEquals(List.of(2, 1), commits);
            assertEquals(1, control.lastValidValue());
        }
    }

    private static void layout(NumberControl control, int width) {
        control.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        control.layout(0, 0, control.getMeasuredWidth(), control.getMeasuredHeight());
    }

    private static void timePasses(long millis) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static void touch(View view, int action, long down) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                view.getWidth() / 2f, view.getHeight() / 2f, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
    }

    private static NumberControl control(int minimum, int maximum, int position, String text) {
        Context context = RuntimeEnvironment.getApplication();
        L10n.setup(context, false);
        Ui.applyColors(context, false);
        return new NumberControl(context, new Ui(context), "المدة", minimum, maximum, position, text);
    }

    private static View button(NumberControl control, int index) {
        return ((LinearLayout) control.getChildAt(0)).getChildAt(index);
    }
}
