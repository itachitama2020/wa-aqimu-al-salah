package com.awqat.masjid;

import android.app.Activity;
import android.content.Context;

abstract class LocalizedActivity extends Activity {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(L10n.localized(base));
    }

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        // Widgets and shortcuts can open an editor without ever creating MainActivity.
        DriveBackups.get(this);
    }

    final boolean applyAppearance(AppSettings settings) {
        boolean dark = settings.themeMode.isDark(getResources().getConfiguration());
        setTheme(dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        return dark;
    }
}
