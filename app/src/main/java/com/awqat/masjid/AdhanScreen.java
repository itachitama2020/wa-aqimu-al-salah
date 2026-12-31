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
        if (!validSession()) {
            finish();
            return;
        }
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
        boolean snoozable = data != null && TimedAlerts.canSnooze(data, System.currentTimeMillis());
        if (wide) screen.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout contents = ui.column();
        contents.setGravity(Gravity.CENTER);
        ui.pad(contents, 14, 8, 8);
        int fill = LinearLayout.LayoutParams.MATCH_PARENT;
        float cm = getResources().getDisplayMetrics().ydpi / 2.54f;
        android.widget.ScrollView header = new android.widget.ScrollView(this);
        header.setFillViewport(true);
        header.addView(contents);
        screen.addView(header, wide ? new LinearLayout.LayoutParams(0, fill, 1)
                : new LinearLayout.LayoutParams(fill, 0, 1.65f));
        if (!wide) screen.addView(new android.widget.Space(this), new LinearLayout.LayoutParams(fill, 0, 1.35f));
        String weekday = reminder.weekday(L10n.locale());
        if (!weekday.isEmpty()) label(contents, ui, weekday, 24, R.color.accent_dark);
        TextView title = label(contents, ui, getIntent().getStringExtra("title"), 39, R.color.panel_silver_text);
        title.setMaxLines(Integer.MAX_VALUE);
        title.setEllipsize(null);
        title.setShadowLayer(ui.dp(8), 0, 0, 0x82ffdd93);
        title.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b <= t || b-t == ob-ot) return;
            title.getPaint().setShader(new LinearGradient(0, 0, 0, b-t,
                    new int[]{0xffffefbf, 0xffffffff, 0xffffe3a1},
                    new float[]{0f,.46f,1f}, Shader.TileMode.CLAMP));
            title.invalidate();
        });
        String body = reminder.screenBody(getIntent().getStringExtra("body"), L10n.locale());
        if (!android.text.TextUtils.isEmpty(body)) label(contents, ui, body, 16, R.color.panel_silver_text);
        TextView progress = label(contents, ui, "", 15, R.color.panel_silver_text);
        int fallback = data == null ? settings.adhanStopMoves
                : prayer >= 0 ? settings.earlyStopMoves : settings.stopMoves;
        int moves = getIntent().getIntExtra("stopMoves", fallback);
        swipe = new AlertSwipeView(this, moves, snoozable, progress, result -> {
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
            float available = wide ? header.getHeight() : swipe.getTop() - header.getTop();
            float lift = Math.min(cm, Math.max(0, available - ui.dp(200)));
            if (wide) lift = Math.min(lift, Math.max(0, (swipe.getHeight() - swipe.getWidth()) / 2f));
            swipe.setTranslationY(-lift);
            if (moon != null && !wide) {
                int lastLine = 0;
                for (int i = 0; i < contents.getChildCount(); i++) {
                    View line = contents.getChildAt(i);
                    if (line.getVisibility() == View.VISIBLE) lastLine = line.getBottom();
                }
                float textBottom = header.getY() + Math.min(header.getHeight(), lastLine);
                moon.placeBetween(textBottom, swipe.topArrowEdge());
            }
        });
        setContentView(backdrop);
        AlertPresentation.attach(this);
        if (data != null && data.containsKey("screenSound")) {
            soundExpiry = new NotificationSoundExpiry(this, data);
        }
        screen.requestApplyInsets();
    }

    private AlertSwipeView swipe;
    private AlertMoonView moon;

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

    // Distance of the subject below the image midpoint, as a share of the source height.
    static float liftFor(int drawable) {
        if (drawable == R.drawable.alert_fasting) return .19f;
        if (drawable == R.drawable.alert_suhoor) return .21f;
        if (drawable == R.drawable.alert_dhikr_evening) return .12f;
        if (drawable == R.drawable.alert_dhuhr || drawable == R.drawable.alert_isha) return .07f;
        return 0f;
    }

    private FrameLayout backdrop(int drawable, boolean wide, ReminderScene reminder) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff081327);
        ImageView picture = new ImageView(this);
        picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        picture.setImageResource(drawable);
        float lift = liftFor(drawable);
        if (lift == 0) picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        else {
            picture.setScaleType(ImageView.ScaleType.MATRIX);
            picture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                float w = r-l, h = b-t;
                float iw = picture.getDrawable().getIntrinsicWidth(), ih = picture.getDrawable().getIntrinsicHeight();
                float scale = Math.max(w/iw, h/ih);
                float bottom = h/2f + (.5f-lift)*ih*scale;
                android.graphics.Matrix matrix = new android.graphics.Matrix();
                matrix.setScale(scale, scale);
                matrix.postTranslate((w-iw*scale)/2f, bottom-ih*scale);
                picture.setImageMatrix(matrix);
                // Fade the photo into the dark control area instead of stretching its lower edge.
                if (bottom < h && w > 0) {
                    var fade = new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{0x00081327, 0xff081327});
                    picture.setForeground(new android.graphics.drawable.InsetDrawable(fade,
                            0, (int)(bottom-.14f*h), 0, (int)(h-bottom)));
                } else picture.setForeground(null);
            });
        }
        root.addView(picture);
        boolean full = reminder.kind() == ReminderScene.Kind.WHITE_DAYS;
        if (full || (reminder.kind() == ReminderScene.Kind.HIJRI && reminder.day() >= 1 && reminder.day() <= 30)) {
            moon = new AlertMoonView(this, reminder.day(), full);
            root.addView(moon);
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
        // In portrait the moon has a dedicated gap and needs no text scrim.
        if (moon != null && !wide) root.addView(overlay, 1);
        else root.addView(overlay);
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

    private NotificationSoundExpiry soundExpiry;
    private final Runnable expireSnooze = () -> swipe.expireSnooze();

    private boolean validSession() {
        Bundle data = getIntent().getBundleExtra(TimedAlerts.SERVICE_DATA);
        if (data != null && !TimedAlerts.isCurrent(this, data)) return false;
        return !getIntent().getBooleanExtra("playbackScreen", false)
                || AdhanService.ownsScreen(getIntent().getStringExtra("key"), data);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!validSession()) {
            finish();
            return;
        }
        if (soundExpiry != null) soundExpiry.refresh();
        Bundle data = getIntent().getBundleExtra(TimedAlerts.SERVICE_DATA);
        if (swipe != null && data != null && data.containsKey("alertDeadline")) {
            long left = data.getLong("alertDeadline") - System.currentTimeMillis()
                    - java.util.concurrent.TimeUnit.MINUTES.toMillis(data.getInt("minutes"));
            if (left <= 0) swipe.expireSnooze();
            else swipe.postDelayed(expireSnooze, left);
        }
    }

    @Override protected void onDestroy() {
        if (soundExpiry != null) soundExpiry.cancel();
        AlertPresentation.detach(this);
        super.onDestroy();
    }

    @Override protected void onPause() {
        if (swipe != null) {
            swipe.removeCallbacks(expireSnooze);
            swipe.reset();
        }
        super.onPause();
    }
}
