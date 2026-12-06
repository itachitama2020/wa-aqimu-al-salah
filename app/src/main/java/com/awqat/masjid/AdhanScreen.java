package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class AdhanScreen extends LocalizedActivity {
    @Override protected void onCreate(Bundle state) {
        boolean dark = applyAppearance(new AppSettings(this));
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
        LinearLayout contents = ui.column();
        contents.setGravity(Gravity.CENTER);
        ui.pad(contents, 26, 32, 32);
        screen.addView(contents);
        Ui.insetPage(getWindow(), screen, true);
        TextView heading = ui.text(getIntent().getStringExtra("title"), 35, getColor(R.color.panel_silver_text), true);
        heading.setGravity(Gravity.CENTER);
        contents.addView(heading);
        TextView detail = ui.text(getIntent().getStringExtra("body"), 17, getColor(R.color.accent_dark), false);
        detail.setGravity(Gravity.CENTER);
        contents.addView(detail);
        ui.gap(contents, 22);
        contents.addView(ui.button(tr("إيقاف الصوت"), false, () -> {
            AlertScheduler.stopAdhan(this);
            close();
        }));
        ui.gap(contents, 8);
        contents.addView(ui.button(tr("إغلاق"), false, this::close));
        setContentView(screen);
        screen.requestApplyInsets();
    }

    private void close() {
        AlertScheduler.clearAdhanScreen(this, getIntent().getStringExtra("key"));
        finish();
    }
}
