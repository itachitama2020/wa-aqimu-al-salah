package com.awqat.masjid;

import static com.awqat.masjid.AppSettings.PrayerOption.ADHAN_ENABLED;
import static com.awqat.masjid.AppSettings.PrayerOption.ALERTS_ENABLED;
import static com.awqat.masjid.AppSettings.PrayerOption.EARLY_MINUTES;
import static com.awqat.masjid.AppSettings.PrayerOption.IQAMA_ENABLED;
import static com.awqat.masjid.AppSettings.PrayerOption.QUIET_AFTER;
import static com.awqat.masjid.AppSettings.PrayerOption.VOLUME;
import static com.awqat.masjid.PrayerEngine.Prayer.ASR;
import static com.awqat.masjid.PrayerEngine.Prayer.DHUHR;
import static com.awqat.masjid.PrayerEngine.Prayer.FAJR;
import static com.awqat.masjid.PrayerEngine.Prayer.ISHA;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.app.Activity;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.function.Predicate;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ")
public class PrayerSettingsTest {
    @Test public void earlyCueAndAdhanFadeKeepControlsInPlaceWhenToggled() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            View root = content(activity);
            NumberControl early = prayerNumber(root, activity.getString(R.string.compact_early_time));
            NumberControl seconds = prayerNumber(root, activity.getString(R.string.compact_fade_time));
            assertFalse(early.field().isEnabled());
            assertFalse(seconds.field().isEnabled());
            assertNull(findText(root, "التنبيه المبكر والإقامة"));

            ((Switch) findDescribedAction(root, "التنبيه المبكر")).setChecked(true);
            assertSame(root, content(activity));
            assertSame(early, prayerNumber(root, activity.getString(R.string.compact_early_time)));
            assertTrue(early.field().isEnabled());
            assertEquals(15, early.lastValidValue());
            early.field().requestFocus();
            early.field().setText("−١");
            early.field().clearFocus();
            tapText(early, "+");
            assertEquals(0, activity.settings.earlyOffsetFor(FAJR));
            assertTrue(activity.settings.earlyEnabledFor(FAJR));
            tapText(early, "+");
            assertEquals(-1, activity.settings.earlyOffsetFor(FAJR));
            assertEquals(activity.getString(R.string.relative_before_adhan, DisplayFormat.digits(1)),
                    early.field().getStateDescription());
            tapText(early, "−");
            assertEquals(0, activity.settings.earlyOffsetFor(FAJR));
            early.field().requestFocus();
            early.field().setText("−٥");
            early.field().clearFocus();
            assertEquals(5, activity.settings.earlyOffsetFor(FAJR));
            assertEquals(activity.getString(R.string.relative_after_adhan, DisplayFormat.digits(5)),
                    early.field().getStateDescription());

            View adhan = findDescribedAction(root, "صوت الأذان ·");
            Switch fade = (Switch) findDescribedAction(root, activity.getString(R.string.compact_fade));
            assertSame(adhan.getParent().getParent(), fade.getParent().getParent());
            fade.setChecked(true);
            assertTrue(seconds.field().isEnabled());
            assertNull(findView(root, SeekBar.class::isInstance));
            seconds.field().requestFocus();
            seconds.field().setText("٧");
            seconds.field().clearFocus();
            fade.setChecked(false);
            assertFalse(seconds.field().isEnabled());
            assertEquals(0, activity.settings.fadeFor(FAJR));
            fade.setChecked(true);
            assertEquals(7, activity.settings.fadeFor(FAJR));
        }
    }

    @Test public void legacyNegativeIqamaIsPreservedUntilEditedAndCannotBeEnteredAgain() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.profile(FAJR).overrides.put(IQAMA_ENABLED, 1);
        settings.profile(FAJR).overrides.put(AppSettings.PrayerOption.IQAMA_MINUTES,
                AppSettings.storedPrayerValue(AppSettings.PrayerOption.IQAMA_MINUTES, -5));
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            String minutes = activity.getString(R.string.iqama_setting_minutes);
            NumberControl iqama = prayerNumber(content(activity), minutes);
            assertEquals(Integer.valueOf(-5), iqama.value());
            assertFalse(findText(iqama, "−").isEnabled());
            ((Switch) findDescribedAction(content(activity), "التنبيه المبكر")).setChecked(true);
            assertEquals(-5, new AppSettings(context).iqamaMinutesFor(FAJR));

            iqama = prayerNumber(content(activity), minutes);
            iqama.field().setText("");
            controller.recreate();
            activity = controller.get();
            iqama = prayerNumber(content(activity), minutes);
            assertEquals("", iqama.text());
            tapText(iqama, "+");
            assertEquals(Integer.valueOf(0), iqama.value());
            assertFalse(findText(iqama, "−").isEnabled());
            assertEquals(0, new AppSettings(context).iqamaMinutesFor(FAJR));
        }
    }

    @Test public void alertDisplayAndStopCountsAreIndependentAndSurviveRotation() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings previous = new AppSettings(context);
        previous.otherNotifications = true;
        previous.profile(FAJR).overrides.put(AppSettings.PrayerOption.POPUP, 1);
        previous.profile(ASR).overrides.put(AppSettings.PrayerOption.POPUP, 0);
        previous.adhanStopMoves = 1;
        previous.earlyStopMoves = 3;
        previous.stopMoves = 2;
        previous.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "الإشعارات");
            String moves = " · " + activity.getString(R.string.stop_moves);
            assertFalse(activity.settings.popupFor(ASR));
            assertTrue(byDescription(activity, "الأذان · شاشة كاملة").performClick());
            tapText(prayerNumber(content(activity), "الأذان" + moves), "+");
            assertNull(findText(content(activity), "التنبيه المبكر"));
            assertTrue(byDescription(activity, "التذكيرات · صوت بالخلفية").performClick());
            assertPrayerNumberDisabled(activity, "التذكيرات" + moves);

            controller.recreate();
            activity = controller.get();
            assertTrue(byDescription(activity, "التذكيرات · صوت بالخلفية").isSelected());
            assertPrayerNumberDisabled(activity, "التذكيرات" + moves);
            tapText(activity, activity.getString(R.string.settings_save));
            activity.onBackPressed();
            tapText(activity, "إعدادات الصلوات");
            NumberControl early = prayerNumber(content(activity), "التنبيه المبكر" + moves);
            early.field().setText("٩٩");
            assertEquals(10, early.lastValidValue());
            controller.recreate();
            activity = controller.get();
            assertEquals(10, prayerNumber(content(activity), "التنبيه المبكر" + moves).lastValidValue());
            tapText(activity, activity.getString(R.string.settings_save));
            AppSettings saved = new AppSettings(context);
            assertTrue(saved.popupFor(ASR));
            assertTrue(saved.popupEarly);
            assertFalse(saved.popupReminders);
            assertEquals(2, saved.adhanStopMoves);
            assertEquals(10, saved.earlyStopMoves);
            assertEquals(2, saved.stopMoves);
        }
    }

    @Test public void adhanBackgroundAudioKeepsOtherModesAndOnlyOpensOverlaySettingsOnRequest() {
        var settings = new AppSettings(RuntimeEnvironment.getApplication());
        settings.otherNotifications = true;
        settings.setAdhanBehaviorForAll(AppSettings.PrayerOption.POPUP, true);
        settings.save();
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "الإشعارات");
            String count = "الأذان · " + activity.getString(R.string.stop_moves);
            View background = byDescription(activity, "الأذان · صوت بالخلفية");
            assertTrue(background.performClick());
            assertPrayerNumberDisabled(activity, count);
            assertTrue(activity.settings.popupEarly);
            assertTrue(byDescription(activity, "التذكيرات · شاشة كاملة").isSelected());
            assertTrue(byDescription(activity, "الأذان · شاشة كاملة").performClick());
            NumberControl swipes = prayerNumber(content(activity), count);
            tapText(swipes, "+");
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            View permission = byDescription(activity, "الظهور فوق التطبيقات. غير مسموح");
            assertTrue(permission.performClick());
            Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, opened.getAction());
            assertEquals("package:" + activity.getPackageName(), opened.getDataString());
            controller.pause();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
            controller.resume();
            assertSame(permission, byDescription(activity, "الظهور فوق التطبيقات. مسموح"));
            assertSame(swipes, prayerNumber(content(activity), count));
            assertEquals(2, swipes.lastValidValue());
            assertTrue(background.performClick());
            tapText(activity, activity.getString(R.string.settings_save));
            var saved = new AppSettings(activity);
            assertFalse(saved.popupFor(FAJR));
            assertFalse(saved.popupFor(ASR));
            assertEquals(2, saved.adhanStopMoves);
            assertTrue(saved.popupEarly);
            assertTrue(saved.popupReminders);
        } finally {
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
    }

    @Test public void prayerLockProtectsAdhanAndEarlyDisplayWithoutLockingReminders() {
        AppSettings previous = new AppSettings(RuntimeEnvironment.getApplication());
        previous.savePrayersLocked(true);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "الإشعارات");
            String moves = " · " + activity.getString(R.string.stop_moves);
            View reminders = byDescription(activity, "التذكيرات · صوت بالخلفية");
            assertFalse(reminders.isEnabled());
            Switch other = (Switch) findText(content(activity), activity.getString(R.string.settings_other_notifications));
            assertTrue(other.isEnabled());
            other.performClick();
            assertTrue(other.isChecked());
            assertTrue(reminders.isEnabled());
            assertFalse(byDescription(activity, "الأذان · شاشة كاملة").isEnabled());
            assertPrayerNumberDisabled(activity, "الأذان" + moves);
            assertTrue(prayerNumber(content(activity), "التذكيرات" + moves).field().isEnabled());
            assertTrue(reminders.performClick());
            assertFalse(activity.settings.popupReminders);
            tapText(activity, activity.getString(R.string.settings_save));
            activity.onBackPressed();
            tapText(activity, "إعدادات الصلوات");
            assertFalse(byDescription(activity, "التنبيه المبكر · شاشة كاملة").isEnabled());
            assertPrayerNumberDisabled(activity, "التنبيه المبكر" + moves);
        }
    }

    @Test public void sharedAdhanOptionsRetainMixedProfilesUntilExplicitlyApplied() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings previous = new AppSettings(context);
        previous.popupAdhan = false;
        previous.flipToSilence = true;
        previous.profile(FAJR).overrides.put(AppSettings.PrayerOption.POPUP, 1);
        previous.profile(ASR).overrides.put(AppSettings.PrayerOption.FLIP, 0);
        previous.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "إعدادات الصلوات");
            assertTrue(activity.settings.popupFor(FAJR));
            assertFalse(activity.settings.popupFor(ASR));
            String popupTitle = "شاشة الأذان عند قفل الهاتف";
            assertNull(findText(content(activity), popupTitle));
            activity.onBackPressed();
            tapText(activity, "الإشعارات");
            assertTrue(byDescription(activity, "الأذان · شاشة كاملة").performClick());
            tapText(activity, activity.getString(R.string.settings_save));
            AppSettings saved = new AppSettings(context);
            assertTrue(saved.popupFor(FAJR));
            assertTrue(saved.popupFor(ASR));
            assertTrue(saved.flipFor(FAJR));
            assertFalse(saved.flipFor(ASR));

            activity.openTab(0);
            tapText(activity, "الفجر");
            assertNull(findText(content(activity), popupTitle));
            assertNull(findText(content(activity), activity.getString(R.string.prayer_flip_closes_adhan)));
            View master = findDescribedAction(content(activity), "تنبيهات هذه الصلاة");
            View name = findText(content(activity), "الفجر");
            assertNotNull(master);
            assertSame(name.getParent(), master.getParent());
            assertEquals("", ((Switch) master).getText().toString());
        }
    }

    @Test public void adhanPickerUsesLibraryEvenBeforeAdhanIsEnabled() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings older = new AppSettings(context);
        older.selectAdhanSound(FAJR, AppSettings.Tone.OFF, "");
        older.profile(FAJR).overrides.put(ADHAN_ENABLED, 1);
        older.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            Switch adhan = (Switch) findDescribedAction(content(activity), "الأذان عند دخول الوقت");
            assertFalse(adhan.isChecked());
            View selection = findDescribedAction(content(activity), "صوت الأذان ·");
            assertTrue(selection.isEnabled());
            assertTrue(selection.performClick());
            ListView choices = ShadowAlertDialog.getLatestAlertDialog().getListView();
            selectChoice(choices, activity.getString(R.string.preset_sound_canary));
            assertFalse(adhan.isChecked());
            AppSettings saved = new AppSettings(context);
            assertEquals("builtin:CANARY", saved.adhanUriFor(FAJR));
            assertEquals("", saved.adhanUriFor(ASR));
            assertEquals(AppSettings.Tone.OFF, saved.toneFor(FAJR));
        }
    }

    @Test
    @Config(qualifiers = "ar-rIQ-w320dp-h720dp-mdpi")
    public void enlargedCueControlsFitWithoutHorizontalScrolling() {
        RuntimeEnvironment.setFontScale(1.5f);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            View root = content(activity);
            layoutAt(root, 320, 720);
            NumberControl early = prayerNumber(root, activity.getString(R.string.compact_early_time));
            NumberControl iqama = prayerNumber(root, activity.getString(R.string.iqama_setting_minutes));
            assertNull(findView(root, SeekBar.class::isInstance));
            assertNull(findView(root, android.widget.HorizontalScrollView.class::isInstance));
            assertTrue(early.field().getWidth() >= 48);
            assertTrue(iqama.field().getWidth() >= 48);
            assertTrue(iqama.field().getWidth() < iqama.getWidth());
        }
    }

    @Test
    @Config(qualifiers = "ar-rIQ-w360dp-h680dp-mdpi")
    public void cueTitlesOpenFullLibraryAndFirstEditKeepsViewportStable() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings before = new AppSettings(context);
        String personal = "content://example/direct-cue";
        before.voices.put(personal, "الصوت الشخصي");
        before.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            View root = content(activity);
            var scroll = (ScrollView) findView(root, ScrollView.class::isInstance);
            layoutAt(root, 360, 680);
            scroll.scrollTo(0, scroll.getChildAt(0).getHeight() - scroll.getHeight() - 36);
            int initialScroll = scroll.getScrollY();
            assertTrue(initialScroll > 0);
            String iqama = activity.getString(R.string.iqama_setting_title);
            Switch toggle = (Switch) findDescribedAction(root, iqama);
            View row = (View) toggle.getParent();
            android.graphics.Rect beforeBounds = bounds(row);
            int viewportHeight = scroll.getHeight();
            NumberControl offset = prayerNumber(root, activity.getString(R.string.iqama_setting_minutes));
            assertFalse(offset.field().isEnabled());

            tapText(activity, iqama);
            assertChoices(activity, "الصوت الشخصي");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "الصوت الشخصي");
            layoutAt(root, 360, 680);
            assertSame(root, content(activity));
            assertEquals(viewportHeight, scroll.getHeight());
            assertEquals(initialScroll, scroll.getScrollY());
            assertEquals(beforeBounds, bounds(row));
            assertFalse(activity.settings.iqamaEnabledFor(FAJR));

            toggle.setChecked(true);
            assertTrue(offset.field().isEnabled());
            layoutAt(root, 360, 680);
            assertEquals("Cue toggle keeps vertical scroll", initialScroll, scroll.getScrollY());
            assertEquals(beforeBounds, bounds(row));
            tapText(activity, "التنبيه المبكر");
            assertChoices(activity, "الصوت الشخصي");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.preset_sound_canary));
            layoutAt(root, 360, 680);
            assertEquals("Early sound keeps vertical scroll", initialScroll, scroll.getScrollY());
            assertEquals(beforeBounds, bounds(row));

            offset.field().requestFocus();
            offset.field().setText("٥");
            offset.field().clearFocus();
            AppSettings saved = new AppSettings(context);
            assertTrue(saved.iqamaEnabledFor(FAJR));
            assertFalse(saved.iqamaEnabledFor(ASR));
            assertEquals(5, saved.iqamaMinutesFor(FAJR));
            assertEquals(personal, saved.iqamaSoundFor(FAJR));
            assertEquals("builtin:CANARY", saved.earlySoundFor(FAJR));
        }
    }

    private static void layoutAt(View root, int width, int height) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private static android.graphics.Rect bounds(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return new android.graphics.Rect(location[0], location[1],
                location[0] + view.getWidth(), location[1] + view.getHeight());
    }

    private static void assertChoices(MainActivity activity, String personal) {
        ListView choices = ShadowAlertDialog.getLatestAlertDialog().getListView();
        var expected = new java.util.HashSet<String>();
        CueSounds.BUILT_IN.forEach((key, sound) -> {
            if (CueSounds.offered(key)) expected.add(activity.getString(sound.label()));
        });
        expected.add(personal);
        assertEquals(expected.size(), choices.getCount());
        for (int index = 0; index < choices.getCount(); index++) {
            assertTrue(expected.remove(choices.getItemAtPosition(index).toString()));
        }
        assertTrue(expected.isEmpty());
    }

    @Test public void removingTheOldSharedScreenPreservesPreviouslyEffectiveValues() {
        Context context = RuntimeEnvironment.getApplication();
        var old = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        old.edit().putBoolean("customPrayerSettings", false).putInt("audioVolume", 62)
                .putInt("profile_FAJR_VOLUME", 17).putInt("allPrayerOffset", 18)
                .putInt("offset_FAJR", -5).apply();
        AppSettings settings = new AppSettings(context);
        assertEquals(62, settings.volumeFor(FAJR));
        assertEquals(62, settings.volumeFor(ASR));
        assertEquals(13, settings.prayerOffset(FAJR));
        settings.save();
        settings.reload();
        assertEquals(62, settings.volumeFor(FAJR));
        settings.profile(FAJR).overrides.put(VOLUME, 43);
        settings.save();
        assertEquals(43, new AppSettings(context).volumeFor(FAJR));
        assertEquals(62, new AppSettings(context).volumeFor(ASR));
    }
    @Test public void prayerAlertMasterKeepsChildChoicesAndCanInheritGlobalState() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        assertTrue(settings.prayerAlertsEnabledFor(FAJR));
        settings.profile(FAJR).overrides.put(ALERTS_ENABLED, 0);
        assertFalse(settings.prayerAlertsEnabledFor(FAJR));
        assertEquals(AppSettings.Tone.OFF, settings.toneFor(FAJR));
        settings.save();

        AppSettings restored = new AppSettings(context);
        assertFalse(restored.prayerAlertsEnabledFor(FAJR));
        assertTrue(restored.prayerAlertsEnabledFor(ASR));
        assertEquals(Integer.valueOf(0), restored.prayerOverride(FAJR, ALERTS_ENABLED));
        restored.profile(FAJR).overrides.remove(ALERTS_ENABLED);
        assertTrue(restored.prayerAlertsEnabledFor(FAJR));
    }

    @Test public void independentSettingsKeepTheLegacyValuesAsStartingPoints() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.profile(FAJR).overrides.put(EARLY_MINUTES, 25);
        settings.profile(FAJR).overrides.put(QUIET_AFTER, 40);
        settings.profile(FAJR).overrides.put(ADHAN_ENABLED, 1);
        settings.profile(FAJR).tone = AppSettings.Tone.TAKBIR;
        settings.profile(FAJR).recording = "";
        settings.adhanUri = "content://example/general";
        settings.adhanEnabled = false;

        assertEquals(25, settings.earlyMinutesFor(FAJR));
        assertEquals(AppSettings.Tone.TAKBIR, settings.toneFor(FAJR));

        settings.earlyMinutes = 20;
        settings.quietAfterMinutes = 35;
        settings.save();

        AppSettings restored = new AppSettings(context);
        assertEquals(25, restored.earlyMinutesFor(FAJR));
        assertEquals(20, restored.earlyMinutesFor(ASR));
        assertEquals(40, restored.optionFor(FAJR, QUIET_AFTER));
        assertEquals(35, restored.optionFor(ASR, QUIET_AFTER));
        assertEquals(AppSettings.Tone.TAKBIR, restored.toneFor(FAJR));
        assertEquals(AppSettings.Tone.OFF, restored.toneFor(ASR));
        assertEquals("", restored.adhanUriFor(FAJR));
        assertEquals("content://example/general", restored.adhanUriFor(ASR));

        restored.profile(FAJR).overrides.remove(EARLY_MINUTES);
        restored.earlyMinutes = 30;
        assertEquals(30, restored.earlyMinutesFor(FAJR));
        assertEquals(30, restored.earlyMinutesFor(ASR));
    }

    @Test public void upgradesKeepExistingPrayerChoices() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putInt("early_FAJR", 25).putInt("iqama_ASR", -2).putInt("volume_ISHA", 60)
                .putString("tone_FAJR", "TAKBIR").putBoolean("quietIsha", true).apply();

        AppSettings settings = new AppSettings(context);
        assertEquals(25, settings.earlyMinutesFor(FAJR));
        assertFalse(settings.iqamaScheduledForDisplay(ASR));
        assertEquals(0, settings.optionFor(ASR, IQAMA_ENABLED));
        assertTrue(settings.quietFor(ISHA));
        assertEquals(60, settings.optionFor(ISHA, VOLUME));
        assertEquals(AppSettings.Tone.TAKBIR, settings.toneFor(FAJR));
        settings.save();
        assertTrue(new AppSettings(context).quietFor(ISHA));
    }

    @Test public void generalTimeShiftCombinesWithLocalShiftAndFridayCanFollowOrOverride() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        LocalDate friday = LocalDate.of(2026, 12, 4);
        var original = settings.prayerTimes(friday);
        settings.allPrayerOffset = 8;
        settings.prayerOffsets[FAJR.ordinal()] = -3;
        settings.quietBeforeMinutes = 10;
        settings.fridayQuietAfterMinutes = 45;
        settings.save();

        AppSettings restored = new AppSettings(context);
        assertEquals(original.get(FAJR).plusMinutes(5), restored.prayerTimes(friday).get(FAJR));
        assertEquals(original.get(ASR).plusMinutes(8), restored.prayerTimes(friday).get(ASR));
        assertEquals(10, restored.fridayQuietBefore());
        assertEquals(45, restored.fridayQuietAfter());
        restored.quietBeforeMinutes = 20;
        restored.quietAfterMinutes = 60;
        assertEquals(20, restored.fridayQuietBefore());
        assertEquals(45, restored.fridayQuietAfter());
    }

    @Test public void numericDraftSurvivesActivityRecreation() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.setPrayerQuietMode(FAJR, AppSettings.MuteMode.SILENT);
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            NumberControl editor = prayerNumber(content(activity), "مدة الصامت");
            assertNotNull(editor);
            EditText input = editor.field();
            assertNotNull(input);
            input.setText("٢٧");
            assertEquals(27, editor.lastValidValue());
            tapText(editor, "+");
            assertEquals("٢٨", input.getText().toString());
            assertEquals(28, editor.lastValidValue());
            tapText(editor, "−");
            assertEquals("٢٧", input.getText().toString());
            controller.recreate();

            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            NumberControl restored = prayerNumber(content(controller.get()), "مدة الصامت");
            EditText draft = restored == null ? null : restored.field();
            assertNotNull(draft);
            assertEquals("٢٧", draft.getText().toString());
            assertNoVisibleSave(controller.get());
            assertEquals(27, new AppSettings(controller.get()).quietDurationFor(FAJR));
        }
    }

    @Test public void directPrayerNumberDoesNotPersistAnInvalidIntermediateValue() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.quietAfterMinutes = 15;
        settings.setPrayerQuietMode(FAJR, AppSettings.MuteMode.SILENT);
        settings.save();

        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            NumberControl control = prayerNumber(content(activity), "مدة الصامت");
            assertNotNull(control);
            control.field().requestFocus();
            control.field().setText("١٤");
            control.field().setText("١٤٠٠");
            assertEquals(Integer.valueOf(AppSettings.MAX_QUIET_DURATION), control.value());
            activity.settings.quietTarawih = true;
            activity.settings.save();
            assertEquals(15, new AppSettings(activity).quietDurationFor(FAJR));

            control = prayerNumber(content(activity), "مدة الصامت");
            assertNotNull(control);
            control.field().requestFocus();
            control.field().setText("٢٠");
            control.field().clearFocus();
            assertEquals(20, new AppSettings(activity).quietDurationFor(FAJR));
        }
    }

    @Test
    @Config(qualifiers = "ar-rIQ-w360dp-h800dp-mdpi")
    public void todayOpensAnEditablePrayerAndSavesItsAdhanTimeOnlyOnRequest() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.prayerOffsets[ASR.ordinal()] = AppSettings.MAX_PRAYER_OFFSET - 2;
        settings.prayerOffsets[FAJR.ordinal()] = -AppSettings.MAX_PRAYER_OFFSET + 1;
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            var originalAdhan = activity.settings.prayerTimes(activity.today()).get(ASR);
            tapText(activity, "العصر");
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            assertNull(findText(content(activity), "صلوات اليوم"));
            assertNoVisibleSave(activity);
            assertNotNull(findDescribedAction(content(activity), "صوت الأذان ·"));
            assertTrue(prayerNumber(content(activity), "مستوى صوت الأذان").field().isEnabled());
            assertFalse(prayerNumber(content(activity), activity.getString(R.string.iqama_setting_minutes)).field().isEnabled());
            View quiet = findView(content(activity), view -> view.getContentDescription() != null
                    && view.getContentDescription().toString().startsWith("الصامت التلقائي · "));
            assertNotNull(quiet);
            assertTrue(quiet.isEnabled());
            assertNotNull(prayerNumber(content(activity), "بدء الصامت"));
            assertNotNull(prayerNumber(content(activity), "مدة الصامت"));
            assertEquals(activity.time(originalAdhan), centeredAdhanTime(activity));
            View screen = content(activity);
            layoutAt(screen, 360, 800);
            View caption = findText(screen, "الأذان");
            View clock = screen.findViewById(caption.getLabelFor());
            View adjustment = prayerNumber(screen, "تقديم أو تأخير الموعد");
            assertSame(caption.getParent(), adjustment.getParent());
            assertEquals(bounds(caption).centerY(), bounds(clock).centerY(), 1);
            assertEquals(bounds(caption).centerY(), bounds(adjustment).centerY(), 1);
            assertTrue(bounds(adjustment).right <= bounds(clock).left);
            assertTrue(bounds(clock).right <= bounds(caption).left);
            assertNull(findText(screen, "ضبط الموعد"));
            assertNull(findText(screen, "موعد الأذان"));

            View plus = findAction(content(activity), "+");
            View minus = findAction(content(activity), "−");
            assertNotNull(plus);
            assertNotNull(minus);
            assertTrue(plus.performClick());
            assertSame(plus, findAction(content(activity), "+"));
            assertInlineSave(activity);
            assertEquals(activity.time(originalAdhan.plusMinutes(1)), centeredAdhanTime(activity));
            assertTrue(plus.performClick());
            assertFalse(plus.isEnabled());
            assertTrue(minus.isEnabled());
            assertEquals(AppSettings.MAX_PRAYER_OFFSET - 2, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
            assertEquals(-AppSettings.MAX_PRAYER_OFFSET + 1, new AppSettings(activity).prayerOffsets[FAJR.ordinal()]);

            controller.recreate();
            activity = controller.get();
            assertNotNull(findDescribedAction(content(activity), "صوت الأذان ·"));
            assertTrue(prayerNumber(content(activity), "مستوى صوت الأذان").field().isEnabled());
            assertFalse(findText(content(activity), "+").isEnabled());
            assertEquals(Integer.valueOf(AppSettings.MAX_PRAYER_OFFSET),
                    prayerNumber(content(activity), "تقديم أو تأخير الموعد").value());
            assertInlineSave(activity);
            assertEquals(activity.time(originalAdhan.plusMinutes(2)), centeredAdhanTime(activity));
            assertEquals(AppSettings.MAX_PRAYER_OFFSET - 2, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
            tapText(activity, "حفظ");
            assertEquals(AppSettings.MAX_PRAYER_OFFSET, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
            assertEquals(-AppSettings.MAX_PRAYER_OFFSET + 1, new AppSettings(activity).prayerOffsets[FAJR.ordinal()]);
            assertNoVisibleSave(activity);
            activity.onBackPressed();
            assertNotNull(findText(content(activity), "صلوات اليوم"));
            assertFalse(activity.isFinishing());
            tapText(activity, "الفجر");
            tapText(activity, "−");
            assertFalse(findText(content(activity), "−").isEnabled());
            assertEquals(-AppSettings.MAX_PRAYER_OFFSET + 1, new AppSettings(activity).prayerOffsets[FAJR.ordinal()]);
            tapText(activity, "حفظ");
            assertEquals(-AppSettings.MAX_PRAYER_OFFSET, new AppSettings(activity).prayerOffsets[FAJR.ordinal()]);
        }
    }

    @Test public void sunriseUsesItsOwnLabelAndChronologicalAdjustment() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            var sunrise = PrayerEngine.Prayer.SUNRISE;
            var before = activity.settings.prayerTimes(activity.today()).get(sunrise);
            tapText(activity, "الشروق");
            View root = content(activity);
            assertNull(findText(root, "الأذان"));
            NumberControl number = prayerNumber(root, "تقديم أو تأخير الموعد");
            tapText(number, "+");
            assertEquals(0, activity.settings.prayerOffset(sunrise));
            assertNotNull(findText(root, activity.time(before.plusMinutes(1))));
            tapText(activity, "حفظ");
            assertEquals(1, new AppSettings(activity).prayerOffset(sunrise));
        }
    }

    @Test public void todaySunriseExposesThreeIndependentRulesAndKeepsTheAdjustedTimeSeparate() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings previous = new AppSettings(context);
        var before = SunriseAlerts.Slot.BEFORE;
        var at = SunriseAlerts.Slot.AT;
        var after = SunriseAlerts.Slot.AFTER;
        String personal = "content://example/sunrise";
        previous.voices.put(personal, "الصوت الشخصي");
        previous.setSunrise(before, previous.sunrise(before).withDays(3).withAlertOptions(AlertOptions.DEFAULT));
        previous.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الشروق");
            View root = content(activity);
            layoutAt(root, 360, 680);
            String minutes = " · " + activity.getString(R.string.sunrise_alert_minutes);
            assertPrayerNumberDisabled(activity, "قبل الشروق" + minutes);
            assertNull(prayerNumber(root, "عند الشروق" + minutes));
            assertPrayerNumberDisabled(activity, "بعد الشروق" + minutes);
            for (var slot : SunriseAlerts.Slot.values()) {
                Switch enabled = (Switch) byDescription(activity, activity.getString(slot.title));
                enabled.setChecked(true);
                assertTrue(new AppSettings(context).sunrise(slot).enabled());
            }
            NumberControl early = prayerNumber(root, "قبل الشروق" + minutes);
            tapText(early, "+");
            tapText(prayerNumber(root, "بعد الشروق" + minutes), "−");
            var sunrise = previous.prayerTimes(activity.today()).get(PrayerEngine.Prayer.SUNRISE);
            assertNotNull(findText(root, activity.time(sunrise.minusMinutes(11))));
            assertNotNull(findText(root, activity.time(sunrise.plusMinutes(9))));
            byDescription(activity, "قبل الشروق · صوت بالخلفية").performClick();
            findDescribedAction(root, "بعد الشروق · صوت التنبيه").performClick();
            assertChoices(activity, "الصوت الشخصي");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "الصوت الشخصي");
            assertSame(early, prayerNumber(content(activity), "قبل الشروق" + minutes));
            AppSettings saved = new AppSettings(context);
            assertEquals(-11, saved.sunrise(before).offset());
            assertEquals(0, saved.sunrise(at).offset());
            assertEquals(9, saved.sunrise(after).offset());
            assertFalse(saved.sunrise(before).popup());
            assertTrue(saved.sunrise(at).popup());
            assertEquals(3, saved.sunrise(before).days());
            assertEquals(AlertOptions.DEFAULT, saved.sunrise(before).alertOptions());
            assertEquals(personal, saved.sunrise(after).sound());
            controller.recreate();
            activity = controller.get();
            assertTrue(byDescription(activity, "قبل الشروق · صوت بالخلفية").isSelected());
            tapText(prayerNumber(content(activity), "تقديم أو تأخير الموعد"), "+");
            assertNotNull(findText(content(activity), activity.time(sunrise.minusMinutes(10))));
            assertNotNull(findText(content(activity), activity.time(sunrise.plusMinutes(10))));
            tapText(activity, activity.getString(R.string.settings_save));
            activity.onBackPressed();
            assertNotNull(findText(content(activity), "صلوات اليوم"));
        }
    }

    @Test public void sunriseDraftPreservesEarlierScheduleAndDoesNotEditLockedAlerts() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings previous = new AppSettings(context);
        var at = SunriseAlerts.Slot.AT;
        previous.setSunrise(at, previous.sunrise(at).withAnchor(PresetReminders.Anchor.CLOCK)
                .withClock(385).withEnabled(true));
        previous.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الشروق");
            assertNotNull(findText(content(activity), activity.clockTime(6, 25)));
            byDescription(activity, "عند الشروق · صوت بالخلفية").performClick();
            assertEquals(PresetReminders.Anchor.CLOCK, activity.settings.sunrise(at).anchor());
            tapText(activity, activity.getString(R.string.sunrise_alert_reset));
            assertEquals(PresetReminders.Anchor.SUNRISE, activity.settings.sunrise(at).anchor());
            AppSettings saved = new AppSettings(context);
            assertEquals(PresetReminders.Anchor.SUNRISE, saved.sunrise(at).anchor());
            saved.savePrayersLocked(true);
            controller.recreate();
            activity = controller.get();
            for (var slot : SunriseAlerts.Slot.values()) {
                String title = activity.getString(slot.title);
                assertFalse(byDescription(activity, title).isEnabled());
                assertFalse(byDescription(activity, title + " · شاشة كاملة").isEnabled());
            }
        }
    }

    @Test public void typedAdhanOffsetsSurviveRotationWithoutReversingTheSavedClockTime() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            var scheduled = activity.settings.prayerTimes(activity.today()).get(ASR);
            tapText(activity, "العصر");
            NumberControl input = prayerNumber(content(activity), "تقديم أو تأخير الموعد");
            input.field().setText("+٥");
            assertEquals(activity.time(scheduled.plusMinutes(5)), centeredAdhanTime(activity));
            controller.recreate();
            activity = controller.get();
            input = prayerNumber(content(activity), "تقديم أو تأخير الموعد");
            assertEquals(Integer.valueOf(5), input.value());
            assertEquals(activity.time(scheduled.plusMinutes(5)), centeredAdhanTime(activity));
            input.field().setText("-7");
            assertEquals(activity.time(scheduled.minusMinutes(7)), centeredAdhanTime(activity));
            assertEquals(0, new AppSettings(activity).prayerOffset(ASR));
            tapText(activity, "حفظ");
            assertEquals(-7, new AppSettings(activity).prayerOffset(ASR));
        }
    }

    @Test public void existingAdhanDraftKeepsItsClockTimeWhenUpgradingFromLeadSigns() {
        var state = new android.os.Bundle();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "العصر");
            prayerNumber(content(activity), "تقديم أو تأخير الموعد").field().setText("+٥");
            controller.saveInstanceState(state);
        }
        state.remove("settingsClockOffsetDrafts");
        state.getBundle("settingsPrayerNumberDrafts").putStringArray("ASR:adhanOffset",
                new String[]{"−٥", "-5", "-1", "-1"});
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup(state)) {
            MainActivity activity = controller.get();
            var original = activity.settings.prayerTimes(activity.today()).get(ASR);
            NumberControl number = prayerNumber(content(activity), "تقديم أو تأخير الموعد");
            assertEquals(Integer.valueOf(5), number.value());
            assertEquals(activity.time(original.plusMinutes(5)), centeredAdhanTime(activity));
            tapText(activity, "حفظ");
            assertEquals(5, new AppSettings(activity).prayerOffset(ASR));
        }
    }

    @Test public void settingsCanReturnToALegacyOffsetAboveTheCurrentLimitAfterRotation() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putInt("allPrayerOffset", 20).putInt("offset_FAJR", 50).apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            var original = activity.settings.prayerTimes(activity.today()).get(FAJR);
            tapText(activity, "الفجر");
            NumberControl number = prayerNumber(content(activity), "تقديم أو تأخير الموعد");
            assertEquals(Integer.valueOf(70), number.value());
            tapText(number, "−");
            assertEquals(activity.time(original.minusMinutes(1)), centeredAdhanTime(activity));
            assertFixedSave(activity);
            controller.recreate();
            activity = controller.get();
            number = prayerNumber(content(activity), "تقديم أو تأخير الموعد");
            assertEquals(Integer.valueOf(69), number.value());
            tapText(number, "+");
            assertFalse(findText(number, "+").isEnabled());
            assertEquals(activity.time(original), centeredAdhanTime(activity));
            assertNoVisibleSave(activity);
            assertEquals(70, new AppSettings(activity).prayerOffset(FAJR));
        }
    }

    @Test public void returningToTheOriginalOffsetHidesSaveAndNeedsNoDiscardPrompt() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "العصر");
            assertNoVisibleSave(activity);
            tapText(activity, "+");
            assertInlineSave(activity);
            tapText(activity, "−");
            assertNoVisibleSave(activity);
            activity.onBackPressed();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(dialog == null || !dialog.isShowing());
            assertNotNull(findText(content(activity), "صلوات اليوم"));
            assertEquals(0, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
        }
    }

    @Test public void todayBackAndTabChangesCanKeepOrDiscardAnOffsetDraft() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "العصر");
            tapText(activity, "+");

            activity.onBackPressed();
            tapDiscardChoice(activity, R.string.settings_keep_editing);
            assertInlineSave(activity);
            assertEquals(0, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);

            tapText(activity, "التقويم");
            tapDiscardChoice(activity, R.string.settings_discard);
            assertNotNull(findAction(content(activity), "ميلادي"));
            assertNoVisibleSave(activity);
            assertEquals(0, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
        }
    }

    @Test public void customPrayerFromTodayKeepsOtherChangesSeparateFromTheTimeDraft() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "العصر");
            tapText(activity, "+");
            View adhan = findDescribedAction(content(activity), "الأذان عند دخول الوقت");
            assertTrue(adhan instanceof android.widget.Switch);
            adhan.performClick();
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
            assertEquals(0, new AppSettings(activity).optionFor(ASR, ADHAN_ENABLED));
            assertEquals(1, new AppSettings(activity).optionFor(FAJR, ADHAN_ENABLED));
            assertEquals(0, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
            assertInlineSave(activity);
            tapText(activity, "حفظ");
            assertEquals(1, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
            assertNoVisibleSave(activity);
        }
    }

    @Test public void quietValuesStayVisibleButAreGreyUntilTheModeIsEnabled() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.quietEnabled = false;
        settings.quietAfterMinutes = 15;
        settings.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "الفجر");
            NumberControl before = prayerNumber(content(activity), "بدء الصامت");
            NumberControl after = prayerNumber(content(activity), "مدة الصامت");
            assertNotNull(before);
            assertNotNull(after);
            assertFalse(before.field().isEnabled());
            assertFalse(after.field().isEnabled());
            View mode = findView(content(activity), view -> view.isClickable() && view.getContentDescription() != null
                    && view.getContentDescription().toString().startsWith("الصامت التلقائي ·"));
            assertNotNull(mode);
            assertTrue(mode.performClick());
            mode = findView(content(activity), view -> view.isClickable() && view.getContentDescription() != null
                    && view.getContentDescription().toString().startsWith("الصامت التلقائي ·"));
            assertNotNull(mode);
            assertEquals(AppSettings.MuteMode.VIBRATE, activity.settings.effectiveQuietMode(FAJR));
            assertEquals(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
                    Shadows.shadowOf(activity).getNextStartedActivity().getAction());
            assertTrue(mode.performClick());
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            mode = findView(content(activity), view -> view.isClickable() && view.getContentDescription() != null
                    && view.getContentDescription().toString().startsWith("الصامت التلقائي ·"));
            assertNotNull(mode);
            assertEquals(AppSettings.MuteMode.SILENT, activity.settings.effectiveQuietMode(FAJR));
            after = prayerNumber(content(activity), "مدة الصامت");
            assertTrue(after.field().isEnabled());
            assertTrue(after.getAlpha() > .5f);
            assertEquals(Integer.valueOf(0), before.value());
            tapText(before, "+");
            assertEquals(1, activity.settings.quietLeadFor(FAJR));
            assertEquals(activity.getString(R.string.relative_before_adhan, DisplayFormat.digits(1)),
                    before.field().getStateDescription());
            tapText(before, "−");
            tapText(before, "−");
            assertEquals(-1, activity.settings.quietLeadFor(FAJR));
            assertEquals(15, activity.settings.quietDurationFor(FAJR));
            after.field().requestFocus();
            after.field().setText("١٨");
            after.field().clearFocus();
            assertEquals(18, activity.settings.quietDurationFor(FAJR));
            assertEquals(18, new AppSettings(activity).quietDurationFor(FAJR));
            assertEquals(15, new AppSettings(activity).quietDurationFor(ASR));
        }
    }

    @Test public void calendarPrayersRemainReadOnlyForSelectedDay() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(1);
            tapText(activity, "ميلادي");
            View nextMonth = findView(content(activity), view -> "الشهر التالي".equals(view.getContentDescription()));
            assertNotNull(nextMonth);
            assertTrue(nextMonth.performClick());
            LocalDate selected = activity.today().withDayOfMonth(1).plusMonths(1);
            String selectedDate = DisplayFormat.gregorianLabel(selected);
            assertNotNull(findText(content(activity), selectedDate));
            for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
                assertUnavailableSetting(activity, prayer.label(selected));
            }
            assertNotNull(findAction(content(activity), "ميلادي"));
            assertNull(findText(content(activity), "+"));
            assertEquals(0, new AppSettings(activity).prayerOffsets[ASR.ordinal()]);
        }
    }

    @Test public void settingsIndexOpensEditorAndDiscardsWithoutCommitting() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            assertNotNull(findAction(content(activity), "إعدادات الصلوات"));
            assertNotNull(findAction(content(activity), "الموقع والحساب"));
            assertNotNull(findAction(content(activity), "التقويم الهجري"));
            assertNotNull(findAction(content(activity), "الإشعارات"));
            assertNull(findAction(content(activity), "قفل الإعدادات"));
            assertNull(findText(content(activity), "كل الصلوات"));
            assertNull(findText(content(activity), "تنسيق الساعة"));
            assertNull(findText(content(activity), "حفظ"));
            assertNull(findView(content(activity), Switch.class::isInstance));

            tapText(activity, "المظهر واللغة");
            assertNoVisibleSave(activity);
            tapText(activity, "تنسيق الساعة");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "٢٤ ساعة");
            assertNotNull(findText(content(activity), "٢٤ ساعة"));
            assertFixedSave(activity);
            assertFalse(new AppSettings(activity).use24Hour);
            controller.recreate();
            activity = controller.get();
            assertNotNull(findText(content(activity), "٢٤ ساعة"));
            assertFixedSave(activity);
            activity.onBackPressed();
            AlertDialog discard = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(discard.isShowing());
            assertNotNull(findText(discard.getWindow().getDecorView(), "تغييرات غير محفوظة"));
            tapText(discard.getWindow().getDecorView(), "متابعة التعديل");
            idle();
            assertNotNull(findText(content(activity), "٢٤ ساعة"));
            activity.onBackPressed();
            discard = ShadowAlertDialog.getLatestAlertDialog();
            tapText(discard.getWindow().getDecorView(), "تجاهل التغييرات");
            idle();
            assertNotNull(findAction(content(activity), "المظهر واللغة"));
            assertNull(findText(content(activity), "حفظ"));
            assertFalse(new AppSettings(activity).use24Hour);
        }
    }

    @Test public void savingAppearanceKeepsAnIndependentWriterChange() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "المظهر واللغة");
            tapText(activity, "تنسيق الساعة");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "٢٤ ساعة");
            var preferences = activity.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
            preferences.edit().putString("city", "مدينة محفوظة من جلسة أخرى").apply();

            tapText(activity, "حفظ");
            AppSettings persisted = new AppSettings(activity);
            assertTrue(persisted.use24Hour);
            assertEquals("مدينة محفوظة من جلسة أخرى", persisted.city);
            assertNoVisibleSave(activity);

            activity.openTab(0);
            tapText(activity, "العصر");
            tapText(activity, "+");
            tapText(activity, "حفظ");
            AppSettings afterPrayerEdit = new AppSettings(activity);
            assertEquals(1, afterPrayerEdit.prayerOffsets[ASR.ordinal()]);
            assertEquals("مدينة محفوظة من جلسة أخرى", afterPrayerEdit.city);
        }
    }

    @Test public void selectedSettingsTabReturnsFromNestedPrayerBackupAndAboutToTheDirectory() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            activity.settings.profile(FAJR).overrides.put(AppSettings.PrayerOption.EARLY_ENABLED, 1);
            activity.settings.profile(FAJR).earlyAlertOptions = AlertOptions.DEFAULT;
            activity.settings.save();
            tapText(activity, "إعدادات الصلوات");
            tapText(activity, "الفجر");
            assertNotNull(findAction(content(activity), "+"));
            tapSelectedSettingsTab(activity);
            assertNull(findText(content(activity), "كل الصلوات"));
            assertNotNull(findAction(content(activity), "إعدادات الصلوات"));

            tapText(activity, activity.getString(R.string.backup_settings));
            assertNotNull(findAction(content(activity), activity.getString(R.string.backup_restore)));
            tapSelectedSettingsTab(activity);
            assertNotNull(findAction(content(activity), activity.getString(R.string.backup_settings)));
            assertNull(findText(content(activity), activity.getString(R.string.backup_restore)));

            tapText(activity, activity.getString(R.string.about_app));
            assertNotNull(findAction(content(activity), activity.getString(R.string.update_check)));
            tapSelectedSettingsTab(activity);
            assertNotNull(findAction(content(activity), activity.getString(R.string.about_app)));
            assertNull(findText(content(activity), activity.getString(R.string.update_check)));
        }
    }

    @Test public void releaseAlertsAndAutomaticUpdatesKeepIndependentSwitches() {
        var application = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        Shadows.shadowOf(application.getPackageManager()).setCanRequestPackageInstalls(true);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            String alertLabel = activity.getString(R.string.update_release_toggle);
            String autoLabel = activity.getString(R.string.update_auto_toggle);
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.about_app));
            View root = content(activity);
            Switch alerts = (Switch) findText(root, alertLabel);
            Switch automatic = (Switch) findText(root, autoLabel);
            assertFalse(alerts.isChecked());
            assertFalse(automatic.isChecked());

            alerts.performClick();
            assertTrue(AutoUpdateJob.alertsEnabled(activity));
            assertFalse(AutoUpdateJob.enabled(activity));
            assertSame(automatic, findText(content(activity), autoLabel));
            assertFalse(automatic.isChecked());

            automatic.performClick();
            alerts.performClick();
            assertFalse(AutoUpdateJob.alertsEnabled(activity));
            assertTrue(AutoUpdateJob.enabled(activity));
            assertSame(root, content(activity));

            tapSelectedSettingsTab(activity);
            tapText(activity, activity.getString(R.string.about_app));
            assertFalse(((Switch) findText(content(activity), alertLabel)).isChecked());
            assertTrue(((Switch) findText(content(activity), autoLabel)).isChecked());
        }
    }

    @Test public void backupShowsTheMainActionsAndSystemSettingsWithoutNestedPages() {
        RuntimeEnvironment.getApplication().getSharedPreferences("drive_backup", Context.MODE_PRIVATE)
                .edit().clear().apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.backup_settings));
            assertNotNull(findText(content(activity), activity.getString(R.string.backup_phone_description)));
            assertNotNull(findAction(content(activity), activity.getString(R.string.settings_save)));
            assertNotNull(findAction(content(activity), activity.getString(R.string.backup_restore)));
            assertNotNull(findAction(content(activity), activity.getString(R.string.backup_manual)));
            tapText(activity, activity.getString(R.string.backup_phone_open));
            android.content.Intent launched = org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(launched);
            assertEquals("com.android.settings.BACKUP_SETTINGS", launched.getAction());
            assertEquals("com.android.settings", launched.getPackage());
            activity.onBackPressed();
            assertNotNull(findAction(content(activity), activity.getString(R.string.backup_settings)));
            assertNull(findText(content(activity), activity.getString(R.string.backup_restore)));
        }
    }

    @Test public void backupModeOffersHorizontalSwipeAndKeepsSaveAvailableInBothModes() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.backup_settings));
            View root = content(activity);
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 360, 800);
            View automatic = findText(root, activity.getString(R.string.backup_auto));
            View manual = findText(root, activity.getString(R.string.backup_manual));
            View save = findAction(root, activity.getString(R.string.settings_save));
            View restore = findAction(root, activity.getString(R.string.backup_restore));
            View mode = (View) automatic.getParent().getParent();
            assertTrue(mode.getHeight() <= activity.ui.dp(64));
            assertTrue(automatic.getLeft() > manual.getLeft());
            assertTrue(automatic.isSelected());
            assertNotNull(save);
            assertSame(save.getParent(), restore.getParent());

            backupGesture(mode, 240, 24, 230, 48, MotionEvent.ACTION_UP);
            assertTrue(automatic.isSelected());
            backupGesture(mode, 240, 24, 80, 24, MotionEvent.ACTION_CANCEL);
            assertTrue(automatic.isSelected());
            backupGesture(mode, 240, 24, 80, 24, MotionEvent.ACTION_UP);
            assertTrue(manual.isSelected());
            assertSame(save, findAction(root, activity.getString(R.string.settings_save)));
            backupGesture(mode, 80, 24, 240, 24, MotionEvent.ACTION_UP);
            assertTrue(automatic.isSelected());
            assertTrue(manual.performClick());
            assertTrue(manual.isSelected());
            assertTrue(restore.isEnabled());
        }
    }

    private static void backupGesture(View target, float x, float y, float endX, float endY, int finish) {
        sendBackupTouch(target, MotionEvent.ACTION_DOWN, x, y, 0);
        sendBackupTouch(target, MotionEvent.ACTION_MOVE, endX, endY, 16);
        sendBackupTouch(target, finish, endX, endY, 32);
    }

    private static void sendBackupTouch(View target, int action, float x, float y, long time) {
        MotionEvent event = MotionEvent.obtain(0, time, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    @Test public void selectedSettingsTabResolvesAChangedNestedPrayerDraft() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            activity.settings.profile(FAJR).overrides.put(AppSettings.PrayerOption.EARLY_ENABLED, 1);
            activity.settings.profile(FAJR).earlyAlertOptions = AlertOptions.DEFAULT;
            activity.settings.save();
            tapText(activity, "إعدادات الصلوات");
            tapText(activity, "الفجر");
            AlertOptions savedOptions = new AppSettings(activity).earlyAlertOptions(FAJR);
            tapText(activity, "+");
            assertFixedSave(activity);

            tapSelectedSettingsTab(activity);
            tapDiscardChoice(activity, R.string.settings_keep_editing);
            assertNotNull(findAction(content(activity), "+"));
            assertFixedSave(activity);
            assertEquals(savedOptions, new AppSettings(activity).earlyAlertOptions(FAJR));

            tapSelectedSettingsTab(activity);
            tapDiscardChoice(activity, R.string.settings_discard);
            assertNotNull(findAction(content(activity), "إعدادات الصلوات"));
            assertNull(findText(content(activity), "كل الصلوات"));
            assertNoVisibleSave(activity);
            assertEquals(savedOptions, new AppSettings(activity).earlyAlertOptions(FAJR));
        }
    }

    @Test public void changingReminderLayoutFromAppearancePreservesTheSelection() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.settings_appearance));
            tapText(activity, activity.getString(R.string.reminder_layout));
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.reminder_layout_list));
            assertFalse(activity.settings.remindersGrid);
            assertTrue(new AppSettings(activity).remindersGrid);
            tapText(activity, activity.getString(R.string.settings_save));
            assertFalse(new AppSettings(activity).remindersGrid);
            tapSelectedSettingsTab(activity);
            assertNotNull(findAction(content(activity), activity.getString(R.string.settings_appearance)));
        }
    }

    @Test public void appearanceShowsThreeThemeModesAndSavesOnlyTheSelectedChange() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.settings_appearance));
            tapText(activity, activity.getString(R.string.theme_title));
            ListView choices = ShadowAlertDialog.getLatestAlertDialog().getListView();
            assertEquals(3, choices.getCount());
            selectChoice(choices, activity.getString(R.string.theme_mode_dark));
            assertEquals(AppSettings.ThemeMode.DARK, activity.settings.themeMode);
            assertEquals(AppSettings.ThemeMode.SYSTEM, new AppSettings(activity).themeMode);
            assertFixedSave(activity);
            tapText(activity, activity.getString(R.string.settings_save));
            assertEquals(AppSettings.ThemeMode.DARK, new AppSettings(activity).themeMode);
        }
    }

    @Test public void gregorianMonthNamesAreOptInAndRestoredFromBackup() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            var date = java.time.LocalDate.of(2026, 12, 7);
            assertFalse(activity.settings.widgetGregorianMonthName);
            assertTrue(DisplayFormat.asciiNumber(DisplayFormat.gregorianLabel(date, activity.settings)).contains("07/12/2026"));
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.settings_appearance));
            tapText(activity, activity.getString(R.string.settings_widget_gregorian_date));
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.settings_widget_month_name));
            assertTrue(activity.settings.widgetGregorianMonthName);
            assertFalse(new AppSettings(activity).widgetGregorianMonthName);
            tapText(activity, activity.getString(R.string.settings_save));
            assertFalse(DisplayFormat.gregorianLabel(date, new AppSettings(activity)).contains("/"));
            var snapshot = BackupData.decode(BackupData.capture(activity).encode());
            AppSettings persisted = new AppSettings(activity);
            persisted.widgetGregorianMonthName = false;
            persisted.save();
            snapshot.restore(activity);
            assertTrue(new AppSettings(activity).widgetGregorianMonthName);
        }
    }

    @Test public void widgetWithDisabledTapCanBeEditedFromAppearanceSettings() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            var manager = android.appwidget.AppWidgetManager.getInstance(activity);
            int widget = Shadows.shadowOf(manager).createWidget(PrayerDayWidget.class, R.layout.prayer_day_widget);
            var options = PrayerDayWidgetOptions.load(activity, widget);
            new PrayerDayWidgetOptions(options.palette(), options.fontSize(), options.showTitle(), options.customTitle(),
                    options.hijri(), options.gregorian(), options.transparency(), options.baseColor(),
                    options.prayerTimeSize(), options.prayerNameSize(), options.gregorianMonthFormat(),
                    options.hijriMonthFormat(), PrayerDayWidgetOptions.TapAction.NONE).save(activity, widget);
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.settings_appearance));
            tapText(activity, activity.getString(R.string.settings_edit_prayer_widgets));
            var settings = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING, settings.getAction());
            assertEquals(widget, settings.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, 0));
        }
    }

    @Test public void saveFooterReflectsOnlyRealSettingsChanges() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "المظهر واللغة");
            assertNoVisibleSave(activity);
            tapText(activity, "تنسيق الساعة");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "١٢ ساعة");
            assertNoVisibleSave(activity);
            tapText(activity, "تنسيق الساعة");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "٢٤ ساعة");
            assertFixedSave(activity);
            tapText(activity, "تنسيق الساعة");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "١٢ ساعة");
            assertNoVisibleSave(activity);
            activity.onBackPressed();
            assertNotNull(findAction(content(activity), "المظهر واللغة"));

            activity.settings.profile(FAJR).overrides.put(AppSettings.PrayerOption.EARLY_ENABLED, 1);
            activity.settings.profile(FAJR).earlyAlertOptions = AlertOptions.DEFAULT;
            activity.settings.save();
            tapText(activity, "إعدادات الصلوات");
            assertNoVisibleSave(activity);
            tapText(activity, "الفجر");
            assertNoVisibleSave(activity);
            View plus = findAction(content(activity), "+");
            assertNotNull(plus);
            assertTrue(plus.performClick());
            assertFixedSave(activity);
            assertSame(plus, findAction(content(activity), "+"));
            tapText(activity, "−");
            assertNoVisibleSave(activity);
            tapText(activity, "+");
            assertFixedSave(activity);
            tapText(activity, "حفظ");
            assertNoVisibleSave(activity);
            assertEquals(2, new AppSettings(activity).earlyAlertOptions(FAJR).durationMinutes());
        }
    }

    @Test public void appearanceDigitChoiceRequiresSaveAndWorksSeparatelyFromLanguage() {
        Context context = RuntimeEnvironment.getApplication();
        var stored = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        try (var first = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = first.get();
            assertEquals(AppSettings.NumberStyle.SYSTEM, activity.settings.numberStyle);
            assertEquals("\u2066٨:٠٥\u00a0ص\u2069", activity.clockTime(8, 5));
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.settings_appearance));
            assertNotNull(findText(content(activity), activity.getString(R.string.number_style_phone)));
            tapText(activity, activity.getString(R.string.number_style_title));
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.number_style_english));
            assertEquals(AppSettings.NumberStyle.ENGLISH, activity.settings.numberStyle);
            assertNull(stored.getString(AppSettings.NUMBER_STYLE_KEY, null));
            assertFixedSave(activity);
            tapText(activity, "حفظ");
            idle();
            assertEquals("ENGLISH", stored.getString(AppSettings.NUMBER_STYLE_KEY, null));
        }

        try (var second = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = second.get();
            assertFalse(activity.settings.english);
            assertEquals("latn", activity.getResources().getConfiguration().getLocales().get(0).getUnicodeLocaleType("nu"));
            assertEquals("\u20668:05\u00a0ص\u2069", activity.clockTime(8, 5));
            assertNotNull(findText(content(activity), activity.time(activity.settings.prayerTimes(activity.today()).get(FAJR))));
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.settings_appearance));
            tapText(activity, activity.getString(R.string.number_style_title));
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.number_style_arabic));
            tapText(activity, "اللغة");
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), "English");
            tapText(activity, "حفظ");
            idle();
        }

        try (var third = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = third.get();
            assertEquals(AppSettings.NumberStyle.ARABIC, activity.settings.numberStyle);
            assertTrue(activity.settings.english);
            assertEquals("arab", activity.getResources().getConfiguration().getLocales().get(0).getUnicodeLocaleType("nu"));
            assertEquals("٨:٠٥\u00a0AM", activity.clockTime(8, 5));
            assertNotNull(findText(content(activity), activity.time(activity.settings.prayerTimes(activity.today()).get(FAJR))));
        }
    }

    @Test public void backupModeAppliesImmediatelyAndSurvivesRotation() {
        RuntimeEnvironment.getApplication().getSharedPreferences("drive_backup", Context.MODE_PRIVATE)
                .edit().clear().apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.backup_settings));
            assertTrue(DriveBackups.get(activity).automatic());
            View save = findAction(content(activity), activity.getString(R.string.settings_save));
            assertNotNull(save);
            tapText(activity, activity.getString(R.string.backup_auto));
            assertSame(save, findAction(content(activity), activity.getString(R.string.settings_save)));
            tapText(activity, activity.getString(R.string.backup_manual));
            assertFalse(DriveBackups.get(activity).automatic());
            assertSame(save, findAction(content(activity), activity.getString(R.string.settings_save)));
            tapText(activity, activity.getString(R.string.backup_auto));
            assertTrue(DriveBackups.get(activity).automatic());
            assertSame(save, findAction(content(activity), activity.getString(R.string.settings_save)));
            tapText(activity, activity.getString(R.string.backup_manual));
            controller.recreate();
            activity = controller.get();
            assertFalse(DriveBackups.get(activity).automatic());
            assertNotNull(findAction(content(activity), activity.getString(R.string.settings_save)));
        }
    }

    @Test public void linkedBackupHasOneSaveActionInsideTheScrollInBothModes() {
        Context context = RuntimeEnvironment.getApplication();
        var backupState = context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE);
        backupState.edit().clear().putString("document", "content://backup.test/linked")
                .putBoolean("automatic", false).apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.backup_settings));
            View cleanSave = findAction(content(activity), activity.getString(R.string.settings_save));
            assertNotNull(cleanSave);
            backupState.edit().putBoolean("dirty", true).apply();
            activity.backupPage.refresh();
            View save = findAction(content(activity), activity.getString(R.string.settings_save));
            assertSame(cleanSave, save);
            int matches = 0;
            boolean inPage = false;
            var stack = new java.util.ArrayDeque<View>();
            stack.add(content(activity));
            while (!stack.isEmpty()) {
                View next = stack.removeFirst();
                if (next instanceof TextView text && activity.getString(R.string.settings_save).contentEquals(text.getText())) matches++;
                if (next instanceof ViewGroup group) {
                    for (int i = 0; i < group.getChildCount(); i++) stack.add(group.getChildAt(i));
                }
            }
            for (View parent = save; parent != null; parent = parent.getParent() instanceof View view ? view : null) {
                if (parent instanceof ScrollView) inPage = true;
            }
            assertEquals(1, matches);
            assertTrue(inPage);
            tapText(activity, activity.getString(R.string.backup_auto));
            assertSame(save, findAction(content(activity), activity.getString(R.string.settings_save)));
        }
    }

    @Test public void savingFajrOffsetShowsManualBackupSaveBeforeDriveIsLinked() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().apply();
        context.getSharedPreferences("drive_backup", Context.MODE_PRIVATE)
                .edit().clear().putBoolean("automatic", false).apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            DriveBackups backups = DriveBackups.get(activity);
            int originalOffset = activity.settings.prayerOffsets[FAJR.ordinal()];
            assertFalse(backups.linked());
            assertFalse(backups.dirty());
            tapText(activity, "الفجر");
            tapText(activity, "+");
            assertFalse(backups.dirty());
            tapText(activity, activity.getString(R.string.settings_save));
            idle();
            assertEquals(originalOffset + 1, new AppSettings(activity).prayerOffsets[FAJR.ordinal()]);
            assertTrue(backups.dirty());

            activity.openTab(3);
            tapText(activity, activity.getString(R.string.backup_settings));
            assertNotNull(findAction(content(activity), activity.getString(R.string.settings_save)));
            assertNotNull(findText(content(activity), activity.getString(R.string.backup_phone_description)));
            tapText(activity, activity.getString(R.string.backup_auto));
            assertNotNull(findAction(content(activity), activity.getString(R.string.settings_save)));
        }
    }

    @Test public void audioLibraryOpensDirectlyFromSettings() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, activity.getString(R.string.sound_library_title));
            var result = Shadows.shadowOf(activity).getNextStartedActivityForResult();
            assertEquals(MainActivity.SOUND_LIBRARY, result.requestCode);
            assertEquals(SoundLibraryActivity.class.getName(), result.intent.getComponent().getClassName());
        }
    }

    @Test public void phoneAudioJoinsTheSoundChoicesAndReplacesAnIndividualPrayerSound() throws Exception {
        java.nio.file.Files.write(new java.io.File(RuntimeEnvironment.getApplication().getCacheDir(), "sample.ogg").toPath(), new byte[]{1, 2, 3});
        Context context = RuntimeEnvironment.getApplication();
        String authority = "awqat-audio-test";
        Uri audio = Uri.parse("content://" + authority + "/chosen");
        Robolectric.setupContentProvider(AudioNameProvider.class, authority);
        AppSettings settings = new AppSettings(context);
        settings.profile(ASR).tone = AppSettings.Tone.TAKBIR;
        settings.save();

        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, "العصر");
            findDescribedAction(content(activity), "صوت الأذان ·").performClick();
            String builtIn = activity.getString(R.string.prayer_sound_bundled);
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.prayer_sound_from_phone));
            var picker = Shadows.shadowOf(activity).getNextStartedActivityForResult();
            assertEquals(MainActivity.AUDIO, picker.requestCode);
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.getAction());
            assertEquals("audio/*", picker.intent.getType());
            activity.onActivityResult(MainActivity.AUDIO, Activity.RESULT_CANCELED, null);
            assertTrue(activity.settings.voices.isEmpty());
            findDescribedAction(content(activity), "صوت الأذان ·").performClick();
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.prayer_sound_from_phone));
            controller.recreate();
            activity = controller.get();
            activity.onActivityResult(MainActivity.AUDIO, Activity.RESULT_OK, new Intent().setData(audio)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            awaitImport();

            assertEquals(AudioNameProvider.NAME, activity.settings.voices.get(audio.toString()));
            assertEquals(AppSettings.Tone.ADHAN, activity.settings.selectedToneFor(ASR));
            assertEquals(audio.toString(), activity.settings.adhanUriFor(ASR));
            assertEquals("", activity.settings.adhanUriFor(FAJR));
            assertEquals(AppSettings.Tone.ADHAN, new AppSettings(activity).selectedToneFor(ASR));
            assertNotNull(findDescribedAction(content(activity), "صوت الأذان · " + AudioNameProvider.NAME));
            assertEquals(audio.toString(), new AppSettings(activity).adhanUriFor(ASR));

            findDescribedAction(content(activity), "صوت الأذان ·").performClick();
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), builtIn);
            assertEquals("", activity.settings.adhanUriFor(ASR));
            findDescribedAction(content(activity), "صوت الأذان ·").performClick();
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), AudioNameProvider.NAME);
            assertEquals(audio.toString(), activity.settings.adhanUriFor(ASR));
            assertNull(findText(content(activity), "الإعدادات العامة"));
            findDescribedAction(content(activity), "صوت الأذان ·").performClick();
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), builtIn);
            assertEquals("", activity.settings.adhanUriFor(ASR));

            Uri imported = Uri.parse("content://" + authority + "/imported");
            findDescribedAction(content(activity), "صوت الأذان ·").performClick();
            selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(),
                    activity.getString(R.string.prayer_sound_from_phone));
            activity.onActivityResult(MainActivity.AUDIO, Activity.RESULT_OK, new Intent().setData(imported)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            awaitImport();
            assertTrue(activity.settings.voices.containsKey(imported.toString()));
            assertTrue(activity.getContentResolver().getPersistedUriPermissions().stream()
                    .anyMatch(grant -> imported.equals(grant.getUri())));
            activity.onBackPressed();
            assertEquals(imported.toString(), new AppSettings(activity).adhanUriFor(ASR));
            assertTrue(activity.getContentResolver().getPersistedUriPermissions().stream()
                    .anyMatch(grant -> imported.equals(grant.getUri())));
            assertTrue(activity.getContentResolver().getPersistedUriPermissions().stream()
                    .anyMatch(grant -> audio.equals(grant.getUri())));
        }
    }

    private static void awaitImport() throws Exception {
        java.util.concurrent.CompletableFuture.runAsync(() -> {}, AudioQuotaUi.worker())
                .get(10, java.util.concurrent.TimeUnit.SECONDS);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    public static final class AudioNameProvider extends ContentProvider {
        @Override public android.os.ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
            return android.os.ParcelFileDescriptor.open(new java.io.File(getContext().getCacheDir(), "sample.ogg"),
                    android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }

        private static final String NAME = "أذان المسجد.ogg";

        @Override public boolean onCreate() { return true; }

        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
            MatrixCursor cursor = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});
            cursor.addRow(new Object[]{NAME});
            return cursor;
        }

        @Override public String getType(Uri uri) { return "audio/ogg"; }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    }

    @Test public void todayLockDisablesPrayerEditsAndQuietShortcutsUntilUnlocked() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings initial = new AppSettings(context);
        initial.quietFriday = true;
        initial.quietTarawih = true;
        initial.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View mute = quietShortcut(activity, FAJR);
            assertTrue(mute.performClick());
            assertTrue(new AppSettings(activity).quietFor(FAJR));
            if (!AlertScheduler.hasQuietPermission(activity)) {
                assertEquals(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
                        Shadows.shadowOf(activity).getNextStartedActivity().getAction());
            }
            tapDescription(activity, R.string.prayer_lock_action);
            assertTrue(new AppSettings(activity).prayersLocked());
            assertFalse(quietShortcut(activity, FAJR).isEnabled());
            assertFalse(quietShortcut(activity, ASR).isEnabled());
            assertTrue(quietShortcut(activity, FAJR).isSelected());
            assertNoVisibleSave(activity);
            tapText(activity, "الفجر");
            assertPrayerNumberDisabled(activity, "مستوى صوت الأذان");
            assertFalse(findText(content(activity), "+").isEnabled());
            assertNull(findText(content(activity), "حفظ"));
            controller.recreate();
            activity = controller.get();
            assertPrayerNumberDisabled(activity, "مستوى صوت الأذان");

            assertPrayerNumberDisabled(activity, "بدء الصامت");
            assertFalse(findText(content(activity), "تنبيه السحور").isEnabled());
            assertPrayerNumberDisabled(activity, activity.getString(R.string.timing_suhoor_offset));
            View quiet = findView(content(activity), view -> view.getContentDescription() != null
                    && view.getContentDescription().toString().startsWith("الصامت التلقائي ·"));
            assertNotNull(quiet);
            assertFalse(quiet.isEnabled());
            activity.onBackPressed();
            tapText(activity, DHUHR.label(activity.today()));
            assertPrayerNumberDisabled(activity, "مدة صامت الجمعة");
            assertPrayerNumberDisabled(activity, "بدء صامت الجمعة");
            activity.openTab(3);
            tapText(activity, "الإشعارات");
            assertNull(findText(content(activity), "صلاة الجمعة"));
            assertNull(findText(content(activity), "مدة صامت التراويح"));
            View night = ishaPage(activity, java.time.LocalDate.of(2027, 2, 7));
            assertFalse(findText(night, activity.getString(R.string.tarawih_silent)).isEnabled());
            NumberControl duration = prayerNumber(night, "مدة صامت التراويح");
            assertFalse(duration.field().isEnabled());
            assertFalse(findText(duration, "+").isEnabled());
            tapSelectedSettingsTab(activity);
            tapText(activity, "الموقع والحساب");
            assertUnavailableSetting(activity, "طريقة حساب المواقيت");
            activity.openTab(0);
            tapDescription(activity, R.string.prayer_unlock_action);
            assertFalse(new AppSettings(activity).prayersLocked());
            assertTrue(quietShortcut(activity, ASR).isEnabled());
            tapText(activity, "الفجر");
            assertNotNull(findAction(content(activity), "+"));
            activity.onBackPressed();
            tapText(activity, "العصر");
            assertNotNull(findAction(content(activity), "+"));
        }
    }

    @Test public void fridayUsesIndependentQuietControlsBelowIqama() {
        LocalDate friday = LocalDate.of(2026, 12, 11);
        assertEquals("صلاة الجمعة", DHUHR.label(friday));
        assertEquals("الظهر", DHUHR.label(friday.plusDays(1)));
        assertEquals("العصر", ASR.label(friday));
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tapText(activity, DHUHR.label(activity.today()));
            assertFridayBelowIqama(activity);
            View mode = findView(content(activity), v -> v.isClickable() && v.getContentDescription() != null
                    && v.getContentDescription().toString().startsWith("صلاة الجمعة ·"));
            assertNotNull(mode);
            NumberControl duration = prayerNumber(content(activity), "مدة صامت الجمعة");
            assertFalse(duration.field().isEnabled());
            assertTrue(mode.performClick());
            assertEquals(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
                    Shadows.shadowOf(activity).getNextStartedActivity().getAction());
            assertEquals(AppSettings.MuteMode.VIBRATE, activity.settings.fridayQuietMode());
            NumberControl start = prayerNumber(content(activity), activity.getString(R.string.timing_friday_quiet_start));
            int previousStart = activity.settings.fridayQuietOffset(true);
            tapText(start, "+");
            assertEquals(previousStart - 1, activity.settings.fridayQuietOffset(true));
            tapText(start, "−");
            assertEquals(previousStart, activity.settings.fridayQuietOffset(true));
            assertTrue(duration.field().isEnabled());
            duration.field().requestFocus();
            duration.field().setText("٤١");
            duration.field().clearFocus();
            assertEquals(41, activity.settings.fridayQuietDuration());
            assertTrue(mode.performClick());
            assertEquals(AppSettings.MuteMode.SILENT, activity.settings.fridayQuietMode());
            assertTrue(mode.performClick());
            assertEquals(AppSettings.MuteMode.DND, activity.settings.fridayQuietMode());
            assertEquals(AppSettings.MuteMode.OFF, activity.settings.effectiveQuietMode(DHUHR));
            assertTrue(mode.performClick());
            assertFalse(duration.field().isEnabled());
            assertEquals(AppSettings.MuteMode.OFF, activity.settings.fridayQuietMode());

            activity.openTab(0);
            tapText(activity, DHUHR.label(activity.today()));
            assertFridayBelowIqama(activity);
        }
    }

    private static void assertFridayBelowIqama(MainActivity activity) {
        View root = content(activity);
        View iqama = findText(root, activity.getString(R.string.iqama_setting_title));
        View friday = findText(root, activity.getString(R.string.prayer_friday_heading));
        assertNotNull(iqama);
        assertNotNull(friday);
        layoutAt(root, 360, 800);
        int[] iqamaPosition = new int[2];
        int[] fridayPosition = new int[2];
        iqama.getLocationInWindow(iqamaPosition);
        friday.getLocationInWindow(fridayPosition);
        assertTrue(fridayPosition[1] >= iqamaPosition[1] + iqama.getHeight());
    }

    @Test public void quietAccessOpensWhenTarawihIsEnabledAndStaysClosedOtherwise() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            assertFalse(activity.settings.quietFor(FAJR));
            assertFalse(activity.settings.quietFriday);
            assertFalse(activity.settings.quietTarawih);
            activity.openTab(3);
            tapText(activity, "الإشعارات");
            assertNull(findText(content(activity), "إذن تغيير وضع الرنين"));
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            assertNull(findText(content(activity), "التراويح في رمضان"));
            var night = ishaPage(activity, java.time.LocalDate.of(2027, 2, 7));
            {
                String label = activity.getString(R.string.tarawih_silent);
                ((Switch) findText(night, label)).setChecked(true);
                assertEquals(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
                        Shadows.shadowOf(activity).getNextStartedActivity().getAction());
                ((Switch) findText(night, label)).setChecked(false);
                assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            }
            var manager = activity.getSystemService(android.app.NotificationManager.class);
            Shadows.shadowOf(manager).setNotificationPolicyAccessGranted(true);
            ((Switch) findText(night, activity.getString(R.string.tarawih_silent))).setChecked(true);
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        }
    }

    private View ishaPage(MainActivity activity, java.time.LocalDate date) {
        var page = new android.widget.LinearLayout(activity);
        page.setOrientation(android.widget.LinearLayout.VERTICAL);
        new SettingsPages(activity).renderPrayerSettings(page, ISHA, date, "رجوع", () -> {}, true);
        return page;
    }

    @Test public void inlineTarawihEditPersistsWithoutChangingIsha() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            activity.settings.quietTarawih = true;
            activity.settings.tarawihDelayMinutes = 20;
            activity.settings.save();
            int ishaLead = activity.settings.quietLeadFor(ISHA);
            var page = new android.widget.LinearLayout(activity);
            new SettingsPages(activity).renderPrayerSettings(page, ISHA, java.time.LocalDate.of(2027, 2, 7),
                    "رجوع", () -> {}, true);
            tapText(prayerNumber(page, activity.getString(R.string.timing_tarawih_start)), "+");
            var saved = new AppSettings(activity);
            assertEquals(19, saved.tarawihStartOffset());
            assertEquals(ishaLead, saved.quietLeadFor(ISHA));
        }
    }

    @Test public void tarawihOnlyAppearsOnRamadanIshaNights() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            var first = java.time.LocalDate.of(2027, 2, 7);
            String label = activity.getString(R.string.tarawih_heading);
            assertNull(findText(ishaPage(activity, first.minusDays(1)), label));
            assertNotNull(findText(ishaPage(activity, first), label));
            assertNotNull(findText(ishaPage(activity, first.plusDays(20)), label));
            assertNull(findText(ishaPage(activity, first.plusDays(30)), label));
        }
    }

    @Test public void notificationLeadsPreserveSavedTimesAndDisplayPositiveBefore() {
        AppSettings saved = new AppSettings(RuntimeEnvironment.getApplication());
        saved.suhoorMinutes = 35;
        saved.quietTarawih = true;
        saved.tarawihDelayMinutes = 20;
        saved.tarawihQuietBeforeMinutes = 12;
        saved.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "الإشعارات");
            assertNull(findText(content(activity), "تنبيه السحور"));
            activity.onBackPressed();
            activity.openTab(0);
            tapText(activity, "الفجر");
            NumberControl suhoor = prayerNumber(content(activity), activity.getString(R.string.timing_suhoor_offset));
            assertFalse(suhoor.field().isEnabled());
            ((Switch) findText(content(activity), "تنبيه السحور")).performClick();
            assertTrue(suhoor.field().isEnabled());
            View root = ishaPage(activity, java.time.LocalDate.of(2027, 2, 7));
            assertNull(findText(root, "تنبيه السحور"));
            NumberControl tarawih = prayerNumber(root, activity.getString(R.string.timing_tarawih_start));
            NumberControl quiet = prayerNumber(root, activity.getString(R.string.timing_tarawih_quiet_start));
            assertEquals(Integer.valueOf(35), suhoor.value());
            assertEquals(Integer.valueOf(-20), tarawih.value());
            assertEquals(Integer.valueOf(12), quiet.value());
            assertEquals(activity.getString(R.string.relative_before_fajr, DisplayFormat.digits(35)),
                    suhoor.field().getStateDescription());
            assertEquals(activity.getString(R.string.relative_after_isha, DisplayFormat.digits(20)),
                    tarawih.field().getStateDescription());
            assertEquals(activity.getString(R.string.relative_before_tarawih, DisplayFormat.digits(12)),
                    quiet.field().getStateDescription());
            tapText(suhoor, "+");
            tapText(tarawih, "−");
            tapText(quiet, "+");
            AppSettings restored = new AppSettings(activity);
            assertTrue(restored.suhoorAlarm);
            assertEquals(-36, restored.suhoorOffset());
            assertEquals(21, restored.tarawihStartOffset());
            assertEquals(-13, restored.tarawihQuietOffset(true));
            assertEquals(36, restored.suhoorMinutes);
            assertEquals(13, restored.tarawihQuietBeforeMinutes);
            assertEquals(saved.tarawihQuietDuration(), restored.tarawihQuietDuration());
        }
    }

    @Test public void sharedPrayerLockMigratesAndBacksUpWithoutChangingPrayerValues() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putBoolean("settingsLocked", true).putInt("offset_FAJR", 8).apply();
        AppSettings settings = new AppSettings(context);
        assertFalse(settings.prayersLocked());
        prefs.edit().putBoolean(AppSettings.lockKey(FAJR), true).apply();
        settings.reload();
        assertTrue(settings.prayersLocked());
        assertFalse(settings.setPrayerOffset(FAJR, 9, 8));
        settings.savePrayerOffset(FAJR, 11);
        assertEquals(8, settings.prayerOffset(FAJR));
        assertFalse(settings.setPrayerOffset(ASR, 1, 0));
        assertFalse(settings.setPrayerOffset(null, 1, 0));
        assertFalse(settings.toggleQuickQuiet(ASR));
        settings.save();
        var backup = BackupData.capture(context).encode();
        backup.getJSONObject(AppSettings.STORE).put("settingsLocked", true);
        settings.savePrayersLocked(false);
        settings.reload();
        assertFalse(settings.prayersLocked());
        BackupData.decode(backup).restore(context);
        settings.reload();
        assertTrue(settings.prayersLocked());
        assertFalse(prefs.contains("settingsLocked"));
        assertEquals(8, settings.prayerOffset(FAJR));
    }

    @Test public void quickQuietOnlyOverridesThatPrayersQuietSwitchAndCanReturnToInheritance() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.quietEnabled = true;
        settings.adhanEnabled = true;
        settings.profile(FAJR).overrides.put(AppSettings.PrayerOption.ADHAN_ENABLED, 0);
        assertTrue(settings.toggleQuickQuiet(FAJR));
        assertEquals(AppSettings.MuteMode.OFF, settings.quickQuietModeFor(FAJR));
        settings.save();
        settings.reload();
        assertFalse(settings.quietFor(FAJR));
        assertTrue(settings.quietFor(ASR));
        assertEquals(0, settings.optionFor(FAJR, AppSettings.PrayerOption.ADHAN_ENABLED));
        assertTrue(settings.toggleQuickQuiet(FAJR));
        assertEquals(AppSettings.MuteMode.VIBRATE, settings.quickQuietModeFor(FAJR));
        settings.save();
        var backup = BackupData.capture(context).encode();
        assertEquals("VIBRATE", backup.getJSONObject(AppSettings.STORE).getString(AppSettings.quickQuietModeKey(FAJR)));
        assertTrue(settings.toggleQuickQuiet(FAJR));
        assertEquals(AppSettings.MuteMode.SILENT, settings.quickQuietModeFor(FAJR));
        assertTrue(settings.toggleQuickQuiet(FAJR));
        assertEquals(AppSettings.MuteMode.OFF, settings.quickQuietModeFor(FAJR));
        settings.quietEnabled = false;
        settings.save();
        assertFalse(new AppSettings(context).quietFor(FAJR));
        BackupData.decode(backup).restore(context);
        settings.reload();
        assertEquals(AppSettings.MuteMode.VIBRATE, settings.quickQuietModeFor(FAJR));
        assertTrue(settings.quietFor(FAJR));
        assertTrue(settings.quietFor(ASR));
    }

    @Test public void legacyQuickQuietTrueMigratesToSilentWithoutVibrationAndBackupStoresNewMode() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        preferences.edit().putBoolean(AppSettings.quickQuietKey(FAJR), true).apply();

        AppSettings migrated = new AppSettings(context);
        assertEquals(AppSettings.MuteMode.SILENT, migrated.quickQuietModeFor(FAJR));
        assertTrue(migrated.quietFor(FAJR));
        assertFalse(migrated.otherNotifications);
        migrated.otherNotifications = true;
        migrated.save();
        assertFalse(preferences.contains(AppSettings.quickQuietKey(FAJR)));
        assertEquals("SILENT", preferences.getString(AppSettings.quickQuietModeKey(FAJR), null));

        var encoded = BackupData.capture(context).encode();
        assertTrue(encoded.getJSONObject(AppSettings.STORE).getBoolean(AppSettings.OTHER_NOTIFICATIONS_KEY));
        BackupData.decode(encoded).restore(context);
        AppSettings restored = new AppSettings(context);
        assertEquals(AppSettings.MuteMode.SILENT, restored.quickQuietModeFor(FAJR));
        assertTrue(restored.otherNotifications);
    }

    @Test public void independentQuietModesPersistWithLegacyDefaultsAndBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        preferences.edit().putBoolean("quietEnabled", true).putString("quietMuteMode", "VIBRATE").apply();
        AppSettings settings = new AppSettings(context);
        assertEquals(AppSettings.MuteMode.VIBRATE, settings.prayerQuietMode(FAJR));

        assertTrue(settings.setPrayerQuietMode(FAJR, AppSettings.MuteMode.SILENT));
        assertEquals(AppSettings.MuteMode.SILENT, settings.prayerQuietMode(FAJR));
        assertEquals(AppSettings.MuteMode.VIBRATE, settings.prayerQuietMode(ASR));
        settings.save();

        var backup = BackupData.capture(context).encode();
        AppSettings restored = new AppSettings(context);
        assertTrue(restored.setPrayerQuietMode(FAJR, AppSettings.MuteMode.OFF));
        restored.savePrayersLocked(true);
        assertFalse(restored.setPrayerQuietMode(FAJR, AppSettings.MuteMode.VIBRATE));
        BackupData.decode(backup).restore(context);
        restored.reload();
        assertEquals(AppSettings.MuteMode.SILENT, restored.prayerQuietMode(FAJR));
        assertEquals(AppSettings.MuteMode.VIBRATE, restored.prayerQuietMode(ASR));
    }

    @Test public void quietSoundRowsChooseFromFullLibraryAndSaveTogether() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings previous = new AppSettings(context);
        String personal = "content://example/direct-cue";
        previous.voices.put(personal, "الصوت الشخصي");
        previous.save();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(3);
            tapText(activity, "الإشعارات");
            String[] names = {
                    activity.getString(R.string.settings_quiet_sound_start),
                    activity.getString(R.string.alert_quiet_return_normal),
                    activity.getString(R.string.alert_quiet_before_dnd, DisplayFormat.digits(5)),
                    activity.getString(R.string.alert_quiet_after_dnd)
            };
            String[] keys = {CueSounds.ADHAN_DEFAULT, personal, "builtin:CANARY", AppSettings.IQAMA_NO_SOUND};
            View first = findText(content(activity), names[0]);
            for (int i = 0; i < names.length; i++) {
                tapText(activity, names[i]);
                assertChoices(activity, "الصوت الشخصي");
                String value = keys[i].equals(personal) ? "الصوت الشخصي"
                        : activity.getString(CueSounds.BUILT_IN.get(keys[i]).label());
                selectChoice(ShadowAlertDialog.getLatestAlertDialog().getListView(), value);
                Intent preview = Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
                if (AppSettings.IQAMA_NO_SOUND.equals(keys[i])) {
                    assertNull(preview);
                } else {
                    assertNotNull(preview);
                    var service = Robolectric.buildService(AdhanService.class, preview).create();
                    try {
                        service.startCommand(0, 1);
                    } finally {
                        service.destroy();
                    }
                }
                assertSame(first, findText(content(activity), names[0]));
                assertNotNull(byDescription(activity, names[i] + ". " + value));
            }
            assertEquals(previous.quietCue(QuietCueType.START), new AppSettings(context).quietCue(QuietCueType.START));
            controller.recreate();
            activity = controller.get();
            tapText(activity, activity.getString(R.string.settings_save));
            AppSettings saved = new AppSettings(context);
            for (var type : QuietCueType.values()) assertEquals(keys[type.ordinal()], saved.quietCue(type));
            saved.savePrayersLocked(true);
            controller.recreate();
            activity = controller.get();
            for (String name : names) {
                assertNotNull(findText(content(activity), name));
                assertNull(findAction(content(activity), name));
            }
        }
    }

    @Test public void quietTransitionSoundsPersistAndRestoreFromBackup() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("quietStartSound", "DOUBLE_CLICK_ALT").putString("quietEndSound", "BIRDS_WATER").apply();
        AppSettings settings = new AppSettings(context);
        assertEquals("builtin:DOUBLE_CLICK_ALT", settings.quietCue(QuietCueType.START));
        assertEquals("builtin:BIRDS_WATER", settings.quietCue(QuietCueType.END));
        settings.setQuietCue(QuietCueType.BEFORE_DND, CueSounds.TAKBIR);
        settings.setQuietCue(QuietCueType.AFTER_DND, CueSounds.IQAMA_DEFAULT);
        settings.save();

        AppSettings loaded = new AppSettings(context);
        assertEquals("builtin:DOUBLE_CLICK_ALT", loaded.quietCue(QuietCueType.START));
        assertEquals("builtin:BIRDS_WATER", loaded.quietCue(QuietCueType.END));
        assertEquals(CueSounds.TAKBIR, loaded.quietCue(QuietCueType.BEFORE_DND));
        assertEquals(CueSounds.IQAMA_DEFAULT, loaded.quietCue(QuietCueType.AFTER_DND));

        var backup = BackupData.capture(context).encode();
        for (var type : QuietCueType.values()) loaded.setQuietCue(type, AppSettings.IQAMA_NO_SOUND);
        loaded.save();
        BackupData.decode(backup).restore(context);
        AppSettings restored = new AppSettings(context);
        for (var type : QuietCueType.values()) assertEquals(settings.quietCue(type), restored.quietCue(type));
    }

    private static View quietShortcut(MainActivity activity, PrayerEngine.Prayer prayer) {
        String label = activity.getString(R.string.prayer_quiet_shortcut, L10n.tr(prayer.label));
        View control = findView(content(activity), view -> view.getContentDescription() != null
                && view.getContentDescription().toString().startsWith(label));
        assertNotNull(label, control);
        return control;
    }

    private static View byDescription(MainActivity activity, String description) {
        View view = findView(content(activity), candidate -> TextUtils.equals(description, candidate.getContentDescription()));
        assertNotNull(description, view);
        return view;
    }

    private static void tapText(MainActivity activity, String label) {
        tapText(content(activity), label);
    }

    private static void tapDescription(MainActivity activity, int description, Object... arguments) {
        String label = activity.getString(description, arguments);
        View action = findView(content(activity), view -> view.isClickable()
                && TextUtils.equals(label, view.getContentDescription()));
        assertNotNull(label, action);
        assertTrue(label, action.performClick());
    }

    private static void tapSelectedSettingsTab(MainActivity activity) {
        View tab = findView(content(activity), view -> view.isSelected() && view.isClickable()
                && TextUtils.equals(activity.getString(R.string.settings_directory_action), view.getContentDescription()));
        assertNotNull(tab);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, tab.getImportantForAccessibility());
        assertTrue(tab.performClick());
    }

    private static void tapText(View root, String label) {
        View action = findAction(root, label);
        assertNotNull(label, action);
        assertTrue(label, action.performClick());
    }

    private static View content(MainActivity activity) {
        return activity.findViewById(android.R.id.content);
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static void assertDisabledOption(MainActivity activity, String label) {
        TextView title = (TextView) findText(content(activity), label);
        assertNotNull(label, title);
        View row = (View) title.getParent().getParent();
        assertFalse(label, row.isEnabled());
        assertFalse(label, row.isClickable());
        assertEquals(label, Ui.SUB, title.getCurrentTextColor());
    }

    private static void assertFixedSave(MainActivity activity) {
        View save = findText(content(activity), activity.getString(R.string.settings_save));
        assertNotNull(save);
        assertTrue(save.isShown());
        for (View parent = save; parent != null; parent = parent.getParent() instanceof View view ? view : null) {
            assertFalse(parent instanceof ScrollView);
        }
    }

    private static void assertNoVisibleSave(MainActivity activity) {
        View save = findText(content(activity), activity.getString(R.string.settings_save));
        assertTrue(save == null || !save.isShown());
    }

    private static void assertInlineSave(MainActivity activity) {
        assertFixedSave(activity);
    }

    private static String centeredAdhanTime(MainActivity activity) {
        View caption = findText(content(activity), activity.getString(R.string.prayer_adhan_time));
        assertNotNull(caption);
        TextView clock = content(activity).findViewById(caption.getLabelFor());
        return clock.getText().toString();
    }

    private static void tapDiscardChoice(MainActivity activity, int buttonText) {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        View content = dialog.getWindow().getDecorView();
        assertNotNull(findText(content, activity.getString(R.string.settings_unsaved)));
        tapText(content, activity.getString(buttonText));
        idle();
    }

    private static void selectChoice(ListView choices, String label) {
        assertNotNull(label, choices);
        for (int index = 0; index < choices.getCount(); index++) {
            if (label.equals(choices.getItemAtPosition(index))) {
                assertTrue(label, choices.performItemClick(null, index, choices.getItemIdAtPosition(index)));
                return;
            }
        }
        throw new AssertionError("Missing choice " + label);
    }

    private static View findAction(View view, String label) {
        View text = findView(view, child -> child instanceof TextView candidate
            && label.contentEquals(candidate.getText()) && clickableParent(candidate) != null);
        return text != null ? clickableParent(text) : null;
    }

    private static View clickableParent(View view) {
        for (View parent = view; parent != null; parent = parent.getParent() instanceof View next ? next : null) {
            if (parent.isEnabled() && parent.isClickable()) return parent;
        }
        return null;
    }

    private static View findText(View view, String value) {
        return findView(view, child -> child instanceof TextView text && value.contentEquals(text.getText()));
    }

    private static View findView(View view, Predicate<View> matcher) {
        if (matcher.test(view)) return view;
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                View match = findView(group.getChildAt(index), matcher);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static View findDescribedAction(View view, String prefix) {
        return findView(view, item -> item.isClickable() && item.getContentDescription() != null
                && item.getContentDescription().toString().startsWith(prefix));
    }

    private static NumberControl prayerNumber(View root, String label) {
        return (NumberControl) findView(root, view -> view instanceof NumberControl control
                && TextUtils.equals(label, control.field().getContentDescription()));
    }

    private static void assertPrayerNumberDisabled(MainActivity activity, String label) {
        NumberControl control = prayerNumber(content(activity), label);
        assertNotNull(label, control);
        assertFalse(label, control.field().isEnabled());
        View plus = findText(control, "+");
        assertNotNull(label, plus);
        assertFalse(label, plus.isEnabled());
    }

    private static void assertUnavailableSetting(MainActivity activity, String label) {
        assertNotNull(label, findText(content(activity), label));
        assertNull(label, findAction(content(activity), label));
    }

    private static EditText findEditor(View view) {
        return (EditText) findView(view, EditText.class::isInstance);
    }
}
