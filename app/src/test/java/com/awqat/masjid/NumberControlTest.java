package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.SeekBar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ-w384dp-h823dp-300dpi")
public class NumberControlTest {
    @Test public void localizedInputKeepsInvalidDraftAndAdjustsFromLastValidValue() {
        NumberControl control = control(-15, 15, 4, "−۰۷");
        assertEquals(Integer.valueOf(-7), control.value());
        control.field().setText("+١٢");
        assertEquals(12, control.sliderValue());
        assertEquals(Integer.valueOf(12), control.value());
        control.field().setText("١٢٢");
        assertEquals("١٢٢", control.text());
        assertNull(control.value());
        assertEquals(12, control.sliderValue());

        NumberControl recreated = control(-15, 15, control.sliderValue(), control.text());
        assertEquals("١٢٢", recreated.text());
        assertNull(recreated.value());
        assertEquals(12, recreated.sliderValue());
        assertTrue(button(recreated, 0).performClick());
        assertEquals("١١", recreated.text());
        assertEquals(Integer.valueOf(11), recreated.value());
    }

    @Test public void buttonsAndSliderHonorBoundsAndAccessibleTouchTargets() {
        NumberControl control = control(-2, 2, -2, null);
        View minus = button(control, 0);
        View plus = button(control, 3);
        SeekBar slider = (SeekBar) button(control, 1);
        Ui ui = new Ui(control.getContext());
        int target = ui.dp(Ui.TOUCH_TARGET_DP);
        control.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(320), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        control.layout(0, 0, control.getMeasuredWidth(), control.getMeasuredHeight());
        assertEquals(target, minus.getLayoutParams().width);
        assertEquals(target, plus.getLayoutParams().width);
        assertTrue(minus.getMeasuredHeight() >= target);
        assertTrue(plus.getMeasuredHeight() >= target);
        assertEquals(target, slider.getLayoutParams().height);
        assertEquals(1, control.getChildCount());
        assertEquals(control.field(), button(control, 2));
        assertEquals("−٢", control.text());
        assertEquals(control.field().getWidth(), control.field().getLayout().getWidth());
        assertFalse(minus.isEnabled());
        assertTrue(plus.isEnabled());
        assertEquals(-2, slider.getMin());
        assertEquals(2, slider.getMax());
        assertTrue(slider.isEnabled());

        Bundle selected = new Bundle();
        selected.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 2);
        assertTrue(slider.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), selected));
        assertEquals(Integer.valueOf(2), control.value());
        assertEquals("٢", control.text());
        assertTrue(minus.isEnabled());
        assertFalse(plus.isEnabled());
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
