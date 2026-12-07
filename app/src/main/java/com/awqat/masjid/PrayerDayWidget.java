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
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;

public final class PrayerDayWidget extends PrayerWidget {
    private record Row(PrayerEngine.Prayer prayer, int view, int icon, int quietIcon, int label, int time,
                       String glyph) {}

    private record Hours(String[] names, String[] times) {}

    private record TextSizes(float prayer, float clock, float lunar, float solar, float title, float status) {}

    private static final Row[] ROWS = {
            new Row(PrayerEngine.Prayer.FAJR, R.id.widget_day_fajr, R.id.widget_day_fajr_icon,
                    R.id.widget_day_fajr_quiet_icon, R.id.widget_day_fajr_label,
                    R.id.widget_day_fajr_time, "sunrise"),
            new Row(PrayerEngine.Prayer.SUNRISE, R.id.widget_day_sunrise, R.id.widget_day_sunrise_icon,
                    0, R.id.widget_day_sunrise_label,
                    R.id.widget_day_sunrise_time, "sunrise"),
            new Row(PrayerEngine.Prayer.DHUHR, R.id.widget_day_dhuhr, R.id.widget_day_dhuhr_icon,
                    R.id.widget_day_dhuhr_quiet_icon, R.id.widget_day_dhuhr_label,
                    R.id.widget_day_dhuhr_time, "sun"),
            new Row(PrayerEngine.Prayer.ASR, R.id.widget_day_asr, R.id.widget_day_asr_icon,
                    R.id.widget_day_asr_quiet_icon, R.id.widget_day_asr_label,
                    R.id.widget_day_asr_time, "sun"),
            new Row(PrayerEngine.Prayer.MAGHRIB, R.id.widget_day_maghrib, R.id.widget_day_maghrib_icon,
                    R.id.widget_day_maghrib_quiet_icon, R.id.widget_day_maghrib_label,
                    R.id.widget_day_maghrib_time, "sunset"),
            new Row(PrayerEngine.Prayer.ISHA, R.id.widget_day_isha, R.id.widget_day_isha_icon,
                    R.id.widget_day_isha_quiet_icon, R.id.widget_day_isha_label,
                    R.id.widget_day_isha_time, "moon")
    };
    private static final int BACKGROUND_PIXELS = 112;
    private static final int CORNER_RADIUS_DP = 21;
    private static final int ICON_DP = 14;
    private static final int PRAYER_GLYPH_MIN_WIDTH_DP = 178;

    static RemoteViews render(Context context, AppSettings settings, Instant now, int widthDp, int heightDp,
                              int widgetId) {
        PrayerDayWidgetOptions options = PrayerDayWidgetOptions.load(context, widgetId);
        PrayerDayWidgetOptions.Appearance palette = options.appearance();
        Context labels = L10n.localized(context);
        PrayerStatusWindow window = PrayerStatusWindow.forWidget(settings, now);
        LocalDate date = window == null ? now.atZone(settings.zone()).toLocalDate() : window.slot.date;
        String hijri = options.hijriLabel(settings, HijriEngine.date(date, settings.calendar, settings.hijriAdjustment));
        String gregorian = options.gregorianLabel(settings, date);
        Hours hours = prayerHours(settings, date);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.prayer_day_widget);
        views.setInt(R.id.widget_day_content, "setLayoutDirection", L10n.layout());
        views.setImageViewBitmap(R.id.widget_day_background, background(options.backgroundColor(), widthDp, heightDp));

        boolean showPrayerGlyphs = widthDp >= PRAYER_GLYPH_MIN_WIDTH_DP;
        TextSizes sizes = sizeText(context, options, hours, hijri, gregorian, widthDp, heightDp, showPrayerGlyphs);
        setText(views, R.id.widget_day_hijri, hijri, palette.title(), sizes.lunar);
        setText(views, R.id.widget_day_gregorian, gregorian, palette.secondary(), sizes.solar);
        views.setViewVisibility(R.id.widget_day_hijri, options.hijri().visible() ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_day_gregorian, options.gregorian().visible() ? View.VISIBLE : View.GONE);
        setText(views, R.id.widget_day_title, options.customTitle(), palette.title(), sizes.title);
        views.setViewVisibility(R.id.widget_day_title, options.hasVisibleTitle() ? View.VISIBLE : View.GONE);

        Ui ui = new Ui(context);
        boolean light = palette.light();
        boolean legacy = options.usesLegacyColors();
        String quietOn = labels.getString(R.string.prayer_quiet_shortcut_on);
        String quietOff = labels.getString(R.string.prayer_quiet_shortcut_off);
        float backdropOpacity = options.backgroundOpacity() / (float) PrayerDayWidgetOptions.MAX_OPACITY;
        int activeTint = (Math.round(31 * backdropOpacity) << 24) | (palette.accent() & 0xFFFFFF);
        int activeBackground = PrayerDayWidgetOptions.blend(palette.background(), palette.accent(),
                Math.round(12 * backdropOpacity));
        Bitmap quiet = silenceIcon(context, ui, true, light, palette.background(), activeBackground);
        Bitmap audible = silenceIcon(context, ui, false, light, palette.background(), activeBackground);
        int activeText = legacy ? palette.accent() : PrayerDayWidgetOptions.accessibleText(activeBackground, palette.accent());
        Paint clockPaint = textPaint(context, sizes.clock, false, true);
        for (int index = 0; index < ROWS.length; index++) {
            Row row = ROWS[index];
            boolean active = window != null && window.slot.prayer == row.prayer;
            String name = hours.names[index];
            String clock = hours.times[index];
            int foreground = active && backdropOpacity > .5f ? activeText : palette.text();
            views.setInt(row.view, "setBackgroundColor", active ? activeTint : Color.TRANSPARENT);
            views.setViewVisibility(row.icon, showPrayerGlyphs ? View.VISIBLE : View.GONE);
            if (showPrayerGlyphs) views.setImageViewBitmap(row.icon, icon(ui, row.glyph, active ? activeText : palette.secondary()));
            setText(views, row.label, name, foreground, sizes.prayer);
            setText(views, row.time, clock, foreground, sizes.clock);
            views.setInt(row.time, "setMinWidth", (int) Math.ceil(clockPaint.measureText(clock)) + ui.dp(3));
            String spoken = name + " " + clock;
            if (active) {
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

        renderStatus(context, labels, views, window, now, palette, legacy, sizes.status);
        views.setOnClickPendingIntent(R.id.widget_day_root, options.tapAction() == PrayerDayWidgetOptions.TapAction.NONE
                ? null : settingsLink(context, widgetId));
        return views;
    }

    private static PendingIntent settingsLink(Context context, int widgetId) {
        Intent settingsIntent = new Intent(context, PrayerDayWidgetSettingsActivity.class)
                .setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        return PendingIntent.getActivity(context, widgetId, settingsIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Hours prayerHours(AppSettings settings, LocalDate date) {
        Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(date);
        String[] names = new String[ROWS.length];
        String[] clocks = new String[ROWS.length];
        for (int index = 0; index < ROWS.length; index++) {
            PrayerEngine.Prayer prayer = ROWS[index].prayer;
            ZonedDateTime at = times.get(prayer);
            names[index] = tr(prayer.label);
            clocks[index] = at == null ? "—" : ClockFormat.time(settings, at);
        }
        return new Hours(names, clocks);
    }

    private static TextSizes sizeText(Context context, PrayerDayWidgetOptions options, Hours hours, String hijri,
                                      String gregorian, int widthDp, int heightDp, boolean showPrayerGlyphs) {
        boolean compact = widthDp < 200 || heightDp < 200;
        boolean midsize = !compact && (widthDp < 250 || heightDp < 260);
        float dateBase = compact ? 10 : midsize ? 11 : 13;
        float prayer = (compact ? 11 : midsize ? 12 : 14) * PrayerDayWidgetOptions.textScale(options.prayerNameSize());
        float clock = (compact ? 11 : midsize ? 12 : 15) * PrayerDayWidgetOptions.textScale(options.prayerTimeSize());
        float lunar = dateBase * PrayerDayWidgetOptions.textScale(options.hijri().textSize());
        float solar = dateBase * PrayerDayWidgetOptions.textScale(options.gregorian().textSize());
        float title = compact ? 11 : 15;
        float status = compact ? 11 : 13;
        float density = context.getResources().getDisplayMetrics().density;
        float rowWidth = maxWidth(textPaint(context, prayer, true, false), hours.names)
                + maxWidth(textPaint(context, clock, false, true), hours.times);
        float contentWidth = (widthDp - 16) * density;
        float fixedRowWidth = (27 + (showPrayerGlyphs ? 18 : 0)) * density;
        float rowFit = Math.min(1, Math.max(1, contentWidth - fixedRowWidth) / rowWidth);
        prayer *= rowFit;
        clock *= rowFit;
        lunar *= Math.min(1, contentWidth / textPaint(context, lunar, true, false).measureText(hijri));
        solar *= Math.min(1, contentWidth / textPaint(context, solar, false, false).measureText(gregorian));
        if (options.hijri().visible() && options.gregorian().visible()
                && options.hijri().textSize() == options.gregorian().textSize()) {
            lunar = Math.min(lunar, solar);
            solar = lunar;
        }

        float totalText = ROWS.length * Math.max(sp(context, prayer), sp(context, clock)) + sp(context, status);
        if (options.hijri().visible()) totalText += sp(context, lunar);
        if (options.gregorian().visible()) totalText += sp(context, solar);
        if (options.hasVisibleTitle()) totalText += sp(context, title);
        // Account for line metrics and the fixed header and progress margins.
        float heightFit = Math.min(1, Math.max(1, heightDp - 23) * density / (totalText * 1.18f));
        return new TextSizes(prayer * heightFit, clock * heightFit, lunar * heightFit, solar * heightFit,
                title * heightFit, status * heightFit);
    }

    private static float maxWidth(Paint paint, String[] texts) {
        float width = 0;
        for (String text : texts) width = Math.max(width, paint.measureText(text));
        return width;
    }

    private static Paint textPaint(Context context, float size, boolean bold, boolean clock) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create(clock ? "sans-serif-medium" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        if (clock) paint.setFontFeatureSettings("tnum");
        paint.setTextSize(sp(context, size));
        return paint;
    }

    private static float sp(Context context, float size) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, context.getResources().getDisplayMetrics());
    }

    private static void renderStatus(Context context, Context labels, RemoteViews views, PrayerStatusWindow window,
                                     Instant now, PrayerDayWidgetOptions.Appearance palette, boolean legacy, float size) {
        views.setViewVisibility(R.id.widget_day_status, window == null ? View.GONE : View.VISIBLE);
        if (window == null) {
            views.setChronometer(R.id.widget_day_countdown, SystemClock.elapsedRealtime(), null, false);
            return;
        }
        boolean light = palette.light();
        int color = phaseColor(context, window, light);
        int track = legacy ? PrayerDayWidgetOptions.blend(palette.background(), palette.secondary(), light ? 16 : 12)
                : (light ? 0xFFF3F1EE : 0xFF262529);
        views.setImageViewBitmap(R.id.widget_day_progress, PrayerProgressBar.render(window.progress, color, track, false));
        views.setViewVisibility(R.id.widget_day_phase, window.iqama ? View.VISIBLE : View.GONE);
        int timerColor = window.iqama ? PrayerDayWidgetOptions.accessibleText(palette.background(), color) : palette.text();
        setText(views, R.id.widget_day_phase, labels.getString(R.string.widget_day_phase_iqama), timerColor, size);
        views.setTextColor(R.id.widget_day_countdown, timerColor);
        views.setTextViewTextSize(R.id.widget_day_countdown, TypedValue.COMPLEX_UNIT_SP, size);
        long timeLeft = Math.max(0, Duration.between(now, window.until).toMillis());
        views.setChronometerCountDown(R.id.widget_day_countdown, true);
        views.setChronometer(R.id.widget_day_countdown, SystemClock.elapsedRealtime() + timeLeft, null, true);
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
