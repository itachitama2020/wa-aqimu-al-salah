package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import static com.awqat.masjid.DisplayFormat.digits;
import static com.awqat.masjid.DisplayFormat.gregorianLabel;
import static com.awqat.masjid.Ui.*;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Locale;

public final class MoonActivity extends LocalizedActivity {
    private AppSettings settings;
    private Ui ui;
    private LocalDate focus;
    private boolean month;
    private PageScroll scroll;
    private boolean dark;

    @Override protected void onCreate(Bundle state) {
        settings = new AppSettings(this);
        dark = applyAppearance(settings);
        super.onCreate(state);
        ui = new Ui(this);
        LocalDate today = LocalDate.now(settings.zone());
        focus = state == null ? today : LocalDate.ofEpochDay(state.getLong("day", today.toEpochDay()));
        month = state != null && state.getBoolean("month");
        render();
        if (state != null) scroll.restore(state.getInt("moonY"));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong("day", focus.toEpochDay());
        state.putBoolean("month", month);
        state.putInt("moonY", scroll.position());
        super.onSaveInstanceState(state);
    }

    private void render() {
        Ui.applyColors(this, dark);
        LinearLayout root = ui.column();
        root.setBackgroundColor(BG);
        Ui.insetPage(getWindow(), root, dark);
        LinearLayout header = ui.row();
        ui.pad(header, 18, 10, 6);
        ui.weighted(header, ui.text(tr("الهلال والقمر"), 25, INK, true));
        header.addView(ui.button(tr("عودة"), false, this::finish));
        root.addView(header);
        int y = scroll == null ? 0 : scroll.position();
        scroll = new PageScroll(this);
        scroll.restore(y);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout page = ui.column();
        ui.pad(page, 18, 4, 20);
        scroll.addView(page);
        LinearLayout modes = ui.row();
        ui.weighted(modes, ui.button(tr("رصد الهلال"), !month, () -> setMonth(false)));
        ui.weighted(modes, ui.button(tr("الأطوار اليومية"), month, () -> setMonth(true)));
        page.addView(modes);
        ui.gap(page, 8);
        navigation(page);
        ui.gap(page, 10);
        if (month) monthTable(page);
        else observation(page);
        setContentView(root);
        root.requestApplyInsets();
    }

    private void navigation(LinearLayout page) {
        LinearLayout controls = ui.row();
        TextView previous = ui.button(L10n.previousArrow(), false, () -> {
            focus = month ? focus.minusMonths(1) : focus.minusDays(1);
            render();
        });
        previous.setContentDescription(tr("الفترة السابقة"));
        controls.addView(previous, new LinearLayout.LayoutParams(ui.dp(44), WRAP));
        String date = month ? DisplayFormat.gregorianMonth(focus, settings) : gregorianLabel(focus, settings);
        ui.weighted(controls, ui.button(date, false, () -> ui.showDialog(new DatePickerDialog(this, (picker, year, index, day) -> {
            focus = LocalDate.of(year, index + 1, day);
            render();
        }, focus.getYear(), focus.getMonthValue() - 1, focus.getDayOfMonth()))));
        TextView next = ui.button(L10n.nextArrow(), false, () -> {
            focus = month ? focus.plusMonths(1) : focus.plusDays(1);
            render();
        });
        next.setContentDescription(tr("الفترة التالية"));
        controls.addView(next, new LinearLayout.LayoutParams(ui.dp(44), WRAP));
        page.addView(controls);
    }

    private void setMonth(boolean value) {
        month = value;
        render();
    }

    private void observation(LinearLayout page) {
        Instant at = focus.atTime(21, 0).atZone(settings.zone()).toInstant();
        MoonEngine.Phase phase = MoonEngine.phase(at);
        LinearLayout hero = ui.column();
        hero.setBackground(ui.shape(getColor(R.color.panel_background), 23));
        ui.pad(hero, 14, 10, 14);
        hero.setGravity(Gravity.CENTER);
        hero.addView(new MoonDisk(this, phase.angle), new LinearLayout.LayoutParams(ui.dp(200), ui.dp(200)));
        TextView name = ui.text(phaseName(phase.angle), 23, getColor(R.color.panel_silver_text), true);
        name.setGravity(Gravity.CENTER);
        hero.addView(name);
        TextView light = ui.text(tr("الجزء المضاء  ") + percent(phase), 14, GOLD, false);
        light.setGravity(Gravity.CENTER);
        hero.addView(light);
        page.addView(hero);
        ui.gap(page, 15);

        ui.title(page, tr("رصد الهلال في ") + L10n.city(settings.city));
        MoonEngine.Observation observation = MoonEngine.observe(focus, settings.latitude, settings.longitude, settings.zone());
        LinearLayout info = ui.card(page);
        detail(info, tr("إمكان الرؤية بمعيار عودة"), visibilityLabel(observation.visibility));
        detail(info, tr("غروب الشمس"), showTime(observation.sunset));
        detail(info, tr("غروب القمر"), showTime(observation.moonset));
        detail(info, tr("أفضل وقت للرصد"), showTime(observation.best));
        if (Double.isFinite(observation.score)) {
            detail(info, tr("الارتفاع والاستطالة"), degrees(observation.altitude) + "  ·  " + degrees(observation.elongation));
        }
        Instant latest = MoonEngine.conjunction(at, false);
        Instant upcoming = MoonEngine.conjunction(at, true);
        if (latest != null) detail(info, tr("الاقتران السابق"), timestamp(latest));
        if (upcoming != null) detail(info, tr("الاقتران القادم"), timestamp(upcoming));

        ui.gap(page, 14);
        ui.title(page, tr("الشفق المسائي"));
        LinearLayout twilight = ui.card(page);
        twilight(twilight, tr("نهاية الشفق المدني"), 6);
        twilight(twilight, tr("نهاية الشفق البحري"), 12);
        twilight(twilight, tr("نهاية الشفق الفلكي"), 18);
        TextView note = ui.text(tr("تقدير فلكي حسب إحداثيات المدينة. تؤثر الأحوال الجوية في الرصد الفعلي."), 13, SUB, false);
        ui.pad(note, 3, 8, 5);
        page.addView(note);
    }

    private void twilight(LinearLayout list, String name, double angle) {
        ZonedDateTime time = PrayerEngine.solarCrossing(focus, settings.latitude, settings.longitude,
            settings.zone(), -angle, true);
        detail(list, name, showTime(time));
    }

    private void monthTable(LinearLayout page) {
        ui.title(page, tr("أطوار القمر خلال الشهر"));
        LinearLayout rows = ui.card(page);
        for (int day = 1; day <= focus.lengthOfMonth(); day++) {
            LocalDate date = focus.withDayOfMonth(day);
            MoonEngine.Phase phase = MoonEngine.phase(date.atTime(21, 0).atZone(settings.zone()).toInstant());
            LinearLayout row = ui.row();
            ui.pad(row, 12, 8, 8);
            if (day > 1) ui.line(rows);
            TextView number = ui.text(digits(day), 16, ACCENT, true);
            row.addView(number, new LinearLayout.LayoutParams(ui.dp(34), WRAP));
            ui.weighted(row, ui.text(phaseName(phase.angle), 14, INK, true));
            row.addView(ui.text(percent(phase), 13, SUB, false));
            ui.action(row, date.equals(focus) ? SOFT : PAPER, 6, () -> {
                focus = date;
                setMonth(false);
            });
            row.setMinimumHeight(ui.dp(46));
            rows.addView(row);
        }
    }

    private void detail(LinearLayout list, String label, String value) {
        if (list.getChildCount() > 0) ui.line(list);
        LinearLayout row = ui.column();
        ui.pad(row, 13, 7, 7);
        row.addView(ui.text(label, 12, SUB, false));
        row.addView(ui.text(value, 15, INK, true));
        list.addView(row);
    }

    private String timestamp(Instant at) {
        ZonedDateTime time = at.atZone(settings.zone());
        return gregorianLabel(time.toLocalDate(), settings) + "  ·  " + ClockFormat.time(settings, time);
    }

    private String showTime(ZonedDateTime value) {
        return value == null ? "—" : ClockFormat.time(settings, value);
    }

    private static String percent(MoonEngine.Phase phase) {
        return digits((int) Math.round(phase.light * 100)) + (L10n.english() ? "%" : "٪");
    }

    private static String degrees(double angle) {
        return digits(String.format(L10n.locale(), "%.1f°", angle));
    }

    private static String phaseName(double angle) {
        if (angle < 7.5 || angle >= 352.5) return tr("محاق");
        if (angle < 82.5) return tr("هلال متزايد");
        if (angle < 97.5) return tr("التربيع الأول");
        if (angle < 172.5) return tr("أحدب متزايد");
        if (angle < 187.5) return tr("بدر");
        if (angle < 262.5) return tr("أحدب متناقص");
        if (angle < 277.5) return tr("التربيع الأخير");
        return tr("هلال متناقص");
    }

    private static String visibilityLabel(MoonEngine.Visibility state) {
        switch (state) {
            case NAKED_EYE: return tr("رؤية ممكنة بالعين المجردة");
            case OPTICS_OR_EYE: return tr("ممكنة بالمنظار وقد تُرى بالعين");
            case OPTICS: return tr("ممكنة بأداة بصرية");
            case UNLIKELY: return tr("غير مرجحة حتى بأداة بصرية");
            case BEFORE_CONJUNCTION: return tr("الاقتران لم يحدث عند الغروب");
            case BELOW_HORIZON: return tr("القمر تحت الأفق عند الغروب");
            case OLD_MOON: return tr("هذا اليوم خارج فترة رصد الهلال الجديد");
            default: return tr("لا تتوفر ظروف غروب مناسبة لحساب الرؤية");
        }
    }

    private static final class MoonDisk extends View {
        private static final int SIZE = 192;
        private final Bitmap shading;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        MoonDisk(Context context, double phase) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            double direction = Math.toRadians(phase);
            int[] pixels = new int[SIZE * SIZE];
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    double dx = (x + 0.5) / (SIZE / 2.0) - 1;
                    double dy = (y + 0.5) / (SIZE / 2.0) - 1;
                    double r2 = dx * dx + dy * dy;
                    if (r2 >= 1) continue;
                    double z = Math.sqrt(1 - r2);
                    double sunlight = Math.max(0, dx * Math.sin(direction) - z * Math.cos(direction));
                    double surface = 0.88 + 0.06 * Math.sin(21 * dx + 6 * Math.cos(dy * 7))
                        + 0.04 * Math.sin(34 * dy + dx * 8);
                    double glow = Math.sqrt(sunlight) * surface;
                    pixels[y * SIZE + x] = Color.rgb((int) (34 + glow * 216),
                        (int) (41 + glow * 197), (int) (39 + glow * 160));
                }
            }
            shading = Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888);
        }

        @Override protected void onDraw(Canvas canvas) {
            float side = Math.min(getWidth(), getHeight()) * 0.84f;
            float x = (getWidth() - side) / 2;
            float y = (getHeight() - side) / 2;
            canvas.drawBitmap(shading, null, new RectF(x, y, x + side, y + side), paint);
        }
    }
}
