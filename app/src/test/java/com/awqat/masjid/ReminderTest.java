package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.app.AlarmManager;
import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.NumberPicker;
import android.widget.Switch;

import java.time.LocalDate;
import java.time.ZonedDateTime;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ReminderTest {
    private static AppSettings settings() {
        return new AppSettings(RuntimeEnvironment.getApplication());
    }

    @Test
    public void legacyReminderKeepsItsHijriCalendarOnReadAndWrite() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().putString("reminders",
            "[{\"id\":\"lunar\",\"title\":\"TEST\",\"year\":1448,\"month\":9,\"day\":1,"
                + "\"hour\":8,\"minute\":0,\"repeat\":\"MONTHLY\",\"calendar\":\"SAUDI\"}]").apply();
        AppSettings initial = settings();
        initial.save();
        AppSettings.Reminder reminder = settings().reminders.get(0);
        assertEquals(AppSettings.Repeat.MONTHLY, reminder.repeat);
        assertEquals(HijriEngine.Calendar.SAUDI, reminder.fixedCalendar);
        assertEquals(HijriEngine.gregorian(1448, 9, 1, reminder.fixedCalendar, 0), reminder.start(initial));
    }

    @Test
    public void gregorianRemindersSkipInvalidMonthlyAndAnnualDates() {
        AppSettings settings = settings();
        AppSettings.Reminder monthly = new AppSettings.Reminder("month", "Test", 2027, 1, 31, 8, 45,
            AppSettings.Repeat.MONTHLY, null, true);
        AppSettings.Reminder leap = new AppSettings.Reminder("year", "Test", 2096, 2, 29, 8, 45,
            AppSettings.Repeat.YEARLY, null, true);
        assertEquals(LocalDate.of(2027, 3, 31), nextDay(settings, monthly, LocalDate.of(2027, 2, 1)));
        assertEquals(LocalDate.of(2104, 2, 29), nextDay(settings, leap, LocalDate.of(2097, 1, 1)));
    }

    @Test
    public void hijriYearlyReminderKeepsItsHijriMonthAndDay() {
        AppSettings settings = settings();
        AppSettings.Reminder lunar = new AppSettings.Reminder("annual", "Test", 1447, 9, 1, 8, 45,
            AppSettings.Repeat.YEARLY, HijriEngine.Calendar.SAUDI);
        LocalDate after = lunar.start(settings).plusDays(1);
        LocalDate expected = HijriEngine.gregorian(1448, 9, 1, lunar.fixedCalendar, 0);
        assertEquals(expected, nextDay(settings, lunar, after));
    }

    @Test
    public void dailyAndWeeklyRemindersRepeatAtTheSelectedLocalTime() {
        AppSettings settings = settings();
        settings.zoneId = "America/New_York";
        AppSettings.Reminder daily = new AppSettings.Reminder("daily", "Test", 2027, 3, 13, 8, 45,
            AppSettings.Repeat.DAILY, null, true);
        AppSettings.Reminder weekly = new AppSettings.Reminder("weekly", "Test", 2027, 3, 13, 8, 45,
            AppSettings.Repeat.WEEKLY, null, true);
        assertEquals(LocalDate.of(2027, 3, 15), nextDay(settings, daily, LocalDate.of(2027, 3, 15)));
        assertEquals(LocalDate.of(2027, 3, 20), nextDay(settings, weekly, LocalDate.of(2027, 3, 15)));
    }

    @Test
    public void schedulerRegistersYearlyGregorianAlarm() {
        var application = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        AppSettings settings = settings();
        ZonedDateTime target = ZonedDateTime.now(settings.zone()).plusDays(1).withHour(10).withMinute(37)
            .withSecond(0).withNano(0);
        settings.reminders.add(new AppSettings.Reminder("schedule", "Gregorian test alert", target.getYear() - 1,
            target.getMonthValue(), target.getDayOfMonth(), target.getHour(), target.getMinute(),
            AppSettings.Repeat.YEARLY, null, true));
        settings.reminderVisibility.setHidden("schedule", true);
        settings.save();

        AlertScheduler.reschedule(application);

        var alarms = Shadows.shadowOf(application.getSystemService(AlarmManager.class)).getScheduledAlarms();
        assertTrue(alarms.stream().filter(alarm -> alarm.getTriggerAtMs() == target.toInstant().toEpochMilli())
            .filter(alarm -> alarm.operation != null)
            .map(alarm -> Shadows.shadowOf(alarm.operation).getSavedIntent())
            .map(intent -> intent.getParcelableArrayListExtra("events", Bundle.class))
            .filter(events -> events != null)
            .flatMap(java.util.Collection::stream)
            .anyMatch(event -> "Gregorian test alert".equals(event.getString("title"))));
    }

    @Test public void dhikrCardSwitchAndEditorLeaveSunriseIndependentAfterUpgrade() {
        RuntimeEnvironment.getApplication().getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE)
                .edit().putBoolean(AppSettings.OTHER_NOTIFICATIONS_KEY, true)
                .putBoolean("sunriseAlarm", true).putInt("sunriseMinutes", 17).apply();
        AppSettings initial = settings();
        initial.reminderVisibility.rememberDailyRules(java.util.EnumSet.of(PresetReminders.Kind.SUNRISE));
        initial.saveReminderVisibility();
        var sunrise = initial.sunrise(SunriseAlerts.Slot.BEFORE);
        assertTrue(sunrise.enabled());
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            View page = activity.findViewById(android.R.id.content);
            String title = activity.getString(R.string.preset_dhikr_title);
            String toggle = activity.getString(R.string.reminder_enabled_for, title);
            Switch group = (Switch) findDescription(page, toggle);
            assertFalse(group.isChecked());
            group.performClick();
            assertEquals(2, PresetReminders.dailyRuleCount(settings()));
            findDescription(page, title).performClick();
            assertNull(findLabel(page, activity.getString(R.string.preset_sunrise)));
            assertNotNull(findLabel(page, activity.getString(R.string.preset_dhikr_morning)));
            findLabel(page, activity.getString(R.string.preset_dhikr_evening)).performClick();
            controller.recreate();
            activity = controller.get();
            page = activity.findViewById(android.R.id.content);
            visibleLabel(page, activity.getString(R.string.settings_save)).performClick();
            findDescription(page, toggle).performClick();
            AppSettings paused = settings();
            assertFalse(PresetReminders.dhikrEnabled(paused));
            assertEquals(java.util.Set.of(PresetReminders.Kind.MORNING),
                    paused.reminderVisibility.rememberedDailyRules());
            assertEquals(sunrise, paused.sunrise(SunriseAlerts.Slot.BEFORE));
            findDescription(page, toggle).performClick();
            AppSettings resumed = settings();
            assertTrue(resumed.presetDaily.get(PresetReminders.Kind.MORNING).enabled());
            assertFalse(resumed.presetDaily.get(PresetReminders.Kind.EVENING).enabled());
            assertEquals(sunrise, resumed.sunrise(SunriseAlerts.Slot.BEFORE));
        }
    }

    @Test public void personalAndBuiltInCardsMoveToHiddenRemindersAndCanReturn() {
        AppSettings settings = settings();
        LocalDate tomorrow = LocalDate.now(settings.zone()).plusDays(1);
        String title = "تذكيري السنوي";
        settings.reminders.add(new AppSettings.Reminder("yearly", title, tomorrow.getYear(),
                tomorrow.getMonthValue(), tomorrow.getDayOfMonth(), 9, 0, AppSettings.Repeat.YEARLY,
                null, true));
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            View page = activity.findViewById(android.R.id.content);
            String fasting = activity.getString(R.string.reminder_fasting);
            assertTrue(findDescription(page, activity.getString(R.string.reminder_edit_named, title)).performLongClick());
            selectLatest(0);
            assertTrue(findDescription(page, fasting).performLongClick());
            selectLatest(0);
            assertNull(findLabel(page, title));
            assertNull(findLabel(page, fasting));
            assertTrue(settings().reminders.get(0).enabled);
            assertTrue(settings().reminderVisibility.isHidden("yearly"));
            assertTrue(settings().reminderVisibility.isHidden(ReminderVisibility.Preset.FASTING));

            findLabel(page, activity.getString(R.string.reminder_hidden)).performClick();
            controller.recreate();
            activity = controller.get();
            page = activity.findViewById(android.R.id.content);
            assertNotNull(findLabel(page, title));
            assertNotNull(findLabel(page, fasting));
            assertTrue(findDescription(page, activity.getString(R.string.reminder_edit_named, title)).performLongClick());
            selectLatest(0);
            assertTrue(findDescription(page, fasting).performLongClick());
            selectLatest(0);
            assertNotNull(findLabel(page, activity.getString(R.string.reminder_hidden_empty)));
            activity.onBackPressed();
            assertNotNull(findLabel(page, title));
            assertNotNull(findLabel(page, fasting));
            assertFalse(settings().reminderVisibility.hasHiddenCards());
        }
    }

    @Test
    public void editorKeepsPartialNumbersAcrossRecreation() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.get().openTab(2);
            View content = controller.get().findViewById(android.R.id.content);
            findDescription(content, "إضافة تذكير").performClick();
            View form = controller.get().findViewById(android.R.id.content);
            field(form, "عنوان التذكير").setText("تجربة");
            assertNull(findLabel(form, "تاريخ البدء"));
            findLabel(form, "مرة واحدة").performClick();
            selectLatest(AppSettings.Repeat.DAILY.ordinal());
            field(form, "عدد مرات تكرار التذكير").setText("١٤");
            controller.recreate();
            form = controller.get().findViewById(android.R.id.content);
            assertEquals("تجربة", field(form, "عنوان التذكير").getText().toString());
            assertEquals("١٤", field(form, "عدد مرات تكرار التذكير").getText().toString());
        }
    }

    @Test
    public void editorReopensTheSelectedRepeatMenuAfterRecreation() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.get().openTab(2);
            View content = controller.get().findViewById(android.R.id.content);
            findDescription(content, "إضافة تذكير").performClick();
            findLabel(controller.get().findViewById(android.R.id.content), "مرة واحدة").performClick();
            controller.recreate();
            AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals("كل عام", chooser.getListView().getAdapter().getItem(4));
            chooser.getListView().performItemClick(null, 4, 4);
            assertFalse(chooser.isShowing());
        }
    }

    @Test
    public void editorRestoresUnconfirmedTimePickerValues() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.get().openTab(2);
            findDescription(controller.get().findViewById(android.R.id.content), "إضافة تذكير").performClick();
            View form = controller.get().findViewById(android.R.id.content);
            find(form, view -> view.isClickable() && view.getContentDescription() != null
                && view.getContentDescription().toString().startsWith("وقت ثابت.")).performClick();
            TimePickerDialog pickerDialog = (TimePickerDialog) ShadowDialog.getLatestDialog();
            TimePicker picker = (TimePicker) find(pickerDialog.getWindow().getDecorView(), view -> view instanceof TimePicker);
            assertFalse(picker.is24HourView());
            picker.setHour(17);
            picker.setMinute(42);
            controller.recreate();
            pickerDialog = (TimePickerDialog) ShadowDialog.getLatestDialog();
            picker = (TimePicker) find(pickerDialog.getWindow().getDecorView(), view -> view instanceof TimePicker);
            assertEquals(17, picker.getHour());
            assertEquals(42, picker.getMinute());
        }
    }

    @Test
    public void weeklyPrayerReminderKeepsItsLimitSoundAndToggle() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            findDescription(activity.findViewById(android.R.id.content), "إضافة تذكير").performClick();
            View form = activity.findViewById(android.R.id.content);
            assertNull(visibleLabel(form, activity.getString(R.string.settings_save)));
            assertNull(visibleLabel(form, activity.getString(R.string.reminder_period)));
            assertNotNull(visibleLabel(form, "مرة واحدة"));

            field(form, "عنوان التذكير").setText("مراجعة أسبوعية");
            visibleLabel(form, activity.getString(R.string.reminder_prayer_time)).performClick();
            View offset = find(form, view -> view instanceof PrayerOffsetControl);
            findDescription(offset, activity.getString(R.string.prayer_offset_edit, PrayerOffsetControl.label(activity, 0))).performClick();
            AlertDialog duration = (AlertDialog) ShadowDialog.getLatestDialog();
            View durationView = duration.getWindow().getDecorView();
            NumberPicker minutes = (NumberPicker) findDescription(durationView, activity.getString(R.string.prayer_offset_minutes));
            minutes.setValue(15);
            duration.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            visibleLabel(form, "مرة واحدة").performClick();
            selectLatest(AppSettings.Repeat.WEEKLY.ordinal());
            View weekdays = find(form, view -> view.isClickable() && view.getContentDescription() != null
                    && view.getContentDescription().toString().startsWith("أيام الأسبوع."));
            weekdays.performClick();
            AlertDialog week = (AlertDialog) ShadowDialog.getLatestDialog();
            int defaultWeekday = activity.today().getDayOfWeek().getValue() - 1;
            week.getListView().setItemChecked(defaultWeekday, true);
            week.getListView().setItemChecked(4, true);
            week.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            field(form, activity.getString(R.string.reminder_period)).setText("٤");
            findNamedValue(form, activity.getString(R.string.reminder_sound)).performClick();
            selectLatest(AppSettings.ReminderSound.SILENT.ordinal());
            visibleLabel(form, activity.getString(R.string.settings_save)).performClick();

            AppSettings.Reminder result = settings().reminders.get(0);
            assertEquals(AppSettings.Repeat.WEEKLY, result.repeat);
            assertEquals((1 << defaultWeekday) | (1 << 4), result.weekdays);
            assertEquals(PrayerEngine.Prayer.FAJR, result.prayer);
            assertEquals(-15, result.prayerOffset);
            assertEquals(4, result.repeatCount);
            assertEquals(AppSettings.ReminderSound.SILENT, result.sound);
            assertTrue(result.enabled);

            View page = activity.findViewById(android.R.id.content);
            Switch toggle = (Switch) find(page, view -> view instanceof Switch && view.getContentDescription() != null
                    && view.getContentDescription().toString().contains(result.title));
            assertNotNull(toggle);
            toggle.performClick();
            assertFalse(settings().reminders.get(0).enabled);
        }
    }

    @Test public void countStepsBetween999AndUnlimitedWithoutOpeningADialog() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            findDescription(activity.findViewById(android.R.id.content), "إضافة تذكير").performClick();
            View form = activity.findViewById(android.R.id.content);
            findLabel(form, "مرة واحدة").performClick();
            selectLatest(AppSettings.Repeat.DAILY.ordinal());
            field(form, "عنوان التذكير").setText("تنبيه يومي");
            EditText count = field(form, activity.getString(R.string.reminder_period));
            assertNotNull(findDescription(form, activity.getString(R.string.number_control_decrease)));
            assertNull(find(form, view -> view instanceof android.widget.SeekBar && view.isShown()));
            count.setText("٠");
            assertFalse(findDescription(form, activity.getString(R.string.number_control_decrease)).isEnabled());
            findDescription(form, activity.getString(R.string.number_control_increase)).performClick();
            assertEquals("1", DisplayFormat.asciiNumber(count.getText().toString()));
            findDescription(form, activity.getString(R.string.number_control_decrease)).performClick();
            assertNotNull(visibleLabel(form, activity.getString(R.string.reminder_unlimited)));
            findDescription(form, activity.getString(R.string.number_control_decrease)).performClick();
            assertEquals("999", DisplayFormat.asciiNumber(count.getText().toString()));
            count.setText("١٠٠٠");
            assertEquals("999", DisplayFormat.asciiNumber(count.getText().toString()));
            View increase = findDescription(form, activity.getString(R.string.number_control_increase));
            increase.performClick();
            assertNotNull(visibleLabel(form, activity.getString(R.string.reminder_unlimited)));
            assertFalse(increase.isEnabled());
            findDescription(form, activity.getString(R.string.number_control_decrease)).performClick();
            assertEquals("999", DisplayFormat.asciiNumber(count.getText().toString()));
            increase.performClick();
            visibleLabel(form, activity.getString(R.string.settings_save)).performClick();
            assertEquals(0, settings().reminders.get(0).repeatCount);
        }
    }

    @Test
    public void newReminderUsesOneOccurrenceByDefault() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            findDescription(activity.findViewById(android.R.id.content), "إضافة تذكير").performClick();
            View form = activity.findViewById(android.R.id.content);
            assertNull(visibleLabel(form, activity.getString(R.string.reminder_period)));
            assertNull(visibleLabel(form, "ميلادي"));
            visibleLabel(form, "مرة واحدة").performClick();
            selectLatest(AppSettings.Repeat.MONTHLY.ordinal());
            assertNotNull(visibleLabel(form, "ميلادي"));
            assertNotNull(visibleLabel(form, "هجري"));
            visibleLabel(form, "كل شهر").performClick();
            selectLatest(AppSettings.Repeat.ONCE.ordinal());
            assertNull(visibleLabel(form, "ميلادي"));
            field(form, "عنوان التذكير").setText("موعد واحد");
            visibleLabel(form, activity.getString(R.string.settings_save)).performClick();
            AppSettings.Reminder result = settings().reminders.get(0);
            assertEquals(AppSettings.Repeat.ONCE, result.repeat);
            assertEquals(1, result.repeatCount);
            assertTrue(result.enabled);
        }
    }

    private static void selectLatest(int index) {
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        dialog.getListView().performItemClick(null, index, index);
    }

    private static View visibleLabel(View root, String label) {
        if (root.getVisibility() != View.VISIBLE) return null;
        if (root instanceof TextView text && label.contentEquals(text.getText())) return root;
        if (root instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                View view = visibleLabel(group.getChildAt(index), label);
                if (view != null) return view;
            }
        }
        return null;
    }

    private static LocalDate nextDay(AppSettings settings, AppSettings.Reminder reminder, LocalDate after) {
        ZonedDateTime next = AlertScheduler.nextReminder(settings, reminder, after.atStartOfDay(settings.zone()).toInstant());
        assertNotNull(next);
        assertEquals(reminder.hour, next.getHour());
        assertEquals(reminder.minute, next.getMinute());
        return next.toLocalDate();
    }

    private static EditText field(View form, String label) {
        return (EditText) find(form, view -> view instanceof EditText && label.contentEquals(view.getContentDescription()));
    }

    private static View findLabel(View root, String label) {
        return find(root, view -> view instanceof TextView && label.contentEquals(((TextView) view).getText()));
    }

    private static View findDescription(View root, String label) {
        return find(root, view -> label.equals(view.getContentDescription()));
    }

    private static View findNamedValue(View root, String label) {
        return find(root, view -> view.isClickable() && view.getContentDescription() != null
                && view.getContentDescription().toString().startsWith(label + ". "));
    }

    private static View find(View view, java.util.function.Predicate<View> matches) {
        if (matches.test(view)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = find(group.getChildAt(i), matches);
                if (child != null) return child;
            }
        }
        return null;
    }
}
