package com.awqat.masjid;

import android.content.res.Configuration;

import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class AdhanScreen extends LocalizedActivity {
    @Override protected void onCreate(Bundle state) {
        AppSettings settings = new AppSettings(this);
        boolean dark = applyAppearance(settings);
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        Ui.applyColors(this, dark);
        Ui ui = new Ui(this);
        LinearLayout screen = ui.column();
        screen.setGravity(Gravity.CENTER);
        screen.setBackgroundColor(getColor(R.color.panel_background));
        Bundle data = getIntent().getBundleExtra(TimedAlerts.SERVICE_DATA);
        boolean snoozable = data != null && TimedAlerts.canSnooze(data.getInt("snoozes"), data.getInt("limit"));
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (wide) screen.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout contents = ui.column();
        contents.setGravity(Gravity.CENTER);
        ui.pad(contents, 14, 8, 8);
        int fill = LinearLayout.LayoutParams.MATCH_PARENT;
        android.widget.ScrollView header = new android.widget.ScrollView(this);
        header.setFillViewport(true);
        header.addView(contents);
        screen.addView(header, wide ? new LinearLayout.LayoutParams(0, fill, 1)
                : new LinearLayout.LayoutParams(fill, 0, 3));
        label(contents, ui, getIntent().getStringExtra("title"), 31, R.color.panel_silver_text);
        label(contents, ui, getIntent().getStringExtra("body"), 16, R.color.panel_silver_text);
        ui.gap(contents, 20);
        TextView hint = label(contents, ui, "", 18, R.color.accent_dark);
        hint.setMinLines(2);
        TextView progress = label(contents, ui, "", 15, R.color.panel_silver_text);
        swipe = new AlertSwipeView(this, settings.stopMoves, snoozable, hint, progress, result -> {
            if (data != null) {
                if (!TimedAlerts.complete(this, data, result == AlertGesture.Result.SNOOZE)) {
                    android.widget.Toast.makeText(this, R.string.swipe_failed, android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
            } else {
                String key = getIntent().getStringExtra("key");
                AdhanService.stopScreenPrayer(key);
                AlertScheduler.clearAdhanScreen(this, key);
            }
            finish();
        });
        screen.addView(swipe, wide ? new LinearLayout.LayoutParams(0, fill, 1)
                : new LinearLayout.LayoutParams(fill, 0, 2));
        setContentView(screen);
        screen.requestApplyInsets();
    }

    private AlertSwipeView swipe;

    private TextView label(LinearLayout parent, Ui ui, String value, int size, int color) {
        TextView text = ui.text(value, size, getColor(color), true);
        text.setGravity(Gravity.CENTER);
        text.setMaxLines(2);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        parent.addView(text);
        return text;
    }

    @Override protected void onResume() {
        super.onResume();
        Bundle data = getIntent().getBundleExtra(TimedAlerts.SERVICE_DATA);
        if (data != null && !TimedAlerts.isCurrent(this, data)) finish();
    }

    @Override protected void onPause() {
        if (swipe != null) swipe.reset();
        super.onPause();
    }
}
