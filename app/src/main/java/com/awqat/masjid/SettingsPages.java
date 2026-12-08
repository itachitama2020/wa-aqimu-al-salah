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
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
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
import java.lang.ref.WeakReference;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import com.awqat.masjid.AppSettings.PrayerOption;
import com.awqat.masjid.PrayerEngine.Prayer;

final class SettingsPages {
    private final MainActivity activity;
    private final Ui ui;
    private final AppSettings settings;
    private final ReleaseActions releaseActions;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final PrayerLocation location;
    private boolean locationPermissionPending;
    private View quietHeading;
    private int soundSelection;
    private final List<AlertDialog> openDialogs = new ArrayList<>();
    private enum Section { PRAYERS, NOTIFICATIONS, LOCATION, CALENDAR, APPEARANCE, BACKUP, ABOUT }
    private Section section;
    private Bundle draftBaseline;
    private boolean draftDirty;
    private final ArrayList<String> draftVoiceRemovals = new ArrayList<>();
    private final ArrayList<String> draftVoiceGrants = new ArrayList<>();
    private boolean generalPage;
    private Prayer prayerPage;
    private enum PrayerGroup { ADHAN, ALERTS }
    private final java.util.EnumSet<PrayerGroup> prayerGroups = java.util.EnumSet.noneOf(PrayerGroup.class);
    private enum VoiceList { MANAGE, SAVED, DOWNLOAD }
    private String inlinePrayerOption;
    private VoiceList voiceList;
    private String voiceToRemove;
    private View inlinePrayerStart;
    private final Map<String, NumberControl> prayerNumberControls = new HashMap<>();
    private final Map<String, String[]> restoredPrayerNumberDrafts = new HashMap<>();
    private final Map<String, Integer> directPrayerNumberDrafts = new HashMap<>();
    private Integer directPrayerOffset;
    private String editorKey;
    private Supplier<String[]> editorValues;
    private AlertDialog activeEditor;
    private String restoredKey;
    private String[] restoredValues;
    private Prayer pendingRecording;
    private boolean recordingPending;

    SettingsPages(MainActivity activity) {
        this.activity = activity;
        ui = activity.ui;
        settings = activity.settings;
        releaseActions = new ReleaseActions(activity, this::show);
        location = new PrayerLocation(activity);
    }

    void saveState(Bundle state) {
        if (directPrayerOffset != null) state.putInt("directPrayerOffset", directPrayerOffset);
        state.putBoolean("settingsGeneralPage", generalPage);
        ArrayList<String> groups = new ArrayList<>();
        for (PrayerGroup group : prayerGroups) groups.add(group.name());
        state.putStringArrayList("prayerGroups", groups);
        state.putString("inlinePrayerOption", inlinePrayerOption);
        if (!draftVoiceGrants.isEmpty()) state.putStringArrayList("draftVoiceGrants", new ArrayList<>(draftVoiceGrants));
        if (voiceList != null) state.putString("prayerVoiceList", voiceList.name());
        Bundle prayerNumbers = new Bundle();
        for (Map.Entry<String, NumberControl> entry : prayerNumberControls.entrySet()) {
            NumberControl control = entry.getValue();
            EditText field = control.field();
            prayerNumbers.putStringArray(entry.getKey(), new String[]{control.text(),
                    Integer.toString(control.sliderValue()),
                    Integer.toString(field.hasFocus() ? field.getSelectionStart() : -1),
                    Integer.toString(field.hasFocus() ? field.getSelectionEnd() : -1)});
        }
        state.putBundle("settingsPrayerNumberDrafts", prayerNumbers);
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
            state.putStringArrayList("settingsDraftVoiceRemovals", new ArrayList<>(draftVoiceRemovals));
        }
        if (prayerPage != null) state.putString("settingsPrayerPage", prayerPage.name());
        if (pendingRecording != null) state.putString("settingsPendingRecording", pendingRecording.name());
        state.putBoolean("settingsRecordingPending", recordingPending);
        if (editorKey != null && activeEditor != null && activeEditor.isShowing()) {
            state.putString("settingsEditor", editorKey);
            state.putStringArray("settingsEditorValues", editorValues.get());
        }
    }

    void restoreState(Bundle state) {
        if (state.containsKey("directPrayerOffset")) directPrayerOffset = state.getInt("directPrayerOffset");
        generalPage = state.getBoolean("settingsGeneralPage");
        ArrayList<String> groups = state.getStringArrayList("prayerGroups");
        if (groups != null) for (PrayerGroup group : PrayerGroup.values()) {
            if (groups.contains(group.name())) prayerGroups.add(group);
        }
        inlinePrayerOption = state.getString("inlinePrayerOption");
        Bundle prayerNumbers = state.getBundle("settingsPrayerNumberDrafts");
        if (prayerNumbers != null) for (String key : prayerNumbers.keySet()) {
            String[] values = prayerNumbers.getStringArray(key);
            if (values != null) restoredPrayerNumberDrafts.put(key, values);
        }
        voiceList = AppSettings.readEnum(VoiceList.class, state.getString("prayerVoiceList", ""), null);
        locationPermissionPending = state.getBoolean("settingsLocationPermissionPending");
        String savedSection = state.getString("settingsSection");
        if (savedSection != null) section = AppSettings.readEnum(Section.class, savedSection, null);
        else if (state.getBoolean("settingsNotificationPage")) section = Section.NOTIFICATIONS;
        else if (state.getBoolean("settingsBackupPage")) section = Section.BACKUP;
        prayerPage = readPrayer(state.getString("settingsPrayerPage", "all"));
        if (section == null && (generalPage || prayerPage != null)) section = Section.PRAYERS;
        if (section != null) beginDraft();
        Bundle draft = state.getBundle("settingsDraft");
        Bundle baseline = state.getBundle("settingsBaseline");
        if (draft != null && baseline != null && draftBaseline != null) {
            Bundle restored = settings.snapshot();
            restored.putAll(draft);
            settings.restoreSnapshot(restored);
            draftBaseline.putAll(baseline);
            draftDirty = true;
            ArrayList<String> removals = state.getStringArrayList("settingsDraftVoiceRemovals");
            if (removals != null) draftVoiceRemovals.addAll(removals);
        }
        pendingRecording = readPrayer(state.getString("settingsPendingRecording", "all"));
        ArrayList<String> voiceGrants = state.getStringArrayList("draftVoiceGrants");
        if (voiceGrants != null) draftVoiceGrants.addAll(voiceGrants);
        recordingPending = state.getBoolean("settingsRecordingPending");
        restoredKey = state.getString("settingsEditor");
        restoredValues = state.getStringArray("settingsEditorValues");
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
        prayerNumberControls.clear();
        if (generalPage || prayerPage != null) {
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
        LinearLayout alerts = settingsGroup(page, R.string.settings_group_alerts);
        navigation(alerts, tr("الأذان والتنبيه المبكر والإقامة"),
                activity.getString(R.string.settings_alerts_prayers_summary), () -> openPrayerSettings(null));
        navigation(alerts, tr("التذكيرات"), activity.getString(R.string.settings_alerts_reminders_summary),
                () -> activity.openTab(2));
        toggle(alerts, tr("تنبيه السحور"), settings.suhoorAlarm, value -> settings.suhoorAlarm = value);
        numberSetting(alerts, tr("دقائق قبل الفجر"), settings.suhoorMinutes, 1, 180, true,
                value -> settings.suhoorMinutes = value);

        ui.gap(page, 8);
        LinearLayout quiet = settingsGroup(page, R.string.settings_panel_quiet);
        quietHeading = quiet;
        renderQuiet(quiet);

        ui.gap(page, 8);
        LinearLayout permissions = settingsGroup(page, R.string.settings_panel_permissions);
        renderNotificationPermissions(permissions);
    }

    private void disclosureRow(LinearLayout card, String title, String detail, boolean expanded, Runnable toggle) {
        LinearLayout row = (LinearLayout) settingsRow(card, title, detail, "", null);
        ImageView chevron = new ImageView(activity);
        chevron.setImageResource(R.drawable.ic_chevron_down);
        chevron.setColorFilter(expanded ? ACCENT : SUB);
        chevron.setRotation(expanded ? 180 : 0);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chevron, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
        row.setContentDescription(detail.isEmpty() ? title : title + ". " + detail);
        row.getChildAt(0).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 30) {
            row.setStateDescription(activity.getString(expanded
                    ? R.string.settings_panel_expanded : R.string.settings_panel_collapsed));
        }
        ui.action(row, expanded ? SOFT : Color.TRANSPARENT, CONTROL_RADIUS_DP, toggle);
    }

    private void renderNotificationPermissions(LinearLayout notifications) {
        option(notifications, tr("إشعارات Android"), activity.notificationsAllowed() ? tr("مسموح") : tr("مطلوب لإظهار التنبيهات"),
                activity::requestNotifications);
        String exactStatus = AlertScheduler.hasExactPermission(activity) ? tr("مسموح")
                : activity.getString(R.string.settings_exact_permissions_hint);
        option(notifications, tr("التنبيه الدقيق"), exactStatus, Build.VERSION.SDK_INT >= 31 ? this::exactPermission : null);
        NotificationManager manager = activity.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 34 && manager != null) {
            option(notifications, tr("السماح بعرض شاشة الأذان"), manager.canUseFullScreenIntent() ? tr("مسموح")
                    : activity.getString(R.string.settings_fullscreen_permissions_hint),
                () -> openSettings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true));
        }
    }

    private void renderNextPrayerStatus(LinearLayout status) {
        toggle(status, activity.getString(R.string.settings_status_show), settings.ongoingPrayer, value -> settings.ongoingPrayer = value);
        toggle(status, activity.getString(R.string.settings_other_notifications), settings.otherNotifications,
                value -> settings.otherNotifications = value);
        activity.note(status, activity.getString(R.string.settings_other_notifications_scope));
        if (settings.ongoingPrayer) {
            toggle(status, activity.getString(R.string.settings_status_on_lock_screen), settings.ongoingOnLockScreen,
                    value -> settings.ongoingOnLockScreen = value);
        }
        option(status, activity.getString(R.string.settings_status_channel), activity.getString(R.string.settings_status_channel_detail),
                this::openStatusChannel);
    }

    private void renderQuiet(LinearLayout quiet) {
        boolean locked = settings.prayersLocked();
        if (locked) activity.note(quiet, activity.getString(R.string.prayer_lock_read_only));
        option(quiet, activity.getString(R.string.prayer_quiet_permission_title), AlertScheduler.hasQuietPermission(activity) ? tr("مسموح") : tr("فعّلها ليعمل الصامت تلقائيًا"),
            this::quietPermission);
        quietSoundOption(quiet, true);
        quietSoundOption(quiet, false);
        navigation(quiet, tr("صامت الصلوات اليومية"), activity.getString(R.string.settings_quiet_prayers_summary),
            () -> openPrayerSettings(null));
        quietToggle(quiet, tr("صلاة الجمعة"), settings.quietFriday, flag -> settings.quietFriday = flag);
        quietToggle(quiet, tr("مع وقت صلاة الظهر"), settings.fridayHour < 0, sameTime -> {
            settings.fridayHour = sameTime ? -1 : 12;
            if (!sameTime) settings.fridayMinute = 0;
        });
        if (settings.fridayHour >= 0) {
            prayerOptionRow(quiet, tr("موعد صامت الجمعة"), activity.clockTime(settings.fridayHour, settings.fridayMinute),
                    locked ? null : this::fixedFridayTime);
        }
        fridayDurationRow(quiet, true);
        fridayDurationRow(quiet, false);
        quietToggle(quiet, tr("التراويح في رمضان"), settings.quietTarawih, flag -> settings.quietTarawih = flag);
        numberSetting(quiet, tr("بداية التراويح"), settings.tarawihDelayMinutes, 0, 180, !locked,
                value -> settings.tarawihDelayMinutes = value);
        numberSetting(quiet, tr("بدء الصامت قبل التراويح"), settings.tarawihQuietBeforeMinutes, 0, 120, !locked,
                value -> settings.tarawihQuietBeforeMinutes = value);
        numberSetting(quiet, tr("مدة صامت التراويح"), settings.tarawihDurationMinutes, 1, 240, !locked,
                value -> settings.tarawihDurationMinutes = value);
    }

    private void quietSoundOption(LinearLayout parent, boolean starting) {
        AppSettings.ReminderSound selected = starting ? settings.quietStartSound : settings.quietEndSound;
        String title = activity.getString(starting ? R.string.settings_quiet_sound_start : R.string.settings_quiet_sound_end);
        String value = ReminderSoundPicker.label(activity, selected, "");
        if (settings.prayersLocked()) prayerOptionRow(parent, title,
                value + " · " + activity.getString(R.string.prayer_state_locked), null);
        else option(parent, title, value, () -> chooseQuietSound(starting));
    }

    private void chooseQuietSound(boolean starting) {
        AppSettings.ReminderSound[] sounds = {
                AppSettings.ReminderSound.DEFAULT,
                AppSettings.ReminderSound.SINGLE_CLICK_ALT,
                AppSettings.ReminderSound.DOUBLE_CLICK,
                AppSettings.ReminderSound.DOUBLE_CLICK_ALT,
                AppSettings.ReminderSound.BIRD_SHARP,
                AppSettings.ReminderSound.BIRD_SOFT,
                AppSettings.ReminderSound.CANARY,
                AppSettings.ReminderSound.BIRDS_WATER,
                AppSettings.ReminderSound.SILENT
        };
        AppSettings.ReminderSound selected = starting ? settings.quietStartSound : settings.quietEndSound;
        String[] labels = new String[sounds.length];
        int checked = 0;
        for (int i = 0; i < sounds.length; i++) {
            labels[i] = ReminderSoundPicker.label(activity, sounds[i], "");
            if (sounds[i] == selected) checked = i;
        }
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(starting ? R.string.settings_quiet_sound_start : R.string.settings_quiet_sound_end)
                .setMessage(R.string.settings_sound_choose_hint)
                .setSingleChoiceItems(labels, checked, (choice, which) -> {
                    if (settings.prayersLocked()) return;
                    if (starting) settings.quietStartSound = sounds[which];
                    else settings.quietEndSound = sounds[which];
                    choice.dismiss();
                    activity.changed();
                    AdhanService.previewQuietSound(activity, sounds[which]);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
    }

    private void quietToggle(LinearLayout card, String label, boolean state, Consumer<Boolean> set) {
        if (settings.prayersLocked()) prayerOptionRow(card, label, enabledLabel(state), null);
        else toggle(card, label, state, value -> {
            if (!settings.prayersLocked()) set.accept(value);
        });
    }

    void openNotificationSettings(Runnable afterOpen) {
        if (section == Section.NOTIFICATIONS && !generalPage && prayerPage == null) {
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
            generalPage = false;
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

    boolean hasOpenSection() {
        return section != null;
    }

    boolean hasPrayerPage() {
        return section == Section.PRAYERS || generalPage || prayerPage != null;
    }

    boolean canSaveSection() {
        if (!hasUnsavedChanges()) return false;
        for (NumberControl control : prayerNumberControls.values()) {
            if (control.value() == null) return false;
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
        for (String path : draftVoiceRemovals) {
            if (!usesVoice(path)) removeVoiceFile(path);
        }
        draftVoiceRemovals.clear();
        draftVoiceGrants.clear();
        draftDirty = false;
        beginDraft();
        activity.applySavedSection();
        activityToast(activity.getString(R.string.settings_saved));
    }

    void leaveSettings(Runnable leave) {
        resolveDraft(() -> {
            if (section == Section.BACKUP) activity.backupPage.cancelPendingRestore();
            section = null;
            generalPage = false;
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
        resetPrayerGroups();
        directPrayerNumberDrafts.clear();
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
        resetPrayerGroups();
        draftBaseline = null;
        draftDirty = false;
        draftVoiceRemovals.clear();
        for (String path : draftVoiceGrants) {
            if (!usesVoice(path)) removeVoiceFile(path);
        }
        draftVoiceGrants.clear();
    }

    private void cancelPrayerAudioSelection() {
        soundSelection++;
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
            if (generalPage || prayerPage != null) {
                generalPage = false;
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
        prayerPageHeading(page, tr("إعدادات الصلوات"), tr("رجوع إلى الإعدادات"), this::goBack);
        boolean locked = settings.prayersLocked();
        if (locked) activity.note(page, activity.getString(R.string.prayer_lock_read_only));
        LinearLayout mode = ui.row();
        mode.setGravity(Gravity.TOP);
        mode.setContentDescription(activity.getString(R.string.prayer_settings_mode_heading));
        mode.addView(prayerMode(false, activity.getString(R.string.prayer_shared_mode), locked),
                new LinearLayout.LayoutParams(0, MATCH, 1));
        mode.addView(prayerMode(true, tr("إعدادات مخصصة"), locked),
                new LinearLayout.LayoutParams(0, MATCH, 1));
        page.addView(mode);
        ui.gap(page, 12);
        LinearLayout individual = ui.card(page);
        navigation(individual, tr("كل الصلوات"), "", () -> openPrayerSettings(null));
        java.util.Map<Prayer, ZonedDateTime> times = settings.prayerTimes(activity.today());
        for (Prayer prayer : Prayer.values()) {
            if (prayer == Prayer.SUNRISE) continue;
            boolean custom = settings.customPrayerSettings && settings.profile(prayer).customized();
            String status = "";
            if (settings.hasQuickQuietOverride(prayer)) {
                status = activity.getString(settings.quietFor(prayer)
                        ? R.string.prayer_quiet_shortcut_on : R.string.prayer_quiet_shortcut_off);
            }
            prayerDirectoryRow(individual, prayer, activity.time(times.get(prayer)), status, custom);
        }
    }

    private void prayerDirectoryRow(LinearLayout card, Prayer prayer, String time, String status, boolean custom) {
        LinearLayout row = ui.row();
        ui.pad(row, 13, 6, 6);
        row.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        LinearLayout label = ui.column();
        label.addView(ui.text(tr(prayer.label), 15, INK, true));
        if (!status.isEmpty()) label.addView(ui.text(status, 12, SUB, false));
        ui.weighted(row, label);
        TextView clock = ui.number(time, 15, SUB);
        clock.setPaddingRelative(ui.dp(6), 0, ui.dp(7), 0);
        row.addView(clock);
        if (custom) row.addView(ui.icon("check", ACCENT, 17));
        else {
            View arrow = ui.icon("back", SUB, 17);
            if (L10n.layout() == View.LAYOUT_DIRECTION_LTR) arrow.setScaleX(-1);
            row.addView(arrow);
        }
        row.setContentDescription(tr(prayer.label) + " · " + time
                + (custom ? " · " + tr("مخصصة") : "") + (status.isEmpty() ? "" : " · " + status));
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        clock.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ui.action(row, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> openPrayerSettings(prayer));
        addRow(card, row);
    }

    private View prayerMode(boolean custom, String title, boolean locked) {
        TextView control = ui.button(title, settings.customPrayerSettings == custom,
                locked ? null : () -> setPrayerSettingsMode(custom));
        control.setSelected(settings.customPrayerSettings == custom);
        control.setEnabled(!locked);
        if (Build.VERSION.SDK_INT >= 30) control.setStateDescription(tr(control.isSelected() ? "محدد" : "غير محدد"));
        return control;
    }

    private void setPrayerSettingsMode(boolean custom) {
        if (settings.prayersLocked() || settings.customPrayerSettings == custom) return;
        settings.customPrayerSettings = custom;
        activity.changed();
    }

    private void openPrayerSettings(Prayer prayer) {
        resolveDraft(() -> {
            generalPage = prayer == null;
            prayerPage = prayer;
            resetPrayerGroups();
            beginDraft();
            activity.render(true);
        });
    }

    void resetPrayerGroups() {
        prayerGroups.clear();
        closeInlinePrayerOption();
    }

    private LinearLayout prayerGroup(LinearLayout page, PrayerGroup group, String title) {
        TextView heading = ui.text(title, 17, INK, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        ui.pad(heading, 12, 13, 5);
        addRow(page, heading);
        return page;
    }

    private boolean canEditPrayerOptions(Prayer prayer) {
        return !settings.prayersLocked() && (prayer == null || settings.customPrayerSettings);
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
            if (settings.prayersLocked()) soundSelection++;
            activity.render(false);
        });
        return control;
    }

    void renderPrayerSettings(LinearLayout page, Prayer prayer, LocalDate date, String backLabel, Runnable back,
                              boolean inlineTiming) {
        inlinePrayerStart = null;
        prayerNumberControls.clear();
        boolean general = prayer == null;
        boolean edit = canEditPrayerOptions(prayer);
        prayerPageHeading(page, general ? tr("كل الصلوات") : tr(prayer.label), backLabel, back);
        if (settings.prayersLocked()) activity.note(page, activity.getString(R.string.prayer_lock_read_only));
        else if (!general && !edit) activity.note(page, activity.getString(R.string.prayer_settings_inherited_summary));
        if (!general && !date.equals(activity.today())) {
            activity.note(page, activity.getString(R.string.prayer_offset_all_days));
        }

        LinearLayout timing = ui.card(page);
        TextView scheduleSummary = general ? null : ui.text("", 13, SUB, false);
        TextView centeredTime = general ? null : ui.number("", 18, INK);
        Runnable showTime = () -> {
            if (scheduleSummary == null) return;
            ZonedDateTime at = settings.prayerTimes(date).get(prayer);
            if (inlineTiming && at != null && directPrayerOffset != null) {
                at = at.plusMinutes((long) directPrayerOffset - settings.prayerOffset(prayer));
            }
            scheduleSummary.setText(prayerScheduleSummary(prayer, date, at));
            centeredTime.setText(at == null ? "—" : activity.time(at));
        };
        TextView inlineSave = inlineTiming && !settings.prayersLocked() ?
                ui.button(activity.getString(R.string.settings_save), true, null) : null;
        adjustmentRow(timing, prayer, inlineTiming, inlineSave, showTime);
        if (centeredTime != null) {
            LinearLayout moment = ui.column();
            ui.pad(moment, 13, 7, 6);
            TextView caption = ui.text(activity.getString(R.string.prayer_adhan_time), 13, SUB, false);
            caption.setGravity(Gravity.CENTER);
            moment.addView(caption, new LinearLayout.LayoutParams(MATCH, WRAP));
            centeredTime.setGravity(Gravity.CENTER);
            centeredTime.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            moment.addView(centeredTime, new LinearLayout.LayoutParams(MATCH, WRAP));
            if (inlineSave != null) {
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(WRAP, WRAP);
                size.gravity = Gravity.CENTER_HORIZONTAL;
                size.topMargin = ui.dp(6);
                inlineSave.setMinimumWidth(ui.dp(96));
                moment.addView(inlineSave, size);
            }
            addRow(timing, moment);
        }
        showTime.run();
        if (scheduleSummary != null) {
            ui.pad(scheduleSummary, 13, 8, 11);
            addRow(timing, scheduleSummary);
        }
        if (general) {
            sunriseOffsetRow(timing, edit);
        }
        ui.gap(page, 10);
        LinearLayout options = ui.card(page);
        booleanOption(options, prayer, PrayerOption.ALERTS_ENABLED,
                prayer == null ? "تنبيهات الصلوات" : "تنبيهات هذه الصلاة", edit);
        ui.line(options);
        renderPrayerQuiet(options, prayer, edit, inlineTiming);
        LinearLayout adhan = prayerGroup(options, PrayerGroup.ADHAN, tr("الأذان"));
        renderPrayerAdhan(adhan, prayer, edit, inlineTiming);

        LinearLayout alerts = prayerGroup(options, PrayerGroup.ALERTS, tr("التنبيه المبكر والإقامة"));
        booleanOption(alerts, prayer, PrayerOption.EARLY_ENABLED, "تنبيه قبل الصلاة", edit);
        prayerNumberRow(alerts, prayer, PrayerOption.EARLY_MINUTES, "تنبيه قبل الأذان بدقائق", edit, inlineTiming);
        booleanOption(alerts, prayer, PrayerOption.IQAMA_ENABLED, "تنبيه الإقامة", edit);
        prayerNumberRow(alerts, prayer, PrayerOption.IQAMA_MINUTES, "الإقامة بعد الأذان بدقائق", edit, inlineTiming);

    }

    private void prayerPageHeading(LinearLayout page, String title, String backLabel, Runnable back) {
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
        page.addView(heading);
        ui.gap(page, 6);
    }

    private void renderPrayerQuiet(LinearLayout card, Prayer prayer, boolean edit, boolean inlineTiming) {
        AppSettings.MuteMode selected = prayer == null
                ? settings.globalQuietMode() : settings.effectiveQuietMode(prayer);
        LinearLayout modeRow = ui.row();
        ui.pad(modeRow, 10, 1, 1);
        ui.weighted(modeRow, ui.text(tr("الصامت التلقائي"), 15, INK, true));
        int iconColor = Ui.quietModeColor(selected);
        TextView modeLabel = ui.text(quietModeLabel(selected), 13, iconColor, false);
        modeLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        modeRow.addView(modeLabel, new LinearLayout.LayoutParams(WRAP, WRAP));
        boolean individualQuiet = prayer != null && (settings.hasPrayerQuietModeOverride(prayer)
                || settings.hasQuickQuietOverride(prayer));
        String source = prayer != null && !individualQuiet
                ? " · " + activity.getString(R.string.prayer_uses_shared) : "";
        View modeIcon = ui.quietModeIcon(selected, iconColor, 28);
        modeIcon.setContentDescription(tr("الصامت التلقائي") + " · " + quietModeLabel(selected) + source);
        modeIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (Build.VERSION.SDK_INT >= 30) modeIcon.setStateDescription(quietModeLabel(selected));
        modeIcon.setEnabled(edit);
        modeIcon.setAlpha(edit ? 1f : .55f);
        if (edit) ui.action(modeIcon, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> {
            if (!canEditPrayerOptions(prayer)) return;
            AppSettings.MuteMode current = prayer == null
                    ? settings.globalQuietMode() : settings.effectiveQuietMode(prayer);
            AppSettings.MuteMode next = nextQuietMode(current);
            if (prayer == null) settings.setGlobalQuietMode(next);
            else settings.setPrayerQuietMode(prayer, next);
            activity.changed();
        });
        modeRow.addView(modeIcon, new LinearLayout.LayoutParams(ui.dp(TOUCH_TARGET_DP), ui.dp(TOUCH_TARGET_DP)));
        addRow(card, modeRow);
        if (edit && individualQuiet) {
            addInheritanceAction(card, tr("الصامت التلقائي"), () -> {
                if (!canEditPrayerOptions(prayer)) return;
                settings.clearPrayerQuietMode(prayer);
                activity.changed();
            });
        }

        prayerNumberRow(card, prayer, PrayerOption.QUIET_BEFORE, "بدء الصامت قبل الأذان بدقائق", edit, inlineTiming);
        prayerNumberRow(card, prayer, PrayerOption.QUIET_AFTER, "إنهاء الصامت بعد الأذان بدقائق", edit, inlineTiming);
        if (edit && selected != AppSettings.MuteMode.OFF && !AlertScheduler.hasQuietPermission(activity)) {
            option(card, activity.getString(R.string.prayer_quiet_permission_title), "", this::quietPermission);
        }
    }

    private AppSettings.MuteMode nextQuietMode(AppSettings.MuteMode current) {
        return switch (current) {
            case OFF -> AppSettings.MuteMode.VIBRATE;
            case VIBRATE -> AppSettings.MuteMode.SILENT;
            case SILENT -> AppSettings.MuteMode.OFF;
        };
    }

    private String quietModeLabel(AppSettings.MuteMode mode) {
        return switch (mode) {
            case OFF -> tr("إيقاف");
            case VIBRATE -> tr("اهتزاز");
            case SILENT -> tr("صامت");
        };
    }

    private void sunriseOffsetRow(LinearLayout card, boolean edit) {
        String title = activity.getString(R.string.prayer_sunrise_offset);
        int value = settings.prayerOffset(Prayer.SUNRISE);
        String key = "all:sunriseOffset";
        String[] restored = restoredPrayerNumberDrafts.remove(key);
        NumberControl control = new NumberControl(activity, ui, title, -60, 60,
                restored == null ? value : parseNumber(restored, 1, value), restored == null ? null : restored[0]);
        control.setInputEnabled(edit);
        control.onValueChanged(updated -> {
            if (!canEditPrayerOptions(null) || updated == settings.prayerOffset(Prayer.SUNRISE)) return;
            settings.prayerOffsets[Prayer.SUNRISE.ordinal()] = updated;
            markDraftChanged();
            activity.updateSettingsSave();
        });
        View labeled = control.withLabel(ui, title);
        labeled.setAlpha(edit ? 1f : .55f);
        addRow(card, labeled);
        prayerNumberControls.put(key, control);
        if (restored != null && restored.length >= 4) {
            control.post(() -> control.restoreSelection(parseNumber(restored, 2, -1), parseNumber(restored, 3, -1)));
        }
    }

    private void renderPrayerAdhan(LinearLayout adhan, Prayer prayer, boolean edit, boolean inlineTiming) {
        booleanOption(adhan, prayer, PrayerOption.ADHAN_ENABLED, "الأذان عند دخول الوقت", edit);
        String sound = adhanSoundLabel(prayer);
        if (settings.usesSharedAdhanSound(prayer) && settings.customPrayerSettings) {
            sound += " · " + activity.getString(R.string.prayer_uses_shared);
        }
        prayerEditorRow(adhan, "tone", tr("صوت الأذان"), sound, edit);
        if (edit && "tone".equals(inlinePrayerOption)) renderPrayerSounds(adhan, prayer);
        prayerNumberRow(adhan, prayer, PrayerOption.VOLUME, "مستوى صوت الأذان", edit, inlineTiming);
        prayerNumberRow(adhan, prayer, PrayerOption.FADE, "تدرّج بدء صوت الأذان بالثواني", edit, inlineTiming);
        booleanOption(adhan, prayer, PrayerOption.POPUP, "شاشة الأذان عند قفل الهاتف", edit);
        booleanOption(adhan, prayer, PrayerOption.FLIP, "أوقف صوت الأذان عند قلب الهاتف", edit);
    }

    private String prayerScheduleSummary(Prayer prayer, LocalDate date, ZonedDateTime at) {
        StringBuilder summary = new StringBuilder(gregorianLabel(date, settings))
                .append("\n").append(L10n.city(settings.city)).append(" · ").append(L10n.method(settings.method));
        if (at == null) return summary.toString();
        int early = settings.earlyMinutesFor(prayer);
        if (settings.earlyEnabledFor(prayer) && early > 0) {
            summary.append(tr("\nالتنبيه المبكر  ")).append(activity.time(at.minusMinutes(early)));
        }
        if (settings.iqamaEnabledFor(prayer)) {
            summary.append(tr("\nالإقامة  ")).append(activity.time(at.plusMinutes(settings.iqamaMinutesFor(prayer))));
        }
        Instant now = Instant.now();
        if (at.toLocalDate().equals(activity.today()) && !at.toInstant().isAfter(now)) {
            long elapsed = Duration.between(at.toInstant(), now).toMinutes();
            summary.append(tr("\nمضى منذ الأذان  ")).append(digits(Long.toString(elapsed))).append(tr(" دقيقة"));
        }
        return summary.toString();
    }

    private String signedMinutes(int minutes) {
        return readableNumber((minutes > 0 ? "+" : "") + signed(minutes)) + tr(" دقيقة");
    }

    private String readableNumber(String value) {
        return L10n.english() ? value : "\u2066" + value + "\u2069";
    }

    private void adjustmentRow(LinearLayout card, Prayer prayer, boolean inlineTiming, TextView inlineSave,
                               Runnable refreshTime) {
        int offset = inlineTiming && directPrayerOffset != null ? directPrayerOffset : settings.prayerOffset(prayer);
        LinearLayout row = ui.row();
        ui.pad(row, 13, 6, 6);
        LinearLayout label = ui.column();
        label.addView(ui.text(tr(prayer == null ? "تعديل وقت كل الصلوات" : "تقديم أو تأخير الموعد"), 15, INK, true));
        TextView currentOffset = ui.text(signedMinutes(offset), 12, SUB, false);
        if (!inlineTiming) currentOffset.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label.addView(currentOffset);
        if (prayer != null && settings.allPrayerOffset != 0) {
            label.addView(ui.text(tr("إضافة إلى التعديل العام") + " · " + signedMinutes(settings.allPrayerOffset), 12, SUB, false));
        }
        ui.weighted(row, label);
        if (!settings.prayersLocked()) {
            LinearLayout stepper = ui.row();
            stepper.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            ui.segments(stepper);
            TextView minus = ui.quietButton("−", null);
            minus.setContentDescription(tr("قدّم الموعد دقيقة"));
            minus.setEnabled(offset > -AppSettings.MAX_PRAYER_OFFSET);
            TextView plus = ui.quietButton("+", null);
            plus.setContentDescription(tr("أخّر الموعد دقيقة"));
            plus.setEnabled(offset < AppSettings.MAX_PRAYER_OFFSET);
            IntConsumer update = updatedOffset -> {
                currentOffset.setText(signedMinutes(updatedOffset));
                minus.setEnabled(updatedOffset > -AppSettings.MAX_PRAYER_OFFSET);
                plus.setEnabled(updatedOffset < AppSettings.MAX_PRAYER_OFFSET);
                if (inlineSave != null) inlineSave.setVisibility(directPrayerOffset == null ? View.GONE : View.VISIBLE);
            };
            IntConsumer adjust = step -> {
                if (settings.prayersLocked()) return;
                if (inlineTiming) {
                    int saved = settings.prayerOffset(prayer);
                    int current = directPrayerOffset == null ? saved : directPrayerOffset;
                    int updated = AppSettings.steppedPrayerOffset(current, step);
                    directPrayerOffset = updated == saved ? null : updated;
                    update.accept(updated);
                } else if (settings.adjustPrayerOffset(prayer, step)) {
                    markDraftChanged();
                    update.accept(settings.prayerOffset(prayer));
                    activity.updateSettingsSave();
                }
                refreshTime.run();
            };
            minus.setOnClickListener(view -> adjust.accept(-1));
            plus.setOnClickListener(view -> adjust.accept(1));
            if (inlineSave != null) {
                inlineSave.setVisibility(directPrayerOffset == null ? View.GONE : View.VISIBLE);
                inlineSave.setOnClickListener(view -> {
                    if (directPrayerOffset == null || settings.prayersLocked()) return;
                    settings.savePrayerOffset(prayer, directPrayerOffset);
                    directPrayerOffset = null;
                    if (inlineSave.hasFocus()) (plus.isEnabled() ? plus : minus).requestFocus();
                    update.accept(settings.prayerOffset(prayer));
                    refreshTime.run();
                    activity.refreshSchedule();
                    activityToast(activity.getString(R.string.prayer_offset_saved));
                });
            }
            LinearLayout.LayoutParams buttonSize = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
            minus.setTextSize(19);
            plus.setTextSize(19);
            stepper.addView(minus, buttonSize);
            stepper.addView(plus, new LinearLayout.LayoutParams(buttonSize));
            LinearLayout.LayoutParams groupSize = new LinearLayout.LayoutParams(WRAP, WRAP);
            groupSize.setMarginStart(ui.dp(8));
            row.addView(stepper, groupSize);
        }
        addRow(card, row);
    }

    private String sourceLabel(boolean general) {
        return tr(general ? "الإعدادات العامة" : "مخصصة");
    }

    private String optionDetail(Prayer prayer, PrayerOption field, String value) {
        if (prayer == null) return value;
        Integer override = settings.prayerOverride(prayer, field);
        if (!settings.customPrayerSettings && override == null) return value;
        return override == null ? value + " · " + activity.getString(R.string.prayer_uses_shared) : value;
    }

    private String enabledLabel(boolean enabled) {
        return tr(enabled ? "مفعّل" : "متوقف");
    }

    private void booleanOption(LinearLayout card, Prayer prayer, PrayerOption field, String label, boolean edit) {
        String title = tr(label);
        boolean enabled = settings.optionFor(prayer, field) != 0;
        if (!edit) {
            prayerOptionRow(card, title, optionDetail(prayer, field, enabledLabel(enabled)), null);
            return;
        }
        LinearLayout group = ui.column();
        addToggle(group, title, enabled, value -> changePrayerOption(prayer, field, value ? 1 : 0));
        if (field == PrayerOption.ALERTS_ENABLED) {
            TextView scope = ui.text(activity.getString(R.string.prayer_alerts_scope), 12, SUB, false);
            ui.pad(scope, 13, 0, 5);
            group.addView(scope);
        }
        if (prayer != null && settings.prayerOverride(prayer, field) == null) {
            TextView inherited = ui.text(activity.getString(R.string.prayer_uses_shared), 12, SUB, false);
            ui.pad(inherited, 13, 0, 5);
            group.addView(inherited);
        }
        if (prayer != null && settings.prayerOverride(prayer, field) != null) {
            addInheritanceAction(group, title, () -> changePrayerOption(prayer, field, null));
        }
        addRow(card, group);
    }

    private void prayerNumberRow(LinearLayout card, Prayer prayer, PrayerOption field, String label, boolean edit,
                                 boolean inlineTiming) {
        String title = tr(label);
        int value = settings.optionFor(prayer, field);
        int low = field == PrayerOption.VOLUME || field == PrayerOption.QUIET_AFTER ? 1 : 0;
        int high = switch (field) {
            case VOLUME -> 100;
            case FADE -> 45;
            case QUIET_BEFORE -> 120;
            case QUIET_AFTER -> 240;
            default -> 180;
        };
        String key = (prayer == null ? "all" : prayer.name()) + ":" + field.name();
        String[] restored = restoredPrayerNumberDrafts.remove(key);
        Integer originalOverride = prayer == null ? null : originalPrayerOverride(prayer, field, inlineTiming);
        NumberControl control = new NumberControl(activity, ui, title, low, high,
                restored == null ? value : parseNumber(restored, 1, value),
                restored == null ? null : restored[0]);
        control.setInputEnabled(edit);
        boolean inherited = prayer != null && settings.prayerOverride(prayer, field) == null;
        String scopedTitle = prayer == null ? title : prayerNumberTitle(title, inherited);
        View labeled = control.withLabel(ui, scopedTitle);
        TextView titleView = labeled instanceof ViewGroup group && group.getChildAt(0) instanceof TextView text
                ? text : null;
        LinearLayout numberBlock = ui.column();
        numberBlock.addView(labeled);
        final TextView inherit;
        if (prayer != null && edit) {
            inherit = ui.quietButton(activity.getString(R.string.prayer_use_shared), () -> {
                if (!canEditPrayerOptions(prayer)) return;
                directPrayerNumberDrafts.remove(key);
                changePrayerOption(prayer, field, null);
            });
            inherit.setContentDescription(activity.getString(R.string.prayer_use_shared_for, title));
            inherit.setVisibility(inherited ? View.GONE : View.VISIBLE);
            numberBlock.addView(inherit, new LinearLayout.LayoutParams(WRAP, WRAP));
        } else inherit = null;
        labeled.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        labeled.setAlpha(edit ? 1f : .55f);
        addRow(card, numberBlock);
        prayerNumberControls.put(key, control);
        control.onValueChanged(updated -> {
            if (!canEditPrayerOptions(prayer)) return;
            if (inlineTiming) {
                directPrayerNumberDrafts.put(key, updated);
                updatePrayerNumberInheritance(titleView, inherit, title, prayer, field, originalOverride, updated);
                return;
            }
            if (updated == settings.optionFor(prayer, field)) return;
            applyPrayerNumberValue(prayer, field, originalOverride, updated);
            updatePrayerNumberInheritance(titleView, inherit, title, prayer, field, originalOverride, null);
            markDraftChanged();
            activity.updateSettingsSave();
        });
        if (inlineTiming) control.onValueCommitted(updated -> {
            if (!canEditPrayerOptions(prayer)) return;
            Integer staged = directPrayerNumberDrafts.remove(key);
            if (staged == null || staged != updated || staged == settings.optionFor(prayer, field)) return;
            applyPrayerNumberValue(prayer, field, originalOverride, staged);
            updatePrayerNumberInheritance(titleView, inherit, title, prayer, field, originalOverride, null);
            settings.save();
            activity.refreshSchedule();
        });
        if (inlineTiming && restored != null) {
            Integer staged = control.value();
            if (staged != null && staged != settings.optionFor(prayer, field)) {
                directPrayerNumberDrafts.put(key, staged);
                updatePrayerNumberInheritance(titleView, inherit, title, prayer, field, originalOverride, staged);
            } else if (staged == null) {
                control.field().setError(activity.getString(R.string.prayer_inline_number_range,
                        digits(low), digits(high)));
            }
        }
        control.field().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                Integer entered = control.value();
                if (entered == null) {
                    control.field().setError(activity.getString(R.string.prayer_inline_number_range,
                            digits(low), digits(high)));
                    if (inlineTiming) directPrayerNumberDrafts.remove(key);
                    updatePrayerNumberInheritance(titleView, inherit, title, prayer, field, originalOverride, null);
                } else {
                    control.field().setError(null);
                    if (inlineTiming) {
                        updatePrayerNumberInheritance(titleView, inherit, title, prayer, field, originalOverride, entered);
                    }
                }
                activity.updateSettingsSave();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        if (restored != null && restored.length >= 4) {
            control.post(() -> control.restoreSelection(parseNumber(restored, 2, -1), parseNumber(restored, 3, -1)));
        }
    }

    private String prayerNumberTitle(String title, boolean inherited) {
        return title + " · " + activity.getString(inherited
                ? R.string.prayer_value_shared : R.string.prayer_value_custom);
    }

    private void updatePrayerNumberInheritance(TextView titleView, TextView inherit, String label, Prayer prayer,
                                               PrayerOption field, Integer originalOverride, Integer stagedValue) {
        if (prayer == null || titleView == null) return;
        boolean shared = stagedValue == null ? settings.prayerOverride(prayer, field) == null
                : originalOverride == null && stagedValue == settings.generalOption(field);
        titleView.setText(prayerNumberTitle(label, shared));
        if (inherit != null) inherit.setVisibility(shared ? View.GONE : View.VISIBLE);
    }

    private Integer originalPrayerOverride(Prayer prayer, PrayerOption field, boolean inlineTiming) {
        if (inlineTiming || draftBaseline == null) return settings.prayerOverride(prayer, field);
        Object baseline = draftBaseline.get("profile_" + prayer.name() + "_" + field.name());
        return baseline instanceof Integer ? (Integer) baseline : null;
    }

    private void applyPrayerNumberValue(Prayer prayer, PrayerOption field, Integer originalOverride, int value) {
        if (prayer == null) settings.setGeneralOption(field, value);
        else if (originalOverride == null && value == settings.generalOption(field)) {
            settings.profile(prayer).overrides.remove(field);
        } else {
            settings.profile(prayer).overrides.put(field, value);
        }
    }

    private int parseNumber(String[] values, int index, int fallback) {
        if (index >= values.length) return fallback;
        try {
            return Integer.parseInt(values[index]);
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    private void prayerEditorRow(LinearLayout card, String key, String title, String value, boolean edit) {
        if (edit) valueRow(card, title, value, () -> toggleInlinePrayerOption(key), true);
        else prayerOptionRow(card, title, value, null);
    }

    private void closeInlinePrayerOption() {
        inlinePrayerOption = null;
        voiceList = null;
        voiceToRemove = null;
    }

    private void toggleInlinePrayerOption(String option) {
        boolean expanding = !option.equals(inlinePrayerOption);
        closeInlinePrayerOption();
        if (expanding) inlinePrayerOption = option;
        activity.render(false);
        View start = inlinePrayerStart;
        if (expanding && start != null) start.post(() -> start.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, start.getWidth(), Math.min(start.getHeight(), ui.dp(130))), false));
    }

    private void setPrayerOption(Prayer prayer, PrayerOption field, Integer value) {
        if (prayer == null) settings.setGeneralOption(field, value);
        else {
            if (field == PrayerOption.QUIET_ENABLED) settings.clearQuickQuiet(prayer);
            if (value == null) settings.profile(prayer).overrides.remove(field);
            else settings.profile(prayer).overrides.put(field, value);
        }
    }

    private void changePrayerOption(Prayer prayer, PrayerOption field, Integer value) {
        if (!canEditPrayerOptions(prayer)) return;
        closeInlinePrayerOption();
        setPrayerOption(prayer, field, value);
        activity.changed();
    }

    private void addInheritanceAction(LinearLayout group, String option, Runnable action) {
        TextView button = ui.quietButton(activity.getString(R.string.prayer_use_shared), action);
        button.setContentDescription(activity.getString(R.string.prayer_use_shared_for, option));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(WRAP, WRAP);
        size.gravity = Gravity.START;
        size.setMarginStart(ui.dp(10));
        group.addView(button, size);
    }


    private void addRow(LinearLayout card, View row) {
        if (card.getChildCount() != 0) ui.line(card);
        card.addView(row);
    }

    private void option(LinearLayout card, String title, String detail, Runnable action) {
        valueRow(card, title, detail, action, true);
    }

    private void navigation(LinearLayout card, String title, String detail, Runnable action) {
        settingsRow(card, title, detail, "", action);
    }

    private View settingsRow(LinearLayout card, String title, String detail, String indicator, Runnable action) {
        return settingsRow(card, title, detail, indicator, action, true);
    }

    private void prayerOptionRow(LinearLayout card, String title, String detail, Runnable action) {
        valueRow(card, title, detail, action, action != null);
    }

    private void valueRow(LinearLayout card, String title, String value, Runnable action, boolean enabled) {
        LinearLayout row = ui.row();
        ui.pad(row, 10, 2, 2);
        row.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        row.setEnabled(enabled);
        TextView label = ui.text(title, 14, enabled ? INK : SUB, true);
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1.15f));
        if (!value.isEmpty()) {
            TextView selected = ui.text(value, 13, action == null ? SUB : ACCENT, false);
            selected.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            selected.setPaddingRelative(ui.dp(6), 0, 0, 0);
            row.addView(selected, new LinearLayout.LayoutParams(0, WRAP, 1));
        }
        if (action != null) ui.action(row, Color.TRANSPARENT, CONTROL_RADIUS_DP, action);
        if (action != null || !enabled) {
            row.setContentDescription(value.isEmpty() ? title : title + ". " + value);
            row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            for (int i = 0; i < row.getChildCount(); i++) {
                row.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
        }
        addRow(card, row);
    }

    private View settingsRow(LinearLayout card, String title, String detail, String indicator, Runnable action, boolean enabled) {
        LinearLayout line = ui.row();
        line.setEnabled(enabled);
        ui.pad(line, 13, 8, 8);
        line.setMinimumHeight(ui.dp(54));
        LinearLayout label = ui.column();
        label.addView(ui.text(title, 15, enabled ? INK : SUB, true));
        if (!detail.isEmpty()) label.addView(ui.text(detail, 12, SUB, false));
        ui.weighted(line, label);
        if (!indicator.isEmpty()) {
            TextView marker = ui.text(indicator, 18, ACCENT, true);
            marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(marker);
        } else if (action != null) {
            View arrow = ui.icon("back", SUB, 17);
            if (L10n.layout() == View.LAYOUT_DIRECTION_LTR) arrow.setScaleX(-1);
            line.addView(arrow);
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
            activity.changed();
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
        toggle.setTextSize(15);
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
                view.setTextSize(15);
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

    void quietPermission() {
        openSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, false);
    }

    private void openSettings(String action, boolean packageUri) {
        try {
            Intent intent = new Intent(action);
            if (packageUri) intent.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            activityToast(tr("افتح الإعدادات من قائمة النظام"));
        }
    }

    private void renderPrayerRecordings(LinearLayout card, Prayer prayer) {
        LinearLayout actions = ui.column();
        ui.pad(actions, 12, 5, 5);
        AppSettings.Tone selected = settings.selectedToneFor(prayer);
        if (selected != AppSettings.Tone.SILENT && selected != AppSettings.Tone.OFF) {
            actions.addView(ui.quietButton(tr("استماع إلى الصوت المحدد"), () -> {
                if (!AlertScheduler.previewTone(activity, settings.adhanUriFor(prayer), selected,
                        settings.volumeFor(prayer), settings.fadeFor(prayer))) activityToast(tr("تعذّر تشغيل الصوت"));
            }));
        }
        actions.addView(ui.quietButton(tr("إيقاف الاستماع"), () -> AlertScheduler.stopAdhan(activity)));
        addRow(card, actions);
        if (!settings.voices.isEmpty()) {
            disclosureRow(card, tr("التسجيلات المحفوظة"), "", voiceList == VoiceList.SAVED,
                    () -> showVoiceList(VoiceList.SAVED));
            if (voiceList == VoiceList.SAVED) renderVoiceLibrary(card, prayer);
        }
        disclosureRow(card, tr("تنزيل أصوات"), "", voiceList == VoiceList.DOWNLOAD,
                () -> showVoiceList(VoiceList.DOWNLOAD));
        if (voiceList == VoiceList.DOWNLOAD) renderDownloadableVoices(card, prayer);
    }

    private void showVoiceList(VoiceList list) {
        if (list == VoiceList.MANAGE) voiceList = voiceList == null ? VoiceList.MANAGE : null;
        else voiceList = voiceList == list ? VoiceList.MANAGE : list;
        voiceToRemove = null;
        activity.render(false);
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
        pendingRecording = null;
        recordingPending = false;
        if (uri == null || !canEditPrayerOptions(prayer)) return;
        try {
            var resolver = activity.getContentResolver();
            boolean known = resolver.getPersistedUriPermissions().stream()
                    .anyMatch(grant -> grant.isReadPermission() && uri.equals(grant.getUri()));
            if (!known) {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (hasSettingsDraft()) draftVoiceGrants.add(uri.toString());
            }
            settings.voices.put(uri.toString(), voiceName(uri));
            applyRecording(prayer, uri.toString());
            activityToast(activity.getString(R.string.prayer_sound_imported));
        } catch (SecurityException e) {
            activityToast(tr("تعذّر حفظ صلاحية الملف. جرّب ملفًا محليًا آخر."));
        }
    }

    private void applyRecording(Prayer prayer, String path) {
        choosePrayerSound(prayer, AppSettings.Tone.ADHAN, path);
    }

    private void choosePrayerSound(Prayer prayer, AppSettings.Tone tone, String path) {
        if (!canEditPrayerOptions(prayer)) return;
        soundSelection++;
        settings.selectAdhanSound(prayer, tone, path);
        activity.changed();
    }

    private void renderDownloadableVoices(LinearLayout card, Prayer prayer) {
        for (VoiceDownloads.Source source : VoiceDownloads.Source.values()) {
            boolean available = VoiceDownloads.available(activity, source);
            LinearLayout row = ui.column();
            ui.pad(row, 13, 7, 4);
            row.addView(ui.text(tr(source.label), 15, INK, true));
            row.addView(ui.text(source.license + " · Wikimedia Commons", 12, SUB, false));
            LinearLayout actions = ui.row();
            TextView use = ui.quietButton(tr(available ? "استخدام" : "تنزيل واستخدام"), () -> downloadVoice(source, prayer));
            use.setContentDescription(use.getText() + " · " + tr(source.label));
            ui.weighted(actions, use);
            TextView attribution = ui.quietButton(tr("المصدر"), () -> {
                try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(source.sourcePage))); }
                catch (ActivityNotFoundException unavailableBrowser) { activityToast(tr("تعذّر فتح رابط المصدر")); }
            });
            attribution.setContentDescription(tr("المصدر") + " · " + tr(source.label));
            ui.weighted(actions, attribution);
            row.addView(actions);
            addRow(card, row);
        }
    }

    private void downloadVoice(VoiceDownloads.Source source, Prayer prayer) {
        if (!canEditPrayerOptions(prayer)) return;
        activityToast(tr("جارٍ تجهيز التسجيل…"));
        int requested = ++soundSelection;
        Bundle requestedDraft = draftBaseline;
        WeakReference<SettingsPages> owner = new WeakReference<>(this);
        Handler main = handler;
        VoiceDownloads.fetchAsync(activity, source).whenComplete((uri, error) -> main.post(() -> {
            SettingsPages pages = owner.get();
            if (pages != null) pages.recordingDownloaded(source, prayer, requested, requestedDraft, uri, error);
        }));
    }

    private void recordingDownloaded(VoiceDownloads.Source source, Prayer prayer, int requested, Bundle requestedDraft,
                                     String uri, Throwable error) {
        if (activity.isDestroyed() || activity.isFinishing() || !canEditPrayerOptions(prayer)) return;
        if (requestedDraft != draftBaseline || requestedDraft == null && requested != soundSelection) return;
        if (error != null) {
            activityToast(tr("تعذّر تنزيل التسجيل. تحقّق من اتصال الإنترنت."));
            return;
        }
        settings.voices.put(uri, source.label);
        if (requested == soundSelection && (prayer == null || settings.customPrayerSettings)) applyRecording(prayer, uri);
        else activity.changed();
        activityToast(tr("تم حفظ التسجيل"));
    }

    private String voiceName(Uri uri) {
        try (Cursor data = activity.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (data != null && data.moveToFirst() && !data.isNull(0)) return data.getString(0);
        } catch (RuntimeException ignored) {
            // Some providers don't return document metadata.
        }
        return tr("صوت مخصص");
    }

    private void renderVoiceLibrary(LinearLayout card, Prayer prayer) {
        for (var saved : settings.voices.entrySet()) {
            String path = saved.getKey();
            String name = tr(saved.getValue());
            LinearLayout row = ui.column();
            ui.pad(row, 13, 6, 5);
            row.addView(ui.text(name, 15, INK, true));
            LinearLayout actions = ui.row();
            boolean confirming = path.equals(voiceToRemove);
            if (confirming) {
                TextView cancel = ui.quietButton(tr("إلغاء"), () -> {
                    voiceToRemove = null;
                    activity.render(false);
                });
                cancel.setContentDescription(cancel.getText() + " · " + name);
                ui.weighted(actions, cancel);
            }
            TextView remove = ui.quietButton(confirming ? activity.getString(R.string.prayer_remove_recording) : tr("إزالة"), () -> {
                if (confirming) removePrayerRecording(prayer, path);
                else {
                    voiceToRemove = path;
                    activity.render(false);
                }
            });
            remove.setContentDescription(remove.getText() + " · " + name);
            ui.weighted(actions, remove);
            row.addView(actions);
            addRow(card, row);
        }
    }

    private void removePrayerRecording(Prayer prayer, String path) {
        if (!canEditPrayerOptions(prayer)) return;
        voiceToRemove = null;
        settings.voices.remove(path);
        if (path.equals(settings.adhanUri)) settings.adhanUri = "";
        for (Prayer item : Prayer.values()) {
            if (path.equals(settings.profile(item).recording)) settings.profile(item).recording = "";
        }
        if (hasSettingsDraft()) draftVoiceRemovals.add(path);
        else removeVoiceFile(path);
        activity.changed();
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
            if (path.equals(settings.profile(prayer).recording)) return true;
        }
        return false;
    }

    private String adhanSoundLabel(Prayer prayer) {
        AppSettings.Tone tone = settings.selectedToneFor(prayer);
        if (tone != AppSettings.Tone.ADHAN) return tr(tone.label);
        return recordingLabel(settings.adhanUriFor(prayer));
    }

    private String recordingLabel(String path) {
        return path.isEmpty() ? activity.getString(R.string.prayer_sound_bundled)
                : tr(settings.voices.getOrDefault(path, "صوت مخصص"));
    }

    private void renderPrayerSounds(LinearLayout card, Prayer prayer) {
        boolean general = prayer == null;
        boolean shared = settings.usesSharedAdhanSound(prayer);
        AppSettings.Tone current = settings.selectedToneFor(prayer);
        AppSettings.Tone chosen = general ? current : settings.profile(prayer).tone;
        String playingFile = settings.adhanUriFor(prayer);
        String explicitFile = general ? playingFile : settings.profile(prayer).recording;
        inlinePrayerStart = settingsRow(card, activity.getString(R.string.prayer_sound_from_phone),
                "", "", () -> pickPrayerAudio(prayer));
        AppSettings.Tone[] tones = general
            ? new AppSettings.Tone[]{AppSettings.Tone.ADHAN, AppSettings.Tone.TAKBIR, AppSettings.Tone.SYSTEM, AppSettings.Tone.SILENT}
            : AppSettings.Tone.values();
        for (AppSettings.Tone tone : tones) {
            String label = tone == AppSettings.Tone.DEFAULT ? tr("الإعدادات العامة") : tr(tone.label);
            if (tone == AppSettings.Tone.ADHAN) label = activity.getString(R.string.prayer_sound_bundled);
            String detail = tone == AppSettings.Tone.DEFAULT ? adhanSoundLabel(null) : "";
            boolean selected = tone == AppSettings.Tone.DEFAULT ? shared
                    : tone == chosen && (tone != AppSettings.Tone.ADHAN || "".equals(explicitFile));
            soundChoice(card, label, detail, selected, () -> choosePrayerSound(prayer, tone, ""));
        }
        for (String path : settings.voices.keySet()) {
            soundChoice(card, recordingLabel(path), "", chosen == AppSettings.Tone.ADHAN && path.equals(explicitFile),
                    () -> applyRecording(prayer, path));
        }
        if (!playingFile.isEmpty() && !settings.voices.containsKey(playingFile)) {
            soundChoice(card, recordingLabel(playingFile), "", chosen == AppSettings.Tone.ADHAN && playingFile.equals(explicitFile),
                    () -> applyRecording(prayer, playingFile));
        }
        String manage = activity.getString(R.string.prayer_sound_manage);
        disclosureRow(card, manage, "", voiceList != null, () -> showVoiceList(VoiceList.MANAGE));
        if (voiceList != null) renderPrayerRecordings(card, prayer);
    }

    private void soundChoice(LinearLayout card, String label, String detail, boolean selected, Runnable apply) {
        View row = settingsRow(card, label, detail, selected ? "✓" : "○", () -> {
            if (!selected) apply.run();
        });
        row.setSelected(selected);
        if (Build.VERSION.SDK_INT >= 30) row.setStateDescription(tr(selected ? "محدد" : "غير محدد"));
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

    private void fridayDurationRow(LinearLayout card, boolean before) {
        String title = tr(before ? "بدء الصامت قبل الجمعة" : "إنهاء الصامت بعد موعد الجمعة");
        int current = before ? settings.fridayQuietBefore() : settings.fridayQuietAfter();
        int override = before ? settings.fridayQuietBeforeMinutes : settings.fridayQuietAfterMinutes;
        boolean unlocked = !settings.prayersLocked();
        Switch inherited = unlocked
                ? settingsSwitch(activity.getString(R.string.prayer_use_shared_for, title), override < 0)
                : null;
        numberSetting(card, title, current, before ? 0 : 1, before ? 120 : 240, unlocked, value -> {
            int customized = value == current && override < 0 ? -1 : value;
            if (before) settings.fridayQuietBeforeMinutes = customized;
            else settings.fridayQuietAfterMinutes = customized;
            if (inherited != null) inherited.setChecked(customized < 0);
        });
        if (inherited != null) {
            inherited.setOnCheckedChangeListener((button, useGeneral) -> {
                int existing = before ? settings.fridayQuietBeforeMinutes : settings.fridayQuietAfterMinutes;
                if (useGeneral == (existing < 0)) return;
                int value = useGeneral ? -1 : (before ? settings.fridayQuietBefore() : settings.fridayQuietAfter());
                if (before) settings.fridayQuietBeforeMinutes = value;
                else settings.fridayQuietAfterMinutes = value;
                activity.changed();
            });
            addRow(card, inherited);
        }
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
        String key = "setting:" + label;
        String[] restored = restoredPrayerNumberDrafts.remove(key);
        NumberControl control = new NumberControl(activity, ui, label, low, high,
                restored == null ? value : parseNumber(restored, 1, value), restored == null ? null : restored[0]);
        View row = control.withLabel(ui, label);
        if (!enabled) {
            row.setEnabled(false);
            control.setInputEnabled(false);
        } else {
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
        String[] labels = new String[items.length];
        for (int i = 0; i < items.length; i++) labels[i] = label.apply(items[i]);
        show(new AlertDialog.Builder(activity).setTitle(title)
            .setSingleChoiceItems(labels, current, (dialog, selection) -> {
                dialog.dismiss();
                select.accept(selection);
                activity.changed();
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
        view.setTextSize(numeric ? 19 : 15);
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
            if (version != null) activity.note(body, tr("الإصدار") + " " + readableNumber(digits(version)));
        } catch (PackageManager.NameNotFoundException ignored) {
            // The app information can still be shown without the installed version.
        }
        ui.gap(body, 14);
        LinearLayout updates = settingsGroup(body, R.string.settings_group_updates);
        LinearLayout.LayoutParams updateSize = new LinearLayout.LayoutParams(MATCH, WRAP);
        updateSize.setMargins(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(6));
        updates.addView(ui.updateButton(activity.getString(R.string.update_check), this::checkForUpdates), updateSize);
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
        activity.note(body, tr("الأذان بصوت Adam-synagda والإقامة من تسجيل Aishatu98، بترخيص CC0."));
    }

    void checkForUpdates() { releaseActions.checkUpdate(); }
    void resumeUpdates() { releaseActions.resumeInstall(); }
    void pauseUpdates() { releaseActions.pauseInstall(); }

    private void activityToast(String message) {
        activity.toast(message);
    }

    private void show(AlertDialog dialog) {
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
