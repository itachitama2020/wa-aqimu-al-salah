package com.awqat.masjid;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristic;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Captures the displayed schedule before rendering a fixed-resolution share image. */
final class PrayerShareImage {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ROOT);
    private static final int MAX_DAYS = 32;
    private static final int DAY_WIDTH = 1080;
    private static final int MONTH_WIDTH = 1680;
    private static final int DAY_ROW_HEIGHT = 113;
    private static final int MONTH_ROW_HEIGHT = 76;
    private static final int GUTTER = 56;
    private static final int PAPER = 0xfff7f3eb;
    private static final int WHITE = 0xfffdfaf5;
    private static final int INK = 0xff192e2a;
    private static final int MUTED = 0xff4b5c56;
    private static final int GREEN = 0xff163b34;
    private static final int PALE_GOLD = 0xfff3d8a3;
    private static final int LINE = 0xffe1d8c7;
    private static final Typeface DISPLAY = Typeface.create("serif", Typeface.BOLD);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final int[] MONTH_COLUMNS = {247, 247, 179, 179, 179, 179, 179, 179};

    record Day(LocalDate date, String weekday, String hijri, String gregorian, String hijriNumeric,
               List<String> labels, List<String> times, boolean friday) {}

    record Plan(boolean singleDay, boolean rtl, String title, String subtitle, String city,
                String method, String calendar, String fridayLabel, List<String> columns, List<Day> days) {}

    private PrayerShareImage() {}

    static Plan day(Context context, AppSettings settings, LocalDate date) {
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(DisplayFormat.localizedNumberLocale(DisplayFormat.ARABIC, settings.numberStyle));
        return plan(context.createConfigurationContext(config), settings, date, date.plusDays(1), true, "");
    }

    static Plan period(Context context, AppSettings settings, LocalDate first, LocalDate after, boolean hijri, boolean weekly) {
        var numbers = settings.numberStyle;
        String period;
        if (weekly) {
            period = gregorianDate(first, settings, settings.english) + " – "
                    + gregorianDate(after.minusDays(1), settings, settings.english);
        } else if (hijri) {
            HijriEngine.Date date = hijri(first, settings);
            period = L10n.tr(date.monthLabel) + " " + DisplayFormat.digits(Integer.toString(date.year), numbers)
                    + context.getString(R.string.share_hijri_year_suffix);
        } else {
            period = DisplayFormat.digits(first.format(MONTH.withLocale(L10n.locale())), numbers);
        }
        return plan(context, settings, first, after, false, period);
    }

    private static Plan plan(Context context, AppSettings settings, LocalDate first, LocalDate after,
                             boolean single, String subtitle) {
        long length = ChronoUnit.DAYS.between(first, after);
        if (length < 1 || length > MAX_DAYS) throw new IllegalArgumentException("Invalid schedule range");
        boolean english = !single && settings.english;
        Locale locale = english ? Locale.ENGLISH : DisplayFormat.ARABIC;
        List<String> columns = new ArrayList<>();
        if (!single) {
            columns.add(context.getString(R.string.share_hijri_date));
            columns.add(context.getString(R.string.share_gregorian_date));
            for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
                String label = prayer == PrayerEngine.Prayer.DHUHR ? "الظهر / الجمعة" : prayer.label;
                columns.add(english ? L10n.tr(label) : label);
            }
        }
        List<Day> days = new ArrayList<>((int) length);
        for (LocalDate date = first; date.isBefore(after); date = date.plusDays(1)) {
            HijriEngine.Date h = hijri(date, settings);
            String weekday = date.getDayOfWeek().getDisplayName(TextStyle.FULL, locale);
            String numeric = String.format(Locale.ROOT, "%02d/%02d/%04d", h.day, h.month, h.year);
            String hijriNumeric = dateDirection(numeric, settings, english);
            List<String> labels = new ArrayList<>();
            List<String> times = new ArrayList<>();
            var schedule = settings.prayerTimes(date);
            for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
                String label = prayer.label(date);
                labels.add(english ? L10n.tr(label) : label);
                var at = schedule.get(prayer);
                times.add(at == null ? "—" : ClockFormat.time(settings, at, english));
            }
            days.add(new Day(date, weekday, namedHijriDate(context, h, settings, english), gregorianDate(date, settings, english),
                    hijriNumeric, Collections.unmodifiableList(labels), Collections.unmodifiableList(times),
                    PrayerEngine.Prayer.DHUHR.isFridayPrayer(date)));
        }
        String city = english ? L10n.city(settings.city) : settings.city;
        String method = english ? L10n.method(settings.method) : settings.method.label;
        String calendar = english ? L10n.calendar(settings.calendar) : settings.calendar.label;
        return new Plan(single, !english, context.getString(R.string.share_prayer_times), subtitle, city,
                context.getString(R.string.share_calculation_method, method),
                context.getString(R.string.share_calendar_method, calendar), english ? L10n.tr("الجمعة") : "الجمعة",
                Collections.unmodifiableList(columns), Collections.unmodifiableList(days));
    }

    private static HijriEngine.Date hijri(LocalDate date, AppSettings settings) {
        return HijriEngine.date(date, settings.calendar, settings.hijriAdjustment);
    }

    private static String namedHijriDate(Context context, HijriEngine.Date h, AppSettings settings, boolean english) {
        String month = english ? L10n.tr(h.monthLabel) : h.monthLabel;
        String date = DisplayFormat.digits(h.day + " " + month + " " + h.year, settings.numberStyle);
        return (english ? date : "\u2066" + date + "\u2069") + context.getString(R.string.share_hijri_year_suffix);
    }

    private static String gregorianDate(LocalDate date, AppSettings settings, boolean english) {
        return dateDirection(date.format(DATE), settings, english);
    }

    private static String dateDirection(String value, AppSettings settings, boolean english) {
        return DisplayFormat.gregorianDirection(DisplayFormat.digits(value, settings.numberStyle), english);
    }

    static Bitmap render(Plan plan) {
        return plan.singleDay() ? drawDay(plan) : drawTable(plan);
    }

    private static Bitmap drawDay(Plan plan) {
        int width = DAY_WIDTH;
        int rowsTop = 464;
        int rowsBottom = rowsTop + DAY_ROW_HEIGHT * plan.days().get(0).times().size();
        Bitmap image = Bitmap.createBitmap(width, rowsBottom + 204, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(PAPER);
        Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextDirectionHeuristic direction = direction(plan);
        rectangle(canvas, brush, GUTTER, 44, width - GUTTER, 431, 38, GREEN);
        center(canvas, plan.title(), GUTTER + 24, 72, width - GUTTER - 24, 112, 79, DISPLAY, WHITE, direction);
        Day day = plan.days().get(0);
        center(canvas, plan.city() + "  ·  " + day.weekday(), GUTTER + 32, 191, width - GUTTER - 32,
                67, 49, MEDIUM, PALE_GOLD, direction);
        center(canvas, day.hijri(), GUTTER + 32, 268, width - GUTTER - 32, 66, 49, MEDIUM, WHITE, direction);
        center(canvas, day.gregorian(), GUTTER + 32, 342, width - GUTTER - 32, 53, 38, MEDIUM, WHITE, direction);

        rectangle(canvas, brush, GUTTER, rowsTop, width - GUTTER, rowsBottom, 27, WHITE);
        for (int row = 0; row < day.times().size(); row++) {
            int top = rowsTop + row * DAY_ROW_HEIGHT;
            if (row > 0) horizontal(canvas, brush, GUTTER + 30, width - GUTTER - 30, top, LINE);
            text(canvas, day.labels().get(row), width / 2, top, width - GUTTER - 47, DAY_ROW_HEIGHT,
                    51, MEDIUM, INK, direction, Layout.Alignment.ALIGN_NORMAL);
            text(canvas, day.times().get(row), GUTTER + 47, top, width / 2, DAY_ROW_HEIGHT,
                    57, MEDIUM, GREEN, direction, Layout.Alignment.ALIGN_OPPOSITE);
        }
        metadata(canvas, plan, width, rowsBottom + 27, 35, 62);
        return image;
    }

    private static Bitmap drawTable(Plan plan) {
        int width = MONTH_WIDTH;
        int columnsTop = 362;
        int rowsTop = columnsTop + 82;
        int rowsBottom = rowsTop + MONTH_ROW_HEIGHT * plan.days().size();
        Bitmap image = Bitmap.createBitmap(width, rowsBottom + 48, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(PAPER);
        Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextDirectionHeuristic direction = direction(plan);
        rectangle(canvas, brush, GUTTER, 40, width - GUTTER, 216, 28, GREEN);
        center(canvas, plan.title(), GUTTER + 20, 55, width - GUTTER - 20, 80, 60, DISPLAY, WHITE, direction);
        center(canvas, plan.subtitle() + "  ·  " + plan.city(), GUTTER + 20, 141, width - GUTTER - 20,
                55, 44, MEDIUM, PALE_GOLD, direction);
        metadata(canvas, plan, width, 231, 33, 54);

        rectangle(canvas, brush, GUTTER, columnsTop, width - GUTTER, rowsBottom, 20, WHITE);
        rectangle(canvas, brush, GUTTER, columnsTop, width - GUTTER, rowsTop, 20, GREEN);
        for (int col = 0; col < plan.columns().size(); col++) {
            cell(canvas, plan, plan.columns().get(col), col, columnsTop, 82, 34, PALE_GOLD);
        }
        for (int index = 0; index < plan.days().size(); index++) {
            Day day = plan.days().get(index);
            int top = rowsTop + MONTH_ROW_HEIGHT * index;
            if (day.friday()) rectangle(canvas, brush, GUTTER + 2, top, width - GUTTER - 2,
                    top + MONTH_ROW_HEIGHT, 0, 0xfff3e8d3);
            horizontal(canvas, brush, GUTTER + 2, width - GUTTER - 2, top, LINE);
            cell(canvas, plan, day.hijriNumeric(), 0, top, MONTH_ROW_HEIGHT, 35, INK);
            cell(canvas, plan, day.gregorian(), 1, top, MONTH_ROW_HEIGHT, 35, INK);
            for (int prayer = 0; prayer < day.times().size(); prayer++) {
                int column = prayer + 2;
                String time = day.times().get(prayer);
                if (day.friday() && prayer == PrayerEngine.Prayer.DHUHR.ordinal()) {
                    cell(canvas, plan, time, column, top + 1, 44, 34, GREEN);
                    cell(canvas, plan, plan.fridayLabel(), column, top + 42, 31, 25, MUTED);
                } else cell(canvas, plan, time, column, top, MONTH_ROW_HEIGHT, 36, INK);
            }
        }
        return image;
    }

    private static void metadata(Canvas canvas, Plan plan, int width, int top, int size, int height) {
        center(canvas, plan.method(), GUTTER + 18, top, width - GUTTER - 18,
                height, size, MEDIUM, MUTED, direction(plan));
        center(canvas, plan.calendar(), GUTTER + 18, top + height, width - GUTTER - 18,
                height, size, MEDIUM, MUTED, direction(plan));
    }

    private static void cell(Canvas canvas, Plan plan, String label, int column, int top, int height, int size, int color) {
        int start = GUTTER;
        for (int preceding = 0; preceding < column; preceding++) start += MONTH_COLUMNS[preceding];
        int end = start + MONTH_COLUMNS[column];
        if (plan.rtl()) {
            int mirrored = MONTH_WIDTH - start;
            start = MONTH_WIDTH - end;
            end = mirrored;
        }
        center(canvas, label, start + 6, top, end - 6, height, size, MEDIUM, color, direction(plan));
    }

    private static TextDirectionHeuristic direction(Plan plan) {
        return plan.rtl() ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.LTR;
    }

    private static void center(Canvas canvas, String value, int left, int top, int right, int height, int size,
                               Typeface typeface, int color, TextDirectionHeuristic direction) {
        text(canvas, value, left, top, right, height, size, typeface, color, direction, Layout.Alignment.ALIGN_CENTER);
    }

    private static void text(Canvas canvas, String value, int left, int top, int right, int height, int size,
                             Typeface typeface, int color, TextDirectionHeuristic direction, Layout.Alignment align) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(typeface);
        paint.setColor(color);
        StaticLayout layout;
        do {
            paint.setTextSize(size--);
            layout = StaticLayout.Builder.obtain(value, 0, value.length(), paint, right - left)
                    .setIncludePad(false).setAlignment(align).setTextDirection(direction).build();
        } while (layout.getHeight() > height && size >= 19);
        canvas.save();
        canvas.clipRect(left, top, right, top + height);
        canvas.translate(left, top + Math.max(0, height - layout.getHeight()) / 2f);
        layout.draw(canvas);
        canvas.restore();
    }

    private static void rectangle(Canvas canvas, Paint brush, int left, int top, int right, int bottom,
                                  int radius, int color) {
        brush.setColor(color);
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, brush);
    }

    private static void horizontal(Canvas canvas, Paint brush, int left, int right, int y, int color) {
        brush.setColor(color);
        brush.setStrokeWidth(2);
        canvas.drawLine(left, y, right, y, brush);
    }
}
