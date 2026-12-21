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
        Bundle data = getIntent().getBundleExtra(TimedAlerts.SERVICE_DATA);
        ReminderScene reminder = ReminderScene.read(data);
        FrameLayout backdrop = backdrop(scene(prayer, data), wide, reminder);
        LinearLayout screen = ui.column();
        screen.setClipChildren(false);
        screen.setGravity(Gravity.CENTER);
        backdrop.addView(screen);
        Ui.insetPage(getWindow(), screen, true);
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
        String weekday = reminder.weekday(L10n.locale());
        if (!weekday.isEmpty()) label(contents, ui, weekday, 24, R.color.accent_dark);
        label(contents, ui, getIntent().getStringExtra("title"), 31, R.color.panel_silver_text);
        String body = reminder.screenBody(getIntent().getStringExtra("body"), L10n.locale());
        label(contents, ui, body, 16, R.color.panel_silver_text);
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
        return scene(index, null);
    }

    static int scene(int index, Bundle data) {
        if (index == -1) return ReminderScene.read(data).kind().drawable;
        PrayerEngine.Prayer[] prayers = PrayerEngine.Prayer.values();
        if (index < 0 || index >= prayers.length) return R.drawable.alert_isha;
        boolean early = data != null && "early".equals(data.getString("alertKind"));
        return switch (prayers[index]) {
            case FAJR -> early ? R.drawable.alert_early_fajr : R.drawable.alert_fajr;
            case SUNRISE -> sunriseScene(data);
            case DHUHR -> early ? R.drawable.alert_early_dhuhr : R.drawable.alert_dhuhr;
            case ASR -> early ? R.drawable.alert_early_asr : R.drawable.alert_asr;
            case MAGHRIB -> early ? R.drawable.alert_early_maghrib : R.drawable.alert_maghrib;
            case ISHA -> early ? R.drawable.alert_early_isha : R.drawable.alert_isha;
        };
    }

    private static int sunriseScene(Bundle data) {
        String slot = data == null ? null : data.getString("sunriseSlot");
        if (SunriseAlerts.Slot.BEFORE.name().equals(slot)) return R.drawable.sunrise_before;
        if (SunriseAlerts.Slot.AFTER.name().equals(slot)) return R.drawable.sunrise_after;
        return R.drawable.sunrise_at;
    }

    private FrameLayout backdrop(int drawable, boolean wide, ReminderScene reminder) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff081327);
        ImageView picture = new ImageView(this);
        picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        picture.setImageResource(drawable);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(picture);
        if (reminder.kind() == ReminderScene.Kind.HIJRI && reminder.day() >= 1 && reminder.day() <= 30) {
            View moon = new AlertMoonView(this, reminder.day());
            moon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(moon, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            root.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                int size = Math.round(.65f * Math.min(r - l, b - t));
                int top = Math.round(.47f * (b - t) - size / 2f);
                var params = (FrameLayout.LayoutParams) moon.getLayoutParams();
                if (params.width == size && params.topMargin == top) return;
                params.width = params.height = size;
                params.topMargin = top;
                moon.setLayoutParams(params);
            });
        }
        ShapeDrawable shade = new ShapeDrawable(new RectShape());
        shade.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int width, int height) {
                return new LinearGradient(0, 0, 0, Math.max(1, height),
                        new int[]{0xae041328, 0xb5071329, wide ? 0x99091425 : 0x18071a32, 0xaa041329, 0xcb030d1c},
                        new float[]{0f, .28f, .49f, .68f, 1f}, Shader.TileMode.CLAMP);
            }
        });
        View overlay = new View(this);
        overlay.setBackground(shade);
        root.addView(overlay);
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
