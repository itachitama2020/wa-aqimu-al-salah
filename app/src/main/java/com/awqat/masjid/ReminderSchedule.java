package com.awqat.masjid;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/** Resolves recurrence in the selected calendar and local time zone. */
final class ReminderSchedule {
    private static final int MONTHLY_SEARCH_LIMIT = 14;
    private static final int YEARLY_SEARCH_LIMIT = 40;

    private ReminderSchedule() {}

    static ZonedDateTime next(AppSettings settings, AppSettings.Reminder reminder, Instant after) {
        LocalDate today = after.atZone(settings.zone()).toLocalDate();
        if (reminder.repeat == AppSettings.Repeat.MONTHLY || reminder.repeat == AppSettings.Repeat.YEARLY) {
            return nextCalendarDate(settings, reminder, today, after);
        }
        LocalDate anchor = reminder.start(settings);
        if (anchor == null) return null;
        ZonedDateTime first = atTime(settings, reminder, anchor);
        if (first.toInstant().isAfter(after)) return first;
        if (reminder.repeat == AppSettings.Repeat.ONCE) return null;

        int interval = reminder.repeat == AppSettings.Repeat.WEEKLY ? 7 : 1;
        long elapsedDays = ChronoUnit.DAYS.between(anchor, today);
        LocalDate candidate = anchor.plusDays(elapsedDays / interval * interval);
        ZonedDateTime time = atTime(settings, reminder, candidate);
        return time.toInstant().isAfter(after) ? time : atTime(settings, reminder, candidate.plusDays(interval));
    }

    private static ZonedDateTime nextCalendarDate(AppSettings settings, AppSettings.Reminder reminder,
                                                   LocalDate today, Instant after) {
        HijriEngine.Date lunar = reminder.gregorian ? null : reminder.date(today, settings);
        int year = lunar == null ? today.getYear() : lunar.year;
        int month = lunar == null ? today.getMonthValue() : lunar.month;
        boolean yearly = reminder.repeat == AppSettings.Repeat.YEARLY;
        long firstMonth = monthIndex(reminder.year, reminder.month);
        long currentMonth = monthIndex(year, yearly ? reminder.month : month);
        long candidate = Math.max(firstMonth, currentMonth);

        // Skip missing dates instead of silently moving a reminder to a different day.
        int limit = yearly ? YEARLY_SEARCH_LIMIT : MONTHLY_SEARCH_LIMIT;
        int step = yearly ? 12 : 1;
        for (int i = 0; i < limit; i++, candidate += step) {
            LocalDate date = reminder.inMonth((int) (candidate / 12), (int) (candidate % 12) + 1, settings);
            if (date == null) continue;
            ZonedDateTime time = atTime(settings, reminder, date);
            if (time.toInstant().isAfter(after)) return time;
        }
        return null;
    }

    private static long monthIndex(int year, int month) {
        return (long) year * 12 + month - 1;
    }

    private static ZonedDateTime atTime(AppSettings settings, AppSettings.Reminder reminder, LocalDate date) {
        return date.atTime(reminder.hour, reminder.minute).atZone(settings.zone());
    }
}
