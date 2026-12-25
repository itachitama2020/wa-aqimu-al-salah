package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import static com.awqat.masjid.DisplayFormat.digits;
import static com.awqat.masjid.DisplayFormat.gregorianLabel;
import static com.awqat.masjid.DisplayFormat.asciiNumber;
import static com.awqat.masjid.MainActivity.*;
import static com.awqat.masjid.Ui.*;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import com.awqat.masjid.AppSettings.PrayerOption;
import com.awqat.masjid.PrayerEngine.Prayer;

final class SettingsPages {
    static final int PRAYER_DETAILS_INSET = 12;
    private static final int CONTROL_GAP_DP = 6;
    private static final String CLOCK_OFFSET_DRAFTS = "settingsClockOffsetDrafts";
    private static final String LEAD_SIGN_DRAFTS = "settingsLeadSignDrafts";
    private final MainActivity activity;
    private final Ui ui;
    private final AppSettings settings;
    private final ReleaseActions releaseActions;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final PrayerLocation location;
    private boolean locationPermissionPending;
    private View quietHeading;
    private final List<Runnable> refreshAlertPermissions = new ArrayList<>(2);
    private final List<AlertDialog> openDialogs = new ArrayList<>();
    private enum Section { PRAYERS, NOTIFICATIONS, LOCATION, CALENDAR, APPEARANCE, BACKUP, ABOUT }
    private Section section;
    private Bundle draftBaseline;
    private boolean draftDirty;
    private final ArrayList<String> draftVoiceGrants = new ArrayList<>();
    private Prayer prayerPage;
    private final Map<String, NumberControl> prayerNumberControls = new HashMap<>();
    private final Map<String, String[]> restoredPrayerNumberDrafts = new HashMap<>();
    private Integer directPrayerOffset;
    private String editorKey;
    private Supplier<String[]> editorValues;
    private AlertDialog activeEditor;
    private String restoredKey;
    private String[] restoredValues;
    private Prayer pendingRecording;
    private boolean recordingPending;
    private Uri checkingRecording;

    SettingsPages(MainActivity activity) {
        this.activity = activity;
        ui = activity.ui;
        settings = activity.settings;
        releaseActions = new ReleaseActions(activity, this::show);
        location = new PrayerLocation(activity);
    }

    void saveState(Bundle state) {
        if (directPrayerOffset != null) state.putInt("directPrayerOffset", directPrayerOffset);
        if (!draftVoiceGrants.isEmpty()) state.putStringArrayList("draftVoiceGrants", new ArrayList<>(draftVoiceGrants));
        Bundle prayerNumbers = new Bundle();
        for (Map.Entry<String, NumberControl> entry : prayerNumberControls.entrySet()) {
            NumberControl control = entry.getValue();
            EditText field = control.field();
            prayerNumbers.putStringArray(entry.getKey(), new String[]{control.text(),
                    Integer.toString(control.lastValidValue()),
                    Integer.toString(field.hasFocus() ? field.getSelectionStart() : -1),
                    Integer.toString(field.hasFocus() ? field.getSelectionEnd() : -1)});
        }
        state.putBundle("settingsPrayerNumberDrafts", prayerNumbers);
        state.putBoolean(LEAD_SIGN_DRAFTS, true);
        state.putBoolean(CLOCK_OFFSET_DRAFTS, true);
        state.putBoolean("settingsLocationPermissionPending", locationPermissionPending);
        if (section != null) state.putString("settingsSection", section.name());
        Bundle changes = settingsChanges();
        if (!changes.isEmpty()) {
            Bundle original = new Bundle(draftBaseline);
            for (String key : new ArrayList<>(original.keySet())) {
                if (!changes.containsKey(key)) original.remove(key);
            }
            state.putBundle("settingsBaseline", original);
            state.putBundle("settingsDraft", changes);
        }
        if (prayerPage != null) state.putString("settingsPrayerPage", prayerPage.name());
        if (pendingRecording != null) state.putString("settingsPendingRecording", pendingRecording.name());
        state.putBoolean("settingsRecordingPending", recordingPending);
        if (checkingRecording != null) state.putString("checkingRecording", checkingRecording.toString());
        if (editorKey != null && activeEditor != null && activeEditor.isShowing()) {
            state.putString("settingsEditor", editorKey);
            state.putStringArray("settingsEditorValues", editorValues.get());
        }
    }

    void restoreState(Bundle state) {
        if (state.containsKey("directPrayerOffset")) directPrayerOffset = state.getInt("directPrayerOffset");
        Bundle prayerNumbers = state.getBundle("settingsPrayerNumberDrafts");
        if (prayerNumbers != null) for (String key : prayerNumbers.keySet()) {
            // Ignore stale field text from the old sign convention. The model and direct
            // draft still hold chronological offsets and will rebuild the displayed lead.
            if (key.endsWith(":adhanOffset") && !state.getBoolean(CLOCK_OFFSET_DRAFTS)) continue;
            if (!state.getBoolean(LEAD_SIGN_DRAFTS) && usesLeadSign(key)) continue;
            String[] values = prayerNumbers.getStringArray(key);
            if (values != null) restoredPrayerNumberDrafts.put(key, values);
        }
        locationPermissionPending = state.getBoolean("settingsLocationPermissionPending");
        String savedSection = state.getString("settingsSection");
        if (savedSection != null) section = AppSettings.readEnum(Section.class, savedSection, null);
        else if (state.getBoolean("settingsNotificationPage")) section = Section.NOTIFICATIONS;
        else if (state.getBoolean("settingsBackupPage")) section = Section.BACKUP;
        prayerPage = readPrayer(state.getString("settingsPrayerPage", "all"));
        if (section == null && prayerPage != null) section = Section.PRAYERS;
        if (section != null) beginDraft();
        Bundle draft = state.getBundle("settingsDraft");
        Bundle baseline = state.getBundle("settingsBaseline");
        if (draft != null && baseline != null && draftBaseline != null) {
            Bundle restored = settings.snapshot();
            restored.putAll(draft);
            settings.restoreSnapshot(restored);
            draftBaseline.putAll(baseline);
            draftDirty = true;
        }
        pendingRecording = readPrayer(state.getString("settingsPendingRecording", "all"));
        ArrayList<String> voiceGrants = state.getStringArrayList("draftVoiceGrants");
        if (voiceGrants != null) draftVoiceGrants.addAll(voiceGrants);
        recordingPending = state.getBoolean("settingsRecordingPending");
        String checking = state.getString("checkingRecording");
        if (recordingPending && checking != null) importAudio(Uri.parse(checking));
        restoredKey = state.getString("settingsEditor");
        restoredValues = state.getStringArray("settingsEditorValues");
    }

    private static boolean usesLeadSign(String key) {
        return key.endsWith(":quietLead") || key.endsWith(":tarawihStart") || key.endsWith(":tarawihLead")
                || key.endsWith(":fridayLead") || key.endsWith(":" + PrayerOption.EARLY_MINUTES.name())
                || key.equals("setting:timing_suhoor_offset") || key.equals("setting:timing_tarawih_start")
                || key.equals("setting:timing_tarawih_quiet_start");
    }

    void reopenDraft() {
        String key = restoredKey;
        if (key == null) return;
        if (!key.startsWith("profile:") && !key.startsWith("voices:")) {
            switch (key) {
                case "angles": customAngles(); break;
                case "manualLocation": manualLocation(); break;
                case "savePlace": savePlace(); break;
                case "savedPlaces": savedPlaces(); break;
                case "city": cityPicker(); break;
                case "hijriCalendar": calendarChoice(); break;
                case "fridayTime": fixedFridayTime(); break;
                default: break;
            }
        }
        restoredKey = null;
        restoredValues = null;
    }

    private Prayer readPrayer(String key) {
        return "all".equals(key) ? null : Prayer.valueOf(key);
    }

    private String draftValue(String key, int index, String fallback) {
        return key.equals(restoredKey) && restoredValues != null && index < restoredValues.length ? restoredValues[index] : fallback;
    }

    private void trackEditor(String key, AlertDialog dialog, Supplier<String[]> values) {
        if (key == null) return;
        editorKey = key;
        editorValues = values;
        activeEditor = dialog;
    }

    void closeDialogs() {
        for (AlertDialog dialog : new ArrayList<>(openDialogs)) dialog.dismiss();
    }

    void render(LinearLayout page) {
        quietHeading = null;
        refreshAlertPermissions.clear();
        prayerNumberControls.clear();
        if (prayerPage != null) {
            String back = section == Section.NOTIFICATIONS ? activity.getString(R.string.prayer_back_to_notifications)
                    : activity.getString(R.string.prayer_back_directory);
            renderPrayerSettings(page, prayerPage, activity.today(), back, this::goBack, false);
            return;
        }
        if (section == Section.PRAYERS) {
            renderPrayerDirectory(page);
            return;
        }
        if (section == Section.BACKUP) {
            activity.backupPage.render(page, this::goBack);
            return;
        }
        if (section == null) {
            renderDirectory(page);
            return;
        }
        addPageAction(page, tr("رجوع إلى الإعدادات"), this::goBack);
        ui.gap(page, 12);
        ui.title(page, sectionTitle(section));
        switch (section) {
            case PRAYERS: break;
            case NOTIFICATIONS: renderNotifications(page); break;
            case LOCATION: renderLocation(page); break;
            case CALENDAR: renderCalendar(page); break;
            case APPEARANCE: renderAppearance(page); break;
            case ABOUT: renderAbout(page); break;
            case BACKUP: break;
        }
    }

    private void renderDirectory(LinearLayout page) {
        LinearLayout prayer = settingsGroup(page, R.string.settings_group_prayer_calendar);
        directoryLink(prayer, Section.PRAYERS, R.string.settings_entry_prayers);
        directoryLink(prayer, Section.NOTIFICATIONS, R.string.settings_entry_notifications);
        navigation(prayer, activity.getString(R.string.sound_library_title), "",
                () -> activity.startActivityForResult(new Intent(activity, SoundLibraryActivity.class),
                        MainActivity.SOUND_LIBRARY));
        directoryLink(prayer, Section.LOCATION, R.string.settings_entry_location);
        directoryLink(prayer, Section.CALENDAR, R.string.settings_entry_calendar);
        ui.gap(page, 18);
        LinearLayout preferences = settingsGroup(page, R.string.settings_group_preferences_data);
        directoryLink(preferences, Section.APPEARANCE, R.string.settings_entry_appearance);
        navigation(preferences, activity.getString(R.string.widget_settings_entry_title),
                activity.getString(R.string.widget_settings_entry_summary),
                () -> activity.startActivity(new Intent(activity, WidgetSettingsActivity.class)));
        directoryLink(preferences, Section.BACKUP, R.string.settings_entry_backup);
        directoryLink(preferences, Section.ABOUT, R.string.settings_entry_about);
    }

    private void directoryLink(LinearLayout sectionCard, Section item, int summary) {
        navigation(sectionCard, sectionTitle(item), activity.getString(summary), () -> openSection(item));
    }

    private LinearLayout settingsGroup(LinearLayout page, int title) {
        TextView label = ui.text(activity.getString(title), 14, SUB, true);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        ui.pad(label, 3, 0, 6);
        page.addView(label);
        return ui.card(page);
    }

    private String sectionTitle(Section item) {
        switch (item) {
            case PRAYERS: return tr("إعدادات الصلوات");
            case NOTIFICATIONS: return tr("الإشعارات");
            case LOCATION: return tr("الموقع والحساب");
            case CALENDAR: return tr("التقويم الهجري");
            case APPEARANCE: return activity.getString(R.string.settings_appearance);
            case BACKUP: return activity.getString(R.string.backup_settings);
            case ABOUT: return activity.getString(R.string.about_app);
        }
        throw new AssertionError(item);
    }

    private void renderLocation(LinearLayout page) {
        LinearLayout place = settingsGroup(page, R.string.settings_group_place);
        option(place, activity.getString(R.string.location_area), L10n.city(settings.city), this::locationMenu);
        ui.gap(page, 16);
        LinearLayout calculation = settingsGroup(page, R.string.settings_group_calculation);
        boolean locked = settings.prayersLocked();
        if (locked) activity.note(calculation, activity.getString(R.string.prayer_lock_read_only));
        prayerOptionRow(calculation, tr("طريقة حساب المواقيت"), L10n.method(settings.method), locked ? null : () ->
            choose(tr("طريقة حساب المواقيت"), PrayerEngine.Method.values(), settings.method.ordinal(),
                L10n::method, index -> {
                    if (!settings.prayersLocked()) settings.method = PrayerEngine.Method.values()[index];
                }));
        if (settings.method == PrayerEngine.Method.CUSTOM) {
            prayerOptionRow(calculation, tr("زوايا الفجر والعشاء والمغرب"), degrees(settings.angles.fajr) + "°  /  "
                + degrees(settings.angles.isha) + "°  /  " + degrees(settings.angles.maghrib) + "°", locked ? null : this::customAngles);
        }
        prayerOptionRow(calculation, tr("حساب صلاة العصر"), settings.hanafi ? tr("حنفي • ظلّان") : tr("المعتاد • ظلّ واحد"), locked ? null : () ->
            choose(tr("حساب صلاة العصر"), new String[]{tr("ظلّ واحد • الجمهور"), tr("ظلّان • الحنفي")},
                settings.hanafi ? 1 : 0, item -> item, index -> {
                    if (!settings.prayersLocked()) settings.hanafi = index == 1;
                }));
        String polarCalculation = activity.getString(R.string.settings_polar_calculation);
        prayerOptionRow(calculation, polarCalculation, tr(settings.highLatitude.label), locked ? null : () ->
            choose(polarCalculation, PrayerEngine.HighLatitude.values(), settings.highLatitude.ordinal(),
                item -> tr(item.label), index -> {
                    if (!settings.prayersLocked()) settings.highLatitude = PrayerEngine.HighLatitude.values()[index];
                }));
        ui.gap(page, 16);
        LinearLayout night = settingsGroup(page, R.string.night_times_title);
        toggle(night, activity.getString(R.string.night_times_show), settings.showNightTimes,
                value -> settings.showNightTimes = value);
        activity.note(page, activity.getString(R.string.night_times_description));
    }

    private void renderCalendar(LinearLayout page) {
        LinearLayout calculation = ui.card(page);
        option(calculation, activity.getString(R.string.settings_calendar_method), L10n.calendar(settings.calendar), this::calendarChoice);
        numberSetting(calculation, tr("ضبط اليوم الهجري"), settings.hijriAdjustment, -3, 3, true,
                value -> settings.hijriAdjustment = value);
        activity.note(page, tr(settings.calendar.description));
    }

    private void renderAppearance(LinearLayout page) {
        LinearLayout display = settingsGroup(page, R.string.settings_group_display);
        String appearance = activity.getString(R.string.theme_title);
        option(display, appearance, activity.getString(settings.themeMode.label), () ->
                choose(appearance, AppSettings.ThemeMode.values(), settings.themeMode.ordinal(),
                        mode -> activity.getString(mode.label), index -> settings.themeMode = AppSettings.ThemeMode.values()[index]));
        String reminderLayout = activity.getString(R.string.reminder_layout);
        String grid = activity.getString(R.string.reminder_layout_grid);
        String list = activity.getString(R.string.reminder_layout_list);
        option(display, reminderLayout, settings.remindersGrid ? grid : list, () ->
                choose(reminderLayout, new String[]{grid, list}, settings.remindersGrid ? 0 : 1,
                        label -> label, index -> settings.remindersGrid = index == 0));
        String widgetDate = activity.getString(R.string.settings_widget_gregorian_date);
        String[] dateStyles = {activity.getString(R.string.settings_widget_month_number),
                activity.getString(R.string.settings_widget_month_name)};
        option(display, widgetDate, dateStyles[settings.widgetGregorianMonthName ? 1 : 0], () ->
                choose(widgetDate, dateStyles, settings.widgetGregorianMonthName ? 1 : 0,
                        label -> label, index -> settings.widgetGregorianMonthName = index == 1));
        int[] widgets = placedPrayerWidgets();
        if (widgets.length > 0) {
            navigation(display, activity.getString(R.string.settings_edit_prayer_widgets), "",
                    () -> choosePrayerWidget(widgets));
        }
        String twelveHours = tr("١٢ ساعة");
        String twentyFourHours = tr("٢٤ ساعة");
        ui.gap(page, 16);
        LinearLayout language = settingsGroup(page, R.string.settings_group_language_numbers);
        option(language, tr("اللغة"), settings.english ? "English" : "العربية", () ->
            choose(tr("اللغة"), new String[]{"العربية", "English"}, settings.english ? 1 : 0, item -> item,
                index -> settings.english = index == 1));
        option(language, tr("تنسيق الساعة"), settings.use24Hour ? twentyFourHours : twelveHours, () ->
            choose(tr("تنسيق الساعة"), new String[]{twelveHours, twentyFourHours}, settings.use24Hour ? 1 : 0,
                item -> item, index -> settings.use24Hour = index == 1));
        String numberStyle = activity.getString(R.string.number_style_title);
        option(language, numberStyle, numberStyleLabel(settings.numberStyle), () ->
                choose(numberStyle, AppSettings.NumberStyle.values(), settings.numberStyle.ordinal(),
                        this::numberStyleLabel, index -> settings.numberStyle = AppSettings.NumberStyle.values()[index]));
    }

    private int[] placedPrayerWidgets() {
        var manager = android.appwidget.AppWidgetManager.getInstance(activity);
        if (manager == null) return new int[0];
        try {
            int[] ids = manager.getAppWidgetIds(new android.content.ComponentName(activity, PrayerDayWidget.class));
            Arrays.sort(ids);
            return ids;
        } catch (SecurityException | IllegalStateException unavailable) {
            return new int[0];
        }
    }

    private void choosePrayerWidget(int[] ids) {
        if (ids.length == 1) {
            editPlacedPrayerWidget(ids[0]);
            return;
        }
        String[] labels = new String[ids.length];
        for (int index = 0; index < ids.length; index++) {
            var options = PrayerDayWidgetOptions.load(activity, ids[index]);
            labels[index] = options.hasVisibleTitle() ? options.customTitle()
                    : activity.getString(R.string.settings_prayer_widget_number, digits(index + 1));
        }
        ui.showDialog(new AlertDialog.Builder(activity).setTitle(R.string.settings_edit_prayer_widgets)
                .setItems(labels, (dialog, index) -> editPlacedPrayerWidget(ids[index]))
                .setNegativeButton(android.R.string.cancel, null).create());
    }

    private void editPlacedPrayerWidget(int id) {
        activity.startActivity(new Intent(activity, PrayerDayWidgetSettingsActivity.class)
                .setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id));
    }

    private String numberStyleLabel(AppSettings.NumberStyle style) {
        switch (style) {
            case SYSTEM: return activity.getString(R.string.number_style_phone);
            case ARABIC: return activity.getString(R.string.number_style_arabic);
            case ENGLISH: return activity.getString(R.string.number_style_english);
        }
        throw new AssertionError(style);
    }

    private void renderNotifications(LinearLayout page) {
        LinearLayout status = settingsGroup(page, R.string.settings_panel_next_prayer);
        renderNextPrayerStatus(status);

        ui.gap(page, 8);
        renderAlertDisplay(settingsGroup(page, R.string.alert_display_title));

        ui.gap(page, 8);
        LinearLayout sounds = settingsGroup(page, R.string.settings_automatic_sounds);
        toggle(sounds, activity.getString(R.string.settings_sound_in_silent), settings.soundInSilent,
                enabled -> settings.soundInSilent = enabled);
        activity.note(sounds, activity.getString(R.string.settings_sound_in_silent_hint));

        ui.gap(page, 8);
        LinearLayout quiet = settingsGroup(page, R.string.settings_panel_quiet);
        quietHeading = quiet;
        renderQuiet(quiet);

        ui.gap(page, 8);
        LinearLayout permissions = settingsGroup(page, R.string.settings_panel_permissions);
        renderNotificationPermissions(permissions);
    }

    private void renderAlertDisplay(LinearLayout card) {
        boolean unlocked = !settings.prayersLocked();
        if (!unlocked) activity.note(card, activity.getString(R.string.prayer_lock_read_only));
        boolean mixed = settings.hasMixedAdhanBehavior(PrayerOption.POPUP);
        AlertDisplayControls adhan = alertDisplay(card, R.string.prayer_adhan_time,
                settings.adhanStopMoves, value -> settings.adhanStopMoves = value,
                mixed ? null : settings.popupFor(Prayer.FAJR),
                enabled -> settings.setAdhanBehaviorForAll(PrayerOption.POPUP, enabled));
        adhan.setAllowed(unlocked);

        Switch other = settingsSwitch(activity.getString(R.string.settings_other_notifications), settings.otherNotifications);
        addRow(card, other);
        activity.note(card, activity.getString(R.string.settings_other_notifications_scope));
        AlertDisplayControls reminders = alertDisplay(card, R.string.reminder_navigation_compact,
                settings.stopMoves, value -> settings.stopMoves = value,
                settings.popupReminders, enabled -> settings.popupReminders = enabled);
        reminders.setAllowed(settings.otherNotifications);
        other.setOnCheckedChangeListener((button, enabled) -> {
            // Re-enabling a numeric field can move focus during the next layout.
            activity.keepSettingsScrollOnLayout();
            settings.otherNotifications = enabled;
            reminders.setAllowed(enabled);
            markDraftChanged();
            activity.updateSettingsSave();
        });
    }

    private AlertDisplayControls alertDisplay(LinearLayout card, int name, int count, IntConsumer saveCount,
                                              Boolean popup, Consumer<Boolean> saveMode) {
        LinearLayout group = ui.column();
        ui.pad(group, 4, 8, 8);
        String title = activity.getString(name);
        String key = "alertDisplay:" + activity.getResources().getResourceEntryName(name);
        int minimum = name == R.string.prayer_adhan_time ? 1 : 0;
        NumberControl moves = numberSetting(group, key, title, count, minimum, AlertGesture.MAX, true, saveCount);
        addRow(card, group);
        return new AlertDisplayControls(activity, group, title, moves, popup, enabled -> {
            saveMode.accept(enabled);
            markDraftChanged();
            activity.updateSettingsSave();
        });
    }

    private void renderNotificationPermissions(LinearLayout notifications) {
        option(notifications, tr("إشعارات Android"), activity.notificationsAllowed() ? tr("مسموح") : tr("مطلوب لإظهار التنبيهات"),
                activity::requestNotifications);
        String exactStatus = AlertScheduler.hasExactPermission(activity) ? tr("مسموح")
                : activity.getString(R.string.settings_exact_permissions_hint);
        option(notifications, tr("التنبيه الدقيق"), exactStatus, Build.VERSION.SDK_INT >= 31 ? this::exactPermission : null);
        NotificationManager manager = activity.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 34 && manager != null) {
            alertPermission(notifications, R.string.alert_display_permission,
                    () -> manager.canUseFullScreenIntent() ? tr("مسموح")
                            : activity.getString(R.string.settings_fullscreen_permissions_hint),
                    () -> openSettings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true));
        }
        alertPermission(notifications, R.string.alert_overlay_permission,
                () -> Settings.canDrawOverlays(activity) ? tr("مسموح") : activity.getString(R.string.alert_overlay_off),
                this::openOverlayPermission);
        activity.note(notifications, activity.getString(R.string.alert_overlay_hint));
    }

    private void alertPermission(LinearLayout card, int label, Supplier<String> status, Runnable open) {
        String title = activity.getString(label);
        TextView value = valueRow(card, title, status.get(), ignored -> open.run(), true);
        refreshAlertPermissions.add(() -> updateOption(value, title, status.get()));
    }

    private void updateOption(TextView value, String title, String current) {
        if (current.contentEquals(value.getText())) return;
        value.setText(current);
        ((View) value.getParent()).setContentDescription(title + ". " + current);
    }

    private void openOverlayPermission() {
        // Android 11+ can present the full application list, even with a package URI.
        if (Build.VERSION.SDK_INT >= 30) {
            activityToast(activity.getString(R.string.alert_overlay_find_app, activity.getString(R.string.app_name)));
        }
        openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true);
    }

    private void renderNextPrayerStatus(LinearLayout status) {
        Switch lock = settingsSwitch(activity.getString(R.string.settings_status_on_lock_screen), settings.ongoingOnLockScreen);
        styleEnabled(lock, settings.ongoingPrayer);
        toggle(status, activity.getString(R.string.settings_status_show), settings.ongoingPrayer, value -> {
            settings.ongoingPrayer = value;
            styleEnabled(lock, value);
        });
        lock.setOnCheckedChangeListener((button, value) -> {
            if (!button.isEnabled()) return;
            settings.ongoingOnLockScreen = value;
            markDraftChanged();
            activity.updateSettingsSave();
        });
        addRow(status, lock);
        option(status, activity.getString(R.string.settings_status_channel), activity.getString(R.string.settings_status_channel_detail),
                this::openStatusChannel);
    }

    private void renderQuiet(LinearLayout quiet) {
        boolean locked = settings.prayersLocked();
        if (locked) activity.note(quiet, activity.getString(R.string.prayer_lock_read_only));
        for (QuietCueType type : QuietCueType.values()) quietSoundOption(quiet, type);
    }

    private void quietSoundOption(LinearLayout parent, QuietCueType type) {
        String title = switch (type) {
            case START -> activity.getString(R.string.settings_quiet_sound_start);
            case END -> activity.getString(R.string.alert_quiet_return_normal);
            case BEFORE_DND -> activity.getString(R.string.alert_quiet_before_dnd,
                    digits(Long.toString(AlertScheduler.DND_LEAD_MS / 1000L)));
            case AFTER_DND -> activity.getString(R.string.alert_quiet_after_dnd);
        };
        String label = recordingLabel(settings.quietCue(type));
        if (settings.prayersLocked()) {
            prayerOptionRow(parent, title, label + " · " + activity.getString(R.string.prayer_state_locked), null);
            return;
        }
        valueRow(parent, title, label, selected -> chooseQuietSound(type, title, selected), true);
    }

    private void chooseQuietSound(QuietCueType type, String title, TextView selected) {
        if (settings.prayersLocked()) return;
        ArrayList<String> sounds = new ArrayList<>();
        for (String key : CueSounds.BUILT_IN.keySet()) {
            if (CueSounds.offered(key)) sounds.add(key);
        }
        sounds.addAll(settings.voices.keySet());
        choose(title, sounds.toArray(String[]::new), sounds.indexOf(settings.quietCue(type)), this::recordingLabel,
                index -> {
                    if (settings.prayersLocked()) return;
                    String key = sounds.get(index);
                    settings.setQuietCue(type, key);
                    updateOption(selected, title, recordingLabel(settings.quietCue(type)));
                    markDraftChanged();
                    AdhanService.previewQuietSound(activity, key);
                }, activity::updateSettingsSave);
    }

    void openNotificationSettings(Runnable afterOpen) {
        if (section == Section.NOTIFICATIONS && prayerPage == null) {
            afterOpen.run();
        } else {
            openSection(Section.NOTIFICATIONS, afterOpen);
        }
    }

    void openUpdateSettings() {
        if (section == Section.ABOUT) releaseActions.checkUpdate();
        else openSection(Section.ABOUT, releaseActions::checkUpdate);
    }

    void openBackupSettings() {
        openSection(Section.BACKUP);
    }

    private void openSection(Section next) {
        openSection(next, () -> {});
    }

    private void openSection(Section next, Runnable afterOpen) {
        resolveDraft(() -> {
            section = next;
            prayerPage = null;
            beginDraft();
            activity.render(true);
            afterOpen.run();
        });
    }

    private void beginDraft() {
        if (section != null && section != Section.ABOUT && section != Section.BACKUP) {
            draftBaseline = settings.snapshot();
        }
    }

    boolean hasSettingsDraft() {
        return draftBaseline != null;
    }

    String pageKey() {
        if (prayerPage != null) return "settings.prayer." + prayerPage.name();
        return section == null ? "settings" : "settings." + section.name();
    }

    boolean hasOpenSection() {
        return section != null;
    }

    boolean hasPrayerPage() {
        return section == Section.PRAYERS || prayerPage != null;
    }

    boolean hasPrayerDetails() {
        return prayerPage != null;
    }

    boolean canSaveSection() {
        if (!hasUnsavedChanges()) return false;
        for (NumberControl control : prayerNumberControls.values()) {
            if (control.isEnabled() && control.value() == null) return false;
        }
        return true;
    }

    private Bundle settingsChanges() {
        return draftBaseline != null && draftDirty ? settings.draftChanges(draftBaseline) : Bundle.EMPTY;
    }

    private boolean hasUnsavedChanges() {
        return !settingsChanges().isEmpty();
    }

    void markDraftChanged() {
        draftDirty = true;
    }

    void saveSection() {
        if (!canSaveSection()) return;
        settings.saveChanges(draftBaseline);
        settings.reload();
        draftVoiceGrants.clear();
        draftDirty = false;
        beginDraft();
        activity.applySavedSection();
        activityToast(activity.getString(R.string.settings_saved));
    }

    void leaveSettings(Runnable leave) {
        resolveDraft(() -> {
            refreshAlertPermissions.clear();
            if (section == Section.BACKUP) activity.backupPage.cancelPendingRestore();
            section = null;
            prayerPage = null;
            leave.run();
        });
    }

    private void resolveDraft(Runnable proceed) {
        if (!hasUnsavedChanges()) {
            clearDraft();
            proceed.run();
            return;
        }
        confirmDiscard(R.string.settings_unsaved_body, () -> {
            settings.reload();
            clearDraft();
            proceed.run();
        });
    }

    void leaveDirectPrayer(Runnable proceed) {
        if (directPrayerOffset == null) {
            proceed.run();
            return;
        }
        confirmDiscard(R.string.prayer_offset_unsaved, () -> {
            directPrayerOffset = null;
            proceed.run();
        });
    }

    void onDirectPrayerClosed() {
        cancelPrayerAudioSelection();
    }

    private void confirmDiscard(int message, Runnable discard) {
        show(new AlertDialog.Builder(activity).setTitle(R.string.settings_unsaved)
                .setMessage(message).setPositiveButton(R.string.settings_keep_editing, null)
                .setNegativeButton(R.string.settings_discard, (dialog, selected) -> discard.run()).create());
    }

    private void clearDraft() {
        if (!hasSettingsDraft()) return;
        cancelLocation();
        cancelPrayerAudioSelection();
        draftBaseline = null;
        draftDirty = false;
        for (String path : draftVoiceGrants) {
            if (!usesVoice(path)) removeVoiceFile(path);
        }
        draftVoiceGrants.clear();
    }

    private void cancelPrayerAudioSelection() {
        checkingRecording = null;
        recordingPending = false;
        pendingRecording = null;
    }

    void endDraftForRestoredBackup() {
        directPrayerOffset = null;
        clearDraft();
    }

    private void openStatusChannel() {
        Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, PrayerNotifications.STATUS_CHANNEL);
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            activity.requestNotifications();
        }
    }

    int quietSectionTop() {
        return quietHeading == null ? 0 : quietHeading.getTop();
    }

    boolean goBack() {
        if (section == null) return false;
        resolveDraft(() -> {
            if (prayerPage != null) {
                prayerPage = null;
                beginDraft();
            } else {
                if (section == Section.BACKUP) activity.backupPage.cancelPendingRestore();
                section = null;
            }
            activity.render(true);
        });
        return true;
    }

    private void renderPrayerDirectory(LinearLayout page) {
        String back = tr("رجوع إلى الإعدادات");
        prayerPageHeading(page, tr("إعدادات الصلوات"), back, this::goBack, null);
        boolean locked = settings.prayersLocked();
        if (locked) activity.note(page, activity.getString(R.string.prayer_lock_read_only));
        quietHeading(page, activity.getString(R.string.advanced_prayer_alerts));
        LinearLayout individual = ui.card(page);
        java.util.Map<Prayer, ZonedDateTime> times = settings.prayerTimes(activity.today());
        for (Prayer prayer : Prayer.values()) {
            prayerDirectoryRow(individual, prayer, activity.time(times.get(prayer)), "");
        }
        TextView shared = ui.text(activity.getString(R.string.prayer_shared_adhan_options), 17, INK, true);
        ui.pad(shared, 3, 14, 7);
        page.addView(shared);
        LinearLayout behavior = ui.card(page);
        sharedAdhanOption(behavior, PrayerOption.FLIP, activity.getString(R.string.prayer_flip_closes_adhan));
        ui.gap(page, 12);
        LinearLayout sharedEarly = settingsGroup(page, R.string.shared_early_display);
        if (!settings.otherNotifications) activity.note(sharedEarly, activity.getString(R.string.shared_early_disabled));
        alertDisplay(sharedEarly, R.string.alert_display_early,
                settings.earlyStopMoves, value -> settings.earlyStopMoves = value,
                settings.popupEarly, enabled -> settings.popupEarly = enabled)
                .setAllowed(!locked && settings.otherNotifications);
    }

    private void sharedAdhanOption(LinearLayout card, PrayerOption option, String title) {
        boolean canEdit = !settings.prayersLocked();
        Consumer<Boolean> update = enabled -> {
            if (settings.prayersLocked()) return;
            settings.setAdhanBehaviorForAll(option, enabled);
            markDraftChanged();
            activity.updateSettingsSave();
        };
        if (!settings.hasMixedAdhanBehavior(option)) {
            Switch toggle = settingsSwitch(title, settings.optionFor(Prayer.FAJR, option) != 0);
            styleEnabled(toggle, canEdit);
            if (canEdit) toggle.setOnCheckedChangeListener((view, checked) -> update.accept(checked));
            addRow(card, toggle);
            return;
        }
        LinearLayout group = ui.column();
        ui.pad(group, 10, 7, 5);
        group.addView(ui.text(title, 15, INK, true));
        TextView status = ui.text(activity.getString(R.string.prayer_shared_mixed_behavior), 12, SUB, false);
        group.addView(status);
        if (canEdit) {
            LinearLayout actions = ui.row();
            ui.weighted(actions, ui.quietButton(activity.getString(R.string.prayer_enable_for_all), () -> {
                update.accept(true);
                status.setText(R.string.prayer_enabled_for_all);
            }));
            ui.weighted(actions, ui.quietButton(activity.getString(R.string.prayer_disable_for_all), () -> {
                update.accept(false);
                status.setText(R.string.prayer_disabled_for_all);
            }));
            group.addView(actions, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        addRow(card, group);
    }

    private void prayerDirectoryRow(LinearLayout card, Prayer prayer, String time, String status) {
        LinearLayout row = ui.row();
        ui.pad(row, 13, 6, 6);
        row.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        LinearLayout label = ui.column();
        label.addView(ui.text(tr(prayer.label(activity.today())), 15, INK, true));
        if (!status.isEmpty()) label.addView(ui.text(status, 12, SUB, false));
        ui.weighted(row, label);
        TextView clock = ui.number(time, 15, SUB);
        clock.setPaddingRelative(ui.dp(6), 0, ui.dp(7), 0);
        row.addView(clock);
        row.setContentDescription(tr(prayer.label(activity.today())) + " · " + time + (status.isEmpty() ? "" : " · " + status));
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        clock.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ui.action(row, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> openPrayerSettings(prayer));
        addRow(card, row);
    }

    private void openPrayerSettings(Prayer prayer) {
        resolveDraft(() -> {
            prayerPage = prayer;
            beginDraft();
            activity.render(true);
        });
    }

    private boolean canEditPrayerOptions(Prayer prayer) {
        return !settings.prayersLocked();
    }

    View prayerLockControl() {
        boolean locked = settings.prayersLocked();
        LinearLayout control = ui.row();
        control.setGravity(Gravity.CENTER);
        control.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        control.setMinimumWidth(ui.dp(TOUCH_TARGET_DP));
        ui.pad(control, 8, 4, 4);
        int color = locked ? SUB : ACCENT;
        control.addView(ui.icon(locked ? "lock" : "unlock", color, 20));
        int state = locked ? R.string.prayer_state_locked : R.string.prayer_state_unlocked;
        TextView status = ui.text(activity.getString(state), 13, color, true);
        status.setPaddingRelative(ui.dp(6), 0, 0, 0);
        status.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        control.addView(status);
        control.setContentDescription(activity.getString(locked ? R.string.prayer_unlock_action : R.string.prayer_lock_action));
        if (Build.VERSION.SDK_INT >= 30) control.setStateDescription(activity.getString(state));
        ui.action(control, locked ? Color.TRANSPARENT : SOFT, CONTROL_RADIUS_DP, () -> {
            settings.savePrayersLocked(!settings.prayersLocked());
            activity.render(false);
        });
        return control;
    }

    void renderPrayerSettings(LinearLayout page, Prayer prayer, LocalDate date, String backLabel, Runnable back,
                              boolean inlineTiming) {
        prayerNumberControls.clear();
        boolean edit = canEditPrayerOptions(prayer);
        List<Runnable> refreshOptions = new ArrayList<>();
        Runnable changed = () -> {
            if (inlineTiming) activity.saveAndRefreshSchedule();
            else markDraftChanged();
            refreshOptions.forEach(Runnable::run);
            activity.updateSettingsSave();
        };
        if (!inlineTiming) {
            prayerPageHeading(page, tr(prayer.label(date)), backLabel, back, null);
            if (!edit) activity.note(page, activity.getString(R.string.prayer_lock_read_only));
            if (prayer == Prayer.SUNRISE) {
                if (java.util.Arrays.stream(SunriseAlerts.Slot.values()).anyMatch(slot -> !settings.sunrise(slot).enabled())) {
                    activity.note(page, activity.getString(R.string.sunrise_enable_today));
                }
                for (var slot : SunriseAlerts.Slot.values()) {
                    SunriseAlertControls.renderAdvanced(activity, page, slot, changed);
                }
            } else {
                boolean enabled = settings.prayerAlertsEnabledFor(prayer) && settings.earlyEnabledFor(prayer);
                quietHeading(page, activity.getString(R.string.alert_before_prayer));
                if (!enabled) activity.note(page, activity.getString(R.string.early_enable_today));
                new AlertOptionControls(activity, ui.card(page), settings.earlyAlertOptions(prayer),
                        edit && enabled, options -> {
                            settings.profile(prayer).earlyAlertOptions = options;
                            changed.run();
                        });
            }
            return;
        }
        Switch master = prayer == Prayer.SUNRISE ? null : rowSwitch(tr("تنبيهات هذه الصلاة"),
                settings.prayerAlertsEnabledFor(prayer), edit,
                value -> changePrayerOption(prayer, PrayerOption.ALERTS_ENABLED, value ? 1 : 0, changed));
        prayerPageHeading(page, tr(prayer.label(date)), backLabel, back, master);
        if (settings.prayersLocked()) activity.note(page, activity.getString(R.string.prayer_lock_read_only));
        if (!date.equals(activity.today())) activity.note(page, activity.getString(R.string.prayer_offset_all_days));

        LinearLayout timing = ui.card(page);
        TextView scheduleSummary = ui.text("", 13, SUB, false);
        TextView time = ui.number("", 25, INK);
        List<Consumer<ZonedDateTime>> cueTimes = new ArrayList<>();
        Supplier<ZonedDateTime> prayerTime = () -> {
            ZonedDateTime at = settings.prayerTimes(date).get(prayer);
            if (inlineTiming && at != null && directPrayerOffset != null) {
                at = at.plusMinutes((long) directPrayerOffset - settings.prayerOffset(prayer));
            }
            return at;
        };
        Runnable showTime = () -> {
            ZonedDateTime at = prayerTime.get();
            scheduleSummary.setText(prayerScheduleSummary(prayer, date, at));
            time.setText(at == null ? "—" : activity.time(at));
            for (var cueTime : cueTimes) cueTime.accept(at);
        };
        TextView inlineSave = inlineTiming && !settings.prayersLocked()
                ? ui.button(activity.getString(R.string.settings_save), true, null) : null;
        if (inlineSave != null) activity.placeFloatingSave(inlineSave);
        showTime.run();
        adjustmentRow(timing, prayer, inlineTiming, inlineSave, time, showTime);
        ui.pad(scheduleSummary, 13, 8, 11);
        addRow(timing, scheduleSummary);
        if (prayer == Prayer.SUNRISE) {
            for (var slot : SunriseAlerts.Slot.values()) {
                SunriseAlertControls alert = new SunriseAlertControls(activity, this, page, slot, date,
                        inlineTiming, changed, prayerTime);
                cueTimes.add(alert::showTime);
            }
            return;
        }

        BooleanSupplier alerts = () -> edit && settings.prayerAlertsEnabledFor(prayer);
        ui.gap(page, 12);
        if (prayer == Prayer.DHUHR) quietHeading(page, activity.getString(R.string.prayer_dhuhr_heading));
        renderPrayerQuiet(ui.card(page), prayer, false, edit, inlineTiming, changed, refreshOptions);
        ui.gap(page, 12);
        LinearLayout adhan = ui.card(page);
        renderPrayerAdhan(adhan, prayer, edit, alerts, inlineTiming, changed, refreshOptions);
        renderPrayerCue(adhan, prayer, false, edit, alerts, inlineTiming, changed, refreshOptions, prayerTime, cueTimes);
        ui.gap(page, 12);
        renderPrayerCue(ui.card(page), prayer, true, edit, alerts, inlineTiming, changed, refreshOptions, prayerTime, cueTimes);
        if (prayer == Prayer.FAJR) {
            ui.gap(page, 12);
            renderSuhoor(ui.card(page), edit, changed, refreshOptions);
        } else if (prayer == Prayer.DHUHR) {
            ui.gap(page, 12);
            quietHeading(page, activity.getString(R.string.prayer_friday_heading));
            LinearLayout friday = ui.card(page);
            renderPrayerQuiet(friday, prayer, true, edit, inlineTiming, changed, refreshOptions);
            fridayTimeOptions(friday, edit, changed, refreshOptions);
        } else if (prayer == Prayer.ISHA && settings.isTarawihNight(date)) {
            ui.gap(page, 12);
            TextView title = ui.text(activity.getString(R.string.tarawih_heading), 16, INK, true);
            title.setGravity(Gravity.CENTER);
            ui.pad(title, 3, 5, 4);
            if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            page.addView(title, new LinearLayout.LayoutParams(-1, -2));
            renderTarawih(ui.card(page), edit, inlineTiming, changed, refreshOptions);
        }
        refreshOptions.forEach(Runnable::run);
    }

    private void renderSuhoor(LinearLayout card, boolean edit, Runnable changed, List<Runnable> refresh) {
        Switch enabled = settingsSwitch(tr("تنبيه السحور"), settings.suhoorAlarm);
        styleEnabled(enabled, edit);
        if (edit) enabled.setOnCheckedChangeListener((view, on) -> {
            if (settings.prayersLocked()) return;
            settings.suhoorAlarm = on;
            changed.run();
        });
        addRow(card, enabled);
        String title = activity.getString(R.string.timing_suhoor_offset);
        NumberControl time = prayerValue(Prayer.FAJR, "suhoorLead", title, -settings.suhoorOffset(),
                -AppSettings.MAX_ALERT_OFFSET, AppSettings.MAX_ALERT_OFFSET, true, edit, true,
                lead -> settings.suhoorMinutes = AppSettings.storedPrayerValue(PrayerOption.EARLY_MINUTES, -lead));
        addRow(card, time.withRelativeLabel(ui, title, R.string.relative_after_fajr,
                R.string.relative_at_fajr, R.string.relative_before_fajr));
        refresh.add(() -> time.setInputEnabled(edit && settings.suhoorAlarm));
    }

    private void renderTarawih(LinearLayout card, boolean edit, boolean inline, Runnable changed,
                               List<Runnable> refresh) {
        Switch enabled = settingsSwitch(activity.getString(R.string.tarawih_silent), settings.quietTarawih);
        enabled.setEnabled(edit);
        enabled.setAlpha(edit ? 1f : .4f);
        if (edit) enabled.setOnCheckedChangeListener((view, on) -> {
            if (settings.prayersLocked()) return;
            settings.quietTarawih = on;
            changed.run();
            if (on) requestQuietAccess();
        });
        addRow(card, enabled);
        String start = activity.getString(R.string.timing_tarawih_start);
        String quiet = activity.getString(R.string.timing_tarawih_quiet_start);
        String duration = activity.getString(R.string.compact_tarawih_duration);
        NumberControl time = prayerValue(Prayer.ISHA, "tarawihStart", start, -settings.tarawihStartOffset(),
                -AppSettings.MAX_ALERT_OFFSET, AppSettings.MAX_ALERT_OFFSET, true, edit, inline,
                lead -> settings.tarawihDelayMinutes = -lead);
        NumberControl lead = prayerValue(Prayer.ISHA, "tarawihLead", quiet, settings.tarawihQuietLead(),
                -AppSettings.MAX_QUIET_OFFSET, AppSettings.MAX_QUIET_OFFSET, true, edit, inline,
                settings::setTarawihQuietLead);
        NumberControl length = prayerValue(Prayer.ISHA, "tarawihDuration", duration, settings.tarawihQuietDuration(),
                0, AppSettings.MAX_QUIET_DURATION, false, edit, inline, settings::setTarawihQuietDuration);
        addRow(card, time.withRelativeLabel(ui, start, R.string.relative_after_isha, R.string.relative_at_isha,
                R.string.relative_before_isha));
        addRow(card, lead.withRelativeLabel(ui, quiet, R.string.relative_after_tarawih, R.string.relative_at_tarawih,
                R.string.relative_before_tarawih));
        addRow(card, length.withLabel(ui, duration));
        refresh.add(() -> {
            boolean active = edit && settings.quietTarawih;
            time.setInputEnabled(active);
            lead.setInputEnabled(active);
            length.setInputEnabled(active);
        });
    }

    private void prayerPageHeading(LinearLayout page, String title, String backLabel, Runnable back, View action) {
        LinearLayout heading = ui.row();
        View arrow = ui.icon("back", ACCENT, 22);
        if (L10n.layout() == View.LAYOUT_DIRECTION_RTL) arrow.setScaleX(-1);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        arrow.setContentDescription(backLabel);
        ui.action(arrow, Color.TRANSPARENT, CONTROL_RADIUS_DP, back);
        int target = ui.dp(TOUCH_TARGET_DP);
        heading.addView(arrow, new LinearLayout.LayoutParams(target, target));
        TextView name = ui.text(title, 24, INK, true);
        if (Build.VERSION.SDK_INT >= 28) name.setAccessibilityHeading(true);
        ui.weighted(heading, name);
        if (action != null) heading.addView(action, toggleSize());
        page.addView(heading);
        ui.gap(page, 6);
    }

    private void quietHeading(LinearLayout page, String title) {
        TextView heading = ui.text(title, 16, INK, true);
        ui.pad(heading, 3, 5, 4);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        page.addView(heading);
    }

    private void fridayTimeOptions(LinearLayout card, boolean edit, Runnable changed, List<Runnable> refreshOptions) {
        Switch sameTime = settingsSwitch(tr("مع وقت صلاة الظهر"), settings.fridayHour < 0);
        LinearLayout timeRow = ui.row();
        TextView custom = ui.number("", 15, ACCENT);
        custom.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        custom.setGravity(Gravity.CENTER);
        if (edit) {
            sameTime.setOnCheckedChangeListener((button, same) -> {
                if (settings.prayersLocked() || !button.isEnabled()) return;
                settings.fridayHour = same ? -1 : 12;
                if (!same) settings.fridayMinute = 0;
                changed.run();
            });
            ui.action(custom, Color.TRANSPARENT, CONTROL_RADIUS_DP, this::fixedFridayTime);
        }
        timeRow.addView(custom, new LinearLayout.LayoutParams(0, WRAP, 1));
        timeRow.addView(sameTime, new LinearLayout.LayoutParams(0, WRAP, 2));
        addRow(card, timeRow);
        refreshOptions.add(() -> {
            boolean enabled = edit && settings.quietFriday;
            styleEnabled(sameTime, enabled);
            boolean fixed = settings.fridayHour >= 0;
            custom.setVisibility(fixed ? View.VISIBLE : View.INVISIBLE);
            styleEnabled(custom, enabled && fixed);
            if (fixed) {
                String time = activity.clockTime(settings.fridayHour, settings.fridayMinute);
                custom.setText(time);
                custom.setContentDescription(tr("موعد صامت الجمعة") + " · " + time);
            }
        });
    }

    private void renderPrayerQuiet(LinearLayout card, Prayer prayer, boolean friday, boolean edit, boolean inlineTiming,
                                   Runnable changed, List<Runnable> refreshOptions) {
        int target = ui.dp(TOUCH_TARGET_DP);
        LinearLayout row = ui.row();
        row.setGravity(Gravity.BOTTOM);
        LinearLayout modeControl = ui.column();
        modeControl.setGravity(Gravity.CENTER);
        modeControl.setMinimumHeight(target);
        LinearLayout iconSlot = ui.row();
        modeControl.addView(iconSlot, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(27)));
        TextView label = ui.text("", 12, INK, true);
        label.setGravity(Gravity.CENTER);
        modeControl.addView(label, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (edit) ui.action(modeControl, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> {
            if (!canEditPrayerOptions(prayer)) return;
            AppSettings.MuteMode previous = friday ? settings.fridayQuietMode() : settings.effectiveQuietMode(prayer);
            AppSettings.MuteMode next = previous.next(friday);
            if (friday) settings.setFridayQuietMode(next);
            else settings.setPrayerQuietMode(prayer, next);
            changed.run();
            if (previous == AppSettings.MuteMode.OFF || next == AppSettings.MuteMode.DND) requestQuietAccess();
        });

        String startLabel = activity.getString(friday ? R.string.timing_friday_quiet_start : R.string.timing_quiet_start);
        String durationLabel = activity.getString(friday ? R.string.compact_friday_duration : R.string.compact_quiet_duration);
        NumberControl start = prayerValue(prayer, friday ? "fridayLead" : "quietLead", startLabel,
                friday ? settings.fridayQuietLead() : settings.quietLeadFor(prayer),
                -AppSettings.MAX_QUIET_OFFSET, AppSettings.MAX_QUIET_OFFSET, true, edit,
                inlineTiming, lead -> {
                    if (friday) settings.setFridayQuietLead(lead);
                    else settings.setQuietLead(prayer, lead);
                });
        TextView direction = start.relativeValueHint(ui,
                friday ? R.string.relative_after_friday : R.string.relative_after_adhan,
                friday ? R.string.relative_at_friday : R.string.relative_at_adhan,
                friday ? R.string.relative_before_friday : R.string.relative_before_adhan);
        direction.setGravity(Gravity.CENTER);
        NumberControl duration = prayerValue(prayer, friday ? "fridayDuration" : "quietDuration", durationLabel,
                friday ? settings.fridayQuietDuration() : settings.quietDurationFor(prayer),
                0, AppSettings.MAX_QUIET_DURATION, false, edit,
                inlineTiming, friday ? settings::setFridayQuietDuration : value -> settings.setQuietDuration(prayer, value));
        TextView startTitle = numericCaption(startLabel);
        TextView durationTitle = numericCaption(durationLabel);
        int startWidth = start.minimumInlineWidth();
        int durationWidth = duration.minimumInlineWidth();
        int modeWidth = target;
        for (AppSettings.MuteMode mode : AppSettings.MuteMode.values()) {
            if (!friday && mode == AppSettings.MuteMode.DND) continue;
            modeWidth = Math.max(modeWidth, (int) Math.ceil(label.getPaint().measureText(quietModeLabel(mode))) + ui.dp(8));
        }
        int gap = ui.dp(CONTROL_GAP_DP);
        ui.pad(row, 0, 5, 5);
        boolean oneRow = settingsWidth() >= modeWidth + startWidth + durationWidth + 2 * gap;
        if (oneRow) row.addView(modeControl, new LinearLayout.LayoutParams(modeWidth, WRAP));
        else addRow(card, modeControl);
        LinearLayout startGroup = captionedNumber(start, startTitle);
        startGroup.addView(direction, new LinearLayout.LayoutParams(MATCH, WRAP));
        View durationGroup = captionedNumber(duration, durationTitle);
        if (settingsWidth() >= startWidth + durationWidth + gap) {
            LinearLayout.LayoutParams startPosition = new LinearLayout.LayoutParams(0, WRAP, 1);
            if (oneRow) startPosition.setMarginStart(gap);
            startPosition.setMarginEnd(gap);
            startPosition.gravity = Gravity.TOP;
            row.addView(startGroup, startPosition);
            LinearLayout.LayoutParams durationPosition = new LinearLayout.LayoutParams(durationWidth, WRAP);
            durationPosition.gravity = Gravity.TOP;
            row.addView(durationGroup, durationPosition);
        } else {
            row.setOrientation(LinearLayout.VERTICAL);
            row.addView(startGroup, new LinearLayout.LayoutParams(MATCH, WRAP));
            ui.gap(row, CONTROL_GAP_DP);
            row.addView(durationGroup, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        addRow(card, row);
        refreshOptions.add(() -> {
            AppSettings.MuteMode mode = friday ? settings.fridayQuietMode() : settings.effectiveQuietMode(prayer);
            String state = quietModeLabel(mode);
            if (iconSlot.getTag() != mode) {
                iconSlot.removeAllViews();
                iconSlot.addView(ui.quietModeIcon(mode, edit ? Ui.quietModeColor(mode) : SUB, 24),
                        new LinearLayout.LayoutParams(MATCH, MATCH));
                iconSlot.setTag(mode);
            }
            label.setText(state);
            label.setTextColor(edit && mode == AppSettings.MuteMode.VIBRATE ? Ui.quietModeColor(mode) : edit ? INK : SUB);
            modeControl.setContentDescription((friday ? tr("صلاة الجمعة") : tr("الصامت التلقائي")) + " · " + state);
            if (Build.VERSION.SDK_INT >= 30) modeControl.setStateDescription(state);
            styleEnabled(modeControl, edit);
            boolean timingEnabled = edit && mode != AppSettings.MuteMode.OFF;
            styleEnabled(startTitle, timingEnabled);
            styleEnabled(durationTitle, timingEnabled);
            start.setInputEnabled(timingEnabled);
            duration.setInputEnabled(timingEnabled);
        });
    }

    private String quietModeLabel(AppSettings.MuteMode mode) {
        return switch (mode) {
            case OFF -> activity.getString(R.string.compact_normal);
            case VIBRATE -> tr("اهتزاز");
            case SILENT -> tr("صامت");
            case DND -> activity.getString(R.string.prayer_quiet_mode_dnd);
        };
    }

    private TextView numericCaption(String label) {
        TextView title = ui.text(label, 12, SUB, false);
        title.setGravity(Gravity.CENTER);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return title;
    }

    private LinearLayout captionedNumber(NumberControl number, TextView title) {
        LinearLayout group = ui.column();
        group.addView(title, new LinearLayout.LayoutParams(MATCH, WRAP));
        group.addView(number, new LinearLayout.LayoutParams(MATCH, WRAP));
        return group;
    }

    private void renderPrayerAdhan(LinearLayout card, Prayer prayer, boolean edit, BooleanSupplier alerts,
                                    boolean inlineTiming, Runnable changed, List<Runnable> refreshOptions) {
        BooleanSupplier adhanActive = () -> alerts.getAsBoolean()
                && settings.optionFor(prayer, PrayerOption.ADHAN_ENABLED) != 0
                && settings.selectedToneFor(prayer) != AppSettings.Tone.OFF;
        String title = tr("الأذان");
        LinearLayout adhan = ui.row();
        ui.pad(adhan, 0, 5, 5);
        TextView heading = ui.text(title, 15, INK, true);
        heading.setPaddingRelative(ui.dp(8), 0, ui.dp(8), 0);
        adhan.addView(heading);
        String soundTitle = tr("صوت الأذان");
        TextView sound = soundButton(adhanSoundLabel(prayer), soundTitle, edit, () -> chooseAdhanSound(prayer, changed));
        adhan.addView(sound, new LinearLayout.LayoutParams(0, WRAP, 1));
        Switch adhanToggle = rowSwitch(tr("الأذان عند دخول الوقت"), settings.optionFor(prayer, PrayerOption.ADHAN_ENABLED) != 0
                        && settings.selectedToneFor(prayer) != AppSettings.Tone.OFF, edit,
                value -> changePrayerOption(prayer, PrayerOption.ADHAN_ENABLED, value ? 1 : 0, changed));
        adhan.addView(adhanToggle, toggleSize());
        addRow(card, adhan);

        String fadeTitle = activity.getString(R.string.compact_fade);
        LinearLayout fadeRow = ui.row();
        ui.pad(fadeRow, 0, 5, 5);
        TextView fadeLabel = ui.text(activity.getString(R.string.compact_fade_caption), 14, INK, false);
        fadeLabel.setPaddingRelative(ui.dp(8), 0, 0, 0);
        ui.weighted(fadeRow, fadeLabel);
        String seconds = activity.getString(R.string.compact_fade_time);
        NumberControl fadeTime = prayerValue(prayer, "fadeDuration", seconds, settings.fadeDurationFor(prayer),
                AppSettings.MIN_FADE_SECONDS, AppSettings.MAX_FADE_SECONDS, false, edit, inlineTiming,
                value -> settings.setFadeDuration(prayer, value));
        fadeRow.addView(fadeTime, new LinearLayout.LayoutParams(fadeTime.minimumInlineWidth(), WRAP));
        Switch fadeToggle = rowSwitch(fadeTitle, settings.fadeEnabledFor(prayer), edit, value -> {
            settings.setFadeEnabled(prayer, value);
            changed.run();
        });
        fadeRow.addView(fadeToggle, toggleSize());
        addRow(card, fadeRow);

        String volume = tr("مستوى صوت الأذان");
        NumberControl level = prayerValue(prayer, "volume", volume, settings.volumeFor(prayer), 1, 100,
                false, edit, inlineTiming,
                value -> settings.profile(prayer).overrides.put(PrayerOption.VOLUME, value));
        View levelRow = level.withLabel(ui, volume);
        addRow(card, levelRow);
        refreshOptions.add(() -> {
            boolean active = adhanActive.getAsBoolean();
            String selected = adhanSoundLabel(prayer);
            if (!selected.contentEquals(sound.getText())) sound.setText(selected);
            sound.setContentDescription(soundTitle + " · " + selected);
            styleEnabled(sound, alerts.getAsBoolean());
            styleEnabled(adhanToggle, alerts.getAsBoolean());
            styleEnabled(fadeToggle, active);
            styleEnabled(fadeLabel, active);
            fadeTime.setInputEnabled(active && fadeToggle.isChecked());
            level.setInputEnabled(active);
            ((LinearLayout) levelRow).getChildAt(0).setAlpha(active ? 1f : .40f);
        });
    }

    private void renderPrayerCue(LinearLayout card, Prayer prayer, boolean early, boolean edit, BooleanSupplier alerts,
                                 boolean inlineTiming, Runnable changed, List<Runnable> refreshOptions,
                                 Supplier<ZonedDateTime> prayerTime, List<Consumer<ZonedDateTime>> cueTimes) {
        PrayerOption toggleOption = early ? PrayerOption.EARLY_ENABLED : PrayerOption.IQAMA_ENABLED;
        PrayerOption timeOption = early ? PrayerOption.EARLY_MINUTES : PrayerOption.IQAMA_MINUTES;
        String title = early ? tr("التنبيه المبكر") : activity.getString(R.string.iqama_setting_title);
        String soundTitle = activity.getString(early ? R.string.compact_early_sound : R.string.iqama_setting_sound);
        LinearLayout row = ui.row();
        LinearLayout soundColumn = ui.column();
        ui.pad(soundColumn, 8, 8, 8);
        soundColumn.setGravity(Gravity.CENTER_VERTICAL);
        soundColumn.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        LinearLayout name = ui.row();
        name.addView(ui.icon("speaker", ACCENT, 14), new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));
        TextView nameLabel = ui.text(title, 14, INK, true);
        nameLabel.setMaxLines(1);
        nameLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        ui.weighted(name, nameLabel);
        soundColumn.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView display = ui.text("", 12, SUB, false);
        display.setLines(1);
        display.setEllipsize(android.text.TextUtils.TruncateAt.END);
        soundColumn.addView(display, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (edit) ui.action(soundColumn, Color.TRANSPARENT, CONTROL_RADIUS_DP,
                () -> chooseCueSound(prayer, early, soundTitle, changed));

        TextView calculated = ui.number("", 11, SUB);
        calculated.setLines(1);
        soundColumn.addView(calculated, new LinearLayout.LayoutParams(MATCH, WRAP));
        Consumer<ZonedDateTime> cueTime = at -> {
            int offset = early ? settings.earlyOffsetFor(prayer) : settings.iqamaMinutesFor(prayer);
            boolean enabled = early ? settings.earlyEnabledFor(prayer) && offset != 0 : settings.iqamaEnabledFor(prayer);
            calculated.setVisibility(at != null && enabled ? View.VISIBLE : View.INVISIBLE);
            if (at != null && enabled) calculated.setText(activity.time(at.plusMinutes(offset)));
        };
        cueTimes.add(cueTime);
        String minutes = activity.getString(early ? R.string.compact_early_time : R.string.iqama_setting_minutes);
        // Early alerts store a signed lead already. Iqama is a duration.
        int minutesValue = early ? -settings.earlyOffsetFor(prayer) : settings.iqamaMinutesFor(prayer);
        int limit = AppSettings.signedPrayerLimit(timeOption);
        NumberControl number = prayerValue(prayer, timeOption.name(), minutes, minutesValue,
                early ? -limit : 0, limit, early, edit,
                inlineTiming, value -> {
                    settings.profile(prayer).overrides.put(timeOption, value);
                    cueTime.accept(prayerTime.get());
                });
        View minutesControl = number;
        if (early) {
            LinearLayout earlyMinutes = ui.column();
            earlyMinutes.addView(number, new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView direction = number.relativeValueHint(ui, R.string.relative_after_adhan,
                    R.string.relative_early_off_at_zero, R.string.relative_before_adhan);
            direction.setGravity(Gravity.CENTER);
            earlyMinutes.addView(direction, new LinearLayout.LayoutParams(MATCH, WRAP));
            minutesControl = earlyMinutes;
        } else {
            number.setRelativeAccessibility(R.string.relative_before_adhan,
                    R.string.relative_at_adhan, R.string.relative_after_adhan);
        }
        Switch toggle = rowSwitch(title, settings.optionFor(prayer, toggleOption) != 0, edit,
                value -> changePrayerOption(prayer, toggleOption, value ? 1 : 0, changed));
        int sidePadding = soundColumn.getPaddingLeft() + soundColumn.getPaddingRight();
        int titleWidth = (int) Math.ceil(Math.max(
                nameLabel.getPaint().measureText(title) + ui.dp(20),
                display.getPaint().measureText(cueSoundLabel("", early)))) + sidePadding + ui.dp(4);
        titleWidth = Math.max(ui.dp(116), titleWidth);
        boolean stack = settingsWidth() < titleWidth + number.minimumInlineWidth() + ui.dp(TOUCH_TARGET_DP + CONTROL_GAP_DP);
        row.addView(soundColumn, stack ? new LinearLayout.LayoutParams(0, WRAP, 1)
                : new LinearLayout.LayoutParams(titleWidth, WRAP));
        if (!stack) row.addView(minutesControl, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.addView(toggle, toggleSize());
        if (stack) {
            LinearLayout group = ui.column();
            group.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            ui.gap(group, CONTROL_GAP_DP);
            group.addView(minutesControl, new LinearLayout.LayoutParams(MATCH, WRAP));
            addRow(card, group);
        } else addRow(card, row);
        refreshOptions.add(() -> {
            boolean canChange = alerts.getAsBoolean();
            String selected = early ? settings.earlySoundFor(prayer) : settings.iqamaSoundFor(prayer);
            String sound = cueSoundLabel(selected, early);
            if (!sound.contentEquals(display.getText())) display.setText(sound);
            soundColumn.setContentDescription(soundTitle + " · " + sound);
            styleEnabled(soundColumn, canChange);
            styleEnabled(toggle, canChange);
            number.setInputEnabled(canChange && toggle.isChecked());
            cueTime.accept(prayerTime.get());
        });
    }

    private TextView soundButton(String value, String title, boolean edit, Runnable onClick) {
        TextView button = ui.button(value, false, edit ? onClick : null);
        button.setMaxLines(1);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setContentDescription(title + " · " + value);
        button.setEnabled(edit);
        button.setAlpha(edit ? 1f : .40f);
        return button;
    }

    Switch rowSwitch(String title, boolean state, boolean edit, Consumer<Boolean> onChange) {
        Switch toggle = settingsSwitch("", state);
        toggle.setContentDescription(title);
        toggle.setPadding(0, 0, 0, 0);
        toggle.setGravity(Gravity.CENTER);
        toggle.setEnabled(edit);
        toggle.setAlpha(edit ? 1f : .40f);
        if (edit) toggle.setOnCheckedChangeListener((view, checked) -> {
            if (!view.isEnabled()) return;
            onChange.accept(checked);
        });
        return toggle;
    }

    private void styleEnabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : .40f);
    }

    private LinearLayout.LayoutParams toggleSize() {
        int target = ui.dp(TOUCH_TARGET_DP);
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(target, target);
        position.setMarginStart(ui.dp(CONTROL_GAP_DP));
        return position;
    }

    private int settingsWidth() {
        return ui.dp(Math.min(680, activity.getResources().getConfiguration().screenWidthDp) - 2 * PRAYER_DETAILS_INSET);
    }

    private String cueSoundLabel(String sound, boolean early) {
        String key = sound.isEmpty() ? (early ? CueSounds.EARLY_DEFAULT : CueSounds.IQAMA_DEFAULT) : sound;
        CueSounds.Sound bundled = CueSounds.BUILT_IN.get(key);
        return bundled == null ? recordingLabel(sound) : activity.getString(bundled.label());
    }

    private void chooseCueSound(Prayer prayer, boolean early, String title, Runnable changed) {
        if (!canEditPrayerOptions(prayer) || !settings.prayerAlertsEnabledFor(prayer)) return;
        String defaultKey = early ? CueSounds.EARLY_DEFAULT : CueSounds.IQAMA_DEFAULT;
        ArrayList<String> sounds = new ArrayList<>();
        sounds.add("");
        for (String key : CueSounds.BUILT_IN.keySet()) {
            if (!defaultKey.equals(key) && CueSounds.offered(key)) sounds.add(key);
        }
        sounds.addAll(settings.voices.keySet());
        String current = early ? settings.earlySoundFor(prayer) : settings.iqamaSoundFor(prayer);
        if (defaultKey.equals(current)) current = "";
        if (!sounds.contains(current)) sounds.add(current);
        choose(title, sounds.toArray(String[]::new), sounds.indexOf(current), value -> cueSoundLabel(value, early),
                index -> {
                    if (early) settings.selectEarlySound(prayer, sounds.get(index));
                    else settings.selectIqamaSound(prayer, sounds.get(index));
                }, changed);
    }

    private String prayerScheduleSummary(Prayer prayer, LocalDate date, ZonedDateTime at) {
        StringBuilder summary = new StringBuilder(gregorianLabel(date, settings))
                .append("\n").append(L10n.city(settings.city)).append(" · ").append(L10n.method(settings.method));
        if (at == null || prayer == Prayer.SUNRISE) return summary.toString();
        Instant now = Instant.now();
        if (at.toLocalDate().equals(activity.today()) && !at.toInstant().isAfter(now)) {
            long elapsed = Duration.between(at.toInstant(), now).toMinutes();
            summary.append(tr("\nمضى منذ الأذان  ")).append(digits(Long.toString(elapsed))).append(tr(" دقيقة"));
        }
        return summary.toString();
    }

    private String readableNumber(String value) {
        return L10n.english() ? value : "\u2066" + value + "\u2069";
    }

    private void adjustmentRow(LinearLayout card, Prayer prayer, boolean inlineTiming, TextView inlineSave,
                               TextView time, Runnable refreshTime) {
        int current = inlineTiming && directPrayerOffset != null ? directPrayerOffset : settings.prayerOffset(prayer);
        int saved = settings.baselinePrayerOffset(prayer, inlineTiming ? null : draftBaseline);
        int minimum = Math.min(-AppSettings.MAX_PRAYER_OFFSET, saved);
        int maximum = Math.max(AppSettings.MAX_PRAYER_OFFSET, saved);
        String label = tr("تقديم أو تأخير الموعد");
        String key = prayer.name() + ":adhanOffset";
        String[] restored = restoredPrayerNumberDrafts.remove(key);
        NumberControl control = new NumberControl(activity, ui, label, minimum, maximum, current,
                restored == null ? null : restored[0], true);
        boolean editable = !settings.prayersLocked();
        control.setInputEnabled(editable);
        if (editable) {
            control.onValueChanged(updated -> {
                if (settings.prayersLocked()) return;
                if (inlineTiming) {
                    directPrayerOffset = updated == settings.prayerOffset(prayer) ? null : updated;
                    if (inlineSave != null) inlineSave.setVisibility(directPrayerOffset == null ? View.INVISIBLE : View.VISIBLE);
                } else if (settings.setPrayerOffset(prayer, updated, saved)) {
                    markDraftChanged();
                    activity.updateSettingsSave();
                }
                refreshTime.run();
            });
            control.field().addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    validatePrayerNumber(control, minimum, maximum);
                    if (inlineSave != null) inlineSave.setVisibility(control.value() != null
                            && directPrayerOffset != null ? View.VISIBLE : View.INVISIBLE);
                    activity.updateSettingsSave();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            if (restored != null && restored.length >= 4) {
                validatePrayerNumber(control, minimum, maximum);
                control.post(() -> control.restoreSelection(parseNumber(restored, 2, -1), parseNumber(restored, 3, -1)));
            }
        }
        if (inlineSave != null) {
            inlineSave.setVisibility(directPrayerOffset == null || control.value() == null ? View.INVISIBLE : View.VISIBLE);
            inlineSave.setOnClickListener(view -> {
                if (directPrayerOffset == null || control.value() == null || settings.prayersLocked()) return;
                settings.savePrayerOffset(prayer, directPrayerOffset);
                directPrayerOffset = null;
                inlineSave.setVisibility(View.INVISIBLE);
                refreshTime.run();
                activity.refreshSchedule();
                activityToast(activity.getString(R.string.prayer_offset_saved));
            });
        }
        prayerNumberControls.put(key, control);
        String timeLabel = prayer == Prayer.SUNRISE ? tr(prayer.label) : activity.getString(R.string.prayer_adhan_time);
        TextView caption = ui.text(timeLabel, 15, INK, true);
        time.setId(View.generateViewId());
        caption.setLabelFor(time.getId());
        TextView hint = control.relativeValueHint(ui, R.string.compact_before_schedule,
                R.string.compact_at_schedule, R.string.compact_after_schedule);
        hint.setLines(1);
        ui.pad(hint, 8, 0, 3);
        time.setGravity(Gravity.CENTER);
        time.setMaxLines(1);
        time.setAutoSizeTextTypeUniformWithConfiguration(18, (int) Ui.readableSize(25), 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        time.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout row = ui.row();
        ui.pad(row, 6, 3, 0);
        row.addView(caption, new LinearLayout.LayoutParams(WRAP, WRAP));
        ui.weighted(row, time);
        LinearLayout region = ui.column();
        region.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        int captionWidth = (int) Math.ceil(caption.getPaint().measureText(caption.getText().toString()));
        if (settingsWidth() >= captionWidth + control.minimumInlineWidth() + ui.dp(102)) {
            row.addView(control, new LinearLayout.LayoutParams(control.minimumInlineWidth(), WRAP));
        } else region.addView(control, new LinearLayout.LayoutParams(MATCH, WRAP));
        region.addView(hint, new LinearLayout.LayoutParams(MATCH, WRAP));
        addRow(card, region);
    }

    private void prayerSwitch(LinearLayout card, Prayer prayer, PrayerOption field, String label,
                              BooleanSupplier allowed, Runnable changed, List<Runnable> refreshOptions) {
        String title = tr(label);
        boolean enabled = settings.optionFor(prayer, field) != 0;
        Switch control = settingsSwitch(title, enabled);
        control.setOnCheckedChangeListener((view, checked) -> {
            if (!allowed.getAsBoolean()) return;
            changePrayerOption(prayer, field, checked ? 1 : 0, changed);
        });
        refreshOptions.add(() -> styleEnabled(control, allowed.getAsBoolean()));
        addRow(card, control);
    }

    NumberControl prayerValue(Prayer prayer, String field, String title, int value, int low, int high,
                                      boolean signed, boolean edit, boolean inlineTiming, IntConsumer save) {
        String key = prayer.name() + ":" + field;
        String[] restored = restoredPrayerNumberDrafts.remove(key);
        NumberControl control = new NumberControl(activity, ui, title, low, high,
                restored == null ? value : parseNumber(restored, 1, value),
                restored == null ? null : restored[0], signed);
        // Older releases accepted a negative iqama offset. Retain it until this value is edited.
        if (PrayerOption.IQAMA_MINUTES.name().equals(field) && value < 0
                && (restored == null || parseNumber(restored, 1, 0) == value)) {
            control.restoreLegacyValue(value, restored == null || parseNumber(restored, 0, 0) == value);
        }
        control.setInputEnabled(edit);
        if (edit && inlineTiming) {
            control.onValueCommitted(new IntConsumer() {
                private int applied = value;

                @Override public void accept(int updated) {
                    if (updated == applied || !control.isEnabled() || !canEditPrayerOptions(prayer)) return;
                    applied = updated;
                    save.accept(updated);
                    settings.save();
                    activity.refreshSchedule();
                }
            });
        } else if (edit) {
            control.onValueChanged(updated -> {
                if (!control.isEnabled() || !canEditPrayerOptions(prayer)) return;
                save.accept(updated);
                markDraftChanged();
                activity.updateSettingsSave();
            });
        }
        control.field().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                validatePrayerNumber(control, low, high);
                activity.updateSettingsSave();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        prayerNumberControls.put(key, control);
        if (restored != null && restored.length >= 4 && edit) {
            validatePrayerNumber(control, low, high);
            control.post(() -> control.restoreSelection(parseNumber(restored, 2, -1), parseNumber(restored, 3, -1)));
        }
        return control;
    }

    private void validatePrayerNumber(NumberControl control, int low, int high) {
        control.field().setError(control.value() == null ? activity.getString(R.string.prayer_inline_number_range,
                digits(low), digits(high)) : null);
    }

    private int parseNumber(String[] values, int index, int fallback) {
        if (index >= values.length) return fallback;
        try {
            return Integer.parseInt(asciiNumber(values[index]));
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    private void changePrayerOption(Prayer prayer, PrayerOption field, int value, Runnable changed) {
        if (!canEditPrayerOptions(prayer)) return;
        if (field == PrayerOption.ADHAN_ENABLED && value != 0 && settings.selectedToneFor(prayer) == AppSettings.Tone.OFF) {
            settings.selectAdhanSound(prayer, AppSettings.Tone.ADHAN, settings.adhanUriFor(prayer));
        }
        settings.profile(prayer).overrides.put(field, value);
        changed.run();
    }

    private void addRow(LinearLayout card, View row) {
        if (card.getChildCount() != 0) ui.line(card);
        card.addView(row);
    }

    private void option(LinearLayout card, String title, String detail, Runnable action) {
        valueRow(card, title, detail, action == null ? null : ignored -> action.run(), true);
    }

    private void navigation(LinearLayout card, String title, String detail, Runnable action) {
        settingsRow(card, title, detail, "", action);
    }

    private View settingsRow(LinearLayout card, String title, String detail, String indicator, Runnable action) {
        return settingsRow(card, title, detail, indicator, action, true);
    }

    private void prayerOptionRow(LinearLayout card, String title, String detail, Runnable action) {
        valueRow(card, title, detail, action == null ? null : ignored -> action.run(), action != null);
    }

    private TextView valueRow(LinearLayout card, String title, String value, Consumer<TextView> action, boolean enabled) {
        LinearLayout row = ui.row();
        ui.pad(row, 10, 2, 2);
        row.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        row.setEnabled(enabled);
        TextView label = ui.text(title, 14, enabled ? INK : SUB, true);
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1.15f));
        TextView selected = value.isEmpty() ? null : ui.text(value, 13, action == null ? SUB : ACCENT, false);
        if (selected != null) {
            selected.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            selected.setPaddingRelative(ui.dp(6), 0, 0, 0);
            row.addView(selected, new LinearLayout.LayoutParams(0, WRAP, 1));
        }
        if (action != null) ui.action(row, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> action.accept(selected));
        if (action != null || !enabled) {
            row.setContentDescription(value.isEmpty() ? title : title + ". " + value);
            row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            for (int i = 0; i < row.getChildCount(); i++) {
                row.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
        }
        addRow(card, row);
        return selected;
    }

    private View settingsRow(LinearLayout card, String title, String detail, String indicator, Runnable action, boolean enabled) {
        LinearLayout line = ui.row();
        line.setEnabled(enabled);
        ui.pad(line, 11, 5, 5);
        line.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        LinearLayout label = ui.column();
        label.addView(ui.text(title, 15, enabled ? INK : SUB, true));
        if (!detail.isEmpty()) label.addView(ui.text(detail, 12, SUB, false));
        ui.weighted(line, label);
        if (!indicator.isEmpty()) {
            TextView marker = ui.text(indicator, 18, ACCENT, true);
            marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(marker);
        }
        if (action != null) ui.action(line, Color.TRANSPARENT, 8, action);
        if (!enabled) {
            line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            line.setContentDescription(title + ". " + detail);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        addRow(card, line);
        return line;
    }

    private void toggle(LinearLayout card, String label, boolean state, Consumer<Boolean> set) {
        addToggle(card, label, state, value -> {
            set.accept(value);
            markDraftChanged();
            activity.updateSettingsSave();
        });
    }

    private void addToggle(LinearLayout card, String label, boolean state, Consumer<Boolean> set) {
        Switch toggle = settingsSwitch(label, state);
        toggle.setOnCheckedChangeListener((button, value) -> set.accept(value));
        addRow(card, toggle);
    }

    private Switch settingsSwitch(String label, boolean state) {
        Switch toggle = new Switch(activity);
        toggle.setText(label);
        toggle.setTextColor(INK);
        toggle.setTextSize(Ui.readableSize(15));
        toggle.setChecked(state);
        toggle.setMinHeight(ui.dp(TOUCH_TARGET_DP));
        toggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        ui.pad(toggle, 10, 2, 2);
        return toggle;
    }

    void locationMenu() {
        cancelLocation();
        show(new AlertDialog.Builder(activity).setTitle(tr("موقع مواقيت الصلاة"))
            .setItems(new String[]{activity.getString(R.string.location_choose_gps), tr("البحث عن مدينة"), tr("إدخال الإحداثيات يدويًا"),
                    tr("المدن المحفوظة"), tr("حفظ الموقع الحالي")},
                (dialog, selected) -> {
                    if (selected == 0) askForLocation();
                    if (selected == 1) cityPicker();
                    if (selected == 2) manualLocation();
                    if (selected == 3) savedPlaces();
                    if (selected == 4) savePlace();
                }).setNegativeButton(tr("إغلاق"), null).create());
    }

    private void savedPlaces() {
        if (settings.places.isEmpty()) {
            activityToast(tr("احفظ موقعًا أولًا ليظهر هنا"));
            return;
        }
        select("savedPlaces", tr("المدن المحفوظة"), settings.places, place -> place.name + "  ·  " + place.zone, place ->
            show(new AlertDialog.Builder(activity).setTitle(place.name)
                .setPositiveButton(tr("استخدام"), (dialog, action) -> {
                    cancelLocation();
                    setLocation(place.name, place.latitude, place.longitude, ZoneId.of(place.zone));
                }).setNegativeButton(tr("إلغاء"), null)
                .setNeutralButton(tr("إزالة"), (dialog, action) -> {
                    settings.places.remove(place);
                    activity.changed();
                }).create()));
    }

    private void savePlace() {
        String key = "savePlace";
        EditText name = input(draftValue(key, 0, settings.city), tr("اسم الموقع المحفوظ"), InputType.TYPE_CLASS_TEXT);
        LinearLayout form = ui.column();
        ui.pad(form, 18, 5, 7);
        form.addView(name);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(tr("حفظ الموقع الحالي")).setView(form)
            .setPositiveButton(tr("حفظ"), null).setNegativeButton(tr("إلغاء"), null).create();
        trackEditor(key, dialog, () -> new String[]{name.getText().toString()});
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String label = name.getText().toString().trim();
            if (label.isEmpty()) {
                name.setError(tr("أدخل اسمًا للموقع"));
                return;
            }
            settings.places.removeIf(place -> place.name.equals(label));
            settings.places.add(new AppSettings.SavedPlace(label, settings.latitude, settings.longitude, settings.zoneId));
            activity.changed();
            dialog.dismiss();
            activityToast(tr("تم حفظ الموقع"));
        });
    }

    private void cityPicker() {
        select("city", tr("اختيار المدينة"), CityCatalog.CITIES, city -> L10n.city(city.name) + (L10n.english() ? ", " : "، ") + L10n.country(city.country), chosen -> {
            cancelLocation();
            setLocation(chosen.name, chosen.latitude, chosen.longitude, chosen.zone);
        });
    }

    private void calendarChoice() {
        select("hijriCalendar", tr("اختيار التقويم الهجري"), Arrays.asList(HijriEngine.Calendar.values()), L10n::calendar, chosen -> {
            settings.calendar = chosen;
            activity.changed();
        });
    }

    private <T> void select(String key, String title, List<T> items, Function<T, String> label, Consumer<T> choose) {
        LinearLayout content = ui.column();
        ui.pad(content, 14, 4, 4);
        EditText query = input(key == null ? "" : draftValue(key, 0, ""), tr("بحث"), InputType.TYPE_CLASS_TEXT);
        content.addView(query);
        ListView list = new ListView(activity);
        list.setDividerHeight(0);
        int listHeight = Math.min(295, Math.max(100, activity.getResources().getConfiguration().screenHeightDp - 140));
        content.addView(list, new LinearLayout.LayoutParams(MATCH, ui.dp(listHeight)));
        ArrayList<T> visible = new ArrayList<>();
        ArrayAdapter<String> labels = new ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1) {
            @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
                TextView view = (TextView) super.getView(position, recycled, parent);
                view.setLayoutDirection(L10n.layout());
                view.setTextDirection(L10n.direction());
                view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                view.setTextSize(Ui.readableSize(15));
                return view;
            }
        };
        list.setAdapter(labels);
        Consumer<String> filter = search -> {
            String normalized = normalized(search.trim());
            visible.clear();
            labels.setNotifyOnChange(false);
            labels.clear();
            for (T item : items) {
                String display = label.apply(item);
                if (normalized(display).contains(normalized)) {
                    visible.add(item);
                    labels.add(display);
                }
            }
            labels.notifyDataSetChanged();
        };
        filter.accept(query.getText().toString());
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter.accept(s.toString()); }
            @Override public void afterTextChanged(Editable s) {}
        });
        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle(title).setView(content).setNegativeButton(tr("إلغاء"), null).create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            T chosen = visible.get(position);
            dialog.dismiss();
            choose.accept(chosen);
        });
        trackEditor(key, dialog, () -> new String[]{query.getText().toString()});
        show(dialog);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private static String normalized(String value) {
        return value.toLowerCase(Locale.ROOT).replace('أ', 'ا').replace('إ', 'ا')
            .replace('آ', 'ا').replace('ى', 'ي').replace('ة', 'ه').replace("ـ", "");
    }

    private void manualLocation() {
        String key = "manualLocation";
        LinearLayout form = ui.column();
        ui.pad(form, 18, 4, 7);
        EditText name = input(draftValue(key, 0, settings.city), tr("اسم الموقع"), InputType.TYPE_CLASS_TEXT);
        int coordinateType = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        EditText lat = input(draftValue(key, 1, localDecimal(settings.latitude)), tr("خط العرض"), coordinateType);
        EditText lng = input(draftValue(key, 2, localDecimal(settings.longitude)), tr("خط الطول"), coordinateType);
        NumericBounds.attach(lat, -90, 90, false);
        NumericBounds.attach(lng, -180, 180, false);
        lat.setTextDirection(View.TEXT_DIRECTION_LTR);
        lng.setTextDirection(View.TEXT_DIRECTION_LTR);
        form.addView(name);
        form.addView(ui.text(tr("خط العرض"), 13, SUB, true));
        form.addView(lat);
        form.addView(ui.text(tr("خط الطول"), 13, SUB, true));
        form.addView(lng);
        String[] zone = {draftValue(key, 3, settings.zoneId)};
        TextView zoneButton = ui.button(zone[0], false, () -> {});
        zoneButton.setOnClickListener(view -> {
            ArrayList<String> choices = new ArrayList<>(ZoneId.getAvailableZoneIds());
            Collections.sort(choices);
            select(null, tr("المنطقة الزمنية"), choices, item -> item, choice -> {
                zone[0] = choice;
                zoneButton.setText(choice);
            });
        });
        form.addView(ui.text(tr("المنطقة الزمنية"), 13, SUB, true));
        form.addView(zoneButton);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(tr("موقع مخصص")).setView(scrollForm(form))
            .setPositiveButton(tr("حفظ"), null).setNegativeButton(tr("إلغاء"), null).create();
        trackEditor(key, dialog, () -> new String[]{name.getText().toString(), lat.getText().toString(), lng.getText().toString(), zone[0]});
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                double latitude = Double.parseDouble(asciiNumber(lat.getText().toString()));
                double longitude = Double.parseDouble(asciiNumber(lng.getText().toString()));
                if (!Double.isFinite(latitude) || Math.abs(latitude) > 90) {
                    lat.setError(tr("أدخل خط عرض بين −٩٠ و٩٠"));
                    return;
                }
                if (!Double.isFinite(longitude) || Math.abs(longitude) > 180) {
                    lng.setError(tr("أدخل خط طول بين −١٨٠ و١٨٠"));
                    return;
                }
                String city = name.getText().toString().trim();
                cancelLocation();
                setLocation(city.isEmpty() ? tr("موقع مخصص") : city, latitude, longitude, ZoneId.of(zone[0]));
                dialog.dismiss();
            } catch (NumberFormatException | DateTimeException e) {
                lat.setError(tr("تحقق من كتابة الإحداثيات"));
            }
        });
    }

    private void setLocation(String name, double latitude, double longitude, ZoneId zone) {
        settings.city = name;
        settings.latitude = latitude;
        settings.longitude = longitude;
        settings.zoneId = zone.getId();
        activity.changed();
    }

    private boolean hasLocation() {
        return activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void askForLocation() {
        if (hasLocation()) {
            locate();
            return;
        }
        locationPermissionPending = true;
        activity.requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION);
    }

    void onLocationPermissionResult() {
        if (!locationPermissionPending) return;
        locationPermissionPending = false;
        if (hasLocation()) locate();
        else activityToast(tr("يمكنك اختيار المدينة يدويًا"));
    }

    private void locate() {
        if (!hasLocation()) return;
        boolean precise = activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean started = location.start(precise, L10n.locale(), this::useLocation);
        activityToast(activity.getString(started ? R.string.location_finding : R.string.location_service_needed));
    }

    private void useLocation(PrayerLocation.Result result) {
        if (!hasLocation() || activity.isFinishing() || activity.isDestroyed()) return;
        if (result == null) {
            activityToast(activity.getString(R.string.location_wait_over));
            return;
        }
        String area = result.area != null ? result.area : activity.getString(R.string.location_unknown_area);
        setLocation(area, result.latitude, result.longitude, result.zone);
        if (result.area == null) activityToast(activity.getString(R.string.location_area_unavailable));
    }

    void cancelLocation() {
        locationPermissionPending = false;
        location.cancel();
    }

    void exactPermission() {
        if (Build.VERSION.SDK_INT >= 31) openSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true);
    }

    void requestQuietAccess() {
        if (!AlertScheduler.hasQuietPermission(activity)) {
            openSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, false);
        }
    }

    private void openSettings(String action, boolean packageUri) {
        try {
            Intent intent = new Intent(action);
            if (packageUri) intent.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            activityToast(tr("افتح الإعدادات من قائمة النظام"));
        }
    }

    private void pickPrayerAudio(Prayer prayer) {
        if (recordingPending || !canEditPrayerOptions(prayer)) return;
        pendingRecording = prayer;
        recordingPending = true;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*")
                .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            activity.startActivityForResult(intent, AUDIO);
        } catch (ActivityNotFoundException e) {
            recordingPending = false;
            pendingRecording = null;
            activityToast(tr("لا يوجد منتقي ملفات متاح"));
        }
    }

    void importAudio(Uri uri) {
        if (!recordingPending) return;
        Prayer prayer = pendingRecording;
        if (uri == null || !canEditPrayerOptions(prayer)) {
            cancelPrayerAudioSelection();
            return;
        }
        checkingRecording = uri;
        Context context = activity.getApplicationContext();
        var library = SoundLibraryStore.library(context, settings);
        AudioQuotaUi.worker().execute(() -> {
            AudioQuota.Result result = AudioQuota.check(context, library, uri);
            String name = result.allowed() ? SoundLibraryStore.displayName(context, uri) : "";
            activity.runOnUiThread(() -> {
                if (checkingRecording != uri || activity.isFinishing() || activity.isDestroyed()) return;
                cancelPrayerAudioSelection();
                if (!canEditPrayerOptions(prayer)) return;
                if (!SoundLibraryStore.library(context, settings).equals(library) || result.fileBytes() <= 0) {
                    activityToast(activity.getString(R.string.sound_library_import_failed));
                } else if (!result.allowed()) {
                    AudioQuotaUi.showInsufficient(activity, result, this::manageRecordings);
                } else {
                    acceptRecording(prayer, uri, name);
                }
            });
        });
    }

    private void manageRecordings() {
        resolveDraft(() -> {
            beginDraft();
            activity.startActivityForResult(new Intent(activity, SoundLibraryActivity.class)
                    .putExtra(AudioQuotaUi.MANAGE, true), MainActivity.SOUND_LIBRARY);
        });
    }

    void libraryChanged() {
        settings.reload();
        if (hasSettingsDraft()) beginDraft();
    }

    private void acceptRecording(Prayer prayer, Uri uri, String name) {
        try {
            var resolver = activity.getContentResolver();
            boolean known = resolver.getPersistedUriPermissions().stream()
                    .anyMatch(grant -> grant.isReadPermission() && uri.equals(grant.getUri()));
            if (!known) {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (hasSettingsDraft()) draftVoiceGrants.add(uri.toString());
            }
            settings.voices.put(uri.toString(), name);
            applyRecording(prayer, uri.toString());
            activityToast(activity.getString(R.string.prayer_sound_imported));
        } catch (SecurityException e) {
            activityToast(tr("تعذّر حفظ صلاحية الملف. جرّب ملفًا محليًا آخر."));
        }
    }

    private void applyRecording(Prayer prayer, String path) {
        choosePrayerSound(prayer, AppSettings.Tone.ADHAN, path, activity::changed);
    }

    private void choosePrayerSound(Prayer prayer, AppSettings.Tone tone, String path, Runnable changed) {
        if (!canEditPrayerOptions(prayer)) return;
        if (prayer != null && settings.selectedToneFor(prayer) == AppSettings.Tone.OFF) {
            settings.profile(prayer).overrides.put(PrayerOption.ADHAN_ENABLED, 0);
        }
        settings.selectAdhanSound(prayer, tone, path);
        changed.run();
    }

    private void removeVoiceFile(String path) {
        Uri uri = Uri.parse(path);
        if ("content".equals(uri.getScheme())) {
            try {
                activity.getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // Access may already have been revoked.
            }
        } else {
            VoiceDownloads.remove(activity, path);
        }
    }

    private boolean usesVoice(String path) {
        if (settings.voices.containsKey(path) || path.equals(settings.adhanUri)) return true;
        for (Prayer prayer : Prayer.values()) {
            if (path.equals(settings.profile(prayer).recording) || path.equals(settings.iqamaSoundFor(prayer))
                    || path.equals(settings.earlySoundFor(prayer))) return true;
        }
        return false;
    }

    private String adhanSoundLabel(Prayer prayer) {
        AppSettings.Tone tone = settings.selectedToneFor(prayer);
        if (tone == AppSettings.Tone.TAKBIR) return recordingLabel(CueSounds.TAKBIR);
        if (tone != AppSettings.Tone.ADHAN) return tr(tone.label);
        return recordingLabel(settings.adhanUriFor(prayer));
    }

    String recordingLabel(String path) {
        if (path.isEmpty()) return activity.getString(R.string.prayer_sound_bundled);
        CueSounds.Sound bundled = CueSounds.BUILT_IN.get(path);
        return bundled == null ? tr(settings.voices.getOrDefault(path, "صوت مخصص"))
                : activity.getString(bundled.label());
    }

    private record AdhanChoice(AppSettings.Tone tone, String path, String label) {}

    private void chooseAdhanSound(Prayer prayer, Runnable changed) {
        if (!canEditPrayerOptions(prayer) || !settings.prayerAlertsEnabledFor(prayer)) return;
        ArrayList<AdhanChoice> choices = new ArrayList<>();
        AppSettings.Tone currentTone = settings.selectedToneFor(prayer);
        String currentPath = settings.adhanUriFor(prayer);
        choices.add(new AdhanChoice(AppSettings.Tone.ADHAN, "", recordingLabel("")));
        for (var entry : CueSounds.BUILT_IN.entrySet()) {
            if (!CueSounds.offered(entry.getKey()) && !currentPath.equals(entry.getKey())) continue;
            switch (entry.getKey()) {
                case "builtin:ADHAN" -> { }
                case CueSounds.TAKBIR -> choices.add(new AdhanChoice(AppSettings.Tone.TAKBIR, "",
                        activity.getString(entry.getValue().label())));
                case AppSettings.IQAMA_NO_SOUND -> choices.add(new AdhanChoice(AppSettings.Tone.SILENT, "",
                        activity.getString(entry.getValue().label())));
                default -> choices.add(new AdhanChoice(AppSettings.Tone.ADHAN, entry.getKey(),
                        activity.getString(entry.getValue().label())));
            }
        }
        if (currentTone == AppSettings.Tone.SYSTEM) {
            choices.add(new AdhanChoice(currentTone, "", tr(currentTone.label)));
        }
        for (String path : settings.voices.keySet()) {
            choices.add(new AdhanChoice(AppSettings.Tone.ADHAN, path, recordingLabel(path)));
        }
        if (!currentPath.isEmpty() && !settings.voices.containsKey(currentPath)
                && !CueSounds.BUILT_IN.containsKey(currentPath)) {
            choices.add(new AdhanChoice(AppSettings.Tone.ADHAN, currentPath, recordingLabel(currentPath)));
        }
        int selected = -1;
        for (int i = 0; i < choices.size(); i++) {
            AdhanChoice choice = choices.get(i);
            if (currentTone == choice.tone() && (currentTone != AppSettings.Tone.ADHAN
                    || currentPath.equals(choice.path()))) {
                selected = i;
                break;
            }
        }
        choices.add(new AdhanChoice(null, "", activity.getString(R.string.prayer_sound_from_phone)));
        show(new AlertDialog.Builder(activity).setTitle(tr("صوت الأذان")).setSingleChoiceItems(
                choices.stream().map(AdhanChoice::label).toArray(String[]::new), selected, (dialog, index) -> {
                    dialog.dismiss();
                    AdhanChoice choice = choices.get(index);
                    if (choice.tone() == null) pickPrayerAudio(prayer);
                    else choosePrayerSound(prayer, choice.tone(), choice.path(), changed);
                }).setNegativeButton(android.R.string.cancel, null).create());
    }

    private void fixedFridayTime() {
        if (settings.prayersLocked()) return;
        timeEditor("fridayTime", tr("موعد صامت الجمعة"), settings.fridayHour < 0 ? 12 : settings.fridayHour,
            settings.fridayMinute, picker -> {
                if (settings.prayersLocked()) return;
                settings.fridayHour = picker.getHour();
                settings.fridayMinute = picker.getMinute();
            });
    }

    private void timeEditor(String key, String title, int hour, int minute, Consumer<TimePicker> save) {
        TimePicker picker = new TimePicker(activity);
        picker.setIs24HourView(settings.use24Hour);
        picker.setHour(Integer.parseInt(draftValue(key, 0, Integer.toString(hour))));
        picker.setMinute(Integer.parseInt(draftValue(key, 1, Integer.toString(minute))));
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title).setView(scrollForm(picker))
            .setPositiveButton(tr("حفظ"), (ignored, button) -> {
                picker.clearFocus();
                save.accept(picker);
                activity.changed();
            }).setNegativeButton(tr("إلغاء"), null).create();
        trackEditor(key, dialog, () -> {
            picker.clearFocus();
            return new String[]{Integer.toString(picker.getHour()), Integer.toString(picker.getMinute())};
        });
        show(dialog);
    }

    private String percent(int value) {
        return digits(value) + (L10n.english() ? "%" : "٪");
    }

    private void numberSetting(LinearLayout card, String label, int value, int low, int high, boolean enabled,
                               IntConsumer save) {
        numberSetting(card, "setting:" + label, label, value, low, high, enabled, save);
    }

    private NumberControl numberSetting(LinearLayout card, String key, String label, int value, int low, int high, boolean enabled,
                               IntConsumer save) {
        String[] restored = restoredPrayerNumberDrafts.remove(key);
        NumberControl control = new NumberControl(activity, ui, label, low, high,
                restored == null ? value : parseNumber(restored, 1, value), restored == null ? null : restored[0], false);
        control.setInputEnabled(enabled);
        View row = control.withLabel(ui, label);
        if (enabled) {
            control.onValueChanged(entered -> {
                save.accept(entered);
                markDraftChanged();
                activity.updateSettingsSave();
            });
        }
        addRow(card, row);
        prayerNumberControls.put(key, control);
        if (enabled && restored != null && restored.length >= 4) {
            control.post(() -> control.restoreSelection(parseNumber(restored, 2, -1), parseNumber(restored, 3, -1)));
        }
        return control;
    }

    private void customAngles() {
        if (settings.prayersLocked()) return;
        String key = "angles";
        LinearLayout form = ui.column();
        ui.pad(form, 18, 4, 12);
        EditText fajr = angleField(form, tr("زاوية الفجر"), draftValue(key, 0, localDecimal(settings.angles.fajr)));
        EditText isha = angleField(form, tr("زاوية العشاء"), draftValue(key, 1, localDecimal(settings.angles.isha)));
        EditText maghrib = angleField(form, tr("زاوية المغرب"), draftValue(key, 2, localDecimal(settings.angles.maghrib)));
        activity.note(form, tr("أدخل درجات تحت الأفق. اترك المغرب عند ٠ لاستخدام وقت الغروب."));
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(tr("زوايا الحساب المخصص")).setView(scrollForm(form))
            .setPositiveButton(tr("حفظ"), null).setNegativeButton(tr("إلغاء"), null).create();
        trackEditor(key, dialog, () -> new String[]{fajr.getText().toString(), isha.getText().toString(), maghrib.getText().toString()});
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            try {
                settings.angles = new PrayerEngine.Angles(Double.parseDouble(asciiNumber(fajr.getText().toString())),
                    Double.parseDouble(asciiNumber(isha.getText().toString())),
                    Double.parseDouble(asciiNumber(maghrib.getText().toString())));
                dialog.dismiss();
                activity.changed();
            } catch (IllegalArgumentException invalid) {
                maghrib.setError(tr("الفجر والعشاء بين ١ و٣٠°، والمغرب أصغر من العشاء"));
            }
        });
    }

    private EditText angleField(LinearLayout form, String label, String angle) {
        form.addView(ui.text(label, 13, SUB, true));
        EditText field = input(angle, label, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        NumericBounds.attach(field, 0, 30, false);
        field.setContentDescription(label);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        form.addView(field);
        return field;
    }

    private String degrees(double value) {
        return localDecimal(value);
    }

    private String localDecimal(double value) {
        String text = Double.toString(value);
        return digits(L10n.english() ? text : text.replace('.', '٫'));
    }

    private <T> void choose(String title, T[] items, int current, Function<T, String> label, IntConsumer select) {
        choose(title, items, current, label, select, activity::changed);
    }

    private <T> void choose(String title, T[] items, int current, Function<T, String> label, IntConsumer select,
                            Runnable changed) {
        String[] labels = new String[items.length];
        for (int i = 0; i < items.length; i++) labels[i] = label.apply(items[i]);
        show(new AlertDialog.Builder(activity).setTitle(title)
            .setSingleChoiceItems(labels, current, (dialog, selection) -> {
                dialog.dismiss();
                select.accept(selection);
                changed.run();
            }).setNegativeButton(tr("إلغاء"), null).create());
    }

    private EditText input(String value, String hint, int type) {
        EditText view = new EditText(activity);
        view.setSingleLine();
        boolean numeric = (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER;
        view.setInputType(type);
        if (numeric) {
            String signs = (type & InputType.TYPE_NUMBER_FLAG_SIGNED) == 0 ? "" : "+-−";
            String separator = (type & InputType.TYPE_NUMBER_FLAG_DECIMAL) == 0 ? "" : ".٫";
            view.setKeyListener(DigitsKeyListener.getInstance(DisplayFormat.numericKeyCharacters() + signs + separator));
            view.setRawInputType(type);
        }
        view.setText(value);
        view.setHint(hint);
        if (numeric) Ui.numericInput(view, 19);
        else view.setTextSize(Ui.readableSize(15));
        view.setTextColor(INK);
        view.setHintTextColor(SUB);
        ui.field(view);
        return view;
    }

    private ScrollView scrollForm(View form) {
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(form);
        return scroll;
    }

    private String signed(int value) {
        return digits(Integer.toString(value)).replace('-', '−');
    }

    private void renderAbout(LinearLayout body) {
        try {
            String version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
            if (version != null) activity.note(body, tr("الإصدار") + " " + readableNumber(DisplayFormat.releaseLabel(version)));
        } catch (PackageManager.NameNotFoundException ignored) {
            // The app information can still be shown without the installed version.
        }
        ui.gap(body, 14);
        LinearLayout updates = settingsGroup(body, R.string.settings_group_updates);
        LinearLayout.LayoutParams updateSize = new LinearLayout.LayoutParams(MATCH, WRAP);
        updateSize.setMargins(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(6));
        updates.addView(ui.updateButton(activity.getString(R.string.update_check), this::checkForUpdates), updateSize);
        addToggle(updates, activity.getString(R.string.update_release_toggle), AutoUpdateJob.alertsEnabled(activity),
                releaseActions::setReleaseAlerts);
        TextView releaseDetail = ui.text(activity.getString(R.string.update_release_detail), 12, SUB, false);
        ui.pad(releaseDetail, 13, 0, 10);
        updates.addView(releaseDetail);
        addToggle(updates, activity.getString(R.string.update_auto_toggle), AutoUpdateJob.enabled(activity),
                releaseActions::setAutomatic);
        TextView updateDetail = ui.text(activity.getString(R.string.update_auto_detail), 12, SUB, false);
        ui.pad(updateDetail, 13, 0, 10);
        updates.addView(updateDetail);
        ui.gap(body, 16);
        LinearLayout sharing = settingsGroup(body, R.string.settings_group_sharing);
        navigation(sharing, activity.getString(R.string.share_app), "", releaseActions::share);
        navigation(sharing, activity.getString(R.string.source_code_github), "", releaseActions::openSource);
        ui.gap(body, 16);
        activity.note(body, tr("تُحسب المواقيت والتواريخ على جهازك. يعتمد التقويم السعودي على بيانات أم القرى. التقويمات المحلية المحسوبة قد تختلف عن إعلان الرؤية."));
        activity.note(body, activity.getString(R.string.sound_recording_defaults_credit));
    }

    void checkForUpdates() { releaseActions.checkUpdate(); }
    void resumeUpdates() {
        for (Runnable refresh : refreshAlertPermissions) refresh.run();
        releaseActions.resumeInstall();
    }
    void pauseUpdates() { releaseActions.pauseInstall(); }

    private void activityToast(String message) {
        activity.toast(message);
    }

    void show(AlertDialog dialog) {
        openDialogs.add(dialog);
        dialog.setOnDismissListener(ignored -> {
            openDialogs.remove(dialog);
            if (activeEditor == dialog) {
                activeEditor = null;
                editorKey = null;
                editorValues = null;
            }
        });
        ui.showDialog(dialog);
    }

    private void addPageAction(LinearLayout page, String label, Runnable action) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(WRAP, WRAP);
        size.gravity = Gravity.START;
        page.addView(ui.quietButton(label, action), size);
    }
}
