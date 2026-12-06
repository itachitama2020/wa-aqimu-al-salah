package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.view.View;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class L10n {
    private static volatile boolean english;
    private static Map<String, String> translations;

    private L10n() {}

    static void setup(Context context, boolean useEnglish) {
        if (useEnglish) prepare(context);
        english = useEnglish;
    }

    static Context localized(Context context) {
        SharedPreferences saved = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        boolean enabled = saved.getBoolean("english", false);
        AppSettings.NumberStyle numberStyle = AppSettings.NumberStyle.fromStored(
                saved.getString(AppSettings.NUMBER_STYLE_KEY, null));
        setup(context, enabled);
        DisplayFormat.setup(numberStyle);
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(DisplayFormat.localizedNumberLocale(locale(), numberStyle));
        return context.createConfigurationContext(configuration);
    }

    private static synchronized void prepare(Context context) {
        if (translations != null) return;
        Map<String, String> loaded = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getResources().openRawResource(R.raw.english_ui), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int delimiter = line.indexOf('\t');
                if (delimiter < 1) continue;
                loaded.put(decode(line.substring(0, delimiter)), decode(line.substring(delimiter + 1)));
            }
        } catch (IOException error) {
            android.util.Log.w("Awqat", "Could not read English strings", error);
        }
        translations = loaded;
    }

    private static String decode(String item) {
        return item.replace("\\n", "\n").replace("\\s", " ");
    }

    static boolean english() { return english; }

    static int layout() { return english ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL; }

    static int direction() { return english ? View.TEXT_DIRECTION_FIRST_STRONG_LTR : View.TEXT_DIRECTION_FIRST_STRONG_RTL; }

    static Locale locale() { return english ? Locale.ENGLISH : Locale.forLanguageTag("ar"); }

    static String previousArrow() { return english ? "‹" : "›"; }

    static String nextArrow() { return english ? "›" : "‹"; }

    static String country(String name) {
        if (!english) return name;
        if ("المغرب".equals(name)) return "Morocco";
        if ("تونس".equals(name)) return "Tunisia";
        return tr(name);
    }

    static String city(String name) {
        if (english && "تونس".equals(name)) return "Tunis";
        return tr(name);
    }

    static String method(PrayerEngine.Method method) {
        return english && method == PrayerEngine.Method.MOROCCO ? "Morocco" : tr(method.label);
    }

    static String calendar(HijriEngine.Calendar calendar) {
        if (!english) return calendar.label;
        String suffix = " · تقديري";
        return calendar.label.endsWith(suffix)
            ? country(calendar.label.substring(0, calendar.label.length() - suffix.length())) + " · Estimate"
            : tr(calendar.label);
    }

    static String tr(String arabic) {
        if (arabic == null) return null;
        return DisplayFormat.digits(english ? translations.getOrDefault(arabic, arabic) : arabic);
    }
}
