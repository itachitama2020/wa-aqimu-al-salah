package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;

/** App-wide interaction policy shared by every home-screen widget. */
final class WidgetInteractionSettings {
    enum TapAction { SETTINGS, NONE }

    private static final String STORE = "home_widget_interaction";
    private static final String TAP_ACTION = "tap_action";

    private WidgetInteractionSettings() {}

    static TapAction tapAction(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        return AppSettings.readEnum(TapAction.SETTINGS, preferences.getString(TAP_ACTION, ""));
    }

    static void save(Context context, TapAction action) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .putString(TAP_ACTION, action.name())
                .apply();
    }
}
