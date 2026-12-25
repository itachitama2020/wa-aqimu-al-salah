package com.awqat.masjid;

import static com.awqat.masjid.AppSettings.MuteMode.DND;
import static com.awqat.masjid.AppSettings.MuteMode.OFF;
import static com.awqat.masjid.AppSettings.MuteMode.SILENT;
import static com.awqat.masjid.AppSettings.MuteMode.VIBRATE;
import static com.awqat.masjid.AppSettings.PrayerOption.EARLY_MINUTES;
import static com.awqat.masjid.AppSettings.PrayerOption.IQAMA_MINUTES;
import static com.awqat.masjid.AppSettings.PrayerOption.QUIET_AFTER;
import static com.awqat.masjid.AppSettings.PrayerOption.QUIET_BEFORE;
import static com.awqat.masjid.PrayerEngine.Prayer.ASR;
import static com.awqat.masjid.PrayerEngine.Prayer.DHUHR;
import static com.awqat.masjid.PrayerEngine.Prayer.FAJR;
import static com.awqat.masjid.PrayerEngine.Prayer.ISHA;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Bundle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class SignedTimingTest {
    @Test public void legacyMagnitudesKeepTheirSideAndFridayOffsetsSurviveBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var stored = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        stored.edit().putInt("quietBeforeMinutes", 20).putInt("quietAfterMinutes", 35)
                .putInt("earlyMinutes", 15).putInt("iqamaMinutes", 30)
                .putInt("fridayQuietBeforeMinutes", 10).putInt("fridayQuietAfterMinutes", 25)
                .putInt("tarawihDelayMinutes", 40).putInt("tarawihQuietBeforeMinutes", 5)
                .putInt("tarawihDurationMinutes", 60).putInt("suhoorMinutes", 25).apply();

        AppSettings settings = new AppSettings(context);
        assertEquals(-20, settings.timingOffsetFor(null, QUIET_BEFORE));
        assertEquals(35, settings.timingOffsetFor(null, QUIET_AFTER));
        assertEquals(-15, settings.earlyOffsetFor(null));
        assertEquals(30, settings.iqamaMinutesFor(null));
        assertEquals(-10, settings.fridayQuietOffset(true));
        assertEquals(25, settings.fridayQuietOffset(false));
        assertEquals(40, settings.tarawihStartOffset());
        assertEquals(-5, settings.tarawihQuietOffset(true));
        assertEquals(60, settings.tarawihQuietOffset(false));
        assertEquals(-25, settings.suhoorOffset());

        Bundle oldSnapshot = settings.snapshot();
        settings.setFridayQuietOffset(true, -31);
        settings.setFridayQuietOffset(false, -1);
        settings.save();
        BackupData backup = BackupData.decode(BackupData.capture(context).encode());
        stored.edit().clear().apply();
        backup.restore(context);
        AppSettings restored = new AppSettings(context);
        assertEquals(-31, restored.fridayQuietOffset(true));
        assertEquals(-1, restored.fridayQuietOffset(false));

        restored.restoreSnapshot(oldSnapshot);
        restored.save();
        assertEquals(-10, new AppSettings(context).fridayQuietOffset(true));
    }

    @Test public void fridayModeReplacesDhuhrOnlyOnFridayAndSurvivesBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putBoolean("quietFriday", true).apply();
        AppSettings settings = new AppSettings(context);
        assertEquals(SILENT, settings.fridayQuietMode());
        assertTrue(settings.setPrayerQuietMode(DHUHR, VIBRATE));
        settings.setQuietLead(DHUHR, 12);
        settings.setQuietDuration(DHUHR, 45);
        settings.setFridayQuietMode(DND);
        settings.setFridayQuietLead(-3);
        settings.setFridayQuietDuration(16);
        settings.save();
        BackupData backup = BackupData.decode(BackupData.capture(context).encode());
        prefs.edit().clear().apply();
        backup.restore(context);
        AppSettings restored = new AppSettings(context);
        LocalDate friday = LocalDate.of(2026, 12, 11);
        ZonedDateTime noon = restored.prayerTimes(friday).get(DHUHR);
        ZonedDateTime saturday = restored.prayerTimes(friday.plusDays(1)).get(DHUHR);
        AlertScheduler.Plan plan = AlertScheduler.plan(restored, friday, false, false, false);
        assertEquals(OFF, plan.quietModeAt(epoch(noon)));
        assertEquals(DND, plan.quietModeAt(epoch(noon.plusMinutes(3))));
        assertEquals(OFF, plan.quietModeAt(epoch(noon.plusMinutes(19))));
        assertEquals(VIBRATE, plan.quietModeAt(epoch(saturday.minusMinutes(12))));
        assertTrue(restored.toggleQuickQuiet(DHUHR, friday));
        assertEquals(OFF, restored.quickQuietModeFor(DHUHR, friday));
        assertEquals(VIBRATE, restored.quickQuietModeFor(DHUHR, friday.plusDays(1)));
        assertFalse(restored.setPrayerQuietMode(DHUHR, DND));
        restored.setFridayQuietDuration(-42);
        assertEquals(0, restored.fridayQuietDuration());
        restored.save();
        assertEquals(OFF, new AppSettings(context).fridayQuietMode());
    }

    @Test public void legacyDhuhrQuietWindowIsCopiedOnceAndLockCoversFriday() {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putBoolean("customPrayerSettings", true).putInt("profile_DHUHR_QUIET_ENABLED", 2)
                .putInt("profile_DHUHR_QUIET_DURATION", 25).putInt("profile_DHUHR_QUIET_BEFORE", 10).apply();
        AppSettings settings = new AppSettings(context);
        assertEquals(VIBRATE, settings.fridayQuietMode());
        assertEquals(10, settings.fridayQuietLead());
        assertEquals(25, settings.fridayQuietDuration());
        settings.setQuietDuration(DHUHR, 33);
        settings.save();
        AppSettings saved = new AppSettings(context);
        assertEquals(25, saved.fridayQuietDuration());
        saved.savePrayersLocked(true);
        assertFalse(saved.toggleQuickQuiet(DHUHR, LocalDate.of(2026, 12, 11)));
        saved.setFridayQuietDuration(40);
        assertEquals(25, saved.fridayQuietDuration());
    }

    @Test public void overlappingWindowsRecoverInOrderWithoutExtraEntryOrExit() {
        AlertScheduler.Plan plan = new AlertScheduler.Plan();
        ZonedDateTime time = ZonedDateTime.parse("2026-12-11T12:00:00+03:00");
        plan.addQuiet(time, time.plusMinutes(50), VIBRATE);
        plan.addQuiet(time.plusMinutes(5), time.plusMinutes(35), SILENT);
        plan.addQuiet(time.plusMinutes(8), time.plusMinutes(20), DND);
        plan.addQuietBoundaries();
        assertEquals(DND, plan.quietModeAt(epoch(time.plusMinutes(10))));
        assertEquals(SILENT, plan.quietModeAt(epoch(time.plusMinutes(20))));
        assertEquals(VIBRATE, plan.quietModeAt(epoch(time.plusMinutes(35))));
        assertEquals(OFF, plan.quietModeAt(epoch(time.plusMinutes(50))));
        assertEquals(epoch(time.plusMinutes(50)), plan.quietEnd(epoch(time.plusMinutes(10))));
        assertEquals(7, plan.timeline.size());
        assertTrue(plan.timeline.containsKey(epoch(time.plusMinutes(8).minusSeconds(5))));
    }

    @Test public void dndWarningAndExitFollowMergedWindowsAndNeverRepeatAfterTheBoundary() {
        AlertScheduler.Plan plan = new AlertScheduler.Plan();
        ZonedDateTime noon = ZonedDateTime.parse("2026-12-11T12:00:00+03:00");
        plan.addQuiet(noon, noon.plusMinutes(20), DND);
        plan.addQuiet(noon.plusMinutes(18), noon.plusMinutes(30), DND);
        plan.addQuietBoundaries();
        assertEquals(3, plan.timeline.size());
        long start = epoch(noon), end = epoch(noon.plusMinutes(30)), warn = start - 5000;
        assertEquals(end, plan.quietEnd(start));
        assertEquals(end + 10_000L, plan.quietSafetyCheck(start));
        assertEquals(0L, plan.quietSafetyCheck(end));
        var events = plan.timeline.get(warn);
        assertNotNull(events);
        assertEquals(OFF, plan.quietModeAt(warn));
        assertEquals(QuietCueType.BEFORE_DND, plan.transitionCue(events, warn, warn, false, false));
        assertEquals(null, plan.transitionCue(events, warn, start, true, false));
        assertEquals(null, new AlertScheduler.Plan().transitionCue(events, warn, warn, false, false));
        assertEquals(null, plan.transitionCue(plan.timeline.get(start), start, start, true, false));
        assertEquals(null, plan.transitionCue(plan.timeline.get(end), end, end, false, false));
        assertEquals(QuietCueType.AFTER_DND, plan.transitionCue(plan.timeline.get(end), end, end, false, true));
    }

    @Test public void quietCueUsesImportedAudioAndRestoresItsUpdatedPath() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        AppSettings original = new AppSettings(app);
        original.voices.put("content://example/clip", "test");
        original.setQuietCue(QuietCueType.BEFORE_DND, "content://example/clip");
        original.setQuietCue(QuietCueType.END, AppSettings.IQAMA_NO_SOUND);
        original.save();
        BackupData backup = BackupData.decode(BackupData.capture(app).encode());
        backup.remapAudio(path -> "file:///restored_audio/test.ogg");
        backup.restore(app);
        AppSettings restored = new AppSettings(app);
        assertEquals("file:///restored_audio/test.ogg", restored.quietCue(QuietCueType.BEFORE_DND));
        assertEquals(AppSettings.IQAMA_NO_SOUND, restored.quietCue(QuietCueType.END));
        assertFalse(AdhanService.playQuietTransition(app, restored.quietCue(QuietCueType.END), QuietCueType.END));
    }

    @Test public void alertAfterAdhanAndIqamaBeforeAdhanUseSignedTimes() {
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication());
        settings.earlyEnabled = true;
        settings.iqamaEnabled = true;
        settings.earlyMinutes = AppSettings.storedPrayerValue(EARLY_MINUTES, 12);
        settings.iqamaMinutes = AppSettings.storedPrayerValue(IQAMA_MINUTES, -7);
        LocalDate day = LocalDate.of(2026, 12, 10);
        ZonedDateTime adhan = settings.prayerTimes(day).get(FAJR);
        AlertScheduler.Plan plan = AlertScheduler.plan(settings, day, true, true, true);
        Bundle early = eventAt(plan, adhan.plusMinutes(12), day + "/FAJR/early");
        assertFalse(early.containsKey("before"));
        Bundle iqama = eventAt(plan, adhan.minusMinutes(7), day + "/FAJR/iqama");
        assertEquals(FAJR.ordinal(), iqama.getInt("prayer", -1));
        var status = PrayerStatusWindow.forWidget(settings, adhan.plusMinutes(1).toInstant());
        assertNotNull(status);
        assertFalse(status.iqama);
    }

    @Test public void quietBoundaryOffsetsCanShareEitherSideAndRejectReversedRanges() {
        AppSettings settings = new AppSettings(RuntimeEnvironment.getApplication());
        LocalDate friday = LocalDate.of(2026, 12, 11);
        settings.quietFriday = true;
        settings.setFridayQuietOffset(true, 12);
        settings.setFridayQuietOffset(false, 20);
        ZonedDateTime dhuhr = settings.prayerTimes(friday).get(DHUHR);
        AlertScheduler.Plan fridayPlan = AlertScheduler.plan(settings, friday, false, false, false);
        assertFalse(fridayPlan.isQuietAt(epoch(dhuhr.plusMinutes(11))));
        assertTrue(fridayPlan.isQuietAt(epoch(dhuhr.plusMinutes(12))));
        assertFalse(fridayPlan.isQuietAt(epoch(dhuhr.plusMinutes(20))));

        settings.quietTarawih = true;
        settings.tarawihDelayMinutes = -10;
        settings.setTarawihQuietOffset(true, -12);
        settings.setTarawihQuietOffset(false, -2);
        LocalDate firstRamadanNight = LocalDate.of(2027, 2, 7);
        ZonedDateTime isha = settings.prayerTimes(firstRamadanNight).get(ISHA);
        AlertScheduler.Plan tarawihPlan = AlertScheduler.plan(settings, firstRamadanNight, false, false, false);
        assertFalse(tarawihPlan.isQuietAt(epoch(isha.minusMinutes(23))));
        assertTrue(tarawihPlan.isQuietAt(epoch(isha.minusMinutes(22))));
        assertFalse(tarawihPlan.isQuietAt(epoch(isha.minusMinutes(12))));

        settings.setFridayQuietOffset(true, 20);
        settings.setFridayQuietOffset(false, 12);
        AlertScheduler.Plan invalid = AlertScheduler.plan(settings, friday, false, false, false);
        assertFalse(invalid.isQuietAt(epoch(dhuhr.plusMinutes(15))));
    }

    @Test public void signedFieldAnnouncesDirectionRelativeToAdhan() {
        Context context = RuntimeEnvironment.getApplication();
        Ui ui = new Ui(context);
        NumberControl number = new NumberControl(context, ui, "Iqama minutes", -180, 180, 12, null, true);
        number.setRelativeAccessibility(R.string.relative_before_adhan, R.string.relative_at_adhan,
                R.string.relative_after_adhan);

        assertTrue(number.text().startsWith("+"));
        assertEquals(context.getString(R.string.relative_after_adhan, DisplayFormat.digits(12)),
                number.field().getStateDescription());
        number.field().setText("-8");
        assertEquals(context.getString(R.string.relative_before_adhan, DisplayFormat.digits(8)),
                number.field().getStateDescription());
    }

    @Test public void quietDurationPreservesLegacyTimelineAndMovesWithSignedStart() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var stored = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        stored.edit().putBoolean("customPrayerSettings", true).putBoolean("quietFriday", true)
                .putInt("profile_FAJR_QUIET_ENABLED", 1).putInt("profile_FAJR_QUIET_BEFORE", 12)
                .putInt("profile_FAJR_QUIET_AFTER", 25).putInt(AppSettings.FRIDAY_QUIET_START_KEY, 10)
                .putInt(AppSettings.FRIDAY_QUIET_END_KEY, 30)
                .putInt("tarawihQuietBeforeMinutes", -10).putInt("tarawihDurationMinutes", 10).apply();
        AppSettings settings = new AppSettings(context);
        assertEquals(12, settings.quietLeadFor(FAJR));
        assertEquals(37, settings.quietDurationFor(FAJR));
        assertEquals(-10, settings.fridayQuietLead());
        assertEquals(20, settings.fridayQuietDuration());
        assertEquals(0, settings.tarawihQuietDuration());

        LocalDate friday = LocalDate.of(2026, 12, 11);
        ZonedDateTime fajr = settings.prayerTimes(friday).get(FAJR);
        AlertScheduler.Plan legacy = AlertScheduler.plan(settings, friday, false, false, false);
        assertFalse(legacy.isQuietAt(epoch(fajr.minusMinutes(13))));
        assertTrue(legacy.isQuietAt(epoch(fajr.minusMinutes(12))));
        assertFalse(legacy.isQuietAt(epoch(fajr.plusMinutes(25))));

        settings.setQuietLead(FAJR, -5);
        settings.setFridayQuietLead(7);
        settings.setTarawihQuietLead(15);
        settings.setTarawihQuietDuration(40);
        settings.save();
        BackupData backup = BackupData.decode(BackupData.capture(context).encode());
        stored.edit().clear().apply();
        backup.restore(context);
        AppSettings restored = new AppSettings(context);
        assertEquals(-5, restored.quietLeadFor(FAJR));
        assertEquals(37, restored.quietDurationFor(FAJR));
        assertEquals(7, restored.fridayQuietLead());
        assertEquals(20, restored.fridayQuietDuration());
        assertEquals(15, restored.tarawihQuietLead());
        assertEquals(40, restored.tarawihQuietDuration());
        AlertScheduler.Plan moved = AlertScheduler.plan(restored, friday, false, false, false);
        assertFalse(moved.isQuietAt(epoch(fajr.plusMinutes(4))));
        assertTrue(moved.isQuietAt(epoch(fajr.plusMinutes(5))));
        assertTrue(moved.isQuietAt(epoch(fajr.plusMinutes(41))));
        assertFalse(moved.isQuietAt(epoch(fajr.plusMinutes(42))));
    }

    @Test public void fadeControlsRetainLegacyNonzeroDurationWhenDisabledAndRestore() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var stored = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        stored.edit().putInt("fadeSeconds", 0).putBoolean("customPrayerSettings", true)
                .putInt("profile_FAJR_FADE", 17).apply();
        AppSettings settings = new AppSettings(context);
        assertEquals(17, settings.fadeFor(FAJR));
        assertFalse(settings.fadeEnabledFor(ASR));
        settings.setFadeEnabled(FAJR, false);
        settings.setFadeDuration(ASR, 21);
        settings.save();
        BackupData backup = BackupData.decode(BackupData.capture(context).encode());
        stored.edit().clear().apply();
        backup.restore(context);
        AppSettings restored = new AppSettings(context);
        assertEquals(0, restored.fadeFor(FAJR));
        assertEquals(17, restored.fadeDurationFor(FAJR));
        assertFalse(restored.fadeEnabledFor(ASR));
        restored.setFadeEnabled(FAJR, true);
        restored.setFadeEnabled(ASR, true);
        assertEquals(17, restored.fadeFor(FAJR));
        assertEquals(21, restored.fadeFor(ASR));
    }

    @Test public void fadeDurationClampsOldAndNewValuesWithZeroReservedForDisabledPlayback() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putBoolean("customPrayerSettings", true).putInt("profile_FAJR_FADE", 2).apply();
        AppSettings settings = new AppSettings(context);
        assertEquals(3, settings.fadeFor(FAJR));
        settings.setFadeDuration(FAJR, 99);
        assertEquals(60, settings.fadeFor(FAJR));
        settings.setFadeEnabled(FAJR, false);
        assertEquals(0, settings.fadeFor(FAJR));
        assertEquals(60, settings.fadeDurationFor(FAJR));
        settings.setFadeDuration(FAJR, 1);
        settings.setFadeEnabled(FAJR, true);
        assertEquals(3, settings.fadeFor(FAJR));
    }

    @Test public void earlySoundUsesPrayerProfileAndBackupRemapsOnlyRecordings() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.otherNotifications = true;
        settings.earlyEnabled = true;
        settings.selectEarlySound(FAJR, AppSettings.EARLY_NO_SOUND);
        settings.earlyStopMoves = 8;
        settings.stopMoves = 3;
        settings.adhanStopMoves = 6;
        settings.popupReminders = false;
        String recording = "content://example/short-recording";
        settings.voices.put(recording, "Early voice");
        settings.selectEarlySound(ASR, recording);
        settings.selectEarlySound(DHUHR, "builtin:CANARY");
        settings.selectIqamaSound(DHUHR, "builtin:DOUBLE_CLICK_ALT");
        settings.selectAdhanSound(DHUHR, AppSettings.Tone.ADHAN, "builtin:BIRDS_WATER");
        settings.save();
        BackupData backup = BackupData.decode(BackupData.capture(context).encode());
        backup.remapAudio(path -> {
            assertEquals(recording, path);
            return "file:///backup_audio/early.ogg";
        });
        backup.restore(context);
        AppSettings restored = new AppSettings(context);
        assertEquals(AppSettings.EARLY_NO_SOUND, restored.earlySoundFor(FAJR));
        assertEquals("file:///backup_audio/early.ogg", restored.earlySoundFor(ASR));
        assertEquals("builtin:CANARY", restored.earlySoundFor(DHUHR));
        assertEquals("builtin:DOUBLE_CLICK_ALT", restored.iqamaSoundFor(DHUHR));
        assertEquals("builtin:BIRDS_WATER", restored.adhanUriFor(DHUHR));
        assertEquals(ReminderAudio.uri(context, AppSettings.ReminderSound.CANARY, "").toString(),
                CueSounds.playbackPath(context, restored.earlySoundFor(DHUHR)));
        assertEquals(ReminderAudio.uri(context, AppSettings.ReminderSound.DOUBLE_CLICK_ALT, "").toString(),
                CueSounds.playbackPath(context, restored.iqamaSoundFor(DHUHR)));

        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        LocalDate date = LocalDate.of(2026, 12, 11);
        ZonedDateTime early = restored.prayerTimes(date).get(FAJR).plusMinutes(restored.earlyOffsetFor(FAJR));
        long time = epoch(early);
        deliverAt(context, time);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        var notice = Arrays.stream(notifications.getActiveNotifications())
                .filter(item -> (date + "/FAJR/early").equals(item.getTag())).findFirst().orElseThrow();
        assertEquals(AlertScheduler.QUIET_CHANNEL, notice.getNotification().getChannelId());

        ZonedDateTime asrEarly = restored.prayerTimes(date).get(ASR).plusMinutes(restored.earlyOffsetFor(ASR));
        deliverAt(context, epoch(asrEarly));
        var playback = Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
        assertNotNull(playback);
        assertEquals(date + "/ASR/early", playback.getStringExtra("key"));
        assertEquals("file:///backup_audio/early.ogg", playback.getStringExtra("customSound"));
        assertTrue(playback.getBooleanExtra("earlyClip", false));
        Bundle data = playback.getBundleExtra(TimedAlerts.SERVICE_DATA);
        assertNotNull(data);
        assertTrue(data.getBoolean("useScreen"));
        assertEquals("early", data.getString("alertKind"));
        assertEquals(ASR.ordinal(), data.getInt("prayer"));
        assertEquals(8, data.getInt("stopMoves"));
        var service = Robolectric.buildService(AdhanService.class, playback).create().startCommand(0, 1);
        try {
            var audio = context.getSystemService(android.media.AudioManager.class);
            var attributes = Shadows.shadowOf(audio).getLastAudioFocusRequest().audioFocusRequest.getAudioAttributes();
            assertEquals(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT, attributes.getUsage());
            assertEquals(0, attributes.getFlags());
        } finally {
            service.destroy();
        }
    }

    private static void deliverAt(Context context, long time) {
        AlertScheduler.reschedule(context, false, time - 10_000L);
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        var pending = Shadows.shadowOf(alarms).getScheduledAlarms().stream()
                .filter(alarm -> alarm.triggerAtTime == time).findFirst().orElseThrow();
        AlertScheduler.deliver(context, Shadows.shadowOf(pending.operation).getSavedIntent(), time);
    }

    @Test public void scheduledAdhanResolvesABundledSelectionThroughTheLibrary() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.selectAdhanSound(FAJR, AppSettings.Tone.ADHAN, "builtin:CANARY");
        settings.setAdhanBehaviorForAll(AppSettings.PrayerOption.POPUP, true);
        settings.adhanStopMoves = 9;
        settings.otherNotifications = true;
        settings.save();
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        LocalDate date = LocalDate.of(2026, 12, 11);
        deliverAt(context, epoch(settings.prayerTimes(date).get(FAJR)));
        var playback = Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
        assertNotNull(playback);
        assertEquals(date + "/FAJR/adhan", playback.getStringExtra("key"));
        android.app.PendingIntent screen = playback.getParcelableExtra("screen");
        assertNotNull(screen);
        var display = Shadows.shadowOf(screen).getSavedIntent();
        assertEquals("adhan", display.getStringExtra("alertKind"));
        assertEquals(FAJR.ordinal(), display.getIntExtra("prayer", -1));
        assertEquals(9, display.getIntExtra("stopMoves", -1));
        assertEquals(ReminderAudio.uri(context, AppSettings.ReminderSound.CANARY, "").toString(),
                playback.getStringExtra("customSound"));
        Robolectric.buildService(AdhanService.class, playback).create().startCommand(0, 1).destroy();
    }

    private static Bundle eventAt(AlertScheduler.Plan plan, ZonedDateTime at, String key) {
        var events = plan.timeline.get(epoch(at));
        assertNotNull("No events at " + at, events);
        return events.stream().filter(event -> key.equals(event.getString("key"))).findFirst().orElseThrow();
    }

    private static long epoch(ZonedDateTime value) {
        return value.toInstant().toEpochMilli();
    }
}
