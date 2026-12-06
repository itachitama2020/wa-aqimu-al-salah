package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import static com.awqat.masjid.DisplayFormat.*;
import static com.awqat.masjid.Ui.*;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.DayOfWeek;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class SchedulePages {
    private enum ViewMode { CALENDAR, TIMETABLE, EVENTS }
    private static final int MONTH_SWIPE_DISTANCE_DP = 48;
    private static final DayOfWeek[] WEEK = {DayOfWeek.SUNDAY, DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY};
    private static final String[] WEEK_LABELS = {"الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت"};
    private static final DateTimeFormatter GREGORIAN_MONTH = DateTimeFormatter.ofPattern("MMMM uuuu", ARABIC);

    private final MainActivity activity;
    private final AppSettings settings;
    private final Ui ui;
    private boolean hijriMode = true;
    private boolean weekly;
    private ViewMode viewMode = ViewMode.CALENDAR;
    private LocalDate focus;
    private ReminderEditor editor;
    private Bundle editorState;
    private AlertDialog deleteDialog;
    private String deletingId;

    SchedulePages(MainActivity activity) {
        this.activity = activity;
        settings = activity.settings;
        ui = activity.ui;
    }

    void saveState(Bundle state) {
        state.putBoolean("hijriMode", hijriMode);
        state.putBoolean("weekly", weekly);
        state.putInt("calendarView", viewMode.ordinal());
        if (focus != null) state.putLong("calendarFocus", focus.toEpochDay());
        if (editor != null) state.putBundle("reminderEditor", editor.saveState());
        if (deletingId != null) state.putString("deletingReminder", deletingId);
    }

    void restoreState(Bundle state) {
        hijriMode = state.getBoolean("hijriMode", true);
        weekly = state.getBoolean("weekly");
        viewMode = ViewMode.values()[state.getInt("calendarView", 0)];
        if (state.containsKey("calendarFocus")) focus = LocalDate.ofEpochDay(state.getLong("calendarFocus"));
        editorState = state.getBundle("reminderEditor");
        deletingId = state.getString("deletingReminder");
    }

    void resumeEditor() {
        if (editorState != null) {
            editor = new ReminderEditor(editorState);
            editorState = null;
        } else if (deletingId != null) {
            AppSettings.Reminder reminder = findReminder(deletingId);
            if (reminder != null) remove(reminder);
            else deletingId = null;
        }
    }

    void closeDialogs() {
        if (editor != null) editor.dismiss();
        if (deleteDialog != null) deleteDialog.dismiss();
    }

    void calendar(LinearLayout page) {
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
        MonthSwipeCard month = new MonthSwipeCard(activity, ui.dp(MONTH_SWIPE_DISTANCE_DP),
                next -> moveCalendarMonth(first, after, next));
        month.setBackground(ui.cardSurface());
        month.setClipToOutline(true);
        page.addView(month, new LinearLayout.LayoutParams(MATCH, WRAP));
        ui.pad(month, 7, 8, 10);
        LinearLayout heading = ui.row();
        TextView previous = ui.quietButton(L10n.previousArrow(), () -> moveCalendarMonth(first, after, false));
        previous.setContentDescription(tr("الشهر السابق"));
        previous.setTextSize(25);
        heading.addView(previous, new LinearLayout.LayoutParams(ui.dp(48), WRAP));
        LinearLayout label = ui.column();
        HijriEngine.Date firstHijri = hijri(first);
        String monthName = hijriMode ? tr(firstHijri.monthLabel) + " " + digits(firstHijri.year) + tr(" هـ")
            : digits(GREGORIAN_MONTH.withLocale(L10n.locale()).format(first));
        TextView monthTitle = ui.text(monthName, 17, ACCENT, true);
        monthTitle.setGravity(Gravity.CENTER);
        label.addView(monthTitle);
        TextView source = ui.text(L10n.calendar(settings.calendar), 10, SUB, false);
        source.setGravity(Gravity.CENTER);
        label.addView(source);
        ui.weighted(heading, label);
        TextView next = ui.quietButton(L10n.nextArrow(), () -> moveCalendarMonth(first, after, true));
        next.setContentDescription(tr("الشهر التالي"));
        next.setTextSize(25);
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
        HijriEngine.Date h = hijri(focus);
        ui.title(page, hijriLabel(h));
        activity.note(page, gregorianLabel(focus));
        String occasion = PrayerExtras.occasion(h);
        if (!occasion.isEmpty()) activity.note(page, occasion);
        activity.prayerCard(page, settings.prayerTimes(focus), null, focus);
        ui.gap(page, 9);
        page.addView(ui.button(tr("إضافة تذكير لهذا اليوم"), false, () -> reminderEditor(null, focus, !hijriMode)));
        activity.note(page, tr(settings.calendar.description));
    }

    private void moveCalendarMonth(LocalDate first, LocalDate after, boolean next) {
        focus = next ? after : first.minusDays(1);
        activity.render(false);
    }

    static final class MonthSwipeCard extends LinearLayout {
        private enum Gesture { UNDECIDED, HORIZONTAL, OTHER }
        private static final int MINIMUM_SLOP_MULTIPLIER = 3;
        private static final float MINIMUM_HORIZONTAL_SLOPE = 1.25f;

        private final int touchSlop;
        private final int minimumDistance;
        private final Consumer<Boolean> changeMonth;
        private float downX;
        private float downY;
        private Gesture gesture = Gesture.OTHER;

        MonthSwipeCard(Context context, int minimumDistance, Consumer<Boolean> changeMonth) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            this.minimumDistance = Math.max(minimumDistance, MINIMUM_SLOP_MULTIPLIER * touchSlop);
            this.changeMonth = changeMonth;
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
                if (swipe) changeMonth.accept(getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? distance > 0 : distance < 0);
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
            row.addView(ui.text(hijriLabel(h) + "  •  " + gregorianLabel(day), 12, SUB, false));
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
            : digits(GREGORIAN_MONTH.withLocale(L10n.locale()).format(first));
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
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) tableCell(columns, tr(prayer.label), 1, true);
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
        cell.setSingleLine();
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
            cell.setContentDescription(hijriLabel(h) + "، " + gregorianLabel(date) + (today ? tr("، اليوم") : ""));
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
            shared.append("\n").append(gregorianLabel(date)).append(" / ").append(hijriLabel(hijri(date)));
            Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(date);
            for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
                ZonedDateTime time = times.get(prayer);
                if (time != null) shared.append("  ").append(tr(prayer.label)).append(" ").append(activity.time(time));
            }
        }
        activity.share(shared.toString());
    }

    void reminders(LinearLayout page) {
        page.addView(ui.button(tr("إضافة تذكير"), true, () -> reminderEditor(null, activity.today(), false)));
        ui.gap(page, 10);
        if (!activity.notificationsAllowed()) {
            page.addView(ui.button(tr("تفعيل إشعارات التذكير"), false, activity::requestNotifications));
            ui.gap(page, 8);
        }
        if (settings.reminders.isEmpty()) {
            LinearLayout empty = ui.card(page);
            ui.pad(empty, 15, 19, 19);
            empty.addView(ui.text(tr("لا توجد تذكيرات بعد"), 17, INK, true));
            empty.addView(ui.text(tr("اختر الموعد والتقويم والتكرار لكل تذكير."), 14, SUB, false));
            return;
        }
        for (AppSettings.Reminder reminder : settings.reminders) {
            LinearLayout card = ui.card(page);
            ui.pad(card, 14, 13, 13);
            card.addView(ui.text(reminder.title, 17, INK, true));
            String start = digits(reminder.day) + " " + monthLabel(reminder.month, reminder.gregorian)
                + " " + digits(reminder.year) + (reminder.gregorian ? "" : L10n.english() ? " AH" : " هـ");
            card.addView(ui.text(tr(reminder.repeat.label) + " • " + start
                + " • " + activity.clockTime(reminder.hour, reminder.minute), 13, SUB, false));
            String calendar = reminder.gregorian ? tr("ميلادي") : L10n.calendar(reminder.calendar(settings));
            card.addView(ui.text(calendar, 12, SUB, false));
            ZonedDateTime next = AlertScheduler.nextReminder(settings, reminder, Instant.now());
            String nextLabel = tr("لا يوجد موعد قادم");
            if (next != null) {
                String nextDate = reminder.gregorian ? gregorianLabel(next.toLocalDate())
                    : hijriLabel(reminder.date(next.toLocalDate(), settings));
                nextLabel = tr("التالي  •  ") + nextDate + " • " + activity.time(next);
            }
            ui.gap(card, 6);
            card.addView(ui.text(nextLabel, 13, ACCENT, true));
            ui.gap(card, 10);
            LinearLayout actions = ui.row();
            addPair(actions, tr("تعديل"), false, () -> reminderEditor(reminder, activity.today(), reminder.gregorian),
                tr("حذف"), false, () -> remove(reminder));
            card.addView(actions);
            ui.gap(page, 8);
        }
    }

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

    private AppSettings.Reminder findReminder(String id) {
        for (AppSettings.Reminder reminder : settings.reminders) {
            if (reminder.id.equals(id)) return reminder;
        }
        return null;
    }

    private void remove(AppSettings.Reminder reminder) {
        deletingId = reminder.id;
        deleteDialog = new AlertDialog.Builder(activity).setTitle(tr("حذف التذكير؟")).setMessage(reminder.title)
            .setPositiveButton(tr("حذف"), (dialog, which) -> {
                settings.reminders.remove(reminder);
                activity.changed();
            }).setNegativeButton(tr("إلغاء"), null).create();
        deleteDialog.setOnDismissListener(dialog -> {
            deleteDialog = null;
            deletingId = null;
        });
        show(deleteDialog);
    }

    private void reminderEditor(AppSettings.Reminder current, LocalDate start, boolean gregorian) {
        Bundle draft = new Bundle();
        draft.putBoolean("gregorian", gregorian);
        if (current == null) {
            ZonedDateTime now = ZonedDateTime.now(settings.zone());
            ZonedDateTime defaultTime = start.equals(now.toLocalDate())
                ? now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                : start.atTime(8, 0).atZone(settings.zone());
            HijriEngine.Date lunar = gregorian ? null : hijri(defaultTime.toLocalDate());
            draft.putString("day", digits(lunar == null ? defaultTime.getDayOfMonth() : lunar.day));
            draft.putInt("month", lunar == null ? defaultTime.getMonthValue() : lunar.month);
            draft.putString("year", digits(lunar == null ? defaultTime.getYear() : lunar.year));
            draft.putInt("hour", defaultTime.getHour());
            draft.putInt("minute", defaultTime.getMinute());
        } else {
            draft.putString("id", current.id);
            draft.putString("title", current.title);
            draft.putString("day", digits(current.day));
            draft.putInt("month", current.month);
            draft.putString("year", digits(current.year));
            draft.putInt("hour", current.hour);
            draft.putInt("minute", current.minute);
            draft.putInt("calendar", current.fixedCalendar == null ? 0 : current.fixedCalendar.ordinal() + 1);
            draft.putInt("repeat", current.repeat.ordinal());
        }
        editor = new ReminderEditor(draft);
    }

    private enum Choice { CALENDAR, MONTH, REPEAT, TIME }

    private final class ReminderEditor {
        private final String id;
        private final EditText title;
        private final EditText day;
        private final EditText year;
        private final TextView lunarButton;
        private final TextView solarButton;
        private final TextView calendarButton;
        private final TextView monthButton;
        private final TextView timeButton;
        private final TextView repeatButton;
        private final TextView repeatNote;
        private final ScrollView scroll;
        private final AlertDialog dialog;
        private AlertDialog chooser;
        private Choice activeChoice;
        private boolean gregorian;
        private int calendar;
        private int month;
        private int hour;
        private int minute;
        private int repeat;

        ReminderEditor(Bundle draft) {
            id = draft.getString("id");
            gregorian = draft.getBoolean("gregorian");
            calendar = draft.getInt("calendar");
            month = draft.getInt("month", 1);
            hour = draft.getInt("hour", 8);
            minute = draft.getInt("minute");
            repeat = draft.getInt("repeat");

            LinearLayout body = ui.column();
            ui.pad(body, 18, 6, 12);
            body.setFocusableInTouchMode(true);
            title = input(draft.getString("title", ""), tr("عنوان التذكير"), false, 100);
            body.addView(title);
            ui.gap(body, 12);
            body.addView(ui.text(tr("تقويم التذكير"), 14, ACCENT, true));
            ui.gap(body, 5);
            LinearLayout calendars = ui.row();
            ui.segments(calendars);
            lunarButton = addOption(calendars, tr("هجري"), false, () -> switchCalendar(false));
            View spacer = new View(activity);
            calendars.addView(spacer, new LinearLayout.LayoutParams(ui.dp(7), 1));
            solarButton = addOption(calendars, tr("ميلادي"), false, () -> switchCalendar(true));
            body.addView(calendars);
            calendarButton = ui.selector("", () -> choose(Choice.CALENDAR, null));
            LinearLayout.LayoutParams calendarLayout = new LinearLayout.LayoutParams(MATCH, WRAP);
            calendarLayout.topMargin = ui.dp(7);
            body.addView(calendarButton, calendarLayout);

            ui.gap(body, 12);
            body.addView(ui.text(tr("تاريخ البدء"), 14, ACCENT, true));
            ui.gap(body, 5);
            LinearLayout dateLabels = ui.row();
            dateLabels.addView(dateLabel(tr("رقم اليوم")), new LinearLayout.LayoutParams(ui.dp(52), WRAP));
            TextView monthCaption = dateLabel(tr("شهر"));
            LinearLayout.LayoutParams labelLayout = new LinearLayout.LayoutParams(0, WRAP, 1);
            labelLayout.setMarginStart(ui.dp(5));
            labelLayout.setMarginEnd(ui.dp(5));
            dateLabels.addView(monthCaption, labelLayout);
            dateLabels.addView(dateLabel(tr("السنة")), new LinearLayout.LayoutParams(ui.dp(65), WRAP));
            body.addView(dateLabels);
            LinearLayout date = ui.row();
            day = input(draft.getString("day", ""), tr("رقم اليوم"), true, 2);
            date.addView(day, new LinearLayout.LayoutParams(ui.dp(52), WRAP));
            monthButton = ui.selector("", () -> choose(Choice.MONTH, null));
            ui.weighted(date, monthButton);
            LinearLayout.LayoutParams monthLayout = (LinearLayout.LayoutParams) monthButton.getLayoutParams();
            monthLayout.setMarginStart(ui.dp(5));
            monthLayout.setMarginEnd(ui.dp(5));
            monthButton.setPaddingRelative(ui.dp(7), ui.dp(8), ui.dp(7), ui.dp(8));
            year = input(draft.getString("year", ""), tr("السنة"), true, 4);
            date.addView(year, new LinearLayout.LayoutParams(ui.dp(65), WRAP));
            body.addView(date);
            ui.gap(body, 10);
            timeButton = ui.selector("", () -> choose(Choice.TIME, null));
            body.addView(timeButton);
            ui.gap(body, 12);
            body.addView(ui.text(tr("التكرار"), 14, ACCENT, true));
            ui.gap(body, 5);
            repeatButton = ui.selector("", () -> choose(Choice.REPEAT, null));
            body.addView(repeatButton);
            repeatNote = ui.text(tr("تتخطى التذكيرات الأيام غير الموجودة، مثل ٣١ في شهرٍ أقصر."), 12, SUB, false);
            ui.pad(repeatNote, 0, 5, 0);
            body.addView(repeatNote);

            scroll = new ScrollView(activity);
            scroll.addView(body);
            dialog = new AlertDialog.Builder(activity).setTitle(id == null ? tr("إضافة تذكير") : tr("تعديل التذكير"))
                .setView(scroll).setPositiveButton(tr("حفظ"), null).setNegativeButton(tr("إلغاء"), null).create();
            dialog.setOnDismissListener(ignored -> { if (editor == this) editor = null; });
            refreshChoices();
            show(dialog);
            if (dialog.getWindow() != null) {
                dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> save());

            EditText previouslyFocused = focusedField(draft.getString("focus", ""));
            if (previouslyFocused != null) {
                previouslyFocused.requestFocus();
                int length = previouslyFocused.length();
                previouslyFocused.setSelection(Math.max(0, Math.min(draft.getInt("selection", length), length)));
            } else {
                body.requestFocus();
            }
            int position = draft.getInt("scroll");
            if (position > 0) scroll.post(() -> scroll.scrollTo(0, position));
            String nested = draft.getString("chooser");
            if (nested != null) choose(Choice.valueOf(nested), draft);
        }

        private TextView addOption(LinearLayout row, String label, boolean primary, Runnable action) {
            TextView option = ui.button(label, primary, action);
            ui.weighted(row, option);
            return option;
        }

        private TextView dateLabel(String label) {
            TextView caption = ui.text(label, 11, SUB, true);
            caption.setGravity(Gravity.CENTER);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return caption;
        }

        private EditText input(String value, String label, boolean numeric, int length) {
            EditText field = new EditText(activity);
            field.setSingleLine(true);
            if (numeric) {
                field.setKeyListener(DigitsKeyListener.getInstance(DisplayFormat.numericKeyCharacters()));
                field.setRawInputType(InputType.TYPE_CLASS_NUMBER);
                field.setTextDirection(View.TEXT_DIRECTION_LTR);
            } else {
                field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                field.setTextDirection(L10n.direction());
            }
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
            field.setMinHeight(ui.dp(48));
            field.setTextSize(numeric ? 18 : 15);
            field.setTextColor(INK);
            field.setHintTextColor(SUB);
            if (!numeric) field.setHint(label);
            field.setContentDescription(label);
            field.setText(value);
            field.setGravity((numeric ? Gravity.CENTER_HORIZONTAL : Gravity.START) | Gravity.CENTER_VERTICAL);
            ui.field(field, numeric);
            return field;
        }

        private Bundle saveState() {
            Bundle state = new Bundle();
            state.putString("id", id);
            state.putString("title", title.getText().toString());
            state.putString("day", day.getText().toString());
            state.putString("year", year.getText().toString());
            state.putBoolean("gregorian", gregorian);
            state.putInt("calendar", calendar);
            state.putInt("month", month);
            state.putInt("hour", hour);
            state.putInt("minute", minute);
            state.putInt("repeat", repeat);
            state.putInt("scroll", scroll.getScrollY());
            for (String key : new String[]{"title", "day", "year"}) {
                EditText field = focusedField(key);
                if (field.hasFocus()) {
                    state.putString("focus", key);
                    state.putInt("selection", field.getSelectionEnd());
                    break;
                }
            }
            if (chooser != null && activeChoice != null) {
                state.putString("chooser", activeChoice.name());
                if (activeChoice == Choice.TIME) state.putBundle("clock", chooser.onSaveInstanceState());
                else state.putInt("choicePosition", chooser.getListView().getFirstVisiblePosition());
            }
            return state;
        }

        private EditText focusedField(String key) {
            switch (key) {
                case "title": return title;
                case "day": return day;
                case "year": return year;
                default: return null;
            }
        }

        private void dismiss() {
            if (chooser != null) chooser.dismiss();
            dialog.dismiss();
        }

        private HijriEngine.Calendar fixedCalendar() {
            return calendar == 0 ? null : HijriEngine.Calendar.values()[calendar - 1];
        }

        private void switchCalendar(boolean solar) {
            if (gregorian == solar) return;
            LocalDate converted = selectedDate();
            gregorian = solar;
            if (converted != null) {
                HijriEngine.Calendar fixed = fixedCalendar();
                HijriEngine.Date lunar = solar ? null : HijriEngine.date(converted,
                    fixed == null ? settings.calendar : fixed, fixed == null ? settings.hijriAdjustment : 0);
                day.setText(digits(lunar == null ? converted.getDayOfMonth() : lunar.day));
                month = lunar == null ? converted.getMonthValue() : lunar.month;
                year.setText(digits(lunar == null ? converted.getYear() : lunar.year));
            }
            refreshChoices();
        }

        private LocalDate selectedDate() {
            int chosenYear = number(year);
            int chosenDay = number(day);
            if (gregorian) {
                try {
                    return LocalDate.of(chosenYear, month, chosenDay);
                } catch (DateTimeException invalidDate) {
                    return null;
                }
            }
            HijriEngine.Calendar fixed = fixedCalendar();
            return HijriEngine.gregorian(chosenYear, month, chosenDay, fixed == null ? settings.calendar : fixed,
                fixed == null ? settings.hijriAdjustment : 0);
        }

        private void refreshChoices() {
            setSelected(lunarButton, !gregorian, () -> switchCalendar(false));
            setSelected(solarButton, gregorian, () -> switchCalendar(true));
            calendarButton.setVisibility(gregorian ? View.GONE : View.VISIBLE);
            if (!gregorian) {
                calendarButton.setText(calendarLabels()[calendar]);
                calendarButton.setContentDescription(tr("تقويم التذكير") + " • " + calendarButton.getText());
            }
            monthButton.setText(monthLabel(month, gregorian));
            monthButton.setContentDescription(tr("شهر") + " • " + monthButton.getText());
            timeButton.setText(tr("وقت التذكير  •  ") + activity.clockTime(hour, minute));
            repeatButton.setText(tr(AppSettings.Repeat.values()[repeat].label));
            repeatButton.setContentDescription(tr("التكرار") + " • " + repeatButton.getText());
            repeatNote.setVisibility(repeat >= AppSettings.Repeat.MONTHLY.ordinal() ? View.VISIBLE : View.GONE);
        }

        private void setSelected(TextView button, boolean selected, Runnable action) {
            ui.styleSegment(button, selected, action);
        }

        private String[] calendarLabels() {
            HijriEngine.Calendar[] calendars = HijriEngine.Calendar.values();
            String[] labels = new String[calendars.length + 1];
            labels[0] = tr("تقويم التطبيق  •  ") + L10n.calendar(settings.calendar);
            for (int i = 0; i < calendars.length; i++) labels[i + 1] = L10n.calendar(calendars[i]);
            return labels;
        }

        private void choose(Choice choice, Bundle restored) {
            activeChoice = choice;
            if (choice == Choice.TIME) {
                chooser = new TimePickerDialog(activity, (picker, selectedHour, selectedMinute) -> {
                    hour = selectedHour;
                    minute = selectedMinute;
                    refreshChoices();
                }, hour, minute, settings.use24Hour);
            } else {
                String[] labels;
                int selected;
                String heading;
                switch (choice) {
                    case CALENDAR:
                        labels = calendarLabels();
                        selected = calendar;
                        heading = tr("تقويم التذكير");
                        break;
                    case MONTH:
                        labels = new String[12];
                        for (int i = 0; i < labels.length; i++) labels[i] = monthLabel(i + 1, gregorian);
                        selected = month - 1;
                        heading = tr("شهر");
                        break;
                    default:
                        AppSettings.Repeat[] repeats = AppSettings.Repeat.values();
                        labels = new String[repeats.length];
                        for (int i = 0; i < repeats.length; i++) labels[i] = tr(repeats[i].label);
                        selected = repeat;
                        heading = tr("التكرار");
                        break;
                }
                chooser = new AlertDialog.Builder(activity).setTitle(heading)
                    .setSingleChoiceItems(labels, selected, (list, index) -> {
                        switch (choice) {
                            case CALENDAR: calendar = index; break;
                            case MONTH: month = index + 1; break;
                            default: repeat = index; break;
                        }
                        refreshChoices();
                        list.dismiss();
                    }).setNegativeButton(tr("إلغاء"), null).create();
            }
            chooser.setOnDismissListener(ignored -> {
                chooser = null;
                activeChoice = null;
            });
            show(chooser);
            if (restored == null) return;
            if (choice == Choice.TIME) {
                Bundle clockState = restored.getBundle("clock");
                if (clockState != null) chooser.onRestoreInstanceState(clockState);
            } else {
                chooser.getListView().setSelection(restored.getInt("choicePosition"));
            }
        }

        private void save() {
            String name = title.getText().toString().trim();
            int chosenYear = number(year);
            if (name.isEmpty()) {
                title.setError(tr("أدخل عنوان التذكير"));
                title.requestFocus();
                return;
            }
            int minimumYear = gregorian ? 1900 : 1300;
            int maximumYear = gregorian ? 2200 : 1600;
            if (chosenYear < minimumYear || chosenYear > maximumYear) {
                year.setError(tr(gregorian ? "اختر سنة بين ١٩٠٠ و٢٢٠٠" : "اختر سنة بين ١٣٠٠ و١٦٠٠"));
                year.requestFocus();
                return;
            }
            LocalDate date = selectedDate();
            if (date == null) {
                day.setError(tr("هذا اليوم غير موجود في الشهر المختار"));
                day.requestFocus();
                return;
            }
            AppSettings.Repeat cadence = AppSettings.Repeat.values()[repeat];
            if (cadence == AppSettings.Repeat.ONCE
                && !date.atTime(hour, minute).atZone(settings.zone()).toInstant().isAfter(Instant.now())) {
                day.setError(tr("اختر تاريخًا ووقتًا في المستقبل"));
                day.requestFocus();
                return;
            }
            AppSettings.Reminder saved = new AppSettings.Reminder(id == null ? UUID.randomUUID().toString() : id,
                name, chosenYear, month, number(day), hour, minute, cadence, fixedCalendar(), gregorian);
            AppSettings.Reminder previous = findReminder(id);
            if (previous == null) settings.reminders.add(saved);
            else settings.reminders.set(settings.reminders.indexOf(previous), saved);
            dismiss();
            activity.changed();
            activity.openTab(2);
            activity.toast(tr("تم حفظ التذكير"));
        }
    }

    private static String monthLabel(int month, boolean gregorian) {
        return gregorian ? Month.of(month).getDisplayName(TextStyle.FULL, L10n.locale())
            : tr(HijriEngine.monthLabel(month));
    }

    private static int number(EditText field) {
        try {
            return Integer.parseInt(DisplayFormat.asciiNumber(field.getText().toString()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void show(AlertDialog dialog) {
        ui.showDialog(dialog);
    }
}
