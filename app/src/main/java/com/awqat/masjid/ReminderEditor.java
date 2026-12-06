package com.awqat.masjid;

import static com.awqat.masjid.DisplayFormat.*;
import static com.awqat.masjid.L10n.tr;
import static com.awqat.masjid.Ui.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class ReminderEditor {
    private enum Choice { CALENDAR, MONTH, REPEAT, TIME, PRAYER, WEEKDAYS, COUNT_MODE, SOUND }
    private static final String[] VALUES = {"title", "day", "year", "month", "gregorian", "calendar",
            "hour", "minute", "repeat", "prayer", "offset", "weekdays", "finite", "count", "sound", "customSound"};

    private final MainActivity activity;
    private final Ui ui;
    private final AppSettings settings;
    private final Bundle draft;
    private final Bundle initial;
    private final Consumer<AppSettings.Reminder> complete;
    private final Runnable back;
    private AlertDialog chooser;
    private Choice activeChoice;
    private Bundle restoredChooser;
    private EditText title;
    private EditText day;
    private EditText year;
    private NumberControl offset;
    private NumberControl count;
    private TextView hijri;
    private TextView gregorian;
    private TextView calendar;
    private TextView month;
    private TextView fixedTime;
    private TextView prayerTime;
    private TextView clock;
    private TextView prayer;
    private TextView repeat;
    private TextView weekdays;
    private TextView countMode;
    private TextView dateCalendar;
    private TextView dateHint;
    private TextView dateToggle;
    private View dateDetails;
    private TextView sound;
    private TextView save;
    private View offsetSection;
    private View countSection;
    private View calendarModes;
    private View countFields;
    private boolean refreshPaused;

    ReminderEditor(MainActivity activity, AppSettings.Reminder reminder, LocalDate date, boolean gregorian,
                   Consumer<AppSettings.Reminder> complete, Runnable back) {
        this(activity, emptyDraft(activity, reminder, date, gregorian), complete, back);
    }

    ReminderEditor(MainActivity activity, Bundle state, Consumer<AppSettings.Reminder> complete, Runnable back) {
        this.activity = activity;
        settings = activity.settings;
        ui = activity.ui;
        this.complete = complete;
        this.back = back;
        draft = state.getBundle("values") == null ? new Bundle(state) : state.getBundle("values");
        Bundle baseline = state.getBundle("baseline");
        initial = baseline == null ? new Bundle(draft) : baseline;
        restoredChooser = state.getBundle("activeChoice");
    }

    private static Bundle emptyDraft(MainActivity activity, AppSettings.Reminder reminder, LocalDate start,
                                     boolean gregorian) {
        Bundle draft = new Bundle();
        draft.putBoolean("gregorian", gregorian);
        draft.putString("offset", digits(reminder == null ? 0 : reminder.prayerOffset));
        draft.putString("count", digits(reminder == null || reminder.repeatCount == 0 ? 2 : reminder.repeatCount));
        draft.putString("sound", reminder == null ? AppSettings.ReminderSound.DEFAULT.name() : reminder.sound.name());
        draft.putString("customSound", reminder == null ? "" : reminder.customSound);
        if (reminder == null) {
            ZonedDateTime now = ZonedDateTime.now(activity.settings.zone());
            ZonedDateTime proposed = start.equals(now.toLocalDate())
                    ? now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                    : start.atTime(8, 0).atZone(activity.settings.zone());
            HijriEngine.Date lunar = gregorian ? null : HijriEngine.date(proposed.toLocalDate(),
                    activity.settings.calendar, activity.settings.hijriAdjustment);
            draft.putString("title", "");
            draft.putString("day", digits(lunar == null ? proposed.getDayOfMonth() : lunar.day));
            draft.putInt("month", lunar == null ? proposed.getMonthValue() : lunar.month);
            draft.putString("year", digits(lunar == null ? proposed.getYear() : lunar.year));
            draft.putInt("hour", proposed.getHour());
            draft.putInt("minute", proposed.getMinute());
        } else {
            draft.putString("id", reminder.id);
            draft.putString("title", reminder.title);
            draft.putString("day", digits(reminder.day));
            draft.putInt("month", reminder.month);
            draft.putString("year", digits(reminder.year));
            draft.putInt("hour", reminder.hour);
            draft.putInt("minute", reminder.minute);
            draft.putInt("calendar", reminder.fixedCalendar == null ? 0 : reminder.fixedCalendar.ordinal() + 1);
            draft.putInt("repeat", reminder.repeat.ordinal());
            draft.putInt("prayer", reminder.prayer == null ? -1 : reminder.prayer.ordinal());
            draft.putInt("weekdays", reminder.weekdays);
            draft.putBoolean("finite", reminder.repeat != AppSettings.Repeat.ONCE && reminder.repeatCount > 0);
            draft.putBoolean("disabled", !reminder.enabled);
        }
        if (reminder == null) draft.putInt("prayer", -1);
        return draft;
    }

    void render(LinearLayout page) {
        TextView retreat = ui.quietButton(activity.getString(R.string.reminder_editor_back), back);
        LinearLayout.LayoutParams retreatSize = new LinearLayout.LayoutParams(WRAP, WRAP);
        retreatSize.gravity = Gravity.START;
        page.addView(retreat, retreatSize);
        ui.gap(page, 8);
        ui.title(page, tr(draft.getString("id") == null ? "إضافة تذكير" : "تعديل التذكير"));
        ui.gap(page, 9);
        title = input("title", tr("عنوان التذكير"), false, 100);
        page.addView(title);

        LinearLayout timing = section(page, R.string.reminder_time_basis);
        LinearLayout timeModes = ui.row();
        ui.segments(timeModes);
        fixedTime = segment(timeModes, activity.getString(R.string.reminder_local_time), selectedPrayer() == null,
                () -> setPrayer(null));
        prayerTime = segment(timeModes, activity.getString(R.string.reminder_prayer_time), selectedPrayer() != null,
                () -> setPrayer(PrayerEngine.Prayer.FAJR));
        timing.addView(timeModes);
        clock = selector(timing, Choice.TIME);
        prayer = selector(timing, Choice.PRAYER);
        LinearLayout offsetFields = ui.column();
        ui.gap(offsetFields, 7);
        String offsetLabel = activity.getString(R.string.reminder_prayer_offset);
        offsetFields.addView(ui.text(offsetLabel, 13, INK, true));
        offset = numberControl("offset", offsetLabel, -AppSettings.Reminder.MAX_PRAYER_OFFSET,
                AppSettings.Reminder.MAX_PRAYER_OFFSET, 0);
        offsetFields.addView(offset);
        offsetFields.addView(ui.text(activity.getString(R.string.reminder_prayer_offset_hint), 12, SUB, false));
        offsetSection = offsetFields;
        timing.addView(offsetSection);

        LinearLayout cadence = section(page, R.string.reminder_repeat);
        repeat = selector(cadence, Choice.REPEAT);
        weekdays = selector(cadence, Choice.WEEKDAYS);

        LinearLayout date = section(page, R.string.reminder_start);
        dateToggle = ui.selector("", () -> {
            draft.putBoolean("dateExpanded", !draft.getBoolean("dateExpanded"));
            refreshDate();
        });
        date.addView(dateToggle);
        LinearLayout details = ui.column();
        ui.gap(details, 7);
        dateDetails = details;
        date.addView(details);
        LinearLayout calendars = ui.row();
        ui.segments(calendars);
        hijri = segment(calendars, tr("هجري"), !solar(), () -> switchCalendar(false));
        gregorian = segment(calendars, tr("ميلادي"), solar(), () -> switchCalendar(true));
        calendarModes = calendars;
        details.addView(calendars);
        dateCalendar = ui.text("", 13, SUB, false);
        details.addView(dateCalendar);
        calendar = selector(details, Choice.CALENDAR);
        month = selector(details, Choice.MONTH);
        ui.gap(details, 6);
        LinearLayout dateFields = ui.row();
        day = dateField(dateFields, "day", tr("رقم اليوم"), 2);
        dateFields.addView(new View(activity), new LinearLayout.LayoutParams(ui.dp(7), 1));
        year = dateField(dateFields, "year", tr("السنة"), 4);
        details.addView(dateFields);
        dateHint = ui.text(tr("تتخطى التذكيرات الأيام غير الموجودة، مثل ٣١ في شهرٍ أقصر."), 12, SUB, false);
        ui.pad(dateHint, 0, 5, 0);
        date.addView(dateHint);

        LinearLayout repeatLimit = section(page, R.string.reminder_period);
        countMode = selector(repeatLimit, Choice.COUNT_MODE);
        LinearLayout countControls = ui.column();
        ui.gap(countControls, 7);
        String countLabel = activity.getString(R.string.reminder_repeat_count);
        countControls.addView(ui.text(countLabel, 13, INK, true));
        count = numberControl("count", countLabel, 1, AppSettings.Reminder.MAX_REPEAT_COUNT, 2);
        countControls.addView(count);
        repeatLimit.addView(countControls);
        countFields = countControls;
        countSection = repeatLimit;

        LinearLayout audio = section(page, R.string.reminder_sound);
        sound = selector(audio, Choice.SOUND);
        ui.gap(page, 13);
        save = ui.button(activity.getString(R.string.settings_save), true, this::save);
        page.addView(save);
        refreshChoices();
        restoreFocus();
    }

    private LinearLayout section(LinearLayout page, int heading) {
        ui.gap(page, 11);
        LinearLayout card = ui.card(page);
        ui.pad(card, 11, 8, 10);
        TextView label = ui.text(activity.getString(heading), 16, INK, true);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        card.addView(label);
        ui.gap(card, 7);
        return card;
    }

    private TextView selector(LinearLayout parent, Choice choice) {
        TextView button = ui.selector("", () -> choose(choice, null));
        LinearLayout.LayoutParams shell = new LinearLayout.LayoutParams(MATCH, WRAP);
        shell.topMargin = ui.dp(4);
        parent.addView(button, shell);
        return button;
    }

    private TextView segment(LinearLayout row, String label, boolean selected, Runnable action) {
        TextView button = ui.segment(label, selected, action);
        ui.weighted(row, button);
        return button;
    }

    private EditText dateField(LinearLayout row, String key, String label, int length) {
        LinearLayout cell = ui.column();
        cell.addView(ui.text(label, 12, SUB, false));
        EditText field = input(key, label, true, length);
        cell.addView(field);
        ui.weighted(row, cell);
        return field;
    }

    private EditText input(String key, String label, boolean numeric, int length) {
        EditText field = new EditText(activity);
        field.setSingleLine(true);
        if (numeric) {
            field.setKeyListener(DigitsKeyListener.getInstance(DisplayFormat.numericKeyCharacters()));
            field.setRawInputType(InputType.TYPE_CLASS_NUMBER);
            field.setTextDirection(View.TEXT_DIRECTION_LTR);
        } else {
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            field.setTextDirection(L10n.direction());
            field.setHint(label);
        }
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        field.setTextSize(numeric ? 18 : 16);
        field.setTextColor(INK);
        field.setHintTextColor(SUB);
        field.setContentDescription(label);
        field.setText(draft.getString(key, ""));
        field.setGravity((numeric ? Gravity.CENTER_HORIZONTAL : Gravity.START) | Gravity.CENTER_VERTICAL);
        ui.field(field, numeric);
        watch(field, key);
        return field;
    }

    private NumberControl numberControl(String key, String label, int minimum, int maximum, int fallback) {
        Integer parsed = number(draft.getString(key, ""));
        NumberControl control = new NumberControl(activity, ui, label, minimum, maximum, parsed == null ? fallback : parsed,
                draft.getString(key));
        watch(control.field(), key);
        return control;
    }

    private void watch(EditText field, String key) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                draft.putString(key, text.toString());
                if (field.getError() != null) field.setError(null);
                if (!refreshPaused) {
                    applySaveVisibility();
                    if (key.equals("day") || key.equals("year")) refreshDate();
                }
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private void applySaveVisibility() {
        if (save != null) save.setVisibility(dirty() ? View.VISIBLE : View.GONE);
    }

    boolean dirty() {
        for (String key : VALUES) {
            if (activeValue(key) && !Objects.equals(draft.get(key), initial.get(key))) return true;
        }
        return false;
    }

    private boolean activeValue(String key) {
        return switch (key) {
            case "offset" -> selectedPrayer() != null;
            case "hour", "minute" -> selectedPrayer() == null;
            case "calendar" -> !solar();
            case "weekdays" -> canSelectWeekdays();
            case "finite" -> repeat() != AppSettings.Repeat.ONCE;
            case "count" -> repeat() != AppSettings.Repeat.ONCE && draft.getBoolean("finite");
            case "customSound" -> sound() == AppSettings.ReminderSound.CUSTOM;
            default -> true;
        };
    }

    Bundle saveState() {
        Bundle state = new Bundle();
        Bundle values = new Bundle(draft);
        for (String key : new String[]{"title", "day", "year", "offset", "count"}) {
            EditText field = fieldByKey(key);
            if (field != null && field.hasFocus()) {
                values.putString("focus", key);
                values.putInt("selection", field.getSelectionEnd());
                break;
            }
        }
        state.putBundle("values", values);
        state.putBundle("baseline", new Bundle(initial));
        if (activeChoice != null && chooser != null && chooser.isShowing()) {
            Bundle selection = new Bundle();
            selection.putString("choice", activeChoice.name());
            if (activeChoice == Choice.WEEKDAYS) selection.putInt("checkboxes", checkedWeekdays(chooser));
            if (activeChoice == Choice.TIME) selection.putBundle("clock", chooser.onSaveInstanceState());
            else selection.putInt("scroll", chooser.getListView().getFirstVisiblePosition());
            state.putBundle("activeChoice", selection);
        }
        return state;
    }

    private EditText fieldByKey(String key) {
        return switch (key) {
            case "title" -> title;
            case "day" -> day;
            case "year" -> year;
            case "offset" -> offset == null ? null : offset.field();
            case "count" -> count == null ? null : count.field();
            default -> null;
        };
    }

    private void restoreFocus() {
        EditText field = fieldByKey(draft.getString("focus", ""));
        if (field != null) {
            field.requestFocus();
            field.setSelection(Math.min(Math.max(0, draft.getInt("selection")), field.length()));
            draft.remove("focus");
            draft.remove("selection");
        }
    }

    void restoreChooser() {
        if (restoredChooser == null) return;
        Bundle state = restoredChooser;
        restoredChooser = null;
        choose(Choice.valueOf(state.getString("choice")), state);
    }

    void closeChooser() {
        if (chooser != null) chooser.dismiss();
    }

    private void refreshChoices() {
        ui.styleSegment(hijri, !solar(), () -> switchCalendar(false));
        ui.styleSegment(gregorian, solar(), () -> switchCalendar(true));
        AppSettings.Repeat mode = repeat();
        boolean calendarChoice = mode != AppSettings.Repeat.DAILY && mode != AppSettings.Repeat.WEEKLY;
        calendarModes.setVisibility(calendarChoice ? View.VISIBLE : View.GONE);
        dateCalendar.setVisibility(calendarChoice ? View.GONE : View.VISIBLE);
        dateCalendar.setText(solar() ? tr("ميلادي") : calendarLabels()[draft.getInt("calendar")]);
        calendar.setVisibility(solar() || !calendarChoice ? View.GONE : View.VISIBLE);
        label(calendar, tr("تقويم التذكير"), calendarLabels()[draft.getInt("calendar")]);
        label(month, tr("شهر"), monthName(draft.getInt("month", 1), solar()));
        refreshDate();
        boolean relative = selectedPrayer() != null;
        ui.styleSegment(fixedTime, !relative, () -> setPrayer(null));
        ui.styleSegment(prayerTime, relative, () -> {
            if (selectedPrayer() == null) setPrayer(PrayerEngine.Prayer.FAJR);
        });
        clock.setVisibility(relative ? View.GONE : View.VISIBLE);
        label(clock, activity.getString(R.string.reminder_local_time), activity.clockTime(draft.getInt("hour"), draft.getInt("minute")));
        prayer.setVisibility(relative ? View.VISIBLE : View.GONE);
        if (relative) label(prayer, activity.getString(R.string.reminder_prayer), tr(selectedPrayer().label));
        offsetSection.setVisibility(relative ? View.VISIBLE : View.GONE);

        label(repeat, activity.getString(R.string.reminder_repeat), tr(mode.label));
        weekdays.setVisibility(canSelectWeekdays() ? View.VISIBLE : View.GONE);
        String weekdayLabel = activity.getString(R.string.reminder_weekdays);
        weekdays.setText(activity.getString(R.string.reminder_option_value, weekdayLabel, weekdaySummary()));
        weekdays.setContentDescription(weekdayLabel + ". " + weekdaySummary());
        dateHint.setVisibility(mode == AppSettings.Repeat.MONTHLY || mode == AppSettings.Repeat.YEARLY ? View.VISIBLE : View.GONE);
        countSection.setVisibility(mode == AppSettings.Repeat.ONCE ? View.GONE : View.VISIBLE);
        label(countMode, activity.getString(R.string.reminder_period), activity.getString(draft.getBoolean("finite")
                ? R.string.reminder_finite : R.string.reminder_unlimited));
        countFields.setVisibility(draft.getBoolean("finite") ? View.VISIBLE : View.GONE);
        label(sound, activity.getString(R.string.reminder_sound),
                ReminderSoundPicker.label(activity, sound(), draft.getString("customSound", "")));
        applySaveVisibility();
    }

    private void refreshDate() {
        if (dateToggle == null) return;
        boolean expanded = draft.getBoolean("dateExpanded");
        dateDetails.setVisibility(expanded ? View.VISIBLE : View.GONE);
        String display = draft.getString("day", "") + " " + monthName(draft.getInt("month", 1), solar())
                + " " + draft.getString("year", "") + (solar() ? "" : L10n.english() ? " AH" : " هـ");
        label(dateToggle, activity.getString(R.string.reminder_start), display.trim());
        if (Build.VERSION.SDK_INT >= 30) {
            dateToggle.setStateDescription(activity.getString(expanded
                    ? R.string.reminder_date_expanded : R.string.reminder_date_collapsed));
        }
    }

    private static void label(TextView button, String name, String value) {
        button.setText(value);
        button.setContentDescription(name + ". " + value);
    }

    private void setPrayer(PrayerEngine.Prayer value) {
        draft.putInt("prayer", value == null ? -1 : value.ordinal());
        refreshChoices();
    }

    private void switchCalendar(boolean solar) {
        if (solar() == solar) return;
        LocalDate converted = selectedDate();
        draft.putBoolean("gregorian", solar);
        showDate(converted);
        refreshChoices();
    }

    private void showDate(LocalDate converted) {
        if (converted == null) return;
        HijriEngine.Calendar fixed = calendar();
        HijriEngine.Date lunar = solar() ? null : HijriEngine.date(converted,
                fixed == null ? settings.calendar : fixed, fixed == null ? settings.hijriAdjustment : 0);
        refreshPaused = true;
        day.setText(digits(lunar == null ? converted.getDayOfMonth() : lunar.day));
        draft.putInt("month", lunar == null ? converted.getMonthValue() : lunar.month);
        year.setText(digits(lunar == null ? converted.getYear() : lunar.year));
        refreshPaused = false;
    }

    private boolean solar() { return draft.getBoolean("gregorian"); }

    private AppSettings.Repeat repeat() { return AppSettings.Repeat.values()[draft.getInt("repeat")]; }

    private boolean canSelectWeekdays() {
        return repeat() == AppSettings.Repeat.DAILY || repeat() == AppSettings.Repeat.WEEKLY;
    }

    private PrayerEngine.Prayer selectedPrayer() {
        int index = draft.getInt("prayer", -1);
        return index < 0 ? null : PrayerEngine.Prayer.values()[index];
    }

    private AppSettings.ReminderSound sound() {
        return AppSettings.ReminderSound.valueOf(draft.getString("sound", AppSettings.ReminderSound.DEFAULT.name()));
    }

    private HijriEngine.Calendar calendar() {
        int selected = draft.getInt("calendar");
        return solar() || selected == 0 ? null : HijriEngine.Calendar.values()[selected - 1];
    }

    private LocalDate selectedDate() {
        Integer chosenYear = number(draft.getString("year", ""));
        Integer chosenDay = number(draft.getString("day", ""));
        if (chosenYear == null || chosenDay == null) return null;
        int chosenMonth = draft.getInt("month", 1);
        if (!solar()) {
            HijriEngine.Calendar fixed = calendar();
            return HijriEngine.gregorian(chosenYear, chosenMonth, chosenDay,
                    fixed == null ? settings.calendar : fixed, fixed == null ? settings.hijriAdjustment : 0);
        }
        try {
            return LocalDate.of(chosenYear, chosenMonth, chosenDay);
        } catch (DateTimeException invalidDate) {
            return null;
        }
    }

    private String[] calendarLabels() {
        HijriEngine.Calendar[] calendars = HijriEngine.Calendar.values();
        String[] labels = new String[calendars.length + 1];
        labels[0] = tr("تقويم التطبيق  •  ") + L10n.calendar(settings.calendar);
        for (int index = 0; index < calendars.length; index++) labels[index + 1] = L10n.calendar(calendars[index]);
        return labels;
    }

    private String weekdaySummary() {
        int mask = draft.getInt("weekdays");
        if (mask == 0) {
            return activity.getString(repeat() == AppSettings.Repeat.DAILY
                    ? R.string.reminder_all_weekdays : R.string.reminder_same_weekday);
        }
        List<String> days = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            if ((mask & (1 << (day.getValue() - 1))) != 0) days.add(day.getDisplayName(TextStyle.SHORT, L10n.locale()));
        }
        return String.join(L10n.english() ? ", " : "، ", days);
    }

    private void choose(Choice choice, Bundle restored) {
        activeChoice = choice;
        chooser = switch (choice) {
            case TIME -> new TimePickerDialog(activity, (picker, hour, minute) -> {
                draft.putInt("hour", hour);
                draft.putInt("minute", minute);
                refreshChoices();
            }, draft.getInt("hour"), draft.getInt("minute"), settings.use24Hour);
            case CALENDAR -> singleChoice(tr("تقويم التذكير"), calendarLabels(), draft.getInt("calendar"), index -> {
                LocalDate date = selectedDate();
                draft.putInt("calendar", index);
                showDate(date);
            });
            case MONTH -> {
                String[] months = new String[12];
                for (int index = 0; index < months.length; index++) months[index] = monthName(index + 1, solar());
                yield singleChoice(tr("شهر"), months, draft.getInt("month", 1) - 1,
                        index -> draft.putInt("month", index + 1));
            }
            case PRAYER -> {
                PrayerEngine.Prayer[] prayers = PrayerEngine.Prayer.values();
                String[] labels = new String[prayers.length];
                for (int index = 0; index < labels.length; index++) labels[index] = tr(prayers[index].label);
                yield singleChoice(activity.getString(R.string.reminder_prayer), labels, draft.getInt("prayer"),
                        index -> draft.putInt("prayer", index));
            }
            case REPEAT -> {
                var repeats = AppSettings.Repeat.values();
                String[] labels = new String[repeats.length];
                for (int index = 0; index < labels.length; index++) labels[index] = tr(repeats[index].label);
                yield singleChoice(activity.getString(R.string.reminder_repeat), labels, repeat().ordinal(), index -> {
                    draft.putInt("repeat", index);
                    AppSettings.Repeat selected = repeats[index];
                    draft.putBoolean("dateExpanded",
                            selected == AppSettings.Repeat.MONTHLY || selected == AppSettings.Repeat.YEARLY);
                });
            }
            case WEEKDAYS -> chooseWeekdays(restored);
            case COUNT_MODE -> singleChoice(activity.getString(R.string.reminder_period), new String[]{
                activity.getString(R.string.reminder_unlimited), activity.getString(R.string.reminder_finite)
            }, draft.getBoolean("finite") ? 1 : 0, index -> draft.putBoolean("finite", index == 1));
            case SOUND -> chooseSound();
        };
        chooser.setOnDismissListener(dialog -> {
            chooser = null;
            activeChoice = null;
        });
        ui.showDialog(chooser);
        if (restored == null) return;
        if (choice == Choice.TIME) {
            Bundle time = restored.getBundle("clock");
            if (time != null) chooser.onRestoreInstanceState(time);
        } else {
            chooser.getListView().setSelection(restored.getInt("scroll"));
        }
    }

    private AlertDialog singleChoice(String heading, String[] labels, int selected, IntConsumer next) {
        return new AlertDialog.Builder(activity).setTitle(heading).setSingleChoiceItems(labels, selected, (dialog, index) -> {
            next.accept(index);
            refreshChoices();
            dialog.dismiss();
        }).setNegativeButton(android.R.string.cancel, null).create();
    }

    private AlertDialog chooseWeekdays(Bundle restored) {
        int choosingWeekdays = restored == null ? draft.getInt("weekdays") : restored.getInt("checkboxes");
        DayOfWeek[] days = DayOfWeek.values();
        String[] labels = new String[days.length];
        boolean[] selected = new boolean[days.length];
        for (int index = 0; index < days.length; index++) {
            labels[index] = days[index].getDisplayName(TextStyle.FULL, L10n.locale());
            selected[index] = (choosingWeekdays & (1 << index)) != 0;
        }
        return new AlertDialog.Builder(activity).setTitle(R.string.reminder_weekdays)
                .setMultiChoiceItems(labels, selected, null)
                .setPositiveButton(R.string.settings_apply_value, (dialog, which) -> {
                    draft.putInt("weekdays", checkedWeekdays((AlertDialog) dialog));
                    refreshChoices();
                }).setNegativeButton(android.R.string.cancel, null).create();
    }

    private static int checkedWeekdays(AlertDialog dialog) {
        var list = dialog.getListView();
        int mask = 0;
        for (int index = 0; index < DayOfWeek.values().length; index++) {
            if (list.isItemChecked(index)) mask |= 1 << index;
        }
        return mask;
    }

    private AlertDialog chooseSound() {
        var sounds = AppSettings.ReminderSound.values();
        String[] labels = new String[sounds.length];
        for (int index = 0; index < sounds.length; index++) {
            labels[index] = sounds[index] == AppSettings.ReminderSound.CUSTOM
                    ? activity.getString(R.string.preset_sound_device)
                    : ReminderSoundPicker.label(activity, sounds[index], "");
        }
        return singleChoice(activity.getString(R.string.reminder_sound), labels, sound().ordinal(), index -> {
            AppSettings.ReminderSound selected = sounds[index];
            if (selected == AppSettings.ReminderSound.CUSTOM) {
                try {
                    activity.startActivityForResult(ReminderSoundPicker.deviceIntent(activity, sound(),
                            draft.getString("customSound", "")), SchedulePages.PICK_REMINDER_SOUND);
                } catch (ActivityNotFoundException | SecurityException unavailable) {
                    activity.toast(activity.getString(R.string.preset_sound_unavailable));
                }
            } else {
                applySound(selected, "");
            }
        });
    }

    void onSoundResult(int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null) return;
        PresetReminders.Sound result = ReminderSoundPicker.parseResult(data);
        if (result == null) {
            activity.toast(activity.getString(R.string.preset_sound_unavailable));
            return;
        }
        applySound(result.type(), result.custom());
        if (sound != null) refreshChoices();
    }

    private void applySound(AppSettings.ReminderSound value, String custom) {
        draft.putString("sound", value.name());
        draft.putString("customSound", custom);
    }

    private void save() {
        String name = draft.getString("title", "").trim();
        if (name.isEmpty()) {
            invalid(title, tr("أدخل عنوان التذكير"));
            return;
        }
        Integer chosenYear = number(draft.getString("year", ""));
        if (chosenYear == null || chosenYear < (solar() ? 1900 : 1300) || chosenYear > (solar() ? 2200 : 1600)) {
            invalidDate(year, tr(solar() ? "اختر سنة بين ١٩٠٠ و٢٢٠٠" : "اختر سنة بين ١٣٠٠ و١٦٠٠"));
            return;
        }
        LocalDate date = selectedDate();
        if (date == null) {
            invalidDate(day, tr("هذا اليوم غير موجود في الشهر المختار"));
            return;
        }
        PrayerEngine.Prayer relative = selectedPrayer();
        Integer minutes = relative == null ? Integer.valueOf(0) : offset.value();
        if (minutes == null) {
            invalid(offset.field(), activity.getString(R.string.reminder_offset_invalid));
            return;
        }
        AppSettings.Repeat cadence = repeat();
        boolean enabled = !draft.getBoolean("disabled");
        Integer total = cadence == AppSettings.Repeat.ONCE ? Integer.valueOf(1)
                : draft.getBoolean("finite") ? count.value() : Integer.valueOf(0);
        if (total == null) {
            invalid(count.field(), activity.getString(R.string.reminder_count_invalid));
            return;
        }

        int hour = draft.getInt("hour");
        int minute = draft.getInt("minute");
        if (cadence == AppSettings.Repeat.ONCE && enabled) {
            ZonedDateTime when = date.atTime(hour, minute).atZone(settings.zone());
            if (relative != null) {
                ZonedDateTime prayerAt = settings.prayerTimes(date).get(relative);
                if (prayerAt != null) when = prayerAt.plusMinutes(minutes);
            }
            if (!when.toInstant().isAfter(Instant.now())) {
                invalidDate(day, tr("اختر تاريخًا ووقتًا في المستقبل"));
                return;
            }
        }
        String id = draft.getString("id");
        complete.accept(new AppSettings.Reminder(id == null ? UUID.randomUUID().toString() : id, name, chosenYear,
                draft.getInt("month"), dateDay(), hour, minute, cadence, calendar(), solar(), enabled,
                canSelectWeekdays() ? draft.getInt("weekdays") : 0, relative, minutes, total, sound(),
                draft.getString("customSound", "")));
    }

    private int dateDay() {
        return Objects.requireNonNull(number(draft.getString("day", "")));
    }

    private void invalidDate(EditText field, String message) {
        draft.putBoolean("dateExpanded", true);
        refreshDate();
        invalid(field, message);
    }

    private static void invalid(EditText field, String message) {
        field.setError(message);
        field.requestFocus();
    }

    private static Integer number(String text) {
        try {
            return Integer.parseInt(DisplayFormat.asciiNumber(text));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static String monthName(int month, boolean solar) {
        return solar ? Month.of(month).getDisplayName(TextStyle.FULL, L10n.locale()) : tr(HijriEngine.monthLabel(month));
    }

    static String timeSummary(MainActivity activity, PrayerEngine.Prayer prayer, int offset, int hour, int minute) {
        if (prayer == null) return activity.clockTime(hour, minute);
        String name = tr(prayer.label);
        if (offset == 0) return activity.getString(R.string.reminder_at_prayer, name);
        return activity.getString(offset < 0 ? R.string.reminder_before_prayer : R.string.reminder_after_prayer,
                digits(Math.abs(offset)), name);
    }
}
