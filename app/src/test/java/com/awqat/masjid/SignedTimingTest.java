package com.awqat.masjid;

import static com.awqat.masjid.AppSettings.PrayerOption.EARLY_MINUTES;
import static com.awqat.masjid.AppSettings.PrayerOption.IQAMA_MINUTES;
import static com.awqat.masjid.AppSettings.PrayerOption.QUIET_AFTER;
import static com.awqat.masjid.AppSettings.PrayerOption.QUIET_BEFORE;
import static com.awqat.masjid.PrayerEngine.Prayer.DHUHR;
import static com.awqat.masjid.PrayerEngine.Prayer.FAJR;
import static com.awqat.masjid.PrayerEngine.Prayer.ISHA;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.ZonedDateTime;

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

    @Test public void compactTrackUsesWidthAndAnnouncesSignRelativeToAdhan() {
        Context context = RuntimeEnvironment.getApplication();
        Ui ui = new Ui(context);
        NumberControl number = new NumberControl(context, ui, "Iqama minutes", -180, 180, 12, null, true);
        number.useCompactTrack();
        number.setRelativeAccessibility(R.string.relative_before_adhan, R.string.relative_at_adhan,
                R.string.relative_after_adhan);

        SeekBar slider = (SeekBar) ((LinearLayout) number.getChildAt(0)).getChildAt(1);
        measure(number, ui.dp(165));
        assertEquals(View.GONE, slider.getVisibility());
        assertTrue(number.text().startsWith("+"));
        assertEquals(context.getString(R.string.relative_after_adhan, DisplayFormat.digits(12)),
                number.field().getStateDescription());

        measure(number, ui.dp(235));
        assertEquals(View.VISIBLE, slider.getVisibility());
        assertEquals(ui.dp(4), slider.getPaddingLeft());
        assertEquals(ui.dp(4), slider.getPaddingRight());
        number.field().setText("-8");
        assertEquals(context.getString(R.string.relative_before_adhan, DisplayFormat.digits(8)),
                number.field().getStateDescription());
    }

    private static void measure(View view, int width) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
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
