package com.awqat.masjid;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Resolves recurrence in the selected calendar and local time zone. */
final class ReminderSchedule {
    private static final int MONTHLY_SEARCH_LIMIT = 14;
    private static final int YEARLY_SEARCH_LIMIT = 40;
    private static final int PRAYER_DATE_LOOKBACK = 2;
    private static final int WEEKDAY_SEARCH_LIMIT = 14;

    private ReminderSchedule() {}

    static ZonedDateTime next(AppSettings settings, AppSettings.Reminder reminder, Instant after) {
        Occurrence occurrence = nextOccurrence(settings, reminder, after);
        return occurrence == null ? null : occurrence.time();
    }

    record Occurrence(LocalDate date, ZonedDateTime time) {}

    static Map<LocalDate, List<Integer>> calendarColors(AppSettings settings, LocalDate start, LocalDate end) {
        Map<LocalDate, List<Integer>> colors = new HashMap<>();
        Instant first = start.atStartOfDay(settings.zone()).toInstant();
        Instant afterLast = end.atStartOfDay(settings.zone()).toInstant();
        for (AppSettings.Reminder reminder : settings.reminders) {
            Instant cursor = first.minusNanos(1);
            Occurrence occurrence = nextOccurrence(settings, reminder, cursor);
            while (occurrence != null && occurrence.time().toInstant().isBefore(afterLast)) {
                ZonedDateTime time = occurrence.time();
                colors.computeIfAbsent(time.toLocalDate(), day -> new ArrayList<>()).add(reminder.color);
                occurrence = nextOccurrence(settings, reminder, time.toInstant());
            }
        }
        return colors;
    }

    /**
     * Sets the stored anchor to the first genuinely future occurrence, so elapsed occurrences do not
     * consume a newly authored finite series. A date chosen from the calendar is a lower bound,
     * with an exact reference date for a one-time reminder.
     */
    static AppSettings.Reminder withNextStart(AppSettings settings, AppSettings.Reminder draft,
                                              LocalDate selectedDate, Instant now) {
        if (selectedDate != null && draft.repeat == AppSettings.Repeat.ONCE) {
            return futureOccurrence(settings, draft, selectedDate, now) == null
                    ? null : withAnchor(settings, draft, selectedDate);
        }
        LocalDate earliest = firstReferenceDate(settings, draft, now);
        if (selectedDate != null && selectedDate.isAfter(earliest)) earliest = selectedDate;

        if (draft.repeat == AppSettings.Repeat.MONTHLY || draft.repeat == AppSettings.Repeat.YEARLY) {
            HijriEngine.Date lunar = draft.gregorian ? null : draft.date(earliest, settings);
            int year = lunar == null ? earliest.getYear() : lunar.year;
            int month = lunar == null ? earliest.getMonthValue() : lunar.month;
            if (draft.repeat == AppSettings.Repeat.YEARLY) month = draft.month;
            AppSettings.Reminder unbounded = copyWithDate(draft, year, month, draft.day, 0);
            Occurrence first = nextCalendarDate(settings, unbounded, earliest, now);
            return first == null ? null : withAnchor(settings, draft, first.date());
        }

        int weekdays = draft.weekdays;
        if (weekdays == 0) {
            weekdays = selectedDate != null && draft.repeat == AppSettings.Repeat.WEEKLY
                    ? weekday(selectedDate) : AppSettings.Reminder.WEEKDAY_MASK;
        }
        LocalDate candidate = earliest;
        for (int i = 0; i < WEEKDAY_SEARCH_LIMIT; i++, candidate = candidate.plusDays(1)) {
            if ((weekdays & weekday(candidate)) != 0 && futureOccurrence(settings, draft, candidate, now) != null) {
                return withAnchor(settings, draft, candidate);
            }
        }
        return null;
    }

    private static AppSettings.Reminder withAnchor(AppSettings settings, AppSettings.Reminder draft,
                                                    LocalDate anchor) {
        HijriEngine.Date lunar = draft.gregorian ? null : draft.date(anchor, settings);
        return lunar == null
                ? copyWithDate(draft, anchor.getYear(), anchor.getMonthValue(), anchor.getDayOfMonth(), draft.repeatCount)
                : copyWithDate(draft, lunar.year, lunar.month, lunar.day, draft.repeatCount);
    }

    private static AppSettings.Reminder copyWithDate(AppSettings.Reminder draft, int year, int month, int day, int count) {
        return new AppSettings.Reminder(draft.id, draft.title, year, month, day, draft.hour, draft.minute,
                draft.repeat, draft.fixedCalendar, draft.gregorian, draft.enabled, draft.weekdays,
                draft.prayer, draft.prayerOffset, count, draft.sound, draft.customSound, draft.alertOptions, draft.color);
    }

    static Occurrence nextOccurrence(AppSettings settings, AppSettings.Reminder reminder, Instant after) {
        if (!reminder.enabled) return null;
        LocalDate today = firstReferenceDate(settings, reminder, after);
        if (reminder.repeat == AppSettings.Repeat.MONTHLY || reminder.repeat == AppSettings.Repeat.YEARLY) {
            return nextCalendarDate(settings, reminder, today, after);
        }
        LocalDate anchor = reminder.start(settings);
        if (anchor == null) return null;
        if (reminder.repeat == AppSettings.Repeat.ONCE) return futureOccurrence(settings, reminder, anchor, after);

        int weekdays = reminder.weekdays;
        if (weekdays == 0) weekdays = reminder.repeat == AppSettings.Repeat.WEEKLY ? weekday(anchor)
                : AppSettings.Reminder.WEEKDAY_MASK;
        LocalDate candidate = today.isAfter(anchor) ? today : anchor;
        long rank = selectedDaysBefore(anchor, candidate, weekdays);
        // The pivot can precede the next eligible weekday by at most seven days.
        for (int day = 0; day < WEEKDAY_SEARCH_LIMIT; day++, candidate = candidate.plusDays(1)) {
            if ((weekdays & weekday(candidate)) == 0) continue;
            if (reminder.repeatCount > 0 && rank++ >= reminder.repeatCount) return null;
            Occurrence occurrence = futureOccurrence(settings, reminder, candidate, after);
            if (occurrence != null) return occurrence;
        }
        return null;
    }

    private static LocalDate firstReferenceDate(AppSettings settings, AppSettings.Reminder reminder, Instant after) {
        LocalDate today = after.atZone(settings.zone()).toLocalDate();
        return reminder.prayer == null ? today : today.minusDays(PRAYER_DATE_LOOKBACK);
    }

    private static Occurrence nextCalendarDate(AppSettings settings, AppSettings.Reminder reminder,
                                                 LocalDate today, Instant after) {
        HijriEngine.Date lunar = reminder.gregorian ? null : reminder.date(today, settings);
        int year = lunar == null ? today.getYear() : lunar.year;
        int month = lunar == null ? today.getMonthValue() : lunar.month;
        boolean yearly = reminder.repeat == AppSettings.Repeat.YEARLY;
        long firstMonth = monthIndex(reminder.year, reminder.month);
        long currentMonth = monthIndex(year, yearly ? reminder.month : month);
        // Skip missing dates instead of silently moving a reminder to a different day.
        int limit = yearly ? YEARLY_SEARCH_LIMIT : MONTHLY_SEARCH_LIMIT;
        int step = yearly ? 12 : 1;
        long candidate = Math.max(firstMonth, currentMonth);
        long end = candidate + (long) limit * step;
        long rank = (candidate - firstMonth) / step;
        if (reminder.repeatCount > 0 && reminder.day > (reminder.gregorian ? 28 : 29)) {
            // A finite series counts real dates, not the shorter months or non-leap years it crosses.
            candidate = firstMonth;
            rank = 0;
        }
        int skipped = 0;
        for (; candidate < end && candidate < monthIndex(10_000, 1); candidate += step) {
            if (reminder.repeatCount > 0 && rank >= reminder.repeatCount) return null;
            LocalDate date = reminder.inMonth((int) Math.floorDiv(candidate, 12), (int) Math.floorMod(candidate, 12) + 1, settings);
            if (date == null && ++skipped >= limit) return null;
            if (date == null) continue;
            skipped = 0;
            rank++;
            if (date.isBefore(today)) continue;
            Occurrence occurrence = futureOccurrence(settings, reminder, date, after);
            if (occurrence != null) return occurrence;
        }
        return null;
    }

    private static int weekday(LocalDate day) {
        return 1 << (day.getDayOfWeek().getValue() - 1);
    }

    private static long selectedDaysBefore(LocalDate start, LocalDate end, int weekdays) {
        long days = ChronoUnit.DAYS.between(start, end);
        long selected = days / 7 * Integer.bitCount(weekdays);
        for (int day = 0; day < days % 7; day++) {
            if ((weekdays & weekday(start.plusDays(day))) != 0) selected++;
        }
        return selected;
    }

    private static long monthIndex(int year, int month) {
        return (long) year * 12 + month - 1;
    }

    private static Occurrence futureOccurrence(AppSettings settings, AppSettings.Reminder reminder,
                                               LocalDate date, Instant after) {
        ZonedDateTime time = reminder.prayer == null
                ? date.atTime(reminder.hour, reminder.minute).atZone(settings.zone())
                : settings.prayerTimes(date).get(reminder.prayer).plusMinutes(reminder.prayerOffset);
        return time.toInstant().isAfter(after) ? new Occurrence(date, time) : null;
    }
}
