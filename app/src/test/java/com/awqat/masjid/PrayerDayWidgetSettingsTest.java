package com.awqat.masjid;

import static com.awqat.masjid.PrayerDayWidgetOptions.CalendarDisplay;
import static com.awqat.masjid.PrayerDayWidgetOptions.FontSize;
import static com.awqat.masjid.PrayerDayWidgetOptions.MonthFormat;
import static com.awqat.masjid.PrayerDayWidgetOptions.TapAction;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;
import android.widget.CheckBox;
import android.widget.ScrollView;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.Predicate;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ")
public class PrayerDayWidgetSettingsTest {
    @Test public void legacyVerticalSpacingAndHorizontalMarginAndCountdownTypographyPersistPerWidget() {
        Context app = RuntimeEnvironment.getApplication();
        PrayerDayWidgetOptions options = new PrayerDayWidgetOptions(PrayerDayWidgetOptions.Palette.GOLD,
                PrayerDayWidgetOptions.FontSize.DEFAULT, false, "", PrayerDayWidgetOptions.CalendarDisplay.DEFAULT,
                PrayerDayWidgetOptions.CalendarDisplay.DEFAULT, 0, PrayerDayWidgetOptions.Palette.GOLD.background,
                15, 14, PrayerDayWidgetOptions.MonthFormat.NUMBER, PrayerDayWidgetOptions.MonthFormat.NUMBER,
                PrayerDayWidgetOptions.TapAction.SETTINGS, PrayerDayWidgetOptions.FontWeights.DEFAULT,
                12, 17, 27, true);
        options.save(app, WIDGET);
        PrayerDayWidgetOptions restored = PrayerDayWidgetOptions.load(app, WIDGET);
        assertEquals(12, restored.rowVerticalInsetDp());
        assertEquals(17, restored.horizontalExternalMarginDp());
        assertEquals(27, restored.countdownTextSize());
        assertTrue(restored.countdownBold());
    }

    @Test public void externalMarginOnlyChangesTheSideFrameAndNeverAddsPrayerRowHeight() {
        Context app = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(app);
        var tight = withMargins(0, 4);
        var wide = withMargins(20, 18);
        View tightWidget = PrayerDayWidget.render(app, settings, java.time.Instant.now(), 320, 380,
                WIDGET, tight, null).apply(app, null);
        View wideWidget = PrayerDayWidget.render(app, settings, java.time.Instant.now(), 320, 380,
                SECOND_WIDGET, wide, null).apply(app, null);
        View tightContent = tightWidget.findViewById(R.id.widget_day_content);
        View wideContent = wideWidget.findViewById(R.id.widget_day_content);
        int density = Math.round(app.getResources().getDisplayMetrics().density);
        assertEquals(4 * density, tightContent.getPaddingLeft());
        assertEquals(4 * density, tightContent.getPaddingRight());
        assertEquals(18 * density, wideContent.getPaddingLeft());
        assertEquals(18 * density, wideContent.getPaddingRight());
        assertEquals(tightContent.getPaddingTop(), wideContent.getPaddingTop());
        assertEquals(tightContent.getPaddingBottom(), wideContent.getPaddingBottom());

        for (int id : new int[]{R.id.widget_day_fajr, R.id.widget_day_sunrise, R.id.widget_day_dhuhr,
                R.id.widget_day_asr, R.id.widget_day_maghrib, R.id.widget_day_isha}) {
            assertEquals(0, tightWidget.findViewById(id).getPaddingTop());
            assertEquals(0, tightWidget.findViewById(id).getPaddingBottom());
        }

        var tightSize = PrayerDayWidget.expandedPreviewSize(app, settings, tight, java.time.Instant.now(), 1);
        var wideSize = PrayerDayWidget.expandedPreviewSize(app, settings, wide, java.time.Instant.now(), 1);
        assertEquals(tightSize.getHeight(), wideSize.getHeight());
        assertEquals(28, wideSize.getWidth() - tightSize.getWidth());

        var maximumMargin = withMargins(0, 40);
        View minimumWidget = PrayerDayWidget.render(app, settings, java.time.Instant.now(), 124, 120,
                SECOND_WIDGET, maximumMargin, null).apply(app, null);
        int expectedSafeMargin = PrayerDayWidget.effectiveHorizontalMarginDp(maximumMargin, 124);
        assertEquals(6, expectedSafeMargin);
        assertEquals(expectedSafeMargin * density,
                minimumWidget.findViewById(R.id.widget_day_content).getPaddingLeft());
        assertEquals(View.GONE, minimumWidget.findViewById(R.id.widget_day_fajr_icon).getVisibility());
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.LEGACY)
    public void outerWidgetFrameFollowsBackgroundOpacity() {
        int previousFrameAlpha = 0;
        for (int transparency : new int[]{100, 50, 0}) {
            Canvas canvas = new Canvas();
            var drawing = Shadows.shadowOf(canvas);
            int background = withMargins(0, 8, transparency).backgroundColor();
            PrayerDayWidget.drawBackground(canvas, background, 320, 180);
            var fill = drawing.getDrawnRoundRect(0);
            int fillAlpha = Color.alpha(fill.paint.getColor());
            assertFalse(Paint.Style.STROKE == fill.paint.getStyle());
            assertEquals(Color.alpha(background), fillAlpha);
            if (transparency == 100) {
                assertEquals(1, drawing.getRoundRectPaintHistoryCount());
                continue;
            }
            assertEquals(2, drawing.getRoundRectPaintHistoryCount());
            var frame = drawing.getDrawnRoundRect(1);
            assertEquals(Paint.Style.STROKE, frame.paint.getStyle());
            assertTrue(frame.left > fill.left && frame.top > fill.top);
            assertTrue(frame.right < fill.right && frame.bottom < fill.bottom);
            int frameAlpha = Color.alpha(frame.paint.getColor());
            assertTrue(frameAlpha > previousFrameAlpha);
            assertTrue(frameAlpha < fillAlpha);
            previousFrameAlpha = frameAlpha;
        }
    }

    private static PrayerDayWidgetOptions withMargins(int legacyVerticalInset, int horizontalMargin) {
        return withMargins(legacyVerticalInset, horizontalMargin, 0);
    }

    private static PrayerDayWidgetOptions withMargins(int legacyVerticalInset, int horizontalMargin, int transparency) {
        return new PrayerDayWidgetOptions(PrayerDayWidgetOptions.Palette.GOLD, FontSize.DEFAULT, false, "",
                CalendarDisplay.DEFAULT, CalendarDisplay.DEFAULT, transparency, PrayerDayWidgetOptions.Palette.GOLD.background,
                15, 14, MonthFormat.NUMBER, MonthFormat.NUMBER, TapAction.SETTINGS,
                PrayerDayWidgetOptions.FontWeights.DEFAULT, legacyVerticalInset, horizontalMargin, 13, false);
    }

    private static final int WIDGET = 51;
    private static final int SECOND_WIDGET = 52;

    @Test public void widgetPreviewAndLauncherUseTheExactFontSizesInBothDirections() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        int[] groups = {R.string.widget_day_prayer_names_size, R.string.widget_day_prayer_times_size,
                R.string.widget_day_hijri_size, R.string.widget_day_gregorian_size};
        int[] ids = {R.id.widget_day_fajr_label, R.id.widget_day_fajr_time, R.id.widget_day_hijri,
                R.id.widget_day_gregorian};
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, open(app, WIDGET)).setup()) {
            var activity = controller.get();
            for (int index = 0; index < groups.length; index++) {
                EditText field = textSize(activity, groups[index]);
                for (int size : new int[]{13, 12, 19, 100, 48}) {
                    field.setText(Integer.toString(size));
                    TextView text = activity.findViewById(ids[index]);
                    assertEquals(PrayerDayWidget.sp(text.getContext(), size), text.getTextSize(), .1f);
                }
            }
            EditText names = textSize(activity, R.string.widget_day_prayer_names_size);
            names.setText("100");
            control(activity, R.string.widget_day_expand_preview).performClick();
            var expanded = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(expanded.isShowing());
            TextView expandedName = expanded.findViewById(R.id.widget_day_isha_label);
            assertNotNull(expandedName);
            assertEquals(PrayerDayWidget.sp(expandedName.getContext(), 100), expandedName.getTextSize(), .1f);
            var viewport = (HorizontalScrollView) find(expanded.getWindow().getDecorView(), HorizontalScrollView.class::isInstance);
            assertNotNull(viewport);
            int width = Math.round(240 * activity.getResources().getDisplayMetrics().density);
            int height = Math.round(360 * activity.getResources().getDisplayMetrics().density);
            viewport.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            viewport.layout(0, 0, width, height);
            assertTrue(viewport.getChildAt(0).getMeasuredWidth() > width);
            expanded.dismiss();
            names.setText("48");
            control(activity, R.string.settings_save).performClick();
        }
        View widget = PrayerDayWidget.render(app, new AppSettings(app), java.time.Instant.now(), 124, 120, WIDGET)
                .apply(app, null);
        for (int id : ids) {
            TextView text = widget.findViewById(id);
            assertEquals(PrayerDayWidget.sp(text.getContext(), 48), text.getTextSize(), .1f);
        }
    }

    @Test public void fullPreviewStaysPinnedAndEachBoldChoiceSurvivesSaveAndRestore() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        bindWidget(app, SECOND_WIDGET);
        Intent edit = open(app, WIDGET).setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, edit).setup()) {
            var activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 360, 800);
            ScrollView settings = (ScrollView) find(root, view -> view instanceof ScrollView);
            View preview = root.findViewById(R.id.widget_day_root);
            assertNotNull(preview.findViewById(R.id.widget_day_sunrise_label));
            assertNotNull(preview.findViewById(R.id.widget_day_isha_time));
            int[] before = new int[2];
            preview.getLocationOnScreen(before);
            int height = preview.getHeight();
            settings.scrollTo(0, 270);
            assertTrue(settings.getScrollY() > 0);
            int[] after = new int[2];
            preview.getLocationOnScreen(after);
            assertEquals(before[1], after[1]);
            assertEquals(height, preview.getHeight());

            int[] groups = {R.string.widget_day_prayer_names_size, R.string.widget_day_prayer_times_size,
                    R.string.widget_day_hijri_size, R.string.widget_day_gregorian_size};
            int[] labels = {R.id.widget_day_fajr_label, R.id.widget_day_fajr_time, R.id.widget_day_hijri,
                    R.id.widget_day_gregorian};
            for (int i = 0; i < groups.length; i++) {
                CheckBox check = boldCheck(activity, groups[i]);
                boolean enabled = !check.isChecked();
                check.performClick();
                assertEquals(enabled, hasBoldSpan(activity.findViewById(labels[i])));
                check.performClick();
                assertEquals(!enabled, hasBoldSpan(activity.findViewById(labels[i])));
            }
            boldCheck(activity, R.string.widget_day_gregorian_size).performClick();
            controller.recreate();
            activity = controller.get();
            assertTrue(boldCheck(activity, R.string.widget_day_gregorian_size).isChecked());
            control(activity, R.string.settings_save).performClick();
        }
        var changed = PrayerDayWidgetOptions.load(app, WIDGET);
        assertTrue(changed.fontWeights().gregorian());
        assertFalse(PrayerDayWidgetOptions.load(app, SECOND_WIDGET).fontWeights().gregorian());
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, edit).setup()) {
            control(controller.get(), R.string.widget_day_reset).performClick();
            assertEquals(changed, PrayerDayWidgetOptions.load(app, WIDGET));
            controller.recreate();
            assertFalse(boldCheck(controller.get(), R.string.widget_day_gregorian_size).isChecked());
            control(controller.get(), R.string.settings_save).performClick();
        }
        assertEquals(PrayerDayWidgetOptions.load(app, SECOND_WIDGET), PrayerDayWidgetOptions.load(app, WIDGET));
    }

    private static CheckBox boldCheck(Activity activity, int group) {
        String label = activity.getString(R.string.widget_day_bold_named, activity.getString(group));
        View view = find(activity.getWindow().getDecorView(), candidate -> candidate instanceof CheckBox
                && TextUtils.equals(label, candidate.getContentDescription()));
        assertNotNull(label, view);
        return (CheckBox) view;
    }

    private static boolean hasBoldSpan(TextView view) {
        CharSequence text = view.getText();
        return text instanceof Spanned styled && styled.getSpans(0, text.length(), StyleSpan.class).length > 0;
    }

    @Test public void diagonalSliderDragChangesTheValueWithoutMovingTheSettingsList() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, open(app, WIDGET)).setup()) {
            var activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 360, 800);
            ScrollView list = (ScrollView) find(root, view -> view instanceof ScrollView);
            SeekBar slider = sizeSlider(activity, R.string.widget_day_hijri_size);
            Rect bounds = new Rect(0, 0, slider.getWidth(), slider.getHeight());
            list.offsetDescendantRectToMyCoords(slider, bounds);
            list.scrollTo(0, bounds.top - 100);
            int before = list.getScrollY();
            assertTrue(before > 0);
            int previousSize = slider.getProgress();
            float startX = bounds.left + bounds.width() * .2f;
            float endX = bounds.left + bounds.width() * .8f;
            float startY = bounds.centerY() - before;
            assertTrue(startY > 0 && startY < list.getHeight());
            long downTime = android.os.SystemClock.uptimeMillis();
            dispatch(list, downTime, 0, MotionEvent.ACTION_DOWN, startX, startY);
            dispatch(list, downTime, 25, MotionEvent.ACTION_MOVE, endX, startY + 65);
            dispatch(list, downTime, 60, MotionEvent.ACTION_UP, endX, startY + 65);
            assertEquals(before, list.getScrollY());
            assertTrue(slider.getProgress() > previousSize);
        }
    }

    private static void dispatch(View receiver, long downTime, long offset, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(downTime, downTime + offset, action, x, y, 0);
        receiver.dispatchTouchEvent(event);
        event.recycle();
    }

    @Test public void colorPickerStagesAnyRgbAndSurvivesRotationWithoutSavingEarly() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        var original = PrayerDayWidgetOptions.load(app, WIDGET);
        Intent edit = open(app, WIDGET).setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, edit).setup()) {
            var activity = controller.get();
            activity.findViewById(R.id.widget_color_open).performClick();
            AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
            EditText code = picker.findViewById(R.id.widget_color_hex);
            code.setText("#C");
            assertFalse(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            code.setText("#A64FCE");
            assertTrue(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            controller.recreate();
            activity = controller.get();
            picker = ShadowAlertDialog.getLatestAlertDialog();
            code = picker.findViewById(R.id.widget_color_hex);
            assertEquals("#A64FCE", code.getText().toString());
            picker.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            assertEquals(View.GONE, control(activity, R.string.settings_save).getVisibility());
            assertEquals(original, PrayerDayWidgetOptions.load(app, WIDGET));

            activity.findViewById(R.id.widget_color_open).performClick();
            picker = ShadowAlertDialog.getLatestAlertDialog();
            code = picker.findViewById(R.id.widget_color_hex);
            code.setText("#A64FCE");
            picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertEquals(View.VISIBLE, control(activity, R.string.settings_save).getVisibility());
            assertEquals(original, PrayerDayWidgetOptions.load(app, WIDGET));
            slide(activity, 75);
            control(activity, R.string.settings_save).performClick();
        }
        var saved = PrayerDayWidgetOptions.load(app, WIDGET);
        assertEquals(0xFFA64FCE, saved.baseColor());
        assertEquals(0xBFA64FCE, saved.backgroundColor());
        assertEquals(original, PrayerDayWidgetOptions.load(app, SECOND_WIDGET));
    }

    @Test public void dateControlsKeepSizesThroughHidingAndRecreationUntilSave() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        bindWidget(app, SECOND_WIDGET);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, open(app, WIDGET)).setup()) {
            PrayerDayWidgetSettingsActivity activity = controller.get();
            TextView hijri = activity.findViewById(R.id.widget_day_hijri);
            TextView gregorian = activity.findViewById(R.id.widget_day_gregorian);
            assertEquals(View.VISIBLE, hijri.getVisibility());
            assertEquals(View.VISIBLE, gregorian.getVisibility());
            assertEquals(hijri.getTextSize(), gregorian.getTextSize(), 0f);

            textSize(activity, R.string.widget_day_hijri_size).setText("٩٢");
            textSize(activity, R.string.widget_day_gregorian_size).setText("٢٤");
            control(activity, R.string.widget_day_hijri_visible).performClick();
            assertFalse(textSize(activity, R.string.widget_day_hijri_size).isEnabled());
            assertFalse(sizeSlider(activity, R.string.widget_day_hijri_size).isEnabled());
            assertTrue(textSize(activity, R.string.widget_day_gregorian_size).isEnabled());
            assertEquals(View.GONE, hijri.getVisibility());
            assertEquals(View.VISIBLE, gregorian.getVisibility());
            assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, WIDGET).hijri());

            controller.recreate();
            activity = controller.get();
            hijri = activity.findViewById(R.id.widget_day_hijri);
            gregorian = activity.findViewById(R.id.widget_day_gregorian);
            assertEquals(View.GONE, hijri.getVisibility());
            var largeHijri = textSize(activity, R.string.widget_day_hijri_size);
            assertFalse(largeHijri.isEnabled());
            assertEquals("٩٢", textSize(activity, R.string.widget_day_hijri_size).getText().toString());
            control(activity, R.string.widget_day_hijri_visible).performClick();
            assertTrue(largeHijri.isEnabled());
            assertEquals(View.VISIBLE, hijri.getVisibility());
            assertTrue(hijri.getTextSize() > gregorian.getTextSize());
            control(activity, R.string.widget_day_gregorian_visible).performClick();
            assertEquals(View.GONE, gregorian.getVisibility());

            control(activity, R.string.settings_save).performClick();
            assertEquals(Activity.RESULT_OK, Shadows.shadowOf(activity).getResultCode());
        }
        PrayerDayWidgetOptions saved = PrayerDayWidgetOptions.load(app, WIDGET);
        assertEquals(new CalendarDisplay(true, FontSize.DEFAULT, 92), saved.hijri());
        assertEquals(new CalendarDisplay(false, FontSize.DEFAULT, 24), saved.gregorian());
        assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).hijri());
        assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).gregorian());
    }

    @Test public void textSizesMonthFormatsAndTouchActionAreIndependentAndPersistOnlyOnSave() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        bindWidget(app, SECOND_WIDGET);
        Intent edit = open(app, WIDGET).setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, edit).setup()) {
            var activity = controller.get();
            TextView hijri = activity.findViewById(R.id.widget_day_hijri);
            TextView gregorian = activity.findViewById(R.id.widget_day_gregorian);
            assertTrue(hijri.getText().toString().contains("/"));
            assertTrue(gregorian.getText().toString().contains("/"));
            choice(activity, R.string.widget_day_gregorian_month, MonthFormat.BOTH.label).performClick();
            choice(activity, R.string.widget_day_hijri_month, MonthFormat.NAME.label).performClick();
            assertTrue(gregorian.getText().toString().contains("("));
            assertFalse(hijri.getText().toString().contains("/"));
            textSize(activity, R.string.widget_day_prayer_names_size).setText("٩٢");
            textSize(activity, R.string.widget_day_prayer_times_size).setText("١٠١");
            assertFalse(control(activity, R.string.settings_save).isEnabled());
            String range = activity.getString(R.string.prayer_inline_number_range,
                    DisplayFormat.digits(1), DisplayFormat.digits(100));
            assertNotNull(find(activity.getWindow().getDecorView(), view -> view instanceof TextView text
                    && range.contentEquals(text.getText()) && view.getVisibility() == View.VISIBLE));
            controller.recreate();
            activity = controller.get();
            assertEquals("١٠١", textSize(activity, R.string.widget_day_prayer_times_size).getText().toString());
            textSize(activity, R.string.widget_day_prayer_times_size).setText("٢١");
            TextView labels = activity.findViewById(R.id.widget_day_fajr_label);
            TextView times = activity.findViewById(R.id.widget_day_fajr_time);
            assertTrue(labels.getTextSize() > times.getTextSize());
            choice(activity, R.string.widget_day_touch, TapAction.NONE.label).performClick();
            assertEquals(View.VISIBLE, control(activity, R.string.widget_day_reconfigure).getVisibility());
            assertEquals(TapAction.SETTINGS, PrayerDayWidgetOptions.load(app, WIDGET).tapAction());
            control(activity, R.string.settings_save).performClick();
        }
        var saved = PrayerDayWidgetOptions.load(app, WIDGET);
        assertEquals(92, saved.prayerNameSize());
        assertEquals(21, saved.prayerTimeSize());
        assertEquals(MonthFormat.NAME, saved.hijriMonthFormat());
        assertEquals(MonthFormat.BOTH, saved.gregorianMonthFormat());
        assertEquals(TapAction.NONE, saved.tapAction());
        assertEquals(TapAction.SETTINGS, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).tapAction());
    }

    @Test public void everyFontSliderIsVisibleWithoutDisclosureAndGrowsToTheRightInArabic() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, open(app, WIDGET)).setup()) {
            var activity = controller.get();
            View content = activity.findViewById(android.R.id.content);
            content.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            content.layout(0, 0, 360, 800);
            for (int label : new int[]{R.string.widget_day_hijri_size, R.string.widget_day_gregorian_size,
                    R.string.widget_day_prayer_names_size, R.string.widget_day_prayer_times_size}) {
                EditText field = textSize(activity, label);
                SeekBar slider = sizeSlider(activity, label);
                assertTrue(field.isShown());
                assertTrue(slider.isShown());
                assertTrue(field.isEnabled());
                assertEquals(0, field.getPaddingTop() + field.getPaddingBottom());
                assertEquals(0, field.getPaddingLeft() + field.getPaddingRight());
                assertEquals(View.LAYOUT_DIRECTION_LTR, slider.getLayoutDirection());
                assertEquals(1, slider.getMin());
                assertEquals(100, slider.getMax());
                assertTrue(touchProgress(slider, .85f) > touchProgress(slider, .15f));
                assertEquals(slider.getProgress(), Integer.parseInt(DisplayFormat.asciiNumber(field.getText().toString())));
                int beforeStep = slider.getProgress();
                View plus = stepButton(activity, label, R.string.number_control_increase);
                View minus = stepButton(activity, label, R.string.number_control_decrease);
                Rect valueBounds = screenBounds(field);
                assertTrue(screenBounds(minus).right <= valueBounds.left);
                assertTrue(valueBounds.right <= screenBounds(plus).left);
                plus.performClick();
                assertEquals(beforeStep + 1, slider.getProgress());
                minus.performClick();
                assertEquals(beforeStep, slider.getProgress());
            }
            SeekBar opacity = sizeSlider(activity, R.string.widget_day_opacity);
            assertEquals(View.LAYOUT_DIRECTION_LTR, opacity.getLayoutDirection());
            assertEquals(100, touchProgress(opacity, 1));
            assertFalse(stepButton(activity, R.string.widget_day_opacity, R.string.number_control_increase).isEnabled());
            assertEquals(0, touchProgress(opacity, 0));
            assertFalse(stepButton(activity, R.string.widget_day_opacity, R.string.number_control_decrease).isEnabled());
            control(activity, R.string.settings_save).performClick();
        }
        assertEquals(0, Color.alpha(PrayerDayWidgetOptions.load(app, WIDGET).backgroundColor()));
    }

    private static int touchProgress(SeekBar slider, float fraction) {
        float x = slider.getWidth() * fraction;
        float y = slider.getHeight() / 2f;
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0);
        slider.onTouchEvent(down);
        slider.onTouchEvent(up);
        down.recycle();
        up.recycle();
        return slider.getProgress();
    }

    @Test public void oldRequestedGregorianNameAndLegacySizesRemainInEffectUntilOverridden() {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putBoolean("widgetGregorianMonthName", true).commit();
        var stored = app.getSharedPreferences("prayer_day_widgets", Context.MODE_PRIVATE);
        stored.edit().putString(WIDGET + ".font_size", "LARGE").putString(WIDGET + ".hijri_size", "SMALL")
                .putInt(WIDGET + ".prayer_time_size", 1).putInt(WIDGET + ".gregorian_text_size", 100).commit();
        var old = PrayerDayWidgetOptions.load(app, WIDGET);
        assertEquals(16, old.prayerNameSize());
        assertEquals(11, old.prayerTimeSize());
        assertEquals(12, old.hijri().textSize());
        assertEquals(18, old.gregorian().textSize());
        assertEquals(MonthFormat.NAME, old.gregorianMonthFormat());
        assertEquals(MonthFormat.NAME, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).gregorianMonthFormat());
        assertEquals(MonthFormat.NUMBER, old.hijriMonthFormat());
        old.save(app, WIDGET);
        stored.edit().putInt(WIDGET + ".prayer_time_size", 100).commit();
        assertEquals(old, PrayerDayWidgetOptions.load(app, WIDGET));
    }

    @Test public void cancelKeepsSavedDateChoicesAndDeletingWidgetRestoresDefaults() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        var saved = new PrayerDayWidgetOptions(PrayerDayWidgetOptions.Palette.SLATE, FontSize.DEFAULT, false, "",
                new CalendarDisplay(false, FontSize.LARGE), new CalendarDisplay(true, FontSize.SMALL));
        saved.save(app, WIDGET);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, open(app, WIDGET)).setup()) {
            var activity = controller.get();
            assertFalse(((Switch) control(activity, R.string.widget_day_hijri_visible)).isChecked());
            control(activity, R.string.widget_day_hijri_visible).performClick();
            control(activity, R.string.widget_day_gregorian_visible).performClick();
            control(activity, R.string.widget_day_cancel).performClick();
            assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(activity).getResultCode());
        }
        assertEquals(saved, PrayerDayWidgetOptions.load(app, WIDGET));
        PrayerDayWidgetOptions.delete(app, WIDGET);
        assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, WIDGET).hijri());
        assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, WIDGET).gregorian());
    }

    @Test public void opacityStagesIndependentlyAndExistingWidgetOnlyShowsSaveForChanges() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        bindWidget(app, SECOND_WIDGET);
        Intent edit = open(app, WIDGET).setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, edit).setup()) {
            var activity = controller.get();
            assertEquals(View.GONE, control(activity, R.string.settings_save).getVisibility());
            NumberControl percentage = numberControl(activity);
            assertEquals(Integer.valueOf(100), percentage.value());
            assertEquals(255, Color.alpha(PrayerDayWidgetOptions.load(app, WIDGET).backgroundColor()));
            slide(activity, 60);
            assertEquals(View.VISIBLE, control(activity, R.string.settings_save).getVisibility());
            assertEquals(0, PrayerDayWidgetOptions.load(app, WIDGET).transparency());
            slide(activity, 100);
            assertEquals(View.GONE, control(activity, R.string.settings_save).getVisibility());
            control(activity, R.string.number_control_decrease).performClick();
            assertEquals(Integer.valueOf(99), percentage.value());
            control(activity, R.string.number_control_increase).performClick();
            assertEquals(Integer.valueOf(100), percentage.value());
            slide(activity, 60);
            percentage.field().setText("١٥٠");
            assertFalse(control(activity, R.string.settings_save).isEnabled());
            controller.recreate();
            activity = controller.get();
            percentage = numberControl(activity);
            assertEquals("١٥٠", percentage.text());
            assertEquals(60, percentage.sliderValue());
            assertFalse(control(activity, R.string.settings_save).isEnabled());
            percentage.field().setText("٧٠");
            assertEquals(Integer.valueOf(70), percentage.value());
            assertEquals(70, percentage.sliderValue());
            assertEquals(View.VISIBLE, control(activity, R.string.settings_save).getVisibility());
            assertTrue(control(activity, R.string.settings_save).isEnabled());
            control(activity, R.string.settings_save).performClick();
            assertEquals(Activity.RESULT_OK, Shadows.shadowOf(activity).getResultCode());
        }
        PrayerDayWidgetOptions saved = PrayerDayWidgetOptions.load(app, WIDGET);
        assertEquals(30, saved.transparency());
        assertEquals(179, Color.alpha(saved.backgroundColor()));
        assertEquals(0, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).transparency());
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, edit).setup()) {
            assertEquals(Integer.valueOf(70), numberControl(controller.get()).value());
            assertEquals(View.GONE, control(controller.get(), R.string.settings_save).getVisibility());
        }

        Intent add = open(app, SECOND_WIDGET).setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, add).setup()) {
            var activity = controller.get();
            assertEquals(View.VISIBLE, control(activity, R.string.settings_save).getVisibility());
            control(activity, R.string.settings_save).performClick();
            assertEquals(Activity.RESULT_OK, Shadows.shadowOf(activity).getResultCode());
        }
    }

    private static void slide(Activity activity, int value) {
        View slider = find(activity.getWindow().getDecorView(), view -> view instanceof SeekBar);
        assertNotNull(slider);
        Bundle selected = new Bundle();
        selected.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value);
        assertTrue(slider.performAccessibilityAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), selected));
    }

    private static NumberControl numberControl(Activity activity) {
        View control = find(activity.getWindow().getDecorView(), view -> view instanceof NumberControl);
        assertNotNull(control);
        return (NumberControl) control;
    }

    private static Intent open(Context app, int widgetId) {
        return new Intent(app, PrayerDayWidgetSettingsActivity.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
    }

    private static void bindWidget(Context app, int widgetId) {
        var info = new AppWidgetProviderInfo();
        info.provider = new ComponentName(app, PrayerDayWidget.class);
        info.initialLayout = R.layout.prayer_day_widget;
        Shadows.shadowOf(AppWidgetManager.getInstance(app)).addBoundWidget(widgetId, info);
    }

    private static View choice(Activity activity, int group, int option) {
        String label = activity.getString(R.string.widget_day_named_choice,
                activity.getString(group), activity.getString(option));
        View control = find(activity.getWindow().getDecorView(), view -> TextUtils.equals(label, view.getContentDescription()));
        assertNotNull(label, control);
        return control;
    }

    private static EditText textSize(Activity activity, int resource) {
        String label = activity.getString(resource);
        View control = find(activity.getWindow().getDecorView(), view -> view instanceof EditText
                && TextUtils.equals(label, view.getContentDescription()));
        assertNotNull(label, control);
        return (EditText) control;
    }

    private static SeekBar sizeSlider(Activity activity, int resource) {
        View slider = find(numericGroup(activity, resource), view -> view instanceof SeekBar);
        assertNotNull(slider);
        return (SeekBar) slider;
    }

    private static View stepButton(Activity activity, int group, int action) {
        String label = activity.getString(action);
        View button = find(numericGroup(activity, group), view -> TextUtils.equals(label, view.getContentDescription()));
        assertNotNull(button);
        return button;
    }

    private static Rect screenBounds(View view) {
        int[] position = new int[2];
        view.getLocationOnScreen(position);
        return new Rect(position[0], position[1], position[0] + view.getWidth(), position[1] + view.getHeight());
    }

    private static NumberControl numericGroup(Activity activity, int resource) {
        View parent = (View) textSize(activity, resource).getParent();
        while (!(parent instanceof NumberControl)) parent = (View) parent.getParent();
        return (NumberControl) parent;
    }

    private static View control(Activity activity, int resource) {
        String label = activity.getString(resource);
        View control = find(activity.getWindow().getDecorView(), view -> view instanceof TextView text &&
                (TextUtils.equals(label, text.getText()) || TextUtils.equals(label, view.getContentDescription())));
        assertNotNull(label, control);
        return control;
    }

    private static View find(View view, Predicate<View> match) {
        if (match.test(view)) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), match);
                if (found != null) return found;
            }
        }
        return null;
    }
}
