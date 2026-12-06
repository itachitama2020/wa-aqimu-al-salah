package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;
import static com.awqat.masjid.DisplayFormat.digits;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Surface;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

public final class CompanionActivity extends LocalizedActivity implements SensorEventListener {
    private Ui ui;
    private int background;
    private int accent;
    private int foreground;
    private int muted;
    private int cardColor;
    private int subtle;
    private boolean dark;
    private int panelColor, panelText, panelGold, panelMuted;
    private static final String[] PRAYERS = {"الفجر", "الظهر", "العصر", "المغرب", "العشاء"};
    private static final String[] DIRECTIONS = {
            "الشمال", "الشمال الشرقي", "الشرق", "الجنوب الشرقي",
            "الجنوب", "الجنوب الغربي", "الغرب", "الشمال الغربي"
    };
    private static final String[] CARDINALS = {"شمال", "شرق", "جنوب", "غرب"};
    private static final String[] DHIKR = {"سبحان الله", "الحمد لله", "الله أكبر"};
    private static final String[] DHIKR_KEYS = {"tasbih", "tahmid", "takbir"};
    private static final int POST_PRAYER_GOAL = 33;

    private final float[] rotationMatrix = new float[9];
    private final float[] displayMatrix = new float[9];
    private final float[] orientation = new float[3];
    private final float[] acceleration = new float[3];
    private final float[] magneticField = new float[3];
    private boolean hasAcceleration;
    private boolean hasMagneticField;
    private boolean compassSensorActive;
    private boolean compassReliable = true;
    private double heading = Double.NaN;
    private double declination;
    private double bearing;
    private TextView compassStatus;
    private CompassDial compassDial;
    private SensorManager sensors;

    private SharedPreferences storage;
    private LinearLayout content;
    private ZoneId zone;
    private LocalDate trackedDate;
    private TextView trackerDate;
    private TextView trackerProgress;
    private ProgressBar trackerBar;
    private TextView trackerNext;
    private final CheckBox[] prayerChecks = new CheckBox[PRAYERS.length];
    private boolean renderingTracker;

    @Override
    protected void onCreate(Bundle savedState) {
        dark = new AppSettings(this).darkTheme;
        if (dark) setTheme(R.style.AppTheme_Dark);
        super.onCreate(savedState);
        Ui.applyColors(this, dark);
        ui = new Ui(this);
        background = Ui.BG;
        accent = Ui.ACCENT;
        foreground = Ui.INK;
        muted = Ui.SUB;
        cardColor = Ui.PAPER;
        subtle = Ui.SOFT;
        panelColor = getColor(R.color.panel_background);
        panelText = getColor(R.color.panel_silver_text);
        panelGold = getColor(R.color.accent_dark);
        panelMuted = getColor(R.color.panel_motion_track);
        storage = getSharedPreferences("companion", MODE_PRIVATE);
        zone = readZone();
        createLayout();

        String page = getIntent().getStringExtra("page");
        if ("qibla".equals(page)) {
            showQibla();
        } else if ("dhikr".equals(page)) {
            showDhikr();
        } else {
            trackedDate = savedState == null ? LocalDate.now(zone)
                    : LocalDate.ofEpochDay(savedState.getLong("trackedDay", LocalDate.now(zone).toEpochDay()));
            showTracker();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (trackedDate != null) {
            outState.putLong("trackedDay", trackedDate.toEpochDay());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (compassDial != null) {
            startCompass();
        }
        if (trackerDate != null) {
            refreshTracker();
        }
    }

    @Override
    protected void onPause() {
        if (sensors != null) {
            sensors.unregisterListener(this);
        }
        compassSensorActive = false;
        super.onPause();
    }

    private ZoneId readZone() {
        String value = getIntent().getStringExtra("zone");
        if (value != null) {
            try {
                return ZoneId.of(value);
            } catch (java.time.DateTimeException ignored) {
                return ZoneId.systemDefault();
            }
        }
        return ZoneId.systemDefault();
    }

    private void createLayout() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(background);
        scroll.setLayoutDirection(L10n.layout());
        content = column();
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        Ui.insetPage(getWindow(), scroll, dark);
        content.setPadding(dp(20), dp(12), dp(20), dp(24));
        setContentView(scroll);
        scroll.requestApplyInsets();
    }

    private void heading(String title) {
        setTitle(title);
        LinearLayout bar = row();
        TextView back = button(tr("رجوع"), false);
        back.setOnClickListener(view -> finish());
        bar.addView(back);
        content.addView(bar, spaced(-1, -2, 14));

        TextView label = text(title, 31, foreground, true);
        setHeading(label);
        content.addView(label, spaced(-1, -2, 14));
    }

    private void showQibla() {
        heading(tr("اتجاه القبلة"));
        double latitude = getIntent().getDoubleExtra("latitude", Double.NaN);
        double longitude = getIntent().getDoubleExtra("longitude", Double.NaN);
        bearing = QiblaBearing.from(latitude, longitude);

        LinearLayout panel = card(content, panelColor);
        String locationName = getIntent().getStringExtra("locationName");
        if (locationName != null && !locationName.trim().isEmpty()) {
            TextView place = text(locationName, 16, panelText, false);
            place.setGravity(Gravity.CENTER);
            panel.addView(place, spaced(-1, -2, 8));
        }
        if (!Double.isFinite(bearing)) {
            String message = Double.isFinite(latitude) && Double.isFinite(longitude)
                    ? tr("يتعذّر تحديد اتجاه واحد للقبلة من هذه الإحداثيات.")
                    : tr("اختر مدينتك أو موقعك في الإعدادات لحساب اتجاه القبلة.");
            panel.addView(text(message, 18, Color.WHITE, true));
            return;
        }

        TextView direction = text(digits(String.format(L10n.locale(), tr("%d° من الشمال الحقيقي"), degree(bearing))),
                22, Color.WHITE, true);
        direction.setGravity(Gravity.CENTER);
        panel.addView(direction, spaced(-1, -2, 4));
        TextView directionName = text(tr(DIRECTIONS[(int) Math.round(bearing / 45) % 8]),
                15, panelText, false);
        directionName.setGravity(Gravity.CENTER);
        panel.addView(directionName);

        compassDial = new CompassDial(this);
        compassDial.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        panel.addView(compassDial, spaced(-1, dp(255), 6));
        compassStatus = text(tr("جارٍ البحث عن حساس البوصلة…"), 15, Color.WHITE, false);
        compassStatus.setGravity(Gravity.CENTER);
        compassStatus.setMinLines(2);
        panel.addView(compassStatus, spaced(-1, -2, 10));
        content.addView(text(tr("ضع الهاتف أفقيًا وأبعده عن المعادن. تعتمد زاوية القبلة على الموقع المحدد في التطبيق."),
                15, muted, false));

        declination = new GeomagneticField((float) latitude, (float) longitude, 0,
                System.currentTimeMillis()).getDeclination();
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
    }

    private void startCompass() {
        heading = Double.NaN;
        hasAcceleration = false;
        hasMagneticField = false;
        compassReliable = true;
        compassDial.invalidate();
        if (sensors == null) {
            compassStatus.setText(tr("حساس البوصلة غير متاح. الرسم ثابت والشمال في الأعلى."));
            return;
        }

        Sensor rotation = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (rotation != null) {
            compassSensorActive = sensors.registerListener(this, rotation, SensorManager.SENSOR_DELAY_UI);
        }
        if (!compassSensorActive) {
            Sensor accel = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            Sensor magnet = sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
            if (accel != null && magnet != null) {
                compassSensorActive = sensors.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
                        && sensors.registerListener(this, magnet, SensorManager.SENSOR_DELAY_UI);
            }
        }

        if (compassSensorActive) {
            compassStatus.setText(tr("ضع الهاتف أفقيًا لقراءة اتجاه القبلة."));
        } else {
            sensors.unregisterListener(this);
            compassStatus.setText(tr("حساس البوصلة غير متاح. الرسم ثابت والشمال في الأعلى."));
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!compassSensorActive) {
            return;
        }
        switch (event.sensor.getType()) {
            case Sensor.TYPE_ROTATION_VECTOR:
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
                break;
            case Sensor.TYPE_ACCELEROMETER:
                System.arraycopy(event.values, 0, acceleration, 0, 3);
                hasAcceleration = true;
                break;
            case Sensor.TYPE_MAGNETIC_FIELD:
                System.arraycopy(event.values, 0, magneticField, 0, 3);
                hasMagneticField = true;
                break;
            default:
                return;
        }
        if (event.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR
                && (!hasAcceleration || !hasMagneticField || !SensorManager.getRotationMatrix(
                        rotationMatrix, null, acceleration, magneticField))) {
            return;
        }

        int axisX = SensorManager.AXIS_X;
        int axisY = SensorManager.AXIS_Y;
        Display display = Build.VERSION.SDK_INT >= 30 ? getDisplay() : getWindowManager().getDefaultDisplay();
        int displayRotation = display == null ? Surface.ROTATION_0 : display.getRotation();
        switch (displayRotation) {
            case Surface.ROTATION_90:
                axisX = SensorManager.AXIS_Y;
                axisY = SensorManager.AXIS_MINUS_X;
                break;
            case Surface.ROTATION_180:
                axisX = SensorManager.AXIS_MINUS_X;
                axisY = SensorManager.AXIS_MINUS_Y;
                break;
            case Surface.ROTATION_270:
                axisX = SensorManager.AXIS_MINUS_Y;
                axisY = SensorManager.AXIS_X;
                break;
            default:
                break;
        }
        SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, displayMatrix);
        SensorManager.getOrientation(displayMatrix, orientation);
        if (Math.abs(orientation[1]) > 1.05 || Math.abs(orientation[2]) > 1.05) {
            updateCompassStatus(tr("ضع الهاتف أفقيًا لقراءة اتجاه القبلة."));
            return;
        }

        double reading = QiblaBearing.normalize(Math.toDegrees(orientation[0]) + declination);
        heading = Double.isFinite(heading)
                ? QiblaBearing.normalize(heading + 0.22 * QiblaBearing.difference(reading, heading))
                : reading;
        compassDial.postInvalidateOnAnimation();

        if (!compassReliable) {
            updateCompassStatus(tr("حرّك الهاتف على شكل رقم ٨ لمعايرة البوصلة."));
            return;
        }
        double offset = QiblaBearing.difference(bearing, heading);
        if (Math.abs(offset) <= 4) {
            updateCompassStatus(tr("أعلى الهاتف يشير إلى القبلة."));
        } else {
            updateCompassStatus(digits(String.format(L10n.locale(), tr("أدر الهاتف %d° نحو %s."),
                    Math.round(Math.abs(offset)), offset > 0 ? tr("اليمين") : tr("اليسار"))));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        if (sensor.getType() == Sensor.TYPE_ROTATION_VECTOR
                || sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) {
            compassReliable = accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM;
        }
    }

    private void updateCompassStatus(String status) {
        if (!status.contentEquals(compassStatus.getText())) {
            compassStatus.setText(status);
        }
    }

    private static long degree(double value) {
        return Math.round(value) % 360;
    }

    private final class CompassDial extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path pointer = new Path();

        CompassDial(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float centerX = getWidth() / 2f;
            float centerY = getHeight() / 2f;
            float radius = Math.min(centerX, centerY) - dp(13);
            if (radius <= 0) {
                return;
            }

            double deviceHeading = Double.isFinite(heading) ? heading : 0;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(panelMuted);
            canvas.drawCircle(centerX, centerY, radius, paint);
            canvas.drawCircle(centerX, centerY, radius * .69f, paint);
            for (int mark = 0; mark < 60; mark++) {
                double angle = Math.toRadians(mark * 6 - deviceHeading);
                float outer = radius - dp(4);
                float inner = outer - dp(mark % 5 == 0 ? 11 : 5);
                float x = (float) Math.sin(angle);
                float y = (float) -Math.cos(angle);
                paint.setColor(mark % 5 == 0 ? panelText : panelMuted);
                canvas.drawLine(centerX + x * inner, centerY + y * inner,
                        centerX + x * outer, centerY + y * outer, paint);
            }

            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(dp(12));
            for (int cardinal = 0; cardinal < CARDINALS.length; cardinal++) {
                double angle = Math.toRadians(cardinal * 90 - deviceHeading);
                float x = centerX + (float) Math.sin(angle) * radius * .78f;
                float y = centerY - (float) Math.cos(angle) * radius * .78f;
                paint.setColor(cardinal == 0 ? panelGold : panelText);
                canvas.drawText(tr(CARDINALS[cardinal]), x, y - (paint.ascent() + paint.descent()) / 2, paint);
            }

            canvas.save();
            canvas.translate(centerX, centerY);
            canvas.rotate((float) (bearing - deviceHeading));
            paint.setColor(panelMuted);
            canvas.drawRoundRect(-dp(2), -radius * .51f, dp(2), radius * .32f, dp(2), dp(2), paint);
            paint.setColor(panelGold);
            pointer.reset();
            pointer.moveTo(0, -radius * .64f);
            pointer.lineTo(radius * .12f, -radius * .35f);
            pointer.lineTo(0, -radius * .42f);
            pointer.lineTo(-radius * .12f, -radius * .35f);
            pointer.close();
            canvas.drawPath(pointer, paint);
            canvas.drawCircle(0, 0, dp(5), paint);
            canvas.restore();

            paint.setColor(Color.WHITE);
            canvas.drawCircle(centerX, centerY - radius, dp(3), paint);
        }
    }

    private void showDhikr() {
        heading(tr("التسبيح"));
        TextView reader = button(tr("أذكار الصباح والمساء والنوم"), false);
        reader.setOnClickListener(view -> startActivity(new Intent(this, AdhkarActivity.class)));
        content.addView(reader, spaced(-1, -2, 12));
        LinearLayout panel = card(content, cardColor);
        TextView title = text(tr("أذكار بعد الصلاة"), 21, foreground, true);
        setHeading(title);
        panel.addView(title, spaced(-1, -2, 4));
        panel.addView(text(tr("اضغط على الذكر لإضافة مرة."), 14, muted, false), spaced(-1, -2, 10));

        TextView[] values = new TextView[DHIKR.length];
        ProgressBar[] progress = new ProgressBar[DHIKR.length];
        LinearLayout[] counters = new LinearLayout[DHIKR.length];
        for (int index = 0; index < DHIKR.length; index++) {
            final int itemIndex = index;
            LinearLayout tile = column();
            tile.setPadding(dp(12), dp(9), dp(12), dp(8));
            tile.setMinimumHeight(dp(60));
            tile.setBackground(actionBackground(subtle));
            tile.setFocusable(true);
            tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            counters[index] = tile;

            LinearLayout labels = row();
            TextView name = text(DHIKR[index], 18, foreground, true);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            labels.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            values[index] = text("", 16, accent, true);
            values[index].setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            labels.addView(values[index]);
            tile.addView(labels, spaced(-1, -2, 6));
            progress[index] = progressBar(POST_PRAYER_GOAL);
            tile.addView(progress[index], new LinearLayout.LayoutParams(-1, dp(4)));
            panel.addView(tile, spaced(-1, -2, 8));

            tile.setOnClickListener(view -> {
                int count = dhikrCount(itemIndex);
                if (count < POST_PRAYER_GOAL) {
                    storage.edit().putInt(DHIKR_KEYS[itemIndex], count + 1).apply();
                    refreshDhikr(itemIndex, values, progress, counters);
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
            });
            refreshDhikr(index, values, progress, counters);
        }

        TextView completion = text(tr("تمام المائة\nلا إله إلا الله وحده لا شريك له، له الملك وله الحمد وهو على كل شيء قدير."),
                16, foreground, false);
        panel.addView(completion, spaced(-1, -2, 8));
        TextView source = button(tr("صحيح مسلم ٥٩٧"), false);
        source.setOnClickListener(view -> openDhikrSource());
        panel.addView(source, spaced(-1, -2, 8));
        TextView reset = button(tr("بدء جلسة جديدة"), false);
        reset.setOnClickListener(view -> {
            int total = 0;
            for (int index = 0; index < DHIKR.length; index++) {
                total += dhikrCount(index);
            }
            if (total > 0) {
                confirmReset(tr("بدء جلسة جديدة"), tr("ستعود عدادات أذكار الصلاة إلى الصفر."), () -> {
                    SharedPreferences.Editor update = storage.edit();
                    for (String key : DHIKR_KEYS) {
                        update.remove(key);
                    }
                    update.apply();
                    for (int index = 0; index < DHIKR.length; index++) {
                        refreshDhikr(index, values, progress, counters);
                    }
                });
            }
        });
        panel.addView(reset);

        LinearLayout free = card(content, cardColor);
        TextView freeTitle = text(tr("عداد حر"), 21, foreground, true);
        setHeading(freeTitle);
        free.addView(freeTitle, spaced(-1, -2, 8));
        TextView countLabel = text(number(storage.getInt("freeDhikr", 0)), 34, accent, true);
        countLabel.setGravity(Gravity.CENTER);
        free.addView(countLabel, spaced(-1, -2, 8));
        TextView add = button(tr("زيادة العدد"), true);
        add.setOnClickListener(view -> {
            int count = storage.getInt("freeDhikr", 0);
            if (count < Integer.MAX_VALUE) {
                storage.edit().putInt("freeDhikr", count + 1).apply();
                countLabel.setText(number(count + 1));
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
        });
        free.addView(add, spaced(-1, -2, 7));
        TextView clear = button(tr("تصفير العداد"), false);
        clear.setOnClickListener(view -> {
            if (storage.getInt("freeDhikr", 0) > 0) {
                confirmReset(tr("تصفير العداد"), tr("سيعود العداد الحر إلى الصفر."), () -> {
                    storage.edit().remove("freeDhikr").apply();
                    countLabel.setText(number(0));
                });
            }
        });
        free.addView(clear);
    }

    private void openDhikrSource() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://sunnah.com/muslim:597a")));
        } catch (ActivityNotFoundException ignored) {
            ui.showDialog(new AlertDialog.Builder(this).setTitle(tr("مصدر الذكر"))
                    .setMessage(tr("صحيح مسلم، كتاب المساجد ومواضع الصلاة، الحديث ٥٩٧."))
                    .setPositiveButton(tr("حسنًا"), null).create());
        }
    }

    private void confirmReset(String title, String message, Runnable reset) {
        ui.showDialog(new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setNegativeButton(tr("إلغاء"), null)
                .setPositiveButton(tr("تصفير"), (dialog, which) -> reset.run()).create());
    }

    private int dhikrCount(int index) {
        return storage.getInt(DHIKR_KEYS[index], 0);
    }

    private void refreshDhikr(int index, TextView[] values, ProgressBar[] progress, LinearLayout[] counters) {
        int count = dhikrCount(index);
        String status = digits(String.format(L10n.locale(), tr("%d من %d"), count, POST_PRAYER_GOAL));
        values[index].setText(status);
        progress[index].setProgress(count);
        counters[index].setContentDescription(DHIKR[index] + "، " + status);
    }

    private void showTracker() {
        heading(tr("سجل الصلاة"));
        LinearLayout summary = card(content, panelColor);
        trackerDate = text("", 20, Color.WHITE, true);
        trackerDate.setGravity(Gravity.CENTER);
        summary.addView(trackerDate, spaced(-1, -2, 9));
        trackerProgress = text("", 16, Color.WHITE, false);
        trackerProgress.setGravity(Gravity.CENTER);
        summary.addView(trackerProgress, spaced(-1, -2, 6));
        trackerBar = progressBar(PRAYERS.length);
        trackerBar.setProgressTintList(ColorStateList.valueOf(panelGold));
        trackerBar.setProgressBackgroundTintList(ColorStateList.valueOf(panelMuted));
        summary.addView(trackerBar, spaced(-1, dp(6), 16));

        LinearLayout navigation = row();
        TextView previous = button(tr("السابق"), false);
        previous.setOnClickListener(view -> {
            trackedDate = trackedDate.minusDays(1);
            refreshTracker();
        });
        navigation.addView(previous, weighted(5));
        TextView datePicker = button(tr("اختر يومًا"), false);
        datePicker.setOnClickListener(view -> pickTrackerDate());
        navigation.addView(datePicker, weighted(5));
        trackerNext = button(tr("التالي"), false);
        trackerNext.setOnClickListener(view -> {
            if (trackedDate.isBefore(LocalDate.now(zone))) {
                trackedDate = trackedDate.plusDays(1);
                refreshTracker();
            }
        });
        navigation.addView(trackerNext, weighted(0));
        summary.addView(navigation);

        LinearLayout prayers = card(content, cardColor);
        TextView prompt = text(tr("سجّل الصلوات التي أديتها"), 18, foreground, true);
        prayers.addView(prompt, spaced(-1, -2, 5));
        for (int index = 0; index < PRAYERS.length; index++) {
            final int prayerIndex = index;
            CheckBox check = new CheckBox(this);
            check.setLayoutDirection(L10n.layout());
            check.setTextSize(18);
            check.setTextColor(foreground);
            check.setMinimumHeight(dp(52));
            check.setCompoundDrawablePadding(dp(8));
            check.setButtonTintList(ColorStateList.valueOf(accent));
            check.setOnCheckedChangeListener((view, checked) -> {
                if (!renderingTracker) {
                    int mask = trackerMask();
                    int prayer = 1 << prayerIndex;
                    int changed = checked ? mask | prayer : mask & ~prayer;
                    String key = "prayers_" + trackedDate;
                    SharedPreferences.Editor update = storage.edit();
                    if (changed == 0) {
                        update.remove(key);
                    } else {
                        update.putInt(key, changed);
                    }
                    update.apply();
                    updateTrackerProgress(changed);
                }
            });
            prayerChecks[index] = check;
            prayers.addView(check, new LinearLayout.LayoutParams(-1, -2));
        }
        refreshTracker();
    }

    private void pickTrackerDate() {
        DatePickerDialog dialog = new DatePickerDialog(this, (view, year, month, day) -> {
            LocalDate picked = LocalDate.of(year, month + 1, day);
            if (!picked.isAfter(LocalDate.now(zone))) {
                trackedDate = picked;
                refreshTracker();
            }
        }, trackedDate.getYear(), trackedDate.getMonthValue() - 1, trackedDate.getDayOfMonth());
        long lastDay = LocalDate.now(zone).atTime(LocalTime.NOON).atZone(ZoneId.systemDefault())
                .toInstant().toEpochMilli();
        dialog.getDatePicker().setMaxDate(lastDay);
        dialog.getDatePicker().setLayoutDirection(L10n.layout());
        dialog.setButton(DialogInterface.BUTTON_POSITIVE, tr("اختيار"), dialog);
        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, tr("إلغاء"), dialog);
        ui.showDialog(dialog);
    }

    private int trackerMask() {
        return storage.getInt("prayers_" + trackedDate, 0);
    }

    private void refreshTracker() {
        LocalDate today = LocalDate.now(zone);
        if (trackedDate.isAfter(today)) {
            trackedDate = today;
        }
        boolean canGoForward = trackedDate.isBefore(today);
        trackerNext.setEnabled(canGoForward);
        trackerNext.setAlpha(canGoForward ? 1 : .45f);
        trackerDate.setText(DisplayFormat.gregorianLabel(trackedDate));
        int mask = trackerMask();
        renderingTracker = true;
        for (int index = 0; index < PRAYERS.length; index++) {
            String label = index == 1 && trackedDate.getDayOfWeek() == DayOfWeek.FRIDAY
                    ? tr("الظهر / الجمعة") : tr(PRAYERS[index]);
            prayerChecks[index].setText(label);
            prayerChecks[index].setChecked((mask & (1 << index)) != 0);
        }
        renderingTracker = false;
        updateTrackerProgress(mask);
    }

    private void updateTrackerProgress(int mask) {
        int marked = Integer.bitCount(mask);
        trackerProgress.setText(digits(String.format(L10n.locale(), tr("%d من %d صلوات"), marked, PRAYERS.length)));
        trackerBar.setProgress(marked);
    }

    private LinearLayout card(LinearLayout parent, int color) {
        LinearLayout panel = column();
        panel.setPadding(dp(15), dp(15), dp(15), dp(15));
        panel.setBackground(color == cardColor ? ui.cardSurface() : rounded(color, Ui.CARD_RADIUS_DP));
        parent.addView(panel, spaced(-1, -2, 12));
        return panel;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutDirection(L10n.layout());
        return column;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutDirection(L10n.layout());
        return row;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setTextDirection(L10n.direction());
        if (bold) {
            label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return label;
    }

    private TextView button(String label, boolean primary) {
        return ui.button(label, primary, null);
    }

    private void setHeading(View label) {
        if (Build.VERSION.SDK_INT >= 28) {
            label.setAccessibilityHeading(true);
        }
    }

    private ProgressBar progressBar(int max) {
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(max);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.LINE));
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return bar;
    }

    private GradientDrawable rounded(int fill, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private RippleDrawable actionBackground(int fill) {
        int ink = fill == panelColor ? 0x33FFFFFF : 0x296A4619;
        return new RippleDrawable(ColorStateList.valueOf(ink), rounded(fill, 12), rounded(Color.WHITE, 12));
    }

    private LinearLayout.LayoutParams spaced(int width, int height, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.bottomMargin = dp(bottom);
        return params;
    }

    private LinearLayout.LayoutParams weighted(int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginEnd(dp(margin));
        return params;
    }

    private String number(int value) {
        return digits(value);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
