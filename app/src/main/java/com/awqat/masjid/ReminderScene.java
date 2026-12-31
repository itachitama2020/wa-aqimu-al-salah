package com.awqat.masjid;

import android.os.Bundle;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.format.TextStyle;
import java.util.Locale;

/** Only semantic values travel with the notification. Resource IDs can change on upgrade. */
record ReminderScene(Kind kind, int day) {
    enum Kind {
        DEFAULT(R.drawable.alert_isha),
        FASTING(R.drawable.alert_fasting), WHITE_DAYS(R.drawable.alert_hijri), SUHOOR(R.drawable.alert_suhoor),
        MORNING(R.drawable.alert_dhikr_morning), EVENING(R.drawable.alert_dhikr_evening),
        WEEKLY(R.drawable.alert_weekly), HIJRI(R.drawable.alert_hijri), GREGORIAN(R.drawable.alert_gregorian);

        final int drawable;
        Kind(int drawable) { this.drawable = drawable; }
    }

    static ReminderScene preset(Bundle event, PresetReminders.Kind kind) {
        if (event.getBoolean(PresetReminders.WHITE_SUHOOR)) return new ReminderScene(Kind.SUHOOR, 0);
        if (event.getBoolean("presetFasting")) {
            return event.getBoolean("whiteDays") ? new ReminderScene(Kind.WHITE_DAYS, 15)
                    : new ReminderScene(Kind.FASTING, 0);
        }
        return new ReminderScene(switch (kind) {
            case MORNING -> Kind.MORNING;
            case EVENING -> Kind.EVENING;
            case SUNRISE -> Kind.DEFAULT; // Sunrise has its own before/at/after scenes.
        }, 0);
    }

    static ReminderScene personal(AppSettings settings, AppSettings.Reminder reminder, long origin) {
        // Use the scheduled delivery date just like the body, even across midnight or a snooze.
        var date = Instant.ofEpochMilli(origin).atZone(settings.zone()).toLocalDate();
        if (reminder.repeat == AppSettings.Repeat.WEEKLY) {
            return new ReminderScene(Kind.WEEKLY, date.getDayOfWeek().getValue());
        }
        return reminder.gregorian ? new ReminderScene(Kind.GREGORIAN, 0)
                : new ReminderScene(Kind.HIJRI, reminder.date(date, settings).day);
    }

    void write(Bundle data) {
        data.putString("reminderScene", kind.name());
        data.putInt("sceneDay", day);
    }

    static ReminderScene read(Bundle data) {
        return data == null ? new ReminderScene(Kind.DEFAULT, 0)
                : new ReminderScene(AppSettings.readEnum(Kind.DEFAULT, data.getString("reminderScene", "")),
                        data.getInt("sceneDay"));
    }

    String weekday(Locale locale) {
        return kind == Kind.WEEKLY && day >= 1 && day <= 7
                ? DayOfWeek.of(day).getDisplayName(TextStyle.FULL, locale) : "";
    }

    String screenBody(String body, Locale locale) {
        // Gregorian notifications already include the weekday. Keep the date's bidi isolate intact.
        String weekday = weekday(locale);
        if (body == null || weekday.isEmpty()) return body;
        int start = body.startsWith("\u2067") ? 1 : 0;
        String prefix = weekday + ("ar".equals(locale.getLanguage()) ? "، " : ", ");
        return body.startsWith(prefix, start)
                ? body.substring(0, start) + body.substring(start + prefix.length()) : body;
    }
}
