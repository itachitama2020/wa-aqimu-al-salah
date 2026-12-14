package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.AlarmManager;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.Chronometer;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class PrayerWidgetTest {
    private static final Instant SAMPLE = Instant.parse("2026-12-06T22:12:00Z");

    @Test public void restoreMigratesWidgetAppearanceEvenWhenIdsAreSwapped() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("prayer_widget_instances", 0).edit()
                .putInt("31.opacity", 41).putInt("32.opacity", 73).commit();
        new PrayerWidget.Clock().onRestored(context, new int[]{31, 32}, new int[]{32, 31});
        assertEquals(41, PrayerWidgetOptions.load(context, 32).opacity());
        assertEquals(73, PrayerWidgetOptions.load(context, 31).opacity());
        context.getSharedPreferences("prayer_day_widgets", 0).edit().putString("8.title", "الفجر").commit();
        new PrayerDayWidget().onRestored(context, new int[]{8}, new int[]{44});
        assertEquals("الفجر", PrayerDayWidgetOptions.load(context, 44).customTitle());
    }

    @Test public void launchersGetSeparateImageAndScaledPreviewForEveryWidget() {
        Context context = RuntimeEnvironment.getApplication();
        var images = new HashSet<Integer>();
        var layouts = new HashSet<Integer>();
        var providers = new Class<?>[]{PrayerWidget.class, PrayerDayWidget.class, PrayerWidget.Countdown.class,
                PrayerWidget.Clock.class, PrayerWidget.Iqama.class, PrayerWidget.Date.class, PrayerWidget.Qibla.class};
        try {
            for (var provider : providers) {
                var receiver = context.getPackageManager().getReceiverInfo(new android.content.ComponentName(context, provider),
                        android.content.pm.PackageManager.GET_META_DATA);
                int config = receiver.metaData.getInt(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER);
                try (var xml = context.getResources().getXml(config)) {
                    int event = xml.next();
                    while (event != org.xmlpull.v1.XmlPullParser.START_TAG &&
                            event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) event = xml.next();
                    assertEquals("appwidget-provider", xml.getName());
                    String namespace = "http://schemas.android.com/apk/res/android";
                    int previewImage = xml.getAttributeResourceValue(namespace, "previewImage", 0);
                    int previewLayout = xml.getAttributeResourceValue(namespace, "previewLayout", 0);
                    assertTrue(previewImage != 0 && images.add(previewImage));
                    assertTrue(previewLayout != 0 && layouts.add(previewLayout));
                    var preview = (android.widget.ImageView) android.view.LayoutInflater.from(context)
                            .inflate(previewLayout, null);
                    assertTrue(preview.getDrawable().getIntrinsicWidth() > 0);
                }
            }
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    @Test public void customWidgetColorsKeepForegroundLegibleAndLegacyPaletteRestores() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("prayer_day_widgets", Context.MODE_PRIVATE).edit()
                .putString("718.palette", "SLATE").putInt("718.transparency", 40).apply();
        var legacy = PrayerDayWidgetOptions.load(context, 718);
        assertEquals(PrayerDayWidgetOptions.Palette.SLATE.background, legacy.baseColor());
        assertEquals(153, Color.alpha(legacy.backgroundColor()));

        var date = PrayerDayWidgetOptions.CalendarDisplay.DEFAULT;
        for (int color : new int[]{Color.BLACK, Color.WHITE, Color.YELLOW, Color.CYAN, 0xFF8452B6, 0xFF777777}) {
            var config = new PrayerDayWidgetOptions(PrayerDayWidgetOptions.Palette.GOLD,
                    PrayerDayWidgetOptions.FontSize.DEFAULT, false, "", date, date, 0, color);
            var appearance = config.appearance();
            assertEquals(color, appearance.background());
            for (int foreground : new int[]{appearance.title(), appearance.text(), appearance.secondary()}) {
                assertTrue(PrayerDayWidgetOptions.contrast(color, foreground) >= 4.5);
            }
        }
    }

    @Test public void allWidgetsUseThePrayerCityDateAndAlwaysKeepTheHijriMonthName() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.zoneId = "Asia/Baghdad";
        settings.english = true;
        settings.numberStyle = AppSettings.NumberStyle.ENGLISH;
        settings.save();
        AppSettings persisted = new AppSettings(context);
        LocalDate date = SAMPLE.atZone(persisted.zone()).toLocalDate();
        HijriEngine.Date hijri = HijriEngine.date(date, persisted.calendar, persisted.hijriAdjustment);
        String expectedHijri = DisplayFormat.hijriLabel(hijri);

        for (Class<?> provider : new Class<?>[]{
                PrayerWidget.class, PrayerWidget.Countdown.class, PrayerWidget.Clock.class,
                PrayerWidget.Iqama.class, PrayerWidget.Date.class, PrayerWidget.Qibla.class}) {
            persisted.widgetGregorianMonthName = false;
            View numeric = widget(context, persisted, provider);
            assertEquals(expectedHijri, text(numeric, R.id.widget_hijri_date));
            assertEquals("07/12/2026", text(numeric, R.id.widget_gregorian_date));
            persisted.widgetGregorianMonthName = true;
            View named = widget(context, persisted, provider);
            assertEquals(expectedHijri, text(named, R.id.widget_hijri_date));
            assertEquals("7 December 2026", text(named, R.id.widget_gregorian_date));
        }
    }

    @Test public void dailyWidgetContainsFiveIndividualTimesAndFocusedWidgetsKeepTheirLiveControls() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        View daily = widget(context, settings, PrayerWidget.class);
        for (int id : new int[]{R.id.widget_fajr_time, R.id.widget_dhuhr_time, R.id.widget_asr_time,
                R.id.widget_maghrib_time, R.id.widget_isha_time}) {
            String time = text(daily, id);
            assertNotEquals("—", time);
            assertTrue(time.contains(":"));
        }
        View compact = PrayerWidget.views(context, PrayerWidget.Countdown.class, settings, SAMPLE, 90).apply(context, null);
        assertEquals(View.GONE, compact.findViewById(R.id.widget_focus_title).getVisibility());
        assertEquals(View.VISIBLE, compact.findViewById(R.id.widget_countdown).getVisibility());
        assertEquals(View.VISIBLE, widget(context, settings, PrayerWidget.Clock.class)
                .findViewById(R.id.widget_clock).getVisibility());
        View shortcut = widget(context, settings, PrayerWidget.Qibla.class);
        assertTrue(text(shortcut, R.id.widget_focus_value).contains("°"));
        assertEquals(View.GONE, shortcut.findViewById(R.id.widget_countdown).getVisibility());
        assertTrue(shortcut.isClickable());
    }

    @Test public void dayWidgetKeepsSixRowsAndAnIndependentAppearanceForEachCopy() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.english = true;
        settings.numberStyle = AppSettings.NumberStyle.ENGLISH;
        settings.save();
        int first = 707;
        int second = 708;
        var custom = new PrayerDayWidgetOptions(PrayerDayWidgetOptions.Palette.LIGHT,
                PrayerDayWidgetOptions.FontSize.LARGE, true, "Home prayers");
        custom.save(context, first);
        assertEquals(custom, PrayerDayWidgetOptions.load(context, first));
        assertNotEquals(custom, PrayerDayWidgetOptions.load(context, second));
        View widget = PrayerDayWidget.render(context, settings, SAMPLE, 220, 226, first).apply(context, null);
        assertTrue(widget.isClickable());
        assertEquals("Home prayers", text(widget, R.id.widget_day_title));
        assertEquals("07/12/2026", text(widget, R.id.widget_day_gregorian));
        assertTrue(text(widget, R.id.widget_day_hijri).contains("1448"));
        assertEquals("Sunrise", text(widget, R.id.widget_day_sunrise_label));
        for (int id : new int[]{R.id.widget_day_fajr_time, R.id.widget_day_sunrise_time, R.id.widget_day_dhuhr_time,
                R.id.widget_day_asr_time, R.id.widget_day_maghrib_time, R.id.widget_day_isha_time}) {
            assertTrue(text(widget, id).contains(":"));
        }

        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        var shadow = Shadows.shadowOf(manager);
        int real = shadow.createWidget(PrayerDayWidget.class, R.layout.prayer_day_widget);
        Bundle size = new Bundle();
        size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 124);
        size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120);
        manager.updateAppWidgetOptions(real, size);
        new PrayerDayWidget().onAppWidgetOptionsChanged(context, manager, real, size);
        assertTrue(text(shadow.getViewFor(real), R.id.widget_day_sunrise_time).contains(":"));

        new PrayerDayWidget().onDeleted(context, new int[]{first});
        assertEquals(PrayerDayWidgetOptions.load(context, second), PrayerDayWidgetOptions.load(context, first));
    }

    @Test public void dayWidgetDatesHaveEqualDefaultsAndSeparateSizeAndVisibility() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        int widgetId = 709;
        View defaults = PrayerDayWidget.render(context, settings, SAMPLE, 220, 226, widgetId).apply(context, null);
        TextView hijri = defaults.findViewById(R.id.widget_day_hijri);
        TextView gregorian = defaults.findViewById(R.id.widget_day_gregorian);
        assertEquals(View.GONE, defaults.findViewById(R.id.widget_day_title).getVisibility());
        assertEquals(View.VISIBLE, hijri.getVisibility());
        assertEquals(View.VISIBLE, gregorian.getVisibility());
        assertEquals(hijri.getTextSize(), gregorian.getTextSize(), 0);

        var custom = new PrayerDayWidgetOptions(PrayerDayWidgetOptions.Palette.GOLD,
                PrayerDayWidgetOptions.FontSize.DEFAULT, false, "",
                new PrayerDayWidgetOptions.CalendarDisplay(false, PrayerDayWidgetOptions.FontSize.SMALL),
                new PrayerDayWidgetOptions.CalendarDisplay(true, PrayerDayWidgetOptions.FontSize.LARGE));
        custom.save(context, widgetId);
        assertEquals(custom, PrayerDayWidgetOptions.load(context, widgetId));
        View customized = PrayerDayWidget.render(context, settings, SAMPLE, 220, 226, widgetId).apply(context, null);
        TextView customHijri = customized.findViewById(R.id.widget_day_hijri);
        TextView customGregorian = customized.findViewById(R.id.widget_day_gregorian);
        assertEquals(View.GONE, customHijri.getVisibility());
        assertEquals(View.VISIBLE, customGregorian.getVisibility());
        assertTrue(customHijri.getTextSize() < hijri.getTextSize());
        assertTrue(customGregorian.getTextSize() > gregorian.getTextSize());
    }

    @Test public void dayWidgetCommunicatesTheQuickSilenceStateOnlyForPrayers() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.english = true;
        settings.quietEnabled = false;
        settings.save();
        assertTrue(settings.toggleQuickQuiet(PrayerEngine.Prayer.FAJR));

        View widget = PrayerDayWidget.render(context, settings, SAMPLE, 220, 226, 710).apply(context, null);
        assertEquals(View.VISIBLE, widget.findViewById(R.id.widget_day_fajr_quiet_icon).getVisibility());
        assertEquals(View.INVISIBLE, widget.findViewById(R.id.widget_day_sunrise_quiet_icon).getVisibility());
        assertTrue(widget.findViewById(R.id.widget_day_fajr).getContentDescription().toString()
                .contains("Automatic silence on"));
        assertTrue(widget.findViewById(R.id.widget_day_dhuhr).getContentDescription().toString()
                .contains("Automatic silence off"));
        assertFalse(widget.findViewById(R.id.widget_day_sunrise).getContentDescription().toString()
                .contains("Automatic silence"));
    }

    @Test public void changingTapActionClearsAndRestoresTheExistingLauncherClick() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        int widgetId = 719;
        var open = PrayerDayWidgetOptions.load(context, widgetId);
        var original = PrayerDayWidget.render(context, settings, SAMPLE, 124, 120, widgetId);
        View widget = original.apply(context, null);
        assertTrue(widget.hasOnClickListeners());

        new PrayerDayWidgetOptions(open.palette(), open.fontSize(), false, "", open.hijri(), open.gregorian(),
                open.transparency(), open.baseColor(), open.prayerTimeSize(), open.prayerNameSize(),
                open.gregorianMonthFormat(), open.hijriMonthFormat(), PrayerDayWidgetOptions.TapAction.NONE)
                .save(context, widgetId);
        PrayerDayWidget.render(context, settings, SAMPLE, 124, 120, widgetId).reapply(context, widget);
        assertFalse(widget.hasOnClickListeners());
        assertFalse(widget.performClick());

        open.save(context, widgetId);
        PrayerDayWidget.render(context, settings, SAMPLE, 124, 120, widgetId).reapply(context, widget);
        assertTrue(widget.hasOnClickListeners());
    }

    @Test public void widgetProgressRefillsForIqamaAndMovesOnAsSoonAsIqamaEnds() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.iqamaMinutes = 20;
        LocalDate date = LocalDate.of(2026, 12, 7);
        var times = settings.prayerTimes(date);
        Instant adhan = times.get(PrayerEngine.Prayer.ASR).toInstant();

        assertEquals(PrayerStatusWindow.GREEN, PrayerStatusWindow.forWidget(settings, adhan.minusSeconds(2400)).phase);
        var nearing = PrayerStatusWindow.forWidget(settings, adhan.minusSeconds(900));
        assertEquals(PrayerStatusWindow.YELLOW, nearing.phase);
        assertEquals(.5f, nearing.yellowAmount, .001f);
        View widget = PrayerDayWidget.render(context, settings, adhan.minusSeconds(900), 124, 120, 711).apply(context, null);
        Chronometer asr = widget.findViewById(R.id.widget_day_asr_countdown);
        assertEquals(View.VISIBLE, asr.getVisibility());
        assertEquals(widget.findViewById(R.id.widget_day_asr_progress).getParent(), asr.getParent().getParent());
        assertEquals(null, asr.getFormat());

        var start = PrayerStatusWindow.forWidget(settings, adhan);
        assertEquals(PrayerStatusWindow.RED, start.phase);
        assertEquals(100, start.progress);
        assertEquals(adhan.plusSeconds(120), start.nextVisualUpdate);
        assertEquals(50, PrayerStatusWindow.forWidget(settings, adhan.plusSeconds(600)).progress);
        View duringIqama = PrayerDayWidget.render(context, settings, adhan, 124, 120, 711).apply(context, null);
        assertTrue(highlighted(duringIqama, R.id.widget_day_asr));
        assertFalse(highlighted(duringIqama, R.id.widget_day_maghrib));
        View iqamaProgress = duringIqama.findViewById(R.id.widget_day_asr_progress);
        assertEquals(View.VISIBLE, iqamaProgress.getVisibility());
        assertEquals(duringIqama.findViewById(R.id.widget_day_asr), iqamaProgress.getParent().getParent());
        assertEquals(View.INVISIBLE, duringIqama.findViewById(R.id.widget_day_maghrib_progress).getVisibility());
        Chronometer elapsed = duringIqama.findViewById(R.id.widget_day_asr_countdown);
        assertEquals(View.VISIBLE, elapsed.getVisibility());
        assertEquals(iqamaProgress.getParent(), elapsed.getParent().getParent());
        assertTrue(elapsed.getFormat().contains("%s"));
        assertTrue(elapsed.isCountDown());
        assertEquals(1_200_000, elapsed.getBase() - SystemClock.elapsedRealtime(), 2_000);

        Instant iqama = adhan.plusSeconds(1200);
        var after = PrayerStatusWindow.forWidget(settings, iqama);
        assertEquals(PrayerEngine.Prayer.MAGHRIB, after.slot.prayer);
        assertFalse(after.iqama);
        PrayerDayWidget.render(context, settings, adhan, 124, 120, 711).reapply(context, widget);
        assertTrue(asr.getFormat().contains("%s"));
        PrayerDayWidget.render(context, settings, adhan.minusSeconds(900), 124, 120, 711).reapply(context, widget);
        assertEquals(null, asr.getFormat());
        PrayerDayWidget.render(context, settings, iqama, 124, 120, 711).reapply(context, widget);
        View afterIqama = widget;
        assertFalse(highlighted(afterIqama, R.id.widget_day_asr));
        assertTrue(highlighted(afterIqama, R.id.widget_day_maghrib));
        assertEquals(View.INVISIBLE, afterIqama.findViewById(R.id.widget_day_asr_progress).getVisibility());
        assertEquals(View.VISIBLE, afterIqama.findViewById(R.id.widget_day_maghrib_progress).getVisibility());
        assertEquals(View.GONE, afterIqama.findViewById(R.id.widget_day_asr_countdown).getVisibility());
        Chronometer nextElapsed = afterIqama.findViewById(R.id.widget_day_maghrib_countdown);
        assertEquals(View.VISIBLE, nextElapsed.getVisibility());
        assertEquals(afterIqama.findViewById(R.id.widget_day_maghrib_progress).getParent(), nextElapsed.getParent().getParent());
        assertEquals(java.time.Duration.between(iqama, after.until).toMillis(),
                nextElapsed.getBase() - SystemClock.elapsedRealtime(), 2_000);

        Instant afterIsha = times.get(PrayerEngine.Prayer.ISHA).toInstant().plusSeconds(1200);
        var tomorrow = PrayerStatusWindow.forWidget(settings, afterIsha);
        assertEquals(PrayerEngine.Prayer.FAJR, tomorrow.slot.prayer);
        assertEquals(date.plusDays(1), tomorrow.slot.date);
        View nextDay = PrayerDayWidget.render(context, settings, afterIsha, 220, 226, 711).apply(context, null);
        assertEquals(PrayerDayWidgetOptions.load(context, 711).gregorianLabel(settings, date.plusDays(1)),
                text(nextDay, R.id.widget_day_gregorian));
        assertTrue(highlighted(nextDay, R.id.widget_day_fajr));
    }

    @Test public void dayCountdownSharesTheRailCenterOnResizeAndDuringIqama() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.iqamaMinutes = 20;
        Instant adhan = settings.prayerTimes(LocalDate.of(2026, 12, 7)).get(PrayerEngine.Prayer.ASR).toInstant();
        var base = PrayerDayWidgetOptions.load(context, 720);
        View widget = null;
        for (boolean english : new boolean[]{false, true}) {
            settings.english = english;
            settings.save();
            for (int width : new int[]{124, 231, 480}) {
                boolean bold = width != 231;
                int font = width == 480 ? 36 : 13;
                var options = new PrayerDayWidgetOptions(base.palette(), base.fontSize(), false, "",
                        base.hijri(), base.gregorian(), 0, base.baseColor(), 14, 14, base.gregorianMonthFormat(),
                        base.hijriMonthFormat(), base.tapAction(), base.fontWeights(), 0, 4, font, bold);
                for (Instant at : new Instant[]{adhan.minusSeconds(2400), adhan.minusSeconds(900), adhan}) {
                    var views = PrayerDayWidget.render(context, settings, at, width, 360, 720, options);
                    if (widget == null) widget = views.apply(context, null);
                    else views.reapply(context, widget);
                    int w = new Ui(context).dp(width);
                    int h = new Ui(context).dp(360);
                    widget.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                    widget.layout(0, 0, w, h);
                    View rail = widget.findViewById(R.id.widget_day_asr_progress);
                    Chronometer counter = widget.findViewById(bold
                            ? R.id.widget_day_asr_countdown_bold : R.id.widget_day_asr_countdown);
                    View frame = (View) counter.getParent();
                    assertEquals(View.VISIBLE, counter.getVisibility());
                    assertEquals(english ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL,
                            widget.findViewById(R.id.widget_day_content).getLayoutDirection());
                    assertTrue(rail.getWidth() > 0);
                    assertEquals(rail.getWidth(), counter.getWidth());
                    assertEquals(rail.getLeft() + rail.getRight(),
                            frame.getLeft() * 2 + counter.getLeft() + counter.getRight());
                    assertEquals(rail.getBottom(), frame.getTop() + counter.getTop());
                    assertEquals(View.TEXT_ALIGNMENT_CENTER, counter.getTextAlignment());
                    assertEquals(at.equals(adhan), counter.getFormat() != null);
                }
            }
        }
    }

    @Test public void placedDayWidgetHasItsOwnNonWakingProgressSchedule() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        settings.iqamaMinutes = 20;
        settings.ongoingPrayer = false;
        Instant adhan = settings.prayerTimes(LocalDate.of(2026, 12, 7))
                .get(PrayerEngine.Prayer.DHUHR).toInstant();
        var alarms = Shadows.shadowOf(context.getSystemService(AlarmManager.class));
        PrayerWidget.scheduleDayProgress(context, settings, adhan);
        assertTrue(alarms.getScheduledAlarms().stream().noneMatch(alarm -> isWidgetProgress(alarm.operation)));

        Shadows.shadowOf(AppWidgetManager.getInstance(context)).createWidget(PrayerDayWidget.class, R.layout.prayer_day_widget);
        PrayerWidget.scheduleDayProgress(context, settings, adhan);
        AlertScheduler.scheduleStatusVisualUpdate(context, null);
        var updates = alarms.getScheduledAlarms().stream().filter(alarm -> isWidgetProgress(alarm.operation)).toList();
        assertEquals(1, updates.size());
        assertEquals(AlarmManager.RTC, updates.get(0).type);
        assertEquals(adhan.plusSeconds(120).toEpochMilli(), updates.get(0).getTriggerAtMs());
    }

    private static boolean isWidgetProgress(android.app.PendingIntent operation) {
        return AlertScheduler.ACTION_WIDGET_VISUAL.equals(Shadows.shadowOf(operation).getSavedIntent().getAction());
    }

    private static boolean highlighted(View widget, int id) {
        return ((ColorDrawable) widget.findViewById(id).getBackground()).getColor() != Color.TRANSPARENT;
    }

    private static View widget(Context context, AppSettings settings, Class<?> provider) {
        return PrayerWidget.views(context, provider, settings, SAMPLE).apply(context, null);
    }

    private static String text(View widget, int id) {
        return ((TextView) widget.findViewById(id)).getText().toString();
    }
}
