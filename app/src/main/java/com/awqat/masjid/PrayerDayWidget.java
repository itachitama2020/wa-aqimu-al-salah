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
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.util.Size;
import android.view.View;
import android.widget.RemoteViews;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;

public final class PrayerDayWidget extends PrayerWidget {
    private record Row(PrayerEngine.Prayer prayer, int view, int icon, int quietIcon, int label, int time, int progress,
                       int countdown, int countdownBold, int railBalance) {}

    private record Hours(String[] names, String[] times) {}

    private record TextSizes(float prayer, float clock, float lunar, float solar, float title, float status,
                             int rowMinimum, int activeRowMinimum) {}


    private static final Row[] ROWS = {
            new Row(PrayerEngine.Prayer.FAJR, R.id.widget_day_fajr, R.id.widget_day_fajr_icon,
                    R.id.widget_day_fajr_quiet_icon, R.id.widget_day_fajr_label,
                    R.id.widget_day_fajr_time, R.id.widget_day_fajr_progress, R.id.widget_day_fajr_countdown,
                    R.id.widget_day_fajr_countdown_bold,
                    R.id.widget_day_fajr_rail_balance),
            new Row(PrayerEngine.Prayer.SUNRISE, R.id.widget_day_sunrise, R.id.widget_day_sunrise_icon,
                    0, R.id.widget_day_sunrise_label,
                    R.id.widget_day_sunrise_time, R.id.widget_day_sunrise_progress, R.id.widget_day_sunrise_countdown,
                    R.id.widget_day_sunrise_countdown_bold, R.id.widget_day_sunrise_rail_balance),
            new Row(PrayerEngine.Prayer.DHUHR, R.id.widget_day_dhuhr, R.id.widget_day_dhuhr_icon,
                    R.id.widget_day_dhuhr_quiet_icon, R.id.widget_day_dhuhr_label,
                    R.id.widget_day_dhuhr_time, R.id.widget_day_dhuhr_progress, R.id.widget_day_dhuhr_countdown,
                    R.id.widget_day_dhuhr_countdown_bold, R.id.widget_day_dhuhr_rail_balance),
            new Row(PrayerEngine.Prayer.ASR, R.id.widget_day_asr, R.id.widget_day_asr_icon,
                    R.id.widget_day_asr_quiet_icon, R.id.widget_day_asr_label,
                    R.id.widget_day_asr_time, R.id.widget_day_asr_progress, R.id.widget_day_asr_countdown,
                    R.id.widget_day_asr_countdown_bold, R.id.widget_day_asr_rail_balance),
            new Row(PrayerEngine.Prayer.MAGHRIB, R.id.widget_day_maghrib, R.id.widget_day_maghrib_icon,
                    R.id.widget_day_maghrib_quiet_icon, R.id.widget_day_maghrib_label,
                    R.id.widget_day_maghrib_time, R.id.widget_day_maghrib_progress, R.id.widget_day_maghrib_countdown,
                    R.id.widget_day_maghrib_countdown_bold, R.id.widget_day_maghrib_rail_balance),
            new Row(PrayerEngine.Prayer.ISHA, R.id.widget_day_isha, R.id.widget_day_isha_icon,
                    R.id.widget_day_isha_quiet_icon, R.id.widget_day_isha_label,
                    R.id.widget_day_isha_time, R.id.widget_day_isha_progress, R.id.widget_day_isha_countdown,
                    R.id.widget_day_isha_countdown_bold, R.id.widget_day_isha_rail_balance)
    };
    private static final int BACKGROUND_PIXELS = 112;
    private static final int CORNER_RADIUS_DP = 21;
    private static final float FRAME_STROKE_DP = 1.2f;
    private static final int ICON_DP = 14;
    private static final int PRAYER_GLYPH_MIN_WIDTH_DP = 178;
    private static final int MIN_ROW_CONTENT_WIDTH_DP = 112;

    static RemoteViews render(Context context, AppSettings settings, Instant now, int widthDp, int heightDp,
                              int widgetId) {
        return render(context, settings, now, widthDp, heightDp, widgetId, PrayerDayWidgetOptions.load(context, widgetId));
    }

    static RemoteViews render(Context context, AppSettings settings, Instant now, int widthDp, int heightDp,
                              int widgetId, PrayerDayWidgetOptions options) {
        return render(context, settings, now, widthDp, heightDp, widgetId, options, PrayerStatusWindow.forWidget(settings, now));
    }

    static RemoteViews render(Context context, AppSettings settings, Instant now, int widthDp, int heightDp,
                              int widgetId, PrayerDayWidgetOptions options, PrayerStatusWindow window) {
        PrayerDayWidgetOptions.Appearance palette = options.appearance();
        var weights = options.fontWeights();
        Context labels = L10n.localized(context);
        LocalDate date = window == null ? now.atZone(settings.zone()).toLocalDate() : window.slot.date;
        String hijri = options.hijriLabel(settings, HijriEngine.date(date, settings.calendar, settings.hijriAdjustment));
        String gregorian = options.gregorianLabel(settings, date);
        Hours hours = prayerHours(settings, date);
        Ui ui = new Ui(context);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.prayer_day_widget);
        views.setInt(R.id.widget_day_content, "setLayoutDirection", L10n.layout());
        views.setImageViewBitmap(R.id.widget_day_background, background(options.backgroundColor(), widthDp, heightDp));
        int marginDp = effectiveHorizontalMarginDp(options, widthDp);
        int horizontalMargin = ui.dp(marginDp);
        int verticalInset = context.getResources().getDimensionPixelSize(R.dimen.text_field_inset);
        views.setViewPadding(R.id.widget_day_content, horizontalMargin, verticalInset,
                horizontalMargin, verticalInset);

        int availableWidthDp = Math.max(0, widthDp - 2 * marginDp);
        boolean showPrayerGlyphs = availableWidthDp >= PRAYER_GLYPH_MIN_WIDTH_DP;
        boolean iqama = window != null && window.iqama;
        String countdownFormat = iqama ? labels.getString(R.string.widget_day_phase_iqama) + " %s" : null;
        TextSizes sizes = sizeText(context, options, heightDp, window != null);
        float density = context.getResources().getDisplayMetrics().density;
        int dateHeight = Math.round(Math.min(14, heightDp / 12f) * density);
        setText(views, R.id.widget_day_hijri, weighted(hijri, weights.hijri()), palette.title(), sizes.lunar);
        setText(views, R.id.widget_day_gregorian, weighted(gregorian, weights.gregorian()), palette.secondary(), sizes.solar);
        // includeFontPadding is declared by AwqatDayWidgetHeaderDate in XML; RemoteViews
        // does not allow this TextView method as a dynamic action.
        views.setViewPadding(R.id.widget_day_hijri, 0, 0, 0, 0);
        views.setViewPadding(R.id.widget_day_gregorian, 0, 0, 0, 0);
        views.setInt(R.id.widget_day_hijri, "setMinHeight", dateHeight);
        views.setInt(R.id.widget_day_gregorian, "setMinHeight", dateHeight);
        views.setViewVisibility(R.id.widget_day_hijri, options.hijri().visible() ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_day_gregorian, options.gregorian().visible() ? View.VISIBLE : View.GONE);
        setText(views, R.id.widget_day_title, options.customTitle(), palette.title(), sizes.title);
        views.setViewVisibility(R.id.widget_day_title, options.hasVisibleTitle() ? View.VISIBLE : View.GONE);

        boolean light = palette.light();
        boolean legacy = options.usesLegacyColors();
        String quietOn = labels.getString(R.string.prayer_quiet_shortcut_on);
        String quietOff = labels.getString(R.string.prayer_quiet_shortcut_off);
        float backdropOpacity = options.backgroundOpacity() / (float) PrayerDayWidgetOptions.MAX_OPACITY;
        int activeTint = (Math.round(31 * backdropOpacity) << 24) | (palette.accent() & 0xFFFFFF);
        int activeBackground = PrayerDayWidgetOptions.blend(palette.background(), palette.accent(),
                Math.round(12 * backdropOpacity));
        int activeText = legacy ? palette.accent() : PrayerDayWidgetOptions.accessibleText(activeBackground, palette.accent());
        int clockTextWidth = (int) Math.ceil(maxWidth(textPaint(context, sizes.clock, weights.times(), true), hours.times));
        int nameTextWidth = (int) Math.ceil(maxWidth(textPaint(context, sizes.prayer, weights.names(), false), hours.names));
        int columnBudget = Math.max(2, ui.dp(availableWidthDp
                - (showPrayerGlyphs ? 60 : 42)));
        int clockWidth = Math.min(clockTextWidth, Math.max(columnBudget / 2, columnBudget - nameTextWidth));
        int nameWidth = columnBudget - clockWidth;
        Context colors = progressColors(context, light);
        int progressColor = window == null ? 0 : PrayerProgressBar.color(window, colors.getColor(R.color.status_bar_green),
                colors.getColor(R.color.status_bar_yellow), colors.getColor(R.color.status_bar_red));
        int track = colors.getColor(R.color.status_bar_track);
        int countdownColor = iqama ? PrayerDayWidgetOptions.accessibleText(activeBackground, progressColor) : palette.text();
        int countdownHeight = (int) lineHeight(context, sizes.status);
        for (int index = 0; index < ROWS.length; index++) {
            Row row = ROWS[index];
            boolean active = window != null && window.slot.prayer == row.prayer;
            String name = hours.names[index];
            String clock = hours.times[index];
            int foreground = active && backdropOpacity > .5f ? activeText : palette.text();
            int rowHeight = active ? sizes.activeRowMinimum : sizes.rowMinimum;
            if (Build.VERSION.SDK_INT >= 31) {
                views.setViewLayoutHeight(row.view, rowHeight, TypedValue.COMPLEX_UNIT_PX);
            } else {
                views.setInt(row.view, "setMinimumHeight", rowHeight);
            }
            views.setInt(row.view, "setBackgroundColor", active ? activeTint : Color.TRANSPARENT);
            views.setViewVisibility(row.icon, showPrayerGlyphs ? View.VISIBLE : View.GONE);
            boolean alertsOff = PrayerSymbols.alertsOff(settings, row.prayer);
            boolean adhanOff = PrayerSymbols.adhanOff(settings, row.prayer);
            if (showPrayerGlyphs) {
                String glyph = PrayerSymbols.glyph(row.prayer, alertsOff);
                int surface = active && backdropOpacity > .5f ? activeBackground : palette.background();
                int red = colors.getColor(light ? R.color.prayer_quiet_icon_light : R.color.prayer_quiet_icon_dark);
                int backing = PrayerDayWidgetOptions.contrast(red, surface) < 3
                        ? (light ? Color.WHITE : Color.BLACK) : 0;
                views.setImageViewBitmap(row.icon, adhanOff ? icon(ui, glyph, red, backing)
                        : icon(ui, glyph, active ? activeText : palette.secondary()));
            }
            setText(views, row.label, weighted(name, weights.names()), foreground, sizes.prayer);
            setText(views, row.time, weighted(clock, weights.times()), foreground, sizes.clock);
            views.setInt(row.label, "setMaxWidth", nameWidth);
            views.setInt(row.time, "setMinWidth", clockWidth);
            views.setInt(row.time, "setMaxWidth", clockWidth);
            views.setViewVisibility(row.progress, active ? View.VISIBLE : View.INVISIBLE);
            views.setViewVisibility(row.railBalance, active ? View.INVISIBLE : View.GONE);
            if (active) {
                int countdownId = options.countdownBold() ? row.countdownBold : row.countdown;
                views.setImageViewBitmap(row.progress, PrayerProgressBar.remaining(window.progress, progressColor, track));
                views.setInt(row.railBalance, "setHeight", countdownHeight);
                views.setInt(countdownId, "setHeight", countdownHeight);
            }
            renderCountdown(views, options.countdownBold() ? row.countdownBold : row.countdown,
                    row.countdown, row.countdownBold, active ? window : null, now, countdownColor, sizes.status,
                    countdownFormat);
            String spoken = name + " " + clock;
            if (adhanOff) spoken += ". " + tr(alertsOff ? "تنبيهات هذه الصلاة متوقفة" : "الأذان متوقف");
            if (active) {
                if (window.iqama) {
                    spoken += ". " + tr("الإقامة القادمة") + " " + ClockFormat.time(settings, window.until.atZone(settings.zone()));
                } else spoken = labels.getString(R.string.status_next_prayer) + ": " + spoken;
            }
            if (row.quietIcon != 0) {
                AppSettings.MuteMode mode = settings.quickQuietModeFor(row.prayer, date);
                views.setImageViewBitmap(row.quietIcon,
                        silenceIcon(context, ui, mode, light, palette.background(), activeBackground));
                int state = switch (mode) {
                    case OFF -> R.string.prayer_quiet_mode_off;
                    case VIBRATE -> R.string.prayer_quiet_mode_vibrate;
                    case SILENT -> R.string.prayer_quiet_mode_silent;
                    case DND -> R.string.prayer_quiet_mode_dnd;
                };
                spoken += ". " + (mode == AppSettings.MuteMode.OFF ? quietOff : quietOn)
                        + ". " + labels.getString(state);
            }
            views.setContentDescription(row.view, spoken);
        }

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
            names[index] = tr(prayer.label(date));
            clocks[index] = at == null ? "—" : ClockFormat.time(settings, at);
        }
        return new Hours(names, clocks);
    }

    static int effectiveHorizontalMarginDp(PrayerDayWidgetOptions options, int widthDp) {
        int availableMarginDp = Math.max(0, (widthDp - MIN_ROW_CONTENT_WIDTH_DP) / 2);
        return Math.min(options.horizontalExternalMarginDp(), availableMarginDp);
    }

    static Size expandedPreviewSize(Context context, AppSettings settings, PrayerDayWidgetOptions options,
                                    Instant now, int viewportWidthDp) {
        PrayerStatusWindow window = PrayerStatusWindow.forWidget(settings, now);
        LocalDate date = window == null ? now.atZone(settings.zone()).toLocalDate() : window.slot.date;
        Hours hours = prayerHours(settings, date);
        var weights = options.fontWeights();
        float density = context.getResources().getDisplayMetrics().density;
        float horizontalFrame = 2f * density * options.horizontalExternalMarginDp();
        float columnWidth = maxWidth(textPaint(context, options.prayerNameSize(), weights.names(), false), hours.names)
                + maxWidth(textPaint(context, options.prayerTimeSize(), weights.times(), true), hours.times);
        // The expanded preview can scroll, so allow the whole countdown (including iqama)
        // to fit at the chosen size. Keep the active row balanced on both sides of its rail.
        float railWidth = 0;
        if (window != null) {
            String prefix = window.iqama ? L10n.localized(context).getString(R.string.widget_day_phase_iqama) + " " : "";
            Paint counter = textPaint(context, options.countdownTextSize(), options.countdownBold(), true);
            // Reserve at least four em for six digits and two separators even if font metrics
            // are unavailable. The measured label wins for wider scripts and the iqama prefix.
            railWidth = Math.max(4f * counter.getTextSize(), Math.max(
                    counter.measureText(prefix + "00:00:00"), counter.measureText(prefix + "٠٠:٠٠:٠٠")));
        }
        float width = Math.max(viewportWidthDp * density,
                columnWidth + Math.max(112 * density, railWidth + 40 * density) + horizontalFrame);
        float row = Math.max(lineHeight(context, options.prayerNameSize()), lineHeight(context, options.prayerTimeSize()));
        float active = window == null ? row : Math.max(row, 2 * lineHeight(context, options.countdownTextSize()) + 4 * density);
        float height = (ROWS.length - 1) * row + Math.max(active, row + 44 * density);
        if (options.hijri().visible()) {
            String label = options.hijriLabel(settings, HijriEngine.date(date, settings.calendar, settings.hijriAdjustment));
            width = Math.max(width, textPaint(context, options.hijri().textSize(), weights.hijri(), false)
                    .measureText(label) + horizontalFrame);
            height += lineHeight(context, options.hijri().textSize());
        }
        if (options.gregorian().visible()) {
            width = Math.max(width, textPaint(context, options.gregorian().textSize(), weights.gregorian(), false)
                    .measureText(options.gregorianLabel(settings, date)) + horizontalFrame);
            height += lineHeight(context, options.gregorian().textSize());
        }
        if (options.hasVisibleTitle()) {
            height += lineHeight(context, 15);
            width = Math.max(width, textPaint(context, 15, false, false).measureText(options.customTitle())
                    + horizontalFrame);
        }
        return new Size((int) Math.ceil(width / density), Math.max(210, (int) Math.ceil(height / density)));
    }

    private static TextSizes sizeText(Context context, PrayerDayWidgetOptions options, int heightDp,
                                      boolean hasCountdown) {
        float density = context.getResources().getDisplayMetrics().density;
        float prayer = options.prayerNameSize();
        float clock = options.prayerTimeSize();
        float lunar = options.hijri().textSize();
        float solar = options.gregorian().textSize();
        float title = heightDp < 200 ? 11 : 15;
        float status = options.countdownTextSize();

        // Give the unused height to the prayer rows, while leaving their requested text sizes untouched.
        float header = 0;
        if (options.hijri().visible()) header += lineHeight(context, lunar);
        if (options.gregorian().visible()) header += lineHeight(context, solar);
        if (options.hasVisibleTitle()) header += lineHeight(context, title);
        float normalRow = Math.max(lineHeight(context, prayer), lineHeight(context, clock));
        float activeRow = hasCountdown ? Math.max(normalRow, 2 * lineHeight(context, status) + 4 * density)
                : normalRow;
        float spare = Math.max(0, heightDp * density - header - (ROWS.length - 1) * normalRow - activeRow);
        float extraPerRow = spare / ROWS.length;
        return new TextSizes(prayer, clock, lunar, solar, title, status,
                Math.round(normalRow + extraPerRow), Math.round(activeRow + extraPerRow));
    }

    private static float lineHeight(Context context, float size) {
        return (float) Math.ceil(sp(context, size) * 1.2f);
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

    static float sp(Context context, float size) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, context.getResources().getDisplayMetrics());
    }

    private static void renderCountdown(RemoteViews views, int id, int normalId, int boldId,
                                        PrayerStatusWindow window, Instant now, int color, float size, String format) {
        views.setViewVisibility(normalId, window == null || id != normalId ? View.GONE : View.VISIBLE);
        views.setViewVisibility(boldId, window == null || id != boldId ? View.GONE : View.VISIBLE);
        if (window == null) {
            return;
        }
        views.setTextColor(id, color);
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size);
        long timeLeft = Math.max(0, Duration.between(now, window.until).toMillis());
        views.setChronometerCountDown(id, true);
        // Chronometer renders immediately when setBase runs, before setChronometer applies its format.
        views.setString(id, "setFormat", format);
        views.setChronometer(id, SystemClock.elapsedRealtime() + timeLeft, format, true);
    }

    private static CharSequence weighted(String text, boolean bold) {
        if (!bold) return text;
        SpannableString styled = new SpannableString(text);
        styled.setSpan(new StyleSpan(Typeface.BOLD), 0, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return styled;
    }

    private static void setText(RemoteViews views, int id, CharSequence text, int color, float size) {
        views.setTextViewText(id, text);
        views.setTextColor(id, color);
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size);
    }

    private static Bitmap background(int color, int widthDp, int heightDp) {
        Bitmap bitmap = Bitmap.createBitmap(BACKGROUND_PIXELS, BACKGROUND_PIXELS, Bitmap.Config.ARGB_8888);
        drawBackground(new Canvas(bitmap), color, widthDp, heightDp);
        return bitmap;
    }

    static void drawBackground(Canvas canvas, int color, int widthDp, int heightDp) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        float rx = (float) BACKGROUND_PIXELS * CORNER_RADIUS_DP / Math.max(widthDp, CORNER_RADIUS_DP * 2);
        float ry = (float) BACKGROUND_PIXELS * CORNER_RADIUS_DP / Math.max(heightDp, CORNER_RADIUS_DP * 2);
        RectF bounds = new RectF(0, 0, BACKGROUND_PIXELS, BACKGROUND_PIXELS);
        canvas.drawRoundRect(bounds, rx, ry, paint);

        int baseAlpha = Color.alpha(color);
        if (baseAlpha > 0) {
            boolean dark = Color.luminance(color) < .45f;
            int frameTone = PrayerDayWidgetOptions.blend(color, dark ? Color.WHITE : Color.BLACK, 24);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(.65f);
            paint.setColor(Color.argb(Math.round(baseAlpha * .72f), Color.red(frameTone),
                    Color.green(frameTone), Color.blue(frameTone)));
            float insetX = BACKGROUND_PIXELS * FRAME_STROKE_DP / Math.max(widthDp, 1);
            float insetY = BACKGROUND_PIXELS * FRAME_STROKE_DP / Math.max(heightDp, 1);
            bounds.inset(insetX, insetY);
            canvas.drawRoundRect(bounds, Math.max(0, rx - insetX), Math.max(0, ry - insetY), paint);
        }
    }

    private static Bitmap icon(Ui ui, String glyph, int color) {
        return icon(ui, glyph, color, 0);
    }

    private static Bitmap silenceIcon(Context context, Ui ui, AppSettings.MuteMode mode, boolean light,
                                      int background, int activeBackground) {
        int color = switch (mode) {
            case DND -> context.getColor(light ? R.color.prayer_quiet_icon_light : R.color.prayer_quiet_icon_dark);
            case OFF -> context.getColor(light ? R.color.accent_light : R.color.accent_dark);
            case VIBRATE -> context.getColor(light ? R.color.prayer_vibration_light : R.color.prayer_vibration_dark);
            case SILENT -> context.getColor(light ? R.color.text_secondary_light : R.color.text_secondary_dark);
        };
        int backing = 0;
        if (Math.min(PrayerDayWidgetOptions.contrast(color, background),
                PrayerDayWidgetOptions.contrast(color, activeBackground)) < 3) {
            backing = light ? Color.WHITE : Color.BLACK;
        }
        return icon(ui, Ui.quietModeGlyph(mode), color, backing);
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

    static Context progressColors(Context context, boolean light) {
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (light ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        return context.createConfigurationContext(config);
    }

}
