package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class NotificationReliabilityTest {
    private Context context;
    private NotificationManager notifications;

    @Before public void setup() {
        var application = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        context = application;
        notifications = context.getSystemService(NotificationManager.class);
    }

    @Test public void allBundledClickAndNatureSoundsResolveToAppAssets() {
        AppSettings.ReminderSound[] sounds = {
                AppSettings.ReminderSound.DEFAULT,
                AppSettings.ReminderSound.SINGLE_CLICK_ALT,
                AppSettings.ReminderSound.DOUBLE_CLICK,
                AppSettings.ReminderSound.DOUBLE_CLICK_ALT,
                AppSettings.ReminderSound.BIRD_SHARP,
                AppSettings.ReminderSound.BIRD_SOFT,
                AppSettings.ReminderSound.CANARY,
                AppSettings.ReminderSound.BIRDS_WATER
        };
        for (AppSettings.ReminderSound sound : sounds) {
            assertEquals("android.resource", ReminderAudio.uri(context, sound, "").getScheme());
        }
        assertNull(ReminderAudio.uri(context, AppSettings.ReminderSound.SILENT, ""));
    }

    @Test public void quietBoundaryCarriesWhetherItStartsOrEndsQuietMode() {
        Bundle startsQuiet = new Bundle();
        startsQuiet.putInt("type", AlertScheduler.QUIET_BOUNDARY);
        startsQuiet.putBoolean("quietActive", true);
        assertEquals(Boolean.TRUE, AlertScheduler.quietBoundaryTarget(Collections.singletonList(startsQuiet)));

        Bundle endsQuiet = new Bundle();
        endsQuiet.putInt("type", AlertScheduler.QUIET_BOUNDARY);
        endsQuiet.putBoolean("quietActive", false);
        assertEquals(Boolean.FALSE, AlertScheduler.quietBoundaryTarget(Collections.singletonList(endsQuiet)));
        assertNull(AlertScheduler.quietBoundaryTarget(Collections.emptyList()));
    }

    @Test public void overlappingQuietModesScheduleModeChangesWithoutFalseBoundaryCues() {
        AlertScheduler.Plan plan = new AlertScheduler.Plan();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 8, 10, 0, 0, 0, ZoneId.of("UTC"));
        plan.addQuiet(start, start.plusMinutes(40), AppSettings.MuteMode.VIBRATE);
        plan.addQuiet(start.plusMinutes(10), start.plusMinutes(20), AppSettings.MuteMode.SILENT);
        plan.addQuietBoundaries();

        long vibrateStart = start.toInstant().toEpochMilli();
        long silentStart = start.plusMinutes(10).toInstant().toEpochMilli();
        long silentEnd = start.plusMinutes(20).toInstant().toEpochMilli();
        long vibrateEnd = start.plusMinutes(40).toInstant().toEpochMilli();
        assertEquals(Boolean.TRUE, AlertScheduler.quietBoundaryTarget(plan.timeline.get(vibrateStart)));
        assertNull(AlertScheduler.quietBoundaryTarget(plan.timeline.get(silentStart)));
        assertNull(AlertScheduler.quietBoundaryTarget(plan.timeline.get(silentEnd)));
        assertEquals(Boolean.FALSE, AlertScheduler.quietBoundaryTarget(plan.timeline.get(vibrateEnd)));
    }

    @Test public void replacingNotificationChannelsPreservesUserMutedState() {
        NotificationChannel previous = new NotificationChannel("adhan_notification", "Old adhan",
                NotificationManager.IMPORTANCE_NONE);
        NotificationChannel previousIqama = new NotificationChannel("iqama_notification", "Old iqama",
                NotificationManager.IMPORTANCE_DEFAULT);
        previousIqama.setSound(null, null);
        notifications.createNotificationChannel(previous);
        notifications.createNotificationChannel(previousIqama);
        AlertScheduler.registerChannels(context);
        NotificationChannel current = notifications.getNotificationChannel(AlertScheduler.ADHAN_CHANNEL);
        NotificationChannel currentIqama = notifications.getNotificationChannel(AlertScheduler.IQAMA_CHANNEL);
        assertNotNull(current);
        assertNotNull(currentIqama);
        assertEquals(NotificationManager.IMPORTANCE_NONE, current.getImportance());
        assertNull(current.getSound());
        assertNull(currentIqama.getSound());
    }

    @Test public void nextPrayerHasPublicCountdownAndKeepsOneStableNotification() {
        AppSettings settings = new AppSettings(context);
        settings.ongoingPrayer = true;
        settings.ongoingOnLockScreen = true;
        settings.iqamaMinutes = 0;
        settings.save();
        AlertScheduler.reschedule(context);

        StatusBarNotification status = status();
        assertNotNull(status);
        Notification notice = status.getNotification();
        var next = PrayerExtras.next(settings, Instant.now(), false, null);
        assertEquals(next.prayer.label, notice.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
        assertTrue(notice.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER));
        assertTrue(notice.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
        assertEquals(next.at.toInstant().toEpochMilli(), notice.when);
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility);
        assertEquals(Notification.VISIBILITY_PUBLIC, notice.publicVersion.visibility);
        assertEquals(notice.extras.getCharSequence(Notification.EXTRA_TITLE),
                notice.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE));
        assertTrue(notice.publicVersion.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
        assertFalse(notice.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains(settings.city));
        assertTrue((notice.flags & Notification.FLAG_ONGOING_EVENT) != 0);
        assertTrue((notice.flags & Notification.FLAG_NO_CLEAR) != 0);
        assertNotNull(notice.getSmallIcon());
        assertNotNull(notice.deleteIntent);
        assertNull(notice.bigContentView);
        View compact = notice.contentView.apply(context, new FrameLayout(context));
        assertTrue(((Chronometer) compact.findViewById(R.id.prayer_status_countdown)).isCountDown());
        assertEquals(View.VISIBLE, compact.findViewById(R.id.prayer_status_progress).getVisibility());

        settings.ongoingOnLockScreen = false;
        settings.save();
        AlertScheduler.reschedule(context);
        assertEquals(Notification.VISIBILITY_SECRET, status().getNotification().visibility);

        settings.ongoingPrayer = false;
        settings.save();
        AlertScheduler.reschedule(context);
        assertNull(status());
    }

    @Test public void aSwipeCoalescesForOneSecondThenRepostsTheCurrentPrayer() throws PendingIntent.CanceledException {
        AppSettings settings = new AppSettings(context);
        settings.ongoingPrayer = true;
        settings.iqamaEnabled = false;
        settings.iqamaMinutes = 0;
        settings.save();
        AlertScheduler.registerChannels(context);
        PrayerEngine.Prayer current = PrayerStatusWindow.forTime(settings, Instant.now()).slot.prayer;
        PrayerEngine.Prayer stale = current == PrayerEngine.Prayer.DHUHR ? PrayerEngine.Prayer.ASR : PrayerEngine.Prayer.DHUHR;
        ZonedDateTime oldAdhan = settings.prayerTimes(LocalDate.of(2026, 12, 6)).get(stale);
        PrayerNotifications.updateStatus(context, settings, oldAdhan.toInstant().minusSeconds(1));
        long swipeTime = SystemClock.elapsedRealtime();
        StatusBarNotification first = status();
        assertNotNull(first);
        assertEquals(stale.label, first.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE));
        notifications.cancel(first.getId());
        first.getNotification().deleteIntent.send();
        ShadowLooper.idleMainLooper();
        ShadowAlarmManager.ScheduledAlarm pending = statusRepost();
        assertNotNull(pending);
        assertEquals(swipeTime + 1_000, pending.getTriggerAtMs());
        assertEquals(AlarmManager.ELAPSED_REALTIME, pending.type);
        assertNull(status());

        ShadowSystemClock.advanceBy(Duration.ofMillis(500));
        first.getNotification().deleteIntent.send();
        ShadowLooper.idleMainLooper();
        assertEquals(pending.getTriggerAtMs(), statusRepost().getTriggerAtMs());
        ShadowSystemClock.advanceBy(Duration.ofMillis(499));
        PrayerNotifications.updateStatus(context, settings, Instant.now());
        assertNull(status());
        ShadowSystemClock.advanceBy(Duration.ofMillis(1));
        ShadowLooper.idleMainLooper();
        current = PrayerStatusWindow.forTime(settings, Instant.now()).slot.prayer;
        assertEquals(first.getId(), status().getId());
        assertEquals(current.label, status().getNotification().extras.getCharSequence(Notification.EXTRA_TITLE));
        assertNull(statusRepost());

        first.getNotification().deleteIntent.send();
        ShadowLooper.idleMainLooper();
        assertEquals(current.label, status().getNotification().extras.getCharSequence(Notification.EXTRA_TITLE));
        assertNull(statusRepost());
    }

    @Test public void turningOffStatusCancelsAQueuedRepost() throws PendingIntent.CanceledException {
        AppSettings settings = new AppSettings(context);
        settings.ongoingPrayer = true;
        settings.save();
        AlertScheduler.registerChannels(context);
        PrayerNotifications.updateStatus(context, settings, Instant.now());
        swipeStatus();

        settings.ongoingPrayer = false;
        settings.save();
        PrayerNotifications.updateStatus(context, settings, Instant.now());
        assertNull(statusRepost());
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        new AlertReceiver().onReceive(context, new Intent(PrayerNotifications.ACTION_REPOST_STATUS));
        assertNull(status());
    }

    @Test public void blockingStatusChannelBeforeRepostPreventsTheNotification() throws PendingIntent.CanceledException {
        AppSettings settings = new AppSettings(context);
        settings.ongoingPrayer = true;
        settings.save();
        AlertScheduler.registerChannels(context);
        PrayerNotifications.updateStatus(context, settings, Instant.now());
        swipeStatus();

        notifications.deleteNotificationChannel(PrayerNotifications.STATUS_CHANNEL);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        new AlertReceiver().onReceive(context, new Intent(PrayerNotifications.ACTION_REPOST_STATUS));
        assertNull(status());
        assertNull(statusRepost());
    }

    @Test public void statusFollowsIqamaEvenWhenItsAudioIsDisabled() {
        AppSettings settings = new AppSettings(context);
        settings.ongoingPrayer = true;
        settings.iqamaEnabled = false;
        settings.iqamaMinutes = 16;
        settings.save();
        AlertScheduler.registerChannels(context);
        ZonedDateTime adhan = settings.prayerTimes(LocalDate.of(2026, 12, 6)).get(PrayerEngine.Prayer.DHUHR);
        Instant at = adhan.toInstant();
        for (int phase = 0; phase < 4; phase++) {
            Instant now = at.plusSeconds(phase * 4 * 60);
            PrayerStatusWindow window = PrayerStatusWindow.forTime(settings, now);
            assertTrue(window.iqama);
            assertEquals(PrayerStatusWindow.RED, window.phase);
            assertEquals(100 - 25 * phase, window.progress);
            assertEquals(phase == 3 ? null : now.plusSeconds(4 * 60), window.nextVisualUpdate);
            PrayerNotifications.updateStatus(context, settings, now);
            Notification notice = status().getNotification();
            assertEquals(at.plusSeconds(16 * 60).toEpochMilli(), notice.when);
            assertEquals(PrayerEngine.Prayer.DHUHR.label, notice.extras.getCharSequence(Notification.EXTRA_TITLE));
            View view = notice.contentView.apply(context, new FrameLayout(context));
            assertEquals(View.VISIBLE, view.findViewById(R.id.prayer_status_progress).getVisibility());
            assertTrue(((Chronometer) view.findViewById(R.id.prayer_status_countdown)).isCountDown());
        }
        Instant end = at.plusSeconds(16 * 60);
        PrayerStatusWindow reached = PrayerStatusWindow.forTime(settings, end);
        assertTrue(reached.iqamaReached);
        assertEquals(PrayerStatusWindow.RED, reached.phase);
        PrayerNotifications.updateStatus(context, settings, end);
        Notification notice = status().getNotification();
        assertEquals(View.GONE, notice.contentView.apply(context, new FrameLayout(context))
                .findViewById(R.id.prayer_status_countdown).getVisibility());
        assertFalse(PrayerStatusWindow.forTime(settings, end.plusSeconds(60)).iqama);
        settings.iqamaMinutes = 0;
        assertFalse(PrayerStatusWindow.forTime(settings, at).iqama);
    }

    @Test public void nextAdhanProgressStartsChangingToYellowOnlyInTheLastHalfHour() {
        AppSettings settings = new AppSettings(context);
        settings.iqamaMinutes = 10;
        var times = settings.prayerTimes(LocalDate.of(2026, 12, 6));
        Instant nextAdhan = times.get(PrayerEngine.Prayer.ASR).toInstant();
        int previousProgress = 101;
        for (long secondsBefore : new long[]{1860, 1800, 900, 1}) {
            Instant now = nextAdhan.minusSeconds(secondsBefore);
            PrayerStatusWindow window = PrayerStatusWindow.forTime(settings, now);
            assertFalse(window.iqama);
            assertEquals(PrayerEngine.Prayer.ASR, window.slot.prayer);
            assertEquals(secondsBefore > 1800 ? PrayerStatusWindow.GREEN : PrayerStatusWindow.YELLOW, window.phase);
            assertEquals(Math.max(0, 1 - secondsBefore / 1800f), window.yellowAmount, 0.001f);
            assertTrue(window.progress <= previousProgress);
            previousProgress = window.progress;
        }
        PrayerStatusWindow iqama = PrayerStatusWindow.forTime(settings, nextAdhan);
        assertTrue(iqama.iqama);
        assertEquals(PrayerStatusWindow.RED, iqama.phase);
        assertEquals(100, iqama.progress);
    }

    @Test public void prayerStatusIsTheOnlyDefaultNoticeAndHasNoExpandedContentOrGroup() {
        AppSettings settings = new AppSettings(context);
        AlertScheduler.registerChannels(context);
        assertTrue(PrayerNotifications.updateStatus(context, settings, Instant.now()));
        AlertScheduler.notify(context, "extra", "A", "", AlertScheduler.REMINDER_CHANNEL);
        AppUpdateNotice.show(context, R.string.update_auto_confirmation);
        StatusBarNotification[] active = notifications.getActiveNotifications();
        assertEquals(1, active.length);
        Notification notice = active[0].getNotification();
        assertNull(notice.getGroup());
        assertNull(notice.bigContentView);
        assertNotNull(notice.contentView);
        assertNull(notifications.getNotificationChannel(notice.getChannelId()).getSound());
        assertFalse(notifications.getNotificationChannel(notice.getChannelId()).shouldVibrate());
        assertEquals(notice.getChannelId(), PrayerNotifications.forForegroundPlayback(context).getChannelId());
    }

    @Test public void changingTheStatusChannelKeepsAUserBlock() {
        notifications.createNotificationChannel(new NotificationChannel(PrayerNotifications.LEGACY_STATUS_CHANNEL,
                "Old prayer status", NotificationManager.IMPORTANCE_NONE));
        AlertScheduler.registerChannels(context);
        assertEquals(NotificationManager.IMPORTANCE_NONE,
                notifications.getNotificationChannel(PrayerNotifications.STATUS_CHANNEL).getImportance());
        assertFalse(PrayerNotifications.updateStatus(context, new AppSettings(context), Instant.now()));
    }

    @Test public void statusStaysUngroupedWhenOtherAlertsAreEnabled() {
        AppSettings settings = new AppSettings(context);
        settings.ongoingPrayer = true;
        settings.otherNotifications = true;
        settings.save();
        AlertScheduler.registerChannels(context);
        PrayerNotifications.updateStatus(context, settings, Instant.now());
        AlertScheduler.notify(context, "alert-a", "A", "", AlertScheduler.REMINDER_CHANNEL);
        AlertScheduler.notify(context, "alert-b", "B", "", AlertScheduler.REMINDER_CHANNEL);
        StatusBarNotification[] active = notifications.getActiveNotifications();
        assertEquals(3, active.length);
        assertEquals(3L, Arrays.stream(active).map(item -> item.getNotification().getGroup()).distinct().count());
        assertFalse(Arrays.stream(active).anyMatch(item ->
                (item.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0));
        AlertScheduler.clearExtraNotices(context);
        assertEquals(1, notifications.getActiveNotifications().length);
    }

    @Test public void silentStatusSchedulesAdhanAndIqamaBoundariesWithoutMinuteWakeUps() {
        AppSettings settings = new AppSettings(context);
        settings.ongoingPrayer = true;
        settings.adhanEnabled = false;
        settings.iqamaEnabled = false;
        settings.iqamaMinutes = 16;
        settings.save();
        AlertScheduler.reschedule(context);
        var next = PrayerExtras.next(settings, Instant.now(), false, null);
        long adhan = next.at.toInstant().toEpochMilli();
        assertTrue(isScheduled(adhan));
        assertTrue(isScheduled(adhan + 16 * 60_000));
        assertFalse(isScheduled(adhan + 60_000));

        PrayerNotifications.updateStatus(context, settings, next.at.toInstant());
        var shadow = Shadows.shadowOf(context.getSystemService(AlarmManager.class));
        var visual = shadow.getScheduledAlarms().stream()
                .filter(alarm -> AlertScheduler.ACTION_STATUS_VISUAL.equals(Shadows.shadowOf(alarm.operation).getSavedIntent().getAction()))
                .findFirst().orElseThrow();
        assertEquals(AlarmManager.RTC, visual.type);
        assertEquals(adhan + 4 * 60_000, visual.getTriggerAtMs());
    }

    @Test @Config(shadows = RejectOneRegistration.class)
    public void rejectedReplacementKeepsDesiredAlarmAndCancelsOnlyObsoleteAlarm() {
        AppSettings settings = new AppSettings(context);
        settings.adhanEnabled = false;
        settings.ongoingPrayer = false;
        ZonedDateTime first = ZonedDateTime.now(settings.zone()).plusDays(1).withHour(8).withMinute(0)
                .withSecond(0).withNano(0);
        long previous = first.toInstant().toEpochMilli();
        long removed = first.plusHours(1).toInstant().toEpochMilli();
        long added = first.plusHours(2).toInstant().toEpochMilli();
        settings.reminders.add(reminder("keep", first));
        settings.reminders.add(reminder("remove", first.plusHours(1)));
        settings.save();
        AlertScheduler.reschedule(context);
        assertTrue(isScheduled(previous));
        assertTrue(isScheduled(removed));

        RejectOneRegistration.rejected = previous;
        try {
            settings.reminders.remove(1);
            settings.reminders.add(reminder("add", first.plusHours(2)));
            settings.save();
            AlertScheduler.reschedule(context);

            var stamps = context.getSharedPreferences("scheduled_prayer_alarms", Context.MODE_PRIVATE)
                    .getStringSet("times", Collections.emptySet());
            assertTrue(stamps.contains(Long.toString(previous)));
            assertTrue(isScheduled(previous));
            assertTrue(isScheduled(added));
            assertFalse(isScheduled(removed));
            assertTrue(Shadows.shadowOf(context.getSystemService(AlarmManager.class)).getScheduledAlarms().stream()
                    .map(alarm -> Shadows.shadowOf(alarm.operation).getSavedIntent())
                    .anyMatch(intent -> AlertScheduler.ACTION_RETRY.equals(intent.getAction())));
        } finally {
            RejectOneRegistration.rejected = -1;
        }
    }

    @Test public void notificationPageKeepsLocationOnRotationAndBackReturnsToSettings() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.get().openTab(3);
            View content = controller.get().findViewById(android.R.id.content);
            tapRow(content, "الإشعارات");

            controller.recreate();
            content = controller.get().findViewById(android.R.id.content);
            String lockScreen = controller.get().getString(R.string.settings_status_on_lock_screen);
            assertNotNull(label(content, lockScreen));
            assertNotNull(label(content, "الأذان والتنبيه المبكر والإقامة"));
            assertNotNull(label(content, controller.get().getString(R.string.settings_alerts_reminders_summary)));
            assertNotNull(label(content, "الصامت التلقائي"));
            assertNull(label(content, "صلاحية عدم الإزعاج"));

            tapRow(content, controller.get().getString(R.string.settings_panel_permissions));
            content = controller.get().findViewById(android.R.id.content);
            assertNotNull(label(content, "التنبيه الدقيق"));
            assertNull(label(content, lockScreen));

            tapRow(content, controller.get().getString(R.string.settings_panel_quiet));
            controller.recreate();
            content = controller.get().findViewById(android.R.id.content);
            assertNotNull(label(content, "صلاحية عدم الإزعاج"));
            assertNull(label(content, "التنبيه الدقيق"));

            controller.get().onBackPressed();
            content = controller.get().findViewById(android.R.id.content);
            assertNotNull(label(content, "إعدادات الصلوات"));
            assertNull(label(content, lockScreen));
        }
    }

    @Test public void androidQuietRuleOpensTheQuietSettingsPanel() {
        Intent launch = new Intent(context, MainActivity.class).setAction(NotificationManager.ACTION_AUTOMATIC_ZEN_RULE);
        try (var controller = Robolectric.buildActivity(MainActivity.class, launch).setup()) {
            MainActivity activity = controller.get();
            View content = activity.findViewById(android.R.id.content);
            String lockScreen = activity.getString(R.string.settings_status_on_lock_screen);
            assertNotNull(label(content, "صلاحية عدم الإزعاج"));
            assertNotNull(label(content, "صامت الصلوات اليومية"));
            assertNull(label(content, lockScreen));

            tapRow(content, "صامت الصلوات اليومية");
            content = activity.findViewById(android.R.id.content);
            assertNotNull(label(content, activity.getString(R.string.prayer_quiet_enable_short)));
            assertNotNull(label(content, activity.getString(R.string.prayer_quiet_before_short)));
            assertNotNull(label(content, activity.getString(R.string.prayer_quiet_after_short)));
            assertNull(label(content, "صامت الصلوات اليومية"));

            tapRow(content, activity.getString(R.string.prayer_back_to_notifications));
            content = activity.findViewById(android.R.id.content);
            assertNotNull(label(content, "صامت الصلوات اليومية"));
            assertNotNull(label(content, "صلاحية عدم الإزعاج"));
            assertNull(label(content, lockScreen));
        }
    }

    private static void tapRow(View content, String title) {
        View row = label(content, title);
        assertNotNull(row);
        while (row != null && !row.isClickable()) {
            row = row.getParent() instanceof View parent ? parent : null;
        }
        assertNotNull(row);
        assertTrue(row.performClick());
    }

    private static View label(View view, String title) {
        if (view instanceof TextView && title.contentEquals(((TextView) view).getText())) return view;
        if (view.getContentDescription() != null && title.contentEquals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = label(group.getChildAt(i), title);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static AppSettings.Reminder reminder(String id, ZonedDateTime time) {
        return new AppSettings.Reminder(id, id, time.getYear(), time.getMonthValue(), time.getDayOfMonth(),
                time.getHour(), time.getMinute(), AppSettings.Repeat.ONCE, null, true);
    }

    private boolean isScheduled(long at) {
        return Shadows.shadowOf(context.getSystemService(AlarmManager.class)).getScheduledAlarms().stream()
                .anyMatch(alarm -> alarm.getTriggerAtMs() == at);
    }

    private void swipeStatus() throws PendingIntent.CanceledException {
        StatusBarNotification active = status();
        assertNotNull(active);
        notifications.cancel(active.getId());
        active.getNotification().deleteIntent.send();
        ShadowLooper.idleMainLooper();
        assertNotNull(statusRepost());
        assertNull(status());
    }

    private ShadowAlarmManager.ScheduledAlarm statusRepost() {
        return Shadows.shadowOf(context.getSystemService(AlarmManager.class)).getScheduledAlarms().stream()
                .filter(alarm -> PrayerNotifications.ACTION_REPOST_STATUS.equals(
                        Shadows.shadowOf(alarm.operation).getSavedIntent().getAction()))
                .findFirst().orElse(null);
    }

    private StatusBarNotification status() {
        return Arrays.stream(notifications.getActiveNotifications())
                .filter(notice -> PrayerNotifications.STATUS_CHANNEL.equals(notice.getNotification().getChannelId()))
                .findFirst().orElse(null);
    }

    @Implements(AlarmManager.class)
    public static class RejectOneRegistration extends ShadowAlarmManager {
        static long rejected = -1;

        @Override @Implementation protected boolean canScheduleExactAlarms() {
            return true;
        }

        @Override @Implementation protected void setExactAndAllowWhileIdle(int type, long time, PendingIntent operation) {
            if (time == rejected) throw new IllegalStateException("Rejected test registration");
            super.setExactAndAllowWhileIdle(type, time, operation);
        }
    }
}
