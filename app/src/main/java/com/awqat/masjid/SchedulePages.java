package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import static com.awqat.masjid.DisplayFormat.*;
import static com.awqat.masjid.Ui.*;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Consumer;

final class SchedulePages {
    private enum ViewMode { CALENDAR, TIMETABLE, EVENTS }
    private static final int SWIPE_DISTANCE_DP = 48;
    private static final DayOfWeek[] WEEK = {DayOfWeek.SUNDAY, DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY};
    private static final String[] WEEK_LABELS = {"الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت"};

    private final MainActivity activity;
    private final AppSettings settings;
    private final Ui ui;
    private boolean hijriMode = true;
    private boolean weekly;
    private ViewMode viewMode = ViewMode.CALENDAR;
    private LocalDate focus;
    static final int PICK_REMINDER_SOUND = 34;
    private final ReminderPages reminderPages;

    SchedulePages(MainActivity activity) {
        this.activity = activity;
        settings = activity.settings;
        ui = activity.ui;
        reminderPages = new ReminderPages(activity);
    }

    void saveState(Bundle state) {
        state.putBoolean("hijriMode", hijriMode);
        state.putBoolean("weekly", weekly);
        state.putInt("calendarView", viewMode.ordinal());
        if (focus != null) state.putLong("calendarFocus", focus.toEpochDay());
        reminderPages.saveState(state);
    }

    void restoreState(Bundle state) {
        hijriMode = state.getBoolean("hijriMode", true);
        weekly = state.getBoolean("weekly");
        viewMode = ViewMode.values()[state.getInt("calendarView", 0)];
        if (state.containsKey("calendarFocus")) focus = LocalDate.ofEpochDay(state.getLong("calendarFocus"));
        reminderPages.restoreState(state);
    }

    void resumeEditor() { reminderPages.resumeEditor(); }
    void closeDialogs() { reminderPages.closeDialogs(); }
    boolean hasEditor() { return reminderPages.hasEditor(); }
    boolean goBack() { return reminderPages.leaveEditor(() -> activity.render(true)); }
    boolean leaveEditor(Runnable leave) { return reminderPages.leaveEditor(leave); }

    void onReminderSoundResult(int resultCode, Intent data) {
        reminderPages.onSoundResult(resultCode, data);
    }

    void calendar(LinearLayout page) {
        if (reminderPages.renderEditor(page)) return;
        if (focus == null) focus = activity.today();
        LinearLayout views = ui.row();
        addTabs(views);
        page.addView(views);
        ui.gap(page, 10);
        if (viewMode == ViewMode.EVENTS) {
            upcoming(page);
            return;
        }
        LinearLayout toggle = ui.row();
        addChoicePair(toggle, tr("هجري"), hijriMode, () -> setMode(true), tr("ميلادي"), () -> setMode(false));
        page.addView(toggle);
        ui.gap(page, 10);
        if (viewMode == ViewMode.TIMETABLE) {
            timetable(page);
            return;
        }
        LocalDate first = monthStart(focus);
        LocalDate after = monthEnd(first);
        CalendarSwipeCard month = new CalendarSwipeCard(activity, ui.dp(SWIPE_DISTANCE_DP),
                next -> moveCalendarMonth(first, after, next));
        month.setBackground(ui.cardSurface());
        month.setClipToOutline(true);
        page.addView(month, new LinearLayout.LayoutParams(MATCH, WRAP));
        ui.pad(month, 7, 8, 10);
        LinearLayout heading = ui.row();
        TextView previous = ui.quietButton(L10n.previousArrow(), () -> moveCalendarMonth(first, after, false));
        previous.setContentDescription(tr("الشهر السابق"));
        previous.setTextSize(Ui.readableSize(25));
        heading.addView(previous, new LinearLayout.LayoutParams(ui.dp(48), WRAP));
        LinearLayout label = ui.column();
        HijriEngine.Date firstHijri = hijri(first);
        String monthName = hijriMode ? tr(firstHijri.monthLabel) + " " + digits(firstHijri.year) + tr(" هـ")
            : gregorianMonth(first, settings);
        TextView monthTitle = ui.text(monthName, 17, ACCENT, true);
        monthTitle.setGravity(Gravity.CENTER);
        label.addView(monthTitle);
        TextView source = ui.text(L10n.calendar(settings.calendar), 10, SUB, false);
        source.setGravity(Gravity.CENTER);
        label.addView(source);
        ui.weighted(heading, label);
        TextView next = ui.quietButton(L10n.nextArrow(), () -> moveCalendarMonth(first, after, true));
        next.setContentDescription(tr("الشهر التالي"));
        next.setTextSize(Ui.readableSize(25));
        heading.addView(next, new LinearLayout.LayoutParams(ui.dp(48), WRAP));
        month.addView(heading);
        ui.gap(month, 8);
        LinearLayout days = ui.row();
        for (String name : WEEK_LABELS) {
            TextView day = ui.text(tr(name), 10, SUB, true);
            day.setGravity(Gravity.CENTER);
            ui.weighted(days, day);
        }
        month.addView(days);
        ui.gap(month, 2);
        LocalDate rowStart = first.minusDays(Arrays.asList(WEEK).indexOf(first.getDayOfWeek()));
        while (rowStart.isBefore(after)) {
            LinearLayout grid = ui.row();
            for (int i = 0; i < 7; i++) addDay(grid, rowStart.plusDays(i), first, after);
            month.addView(grid);
            rowStart = rowStart.plusWeeks(1);
        }
        ui.gap(page, 8);
        LinearLayout controls = ui.row();
        addPair(controls, tr("اليوم"), false, () -> {
            focus = activity.today();
            activity.render(false);
        }, tr("مشاركة الشهر"), false, () -> shareMonth(first, after, monthName));
        page.addView(controls);
        ui.gap(page, 13);
        CalendarSwipeCard day = new CalendarSwipeCard(activity, ui.dp(SWIPE_DISTANCE_DP),
                nextDay -> {
                    focus = focus.plusDays(nextDay ? 1 : -1);
                    activity.render(false);
                });
        page.addView(day, new LinearLayout.LayoutParams(MATCH, WRAP));
        HijriEngine.Date h = hijri(focus);
        ui.title(day, hijriLabel(h));
        activity.note(day, gregorianLabel(focus, settings));
        String occasion = PrayerExtras.occasion(h);
        if (!occasion.isEmpty()) activity.note(day, occasion);
        activity.prayerCard(day, settings.prayerTimes(focus), null, focus);
        ui.gap(page, 9);
        page.addView(ui.button(tr("إضافة تذكير لهذا اليوم"), false, () -> reminderPages.openEditor(null, focus, !hijriMode)));
        activity.note(page, tr(settings.calendar.description));
    }

    private void moveCalendarMonth(LocalDate first, LocalDate after, boolean next) {
        focus = next ? after : first.minusDays(1);
        activity.render(false);
    }

    static final class CalendarSwipeCard extends LinearLayout {
        private enum Gesture { UNDECIDED, HORIZONTAL, OTHER }
        private static final int MINIMUM_SLOP_MULTIPLIER = 3;
        private static final float MINIMUM_HORIZONTAL_SLOPE = 1.25f;

        private final int touchSlop;
        private final int minimumDistance;
        private final Consumer<Boolean> navigate;
        private float downX;
        private float downY;
        private Gesture gesture = Gesture.OTHER;

        CalendarSwipeCard(Context context, int minimumDistance, Consumer<Boolean> navigate) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            this.minimumDistance = Math.max(minimumDistance, MINIMUM_SLOP_MULTIPLIER * touchSlop);
            this.navigate = navigate;
            setOrientation(VERTICAL);
            setLayoutDirection(L10n.layout());
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            track(event);
            return gesture == Gesture.HORIZONTAL;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            track(event);
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                float distance = event.getX() - downX;
                float verticalDistance = event.getY() - downY;
                boolean swipe = gesture == Gesture.HORIZONTAL && Math.abs(distance) >= minimumDistance
                        && Math.abs(distance) > Math.abs(verticalDistance);
                gesture = Gesture.OTHER;
                if (swipe) navigate.accept(getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? distance > 0 : distance < 0);
            }
            // When a swipe begins on the empty part of the grid there is no child touch target.
            return true;
        }

        private void track(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    gesture = Gesture.UNDECIDED;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (gesture != Gesture.UNDECIDED) break;
                    float horizontal = Math.abs(event.getX() - downX);
                    float vertical = Math.abs(event.getY() - downY);
                    if (vertical > touchSlop && vertical >= horizontal) {
                        gesture = Gesture.OTHER;
                    } else if (horizontal > touchSlop && horizontal > MINIMUM_HORIZONTAL_SLOPE * vertical) {
                        gesture = Gesture.HORIZONTAL;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    gesture = Gesture.OTHER;
                    break;
                default: break;
            }
        }
    }

    void openEvents() {
        viewMode = ViewMode.EVENTS;
    }

    private void addTabs(LinearLayout row) {
        ui.segments(row);
        String[] labels = {tr("التقويم"), tr("المواقيت"), tr("المناسبات")};
        ViewMode[] modes = ViewMode.values();
        for (int i = 0; i < modes.length; i++) {
            ViewMode mode = modes[i];
            TextView button = ui.segment(labels[i], viewMode == mode, () -> {
                viewMode = mode;
                activity.render(true);
            });
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, WRAP, 1);
            if (i > 0) cell.setMarginStart(ui.dp(3));
            row.addView(button, cell);
        }
    }

    private void upcoming(LinearLayout page) {
        ui.title(page, tr("المناسبات القادمة"));
        activity.note(page, L10n.calendar(settings.calendar));
        LinearLayout card = ui.card(page);
        LocalDate start = activity.today();
        int number = 0;
        for (int delta = 0; delta <= 370 && number < 6; delta++) {
            LocalDate day = start.plusDays(delta);
            HijriEngine.Date h = hijri(day);
            String occasion = PrayerExtras.occasion(h);
            if (occasion.isEmpty()) continue;
            if (number++ > 0) ui.line(card);
            LinearLayout row = ui.column();
            ui.pad(row, 12, 9, 9);
            row.addView(ui.text(occasion, 16, INK, true));
            row.addView(ui.text(hijriLabel(h) + "  •  " + gregorianLabel(day, settings), 12, SUB, false));
            ui.action(row, PAPER, 8, () -> {
                focus = day;
                viewMode = ViewMode.CALENDAR;
                activity.render(true);
            });
            card.addView(row);
        }
        activity.note(page, tr(settings.calendar.description));
    }

    private void timetable(LinearLayout page) {
        LinearLayout range = ui.row();
        addChoicePair(range, tr("أسبوع"), weekly, () -> setWeekly(true), tr("شهر"), () -> setWeekly(false));
        page.addView(range);
        ui.gap(page, 8);
        LocalDate first = weekly ? focus.minusDays(focus.getDayOfWeek().getValue() % 7) : monthStart(focus);
        LocalDate after = weekly ? first.plusWeeks(1) : monthEnd(first);
        String monthName = hijriMode ? tr(hijri(first).monthLabel) + " " + digits(hijri(first).year) + tr(" هـ")
            : gregorianMonth(first, settings);
        String span = weekly ? shortDate(first) + " – " + shortDate(after.minusDays(1)) : monthName;
        LinearLayout heading = ui.row();
        TextView previous = ui.quietButton(L10n.previousArrow(), () -> changeFocus(first.minusDays(1)));
        previous.setContentDescription(tr("الفترة السابقة"));
        heading.addView(previous, new LinearLayout.LayoutParams(ui.dp(42), WRAP));
        TextView title = ui.text(span, 14, INK, true);
        title.setGravity(Gravity.CENTER);
        ui.weighted(heading, title);
        TextView next = ui.quietButton(L10n.nextArrow(), () -> changeFocus(after));
        next.setContentDescription(tr("الفترة التالية"));
        heading.addView(next, new LinearLayout.LayoutParams(ui.dp(42), WRAP));
        page.addView(heading);
        ui.gap(page, 7);
        LinearLayout controls = ui.row();
        addPair(controls, tr("اليوم"), false, () -> changeFocus(activity.today()), tr("مشاركة الجدول"), false,
            () -> shareMonth(first, after, span));
        page.addView(controls);
        ui.gap(page, 10);
        HorizontalScrollView table = new HorizontalScrollView(activity);
        table.setFillViewport(true);
        table.setScrollbarFadingEnabled(false);
        table.setLayoutDirection(L10n.layout());
        page.addView(table, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout card = ui.column();
        card.setBackground(ui.cardSurface());
        card.setClipToOutline(true);
        float fontScale = activity.getResources().getConfiguration().fontScale;
        card.setMinimumWidth(ui.dp((settings.use24Hour ? 300 : 350) * Math.max(1, fontScale)));
        table.addView(card, new HorizontalScrollView.LayoutParams(WRAP, WRAP));
        LinearLayout columns = ui.row();
        ui.pad(columns, 3, 8, 8);
        tableCell(columns, tr("التاريخ"), 1.24f, true);
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) tableCell(columns, tr(prayer == PrayerEngine.Prayer.DHUHR ? "الظهر / الجمعة" : prayer.label), 1, true);
        card.addView(columns);
        for (LocalDate day = first; day.isBefore(after); day = day.plusDays(1)) {
            LocalDate selected = day;
            LinearLayout row = ui.row();
            ui.pad(row, 3, 7, 7);
            Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(day);
            tableCell(row, shortDate(day), 1.24f, true);
            for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
                ZonedDateTime at = times.get(prayer);
                tableCell(row, at == null ? "—" : activity.time(at), 1, false);
            }
            ui.line(card);
            ui.action(row, day.equals(activity.today()) ? SOFT : PAPER, 5, () -> {
                focus = selected;
                viewMode = ViewMode.CALENDAR;
                activity.render(true);
            });
            row.setMinimumHeight(ui.dp(44));
            card.addView(row);
        }
    }

    private void tableCell(LinearLayout row, String label, float weight, boolean bold) {
        TextView cell = bold ? ui.text(label, 11, ACCENT, true) : ui.number(label, 11, INK);
        cell.setGravity(Gravity.CENTER);
        if (!bold) cell.setSingleLine();
        row.addView(cell, new LinearLayout.LayoutParams(0, WRAP, weight));
    }

    private String shortDate(LocalDate date) {
        if (hijriMode) {
            HijriEngine.Date h = hijri(date);
            return digits(h.day) + "/" + digits(h.month);
        }
        return digits(date.getDayOfMonth()) + "/" + digits(date.getMonthValue());
    }

    private void setWeekly(boolean value) {
        weekly = value;
        activity.render(true);
    }

    private void changeFocus(LocalDate date) {
        focus = date;
        activity.render(true);
    }

    private void addDay(LinearLayout row, LocalDate date, LocalDate start, LocalDate after) {
        boolean inMonth = !date.isBefore(start) && date.isBefore(after);
        boolean selected = date.equals(focus);
        boolean today = date.equals(activity.today());
        LinearLayout cell = ui.column();
        cell.setGravity(Gravity.CENTER);
        cell.setMinimumHeight(ui.dp(48));
        if (inMonth) {
            HijriEngine.Date h = hijri(date);
            int ink = selected || today ? ACCENT : INK;
            TextView main = ui.text(digits(hijriMode ? h.day : date.getDayOfMonth()), 14, ink, true);
            TextView other = ui.text(digits(hijriMode ? date.getDayOfMonth() : h.day),
                11, SUB, false);
            main.setGravity(Gravity.CENTER);
            other.setGravity(Gravity.CENTER);
            cell.addView(main);
            cell.addView(other);
            cell.setSelected(selected);
            cell.setContentDescription(hijriLabel(h) + "، " + gregorianLabel(date, settings) + (today ? tr("، اليوم") : ""));
            main.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            other.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ui.action(cell, selected ? SOFT : today ? BG : Color.TRANSPARENT, 10, () -> {
                focus = date;
                activity.render(false);
            });
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP, 1);
        params.setMargins(ui.dp(1), ui.dp(1), ui.dp(1), ui.dp(1));
        row.addView(cell, params);
    }

    private LocalDate monthStart(LocalDate date) {
        return hijriMode ? date.minusDays(hijri(date).day - 1L) : date.withDayOfMonth(1);
    }

    private LocalDate monthEnd(LocalDate start) {
        if (!hijriMode) return start.plusMonths(1);
        int month = hijri(start).month;
        for (int length = 28; length <= 32; length++) {
            LocalDate candidate = start.plusDays(length);
            if (hijri(candidate).month != month) return candidate;
        }
        return start.plusDays(30);
    }

    private void setMode(boolean hijri) {
        hijriMode = hijri;
        activity.render(false);
    }

    private HijriEngine.Date hijri(LocalDate day) {
        return HijriEngine.date(day, settings.calendar, settings.hijriAdjustment);
    }

    private void shareMonth(LocalDate start, LocalDate end, String monthName) {
        StringBuilder shared = new StringBuilder(activity.getString(R.string.app_name)).append("  •  ")
            .append(L10n.city(settings.city))
            .append("\n").append(monthName).append("\n").append(L10n.method(settings.method))
            .append(" · ").append(L10n.calendar(settings.calendar)).append("\n");
        for (LocalDate date = start; date.isBefore(end); date = date.plusDays(1)) {
            shared.append("\n").append(gregorianLabel(date, settings)).append(" / ").append(hijriLabel(hijri(date)));
            Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(date);
            for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
                ZonedDateTime time = times.get(prayer);
                if (time != null) shared.append("  ").append(tr(prayer.label(date))).append(" ").append(activity.time(time));
            }
        }
        activity.share(shared.toString());
    }

    void reminders(LinearLayout page) { reminderPages.render(page); }

    private void addPair(LinearLayout row, String first, boolean primary, Runnable firstAction,
                         String second, boolean secondPrimary, Runnable secondAction) {
        ui.weighted(row, ui.button(first, primary, firstAction));
        View spacer = new View(activity);
        row.addView(spacer, new LinearLayout.LayoutParams(ui.dp(7), 1));
        ui.weighted(row, ui.button(second, secondPrimary, secondAction));
    }

    private void addChoicePair(LinearLayout row, String first, boolean firstSelected, Runnable firstAction,
                               String second, Runnable secondAction) {
        ui.segments(row);
        ui.weighted(row, ui.segment(first, firstSelected, firstAction));
        ui.weighted(row, ui.segment(second, !firstSelected, secondAction));
    }

}
