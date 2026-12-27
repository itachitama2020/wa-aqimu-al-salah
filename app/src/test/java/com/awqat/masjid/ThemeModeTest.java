package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Configuration;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "notnight")
public final class ThemeModeTest {
    @Test public void aFreshInstallFollowsThePhoneAndLegacyChoicesStayExplicit() {
        Context app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().clear().apply();
        assertEquals(AppSettings.ThemeMode.SYSTEM, new AppSettings(app).themeMode);
        prefs.edit().putBoolean("darkTheme", true).apply();
        assertEquals(AppSettings.ThemeMode.DARK, new AppSettings(app).themeMode);
        prefs.edit().putBoolean("darkTheme", false).apply();
        assertEquals(AppSettings.ThemeMode.LIGHT, new AppSettings(app).themeMode);
        prefs.edit().putString(AppSettings.THEME_MODE_KEY, "SYSTEM").apply();
        assertEquals(AppSettings.ThemeMode.SYSTEM, new AppSettings(app).themeMode);
    }

    @Test public void backupRoundTripPreservesFollowPhoneEvenWhenLegacyDarkIsPresent() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().clear().putBoolean("darkTheme", true).apply();
        BackupData previous = BackupData.capture(app);
        AppSettings settings = new AppSettings(app);
        settings.themeMode = AppSettings.ThemeMode.SYSTEM;
        settings.save();
        BackupData selected = BackupData.decode(BackupData.capture(app).encode());

        previous.restore(app);
        assertEquals(AppSettings.ThemeMode.DARK, new AppSettings(app).themeMode);
        selected.restore(app);
        assertEquals(AppSettings.ThemeMode.SYSTEM, new AppSettings(app).themeMode);
    }

    @Test public void changingPhoneModeUpdatesSystemThemeAndLeavesFixedThemesInPlace() {
        Context app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().clear().apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertTrue(lightStatusBar(controller.get()));
            controller.configurationChange(withNightMode(controller.get(), Configuration.UI_MODE_NIGHT_YES));
            assertFalse(lightStatusBar(controller.get()));
            assertFalse(prefs.contains(AppSettings.THEME_MODE_KEY));
        }
        prefs.edit().putString(AppSettings.THEME_MODE_KEY, "LIGHT").apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.configurationChange(withNightMode(controller.get(), Configuration.UI_MODE_NIGHT_YES));
            assertTrue(lightStatusBar(controller.get()));
        }
        prefs.edit().putString(AppSettings.THEME_MODE_KEY, "DARK").apply();
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            controller.configurationChange(withNightMode(controller.get(), Configuration.UI_MODE_NIGHT_NO));
            assertFalse(lightStatusBar(controller.get()));
        }
    }

    @Test public void calmIsIndependentOfNightModeAndSurvivesBackup() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(app);
        settings.themeMode = AppSettings.ThemeMode.CALM;
        settings.save();
        BackupData saved = BackupData.decode(BackupData.capture(app).encode());
        settings.themeMode = AppSettings.ThemeMode.DARK;
        settings.save();
        saved.restore(app);
        assertEquals(AppSettings.ThemeMode.CALM, new AppSettings(app).themeMode);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertTrue(controller.get().calm());
            assertFalse(lightStatusBar(controller.get()));
            assertEquals(app.getColor(R.color.surface_card_calm), Ui.PAPER);
            controller.configurationChange(withNightMode(controller.get(), Configuration.UI_MODE_NIGHT_YES));
            assertTrue(controller.get().calm());
            assertEquals(app.getColor(R.color.surface_card_calm), Ui.PAPER);
        }
    }

    private static Configuration withNightMode(MainActivity activity, int mode) {
        Configuration changed = new Configuration(activity.getResources().getConfiguration());
        changed.uiMode = (changed.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | mode;
        return changed;
    }

    private static boolean lightStatusBar(MainActivity activity) {
        var attrs = activity.obtainStyledAttributes(new int[]{android.R.attr.windowLightStatusBar});
        try {
            return attrs.getBoolean(0, false);
        } finally {
            attrs.recycle();
        }
    }
}
