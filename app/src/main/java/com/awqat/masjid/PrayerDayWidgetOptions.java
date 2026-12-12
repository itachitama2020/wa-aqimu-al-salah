package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

record PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                              CalendarDisplay hijri, CalendarDisplay gregorian, int transparency, int baseColor,
                              int prayerTimeSize, int prayerNameSize, MonthFormat gregorianMonthFormat,
                              MonthFormat hijriMonthFormat, TapAction tapAction, FontWeights fontWeights,
                              int rowVerticalInsetDp, int horizontalExternalMarginDp,
                              int countdownTextSize, boolean countdownBold) {
    private static final String STORE = "prayer_day_widgets";
    private static final String PALETTE = "palette";
    private static final String FONT_SIZE = "font_size";
    private static final String SHOW_TITLE = "show_title";
    private static final String TITLE = "title";
    private static final String HIJRI_VISIBLE = "hijri_visible";
    private static final String HIJRI_SIZE = "hijri_size";
    private static final String GREGORIAN_VISIBLE = "gregorian_visible";
    private static final String GREGORIAN_SIZE = "gregorian_size";
    private static final String TRANSPARENCY = "transparency";
    private static final String BACKGROUND_RGB = "background_rgb";
    private static final String PRAYER_TIME_SIZE = "prayer_time_size";
    private static final String PRAYER_NAME_SIZE = "prayer_name_size";
    private static final String HIJRI_TEXT_SIZE = "hijri_text_size";
    private static final String GREGORIAN_TEXT_SIZE = "gregorian_text_size";
    private static final String PRAYER_TIME_SP = "prayer_time_sp";
    private static final String PRAYER_NAME_SP = "prayer_name_sp";
    private static final String HIJRI_SP = "hijri_sp";
    private static final String GREGORIAN_SP = "gregorian_sp";
    private static final String GREGORIAN_MONTH = "gregorian_month";
    private static final String HIJRI_MONTH = "hijri_month";
    private static final String TAP_ACTION = "tap_action";
    private static final String PRAYER_NAMES_BOLD = "prayer_names_bold";
    private static final String PRAYER_TIMES_BOLD = "prayer_times_bold";
    private static final String HIJRI_BOLD = "hijri_bold";
    private static final String GREGORIAN_BOLD = "gregorian_bold";
    private static final String ROW_VERTICAL_INSET = "row_vertical_inset_dp";
    private static final String HORIZONTAL_EXTERNAL_MARGIN = "horizontal_external_margin_dp";
    private static final String COUNTDOWN_SIZE = "countdown_text_size";
    private static final String COUNTDOWN_BOLD = "countdown_bold";
    private static final DateTimeFormatter NUMERIC_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    static final int MAX_TITLE_LENGTH = 40;
    static final int MAX_OPACITY = 100;
    static final int DEFAULT_HORIZONTAL_EXTERNAL_MARGIN_DP = 6;
    static final int MAX_HORIZONTAL_EXTERNAL_MARGIN_DP = 40;
    static final int MIN_TEXT_SIZE = 1;
    static final int MAX_TEXT_SIZE = 100;
    private static final int DEFAULT_DATE_SP = 13;
    private static final int DEFAULT_PRAYER_SP = 14;
    private static final int DEFAULT_CLOCK_SP = 15;
    private static final int LEGACY_DEFAULT_LEVEL = 50;

    enum Palette {
        GOLD(0xFF28262A, 0xFFF3CE83, 0xFFFFF8E9, 0xFFD0C7BE, 0xFFF3CE83),
        LIGHT(0xFFFFFDF9, 0xFF6A4619, 0xFF25221D, 0xFF55565B, 0xFF6A4619),
        SLATE(0xFF223044, 0xFFD3E5FF, 0xFFF7FAFF, 0xFFBDCDE0, 0xFFB5D4FF);

        final int background;
        final int title;
        final int text;
        final int secondary;
        final int accent;

        Palette(int background, int title, int text, int secondary, int accent) {
            this.background = background;
            this.title = title;
            this.text = text;
            this.secondary = secondary;
            this.accent = accent;
        }
    }

    enum FontSize {
        SMALL(34), DEFAULT(LEGACY_DEFAULT_LEVEL), LARGE(69);

        final int level;

        FontSize(int level) {
            this.level = level;
        }
    }

    enum MonthFormat {
        NUMBER(R.string.widget_day_month_number),
        NAME(R.string.widget_day_month_name),
        BOTH(R.string.widget_day_month_both);

        final int label;

        MonthFormat(int label) { this.label = label; }
    }

    enum TapAction {
        SETTINGS(R.string.widget_day_touch_settings),
        NONE(R.string.widget_day_touch_none);

        final int label;

        TapAction(int label) { this.label = label; }
    }

    record CalendarDisplay(boolean visible, FontSize size, int textSize) {
        static final CalendarDisplay DEFAULT = new CalendarDisplay(true, FontSize.DEFAULT);

        CalendarDisplay {
            textSize = clampTextSize(textSize);
        }

        CalendarDisplay(boolean visible, FontSize size) {
            this(visible, size, legacyTextSize(DEFAULT_DATE_SP, size.level));
        }
    }

    record Appearance(int background, int title, int text, int secondary, int accent, boolean light) {}

    record FontWeights(boolean names, boolean times, boolean hijri, boolean gregorian) {
        static final FontWeights DEFAULT = new FontWeights(true, false, true, false);
    }

    PrayerDayWidgetOptions {
        customTitle = normalizeTitle(customTitle);
        transparency = Math.max(0, Math.min(MAX_OPACITY, transparency));
        baseColor |= Color.BLACK;
        prayerTimeSize = clampTextSize(prayerTimeSize);
        prayerNameSize = clampTextSize(prayerNameSize);
        rowVerticalInsetDp = Math.max(0, Math.min(20, rowVerticalInsetDp));
        horizontalExternalMarginDp = Math.max(0, Math.min(MAX_HORIZONTAL_EXTERNAL_MARGIN_DP,
                horizontalExternalMarginDp));
        countdownTextSize = clampTextSize(countdownTextSize);
    }

    /** Compatibility constructor for callers that predate the independent horizontal margin setting. */
    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                           CalendarDisplay hijri, CalendarDisplay gregorian, int transparency, int baseColor,
                           int prayerTimeSize, int prayerNameSize, MonthFormat gregorianMonthFormat,
                           MonthFormat hijriMonthFormat, TapAction tapAction, FontWeights fontWeights,
                           int rowVerticalInsetDp, int countdownTextSize, boolean countdownBold) {
        this(palette, fontSize, showTitle, customTitle, hijri, gregorian, transparency, baseColor, prayerTimeSize,
                prayerNameSize, gregorianMonthFormat, hijriMonthFormat, tapAction, fontWeights, rowVerticalInsetDp,
                DEFAULT_HORIZONTAL_EXTERNAL_MARGIN_DP, countdownTextSize, countdownBold);
    }

    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle) {
        this(palette, fontSize, showTitle, customTitle, CalendarDisplay.DEFAULT, CalendarDisplay.DEFAULT);
    }

    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                           CalendarDisplay hijri, CalendarDisplay gregorian) {
        this(palette, fontSize, showTitle, customTitle, hijri, gregorian, 0);
    }

    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                           CalendarDisplay hijri, CalendarDisplay gregorian, int transparency) {
        this(palette, fontSize, showTitle, customTitle, hijri, gregorian, transparency, palette.background);
    }

    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                           CalendarDisplay hijri, CalendarDisplay gregorian, int transparency, int baseColor,
                           int prayerTimeSize, int prayerNameSize, MonthFormat gregorianMonthFormat,
                           MonthFormat hijriMonthFormat, TapAction tapAction) {
        this(palette, fontSize, showTitle, customTitle, hijri, gregorian, transparency, baseColor, prayerTimeSize,
                prayerNameSize, gregorianMonthFormat, hijriMonthFormat, tapAction, FontWeights.DEFAULT, 0,
                DEFAULT_DATE_SP, false);
    }

    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                           CalendarDisplay hijri, CalendarDisplay gregorian, int transparency, int baseColor,
                           int prayerTimeSize, int prayerNameSize, MonthFormat gregorianMonthFormat,
                           MonthFormat hijriMonthFormat, TapAction tapAction, FontWeights fontWeights) {
        this(palette, fontSize, showTitle, customTitle, hijri, gregorian, transparency, baseColor, prayerTimeSize,
                prayerNameSize, gregorianMonthFormat, hijriMonthFormat, tapAction, fontWeights, 0,
                DEFAULT_HORIZONTAL_EXTERNAL_MARGIN_DP, DEFAULT_DATE_SP, false);
    }

    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                           CalendarDisplay hijri, CalendarDisplay gregorian, int transparency, int baseColor,
                           int prayerTimeSize, int prayerNameSize, MonthFormat gregorianMonthFormat,
                           MonthFormat hijriMonthFormat, TapAction tapAction, FontWeights fontWeights,
                           int rowVerticalInsetDp) {
        this(palette, fontSize, showTitle, customTitle, hijri, gregorian, transparency, baseColor, prayerTimeSize,
                prayerNameSize, gregorianMonthFormat, hijriMonthFormat, tapAction, fontWeights, rowVerticalInsetDp,
                DEFAULT_HORIZONTAL_EXTERNAL_MARGIN_DP, DEFAULT_DATE_SP, false);
    }

    PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                           CalendarDisplay hijri, CalendarDisplay gregorian, int transparency, int baseColor) {
        this(palette, fontSize, showTitle, customTitle, hijri, gregorian, transparency, baseColor,
                legacyTextSize(DEFAULT_CLOCK_SP, fontSize.level), legacyTextSize(DEFAULT_PRAYER_SP, fontSize.level),
                MonthFormat.NUMBER, MonthFormat.NUMBER, TapAction.SETTINGS, FontWeights.DEFAULT, 0,
                DEFAULT_DATE_SP, false);
    }

    static PrayerDayWidgetOptions load(Context context, int widgetId) {
        SharedPreferences values = store(context);
        Palette palette = AppSettings.readEnum(Palette.GOLD, values.getString(key(widgetId, PALETTE), ""));
        FontSize font = AppSettings.readEnum(FontSize.DEFAULT, values.getString(key(widgetId, FONT_SIZE), ""));
        FontSize lunar = AppSettings.readEnum(FontSize.DEFAULT, values.getString(key(widgetId, HIJRI_SIZE), ""));
        FontSize solar = AppSettings.readEnum(FontSize.DEFAULT, values.getString(key(widgetId, GREGORIAN_SIZE), ""));
        boolean usedGregorianName = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE)
                .getBoolean("widgetGregorianMonthName", false);
        return new PrayerDayWidgetOptions(
                palette,
                font,
                values.getBoolean(key(widgetId, SHOW_TITLE), false),
                values.getString(key(widgetId, TITLE), ""),
                new CalendarDisplay(values.getBoolean(key(widgetId, HIJRI_VISIBLE), true),
                        lunar, readTextSize(values, widgetId, HIJRI_SP, HIJRI_TEXT_SIZE, DEFAULT_DATE_SP, lunar)),
                new CalendarDisplay(values.getBoolean(key(widgetId, GREGORIAN_VISIBLE), true),
                        solar, readTextSize(values, widgetId, GREGORIAN_SP, GREGORIAN_TEXT_SIZE, DEFAULT_DATE_SP, solar)),
                values.getInt(key(widgetId, TRANSPARENCY), 0),
                values.getInt(key(widgetId, BACKGROUND_RGB), palette.background),
                readTextSize(values, widgetId, PRAYER_TIME_SP, PRAYER_TIME_SIZE, DEFAULT_CLOCK_SP, font),
                readTextSize(values, widgetId, PRAYER_NAME_SP, PRAYER_NAME_SIZE, DEFAULT_PRAYER_SP, font),
                AppSettings.readEnum(usedGregorianName ? MonthFormat.NAME : MonthFormat.NUMBER,
                        values.getString(key(widgetId, GREGORIAN_MONTH), "")),
                AppSettings.readEnum(MonthFormat.NUMBER, values.getString(key(widgetId, HIJRI_MONTH), "")),
                AppSettings.readEnum(WidgetInteractionSettings.tapAction(context) == WidgetInteractionSettings.TapAction.NONE
                                ? TapAction.NONE : TapAction.SETTINGS,
                        values.getString(key(widgetId, TAP_ACTION), "")),
                new FontWeights(values.getBoolean(key(widgetId, PRAYER_NAMES_BOLD), FontWeights.DEFAULT.names()),
                        values.getBoolean(key(widgetId, PRAYER_TIMES_BOLD), FontWeights.DEFAULT.times()),
                        values.getBoolean(key(widgetId, HIJRI_BOLD), FontWeights.DEFAULT.hijri()),
                        values.getBoolean(key(widgetId, GREGORIAN_BOLD), FontWeights.DEFAULT.gregorian())),
                values.getInt(key(widgetId, ROW_VERTICAL_INSET), 0),
                values.getInt(key(widgetId, HORIZONTAL_EXTERNAL_MARGIN), DEFAULT_HORIZONTAL_EXTERNAL_MARGIN_DP),
                values.getInt(key(widgetId, COUNTDOWN_SIZE), DEFAULT_DATE_SP),
                values.getBoolean(key(widgetId, COUNTDOWN_BOLD), false));
    }

    void save(Context context, int widgetId) {
        store(context).edit()
                .putString(key(widgetId, PALETTE), palette.name())
                .putString(key(widgetId, FONT_SIZE), fontSize.name())
                .putBoolean(key(widgetId, SHOW_TITLE), showTitle)
                .putString(key(widgetId, TITLE), customTitle)
                .putBoolean(key(widgetId, HIJRI_VISIBLE), hijri.visible())
                .putString(key(widgetId, HIJRI_SIZE), hijri.size().name())
                .putBoolean(key(widgetId, GREGORIAN_VISIBLE), gregorian.visible())
                .putString(key(widgetId, GREGORIAN_SIZE), gregorian.size().name())
                .putInt(key(widgetId, TRANSPARENCY), transparency)
                .putInt(key(widgetId, BACKGROUND_RGB), baseColor)
                .putInt(key(widgetId, PRAYER_TIME_SP), prayerTimeSize)
                .putInt(key(widgetId, PRAYER_NAME_SP), prayerNameSize)
                .putInt(key(widgetId, HIJRI_SP), hijri.textSize())
                .putInt(key(widgetId, GREGORIAN_SP), gregorian.textSize())
                .putString(key(widgetId, GREGORIAN_MONTH), gregorianMonthFormat.name())
                .putString(key(widgetId, HIJRI_MONTH), hijriMonthFormat.name())
                .putString(key(widgetId, TAP_ACTION), tapAction.name())
                .putBoolean(key(widgetId, PRAYER_NAMES_BOLD), fontWeights.names())
                .putBoolean(key(widgetId, PRAYER_TIMES_BOLD), fontWeights.times())
                .putBoolean(key(widgetId, HIJRI_BOLD), fontWeights.hijri())
                .putBoolean(key(widgetId, GREGORIAN_BOLD), fontWeights.gregorian())
                .putInt(key(widgetId, ROW_VERTICAL_INSET), rowVerticalInsetDp)
                .putInt(key(widgetId, HORIZONTAL_EXTERNAL_MARGIN), horizontalExternalMarginDp)
                .putInt(key(widgetId, COUNTDOWN_SIZE), countdownTextSize)
                .putBoolean(key(widgetId, COUNTDOWN_BOLD), countdownBold)
                .apply();
    }

    static void delete(Context context, int widgetId) {
        store(context).edit()
                .remove(key(widgetId, PALETTE))
                .remove(key(widgetId, FONT_SIZE))
                .remove(key(widgetId, SHOW_TITLE))
                .remove(key(widgetId, TITLE))
                .remove(key(widgetId, HIJRI_VISIBLE))
                .remove(key(widgetId, HIJRI_SIZE))
                .remove(key(widgetId, GREGORIAN_VISIBLE))
                .remove(key(widgetId, GREGORIAN_SIZE))
                .remove(key(widgetId, TRANSPARENCY))
                .remove(key(widgetId, BACKGROUND_RGB))
                .remove(key(widgetId, PRAYER_TIME_SIZE))
                .remove(key(widgetId, PRAYER_NAME_SIZE))
                .remove(key(widgetId, HIJRI_TEXT_SIZE))
                .remove(key(widgetId, GREGORIAN_TEXT_SIZE))
                .remove(key(widgetId, PRAYER_TIME_SP))
                .remove(key(widgetId, PRAYER_NAME_SP))
                .remove(key(widgetId, HIJRI_SP))
                .remove(key(widgetId, GREGORIAN_SP))
                .remove(key(widgetId, GREGORIAN_MONTH))
                .remove(key(widgetId, HIJRI_MONTH))
                .remove(key(widgetId, TAP_ACTION))
                .remove(key(widgetId, PRAYER_NAMES_BOLD))
                .remove(key(widgetId, PRAYER_TIMES_BOLD))
                .remove(key(widgetId, HIJRI_BOLD))
                .remove(key(widgetId, GREGORIAN_BOLD))
                .remove(key(widgetId, ROW_VERTICAL_INSET))
                .remove(key(widgetId, HORIZONTAL_EXTERNAL_MARGIN))
                .remove(key(widgetId, COUNTDOWN_SIZE))
                .remove(key(widgetId, COUNTDOWN_BOLD))
                .apply();
    }

    boolean hasVisibleTitle() {
        return showTitle && !customTitle.isEmpty();
    }

    static int clampTextSize(int value) {
        return Math.max(MIN_TEXT_SIZE, Math.min(MAX_TEXT_SIZE, value));
    }

    private static int readTextSize(SharedPreferences values, int widgetId, String spKey, String levelKey,
                                    int baseSp, FontSize fallback) {
        int level = values.getInt(key(widgetId, levelKey), fallback.level);
        return values.getInt(key(widgetId, spKey), legacyTextSize(baseSp, level));
    }

    private static int legacyTextSize(int baseSp, int level) {
        int offset = Math.max(1, Math.min(100, level)) - LEGACY_DEFAULT_LEVEL;
        float scale = 1f + offset * (offset < 0 ? .3f / 49 : .35f / 50);
        return Math.round(baseSp * scale);
    }

    String gregorianLabel(AppSettings settings, LocalDate date) {
        Locale locale = settings.english ? Locale.ENGLISH : DisplayFormat.ARABIC;
        String label = switch (gregorianMonthFormat) {
            case NUMBER -> NUMERIC_DATE.format(date);
            case NAME -> date.format(DateTimeFormatter.ofPattern("d MMMM uuuu", locale));
            case BOTH -> date.format(DateTimeFormatter.ofPattern("d MMMM (MM) uuuu", locale));
        };
        String digits = DisplayFormat.digits(label, settings.numberStyle);
        return DisplayFormat.gregorianDirection(digits, settings.english);
    }

    String hijriLabel(AppSettings settings, HijriEngine.Date date) {
        String monthName = L10n.tr(date.monthLabel);
        String day = DisplayFormat.digits(Integer.toString(date.day), settings.numberStyle);
        String year = DisplayFormat.digits(Integer.toString(date.year), settings.numberStyle);
        String month = DisplayFormat.digits(String.format(Locale.ROOT, "%02d", date.month), settings.numberStyle);
        String label = switch (hijriMonthFormat) {
            case NUMBER -> day + "/" + month + "/" + year;
            case NAME -> day + " " + monthName + " " + year;
            case BOTH -> day + " " + monthName + " (" + month + ") " + year;
        };
        if (!settings.english) label = "\u2066" + label + "\u2069";
        return label + (settings.english ? " AH" : " هـ");
    }

    int backgroundOpacity() {
        // Existing widget preferences store the complementary transparency percentage.
        return MAX_OPACITY - transparency;
    }

    int backgroundColor() {
        int alpha = Math.round(255f * backgroundOpacity() / MAX_OPACITY);
        return (alpha << 24) | (baseColor & 0x00FFFFFF);
    }

    Appearance appearance() {
        Palette legacy = legacyPalette();
        if (legacy != null) {
            return new Appearance(baseColor, legacy.title, legacy.text, legacy.secondary, legacy.accent,
                    legacy == Palette.LIGHT);
        }
        int text = readableText(baseColor);
        boolean light = text == Color.BLACK;
        int accent = accessibleText(baseColor, light ? Palette.LIGHT.accent : Palette.GOLD.accent);
        int supporting = accessibleText(baseColor, blend(baseColor, text, 82));
        return new Appearance(baseColor, accent, text, supporting, accent, light);
    }

    boolean usesLegacyColors() {
        return legacyPalette() != null;
    }

    private Palette legacyPalette() {
        for (Palette candidate : Palette.values()) {
            if (candidate.background == baseColor) return candidate;
        }
        return null;
    }

    static int accessibleText(int background, int preferred) {
        return contrast(background, preferred) >= 4.5 ? preferred : readableText(background);
    }

    private static int readableText(int background) {
        return contrast(background, Color.BLACK) >= contrast(background, Color.WHITE) ? Color.BLACK : Color.WHITE;
    }

    static double contrast(int first, int second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }

    static int blend(int background, int accent, int percent) {
        return Color.rgb(mix(Color.red(background), Color.red(accent), percent),
                mix(Color.green(background), Color.green(accent), percent),
                mix(Color.blue(background), Color.blue(accent), percent));
    }

    private static double luminance(int color) {
        return .2126 * linear(Color.red(color)) + .7152 * linear(Color.green(color)) + .0722 * linear(Color.blue(color));
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }

    private static int mix(int base, int overlay, int percent) {
        return ((100 - percent) * base + percent * overlay) / 100;
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    private static String key(int widgetId, String setting) {
        return widgetId + "." + setting;
    }

    private static String normalizeTitle(String value) {
        if (value == null) return "";
        String trimmed = value.replace('\r', ' ').replace('\n', ' ').trim();
        if (trimmed.length() <= MAX_TITLE_LENGTH) return trimmed;
        int end = MAX_TITLE_LENGTH;
        if (Character.isHighSurrogate(trimmed.charAt(end - 1))) end--;
        return trimmed.substring(0, end).trim();
    }
}
