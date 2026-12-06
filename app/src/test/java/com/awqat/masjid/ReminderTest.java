package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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

    @Test
    public void editorKeepsPartialNumbersAcrossRecreation() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.get().openTab(2);
            View content = controller.get().findViewById(android.R.id.content);
            findLabel(content, "إضافة تذكير").performClick();
            AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
            View form = editor.getWindow().getDecorView();
            field(form, "عنوان التذكير").setText("تجربة");
            field(form, "رقم اليوم").setText("");
            field(form, "السنة").setText("١٤");
            controller.recreate();
            editor = (AlertDialog) ShadowDialog.getLatestDialog();
            form = editor.getWindow().getDecorView();
            assertEquals("تجربة", field(form, "عنوان التذكير").getText().toString());
            assertEquals("", field(form, "رقم اليوم").getText().toString());
            assertEquals("١٤", field(form, "السنة").getText().toString());
        }
    }

    @Test
    public void editorReopensTheSelectedRepeatMenuAfterRecreation() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.get().openTab(2);
            View content = controller.get().findViewById(android.R.id.content);
            findLabel(content, "إضافة تذكير").performClick();
            AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
            findLabel(editor.getWindow().getDecorView(), "مرة واحدة").performClick();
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
            findLabel(controller.get().findViewById(android.R.id.content), "إضافة تذكير").performClick();
            View form = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            find(form, view -> view instanceof TextView && ((TextView) view).getText().toString()
                .startsWith("وقت التذكير")).performClick();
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
