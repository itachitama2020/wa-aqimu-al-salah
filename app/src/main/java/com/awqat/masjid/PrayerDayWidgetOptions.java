package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

record PrayerDayWidgetOptions(Palette palette, FontSize fontSize, boolean showTitle, String customTitle,
                              CalendarDisplay hijri, CalendarDisplay gregorian, int transparency, int baseColor) {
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
    static final int MAX_TITLE_LENGTH = 40;
    static final int MAX_TRANSPARENCY = 100;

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
        SMALL(R.string.widget_day_font_small, .9f),
        DEFAULT(R.string.widget_day_font_default, 1f),
        LARGE(R.string.widget_day_font_large, 1.13f);

        final int label;
        final float scale;

        FontSize(int label, float scale) {
            this.label = label;
            this.scale = scale;
        }
    }

    record CalendarDisplay(boolean visible, FontSize size) {
        static final CalendarDisplay DEFAULT = new CalendarDisplay(true, FontSize.DEFAULT);
    }

    record Appearance(int background, int title, int text, int secondary, int accent, boolean light) {}

    PrayerDayWidgetOptions {
        customTitle = normalizeTitle(customTitle);
        transparency = Math.max(0, Math.min(MAX_TRANSPARENCY, transparency));
        baseColor |= Color.BLACK;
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

    static PrayerDayWidgetOptions load(Context context, int widgetId) {
        SharedPreferences values = store(context);
        Palette palette = AppSettings.readEnum(Palette.GOLD, values.getString(key(widgetId, PALETTE), ""));
        return new PrayerDayWidgetOptions(
                palette,
                AppSettings.readEnum(FontSize.DEFAULT, values.getString(key(widgetId, FONT_SIZE), "")),
                values.getBoolean(key(widgetId, SHOW_TITLE), false),
                values.getString(key(widgetId, TITLE), ""),
                new CalendarDisplay(values.getBoolean(key(widgetId, HIJRI_VISIBLE), true),
                        AppSettings.readEnum(FontSize.DEFAULT, values.getString(key(widgetId, HIJRI_SIZE), ""))),
                new CalendarDisplay(values.getBoolean(key(widgetId, GREGORIAN_VISIBLE), true),
                        AppSettings.readEnum(FontSize.DEFAULT, values.getString(key(widgetId, GREGORIAN_SIZE), ""))),
                values.getInt(key(widgetId, TRANSPARENCY), 0),
                values.getInt(key(widgetId, BACKGROUND_RGB), palette.background));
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
                .apply();
    }

    boolean hasVisibleTitle() {
        return showTitle && !customTitle.isEmpty();
    }

    int backgroundColor() {
        int alpha = Math.round(255f * (MAX_TRANSPARENCY - transparency) / MAX_TRANSPARENCY);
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
