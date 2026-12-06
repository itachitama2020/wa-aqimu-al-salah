package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;

public class PrayerWidget extends AppWidgetProvider {
    private enum Style { DAILY, COUNTDOWN, CLOCK, IQAMA, DATE }
    public static final class Countdown extends PrayerWidget {}
    public static final class Clock extends PrayerWidget {}
    public static final class Iqama extends PrayerWidget {}
    public static final class Date extends PrayerWidget {}

    private static final Class<?>[] PROVIDERS = {
        PrayerWidget.class, Countdown.class, Clock.class, Iqama.class, Date.class
    };

    @Override public void onEnabled(Context context) {
        AlertScheduler.reschedule(context);
    }

    @Override public void onDisabled(Context context) {
        AlertScheduler.reschedule(context);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        if (ids.length == 0) return;
        manager.updateAppWidget(ids, views(context, styleOf(getClass()), new AppSettings(context)));
    }

    static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        AppSettings settings = null;
        for (Class<?> provider : PROVIDERS) {
            int[] ids = widgetIds(context, manager, provider);
            if (ids.length == 0) continue;
            if (settings == null) settings = new AppSettings(context);
            try {
                manager.updateAppWidget(ids, views(context, styleOf(provider), settings));
            } catch (SecurityException | IllegalStateException restricted) {
                Log.w("PrayerWidget", "Android did not accept the widget update", restricted);
            }
        }
    }

    static boolean hasChangingWidgets(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return false;
        for (Class<?> provider : PROVIDERS) {
            if (widgetIds(context, manager, provider).length > 0) return true;
        }
        return false;
    }

    private static int[] widgetIds(Context context, AppWidgetManager manager, Class<?> provider) {
        try {
            return manager.getAppWidgetIds(new ComponentName(context, provider));
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.w("PrayerWidget", "Android widget state is unavailable", unavailable);
            return new int[0];
        }
    }

    private static Style styleOf(Class<?> provider) {
        if (provider == Countdown.class) return Style.COUNTDOWN;
        if (provider == Clock.class) return Style.CLOCK;
        if (provider == Iqama.class) return Style.IQAMA;
        if (provider == Date.class) return Style.DATE;
        return Style.DAILY;
    }

    private static RemoteViews views(Context context, Style style, AppSettings settings) {
        LocalDate date = LocalDate.now(settings.zone());
        HijriEngine.Date hijri = HijriEngine.date(date, settings.calendar, settings.hijriAdjustment);
        RemoteViews views;
        if (style == Style.DAILY) {
            Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(date);
            views = new RemoteViews(context.getPackageName(), R.layout.prayer_widget);
            views.setTextViewText(R.id.widget_header, tr("أوقات الصلاة  •  ") + L10n.city(settings.city));
            views.setTextViewText(R.id.widget_date, DisplayFormat.hijriLabel(hijri));
            views.setTextViewText(R.id.widget_morning, line(settings, times,
                PrayerEngine.Prayer.FAJR, PrayerEngine.Prayer.DHUHR, PrayerEngine.Prayer.ASR));
            views.setTextViewText(R.id.widget_evening, line(settings, times,
                PrayerEngine.Prayer.MAGHRIB, PrayerEngine.Prayer.ISHA));
        } else {
            views = focusViews(context, settings, style, date, hijri);
        }
        views.setInt(R.id.widget_root, "setLayoutDirection", L10n.layout());
        PendingIntent open = PendingIntent.getActivity(context, 3,
            new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        views.setOnClickPendingIntent(R.id.widget_root, open);
        return views;
    }

    private static RemoteViews focusViews(Context context, AppSettings settings, Style style,
                                         LocalDate date, HijriEngine.Date hijri) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.prayer_focus_widget);
        if (style == Style.DATE) {
            views.setTextViewText(R.id.widget_focus_title, tr("التقويم الهجري"));
            views.setTextViewText(R.id.widget_focus_value, DisplayFormat.hijriLabel(hijri));
            views.setTextViewText(R.id.widget_focus_detail, DisplayFormat.gregorianLabel(date));
            return views;
        }
        Instant now = Instant.now();
        boolean iqama = style == Style.IQAMA;
        PrayerExtras.Slot next = PrayerExtras.next(settings, now, iqama, null);
        views.setTextViewText(R.id.widget_focus_title, iqama ? tr("الإقامة القادمة") :
            style == Style.CLOCK ? tr("ساعة الهاتف") : tr("الصلاة القادمة"));
        views.setTextViewText(R.id.widget_focus_detail, next == null ? "—"
            : tr(next.prayer.label) + "  ·  " + ClockFormat.time(settings, next.at) + "  ·  " + L10n.city(settings.city));
        if (style == Style.CLOCK) {
            views.setViewVisibility(R.id.widget_focus_value, View.GONE);
            views.setViewVisibility(R.id.widget_clock, View.VISIBLE);
            String pattern = settings.use24Hour ? "HH:mm" : "h:mm\u00a0a";
            views.setCharSequence(R.id.widget_clock, "setFormat12Hour", pattern);
            views.setCharSequence(R.id.widget_clock, "setFormat24Hour", pattern);
        } else if (next != null) {
            long millis = next.at.toInstant().toEpochMilli() - now.toEpochMilli();
            views.setViewVisibility(R.id.widget_focus_value, View.GONE);
            views.setViewVisibility(R.id.widget_countdown, View.VISIBLE);
            views.setChronometerCountDown(R.id.widget_countdown, true);
            views.setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime() + millis, null, true);
        } else {
            views.setTextViewText(R.id.widget_focus_value, "—");
        }
        return views;
    }

    private static String line(AppSettings settings, Map<PrayerEngine.Prayer, ZonedDateTime> times,
                               PrayerEngine.Prayer... prayers) {
        StringBuilder result = new StringBuilder();
        for (PrayerEngine.Prayer prayer : prayers) {
            if (result.length() != 0) result.append("  ·  ");
            ZonedDateTime time = times.get(prayer);
            result.append(tr(prayer.label)).append(' ').append(time == null ? "—" : ClockFormat.time(settings, time));
        }
        return result.toString();
    }
}
