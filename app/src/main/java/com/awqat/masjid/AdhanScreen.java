package com.awqat.masjid;

import android.content.res.Configuration;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.shapes.RectShape;
import android.graphics.drawable.ShapeDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int prayer = getIntent().getIntExtra("prayer", -1);
        FrameLayout backdrop = backdrop(prayer, wide);
        LinearLayout screen = ui.column();
        screen.setClipChildren(false);
        screen.setGravity(Gravity.CENTER);
        backdrop.addView(screen);
        Ui.insetPage(getWindow(), screen, true);
        Bundle data = getIntent().getBundleExtra(TimedAlerts.SERVICE_DATA);
        boolean snoozable = data != null && TimedAlerts.canSnooze(data.getInt("snoozes"), data.getInt("limit"));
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
        int fallback = data == null ? settings.adhanStopMoves
                : prayer >= 0 ? settings.earlyStopMoves : settings.stopMoves;
        int moves = getIntent().getIntExtra("stopMoves", fallback);
        swipe = new AlertSwipeView(this, moves, snoozable, hint, progress, result -> {
            if (data != null) {
                if (!TimedAlerts.complete(this, data, result == AlertGesture.Result.SNOOZE)) {
                    swipe.retry();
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
        // Move the touch surface with its artwork. Leave room for the header on short screens.
        screen.addOnLayoutChangeListener((v, left, top, right, bottom, ol, ot, or, ob) -> {
            float cm = getResources().getDisplayMetrics().ydpi / 2.54f;
            float lift = Math.min(cm, Math.max(0, header.getHeight() - ui.dp(200)));
            if (wide) lift = Math.min(lift, Math.max(0, (swipe.getHeight() - swipe.getWidth()) / 2f));
            swipe.setTranslationY(-lift);
            if (!wide) {
                int padding = Math.round(lift);
                if (header.getPaddingBottom() != padding) header.setPadding(0, 0, 0, padding);
            }
        });
        setContentView(backdrop);
        AlertPresentation.attach(this);
        screen.requestApplyInsets();
    }

    private AlertSwipeView swipe;

    static int scene(int index) {
        PrayerEngine.Prayer[] prayers = PrayerEngine.Prayer.values();
        if (index < 0 || index >= prayers.length) return R.drawable.alert_isha;
        return switch (prayers[index]) {
            case FAJR -> R.drawable.alert_fajr;
            case SUNRISE -> R.drawable.sunrise_at;
            case DHUHR -> R.drawable.alert_dhuhr;
            case ASR -> R.drawable.alert_asr;
            case MAGHRIB -> R.drawable.alert_maghrib;
            case ISHA -> R.drawable.alert_isha;
        };
    }

    static int scene(int prayer, Bundle data) {
        if (prayer == PrayerEngine.Prayer.SUNRISE.ordinal() && data != null) {
            String slot = data.getString("sunriseSlot");
            if (SunriseAlerts.Slot.BEFORE.name().equals(slot)) return R.drawable.sunrise_before;
            if (SunriseAlerts.Slot.AFTER.name().equals(slot)) return R.drawable.sunrise_after;
        }
        return scene(prayer);
    }

    private FrameLayout backdrop(int prayer, boolean wide) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff081327);
        ImageView picture = new ImageView(this);
        picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        picture.setImageResource(scene(prayer, getIntent().getBundleExtra(TimedAlerts.SERVICE_DATA)));
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(picture);
        ShapeDrawable shade = new ShapeDrawable(new RectShape());
        shade.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int width, int height) {
                return new LinearGradient(0, 0, 0, Math.max(1, height),
                        new int[]{0xae041328, 0xb5071329, wide ? 0x99091425 : 0x18071a32, 0xaa041329, 0xcb030d1c},
                        new float[]{0f, .28f, .49f, .68f, 1f}, Shader.TileMode.CLAMP);
            }
        });
        picture.setForeground(shade);
        return root;
    }

    private TextView label(LinearLayout parent, Ui ui, String value, int size, int color) {
        TextView text = ui.text(value, size, getColor(color), true);
        text.setGravity(Gravity.CENTER);
        text.setShadowLayer(ui.dp(5), 0, ui.dp(1), 0x99000000);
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

    @Override protected void onDestroy() {
        AlertPresentation.detach(this);
        super.onDestroy();
    }

    @Override protected void onPause() {
        if (swipe != null) swipe.reset();
        super.onPause();
    }
}
