package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.net.Uri;
import android.provider.Settings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class ReminderScheduleTest {
    private Context context;
    private AppSettings settings;

    @Before public void prepare() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().apply();
        settings = new AppSettings(context);
    }

    @Test public void selectedWeekdaysAndCountStayStableWithoutDeliveryCounters() {
        LocalDate monday = LocalDate.of(2027, 3, 1);
        AppSettings.Reminder alternate = reminder(monday, 10, AppSettings.Repeat.WEEKLY, true, 1 | 4, null, 0, 3);
        Instant before = monday.minusDays(1).atStartOfDay(settings.zone()).toInstant();
        var first = ReminderSchedule.nextOccurrence(settings, alternate, before);
        var second = ReminderSchedule.nextOccurrence(settings, alternate, first.time().toInstant());
        var third = ReminderSchedule.nextOccurrence(settings, alternate, second.time().toInstant());
        assertEquals(monday, first.date());
        assertEquals(monday.plusDays(2), second.date());
        assertEquals(monday.plusWeeks(1), third.date());
        assertEquals(third, ReminderSchedule.nextOccurrence(settings, alternate, second.time().toInstant()));
        assertNull(ReminderSchedule.nextOccurrence(settings, alternate, third.time().toInstant()));

        AppSettings.Reminder disabled = reminder(monday, 10, AppSettings.Repeat.WEEKLY, false, 1 | 4, null, 0, 3);
        assertNull(ReminderSchedule.nextOccurrence(settings, disabled, before));
    }

    @Test public void finiteCalendarSeriesSkipsMissingDatesWithoutCountingThem() {
        LocalDate january = LocalDate.of(2027, 1, 31);
        AppSettings.Reminder monthly = reminder(january, 10, AppSettings.Repeat.MONTHLY, true, 0, null, 0, 2);
        Instant february = LocalDate.of(2027, 2, 19).atStartOfDay(settings.zone()).toInstant();
        var second = ReminderSchedule.nextOccurrence(settings, monthly, february);
        assertEquals(LocalDate.of(2027, 3, 31), second.date());
        assertNull(ReminderSchedule.nextOccurrence(settings, monthly, second.time().toInstant()));

        AppSettings.Reminder yearly = reminder(LocalDate.of(2096, 2, 29), 10, AppSettings.Repeat.YEARLY, true, 0, null, 0, 2);
        Instant year2100 = LocalDate.of(2100, 1, 1).atStartOfDay(settings.zone()).toInstant();
        var leap = ReminderSchedule.nextOccurrence(settings, yearly, year2100);
        assertEquals(LocalDate.of(2104, 2, 29), leap.date());
        assertNull(ReminderSchedule.nextOccurrence(settings, yearly, leap.time().toInstant()));
    }

    @Test public void prayerOffsetAcrossMidnightKeepsThePrayerDateAndSelectedWeekday() {
        LocalDate thursday = LocalDate.of(2027, 6, 3);
        settings.prayerOffsets[PrayerEngine.Prayer.FAJR.ordinal()] = -60;
        AppSettings.Reminder beforeFajr = reminder(thursday, 0, AppSettings.Repeat.WEEKLY, true, 1 << 3,
                PrayerEngine.Prayer.FAJR, -180, 1);
        ZonedDateTime expected = settings.prayerTimes(thursday).get(PrayerEngine.Prayer.FAJR).minusHours(3);
        assertEquals(thursday.minusDays(1), expected.toLocalDate());
        var first = ReminderSchedule.nextOccurrence(settings, beforeFajr, expected.toInstant().minusNanos(1));
        assertEquals(thursday, first.date());
        assertEquals(expected, first.time());
        assertNull(ReminderSchedule.nextOccurrence(settings, beforeFajr, expected.toInstant()));

        settings.prayerOffsets[PrayerEngine.Prayer.ISHA.ordinal()] = 60;
        AppSettings.Reminder afterIsha = reminder(thursday, 0, AppSettings.Repeat.WEEKLY, true, 1 << 3,
                PrayerEngine.Prayer.ISHA, 180, 1);
        expected = settings.prayerTimes(thursday).get(PrayerEngine.Prayer.ISHA).plusHours(3);
        assertEquals(thursday.plusDays(1), expected.toLocalDate());
        var next = ReminderSchedule.nextOccurrence(settings, afterIsha, expected.toInstant().minusNanos(1));
        assertEquals(thursday, next.date());
        assertEquals(expected, next.time());
    }

    @Test public void daylightSavingGapAndOverlapStillProduceOneOccurrencePerCivilDay() {
        settings.zoneId = "America/New_York";
        LocalDate gap = LocalDate.of(2027, 3, 14);
        AppSettings.Reminder morning = reminder(gap, 2, AppSettings.Repeat.DAILY, true, 0, null, 0, 2);
        var first = ReminderSchedule.nextOccurrence(settings, morning, gap.atStartOfDay(settings.zone()).toInstant());
        assertEquals(gap, first.date());
        assertEquals(LocalTime.of(3, 30), first.time().toLocalTime());
        var second = ReminderSchedule.nextOccurrence(settings, morning, first.time().toInstant());
        assertEquals(gap.plusDays(1), second.date());
        assertEquals(LocalTime.of(2, 30), second.time().toLocalTime());

        LocalDate overlap = LocalDate.of(2027, 11, 7);
        AppSettings.Reminder once = reminder(overlap, 1, AppSettings.Repeat.ONCE, true, 0, null, 0, 0);
        var earlier = ReminderSchedule.nextOccurrence(settings, once, overlap.atStartOfDay(settings.zone()).toInstant());
        assertEquals(ZoneOffset.ofHours(-4), earlier.time().getOffset());
        assertNull(ReminderSchedule.nextOccurrence(settings, once, earlier.time().toInstant()));
    }

    @Test public void portableSettingsPreserveNewFieldsAndSupplyLegacyDefaults() throws Exception {
        LocalDate friday = LocalDate.of(2027, 3, 5);
        AppSettings.Reminder custom = new AppSettings.Reminder("portable", "Test", 2027, 3, 5, 10, 0,
                AppSettings.Repeat.WEEKLY, null, true, false, 16, PrayerEngine.Prayer.DHUHR, -35, 7,
                AppSettings.ReminderSound.CUSTOM, "content://media/internal/audio/media/88?canonical=1&title=Sound");
        settings.reminders.add(custom);
        settings.reminders.add(new AppSettings.Reminder("legacy", "Test", friday.getYear(), friday.getMonthValue(),
                friday.getDayOfMonth(), 10, 0, AppSettings.Repeat.WEEKLY, null, true));
        settings.save();
        BackupData backup = BackupData.decode(BackupData.capture(context).encode());
        settings.reminders.clear();
        settings.save();
        backup.restore(context);

        List<AppSettings.Reminder> recovered = new AppSettings(context).reminders;
        AppSettings.Reminder rebuilt = recovered.get(0);
        assertFalse(rebuilt.enabled);
        assertEquals(16, rebuilt.weekdays);
        assertEquals(PrayerEngine.Prayer.DHUHR, rebuilt.prayer);
        assertEquals(-35, rebuilt.prayerOffset);
        assertEquals(7, rebuilt.repeatCount);
        assertEquals(AppSettings.ReminderSound.CUSTOM, rebuilt.sound);
        assertEquals(custom.customSound, rebuilt.customSound);
        assertTrue(recovered.get(1).enabled);
        assertEquals(AppSettings.ReminderSound.DEFAULT, recovered.get(1).sound);
        assertEquals(0, recovered.get(1).repeatCount);
    }

    @Test public void notificationChannelsSeparateDifferentSoundsAndRejectNonAudioUris() {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        String base = "test_personal";
        var channel = new NotificationChannel(base, "Test", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
        manager.createNotificationChannel(channel);
        assertEquals(base, ReminderAudio.channel(context, AppSettings.ReminderSound.DEFAULT, "", base, "Test"));
        assertEquals(AlertScheduler.QUIET_CHANNEL,
                ReminderAudio.channel(context, AppSettings.ReminderSound.SILENT, "", base, "Test"));
        String picked = "content://media/internal/audio/media/42?canonical=1&title=Test";
        String custom = ReminderAudio.channel(context, AppSettings.ReminderSound.CUSTOM, picked, base, "Test");
        String takbir = ReminderAudio.channel(context, AppSettings.ReminderSound.TAKBIR, "", base, "Test");
        assertNotEquals(base, custom);
        assertNotEquals(custom, takbir);
        assertEquals(Uri.parse(picked), manager.getNotificationChannel(custom).getSound());
        assertNotNull(manager.getNotificationChannel(takbir).getSound());
        assertEquals(custom, ReminderAudio.channel(context, AppSettings.ReminderSound.CUSTOM, picked, base, "Test"));
        assertEquals(base, ReminderAudio.channel(context, AppSettings.ReminderSound.CUSTOM, "https://example.test/a", base, "Test"));
        assertFalse(ReminderAudio.validCustomSound("file:///private/a.mp3"));
        assertFalse(ReminderAudio.validCustomSound("content://media/external/images/media/5"));
        assertFalse(ReminderAudio.validCustomSound("content://other/internal/audio/media/42"));
    }

    @Test public void dueAlarmUsesCurrentReminderSoundAndSkipsAnEntryDisabledAfterScheduling() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        settings.adhanEnabled = false;
        settings.ongoingPrayer = false;
        ZonedDateTime time = Instant.ofEpochMilli(System.currentTimeMillis()).atZone(settings.zone())
                .plusMinutes(2).withSecond(0).withNano(0);
        AppSettings.Reminder first = new AppSettings.Reminder("enabled", "Audible", time.getYear(), time.getMonthValue(),
                time.getDayOfMonth(), time.getHour(), time.getMinute(), AppSettings.Repeat.ONCE, null, true, true, 0,
                null, 0, 1, AppSettings.ReminderSound.TAKBIR, "");
        AppSettings.Reminder second = new AppSettings.Reminder("disabled", "No notice", time.getYear(), time.getMonthValue(),
                time.getDayOfMonth(), time.getHour(), time.getMinute(), AppSettings.Repeat.ONCE, null, true);
        settings.reminders.addAll(List.of(first, second));
        settings.save();
        AlertScheduler.reschedule(context);
        long stamp = time.toInstant().toEpochMilli();
        var alarm = shadowOf(context.getSystemService(AlarmManager.class)).getScheduledAlarms().stream()
                .filter(candidate -> candidate.getTriggerAtMs() == stamp)
                .map(candidate -> shadowOf(candidate.operation).getSavedIntent())
                .filter(candidate -> AlertScheduler.ACTION_ALARM.equals(candidate.getAction()))
                .findFirst().orElseThrow();

        settings.reminders.set(1, new AppSettings.Reminder(second.id, second.title, second.year, second.month, second.day,
                second.hour, second.minute, second.repeat, null, true, false, 0, null, 0, 1, second.sound, ""));
        settings.save();
        AlertScheduler.deliver(context, alarm, stamp);
        AlertScheduler.deliver(context, alarm, stamp);

        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        var reminders = Arrays.stream(notifications.getActiveNotifications())
                .filter(notice -> notice.getTag() != null && notice.getTag().startsWith("hijri/"))
                .toList();
        assertEquals(1, reminders.size());
        var delivered = reminders.get(0);
        assertEquals("hijri/enabled/" + time.toLocalDate(), delivered.getTag());
        var sound = notifications.getNotificationChannel(delivered.getNotification().getChannelId()).getSound();
        assertEquals(Uri.parse("android.resource://" + context.getPackageName() + "/raw/takbir"), sound);
    }

    private AppSettings.Reminder reminder(LocalDate date, int hour, AppSettings.Repeat repeat, boolean enabled, int weekdays,
                                           PrayerEngine.Prayer prayer, int offset, int count) {
        return new AppSettings.Reminder("r", "Test", date.getYear(), date.getMonthValue(), date.getDayOfMonth(), hour, 30,
                repeat, null, true, enabled, weekdays, prayer, offset, count, AppSettings.ReminderSound.DEFAULT, "");
    }
}
