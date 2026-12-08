package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/** Per-instance appearance and visibility for the compact prayer widgets. */
record PrayerWidgetOptions(
        int backgroundColor, int opacity,
        boolean hijriVisible, boolean gregorianVisible, boolean titleVisible,
        boolean valueVisible, boolean detailVisible, boolean cityVisible,
        boolean prayerNamesVisible, boolean prayerTimesVisible, boolean liveValueVisible,
        int dateSize, int titleSize, int valueSize, int detailSize, int prayerNameSize, int prayerTimeSize,
        WidgetInteractionSettings.TapAction tapAction) {

    private static final String STORE = "prayer_widget_instances";
    private static final int DEFAULT_BACKGROUND = 0xFF232428;

    PrayerWidgetOptions {
        opacity = clamp(opacity, 0, 100);
        dateSize = clamp(dateSize, 1, 100);
        titleSize = clamp(titleSize, 1, 100);
        valueSize = clamp(valueSize, 1, 100);
        detailSize = clamp(detailSize, 1, 100);
        prayerNameSize = clamp(prayerNameSize, 1, 100);
        prayerTimeSize = clamp(prayerTimeSize, 1, 100);
        tapAction = tapAction == null ? WidgetInteractionSettings.TapAction.SETTINGS : tapAction;
    }

    static PrayerWidgetOptions defaults(Context context) {
        return new PrayerWidgetOptions(DEFAULT_BACKGROUND, 100, true, true, true, true, true, true,
                true, true, true, 13, 12, 14, 11, 10, 11,
                WidgetInteractionSettings.tapAction(context));
    }

    static PrayerWidgetOptions load(Context context, int widgetId) {
        PrayerWidgetOptions defaults = defaults(context);
        SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        String prefix = key(widgetId, "");
        return new PrayerWidgetOptions(
                store.getInt(prefix + "background", defaults.backgroundColor),
                store.getInt(prefix + "opacity", defaults.opacity),
                store.getBoolean(prefix + "hijri", defaults.hijriVisible),
                store.getBoolean(prefix + "gregorian", defaults.gregorianVisible),
                store.getBoolean(prefix + "title", defaults.titleVisible),
                store.getBoolean(prefix + "value", defaults.valueVisible),
                store.getBoolean(prefix + "detail", defaults.detailVisible),
                store.getBoolean(prefix + "city", defaults.cityVisible),
                store.getBoolean(prefix + "prayer_names", defaults.prayerNamesVisible),
                store.getBoolean(prefix + "prayer_times", defaults.prayerTimesVisible),
                store.getBoolean(prefix + "live", defaults.liveValueVisible),
                store.getInt(prefix + "date_size", defaults.dateSize),
                store.getInt(prefix + "title_size", defaults.titleSize),
                store.getInt(prefix + "value_size", defaults.valueSize),
                store.getInt(prefix + "detail_size", defaults.detailSize),
                store.getInt(prefix + "name_size", defaults.prayerNameSize),
                store.getInt(prefix + "time_size", defaults.prayerTimeSize),
                AppSettings.readEnum(defaults.tapAction, store.getString(prefix + "tap", "")));
    }

    void save(Context context, int widgetId) {
        String prefix = key(widgetId, "");
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .putInt(prefix + "background", backgroundColor)
                .putInt(prefix + "opacity", opacity)
                .putBoolean(prefix + "hijri", hijriVisible)
                .putBoolean(prefix + "gregorian", gregorianVisible)
                .putBoolean(prefix + "title", titleVisible)
                .putBoolean(prefix + "value", valueVisible)
                .putBoolean(prefix + "detail", detailVisible)
                .putBoolean(prefix + "city", cityVisible)
                .putBoolean(prefix + "prayer_names", prayerNamesVisible)
                .putBoolean(prefix + "prayer_times", prayerTimesVisible)
                .putBoolean(prefix + "live", liveValueVisible)
                .putInt(prefix + "date_size", dateSize)
                .putInt(prefix + "title_size", titleSize)
                .putInt(prefix + "value_size", valueSize)
                .putInt(prefix + "detail_size", detailSize)
                .putInt(prefix + "name_size", prayerNameSize)
                .putInt(prefix + "time_size", prayerTimeSize)
                .putString(prefix + "tap", tapAction.name())
                .apply();
    }

    static void delete(Context context, int widgetId) {
        SharedPreferences preferences = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        SharedPreferences.Editor edit = preferences.edit();
        String prefix = key(widgetId, "");
        for (String name : preferences.getAll().keySet()) {
            if (name.startsWith(prefix)) edit.remove(name);
        }
        edit.apply();
    }

    int backgroundOverlay() {
        int alpha = Math.round(opacity * 255f / 100f);
        return (alpha << 24) | (backgroundColor & 0x00FFFFFF);
    }

    int effectiveBackground() {
        return PrayerDayWidgetOptions.blend(DEFAULT_BACKGROUND, backgroundColor,
                opacity);
    }

    private static String key(int widgetId, String suffix) {
        return widgetId + "." + suffix;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
