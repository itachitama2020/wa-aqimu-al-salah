package com.awqat.masjid;

import static com.awqat.masjid.AppSettings.ReminderSound.ADHAN;
import static com.awqat.masjid.AppSettings.ReminderSound.CUSTOM;
import static com.awqat.masjid.AppSettings.ReminderSound.DEFAULT;
import static com.awqat.masjid.AppSettings.ReminderSound.SILENT;
import static com.awqat.masjid.PresetReminders.FastingAnchor.CLOCK;
import static com.awqat.masjid.PresetReminders.FastingAnchor.FASTING_FAJR;
import static com.awqat.masjid.PresetReminders.FastingAnchor.PREVIOUS_FAJR;
import static com.awqat.masjid.PresetReminders.FastingAnchor.PREVIOUS_ISHA;
import static com.awqat.masjid.PresetReminders.Kind.EVENING;
import static com.awqat.masjid.PresetReminders.Kind.MORNING;
import static com.awqat.masjid.PresetReminders.Kind.SUNRISE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.NumberPicker;
import android.widget.TextView;
import android.widget.TimePicker;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ")
public class PresetRemindersTest {
    private Context application;
    private AppSettings settings;

    @Before public void setup() {
        application = RuntimeEnvironment.getApplication();
        application.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().apply();
        settings = new AppSettings(application);
    }

    @Test public void whiteSuhoorHasItsOwnTimeSoundAndFajrDeadlineAndAvoidsDuplicateWakeups() {
        settings.presetFasting = new PresetReminders.Fasting(true, PresetReminders.Fast.WHITE_DAYS.bit(),
                19 * 60 + 7, new PresetReminders.Sound(SILENT, ""));
        assertFalse(settings.whiteSuhoor.enabled());
        settings.whiteSuhoor = settings.whiteSuhoor.withEnabled(true).withOffset(-42)
                .withSound(new PresetReminders.Sound(ADHAN, ""));
        settings.suhoorAlarm = true;
        settings.suhoorMinutes = 42;
        settings.save();
        settings.reload();
        assertTrue(settings.whiteSuhoor.alertOptions().timed());
        assertEquals(SILENT, settings.presetFasting.sound().type());
        assertEquals(ADHAN, settings.whiteSuhoor.sound().type());
        var first = lunarDay(1448, 7, 13);
        var plan = AlertScheduler.plan(settings, first, true, false, false);
        for (int i = 0; i < 3; i++) {
            var day = first.plusDays(i);
            long previous = day.minusDays(1).atTime(19, 7).atZone(settings.zone()).toInstant().toEpochMilli();
            assertTrue(plan.timeline.get(previous).stream()
                    .anyMatch(e -> (day + "/fasting").equals(e.getString("key"))));
            var fajr = settings.prayerTimes(day).get(PrayerEngine.Prayer.FAJR);
            var alarms = plan.timeline.get(fajr.minusMinutes(42).toInstant().toEpochMilli());
            var wake = alarms.stream().filter(e -> e.getBoolean(PresetReminders.WHITE_SUHOOR))
                    .findFirst().orElseThrow();
            assertTrue(wake.getBoolean("presetWake"));
            assertEquals(ADHAN.name(), wake.getString("presetSound"));
            assertEquals(fajr.toInstant().toEpochMilli(), wake.getLong("presetDeadline"));
            assertFalse(alarms.stream().anyMatch(e -> (day + "/suhoor").equals(e.getString("key"))));
        }
        settings.presetFasting = settings.presetFasting.withDays(0);
        assertTrue(PresetReminders.fastingEnabled(settings));
        assertEquals(3, whiteWakeCount(first));
        assertEquals(0, whiteWakeCount(lunarDay(1448, 9, 13)));
        assertEquals(2, whiteWakeCount(lunarDay(1448, 12, 13)));
        settings.presetFasting = settings.presetFasting.withEnabled(false);
        assertEquals(0, whiteWakeCount(first));
    }

    private long whiteWakeCount(LocalDate day) {
        return AlertScheduler.plan(settings, day, true, false, false).timeline.values().stream()
                .flatMap(java.util.Collection::stream).filter(e -> e.getBoolean(PresetReminders.WHITE_SUHOOR)).count();
    }

    @Test public void whiteSuhoorRejectsInvalidOffsetsAndUnrelatedDays() throws Exception {
        String key = PresetReminders.WHITE_SUHOOR;
        var valid = new org.json.JSONObject(settings.snapshot().getString(key));
        assertTrue(PresetReminders.validStored(key, valid.toString()));
        assertFalse(PresetReminders.validStored(key, valid.put("offset", 0).toString()));
        assertFalse(PresetReminders.validStored(key, valid.put("offset", -15)
                .put("days", PresetReminders.Fast.MONDAY.bit()).toString()));
    }

    @Test public void whiteSuhoorCanBeEnabledAloneAndEditedAcrossRotation() {
        settings.presetFasting = settings.presetFasting.withEnabled(true).withDays(0);
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            PresetReminderPages.showFasting(activity, activity.ui::showDialog);
            View body = activity.findViewById(android.R.id.content);
            assertFalse(editOffset(activity, body, -35).isEnabled());
            find(body, view -> view instanceof CheckBox box
                    && activity.getString(R.string.white_suhoor_enabled).contentEquals(box.getText())).performClick();
            editOffset(activity, body, -35).performClick();
            View picker = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
            var minutes = wheel(activity, picker, R.string.prayer_offset_minutes);
            assertEquals(1, minutes.getMinValue());
            minutes.setValue(44);
            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            var dialog = ShadowAlertDialog.getLatestAlertDialog();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            var restored = controller.get();
            find(restored.findViewById(android.R.id.content), view -> view instanceof TextView button
                    && restored.getString(R.string.settings_save).contentEquals(button.getText())).performClick();
            var saved = new AppSettings(restored);
            assertEquals(-44, saved.whiteSuhoor.offset());
            assertTrue(saved.whiteSuhoor.enabled());
            assertEquals(0, saved.presetFasting.days());
        }
    }

    @Test public void migratesLegacyFastingSunriseAndSuhoorWithoutMovingTheirTimes() throws Exception {
        application.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putBoolean("fastingOccasions", true).putBoolean("fastingWeekdays", true)
                .putInt("fastingHour", 19).putInt("fastingMinute", 27)
                .putBoolean("sunriseAlarm", true).putInt("sunriseMinutes", 17)
                .putBoolean("suhoorAlarm", true).putInt("suhoorMinutes", 36).apply();
        settings.reload();
        assertEquals(5, PresetReminders.fastingRuleCount(settings));
        assertEquals(19 * 60 + 27, settings.presetFasting.clock());
        assertEquals(-17, settings.presetDaily.get(SUNRISE).offset());
        assertFalse(settings.presetDaily.get(MORNING).enabled());
        assertTrue(settings.suhoorAlarm);

        var previous = BackupData.decode(BackupData.capture(application).encode());
        settings.presetFasting = new PresetReminders.Fasting(false, PresetReminders.Fast.TASUA.bit(), 1199,
                new PresetReminders.Sound(SILENT, ""));
        settings.save();
        settings.reload();
        assertFalse(PresetReminders.fastingEnabled(settings));
        assertTrue(settings.presetFasting.included(PresetReminders.Fast.TASUA));
        assertFalse(settings.presetFasting.included(PresetReminders.Fast.ASHURA));
        previous.restore(application);
        settings.reload();
        assertEquals(5, PresetReminders.fastingRuleCount(settings));
        assertTrue(settings.suhoorAlarm);
        assertEquals(36, settings.suhoorMinutes);
    }

    @Test public void independentHijriDaysRespectTheSelectedCalendarAndExcludeFestivalDates() {
        var fasting = new PresetReminders.Fasting(true, PresetReminders.Fast.TASUA.bit()
                | PresetReminders.Fast.ARAFAH.bit() | PresetReminders.Fast.WHITE_DAYS.bit(), 20 * 60,
                PresetReminders.Sound.SYSTEM);
        assertFalse(fasting.reason(lunarDay(1448, 1, 9), HijriEngine.date(lunarDay(1448, 1, 9), settings.calendar, 0)).isEmpty());
        assertEquals("", fasting.reason(lunarDay(1448, 1, 10), HijriEngine.date(lunarDay(1448, 1, 10), settings.calendar, 0)));
        assertFalse(fasting.reason(lunarDay(1448, 12, 9), HijriEngine.date(lunarDay(1448, 12, 9), settings.calendar, 0)).isEmpty());
        assertEquals("", fasting.reason(lunarDay(1448, 12, 13), HijriEngine.date(lunarDay(1448, 12, 13), settings.calendar, 0)));
        LocalDate day = lunarDay(1448, 1, 9);
        assertEquals(day.minusDays(1).atTime(20, 0).atZone(settings.zone()), fasting.time(day, settings, Map.of(), null));
        assertEquals("", fasting.reason(day, HijriEngine.date(day, settings.calendar, 1)));
    }

    @Test public void presetsScheduleOnlyTheirOwnDaysAndCarryTheRequestedSound() {
        settings.otherNotifications = true;
        var app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        LocalDate monday = LocalDate.of(2027, 1, 4);
        long start = monday.minusDays(1).atStartOfDay(settings.zone()).toInstant().toEpochMilli();
        settings.presetFasting = new PresetReminders.Fasting(true, PresetReminders.Fast.MONDAY.bit(), 20 * 60 + 5,
                new PresetReminders.Sound(SILENT, ""));
        settings.presetDaily.put(MORNING, new PresetReminders.Daily(true, PresetReminders.Anchor.FAJR, -15, 0,
                PresetReminders.dayBit(DayOfWeek.MONDAY), new PresetReminders.Sound(ADHAN, "")));
        settings.presetDaily.put(EVENING, new PresetReminders.Daily(true, PresetReminders.Anchor.CLOCK, 0, 19 * 60 + 7,
                PresetReminders.dayBit(DayOfWeek.TUESDAY), PresetReminders.Sound.SYSTEM));
        settings.save();
        AlertScheduler.reschedule(app, true, start);

        ZonedDateTime fastingTime = monday.minusDays(1).atTime(20, 5).atZone(settings.zone());
        String fastKey = monday + "/fasting";
        Bundle fasting = alarmEvent(app, fastingTime, fastKey);
        assertNotNull(fasting);
        assertEquals(SILENT.name(), fasting.getString("presetSound"));
        ZonedDateTime morningTime = settings.prayerTimes(monday).get(PrayerEngine.Prayer.FAJR).minusMinutes(15);
        assertEquals(ADHAN.name(), alarmEvent(app, morningTime, monday + "/dhikr/MORNING").getString("presetSound"));
        ZonedDateTime eveningTime = monday.plusDays(1).atTime(19, 7).atZone(settings.zone());
        assertNotNull(alarmEvent(app, eveningTime, monday.plusDays(1) + "/dhikr/EVENING"));
        assertNull(alarmEvent(app, monday.atTime(19, 7).atZone(settings.zone()), monday + "/dhikr/EVENING"));

        Intent alarm = alarmIntent(app, fastingTime);
        assertNotNull(alarm);
        AlertScheduler.deliver(app, alarm, fastingTime.toInstant().toEpochMilli());
        var notification = shadowOf(app.getSystemService(NotificationManager.class)).getNotification(fastKey, 700);
        assertNotNull(notification);
        assertEquals(AlertScheduler.QUIET_CHANNEL, notification.getChannelId());
    }

    @Test public void oldPresetJsonKeepsItsClockAndPrayerTimingSurvivesBackupRestore() throws Exception {
        var stored = application.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit();
        stored.putString("presetFasting", """
                {"enabled":true,"days":16,"clock":1175,"sound":"SILENT","custom":""}
                """).apply();
        settings.reload();
        assertEquals(CLOCK, settings.presetFasting.anchor());
        assertEquals(1175, settings.presetFasting.clock());
        assertEquals(SILENT, settings.presetFasting.sound().type());

        settings.presetFasting = settings.presetFasting.withAnchor(PREVIOUS_ISHA).withOffset(35);
        settings.save();
        var backup = BackupData.decode(BackupData.capture(application).encode());
        settings.presetFasting = settings.presetFasting.withAnchor(CLOCK).withClock(15);
        settings.save();
        backup.restore(application);
        settings.reload();
        assertEquals(PREVIOUS_ISHA, settings.presetFasting.anchor());
        assertEquals(35, settings.presetFasting.offset());
        assertEquals(1175, settings.presetFasting.clock());
        assertEquals(SILENT, settings.presetFasting.sound().type());
    }

    @Test public void prayerRelativeFastingUsesItsExplicitReferenceDayAndKeepsTheEventKey() {
        settings.otherNotifications = true;
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        LocalDate monday = LocalDate.of(2027, 1, 4);
        LocalDate sunday = monday.minusDays(1);
        long start = sunday.atStartOfDay(settings.zone()).toInstant().toEpochMilli();
        var reminder = new PresetReminders.Fasting(true, PresetReminders.Fast.MONDAY.bit(), 19 * 60,
                new PresetReminders.Sound(SILENT, ""), PREVIOUS_ISHA, 35);
        settings.presetFasting = reminder;
        settings.save();
        AlertScheduler.reschedule(application, true, start);
        String key = monday + "/fasting";
        ZonedDateTime afterIsha = settings.prayerTimes(sunday).get(PrayerEngine.Prayer.ISHA).plusMinutes(35);
        assertNotNull(alarmEvent(application, afterIsha, key));

        settings.presetFasting = reminder.withAnchor(FASTING_FAJR).withOffset(-25);
        settings.save();
        AlertScheduler.reschedule(application, true, start);
        ZonedDateTime dawn = settings.prayerTimes(monday).get(PrayerEngine.Prayer.FAJR);
        ZonedDateTime beforeFajr = dawn.minusMinutes(25);
        assertNull(alarmEvent(application, afterIsha, key));
        assertNotNull(alarmEvent(application, beforeFajr, key));
        AlertScheduler.deliver(application, alarmIntent(application, beforeFajr), beforeFajr.toInstant().toEpochMilli());
        var notifications = shadowOf(application.getSystemService(NotificationManager.class));
        var notice = notifications.getNotification(key, 700);
        assertNotNull(notice);
        assertEquals("تذكير بصيام اليوم", notice.extras.getCharSequence(Notification.EXTRA_TITLE));
        assertEquals(AlertScheduler.QUIET_CHANNEL, notice.getChannelId());

        assertNull(reminder.time(monday, settings,
                Map.of(PrayerEngine.Prayer.ISHA, dawn.minusMinutes(10)), dawn));
        assertEquals(0, reminder.withAnchor(FASTING_FAJR).offset());
    }

    @Test public void delayedRelativeFastingNotificationExpiresAfterTheFastingDawn() {
        settings.otherNotifications = true;
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        LocalDate monday = LocalDate.of(2027, 1, 4);
        settings.presetFasting = new PresetReminders.Fasting(true, PresetReminders.Fast.MONDAY.bit(), 20 * 60,
                PresetReminders.Sound.SYSTEM, FASTING_FAJR, -5);
        settings.save();
        AlertScheduler.reschedule(application, true, monday.atStartOfDay(settings.zone()).toInstant().toEpochMilli());
        ZonedDateTime dawn = settings.prayerTimes(monday).get(PrayerEngine.Prayer.FAJR);
        Intent alarm = alarmIntent(application, dawn.minusMinutes(5));
        assertNotNull(alarm);
        AlertScheduler.deliver(application, alarm, dawn.plusMinutes(2).toInstant().toEpochMilli());
        var notifications = shadowOf(application.getSystemService(NotificationManager.class));
        assertNull(notifications.getNotification(monday + "/fasting", 700));
    }

    @Test public void twelveHourFastingAndDhikrOffsetsSurviveBackupAndScheduleAcrossMidnight() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        LocalDate monday = LocalDate.of(2027, 1, 4);
        LocalDate sunday = monday.minusDays(1);
        int limit = 12 * 60;
        settings.presetFasting = new PresetReminders.Fasting(true, PresetReminders.Fast.MONDAY.bit(), 20 * 60,
                PresetReminders.Sound.SYSTEM, PREVIOUS_FAJR, -limit);
        settings.presetDaily.put(EVENING, new PresetReminders.Daily(true, PresetReminders.Anchor.MAGHRIB,
                limit, 18 * 60, PresetReminders.dayBit(DayOfWeek.SUNDAY), PresetReminders.Sound.SYSTEM));
        settings.save();
        var backup = BackupData.decode(BackupData.capture(application).encode());
        backup.restore(application);
        settings.reload();
        assertEquals(-limit, settings.presetFasting.offset());
        assertEquals(limit, settings.presetDaily.get(EVENING).offset());

        ZonedDateTime fastingTime = settings.prayerTimes(sunday).get(PrayerEngine.Prayer.FAJR).minusHours(12);
        assertEquals(monday.minusDays(2), fastingTime.toLocalDate());
        ZonedDateTime eveningTime = settings.prayerTimes(sunday).get(PrayerEngine.Prayer.MAGHRIB).plusHours(12);
        assertEquals(monday, eveningTime.toLocalDate());
        AlertScheduler.reschedule(application, true, fastingTime.minusMinutes(10).toInstant().toEpochMilli());
        assertNotNull(alarmEvent(application, fastingTime, monday + "/fasting"));
        assertNotNull(alarmEvent(application, eveningTime, sunday + "/dhikr/EVENING"));
    }

    @Test public void pickerAcceptsOnlyThePlatformToneAndIntentSentinels() {
        String key = RingtoneManager.EXTRA_RINGTONE_PICKED_URI;
        assertNull(ReminderSoundPicker.parseResult(new Intent()));
        assertEquals(SILENT, ReminderSoundPicker.parseResult(new Intent().putExtra(key, (Uri) null)).type());
        assertEquals(DEFAULT, ReminderSoundPicker.parseResult(new Intent().putExtra(key,
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))).type());
        Uri ringtone = Uri.parse("content://media/internal/audio/media/8");
        var custom = ReminderSoundPicker.parseResult(new Intent().putExtra(key, ringtone));
        assertEquals(CUSTOM, custom.type());
        assertEquals(ringtone.toString(), custom.custom());
        assertNull(ReminderSoundPicker.parseResult(new Intent().putExtra(key, Uri.parse("https://example.org/tone.mp3"))));
    }

    @Test public void fastingFormStagesSelectionsAndRestoresThePendingClockAfterRotation() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            PresetReminderPages.showFasting(activity, activity.ui::showDialog);
            View body = activity.findViewById(android.R.id.content);
            assertEquals(View.GONE, find(body, view -> view instanceof android.widget.TextView label
                    && activity.getString(R.string.settings_save).contentEquals(label.getText())).getVisibility());
            CheckBox enabled = (CheckBox) find(body, view -> view instanceof CheckBox box
                    && activity.getString(R.string.preset_fasting_enabled).contentEquals(box.getText()));
            enabled.performClick();
            assertTrue(enabled.isChecked());
            CheckBox monday = (CheckBox) find(body, view -> view instanceof CheckBox box
                    && activity.getString(R.string.preset_fast_monday).contentEquals(box.getText()));
            monday.performClick();
            assertTrue(monday.isChecked());
            assertFalse(new AppSettings(activity).presetFasting.enabled());
            View clock = find(body, view -> view.getContentDescription() != null && view.getContentDescription().toString()
                    .startsWith(activity.getString(R.string.preset_fasting_time) + "."));
            assertTrue(clock.performClick());
            AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
            var time = (TimePicker) find(picker.getWindow().getDecorView(), view -> view instanceof TimePicker);
            time.setHour(21);
            time.setMinute(42);
            controller.recreate();
            shadowOf(android.os.Looper.getMainLooper()).idle();
            picker = ShadowAlertDialog.getLatestAlertDialog();
            time = (TimePicker) find(picker.getWindow().getDecorView(), view -> view instanceof TimePicker);
            assertEquals(21, time.getHour());
            assertEquals(42, time.getMinute());
            assertFalse(new AppSettings(controller.get()).presetFasting.enabled());
        }
    }

    @Test public void fastingFajrOffsetEditsSurviveRotationAndSaveWithoutChangingTheFixedClock() {
        settings.presetFasting = new PresetReminders.Fasting(true, PresetReminders.Fast.MONDAY.bit(), 20 * 60,
                PresetReminders.Sound.SYSTEM);
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(2);
            PresetReminderPages.showFasting(activity, activity.ui::showDialog);
            View body = activity.findViewById(android.R.id.content);
            row(body, activity.getString(R.string.preset_anchor)).performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            dialog.getListView().performItemClick(null, FASTING_FAJR.ordinal(), FASTING_FAJR.ordinal());
            assertNull(row(body, activity.getString(R.string.preset_fasting_time)));

            editOffset(activity, body, 0).performClick();
            dialog = ShadowAlertDialog.getLatestAlertDialog();
            View picker = dialog.getWindow().getDecorView();
            wheel(activity, picker, R.string.prayer_offset_hours).setValue(6);
            wheel(activity, picker, R.string.prayer_offset_minutes).setValue(17);
            controller.recreate();
            shadowOf(Looper.getMainLooper()).idle();
            dialog = ShadowAlertDialog.getLatestAlertDialog();
            picker = dialog.getWindow().getDecorView();
            MainActivity restored = controller.get();
            assertEquals(6, wheel(restored, picker, R.string.prayer_offset_hours).getValue());
            assertEquals(17, wheel(restored, picker, R.string.prayer_offset_minutes).getValue());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            View save = find(restored.findViewById(android.R.id.content), view -> view instanceof TextView button
                    && restored.getString(R.string.settings_save).contentEquals(button.getText()));
            assertEquals(View.VISIBLE, save.getVisibility());
            save.performClick();

            var saved = new AppSettings(restored).presetFasting;
            assertEquals(FASTING_FAJR, saved.anchor());
            assertEquals(-377, saved.offset());
            assertEquals(20 * 60, saved.clock());
        }
    }

    @Test public void movingThroughThePrayerTimeChangesTheWordsWithoutOpeningThePicker() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            PrayerOffsetControl offset = new PrayerOffsetControl(activity, -720, 720, -1, ignored -> {});
            TextView before = editOffset(activity, offset, -1);
            assertTrue(before.getText().toString().startsWith("قبل"));
            assertTrue(before.getText().toString().contains("+"));
            TextView later = (TextView) find(offset, view -> activity.getString(R.string.prayer_offset_move_later)
                    .contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription()));
            TextView earlier = (TextView) find(offset, view -> activity.getString(R.string.prayer_offset_move_earlier)
                    .contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription()));
            assertEquals("−", later.getText().toString());
            assertEquals("+", earlier.getText().toString());
            assertTrue(later.performClick());
            assertTrue(editOffset(activity, offset, 0).getText().toString().contains("عند الموعد"));
            assertTrue(later.performClick());
            String after = editOffset(activity, offset, 1).getText().toString();
            assertTrue(after.startsWith("بعد"));
            assertTrue(after.contains("−"));
            assertEquals(1, offset.value());
            assertTrue(earlier.performClick());
            assertEquals(0, offset.value());
            assertTrue(earlier.performClick());
            assertEquals(-1, offset.value());
            assertTrue(editOffset(activity, offset, -1).getText().toString().contains("+"));
            assertFalse(ShadowAlertDialog.getLatestAlertDialog() != null
                    && ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }

    private static TextView editOffset(MainActivity activity, View root, int minutes) {
        String description = activity.getString(R.string.prayer_offset_edit, PrayerOffsetControl.label(activity, minutes));
        TextView button = (TextView) find(root, view -> view instanceof TextView
                && view.getContentDescription() != null && description.contentEquals(view.getContentDescription()));
        assertNotNull(button);
        return button;
    }

    private static NumberPicker wheel(MainActivity activity, View root, int label) {
        NumberPicker picker = (NumberPicker) find(root, view -> view instanceof NumberPicker
                && view.getContentDescription() != null
                && activity.getString(label).contentEquals(view.getContentDescription()));
        assertNotNull(picker);
        return picker;
    }

    private static View row(View body, String title) {
        return find(body, view -> view.getContentDescription() != null && view.getContentDescription().toString()
                .startsWith(title + "."));
    }

    private LocalDate lunarDay(int year, int month, int day) {
        return HijriEngine.gregorian(year, month, day, settings.calendar, 0);
    }

    private static Intent alarmIntent(Context app, ZonedDateTime when) {
        return shadowOf(app.getSystemService(AlarmManager.class)).getScheduledAlarms().stream()
                .filter(alarm -> alarm.getTriggerAtMs() == when.toInstant().toEpochMilli() && alarm.operation != null)
                .map(alarm -> shadowOf(alarm.operation).getSavedIntent())
                .filter(intent -> AlertScheduler.ACTION_ALARM.equals(intent.getAction())).findFirst().orElse(null);
    }

    private static Bundle alarmEvent(Context app, ZonedDateTime when, String key) {
        Intent intent = alarmIntent(app, when);
        if (intent == null) return null;
        ArrayList<Bundle> events = intent.getParcelableArrayListExtra("events", Bundle.class);
        return events == null ? null : events.stream().filter(event -> key.equals(event.getString("key"))).findFirst().orElse(null);
    }

    private static View find(View view, java.util.function.Predicate<View> matcher) {
        if (matcher.test(view)) return view;
        if (view instanceof ViewGroup children) for (int index = 0; index < children.getChildCount(); index++) {
            View result = find(children.getChildAt(index), matcher);
            if (result != null) return result;
        }
        return null;
    }
}
