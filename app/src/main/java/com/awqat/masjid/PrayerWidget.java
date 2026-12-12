package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;

public class PrayerWidget extends AppWidgetProvider {
    private enum Style { DAILY, COUNTDOWN, CLOCK, IQAMA, DATE, QIBLA }
    public static final class Countdown extends PrayerWidget {}
    public static final class Clock extends PrayerWidget {}
    public static final class Iqama extends PrayerWidget {}
    public static final class Date extends PrayerWidget {}
    public static final class Qibla extends PrayerWidget {}

    static final Class<?>[] PROVIDERS = {
        PrayerWidget.class, Countdown.class, Clock.class, Iqama.class, Date.class, Qibla.class, PrayerDayWidget.class
    };
    private static final int DEFAULT_HEIGHT_DP = 130;
    private static final int SHOW_TITLE_HEIGHT_DP = 134;
    private static final DateTimeFormatter NUMERIC_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final PrayerEngine.Prayer[] DAILY_PRAYERS = {
        PrayerEngine.Prayer.FAJR, PrayerEngine.Prayer.DHUHR, PrayerEngine.Prayer.ASR,
        PrayerEngine.Prayer.MAGHRIB, PrayerEngine.Prayer.ISHA
    };
    private static final int[] LABELS = {
        R.id.widget_fajr_label, R.id.widget_dhuhr_label, R.id.widget_asr_label,
        R.id.widget_maghrib_label, R.id.widget_isha_label
    };
    private static final int[] TIMES = {
        R.id.widget_fajr_time, R.id.widget_dhuhr_time, R.id.widget_asr_time,
        R.id.widget_maghrib_time, R.id.widget_isha_time
    };

    @Override public void onEnabled(Context context) {
        AlertScheduler.reschedule(context);
    }

    @Override public void onDisabled(Context context) {
        AlertScheduler.reschedule(context);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        if (ids.length == 0) return;
        AppSettings settings = new AppSettings(context);
        Instant now = Instant.now();
        update(context, manager, ids, getClass(), settings, now);
        if (getClass() == PrayerDayWidget.class) scheduleDayProgress(context, true, settings, now);
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        manager.updateAppWidget(id, widgetViews(context, getClass(), new AppSettings(context), Instant.now(), id, options));
    }

    @Override public void onRestored(Context context, int[] oldIds, int[] newIds) {
        if (oldIds == null || newIds == null || oldIds.length != newIds.length) return;
        // Read the entire batch first. A launcher can reuse an old ID for another widget.
        if (this instanceof PrayerDayWidget) {
            PrayerDayWidgetOptions[] options = new PrayerDayWidgetOptions[oldIds.length];
            for (int i = 0; i < oldIds.length; i++) options[i] = PrayerDayWidgetOptions.load(context, oldIds[i]);
            for (int id : oldIds) PrayerDayWidgetOptions.delete(context, id);
            for (int i = 0; i < newIds.length; i++) options[i].save(context, newIds[i]);
        } else {
            PrayerWidgetOptions[] options = new PrayerWidgetOptions[oldIds.length];
            for (int i = 0; i < oldIds.length; i++) options[i] = PrayerWidgetOptions.load(context, oldIds[i]);
            for (int id : oldIds) PrayerWidgetOptions.delete(context, id);
            for (int i = 0; i < newIds.length; i++) options[i].save(context, newIds[i]);
        }
    }

    @Override public void onDeleted(Context context, int[] ids) {
        for (int id : ids) {
            PrayerWidgetOptions.delete(context, id);
            if (getClass() == PrayerDayWidget.class) PrayerDayWidgetOptions.delete(context, id);
        }
    }

    static void updateDayWidget(Context context, int id) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        try {
            AppSettings settings = new AppSettings(context);
            Instant now = Instant.now();
            update(context, manager, new int[]{id}, PrayerDayWidget.class, settings, now);
            scheduleDayProgress(context, true, settings, now);
        } catch (SecurityException | IllegalStateException restricted) {
            Log.w("PrayerWidget", "Android did not accept the widget update", restricted);
        }
    }

    static void updateWidgetInstance(Context context, int id) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context.getApplicationContext());
        if (manager == null || id == AppWidgetManager.INVALID_APPWIDGET_ID) return;
        try {
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
            if (info == null || info.provider == null) return;
            Class<?> provider = null;
            for (Class<?> candidate : PROVIDERS) {
                if (new ComponentName(context, candidate).equals(info.provider)) {
                    provider = candidate;
                    break;
                }
            }
            if (provider == null) return;
            AppSettings settings = new AppSettings(context);
            Instant now = Instant.now();
            update(context, manager, new int[]{id}, provider, settings, now);
            if (provider == PrayerDayWidget.class) scheduleDayProgress(context, true, settings, now);
        } catch (SecurityException | IllegalStateException restricted) {
            Log.w("PrayerWidget", "Android did not accept the widget settings", restricted);
        }
    }

    static String widgetLabel(Context context, ComponentName provider) {
        PackageManager packages = context.getPackageManager();
        try {
            CharSequence label = packages.getReceiverInfo(provider, 0).loadLabel(packages);
            if (label != null && label.length() > 0) return label.toString();
        } catch (PackageManager.NameNotFoundException | SecurityException unavailable) {
            Log.d("PrayerWidget", "The widget label is unavailable");
        }
        return context.getString(R.string.widget_settings_title);
    }

    static void refresh(Context context) {
        refresh(context, null, Instant.now());
    }

    static void refresh(Context context, AppSettings settings, Instant now) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        for (Class<?> provider : PROVIDERS) {
            int[] ids = widgetIds(context, manager, provider);
            if (ids.length == 0) continue;
            if (settings == null) settings = new AppSettings(context);
            try {
                update(context, manager, ids, provider, settings, now);
            } catch (SecurityException | IllegalStateException restricted) {
                Log.w("PrayerWidget", "Android did not accept the widget update", restricted);
            }
        }
    }

    static void scheduleDayProgress(Context context, AppSettings settings, Instant now) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        boolean placed = manager != null && widgetIds(context, manager, PrayerDayWidget.class).length > 0;
        scheduleDayProgress(context, placed, settings, now);
    }

    static void refreshDayProgress(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager == null ? new int[0] : widgetIds(context, manager, PrayerDayWidget.class);
        if (ids.length == 0) {
            AlertScheduler.scheduleWidgetVisualUpdate(context, null);
            return;
        }
        AppSettings settings = new AppSettings(context);
        Instant now = Instant.now();
        try {
            update(context, manager, ids, PrayerDayWidget.class, settings, now);
        } catch (SecurityException | IllegalStateException restricted) {
            Log.w("PrayerWidget", "Android did not accept the widget progress update", restricted);
        }
        scheduleDayProgress(context, true, settings, now);
    }

    private static void scheduleDayProgress(Context context, boolean placed, AppSettings settings, Instant now) {
        PrayerStatusWindow window = placed ? PrayerStatusWindow.forWidget(settings, now) : null;
        AlertScheduler.scheduleWidgetVisualUpdate(context, window == null ? null : window.nextVisualUpdate);
    }

    private static void update(Context context, AppWidgetManager manager, int[] ids, Class<?> provider,
                               AppSettings settings, Instant now) {
        for (int id : ids) {
            Bundle options = manager.getAppWidgetOptions(id);
            manager.updateAppWidget(id, widgetViews(context, provider, settings, now, id, options));
        }
    }

    private static RemoteViews widgetViews(Context context, Class<?> provider, AppSettings settings, Instant now,
                                           int id, Bundle options) {
        if (provider != PrayerDayWidget.class) {
            return views(context, provider, settings, now, height(options), PrayerWidgetOptions.load(context, id), id,
                    width(options));
        }
        if (Build.VERSION.SDK_INT >= 31 && options != null) {
            java.util.ArrayList<SizeF> sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (sizes != null && !sizes.isEmpty() && sizes.size() <= 16) {
                Map<SizeF, RemoteViews> layouts = new LinkedHashMap<>();
                for (SizeF size : sizes) {
                    if (size == null || !Float.isFinite(size.getWidth()) || !Float.isFinite(size.getHeight())
                            || size.getWidth() < 1 || size.getHeight() < 1 || layouts.containsKey(size)) continue;
                    layouts.put(size, PrayerDayWidget.render(context, settings, now,
                            Math.round(size.getWidth()), Math.round(size.getHeight()), id));
                }
                if (!layouts.isEmpty()) return new RemoteViews(layouts);
            }
        }
        int width = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        int height = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
        return PrayerDayWidget.render(context, settings, now, width > 0 ? width : 260, height > 0 ? height : 166, id);
    }

    private static int height(Bundle options) {
        int minHeight = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
        return minHeight > 0 ? minHeight : DEFAULT_HEIGHT_DP;
    }

    private static int width(Bundle options) {
        int minWidth = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        return minWidth > 0 ? minWidth : 260;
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
        if (provider == Qibla.class) return Style.QIBLA;
        return Style.DAILY;
    }

    static RemoteViews views(Context context, Class<?> provider, AppSettings settings, Instant now) {
        return views(context, provider, settings, now, DEFAULT_HEIGHT_DP);
    }

    static RemoteViews views(Context context, Class<?> provider, AppSettings settings, Instant now, int heightDp) {
        return views(context, provider, settings, now, heightDp, PrayerWidgetOptions.defaults(context),
                AppWidgetManager.INVALID_APPWIDGET_ID);
    }

    static RemoteViews views(Context context, Class<?> provider, AppSettings settings, Instant now, int heightDp,
                             PrayerWidgetOptions options, int widgetId) {
        return views(context, provider, settings, now, heightDp, options, widgetId, 260);
    }

    static RemoteViews views(Context context, Class<?> provider, AppSettings settings, Instant now, int heightDp,
                                     PrayerWidgetOptions options, int widgetId, int widthDp) {
        Style style = styleOf(provider);
        LocalDate date = now.atZone(settings.zone()).toLocalDate();
        HijriEngine.Date hijri = HijriEngine.date(date, settings.calendar, settings.hijriAdjustment);
        float fontScale = context.getResources().getConfiguration().fontScale;
        boolean shortWithLargeText = fontScale >= 1.3f && heightDp < 155;
        boolean compactFocus = style != Style.DAILY && (heightDp < SHOW_TITLE_HEIGHT_DP || shortWithLargeText);
        boolean veryShort = heightDp < 105;
        boolean showTitle = heightDp >= SHOW_TITLE_HEIGHT_DP && !shortWithLargeText;
        RemoteViews views = style == Style.DAILY
                ? dailyViews(context, settings, date, heightDp >= 120 && !shortWithLargeText)
                : focusViews(context, settings, style, now, showTitle);
        views.setImageViewBitmap(R.id.widget_background_overlay,
                overlayBackground(options.backgroundOverlay(), widthDp, heightDp));
        views.setInt(R.id.widget_root, "setBackgroundColor", Color.TRANSPARENT);
        int hijriSize = shortWithLargeText ? 13 : 14;
        int gregorianSize = shortWithLargeText ? 11 : 12;
        if (compactFocus) {
            hijriSize = veryShort ? 10 : 11;
            gregorianSize = veryShort ? 9 : 10;
            float clockSize = veryShort ? 13 : 15;
            views.setTextViewTextSize(R.id.widget_focus_value, TypedValue.COMPLEX_UNIT_SP, 11);
            views.setTextViewTextSize(R.id.widget_countdown, TypedValue.COMPLEX_UNIT_SP, clockSize);
            views.setTextViewTextSize(R.id.widget_clock, TypedValue.COMPLEX_UNIT_SP, clockSize);
            views.setTextViewTextSize(R.id.widget_focus_detail, TypedValue.COMPLEX_UNIT_SP, veryShort ? 9 : 10);
        }
        views.setTextViewTextSize(R.id.widget_hijri_date, TypedValue.COMPLEX_UNIT_SP, options.dateSize());
        views.setTextViewTextSize(R.id.widget_gregorian_date, TypedValue.COMPLEX_UNIT_SP, options.dateSize());
        views.setTextViewText(R.id.widget_hijri_date, DisplayFormat.hijriLabel(hijri));
        views.setTextViewText(R.id.widget_gregorian_date, gregorianDate(settings, date));
        views.setViewVisibility(R.id.widget_hijri_date, options.hijriVisible() ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_gregorian_date, options.gregorianVisible() ? View.VISIBLE : View.GONE);
        views.setInt(R.id.widget_content, "setLayoutDirection", L10n.layout());
        applyOptions(views, style, options, showTitle, heightDp,
                !shortWithLargeText && heightDp >= 120);
        applyWidgetColors(context, views, options);
        if (options.tapAction() == WidgetInteractionSettings.TapAction.SETTINGS) {
            Intent destination = new Intent(context, PrayerWidgetSettingsActivity.class)
                    .setAction(PrayerWidgetSettingsActivity.ACTION_EDIT_EXISTING);
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                destination.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
            }
            PendingIntent open = PendingIntent.getActivity(context, Math.max(0, widgetId), destination,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            views.setOnClickPendingIntent(R.id.widget_root, open);
        } else views.setOnClickPendingIntent(R.id.widget_root, null);
        return views;
    }

    private static void applyOptions(RemoteViews views, Style style, PrayerWidgetOptions options,
                                     boolean mayShowTitle, int heightDp, boolean mayShowCity) {
        if (style == Style.DAILY) {
            views.setViewVisibility(R.id.widget_city,
                    options.cityVisible() && mayShowCity ? View.VISIBLE : View.GONE);
            int[] rows = {R.id.widget_prayer_fajr, R.id.widget_prayer_dhuhr, R.id.widget_prayer_asr,
                    R.id.widget_prayer_maghrib, R.id.widget_prayer_isha};
            for (int row : rows) views.setViewVisibility(row,
                    options.prayerNamesVisible() || options.prayerTimesVisible() ? View.VISIBLE : View.GONE);
            int[] labels = {R.id.widget_fajr_label, R.id.widget_dhuhr_label, R.id.widget_asr_label,
                    R.id.widget_maghrib_label, R.id.widget_isha_label};
            int[] times = {R.id.widget_fajr_time, R.id.widget_dhuhr_time, R.id.widget_asr_time,
                    R.id.widget_maghrib_time, R.id.widget_isha_time};
            for (int id : labels) {
                views.setViewVisibility(id, options.prayerNamesVisible() ? View.VISIBLE : View.GONE);
                views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, options.prayerNameSize());
            }
            for (int id : times) {
                views.setViewVisibility(id, options.prayerTimesVisible() ? View.VISIBLE : View.GONE);
                views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, options.prayerTimeSize());
            }
        } else {
            views.setViewVisibility(R.id.widget_focus_title,
                    options.titleVisible() && mayShowTitle ? View.VISIBLE : View.GONE);
            if (style == Style.QIBLA) views.setViewVisibility(R.id.widget_focus_value,
                    options.valueVisible() ? View.VISIBLE : View.GONE);
            views.setViewVisibility(R.id.widget_focus_detail,
                    options.detailVisible() ? View.VISIBLE : View.GONE);
            if (style == Style.CLOCK && !options.liveValueVisible())
                views.setViewVisibility(R.id.widget_clock, View.GONE);
            if ((style == Style.COUNTDOWN || style == Style.IQAMA) && !options.liveValueVisible())
                views.setViewVisibility(R.id.widget_countdown, View.GONE);
            views.setTextViewTextSize(R.id.widget_focus_title, TypedValue.COMPLEX_UNIT_SP, options.titleSize());
            views.setTextViewTextSize(R.id.widget_focus_value, TypedValue.COMPLEX_UNIT_SP, options.valueSize());
            views.setTextViewTextSize(R.id.widget_focus_detail, TypedValue.COMPLEX_UNIT_SP, options.detailSize());
            views.setTextViewTextSize(R.id.widget_clock, TypedValue.COMPLEX_UNIT_SP, options.valueSize());
            views.setTextViewTextSize(R.id.widget_countdown, TypedValue.COMPLEX_UNIT_SP, options.valueSize());
        }
    }

    private static void applyWidgetColors(Context context, RemoteViews views, PrayerWidgetOptions options) {
        int background = options.effectiveBackground();
        int title = PrayerDayWidgetOptions.accessibleText(background, context.getColor(R.color.accent_dark));
        int primary = PrayerDayWidgetOptions.accessibleText(background, Color.WHITE);
        int detail = PrayerDayWidgetOptions.accessibleText(background, context.getColor(R.color.panel_silver_text));
        views.setTextColor(R.id.widget_hijri_date, title);
        views.setTextColor(R.id.widget_gregorian_date, detail);
        views.setTextColor(R.id.widget_city, detail);
        views.setTextColor(R.id.widget_focus_title, title);
        views.setTextColor(R.id.widget_focus_value, title);
        views.setTextColor(R.id.widget_focus_detail, detail);
        views.setTextColor(R.id.widget_clock, primary);
        views.setTextColor(R.id.widget_countdown, primary);
        for (int id : new int[]{R.id.widget_fajr_label, R.id.widget_dhuhr_label, R.id.widget_asr_label,
                R.id.widget_maghrib_label, R.id.widget_isha_label}) views.setTextColor(id, detail);
        for (int id : new int[]{R.id.widget_fajr_time, R.id.widget_dhuhr_time, R.id.widget_asr_time,
                R.id.widget_maghrib_time, R.id.widget_isha_time}) views.setTextColor(id, primary);
    }

    private static android.graphics.Bitmap overlayBackground(int color, int widthDp, int heightDp) {
        int size = 112;
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        float radiusX = size * 21f / Math.max(widthDp, 42);
        float radiusY = size * 21f / Math.max(heightDp, 42);
        new android.graphics.Canvas(bitmap).drawRoundRect(0, 0, size, size, radiusX, radiusY, paint);
        return bitmap;
    }

    static String gregorianDate(AppSettings settings, LocalDate date) {
        DateTimeFormatter format = settings.widgetGregorianMonthName
                ? DateTimeFormatter.ofPattern("d MMMM uuuu", L10n.locale()) : NUMERIC_DATE;
        String label = DisplayFormat.digits(date.format(format), settings.numberStyle);
        return !settings.english && !settings.widgetGregorianMonthName ? "\u2066" + label + "\u2069" : label;
    }

    private static RemoteViews dailyViews(Context context, AppSettings settings, LocalDate date, boolean showCity) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.prayer_widget);
        views.setTextViewText(R.id.widget_city, L10n.city(settings.city));
        views.setViewVisibility(R.id.widget_city, showCity ? View.VISIBLE : View.GONE);
        Map<PrayerEngine.Prayer, ZonedDateTime> today = settings.prayerTimes(date);
        for (int index = 0; index < DAILY_PRAYERS.length; index++) {
            PrayerEngine.Prayer prayer = DAILY_PRAYERS[index];
            String label = tr(prayer.label(date));
            ZonedDateTime time = today.get(prayer);
            String clock = time == null ? "—" : ClockFormat.time(settings, time);
            views.setTextViewText(LABELS[index], label);
            views.setTextViewText(TIMES[index], clock.replace('\u00a0', ' '));
            views.setContentDescription(TIMES[index], label + " " + clock);
        }
        return views;
    }

    private static RemoteViews focusViews(Context context, AppSettings settings, Style style,
                                         Instant now, boolean showTitle) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.prayer_focus_widget);
        if (style == Style.QIBLA) {
            Context labels = L10n.localized(context);
            double direction = QiblaBearing.from(settings.latitude, settings.longitude);
            String bearing = Double.isFinite(direction)
                    ? DisplayFormat.digits(Long.toString(Math.round(direction) % 360), settings.numberStyle) + "°" : "—";
            views.setTextViewText(R.id.widget_focus_value, labels.getString(R.string.widget_qibla_bearing, bearing));
            views.setViewVisibility(R.id.widget_focus_value, View.VISIBLE);
            views.setTextViewText(R.id.widget_focus_title, tr("القبلة"));
            views.setViewVisibility(R.id.widget_focus_title, showTitle ? View.VISIBLE : View.GONE);
            views.setTextViewText(R.id.widget_focus_detail, L10n.city(settings.city));
            views.setContentDescription(R.id.widget_focus_value, labels.getString(R.string.widget_qibla_bearing_a11y, bearing));
            return views;
        }
        boolean iqama = style == Style.IQAMA;
        PrayerExtras.Slot next = PrayerExtras.next(settings, now, iqama, null);
        String label = iqama ? tr("الإقامة القادمة") : tr("الصلاة القادمة");
        views.setTextViewText(R.id.widget_focus_title, style == Style.CLOCK ? tr("ساعة الهاتف") : label);
        views.setViewVisibility(R.id.widget_focus_title, showTitle ? View.VISIBLE : View.GONE);
        String detail = next == null ? "—" : tr(next.prayer.label(next.date)) + "  ·  " + ClockFormat.time(settings, next.at);
        views.setTextViewText(R.id.widget_focus_detail, detail);
        views.setContentDescription(R.id.widget_focus_detail, label + "  " + detail);
        boolean showCountdown = (style == Style.COUNTDOWN || style == Style.IQAMA) && next != null;
        views.setViewVisibility(R.id.widget_clock, style == Style.CLOCK ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_countdown, showCountdown ? View.VISIBLE : View.GONE);
        if (style == Style.DATE) return views;
        if (style == Style.CLOCK) {
            String pattern = settings.use24Hour ? "HH:mm" : "h:mm\u00a0a";
            views.setCharSequence(R.id.widget_clock, "setFormat12Hour", pattern);
            views.setCharSequence(R.id.widget_clock, "setFormat24Hour", pattern);
        } else if (showCountdown) {
            long millis = next.at.toInstant().toEpochMilli() - now.toEpochMilli();
            views.setChronometerCountDown(R.id.widget_countdown, true);
            views.setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime() + millis, null, true);
        } else {
            views.setChronometer(R.id.widget_countdown, SystemClock.elapsedRealtime(), null, false);
        }
        return views;
    }
}
