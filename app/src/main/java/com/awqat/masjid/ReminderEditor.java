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
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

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
    private static final String UNLIMITED = "unlimited";
    private enum Choice { CALENDAR, DAY, MONTH, REPEAT, TIME, PRAYER, WEEKDAYS, SOUND, COLOR }
    private static final String[] VALUES = {"title", "day", "month", "gregorian", "calendar",
            "hour", "minute", "repeat", "prayer", "offset", "weekdays", "count", "sound", "customSound"};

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
    private Bundle restoredOffsetEditor;
    private EditText title;
    private PrayerOffsetControl offset;
    private EditText count;
    private TextView unlimitedCount;
    private TextView fewer;
    private TextView more;
    private TextView hijri;
    private TextView gregorian;
    private TextView calendar;
    private TextView day;
    private TextView month;
    private TextView fixedTime;
    private TextView prayerTime;
    private TextView clock;
    private TextView prayer;
    private TextView repeat;
    private TextView weekdays;
    private View calendarPattern;
    private TextView sound;
    private TextView color;
    private TextView selectedDate;
    private TextView save;
    private View countSection;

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
        restoredOffsetEditor = state.getBundle("offsetEditor");
    }

    private static Bundle emptyDraft(MainActivity activity, AppSettings.Reminder reminder, LocalDate start,
                                     boolean gregorian) {
        Bundle draft = new Bundle();
        draft.putBoolean("gregorian", gregorian);
        draft.putInt("offset", reminder == null ? 0 : reminder.prayerOffset);
        draft.putString("count", reminder == null ? digits(1)
                : reminder.repeatCount == 0 ? UNLIMITED : digits(reminder.repeatCount));
        draft.putString("sound", reminder == null ? AppSettings.ReminderSound.DEFAULT.name() : reminder.sound.name());
        draft.putString("customSound", reminder == null ? "" : reminder.customSound);
        draft.putString("alert", (reminder == null ? AlertOptions.LEGACY : reminder.alertOptions).encode());
        draft.putInt("color", reminder == null ? ReminderColors.DEFAULT_ACCENT : reminder.color);
        if (reminder == null) {
            ZonedDateTime now = ZonedDateTime.now(activity.settings.zone());
            ZonedDateTime proposed = start == null || start.equals(now.toLocalDate())
                    ? now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                    : start.atTime(8, 0).atZone(activity.settings.zone());
            LocalDate reference = start == null ? now.toLocalDate() : start;
            if (start != null) draft.putLong("calendarDay", start.toEpochDay());
            draft.putLong("referenceDay", reference.toEpochDay());
            HijriEngine.Date lunar = gregorian ? null : HijriEngine.date(reference,
                    activity.settings.calendar, activity.settings.hijriAdjustment);
            draft.putString("title", "");
            draft.putInt("day", lunar == null ? reference.getDayOfMonth() : lunar.day);
            draft.putInt("month", lunar == null ? reference.getMonthValue() : lunar.month);
            draft.putInt("year", lunar == null ? reference.getYear() : lunar.year);
            draft.putInt("hour", proposed.getHour());
            draft.putInt("minute", proposed.getMinute());
            draft.putInt("repeat", (start == null ? AppSettings.Repeat.ONCE : AppSettings.Repeat.MONTHLY).ordinal());
            draft.putInt("prayer", -1);
        } else {
            LocalDate existing = reminder.start(activity.settings);
            draft.putLong("referenceDay", (existing == null ? activity.today() : existing).toEpochDay());
            draft.putString("id", reminder.id);
            draft.putString("title", reminder.title);
            draft.putInt("day", reminder.day);
            draft.putInt("month", reminder.month);
            draft.putInt("year", reminder.year);
            draft.putInt("hour", reminder.hour);
            draft.putInt("minute", reminder.minute);
            draft.putInt("calendar", reminder.fixedCalendar == null ? 0 : reminder.fixedCalendar.ordinal() + 1);
            draft.putInt("repeat", reminder.repeat.ordinal());
            draft.putInt("prayer", reminder.prayer == null ? -1 : reminder.prayer.ordinal());
            draft.putInt("weekdays", reminder.weekdays);
            draft.putBoolean("disabled", !reminder.enabled);
        }
        return draft;
    }

    String editingId() { return draft.getString("id"); }

    void render(LinearLayout page) {
        TextView retreat = ui.quietButton(activity.getString(R.string.reminder_editor_back), back);
        LinearLayout.LayoutParams retreatSize = new LinearLayout.LayoutParams(WRAP, WRAP);
        retreatSize.gravity = Gravity.START;
        page.addView(retreat, retreatSize);
        ui.gap(page, 8);
        ui.title(page, tr(draft.getString("id") == null ? "إضافة تذكير" : "تعديل التذكير"));
        if (draft.containsKey("calendarDay")) {
            selectedDate = ui.text("", 13, SUB, false);
            page.addView(selectedDate);
        }
        ui.gap(page, 9);
        title = titleInput();
        TextView titleLabel = ui.text(tr("عنوان التذكير"), 14, INK, true);
        titleLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.addView(titleLabel);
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
        offset = new PrayerOffsetControl(activity, -AppSettings.Reminder.MAX_PRAYER_OFFSET,
                AppSettings.Reminder.MAX_PRAYER_OFFSET, draft.getInt("offset"), value -> {
            draft.putInt("offset", value);
            applySaveVisibility();
        });
        timing.addView(offset);

        LinearLayout cadence = section(page, R.string.reminder_repeat);
        repeat = selector(cadence, Choice.REPEAT);
        weekdays = selector(cadence, Choice.WEEKDAYS);

        LinearLayout pattern = ui.column();
        ui.gap(pattern, 7);
        calendarPattern = pattern;
        cadence.addView(pattern);
        LinearLayout calendars = ui.row();
        ui.segments(calendars);
        hijri = segment(calendars, tr("هجري"), !solar(), () -> switchCalendar(false));
        gregorian = segment(calendars, tr("ميلادي"), solar(), () -> switchCalendar(true));
        pattern.addView(calendars);
        calendar = selector(pattern, Choice.CALENDAR);
        month = selector(pattern, Choice.MONTH);
        day = selector(pattern, Choice.DAY);

        LinearLayout repeatLimit = ui.column();
        cadence.addView(repeatLimit);
        addCountControls(repeatLimit);
        countSection = repeatLimit;

        ui.gap(page, 10);
        sound = selector(page, Choice.SOUND);
        color = selector(page, Choice.COLOR);
        ui.gap(page, 9);
        LinearLayout playback = ui.card(page);
        new AlertOptionControls(activity, playback, AlertOptions.decode(draft.getString("alert")), true, options -> {
            draft.putString("alert", options.encode());
            applySaveVisibility();
        });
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
        TextView button = ui.button("", false, () -> choose(choice, null));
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

    private EditText titleInput() {
        String label = tr("عنوان التذكير");
        EditText field = new EditText(activity);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setTextDirection(L10n.direction());
        field.setHint(label);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        field.setTextSize(Ui.readableSize(16));
        field.setTextColor(INK);
        field.setHintTextColor(SUB);
        field.setContentDescription(label);
        field.setText(draft.getString("title", ""));
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        ui.field(field);
        watch(field, "title");
        return field;
    }

    private void addCountControls(LinearLayout parent) {
        ui.gap(parent, 9);
        String label = activity.getString(R.string.reminder_period);
        LinearLayout row = ui.row();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        fewer = countStep(-1, R.string.number_control_decrease);
        more = countStep(1, R.string.number_control_increase);
        count = new EditText(activity);
        count.setSingleLine();
        count.setHorizontallyScrolling(false);
        count.setGravity(Gravity.CENTER);
        count.setTextDirection(View.TEXT_DIRECTION_LTR);
        count.setSelectAllOnFocus(true);
        count.setTextColor(INK);
        Ui.numericInput(count, 19);
        count.setKeyListener(DigitsKeyListener.getInstance(numericKeyCharacters()));
        count.setRawInputType(InputType.TYPE_CLASS_NUMBER);
        NumericBounds.attach(count, 1, AppSettings.Reminder.MAX_REPEAT_COUNT, false);
        count.setContentDescription(label);
        ui.field(count);
        String current = draft.getString("count", "");
        count.setText(UNLIMITED.equals(current) ? "" : current);
        watch(count, "count");
        unlimitedCount = ui.button(activity.getString(R.string.reminder_unlimited), false, () -> {
            stepCount(-1);
            count.requestFocus();
        });
        FrameLayout value = new FrameLayout(activity);
        value.addView(count, new FrameLayout.LayoutParams(MATCH, WRAP));
        value.addView(unlimitedCount, new FrameLayout.LayoutParams(MATCH, WRAP));
        row.addView(fewer, ui.stepSize());
        row.addView(value, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.addView(more, ui.stepSize());
        var screen = activity.getResources().getConfiguration();
        boolean narrow = screen.screenWidthDp > 0 && screen.screenWidthDp / screen.fontScale < 350;
        LinearLayout region = narrow ? ui.column() : ui.row();
        region.addView(ui.text(label, 14, INK, true),
                narrow ? new LinearLayout.LayoutParams(MATCH, WRAP) : new LinearLayout.LayoutParams(0, WRAP, 1));
        region.addView(row, narrow ? new LinearLayout.LayoutParams(MATCH, WRAP)
                : new LinearLayout.LayoutParams(0, WRAP, 2.4f));
        parent.addView(region);
        refreshCount();
    }

    private TextView countStep(int delta, int description) {
        return ui.stepButton(delta < 0 ? "−" : "+", description, () -> stepCount(delta), null,
                () -> !UNLIMITED.equals(draft.getString("count")));
    }

    private void stepCount(int delta) {
        String text = draft.getString("count", "");
        boolean unlimited = UNLIMITED.equals(text);
        Integer current = number(text);
        int maximum = AppSettings.Reminder.MAX_REPEAT_COUNT;
        if (unlimited && delta > 0) return;
        if (unlimited) {
            showCount(maximum);
            return;
        }
        if (current == null || current < 1 || current > maximum) {
            showCount(1);
            return;
        }
        boolean beyondMaximum = current == maximum && delta > 0;
        boolean belowMinimum = current == 1 && delta < 0;
        if (beyondMaximum || belowMinimum) {
            count.clearFocus();
            draft.putString("count", UNLIMITED);
            refreshCount();
            applySaveVisibility();
        } else {
            showCount(current + delta);
        }
    }

    private void showCount(int value) {
        count.setText(digits(value));
        count.setSelection(count.length());
    }

    private void refreshCount() {
        boolean unlimited = UNLIMITED.equals(draft.getString("count"));
        Integer current = number(draft.getString("count", ""));
        count.setVisibility(unlimited ? View.GONE : View.VISIBLE);
        unlimitedCount.setVisibility(unlimited ? View.VISIBLE : View.GONE);
        fewer.setEnabled(unlimited || current != null && current >= 1);
        more.setEnabled(!unlimited);
    }

    private void watch(EditText field, String key) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                draft.putString(key, text.toString());
                if (field.getError() != null) field.setError(null);
                if (key.equals("count")) refreshCount();
                applySaveVisibility();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private void applySaveVisibility() {
        if (save != null) save.setVisibility(dirty() ? View.VISIBLE : View.GONE);
    }

    boolean dirty() {
        if (color(draft) != color(initial)) return true;
        if (!AlertOptions.decode(draft.getString("alert")).equals(AlertOptions.decode(initial.getString("alert")))) return true;
        for (String key : VALUES) {
            if (activeValue(key) && !Objects.equals(draft.get(key), initial.get(key))) return true;
        }
        return false;
    }

    private boolean activeValue(String key) {
        return switch (key) {
            case "offset" -> selectedPrayer() != null;
            case "hour", "minute" -> selectedPrayer() == null;
            case "gregorian", "day" -> calendarRepeat();
            case "calendar" -> calendarRepeat() && !solar();
            case "month" -> repeat() == AppSettings.Repeat.YEARLY;
            case "weekdays" -> canSelectWeekdays();
            case "count" -> repeat() != AppSettings.Repeat.ONCE;
            case "customSound" -> sound() == AppSettings.ReminderSound.CUSTOM;
            default -> true;
        };
    }

    Bundle saveState() {
        Bundle state = new Bundle();
        Bundle values = new Bundle(draft);
        for (String key : new String[]{"title", "count"}) {
            EditText field = fieldByKey(key);
            if (field != null && field.hasFocus()) {
                values.putString("focus", key);
                values.putInt("selection", field.getSelectionEnd());
                break;
            }
        }
        state.putBundle("values", values);
        state.putBundle("baseline", new Bundle(initial));
        if (offset != null) {
            Bundle pending = offset.editorState();
            if (pending != null) state.putBundle("offsetEditor", pending);
        }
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
            case "count" -> count;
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
        if (restoredOffsetEditor != null && offset != null) {
            offset.restoreEditor(restoredOffsetEditor);
            restoredOffsetEditor = null;
        }
        if (restoredChooser == null) return;
        Bundle state = restoredChooser;
        restoredChooser = null;
        choose(Choice.valueOf(state.getString("choice")), state);
    }

    void closeChooser() {
        if (chooser != null) chooser.dismiss();
        if (offset != null) offset.dismissEditor();
    }

    private void refreshChoices() {
        if (selectedDate != null) {
            LocalDate selected = LocalDate.ofEpochDay(draft.getLong("calendarDay"));
            HijriEngine.Calendar chosen = calendar();
            selectedDate.setText(solar() ? gregorianLabel(selected, settings) : hijriLabel(HijriEngine.date(selected,
                    chosen == null ? settings.calendar : chosen, chosen == null ? settings.hijriAdjustment : 0)));
        }
        ui.styleSegment(hijri, !solar(), () -> switchCalendar(false));
        ui.styleSegment(gregorian, solar(), () -> switchCalendar(true));
        AppSettings.Repeat mode = repeat();
        calendarPattern.setVisibility(calendarRepeat() ? View.VISIBLE : View.GONE);
        calendar.setVisibility(solar() ? View.GONE : View.VISIBLE);
        month.setVisibility(mode == AppSettings.Repeat.YEARLY ? View.VISIBLE : View.GONE);
        label(calendar, tr("تقويم التذكير"), calendarLabels()[draft.getInt("calendar")]);
        namedValue(month, activity.getString(R.string.reminder_month), monthName(draft.getInt("month", 1), solar()));
        namedValue(day, activity.getString(R.string.reminder_month_day), digits(selectedMonthDay()));
        boolean relative = selectedPrayer() != null;
        ui.styleSegment(fixedTime, !relative, () -> setPrayer(null));
        ui.styleSegment(prayerTime, relative, () -> {
            if (selectedPrayer() == null) setPrayer(PrayerEngine.Prayer.FAJR);
        });
        clock.setVisibility(relative ? View.GONE : View.VISIBLE);
        label(clock, activity.getString(R.string.reminder_local_time), activity.clockTime(draft.getInt("hour"), draft.getInt("minute")));
        prayer.setVisibility(relative ? View.VISIBLE : View.GONE);
        if (relative) label(prayer, activity.getString(R.string.reminder_prayer), tr(selectedPrayer().label));
        offset.setVisibility(relative ? View.VISIBLE : View.GONE);

        label(repeat, activity.getString(R.string.reminder_repeat), tr(mode.label));
        weekdays.setVisibility(canSelectWeekdays() ? View.VISIBLE : View.GONE);
        String weekdayLabel = activity.getString(R.string.reminder_weekdays);
        namedValue(weekdays, weekdayLabel, weekdaySummary());
        countSection.setVisibility(mode == AppSettings.Repeat.ONCE ? View.GONE : View.VISIBLE);
        namedValue(sound, activity.getString(R.string.reminder_sound),
                ReminderSoundPicker.label(activity, sound(), draft.getString("customSound", "")));
        int currentColor = color(draft);
        int swatchIndex = ReminderColors.indexOf(currentColor);
        String colorLabel = swatchIndex < 0 ? String.format(java.util.Locale.ROOT, "#%06X", currentColor & 0xffffff)
                : activity.getString(ReminderColors.NAMES[swatchIndex]);
        namedValue(color, activity.getString(R.string.reminder_color), colorLabel);
        color.setCompoundDrawablesRelative(swatch(currentColor), null, null, null);
        color.setCompoundDrawablePadding(ui.dp(8));
        applySaveVisibility();
    }

    private static int color(Bundle value) { return value.getInt("color", ReminderColors.DEFAULT_ACCENT); }

    private android.graphics.drawable.Drawable swatch(int value) {
        var circle = ui.shape(value, 8);
        circle.setStroke(ui.dp(1), SUB);
        circle.setBounds(0, 0, ui.dp(16), ui.dp(16));
        return circle;
    }

    private static void label(TextView button, String name, String value) {
        button.setText(value);
        button.setContentDescription(name + ". " + value);
    }

    private void namedValue(TextView button, String name, String value) {
        button.setText(activity.getString(R.string.reminder_option_value, name, value));
        button.setContentDescription(name + ". " + value);
    }

    private void setPrayer(PrayerEngine.Prayer value) {
        draft.putInt("prayer", value == null ? -1 : value.ordinal());
        refreshChoices();
    }

    private void switchCalendar(boolean solar) {
        if (solar() == solar) return;
        draft.putBoolean("gregorian", solar);
        refreshCalendarDefaults();
        refreshChoices();
    }

    private void refreshCalendarDefaults() {
        LocalDate reference = LocalDate.ofEpochDay(draft.getLong("referenceDay", activity.today().toEpochDay()));
        HijriEngine.Calendar chosen = calendar();
        HijriEngine.Date lunar = solar() ? null : HijriEngine.date(reference,
                chosen == null ? settings.calendar : chosen, chosen == null ? settings.hijriAdjustment : 0);
        boolean originalPattern = draft.containsKey("id") && solar() == initial.getBoolean("gregorian")
                && (solar() || !changed("calendar"));
        if (!draft.getBoolean("dayChosen")) {
            draft.putInt("day", originalPattern ? initial.getInt("day") : lunar == null ? reference.getDayOfMonth() : lunar.day);
        }
        if (!draft.getBoolean("monthChosen")) {
            draft.putInt("month", originalPattern ? initial.getInt("month") : lunar == null ? reference.getMonthValue() : lunar.month);
        }
    }

    private boolean calendarRepeat() {
        return repeat() == AppSettings.Repeat.MONTHLY || repeat() == AppSettings.Repeat.YEARLY;
    }

    private int selectedMonthDay() {
        return Math.min(draft.getInt("day", 1), monthDayLimit());
    }

    private int monthDayLimit() {
        if (!solar()) return 30;
        return repeat() == AppSettings.Repeat.YEARLY ? Month.of(draft.getInt("month", 1)).maxLength() : 31;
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
            if (repeat() == AppSettings.Repeat.DAILY) return activity.getString(R.string.reminder_all_weekdays);
            return referenceWeekday().getDisplayName(TextStyle.FULL, L10n.locale());
        }
        List<String> days = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            if ((mask & (1 << (day.getValue() - 1))) != 0) days.add(day.getDisplayName(TextStyle.SHORT, L10n.locale()));
        }
        return String.join(L10n.english() ? ", " : "، ", days);
    }

    private DayOfWeek referenceWeekday() {
        long date = draft.getLong("referenceDay", activity.today().toEpochDay());
        return LocalDate.ofEpochDay(date).getDayOfWeek();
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
                draft.putInt("calendar", index);
                refreshCalendarDefaults();
            });
            case DAY -> {
                String[] numbers = new String[monthDayLimit()];
                for (int index = 0; index < numbers.length; index++) numbers[index] = digits(index + 1);
                yield singleChoice(activity.getString(R.string.reminder_month_day), numbers, selectedMonthDay() - 1,
                        index -> {
                            draft.putInt("day", index + 1);
                            draft.putBoolean("dayChosen", true);
                        });
            }
            case MONTH -> {
                String[] months = new String[12];
                for (int index = 0; index < months.length; index++) months[index] = monthName(index + 1, solar());
                yield singleChoice(activity.getString(R.string.reminder_month), months, draft.getInt("month", 1) - 1,
                        index -> {
                            draft.putInt("month", index + 1);
                            draft.putBoolean("monthChosen", true);
                        });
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
                yield singleChoice(activity.getString(R.string.reminder_repeat), labels, repeat().ordinal(),
                        index -> draft.putInt("repeat", index));
            }
            case WEEKDAYS -> chooseWeekdays(restored);
            case SOUND -> chooseSound();
            case COLOR -> chooseColor();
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
        return dialog(heading).setSingleChoiceItems(labels, selected, (dialog, index) -> {
            next.accept(index);
            refreshChoices();
            dialog.dismiss();
        }).setNegativeButton(android.R.string.cancel, null).create();
    }

    private AlertDialog chooseWeekdays(Bundle restored) {
        int choosingWeekdays = restored == null ? draft.getInt("weekdays") : restored.getInt("checkboxes");
        if (restored == null && choosingWeekdays == 0 && repeat() == AppSettings.Repeat.WEEKLY) {
            choosingWeekdays = 1 << (referenceWeekday().getValue() - 1);
        }
        DayOfWeek[] days = DayOfWeek.values();
        String[] labels = new String[days.length];
        boolean[] selected = new boolean[days.length];
        for (int index = 0; index < days.length; index++) {
            labels[index] = days[index].getDisplayName(TextStyle.FULL, L10n.locale());
            selected[index] = (choosingWeekdays & (1 << index)) != 0;
        }
        return dialog(activity.getString(R.string.reminder_weekdays))
                .setMultiChoiceItems(labels, selected, null)
                .setPositiveButton(R.string.settings_apply_value, (dialog, which) -> {
                    draft.putInt("weekdays", checkedWeekdays((AlertDialog) dialog));
                    refreshChoices();
                }).setNegativeButton(android.R.string.cancel, null).create();
    }

    private AlertDialog.Builder dialog(String heading) {
        TextView title = ui.text(heading, 20, INK, true);
        ui.pad(title, 20, 16, 6);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return new AlertDialog.Builder(activity).setCustomTitle(title);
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

    private AlertDialog chooseColor() {
        String[] names = new String[ReminderColors.NAMES.length];
        for (int i = 0; i < names.length; i++) names[i] = activity.getString(ReminderColors.NAMES[i]);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_single_choice, names) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                CheckedTextView row = (CheckedTextView) super.getView(position, recycled, parent);
                row.setCompoundDrawablesRelative(swatch(ReminderColors.SWATCHES[position]), null, null, null);
                row.setCompoundDrawablePadding(ui.dp(10));
                return row;
            }
        };
        return new AlertDialog.Builder(activity).setTitle(R.string.reminder_color)
                .setSingleChoiceItems(adapter, ReminderColors.indexOf(color(draft)), (dialog, index) -> {
                    draft.putInt("color", ReminderColors.SWATCHES[index]);
                    dialog.dismiss();
                    refreshChoices();
                }).setNegativeButton(android.R.string.cancel, null).create();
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
        PrayerEngine.Prayer relative = selectedPrayer();
        AppSettings.Repeat cadence = repeat();
        boolean enabled = !draft.getBoolean("disabled");
        String countText = draft.getString("count", "");
        Integer total = cadence == AppSettings.Repeat.ONCE ? Integer.valueOf(1)
                : UNLIMITED.equals(countText) ? Integer.valueOf(0) : number(countText);
        if (total == null || total == 0 && !UNLIMITED.equals(countText)) {
            invalid(count, activity.getString(R.string.reminder_count_invalid));
            return;
        }

        String id = draft.getString("id");
        boolean newStart = id == null || recurrenceChanged();
        int week = draft.getInt("weekdays");
        if (newStart && cadence == AppSettings.Repeat.WEEKLY && week == 0) {
            week = 1 << (referenceWeekday().getValue() - 1);
        }
        AppSettings.Reminder entry = new AppSettings.Reminder(id == null ? UUID.randomUUID().toString() : id,
                name, draft.getInt("year"), draft.getInt("month"), calendarRepeat() ? selectedMonthDay() : draft.getInt("day"),
                draft.getInt("hour"), draft.getInt("minute"), cadence, calendar(), solar(), enabled, week,
                relative, draft.getInt("offset"), total, sound(), draft.getString("customSound", ""),
                AlertOptions.decode(draft.getString("alert")), color(draft));
        Instant now = Instant.now();
        if (newStart) {
            LocalDate pickedDate = draft.containsKey("calendarDay")
                    ? LocalDate.ofEpochDay(draft.getLong("calendarDay")) : null;
            entry = ReminderSchedule.withNextStart(settings, entry, pickedDate, now);
        } else if (cadence == AppSettings.Repeat.ONCE && enabled && changedTiming()
                && ReminderSchedule.next(settings, entry, now) == null) {
            entry = ReminderSchedule.withNextStart(settings, entry, null, now);
        }
        if (entry == null) {
            activity.toast(activity.getString(R.string.reminder_no_next_time));
            return;
        }
        complete.accept(entry);
    }

    private boolean recurrenceChanged() {
        return changed("repeat") || canSelectWeekdays() && changed("weekdays")
                || calendarRepeat() && (changed("gregorian") || !solar() && changed("calendar") || changed("day")
                    || repeat() == AppSettings.Repeat.YEARLY && changed("month"));
    }

    private boolean changedTiming() {
        return changed("prayer") || (selectedPrayer() == null ? changed("hour") || changed("minute") : changed("offset"));
    }

    private boolean changed(String key) {
        return !Objects.equals(draft.get(key), initial.get(key));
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
                PrayerOffsetControl.duration(activity, offset), name);
    }
}
