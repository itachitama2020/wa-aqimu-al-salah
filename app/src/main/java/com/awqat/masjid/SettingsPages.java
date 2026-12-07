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
import java.util.List;
import java.util.Locale;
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
    private enum NotificationPanel { NEXT_PRAYER, QUIET, PERMISSIONS }
    private NotificationPanel notificationPanel = NotificationPanel.NEXT_PRAYER;
    private enum Section { PRAYERS, NOTIFICATIONS, LOCATION, CALENDAR, APPEARANCE, BACKUP, ABOUT }
    private Section section;
    private Bundle draftBaseline;
    private boolean draftDirty;
    private final ArrayList<String> draftVoiceRemovals = new ArrayList<>();
    private boolean generalPage;
    private Prayer prayerPage;
    private enum PrayerGroup { ADHAN, ALERTS, QUIET }
    private final java.util.EnumSet<PrayerGroup> prayerGroups = java.util.EnumSet.noneOf(PrayerGroup.class);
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
        state.putBoolean("settingsLocationPermissionPending", locationPermissionPending);
        if (section != null) state.putString("settingsSection", section.name());
        if (section == Section.NOTIFICATIONS) {
            state.putString("settingsNotificationPanel", notificationPanel == null ? "" : notificationPanel.name());
        }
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
        locationPermissionPending = state.getBoolean("settingsLocationPermissionPending");
        String savedSection = state.getString("settingsSection");
        if (savedSection != null) section = AppSettings.readEnum(Section.class, savedSection, null);
        else if (state.getBoolean("settingsNotificationPage")) section = Section.NOTIFICATIONS;
        else if (state.getBoolean("settingsBackupPage")) section = Section.BACKUP;
        if (section == Section.NOTIFICATIONS && state.containsKey("settingsNotificationPanel")) {
            String panel = state.getString("settingsNotificationPanel", "");
            notificationPanel = panel.isEmpty() ? null : NotificationPanel.valueOf(panel);
        }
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
        recordingPending = state.getBoolean("settingsRecordingPending");
        restoredKey = state.getString("settingsEditor");
        restoredValues = state.getStringArray("settingsEditorValues");
    }

    void reopenDraft() {
        String key = restoredKey;
        if (key == null) return;
        if (key.startsWith("profile:")) {
            String[] parts = key.split(":");
            Prayer prayer = readPrayer(parts[2]);
            PrayerOption field = PrayerOption.valueOf(parts[1]);
            if (canEditPrayerOptions(prayer)) prayerNumber(prayer, field, tr(optionName(field)));
        } else if (key.startsWith("voices:")) {
            Prayer prayer = readPrayer(key.substring("voices:".length()));
            if (canEditPrayerOptions(prayer)) voiceLibrary(prayer);
        } else {
            switch (key) {
                case "angles": customAngles(); break;
                case "manualLocation": manualLocation(); break;
                case "savePlace": savePlace(); break;
                case "savedPlaces": savedPlaces(); break;
                case "city": cityPicker(); break;
                case "hijriCalendar": calendarChoice(); break;
                case "fridayTime": fixedFridayTime(); break;
                default: editStandaloneNumber(key); break;
            }
        }
        restoredKey = null;
        restoredValues = null;
    }

    private String prayerKey(Prayer prayer) {
        return prayer == null ? "all" : prayer.name();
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
        if (generalPage || prayerPage != null) {
            String back = section == Section.NOTIFICATIONS ? activity.getString(R.string.prayer_back_to_notifications)
                    : tr("رجوع إلى الإعدادات");
            renderPrayerSettings(page, prayerPage, activity.today(), back, this::goBack, false);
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
        if (section != Section.PRAYERS) ui.title(page, sectionTitle(section));
        switch (section) {
            case PRAYERS: renderPrayerDirectory(page); break;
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
        option(calculation, tr("ضبط اليوم الهجري"), readableNumber(signed(settings.hijriAdjustment)) + tr(" يوم"),
            () -> editStandaloneNumber("hijriAdjustment"));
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

    private String numberStyleLabel(AppSettings.NumberStyle style) {
        switch (style) {
            case SYSTEM: return activity.getString(R.string.number_style_phone);
            case ARABIC: return activity.getString(R.string.number_style_arabic);
            case ENGLISH: return activity.getString(R.string.number_style_english);
        }
        throw new AssertionError(style);
    }

    private void renderNotifications(LinearLayout page) {
        LinearLayout status = ui.card(page);
        notificationDisclosure(status, R.string.settings_panel_next_prayer,
                activity.getString(settings.ongoingPrayer ? R.string.settings_status_on : R.string.settings_status_off),
                NotificationPanel.NEXT_PRAYER);
        if (notificationPanel == NotificationPanel.NEXT_PRAYER) renderNextPrayerStatus(status);

        ui.gap(page, 16);
        LinearLayout alerts = settingsGroup(page, R.string.settings_group_alerts);
        navigation(alerts, tr("الأذان والتنبيه المبكر والإقامة"),
                activity.getString(R.string.settings_alerts_prayers_summary), () -> openPrayerSettings(null));
        navigation(alerts, tr("التذكيرات"), activity.getString(R.string.settings_alerts_reminders_summary),
                () -> activity.openTab(2));
        toggle(alerts, tr("تنبيه السحور"), settings.suhoorAlarm, value -> settings.suhoorAlarm = value);
        if (settings.suhoorAlarm) option(alerts, tr("موعد تنبيه السحور"), digits(settings.suhoorMinutes) + tr(" دقيقة قبل الفجر"),
                () -> editStandaloneNumber("suhoor"));

        ui.gap(page, 16);
        LinearLayout quiet = ui.card(page);
        quietHeading = quiet;
        notificationDisclosure(quiet, R.string.settings_panel_quiet, activity.getString(R.string.settings_quiet_summary),
                NotificationPanel.QUIET);
        if (notificationPanel == NotificationPanel.QUIET) renderQuiet(quiet);

        ui.gap(page, 10);
        LinearLayout permissions = ui.card(page);
        notificationDisclosure(permissions, R.string.settings_panel_permissions,
                activity.getString(activity.notificationsAllowed()
                        ? R.string.settings_permissions_allowed : R.string.settings_permissions_required),
                NotificationPanel.PERMISSIONS);
        if (notificationPanel == NotificationPanel.PERMISSIONS) renderNotificationPermissions(permissions);
    }

    private void notificationDisclosure(LinearLayout card, int label, String detail, NotificationPanel panel) {
        boolean expanded = notificationPanel == panel;
        disclosureRow(card, activity.getString(label), detail, expanded, () -> {
            notificationPanel = expanded ? null : panel;
            activity.render(false);
        });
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
        option(quiet, tr("صلاحية عدم الإزعاج"), AlertScheduler.hasQuietPermission(activity) ? tr("مسموح") : tr("فعّلها ليعمل الصامت تلقائيًا"),
            this::quietPermission);
        navigation(quiet, tr("صامت الصلوات اليومية"), activity.getString(R.string.settings_quiet_prayers_summary),
            () -> openPrayerSettings(null, PrayerGroup.QUIET));
        quietToggle(quiet, tr("صلاة الجمعة"), settings.quietFriday, flag -> settings.quietFriday = flag);
        if (settings.quietFriday) {
            prayerOptionRow(quiet, tr("موعد الجمعة"), settings.fridayHour < 0 ? tr("وقت صلاة الظهر")
                    : activity.clockTime(settings.fridayHour, settings.fridayMinute), locked ? null : this::fridayTime);
            fridayDurationRow(quiet, true);
            fridayDurationRow(quiet, false);
        }
        quietToggle(quiet, tr("التراويح في رمضان"), settings.quietTarawih, flag -> settings.quietTarawih = flag);
        if (settings.quietTarawih) {
            prayerOptionRow(quiet, tr("بداية التراويح"), digits(settings.tarawihDelayMinutes) + tr(" دقيقة بعد العشاء"),
                    locked ? null : () -> editStandaloneNumber("tarawihDelay"));
            prayerOptionRow(quiet, tr("بدء الصامت قبل التراويح"), digits(settings.tarawihQuietBeforeMinutes) + tr(" دقيقة"),
                    locked ? null : () -> editStandaloneNumber("tarawihBefore"));
            prayerOptionRow(quiet, tr("مدة صامت التراويح"), digits(settings.tarawihDurationMinutes) + tr(" دقيقة"),
                    locked ? null : () -> editStandaloneNumber("tarawihDuration"));
        }
    }

    private void quietToggle(LinearLayout card, String label, boolean state, Consumer<Boolean> set) {
        if (settings.prayersLocked()) prayerOptionRow(card, label, enabledLabel(state), null);
        else toggle(card, label, state, value -> {
            if (!settings.prayersLocked()) set.accept(value);
        });
    }

    void openNotificationSettings(Runnable afterOpen) {
        Runnable revealQuiet = () -> {
            if (notificationPanel != NotificationPanel.QUIET) {
                notificationPanel = NotificationPanel.QUIET;
                activity.render(false);
            }
            afterOpen.run();
        };
        if (section == Section.NOTIFICATIONS && !generalPage && prayerPage == null) {
            revealQuiet.run();
        } else {
            openSection(Section.NOTIFICATIONS, revealQuiet);
        }
    }

    void openUpdateSettings() {
        if (section == Section.ABOUT) releaseActions.checkUpdate();
        else openSection(Section.ABOUT, releaseActions::checkUpdate);
    }

    private void openSection(Section next) {
        openSection(next, () -> {});
    }

    private void openSection(Section next, Runnable afterOpen) {
        resolveDraft(() -> {
            if (next == Section.NOTIFICATIONS && section != next) notificationPanel = NotificationPanel.NEXT_PRAYER;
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

    boolean canSaveSection() {
        return hasUnsavedChanges();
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
            if (!settings.voices.containsKey(path)) removeVoiceFile(path);
        }
        draftVoiceRemovals.clear();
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

    private void confirmDiscard(int message, Runnable discard) {
        show(new AlertDialog.Builder(activity).setTitle(R.string.settings_unsaved)
                .setMessage(message).setPositiveButton(R.string.settings_keep_editing, null)
                .setNegativeButton(R.string.settings_discard, (dialog, selected) -> discard.run()).create());
    }

    private void clearDraft() {
        if (!hasSettingsDraft()) return;
        cancelLocation();
        soundSelection++;
        recordingPending = false;
        pendingRecording = null;
        draftBaseline = null;
        draftDirty = false;
        draftVoiceRemovals.clear();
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
        ui.title(page, tr("إعدادات الصلوات"));
        boolean locked = settings.prayersLocked();
        if (locked) activity.note(page, activity.getString(R.string.prayer_lock_read_only));
        ui.gap(page, 8);
        LinearLayout shared = ui.card(page);
        navigation(shared, tr("كل الصلوات"), activity.getString(R.string.prayer_settings_general_summary),
            () -> openPrayerSettings(null));
        ui.gap(page, 14);
        ui.title(page, activity.getString(R.string.prayer_settings_mode_heading));
        LinearLayout list = ui.card(page);
        checkOption(list, tr("إعدادات كل الصلوات"), activity.getString(R.string.prayer_settings_general_mode),
            !settings.customPrayerSettings, locked ? null : () -> setPrayerSettingsMode(false));
        checkOption(list, tr("إعدادات مخصصة"), tr("خصص أي خيار لصلاة منفردة أو اربطه بالإعدادات العامة"),
            settings.customPrayerSettings, locked ? null : () -> setPrayerSettingsMode(true));
        ui.gap(page, 14);
        ui.title(page, activity.getString(R.string.prayer_settings_individual_heading));
        LinearLayout individual = ui.card(page);
        java.util.Map<Prayer, ZonedDateTime> times = settings.prayerTimes(activity.today());
        for (Prayer prayer : Prayer.values()) {
            if (prayer == Prayer.SUNRISE) continue;
            boolean custom = settings.customPrayerSettings && settings.profile(prayer).customized();
            String detail = activity.time(times.get(prayer)) + "  ·  " + (custom ? tr("مخصصة") : tr("الإعدادات العامة"));
            if (settings.hasQuickQuietOverride(prayer)) {
                detail += "  ·  " + activity.getString(settings.quietFor(prayer)
                        ? R.string.prayer_quiet_shortcut_on : R.string.prayer_quiet_shortcut_off);
            }
            settingsRow(individual, tr(prayer.label), detail, custom ? "✓" : "", () -> openPrayerSettings(prayer));
        }
    }

    private void setPrayerSettingsMode(boolean custom) {
        if (settings.prayersLocked() || settings.customPrayerSettings == custom) return;
        settings.customPrayerSettings = custom;
        activity.changed();
    }

    private void checkOption(LinearLayout card, String title, String detail, boolean checked, Runnable action) {
        String state = checked ? tr("محدد") : tr("غير محدد");
        View row = settingsRow(card, title, detail, checked ? "✓" : "○", action, action != null);
        row.setSelected(checked);
        row.setContentDescription(title + ". " + state + ". " + detail);
    }

    private void openPrayerSettings(Prayer prayer) {
        openPrayerSettings(prayer, null);
    }

    private void openPrayerSettings(Prayer prayer, PrayerGroup initialGroup) {
        resolveDraft(() -> {
            generalPage = prayer == null;
            prayerPage = prayer;
            resetPrayerGroups();
            if (initialGroup != null) prayerGroups.add(initialGroup);
            beginDraft();
            activity.render(true);
        });
    }

    void resetPrayerGroups() {
        prayerGroups.clear();
    }

    private LinearLayout prayerGroup(LinearLayout page, PrayerGroup group, String title, int description) {
        ui.gap(page, 10);
        LinearLayout card = ui.card(page);
        boolean expanded = prayerGroups.contains(group);
        disclosureRow(card, title, activity.getString(description), expanded, () -> {
            if (!prayerGroups.remove(group)) prayerGroups.add(group);
            activity.render(false);
        });
        return expanded ? card : null;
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
        addPageAction(page, backLabel, back);
        ui.gap(page, 12);
        boolean general = prayer == null;
        boolean edit = canEditPrayerOptions(prayer);
        ui.title(page, general ? tr("كل الصلوات") : tr(prayer.label));
        if (settings.prayersLocked()) activity.note(page, activity.getString(R.string.prayer_lock_read_only));
        else if (!general && !edit) activity.note(page, activity.getString(R.string.prayer_settings_inherited_summary));
        else if (general) activity.note(page, activity.getString(R.string.settings_prayers_apply_on_save));
        else activity.note(page, activity.getString(R.string.prayer_settings_custom_summary));
        if (!general && !date.equals(activity.today())) {
            activity.note(page, activity.getString(R.string.prayer_offset_all_days));
        }

        LinearLayout timing = ui.card(page);
        TextView scheduleSummary = general ? null : ui.text("", 13, SUB, false);
        TextView centeredTime = inlineTiming ? ui.number("", 18, INK) : null;
        Runnable showTime = () -> {
            if (scheduleSummary == null) return;
            ZonedDateTime at = settings.prayerTimes(date).get(prayer);
            if (inlineTiming && at != null && directPrayerOffset != null) {
                at = at.plusMinutes((long) directPrayerOffset - settings.prayerOffset(prayer));
            }
            scheduleSummary.setText(prayerScheduleSummary(prayer, date, at, inlineTiming));
            if (centeredTime != null) centeredTime.setText(at == null ? "—" : activity.time(at));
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
            prayerOptionRow(timing, tr("وقت الشروق"), signedMinutes(settings.prayerOffsets[Prayer.SUNRISE.ordinal()]),
                edit ? () -> editStandaloneNumber("sunriseOffset") : null);
        }
        LinearLayout adhan = prayerGroup(page, PrayerGroup.ADHAN, tr("الأذان"), R.string.prayer_settings_adhan_summary);
        if (adhan != null) renderPrayerAdhan(adhan, prayer, edit);

        LinearLayout alerts = prayerGroup(page, PrayerGroup.ALERTS, tr("التنبيه المبكر والإقامة"),
                R.string.prayer_settings_alert_summary);
        if (alerts != null) {
            booleanOption(alerts, prayer, PrayerOption.EARLY_ENABLED, "تنبيه قبل الصلاة", edit);
            numberOption(alerts, prayer, PrayerOption.EARLY_MINUTES, "دقائق التنبيه قبل الأذان", edit);
            booleanOption(alerts, prayer, PrayerOption.IQAMA_ENABLED, "تنبيه الإقامة", edit);
            numberOption(alerts, prayer, PrayerOption.IQAMA_MINUTES, "دقائق الإقامة بعد الأذان", edit);
        }

        LinearLayout quiet = prayerGroup(page, PrayerGroup.QUIET, tr("الصامت التلقائي"),
                R.string.prayer_settings_quiet_summary);
        if (quiet != null) {
            booleanOption(quiet, prayer, PrayerOption.QUIET_ENABLED, "تفعيل الصامت التلقائي", edit);
            numberOption(quiet, prayer, PrayerOption.QUIET_BEFORE, "بدء الصامت قبل الصلاة", edit);
            numberOption(quiet, prayer, PrayerOption.QUIET_AFTER, "إنهاء الصامت بعد الأذان", edit);
            if (edit && !AlertScheduler.hasQuietPermission(activity)) {
                option(quiet, tr("صلاحية عدم الإزعاج"), tr("فعّلها ليعمل الصامت تلقائيًا"), this::quietPermission);
            }
        }
    }

    private void renderPrayerAdhan(LinearLayout adhan, Prayer prayer, boolean edit) {
        boolean general = prayer == null;
        booleanOption(adhan, prayer, PrayerOption.ADHAN_ENABLED, "الأذان عند دخول الوقت", edit);
        String toneSource = !general && settings.profile(prayer).tone == AppSettings.Tone.DEFAULT ? tr("الإعدادات العامة") : tr("مخصصة");
        String tone = tr(settings.selectedToneFor(prayer).label);
        prayerOptionRow(adhan, tr("نغمة الأذان"), general || !settings.customPrayerSettings ? tone : toneSource + " · " + tone,
            edit ? () -> prayerTone(prayer) : null);
        String recording = settings.adhanUriFor(prayer);
        String recordingLabel = recording.isEmpty() ? tr("التسجيل المدمج") : tr(settings.voices.getOrDefault(recording, "صوت مخصص"));
        if (!general && settings.customPrayerSettings) recordingLabel = sourceLabel(settings.profile(prayer).recording == null) + " · " + recordingLabel;
        prayerOptionRow(adhan, tr("تسجيل الأذان"), recordingLabel, edit ? () -> adhanMenu(prayer) : null);
        numberOption(adhan, prayer, PrayerOption.VOLUME, "مستوى صوت الأذان", edit);
        numberOption(adhan, prayer, PrayerOption.FADE, "تصاعد صوت الأذان", edit);
        booleanOption(adhan, prayer, PrayerOption.POPUP, "شاشة الأذان عند قفل الهاتف", edit);
        booleanOption(adhan, prayer, PrayerOption.FLIP, "أوقف صوت الأذان عند قلب الهاتف", edit);
    }

    private String prayerScheduleSummary(Prayer prayer, LocalDate date, ZonedDateTime at, boolean inlineTiming) {
        StringBuilder summary = new StringBuilder(gregorianLabel(date))
                .append("\n").append(L10n.city(settings.city)).append(" · ").append(L10n.method(settings.method));
        if (at == null) return inlineTiming ? summary.toString() : summary.append("\n").append(tr("الموعد غير متاح")).toString();
        if (!inlineTiming) summary.append(tr("\n\nالأذان  ")).append(activity.time(at));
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
        return sourceLabel(override == null) + " · " + value;
    }

    private String enabledLabel(boolean enabled) {
        return tr(enabled ? "مفعّل" : "متوقف");
    }

    private void booleanOption(LinearLayout card, Prayer prayer, PrayerOption field, String label, boolean edit) {
        boolean enabled = settings.optionFor(prayer, field) != 0;
        if (prayer == null && edit) {
            toggle(card, tr(label), enabled, value -> {
                if (!settings.prayersLocked()) settings.setGeneralOption(field, value ? 1 : 0);
            });
            return;
        }
        prayerOptionRow(card, tr(label), optionDetail(prayer, field, enabledLabel(enabled)), edit ? () -> {
            Integer override = settings.prayerOverride(prayer, field);
            String fallback = tr("الإعدادات العامة") + " · " + enabledLabel(settings.generalOption(field) != 0);
            choose(tr(label), new String[]{fallback, tr("مفعّل لهذه الصلاة"), tr("متوقف لهذه الصلاة")},
                override == null ? 0 : override == 0 ? 2 : 1, value -> value, selected -> {
                    if (!canEditPrayerOptions(prayer)) return;
                    if (field == PrayerOption.QUIET_ENABLED) settings.clearQuickQuiet(prayer);
                    if (selected == 0) settings.profile(prayer).overrides.remove(field);
                    else settings.profile(prayer).overrides.put(field, selected == 1 ? 1 : 0);
                });
        } : null);
    }

    private void numberOption(LinearLayout card, Prayer prayer, PrayerOption field, String label, boolean edit) {
        int current = settings.optionFor(prayer, field);
        prayerOptionRow(card, tr(label), optionDetail(prayer, field, numericValue(field, current)),
            edit ? () -> editPrayerNumber(prayer, field, tr(label)) : null);
    }

    private String optionName(PrayerOption field) {
        switch (field) {
            case EARLY_MINUTES: return "دقائق التنبيه قبل الأذان";
            case IQAMA_MINUTES: return "دقائق الإقامة بعد الأذان";
            case VOLUME: return "مستوى صوت الأذان";
            case FADE: return "تصاعد صوت الأذان";
            case QUIET_BEFORE: return "بدء الصامت قبل الصلاة";
            case QUIET_AFTER: return "إنهاء الصامت بعد الأذان";
            default: throw new AssertionError(field);
        }
    }

    private String numericValue(PrayerOption field, int value) {
        if (field == PrayerOption.VOLUME) return percent(value);
        if (field == PrayerOption.FADE) return value == 0 ? tr("متوقف") : digits(value) + tr(" ثانية");
        return digits(value) + tr(" دقيقة");
    }

    private void editPrayerNumber(Prayer prayer, PrayerOption field, String title) {
        if (prayer == null) {
            prayerNumber(prayer, field, title);
            return;
        }
        String fallback = tr("الإعدادات العامة") + " · " + numericValue(field, settings.generalOption(field));
        show(new AlertDialog.Builder(activity).setTitle(title)
            .setItems(new String[]{fallback, tr("تعيين قيمة مخصصة")}, (dialog, selected) -> {
                if (!canEditPrayerOptions(prayer)) return;
                if (selected == 0) {
                    settings.profile(prayer).overrides.remove(field);
                    activity.changed();
                } else prayerNumber(prayer, field, title);
            }).setNegativeButton(tr("إلغاء"), null).create());
    }

    private void prayerNumber(Prayer prayer, PrayerOption field, String title) {
        int low = field == PrayerOption.VOLUME || field == PrayerOption.QUIET_AFTER ? 1 : 0;
        int high;
        switch (field) {
            case VOLUME: high = 100; break;
            case FADE: high = 45; break;
            case QUIET_BEFORE: high = 120; break;
            case QUIET_AFTER: high = 240; break;
            default: high = 180; break;
        }
        integer("profile:" + field.name() + ":" + prayerKey(prayer), title,
            settings.optionFor(prayer, field), low, high, "", value -> {
                if (!canEditPrayerOptions(prayer)) return;
                if (prayer == null) settings.setGeneralOption(field, value);
                else settings.profile(prayer).overrides.put(field, value);
            });
    }

    private void addRow(LinearLayout card, View row) {
        if (card.getChildCount() != 0) ui.line(card);
        card.addView(row);
    }

    private void option(LinearLayout card, String title, String detail, Runnable action) {
        settingsRow(card, title, detail, "", action);
    }

    private void navigation(LinearLayout card, String title, String detail, Runnable action) {
        settingsRow(card, title, detail, "", action);
    }

    private View settingsRow(LinearLayout card, String title, String detail, String indicator, Runnable action) {
        return settingsRow(card, title, detail, indicator, action, true);
    }

    private void prayerOptionRow(LinearLayout card, String title, String detail, Runnable action) {
        settingsRow(card, title, detail, "", action, action != null);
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
        Switch toggle = new Switch(activity);
        toggle.setText(label);
        toggle.setTextColor(INK);
        toggle.setTextSize(15);
        toggle.setChecked(state);
        toggle.setMinHeight(ui.dp(52));
        toggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        ui.pad(toggle, 13, 6, 6);
        toggle.setOnCheckedChangeListener((button, value) -> set.accept(value));
        addRow(card, toggle);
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

    private void adhanMenu(Prayer prayer) {
        String[] labels = {tr("استماع إلى الصوت المحدد"), tr("إيقاف الاستماع"), tr("إضافة ملف صوتي من الهاتف"),
            tr("اختيار تسجيل محفوظ"), tr("تنزيل أصوات"), tr("استخدام التسجيل المدمج"), tr("الإعدادات العامة")};
        show(new AlertDialog.Builder(activity).setTitle(tr("تسجيل الأذان"))
            .setItems(prayer == null ? Arrays.copyOf(labels, labels.length - 1) : labels,
                (dialog, selected) -> {
                    if (!canEditPrayerOptions(prayer)) return;
                    switch (selected) {
                        case 0:
                            if (!AlertScheduler.previewTone(activity, settings.adhanUriFor(prayer), AppSettings.Tone.ADHAN,
                                settings.volumeFor(prayer), settings.fadeFor(prayer))) activityToast(tr("تعذّر تشغيل الصوت"));
                            break;
                        case 1:
                            AlertScheduler.stopAdhan(activity);
                            break;
                        case 2:
                            pendingRecording = prayer;
                            recordingPending = true;
                            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*")
                                .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                            try { activity.startActivityForResult(intent, AUDIO); }
                            catch (ActivityNotFoundException e) {
                                recordingPending = false;
                                pendingRecording = null;
                                activityToast(tr("لا يوجد منتقي ملفات متاح"));
                            }
                            break;
                        case 3:
                            voiceLibrary(prayer);
                            break;
                        case 4:
                            downloadableVoices(prayer);
                            break;
                        case 5:
                            applyRecording(prayer, "");
                            break;
                        default:
                            applyRecording(prayer, null);
                            break;
                    }
                }).setNegativeButton(tr("إغلاق"), null).create());
    }

    void importAudio(Uri uri) {
        if (!recordingPending) return;
        Prayer prayer = pendingRecording;
        pendingRecording = null;
        recordingPending = false;
        if (!canEditPrayerOptions(prayer)) return;
        try {
            activity.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            settings.voices.put(uri.toString(), voiceName(uri));
            applyRecording(prayer, uri.toString());
            activityToast(tr("تم اختيار ملف الأذان"));
        } catch (SecurityException e) {
            activityToast(tr("تعذّر حفظ صلاحية الملف. جرّب ملفًا محليًا آخر."));
        }
    }

    private void applyRecording(Prayer prayer, String path) {
        if (!canEditPrayerOptions(prayer)) return;
        soundSelection++;
        if (prayer == null) {
            settings.adhanUri = path;
            settings.defaultTone = AppSettings.Tone.ADHAN;
        } else settings.profile(prayer).recording = path;
        activity.changed();
    }

    private void downloadableVoices(Prayer prayer) {
        VoiceDownloads.Source[] sources = VoiceDownloads.Source.values();
        String[] labels = new String[sources.length];
        for (int i = 0; i < sources.length; i++) labels[i] = tr(sources[i].label) + " · " + sources[i].license;
        show(new AlertDialog.Builder(activity).setTitle(tr("أصوات متاحة للتنزيل")).setItems(labels, (dialog, selected) -> {
            VoiceDownloads.Source source = sources[selected];
            boolean available = VoiceDownloads.available(activity, source);
            show(new AlertDialog.Builder(activity).setTitle(tr(source.label))
                .setMessage(source.license + "  ·  Wikimedia Commons")
                .setPositiveButton(available ? tr("استخدام") : tr("تنزيل واستخدام"), (options, button) -> downloadVoice(source, prayer))
                .setNeutralButton(tr("المصدر"), (options, button) -> {
                    try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(source.sourcePage))); }
                    catch (ActivityNotFoundException unavailable) { activityToast(tr("تعذّر فتح رابط المصدر")); }
                }).setNegativeButton(tr("إلغاء"), null).create());
        }).setNegativeButton(tr("إغلاق"), null).create());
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
        if (requestedDraft != null && requestedDraft != draftBaseline) return;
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
        return tr("صوت الأذان");
    }

    private void voiceLibrary(Prayer prayer) {
        if (settings.voices.isEmpty()) {
            activityToast(tr("أضف ملفًا صوتيًا أولًا"));
            return;
        }
        select("voices:" + prayerKey(prayer), tr("التسجيلات المحفوظة"), new ArrayList<>(settings.voices.keySet()),
            path -> tr(settings.voices.get(path)), path ->
            show(new AlertDialog.Builder(activity).setTitle(tr(settings.voices.get(path)))
                .setPositiveButton(tr("استخدام"), (dialog, action) -> applyRecording(prayer, path))
                .setNegativeButton(tr("إلغاء"), null).setNeutralButton(tr("إزالة"), (dialog, action) -> {
                    if (!canEditPrayerOptions(prayer)) return;
                    settings.voices.remove(path);
                    if (path.equals(settings.adhanUri)) settings.adhanUri = "";
                    for (Prayer item : Prayer.values()) {
                        if (path.equals(settings.profile(item).recording)) settings.profile(item).recording = "";
                    }
                    if (hasSettingsDraft()) draftVoiceRemovals.add(path);
                    else removeVoiceFile(path);
                    activity.changed();
                }).create()));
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

    private void prayerTone(Prayer prayer) {
        boolean general = prayer == null;
        AppSettings.Tone current = general ? settings.defaultTone : settings.profile(prayer).tone;
        AppSettings.Tone[] tones = general
            ? new AppSettings.Tone[]{AppSettings.Tone.ADHAN, AppSettings.Tone.TAKBIR, AppSettings.Tone.SYSTEM, AppSettings.Tone.SILENT}
            : AppSettings.Tone.values();
        choose(tr("نغمة الأذان"), tones, Arrays.asList(tones).indexOf(current), tone ->
            tone == AppSettings.Tone.DEFAULT ? tr("الإعدادات العامة") + " · " + tr(settings.defaultTone.label) : tr(tone.label), selected -> {
            if (!canEditPrayerOptions(prayer)) return;
            soundSelection++;
            if (general) settings.defaultTone = tones[selected];
            else settings.profile(prayer).tone = tones[selected];
        });
    }

    private void fridayTime() {
        show(new AlertDialog.Builder(activity).setTitle(tr("موعد صامت الجمعة"))
            .setItems(new String[]{tr("مع وقت صلاة الظهر"), tr("في ساعة ثابتة")}, (dialog, selected) -> {
                if (settings.prayersLocked()) return;
                if (selected == 0) {
                    settings.fridayHour = -1;
                    activity.changed();
                } else fixedFridayTime();
            }).setNegativeButton(tr("إلغاء"), null).create());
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
        String key = before ? "fridayBefore" : "fridayAfter";
        String title = tr(before ? "بدء الصامت قبل الجمعة" : "إنهاء الصامت بعد موعد الجمعة");
        int current = before ? settings.fridayQuietBefore() : settings.fridayQuietAfter();
        int override = before ? settings.fridayQuietBeforeMinutes : settings.fridayQuietAfterMinutes;
        String shared = tr("الإعدادات العامة") + " · " + digits(before ? settings.quietBeforeMinutes : settings.quietAfterMinutes)
            + tr(" دقيقة");
        String detail = sourceLabel(override < 0) + " · " + digits(current) + tr(" دقيقة");
        prayerOptionRow(card, title, detail, settings.prayersLocked() ? null : () -> show(new AlertDialog.Builder(activity).setTitle(title)
            .setItems(new String[]{shared, tr("تعيين قيمة مخصصة")}, (dialog, selected) -> {
                if (settings.prayersLocked()) return;
                if (selected == 0) {
                    if (before) settings.fridayQuietBeforeMinutes = -1;
                    else settings.fridayQuietAfterMinutes = -1;
                    activity.changed();
                } else editStandaloneNumber(key);
            }).setNegativeButton(tr("إلغاء"), null).create()));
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

    private void editStandaloneNumber(String key) {
        if (settings.prayersLocked() && (key.equals("sunriseOffset") || key.startsWith("tarawih") || key.startsWith("friday"))) return;
        switch (key) {
            case "hijriAdjustment":
                integer(key, tr("ضبط اليوم الهجري"), settings.hijriAdjustment, -3, 3,
                    tr("يمكنك مطابقة إعلان بداية الشهر بإزاحة حتى ثلاثة أيام."), value -> settings.hijriAdjustment = value);
                break;
            case "sunriseOffset":
                integer(key, tr("تعديل وقت الشروق"), settings.prayerOffsets[Prayer.SUNRISE.ordinal()], -60, 60,
                    tr("القيمة السالبة تقدّم الموعد. القيمة الموجبة تؤخّره."), value -> settings.prayerOffsets[Prayer.SUNRISE.ordinal()] = value);
                break;
            case "suhoor":
                integer(key, tr("دقائق قبل الفجر"), settings.suhoorMinutes, 1, 180,
                    tr("يعمل في رمضان وأيام الصيام المفعّلة."), value -> settings.suhoorMinutes = value);
                break;
            case "tarawihDelay":
                integer(key, tr("بداية التراويح"), settings.tarawihDelayMinutes, 0, 180,
                    tr("يُحسب الموعد من وقت أذان العشاء."), value -> settings.tarawihDelayMinutes = value);
                break;
            case "tarawihDuration":
                integer(key, tr("مدة صامت التراويح"), settings.tarawihDurationMinutes, 1, 240,
                    tr("اضبط المدة التقريبية لصلاة مسجدك."), value -> settings.tarawihDurationMinutes = value);
                break;
            case "tarawihBefore":
                integer(key, tr("بدء الصامت قبل التراويح"), settings.tarawihQuietBeforeMinutes, 0, 120,
                    tr("اضبط المدة التقريبية لصلاة مسجدك."), value -> settings.tarawihQuietBeforeMinutes = value);
                break;
            case "fridayBefore":
                integer(key, tr("بدء الصامت قبل الجمعة"), settings.fridayQuietBefore(), 0, 120, tr("اختر المدة بالدقائق."),
                    value -> settings.fridayQuietBeforeMinutes = value);
                break;
            case "fridayAfter":
                integer(key, tr("إنهاء الصامت بعد موعد الجمعة"), settings.fridayQuietAfter(), 1, 240, tr("اختر المدة بالدقائق."),
                    value -> settings.fridayQuietAfterMinutes = value);
                break;
            default: break;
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

    private void integer(String key, String title, int value, int low, int high, String hint, IntConsumer save) {
        LinearLayout form = ui.column();
        ui.pad(form, 18, 4, 7);
        form.setFocusableInTouchMode(true);
        if (!hint.isEmpty()) activity.note(form, hint);
        NumberControl control = new NumberControl(activity, ui, title, low, high,
                Integer.parseInt(draftValue(key, 1, Integer.toString(value))), draftValue(key, 0, null));
        EditText field = control.field();
        form.addView(control);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title).setView(scrollForm(form))
            .setPositiveButton(hasSettingsDraft() ? activity.getString(R.string.settings_apply_value) : tr("حفظ"), null)
            .setNegativeButton(tr("إلغاء"), null).create();
        trackEditor(key, dialog, () -> new String[]{control.text(), Integer.toString(control.sliderValue()),
                Integer.toString(field.hasFocus() ? field.getSelectionStart() : -1),
                Integer.toString(field.hasFocus() ? field.getSelectionEnd() : -1)});
        show(dialog);
        form.requestFocus();
        control.restoreSelection(Integer.parseInt(draftValue(key, 2, "-1")), Integer.parseInt(draftValue(key, 3, "-1")));
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Integer entered = control.value();
            if (entered == null) {
                field.requestFocus();
                field.setError(tr("أدخل عددًا من ") + signed(low) + tr(" إلى ") + signed(high));
                return;
            }
            save.accept(entered);
            dialog.dismiss();
            activity.changed();
        });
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
        ui.field(view, numeric);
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
        navigation(updates, activity.getString(R.string.update_check), "", releaseActions::checkUpdate);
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
