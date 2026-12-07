package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;

public final class PrayerDayWidget extends PrayerWidget {
    private record Row(PrayerEngine.Prayer prayer, int view, int icon, int quietIcon, int label, int progress, int time,
                       String glyph) {}

    private static final Row[] ROWS = {
            new Row(PrayerEngine.Prayer.FAJR, R.id.widget_day_fajr, R.id.widget_day_fajr_icon,
                    R.id.widget_day_fajr_quiet_icon, R.id.widget_day_fajr_label, R.id.widget_day_fajr_progress,
                    R.id.widget_day_fajr_time, "sunrise"),
            new Row(PrayerEngine.Prayer.SUNRISE, R.id.widget_day_sunrise, R.id.widget_day_sunrise_icon,
                    0, R.id.widget_day_sunrise_label, R.id.widget_day_sunrise_progress,
                    R.id.widget_day_sunrise_time, "sunrise"),
            new Row(PrayerEngine.Prayer.DHUHR, R.id.widget_day_dhuhr, R.id.widget_day_dhuhr_icon,
                    R.id.widget_day_dhuhr_quiet_icon, R.id.widget_day_dhuhr_label, R.id.widget_day_dhuhr_progress,
                    R.id.widget_day_dhuhr_time, "sun"),
            new Row(PrayerEngine.Prayer.ASR, R.id.widget_day_asr, R.id.widget_day_asr_icon,
                    R.id.widget_day_asr_quiet_icon, R.id.widget_day_asr_label, R.id.widget_day_asr_progress,
                    R.id.widget_day_asr_time, "sun"),
            new Row(PrayerEngine.Prayer.MAGHRIB, R.id.widget_day_maghrib, R.id.widget_day_maghrib_icon,
                    R.id.widget_day_maghrib_quiet_icon, R.id.widget_day_maghrib_label, R.id.widget_day_maghrib_progress,
                    R.id.widget_day_maghrib_time, "sunset"),
            new Row(PrayerEngine.Prayer.ISHA, R.id.widget_day_isha, R.id.widget_day_isha_icon,
                    R.id.widget_day_isha_quiet_icon, R.id.widget_day_isha_label, R.id.widget_day_isha_progress,
                    R.id.widget_day_isha_time, "moon")
    };
    private static final int BACKGROUND_PIXELS = 112;
    private static final int CORNER_RADIUS_DP = 21;
    private static final int ICON_DP = 18;

    static RemoteViews render(Context context, AppSettings settings, Instant now, int widthDp, int heightDp,
                              int widgetId) {
        PrayerDayWidgetOptions options = PrayerDayWidgetOptions.load(context, widgetId);
        PrayerDayWidgetOptions.Appearance palette = options.appearance();
        Context labels = L10n.localized(context);
        PrayerStatusWindow window = PrayerStatusWindow.forWidget(settings, now);
        LocalDate date = window == null ? now.atZone(settings.zone()).toLocalDate() : window.slot.date;
        HijriEngine.Date hijri = HijriEngine.date(date, settings.calendar, settings.hijriAdjustment);
        Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(date);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.prayer_day_widget);
        views.setInt(R.id.widget_day_content, "setLayoutDirection", L10n.layout());
        views.setImageViewBitmap(R.id.widget_day_background, background(options.backgroundColor(), widthDp, heightDp));

        boolean compact = heightDp < 280 || widthDp < 250;
        float systemScale = context.getResources().getConfiguration().fontScale;
        boolean tightRows = heightDp / systemScale < 180;
        float scale = options.fontSize().scale;
        float dateSize = compact ? 11 : 13;
        setText(views, R.id.widget_day_hijri, DisplayFormat.hijriLabel(hijri), palette.title(),
                dateSize * options.hijri().size().scale);
        setText(views, R.id.widget_day_gregorian, PrayerWidget.gregorianDate(settings, date), palette.secondary(),
                dateSize * options.gregorian().size().scale);
        views.setViewVisibility(R.id.widget_day_hijri, options.hijri().visible() ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_day_gregorian, options.gregorian().visible() ? View.VISIBLE : View.GONE);
        setText(views, R.id.widget_day_title, options.customTitle(), palette.title(),
                (tightRows ? 11 : compact ? 12 : 15) * scale);
        views.setViewVisibility(R.id.widget_day_title, options.hasVisibleTitle() ? View.VISIBLE : View.GONE);

        Ui ui = new Ui(context);
        boolean light = palette.light();
        boolean legacy = options.usesLegacyColors();
        String quietOn = labels.getString(R.string.prayer_quiet_shortcut_on);
        String quietOff = labels.getString(R.string.prayer_quiet_shortcut_off);
        int opacity = 12 + 12 * options.transparency() / 100;
        int activeTint = (Math.round(opacity * 2.55f) << 24) | (palette.accent() & 0xFFFFFF);
        int activeBackground = PrayerDayWidgetOptions.blend(palette.background(), palette.accent(), opacity);
        Bitmap quiet = silenceIcon(context, ui, true, light, palette.background(), activeBackground);
        Bitmap audible = silenceIcon(context, ui, false, light, palette.background(), activeBackground);
        int activeText = legacy ? palette.accent() : PrayerDayWidgetOptions.accessibleText(activeBackground, palette.accent());
        int track = legacy ? PrayerDayWidgetOptions.blend(activeBackground, palette.secondary(), light ? 12 : 8)
                : (light ? 0xFFF3F1EE : 0xFF262529);
        float clockSize = (tightRows ? 10.5f : compact ? 12 : 15) * scale;
        Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        clockPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        clockPaint.setFontFeatureSettings("tnum");
        clockPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, clockSize,
                context.getResources().getDisplayMetrics()));
        Bitmap progress = window == null ? null
                : PrayerProgressBar.render(window.progress, phaseColor(context, window, light), track, !settings.english);
        for (Row row : ROWS) {
            boolean active = window != null && window.slot.prayer == row.prayer;
            ZonedDateTime at = times.get(row.prayer);
            String name = tr(row.prayer.label);
            String clock = at == null ? "—" : ClockFormat.time(settings, at);
            int foreground = active && options.transparency() < 50 ? activeText : palette.text();
            views.setInt(row.view, "setBackgroundColor", active ? activeTint : Color.TRANSPARENT);
            views.setImageViewBitmap(row.icon, icon(ui, row.glyph, active ? activeText : palette.secondary()));
            setText(views, row.label, name, foreground, (tightRows ? 10.5f : compact ? 12 : 14) * scale);
            setText(views, row.time, clock, foreground, clockSize);
            views.setInt(row.time, "setMinWidth", (int) Math.ceil(clockPaint.measureText(clock)) + ui.dp(4));
            views.setViewVisibility(row.progress, active ? View.VISIBLE : View.INVISIBLE);
            String spoken = name + " " + clock;
            if (active) {
                views.setImageViewBitmap(row.progress, progress);
                if (window.iqama) {
                    spoken += ". " + tr("الإقامة القادمة") + " " + ClockFormat.time(settings, window.until.atZone(settings.zone()));
                } else spoken = labels.getString(R.string.status_next_prayer) + ": " + spoken;
            }
            if (row.quietIcon != 0) {
                boolean silence = settings.quietFor(row.prayer);
                views.setImageViewBitmap(row.quietIcon, silence ? quiet : audible);
                spoken += ". " + (silence ? quietOn : quietOff);
            }
            views.setContentDescription(row.view, spoken);
        }

        Intent settingsIntent = new Intent(context, PrayerDayWidgetSettingsActivity.class)
                .setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        PendingIntent open = PendingIntent.getActivity(context, widgetId, settingsIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        views.setOnClickPendingIntent(R.id.widget_day_root, open);
        return views;
    }

    private static void setText(RemoteViews views, int id, String text, int color, float size) {
        views.setTextViewText(id, text);
        views.setTextColor(id, color);
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size);
    }

    private static Bitmap background(int color, int widthDp, int heightDp) {
        Bitmap bitmap = Bitmap.createBitmap(BACKGROUND_PIXELS, BACKGROUND_PIXELS, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        float rx = (float) BACKGROUND_PIXELS * CORNER_RADIUS_DP / Math.max(widthDp, CORNER_RADIUS_DP * 2);
        float ry = (float) BACKGROUND_PIXELS * CORNER_RADIUS_DP / Math.max(heightDp, CORNER_RADIUS_DP * 2);
        new Canvas(bitmap).drawRoundRect(0, 0, BACKGROUND_PIXELS, BACKGROUND_PIXELS, rx, ry, paint);
        return bitmap;
    }

    private static Bitmap icon(Ui ui, String glyph, int color) {
        return icon(ui, glyph, color, 0);
    }

    private static Bitmap silenceIcon(Context context, Ui ui, boolean muted, boolean light,
                                      int background, int activeBackground) {
        int color = context.getColor(muted ? (light ? R.color.prayer_quiet_icon_light : R.color.prayer_quiet_icon_dark)
                : (light ? R.color.accent_light : R.color.accent_dark));
        int backing = 0;
        if (Math.min(PrayerDayWidgetOptions.contrast(color, background),
                PrayerDayWidgetOptions.contrast(color, activeBackground)) < 3) {
            backing = light ? Color.WHITE : Color.BLACK;
        }
        return icon(ui, muted ? "speaker-muted" : "speaker", color, backing);
    }

    private static Bitmap icon(Ui ui, String glyph, int color, int backing) {
        int size = ui.dp(ICON_DP);
        int exact = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
        View symbol = ui.icon(glyph, color, ICON_DP);
        symbol.measure(exact, exact);
        symbol.layout(0, 0, size, size);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (backing != 0) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(backing);
            float radius = ui.dp(4);
            canvas.drawRoundRect(0, 0, size, size, radius, radius, paint);
        }
        symbol.draw(canvas);
        return bitmap;
    }

    private static int phaseColor(Context context, PrayerStatusWindow window, boolean light) {
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (light ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        Context colors = context.createConfigurationContext(config);
        return PrayerProgressBar.color(window, colors.getColor(R.color.status_bar_green),
                colors.getColor(R.color.status_bar_yellow), colors.getColor(R.color.status_bar_red));
    }

}
