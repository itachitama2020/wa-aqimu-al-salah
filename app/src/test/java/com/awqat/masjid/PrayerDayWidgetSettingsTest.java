package com.awqat.masjid;

import static com.awqat.masjid.PrayerDayWidgetOptions.CalendarDisplay;
import static com.awqat.masjid.PrayerDayWidgetOptions.FontSize;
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
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;
import android.widget.EditText;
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
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ")
public class PrayerDayWidgetSettingsTest {
    private static final int WIDGET = 51;
    private static final int SECOND_WIDGET = 52;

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
            slide(activity, 25);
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
            TextView hijri = activity.findViewById(R.id.widget_day_preview_hijri);
            TextView gregorian = activity.findViewById(R.id.widget_day_preview_gregorian);
            assertEquals(View.VISIBLE, hijri.getVisibility());
            assertEquals(View.VISIBLE, gregorian.getVisibility());
            assertEquals(hijri.getTextSize(), gregorian.getTextSize(), 0f);

            size(activity, R.string.widget_day_hijri_size_description, FontSize.LARGE).performClick();
            size(activity, R.string.widget_day_gregorian_size_description, FontSize.SMALL).performClick();
            control(activity, R.string.widget_day_hijri_visible).performClick();
            assertFalse(size(activity, R.string.widget_day_hijri_size_description, FontSize.LARGE).isEnabled());
            assertTrue(size(activity, R.string.widget_day_gregorian_size_description, FontSize.SMALL).isEnabled());
            assertEquals(View.GONE, hijri.getVisibility());
            assertEquals(View.VISIBLE, gregorian.getVisibility());
            assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, WIDGET).hijri());

            controller.recreate();
            activity = controller.get();
            hijri = activity.findViewById(R.id.widget_day_preview_hijri);
            gregorian = activity.findViewById(R.id.widget_day_preview_gregorian);
            assertEquals(View.GONE, hijri.getVisibility());
            var largeHijri = size(activity, R.string.widget_day_hijri_size_description, FontSize.LARGE);
            assertTrue(largeHijri.isSelected());
            assertFalse(largeHijri.isEnabled());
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
        assertEquals(new CalendarDisplay(true, FontSize.LARGE), saved.hijri());
        assertEquals(new CalendarDisplay(false, FontSize.SMALL), saved.gregorian());
        assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).hijri());
        assertEquals(CalendarDisplay.DEFAULT, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).gregorian());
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

    @Test public void transparencyStagesIndependentlyAndExistingWidgetOnlyShowsSaveForChanges() {
        Context app = RuntimeEnvironment.getApplication();
        bindWidget(app, WIDGET);
        bindWidget(app, SECOND_WIDGET);
        Intent edit = open(app, WIDGET).setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING);
        try (var controller = Robolectric.buildActivity(PrayerDayWidgetSettingsActivity.class, edit).setup()) {
            var activity = controller.get();
            assertEquals(View.GONE, control(activity, R.string.settings_save).getVisibility());
            NumberControl percentage = numberControl(activity);
            slide(activity, 60);
            assertEquals(View.VISIBLE, control(activity, R.string.settings_save).getVisibility());
            assertEquals(0, PrayerDayWidgetOptions.load(app, WIDGET).transparency());
            slide(activity, 0);
            assertEquals(View.GONE, control(activity, R.string.settings_save).getVisibility());
            control(activity, R.string.number_control_increase).performClick();
            assertEquals(Integer.valueOf(1), percentage.value());
            control(activity, R.string.number_control_decrease).performClick();
            assertEquals(Integer.valueOf(0), percentage.value());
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
        assertEquals(70, saved.transparency());
        assertEquals(77, Color.alpha(saved.backgroundColor()));
        assertEquals(0, PrayerDayWidgetOptions.load(app, SECOND_WIDGET).transparency());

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

    private static View size(Activity activity, int description, FontSize size) {
        String label = activity.getString(description, activity.getString(size.label));
        View control = find(activity.getWindow().getDecorView(), view -> TextUtils.equals(label, view.getContentDescription()));
        assertNotNull(label, control);
        return control;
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
