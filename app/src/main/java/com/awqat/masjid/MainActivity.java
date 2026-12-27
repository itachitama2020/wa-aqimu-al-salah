package com.awqat.masjid;

import static com.awqat.masjid.DisplayFormat.*;
import static com.awqat.masjid.L10n.tr;

import static com.awqat.masjid.Ui.*;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class MainActivity extends LocalizedActivity {
    static final int NOTIFICATIONS = 11;
    static final int LOCATION = 12;
    static final int AUDIO = 13;
    static final int SOUND_LIBRARY = 14;
    private static final String[] TABS = {"اليوم", "التقويم", "التذكيرات", "الإعدادات"};
    private static final String[] SYMBOLS = {"home", "calendar", "bell", "settings"};
    private static final Executor SHARE_IMAGES = Executors.newSingleThreadExecutor();

    Ui ui;
    AppSettings settings;
    BackupPage backupPage;
    private DriveBackups backups;
    private int seenRestore;
    private final Runnable backupObserver = this::backupChanged;
    private SettingsPages preferences;
    private SchedulePages schedules;
    private LinearLayout root;
    private LinearLayout backupAccountSlot;
    private TextView headerPlace;
    private View settingsSaveFooter;
    private FrameLayout scrollArea;
    private PageScroll scroll;
    private final Bundle pagePositions = new Bundle();
    private String renderedPage;
    private final java.util.ArrayList<Integer> parentTabs = new java.util.ArrayList<>();
    private int tab;
    private PrayerEngine.Prayer schedulePrayer;
    private LocalDate schedulePrayerDate;
    private TextView countdown;
    private LocalDate homeDate;
    private PrayerExtras.Slot next;
    private boolean canNotify;
    private boolean canExact;
    private boolean openQuietSettings;
    private boolean initialDark;
    private boolean initialEnglish;
    private boolean sharingImage;
    private AppSettings.NumberStyle initialNumberStyle;
    private String initialNumberingSystem;
    private OnBackInvokedCallback backCallback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clock = new Runnable() {
        @Override public void run() {
            if (tab == 0 && countdown != null) {
                Instant now = Instant.now();
                if (!today().equals(homeDate) || (next != null && !next.at.toInstant().isAfter(now))) {
                    render(false);
                }
                updateCountdown(now);
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        settings = new AppSettings(this);
        initialDark = applyAppearance(settings);
        initialEnglish = settings.english;
        initialNumberStyle = settings.numberStyle;
        initialNumberingSystem = DisplayFormat.numberingSystemName(initialNumberStyle);
        super.onCreate(state);
        ui = new Ui(this);
        backups = DriveBackups.get(this);
        seenRestore = backups.restoreCount();
        backupPage = new BackupPage(this, backups);
        backups.observe(backupObserver);
        preferences = new SettingsPages(this);
        schedules = new SchedulePages(this);
        if (state != null) {
            tab = state.getInt("tab", 0);
            String prayer = state.getString("schedulePrayer");
            if (prayer != null) schedulePrayer = PrayerEngine.Prayer.valueOf(prayer);
            if (state.containsKey("schedulePrayerDate")) {
                schedulePrayerDate = LocalDate.ofEpochDay(state.getLong("schedulePrayerDate"));
            }
            if (state.getBundle("pagePositions") != null) pagePositions.putAll(state.getBundle("pagePositions"));
            java.util.ArrayList<Integer> savedParents = state.getIntegerArrayList("parentTabs");
            if (savedParents != null) parentTabs.addAll(savedParents);
            schedules.restoreState(state);
            preferences.restoreState(state);
            backupPage.restoreState(state);
            PresetReminderPages.restoreState(this, state);
        }
        if (state == null && NotificationManager.ACTION_AUTOMATIC_ZEN_RULE.equals(getIntent().getAction())) {
            tab = 3;
            openQuietSettings = true;
        }
        render(true);
        if (state != null) {
            scroll.restore(state.getInt("scroll", 0));
            preferences.reopenDraft();
        }
        schedules.resumeEditor();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", tab);
        state.putInt("scroll", scroll == null ? 0 : scroll.position());
        state.putBundle("pagePositions", new Bundle(pagePositions));
        state.putIntegerArrayList("parentTabs", new java.util.ArrayList<>(parentTabs));
        if (schedulePrayer != null) {
            state.putString("schedulePrayer", schedulePrayer.name());
            if (schedulePrayerDate != null) state.putLong("schedulePrayerDate", schedulePrayerDate.toEpochDay());
        }
        schedules.saveState(state);
        preferences.saveState(state);
        backupPage.saveState(state);
        PresetReminderPages.saveState(this, state);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        if (initialNumberStyle == AppSettings.NumberStyle.SYSTEM &&
                !initialNumberingSystem.equals(DisplayFormat.numberingSystemName(initialNumberStyle))) {
            recreate();
            return;
        }
        backups.resume();
        backupPage.setResumed(true);
        boolean notification = notificationsAllowed();
        boolean exact = AlertScheduler.hasExactPermission(this);
        if (canNotify != notification || canExact != exact) {
            canNotify = notification;
            canExact = exact;
            render(false);
        }
        refreshSchedule();
        if (openQuietSettings) {
            openQuietSettings = false;
            scrollToQuietSection();
        }
        handler.removeCallbacks(clock);
        handler.post(clock);
        preferences.resumeUpdates();
        if (AppUpdateNotice.ACTION_OPEN.equals(getIntent().getAction())) {
            getIntent().setAction(null);
            openUpdatesFromNotice();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (AppUpdateNotice.ACTION_OPEN.equals(intent.getAction())) {
            openUpdatesFromNotice();
        } else if (NotificationManager.ACTION_AUTOMATIC_ZEN_RULE.equals(intent.getAction())) {
            preferences.leaveDirectPrayer(() -> {
                clearSchedulePrayer();
                openTab(3);
                scrollToQuietSection();
            });
        }
    }

    private void scrollToQuietSection() {
        preferences.openNotificationSettings(() -> {
            ScrollView target = scroll;
            target.post(() -> target.scrollTo(0, preferences.quietSectionTop()));
        });
    }

    private void openUpdatesFromNotice() {
        preferences.leaveDirectPrayer(() -> {
            clearSchedulePrayer();
            openTab(3);
            preferences.openUpdateSettings();
        });
    }

    @Override protected void onPause() {
        backupPage.setResumed(false);
        preferences.pauseUpdates();
        handler.removeCallbacks(clock);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (backups != null) backups.removeObserver(backupObserver);
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        if (schedules != null) schedules.closeDialogs();
        PresetReminderPages.destroy(this);
        if (preferences != null) {
            preferences.closeDialogs();
            preferences.cancelLocation();
        }
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (tab == 0 && schedulePrayer == null && !schedules.hasEditor() && !PresetReminderPages.hasForm(this)) {
            super.onBackPressed();
        }
        else navigateBack();
    }

    private void navigateBack() {
        if (PresetReminderPages.leave(this, () -> render(true))) return;
        if (schedules.goBack(tab == 2)) return;
        if (schedulePrayer != null) {
            closeSchedulePrayer();
            return;
        }
        if (tab == 3 && preferences.goBack()) return;
        if (tab == 1 && schedules.backToCalendarParent()) return;
        openTab(parentTabs.isEmpty() ? 0 : parentTabs.get(parentTabs.size() - 1));
    }

    private void updateBackNavigation() {
        if (Build.VERSION.SDK_INT < 33) return;
        boolean handlesBack = tab != 0 || schedulePrayer != null || schedules.hasEditor() || PresetReminderPages.hasForm(this);
        if (handlesBack && backCallback == null) {
            backCallback = this::navigateBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        } else if (!handlesBack && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            backCallback = null;
        }
    }

    boolean notificationsAllowed() {
        return PrayerNotifications.allowed(this);
    }

    void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && (!getPreferences(MODE_PRIVATE).getBoolean("asked", false)
                || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
            return;
        }
        startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == LOCATION) {
            preferences.onLocationPermissionResult();
        } else if (code == NOTIFICATIONS) {
            canNotify = notificationsAllowed();
            refreshSchedule();
            render(false);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SchedulePages.PICK_REMINDER_SOUND) {
            schedules.onReminderSoundResult(result, data);
            return;
        }
        if (request == PresetReminderPages.SOUND_REQUEST) {
            PresetReminderPages.onSoundResult(this, result, data);
            return;
        }
        if (request == BackupPage.AUTHORIZE_DRIVE) {
            backupPage.handleConsentResult(result == RESULT_OK, data);
            return;
        }
        if (request == AUDIO) {
            preferences.importAudio(result == RESULT_OK && data != null ? data.getData() : null);
        }
        if (request == SOUND_LIBRARY && result == RESULT_OK) {
            preferences.libraryChanged();
            refreshSchedule();
            render(false);
        }
    }

    private void backupChanged() {
        if (isDestroyed() || isFinishing()) return;
        int restored = backups.restoreCount();
        if (restored != seenRestore) {
            seenRestore = restored;
            preferences.endDraftForRestoredBackup();
            recreate();
        } else {
            backupPage.refresh();
            renderBackupAccount();
        }
    }

    LocalDate today() {
        return LocalDate.now(settings.zone());
    }

    void changed() {
        if (tab == 3 && preferences.hasSettingsDraft()) {
            preferences.markDraftChanged();
            render(false);
            return;
        }
        saveAndRefreshSchedule();
        renderSavedSettings();
    }

    void applySavedSection() {
        refreshSchedule();
        renderSavedSettings();
    }

    private void renderSavedSettings() {
        if (settings.themeMode.isDark(getResources().getConfiguration()) != initialDark
                || calm() != (settings.themeMode == AppSettings.ThemeMode.CALM) || settings.english != initialEnglish
                || settings.numberStyle != initialNumberStyle) recreate();
        else render(false);
    }

    void saveAndRefreshSchedule() {
        settings.save();
        refreshSchedule();
    }

    void refreshSchedule() {
        AlertScheduler.reschedule(this);
        PrayerWidget.refresh(this);
    }

    private void selectBottomTab(int target) {
        if (target == 3 && target == tab && preferences.hasOpenSection()) {
            preferences.leaveSettings(() -> render(true));
            return;
        }
        if (target == 2 && target == tab && !schedules.hasEditor() && !PresetReminderPages.hasForm(this)
                && schedules.closeHiddenReminders()) return;
        openTab(target);
    }

    void openTab(int target) {
        openTab(target, () -> {});
    }

    private void openTab(int target, Runnable afterNavigation) {
        if (PresetReminderPages.leave(this, () -> openTab(target, afterNavigation))) return;
        if (schedules.leaveEditor(() -> openTab(target, afterNavigation))) return;
        if (target != 3 && tab == 3 && preferences.hasOpenSection()) {
            preferences.leaveSettings(() -> openTab(target, afterNavigation));
            return;
        }
        if (schedulePrayer != null) {
            if (target == tab) closeSchedulePrayer();
            else preferences.leaveDirectPrayer(() -> {
                clearSchedulePrayer();
                openTab(target, afterNavigation);
            });
            return;
        }
        if (target != tab) preferences.cancelLocation();
        if (target != 3) backupPage.cancelPendingRestore();
        // Keep only distinct parent tabs. Reselecting a tab or editing a value is never a back step.
        if (target != tab) {
            int parent = parentTabs.indexOf(target);
            if (target == 0) parentTabs.clear();
            else if (parent >= 0) parentTabs.subList(parent, parentTabs.size()).clear();
            else parentTabs.add(tab);
        }
        if (target != 1) schedules.clearCalendarParent();
        tab = target;
        render(true);
        afterNavigation.run();
    }

    private void openSchedulePrayer(PrayerEngine.Prayer prayer, LocalDate calendarDate) {
        schedulePrayer = prayer;
        schedulePrayerDate = calendarDate;
        render(true);
    }

    private void closeSchedulePrayer() {
        preferences.leaveDirectPrayer(() -> {
            clearSchedulePrayer();
            render(true);
        });
    }

    private void clearSchedulePrayer() {
        if (schedulePrayer != null) preferences.onDirectPrayerClosed();
        schedulePrayer = null;
        schedulePrayerDate = null;
    }

    // One position per parent page. Edits and sibling switches never push a history entry.
    private String pageKey() {
        if (schedulePrayer != null) return "today." + schedulePrayer.name();
        if (schedules.hasEditor() || PresetReminderPages.hasForm(this)) return null;
        return switch (tab) {
            case 1 -> schedules.calendarKey();
            case 2 -> schedules.reminderKey();
            case 3 -> preferences.pageKey();
            default -> "today";
        };
    }

    void render(boolean navigation) {
        int current = scroll == null ? 0 : scroll.position();
        if (renderedPage != null) pagePositions.putInt(renderedPage, current);
        String destination = pageKey();
        int savedScroll = !navigation && java.util.Objects.equals(renderedPage, destination)
                ? current : destination == null ? 0 : pagePositions.getInt(destination, 0);
        renderedPage = destination;
        backupPage.leave();
        backupAccountSlot = null;
        headerPlace = null;
        Ui.applyColors(this, initialDark);
        countdown = null;
        root = ui.column();
        settingsSaveFooter = null;
        root.setBackgroundColor(BG);
        Ui.insetPage(getWindow(), root, initialDark);
        if (schedulePrayer == null && !(tab == 3 && preferences.hasPrayerPage())) addHeader();
        scroll = new PageScroll(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scrollArea = new FrameLayout(this);
        scrollArea.addView(scroll, new FrameLayout.LayoutParams(MATCH, MATCH));
        root.addView(scrollArea, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout screen = ui.column();
        int bottomPadding = tab == 0 && schedulePrayer == null ? 8 : 20;
        // Leave space at the end of an editable page for the floating action.
        if (tab == 3 && preferences.hasSettingsDraft() || schedulePrayer != null && !settings.prayersLocked()) {
            bottomPadding += TOUCH_TARGET_DP + 8;
        }
        boolean prayerDetails = schedulePrayer != null || tab == 3 && preferences.hasPrayerDetails();
        ui.pad(screen, pageInset(prayerDetails ? SettingsPages.PRAYER_DETAILS_INSET : 20), 4, bottomPadding);
        scroll.addView(screen, new ScrollView.LayoutParams(MATCH, WRAP));
        if (schedulePrayer != null) {
            preferences.renderPrayerSettings(screen, schedulePrayer,
                    schedulePrayerDate == null ? today() : schedulePrayerDate,
                    getString(tab == 0 ? R.string.prayer_back_today : R.string.prayer_back_calendar),
                    this::closeSchedulePrayer, true);
        } else {
            switch (tab) {
                case 1: schedules.calendar(screen); break;
                case 2:
                    if (!PresetReminderPages.render(this, screen)) schedules.reminders(screen);
                    break;
                case 3: preferences.render(screen); break;
                default: home(screen); break;
            }
        }
        updateSettingsSave();
        addNavigation();
        setContentView(root);
        root.requestApplyInsets();
        scroll.restore(savedScroll);
        updateBackNavigation();
    }

    void keepSettingsScrollOnLayout() {
        if (scroll != null) scroll.restore(scroll.position());
    }

    void updateSettingsSave() {
        boolean show = tab == 3 && preferences.canSaveSection();
        if (!show) {
            if (settingsSaveFooter != null) scrollArea.removeView(settingsSaveFooter);
            settingsSaveFooter = null;
            return;
        }
        if (settingsSaveFooter != null) return;
        TextView save = ui.button(getString(R.string.settings_save), true, preferences::saveSection);
        placeFloatingSave(save);
        settingsSaveFooter = save;
    }

    void placeFloatingSave(TextView save) {
        save.setMinimumWidth(ui.dp(96));
        save.setElevation(ui.dp(2));
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.LEFT | Gravity.BOTTOM);
        position.leftMargin = ui.dp(pageInset(20));
        position.bottomMargin = ui.dp(8);
        scrollArea.addView(save, position);
    }

    private int pageInset(int normal) {
        return normal + Math.max(0, (getResources().getConfiguration().screenWidthDp - 680) / 2);
    }

    private void addHeader() {
        LinearLayout header = ui.row();
        boolean todayView = tab == 0 && schedulePrayer == null;
        ui.pad(header, pageInset(20), todayView ? 5 : 8, todayView ? 6 : 14);
        root.addView(header);
        if (tab == 0) {
            ImageView logo = new ImageView(this);
            logo.setImageResource(R.drawable.ic_awqat);
            logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), view.getWidth() * .23f);
                }
            });
            logo.setClipToOutline(true);
            LinearLayout.LayoutParams logoSize = new LinearLayout.LayoutParams(ui.dp(TOUCH_TARGET_DP), ui.dp(TOUCH_TARGET_DP));
            logoSize.setMarginEnd(ui.dp(9));
            if (todayView) {
                logo.setContentDescription(getString(R.string.update_logo_action));
                ui.action(logo, BG, CONTROL_RADIUS_DP, preferences::checkForUpdates);
            }
            header.addView(logo, logoSize);
        }
        LinearLayout heading = ui.column();
        TextView headingText = ui.text(tab == 0 ? getString(R.string.app_name) : tr(TABS[tab]),
                tab == 0 ? 23 : 27, INK, true);
        if (tab == 0) {
            headingText.setTextDirection(View.TEXT_DIRECTION_RTL);
            headingText.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        if (Build.VERSION.SDK_INT >= 28) headingText.setAccessibilityHeading(true);
        heading.addView(headingText);
        if (tab == 0) heading.addView(ui.text(tr("مواقيت الصلاة"), 12, SUB, false));
        ui.weighted(header, heading);
        if (schedulePrayer != null || tab == 3) return;
        backupAccountSlot = ui.column();
        var profileSpace = new LinearLayout.LayoutParams(WRAP, WRAP);
        profileSpace.setMarginEnd(ui.dp(6));
        header.addView(backupAccountSlot, profileSpace);
        LinearLayout city = ui.row();
        ui.pad(city, 10, 6, 6);
        city.setMinimumHeight(ui.dp(48));
        city.addView(ui.icon("pin", ACCENT, 17));
        TextView label = ui.text(L10n.city(settings.city), 13, ACCENT, true);
        headerPlace = label;
        label.setPaddingRelative(ui.dp(5), 0, 0, 0);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setMaxWidth(ui.dp(98));
        city.addView(label);
        city.setContentDescription(tr("الموقع، ") + L10n.city(settings.city));
        ui.action(city, SOFT, CONTROL_RADIUS_DP, preferences::locationMenu);
        header.addView(city);
        renderBackupAccount();
    }

    private void renderBackupAccount() {
        LinearLayout slot = backupAccountSlot;
        if (slot == null || headerPlace == null || backups == null) return;
        slot.removeAllViews();
        boolean linked = backups.cloudLinked() && !backups.scriptLinked();
        slot.setVisibility(linked ? View.VISIBLE : View.GONE);
        headerPlace.setMaxWidth(ui.dp(linked ? 68 : 98));
        if (!linked) return;

        String name = backups.profileName();
        slot.setGravity(Gravity.CENTER);
        slot.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        slot.setMinimumWidth(ui.dp(TOUCH_TARGET_DP));
        slot.setContentDescription(name.isEmpty() ? getString(R.string.backup_account_label)
                : getString(R.string.backup_account_named, name));
        ui.action(slot, BG, CONTROL_RADIUS_DP, () -> openTab(3, preferences::openBackupSettings));
        var photoSize = new LinearLayout.LayoutParams(ui.dp(31), ui.dp(31));
        View picture;
        if (backups.profilePhoto() != null) {
            ImageView avatar = new ImageView(this);
            avatar.setImageBitmap(backups.profilePhoto());
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            avatar.setClipToOutline(true);
            picture = avatar;
        } else {
            String initials = name.isEmpty() ? "G" : name.substring(0, Character.charCount(name.codePointAt(0)));
            TextView badge = ui.text(initials, 15, ACCENT, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(ui.shape(SOFT, 30));
            picture = badge;
        }
        picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        slot.addView(picture, photoSize);
        if (!name.isEmpty()) {
            TextView accountName = ui.text(name, 10, SUB, false);
            accountName.setGravity(Gravity.CENTER);
            accountName.setMaxLines(1);
            accountName.setMaxWidth(ui.dp(48));
            accountName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            accountName.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            slot.addView(accountName);
        }
    }

    private void addNavigation() {
        LinearLayout nav = ui.row();
        ui.pad(nav, pageInset(10), 4, 4);
        nav.setBackground(ui.navigationSurface());
        View divider = new View(this);
        divider.setBackgroundColor(LINE);
        root.addView(divider, new LinearLayout.LayoutParams(MATCH, ui.dp(1)));
        root.addView(nav);
        var configuration = getResources().getConfiguration();
        boolean compactLabels = configuration.screenWidthDp / configuration.fontScale < 240;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            boolean active = tab == i;
            LinearLayout item = ui.column();
            item.setGravity(Gravity.CENTER);
            ui.pad(item, 0, 3, 4);
            item.setMinimumHeight(ui.dp(58));
            View icon = ui.icon(SYMBOLS[i], active ? ACCENT : SUB, 21);
            icon.setBackground(ui.shape(active ? SOFT : Color.TRANSPARENT, 10));
            item.addView(icon, new LinearLayout.LayoutParams(ui.dp(43), ui.dp(27)));
            String fullLabel = tr(TABS[i]);
            TextView label = ui.text(i == 2 && compactLabels ? getString(R.string.reminder_navigation_compact) : fullLabel,
                    11, active ? ACCENT : SUB, active);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            item.addView(label);
            item.setContentDescription(active && i == 3 && preferences.hasOpenSection()
                    ? getString(R.string.settings_directory_action) : fullLabel);
            item.setSelected(active);
            item.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ui.action(item, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> selectBottomTab(index));
            ui.weighted(nav, item);
        }
    }

    private void home(LinearLayout screen) {
        homeDate = today();
        LocalDate displayedDate = homeDate;
        Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(homeDate);
        next = PrayerExtras.next(settings, Instant.now(), false, times);
        addPrayerHero(screen, times.get(PrayerEngine.Prayer.FAJR));
        ui.gap(screen, 4);
        LinearLayout bar = ui.row();
        LinearLayout heading = ui.row();
        TextView title = ui.text(tr("صلوات اليوم"), 16, INK, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        TextView date = ui.text(gregorianLabel(homeDate, settings), 11, SUB, false);
        boolean wide = wideHome();
        if (wide) {
            heading.addView(title);
            heading.addView(preferences.prayerLockControl());
            bar.addView(heading, new LinearLayout.LayoutParams(WRAP, WRAP));
            date.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            date.setPaddingRelative(ui.dp(4), 0, 0, 0);
            ui.weighted(bar, date);
        } else {
            screen.addView(title);
            bar.addView(preferences.prayerLockControl());
            date.setPaddingRelative(ui.dp(7), 0, 0, 0);
            ui.weighted(bar, date);
        }
        bar.addView(shareDayControl(() -> displayedDate));
        screen.addView(bar);
        ui.gap(screen, 3);
        prayerCard(screen, times, next != null && next.date.equals(homeDate) ? next.prayer : null, null);
        if (HijriEngine.date(homeDate, settings.calendar, settings.hijriAdjustment).month == 9) {
            ramadan(screen, times);
        }
        if (PrayerEngine.usesPolarEstimate(homeDate, settings.latitude, settings.longitude, settings.zone())) {
            note(screen, tr("تتضمن مواقيت هذا اليوم تقديرًا للظروف القطبية."));
        }
        ui.gap(screen, 6);
        LinearLayout tools = ui.row();
        screen.addView(tools);
        tool(tools, "compass", tr("القبلة"), "qibla");
        tool(tools, "prayer-hands", tr("الأذكار"), "dhikr");
        tool(tools, "moon", tr("الهلال والقمر"), "moon");
        tool(tools, "calendar", tr("المناسبات القادمة"), "events");
        if (!notificationsAllowed()) {
            ui.gap(screen, 6);
            screen.addView(ui.button(tr("تفعيل إشعارات الصلاة"), false, this::requestNotifications));
        } else if (!AlertScheduler.hasExactPermission(this)) {
            ui.gap(screen, 6);
            screen.addView(ui.button(tr("السماح بالتنبيهات في وقتها"), false, preferences::exactPermission));
        }
    }

    private boolean wideHome() {
        android.content.res.Configuration display = getResources().getConfiguration();
        return display.screenWidthDp / display.fontScale >= 320;
    }

    private LinearLayout nightTimes(ZonedDateTime dawnToday) {
        PrayerExtras.Night night = PrayerExtras.nightForDisplay(settings, ZonedDateTime.now(settings.zone()), dawnToday);
        LinearLayout times = ui.column();
        times.addView(nightTime(getString(R.string.night_times_midpoint), night.middle));
        ui.gap(times, 2);
        times.addView(nightTime(getString(R.string.night_times_last_third), night.lastThird));
        return times;
    }

    private View nightTime(String label, ZonedDateTime value) {
        LinearLayout slot = ui.row();
        TextView name = ui.text(label, 12, getColor(R.color.panel_silver_text), false);
        name.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        name.setPaddingRelative(0, 0, ui.dp(5), 0);
        String clock = time(value);
        TextView time = ui.text(clock, 13, GOLD, true);
        for (TextView text : new TextView[]{name, time}) {
            text.setIncludeFontPadding(false);
            text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        ui.weighted(slot, name);
        slot.addView(time, new LinearLayout.LayoutParams(WRAP, WRAP));
        slot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        slot.setContentDescription(label + ". " + clock);
        return slot;
    }

    private void ramadan(LinearLayout screen, Map<PrayerEngine.Prayer, ZonedDateTime> times) {
        ZonedDateTime fajr = times.get(PrayerEngine.Prayer.FAJR);
        ZonedDateTime sunset = times.get(PrayerEngine.Prayer.MAGHRIB);
        if (fajr == null || sunset == null) return;
        ui.gap(screen, 6);
        LinearLayout card = ui.card(screen);
        ui.pad(card, 13, 5, 5);
        LinearLayout row = ui.row();
        card.addView(row);
        ui.weighted(row, ui.text(tr("بدء الصيام  ") + time(fajr), 13, ACCENT, true));
        ui.weighted(row, ui.text(tr("الإفطار  ") + time(sunset), 13, ACCENT, true));
    }

    private void addPrayerHero(LinearLayout screen, ZonedDateTime dawnToday) {
        LinearLayout words = ui.column();
        words.setBackground(new PrayerHeroArtwork(this, ui.dp(24), !L10n.english()));
        ui.pad(words, 16, 8, 8);
        screen.addView(words, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView caption = ui.text(tr("الصلاة القادمة"), 13, GOLD, true);
        caption.setIncludeFontPadding(false);
        words.addView(caption);
        TextView prayer = ui.text(next == null ? "—" : tr(next.prayer.label(next.date)), 26, calm() ? INK : Color.WHITE, true);
        prayer.setIncludeFontPadding(false);
        countdown = ui.number("—", 32, calm() ? INK : Color.WHITE);
        countdown.setTypeface(android.graphics.Typeface.create("sans-serif-light", 0));
        countdown.setFontFeatureSettings("tnum");
        countdown.setGravity((L10n.english() ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL);
        countdown.setIncludeFontPadding(false);
        if (wideHome()) {
            LinearLayout remaining = ui.row();
            ui.weighted(remaining, prayer);
            remaining.addView(countdown, new LinearLayout.LayoutParams(WRAP, WRAP));
            words.addView(remaining);
        } else {
            words.addView(prayer);
            words.addView(countdown);
        }
        updateCountdown(Instant.now());
        LinearLayout details = words;
        if (settings.showNightTimes) {
            LinearLayout night = nightTimes(dawnToday);
            if (wideHome()) {
                LinearLayout metadata = ui.row();
                details = ui.column();
                details.setPaddingRelative(0, 0, ui.dp(4), 0);
                ui.weighted(metadata, details);
                ui.weighted(metadata, night);
                words.addView(metadata);
            } else {
                words.addView(night);
                ui.gap(words, 2);
            }
        }
        String at = next == null ? tr("الموعد غير متاح")
            : (settings.showNightTimes ? tr("الأذان") + "  " : tr("موعد الأذان  ")) + time(next.at)
            + (next.date.isAfter(homeDate) ? (settings.showNightTimes ? " " + tr("  •  غدًا").replace("•", "").trim() : tr("  •  غدًا")) : "");
        TextView adhan = ui.text(at, 13, getColor(R.color.panel_silver_text), false);
        adhan.setIncludeFontPadding(false);
        details.addView(adhan);
        ui.gap(details, 2);
        HijriEngine.Date hijri = HijriEngine.date(homeDate, settings.calendar, settings.hijriAdjustment);
        TextView day = ui.text(hijriLabel(hijri), 13, GOLD, true);
        day.setIncludeFontPadding(false);
        details.addView(day);
    }

    void prayerCard(LinearLayout target, Map<PrayerEngine.Prayer, ZonedDateTime> times,
                    PrayerEngine.Prayer highlight, LocalDate calendarDate) {
        LinearLayout card = ui.card(target);
        boolean todayView = calendarDate == null;
        boolean stacked = todayView && !wideHome();
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            if (prayer.ordinal() != 0) ui.line(card);
            LinearLayout row = ui.row();
            if (todayView) row.setPaddingRelative(ui.dp(1), 0, ui.dp(9), 0);
            else ui.pad(row, 13, 5, 5);
            row.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
            if (prayer == highlight) row.setBackground(ui.shape(SOFT, 0));
            int tint = prayer == highlight ? ACCENT : INK;
            if (todayView) {
                row.addView(prayer == PrayerEngine.Prayer.SUNRISE ? new View(this) : quickQuietControl(prayer),
                        new LinearLayout.LayoutParams(ui.dp(TOUCH_TARGET_DP), ui.dp(TOUCH_TARGET_DP)));
            }
            boolean alertsOff = todayView && PrayerSymbols.alertsOff(settings, prayer);
            boolean adhanOff = todayView && PrayerSymbols.adhanOff(settings, prayer);
            View icon = ui.icon(PrayerSymbols.glyph(prayer, alertsOff),
                    adhanOff ? Ui.RED : prayer == highlight ? ACCENT : SUB, 18);
            if (adhanOff) {
                icon.setContentDescription(tr(alertsOff ? "تنبيهات هذه الصلاة متوقفة" : "الأذان متوقف"));
                icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            }
            LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(ui.dp(32), ui.dp(30));
            iconSize.setMarginEnd(ui.dp(6));
            icon.setBackground(ui.shape(prayer == highlight ? LINE : BG, 9));
            row.addView(icon, iconSize);
            TextView label = ui.text(tr(prayer.label(todayView ? homeDate : calendarDate)), 15, tint, true);
            TextView active = prayer == highlight ? ui.text(tr("القادمة"), 10, ACCENT, true) : null;
            ZonedDateTime at = times.get(prayer);
            TextView timeLabel = ui.number(at == null ? "—" : time(at), 18, tint);
            if (stacked) {
                LinearLayout details = ui.column();
                details.setPaddingRelative(0, ui.dp(3), ui.dp(4), ui.dp(3));
                details.addView(label);
                details.addView(timeLabel);
                if (active != null) details.addView(active);
                ui.weighted(row, details);
            } else {
                ui.weighted(row, label);
                if (active != null) row.addView(active);
                LinearLayout.LayoutParams timeSize = new LinearLayout.LayoutParams(WRAP, WRAP);
                timeSize.setMarginStart(ui.dp(10));
                timeSize.setMarginEnd(ui.dp(6));
                row.addView(timeLabel, timeSize);
            }
            boolean opensSettings = todayView;
            if (opensSettings) {
                ui.action(row, prayer == highlight ? SOFT : Color.TRANSPARENT, 8,
                        () -> openSchedulePrayer(prayer, calendarDate));
            }
            if (todayView) {
                View detailsIcon = ui.icon("back", SUB, 16);
                detailsIcon.setVisibility(opensSettings ? View.VISIBLE : View.INVISIBLE);
                row.addView(detailsIcon);
            }
            card.addView(row);
        }
    }

    private View quickQuietControl(PrayerEngine.Prayer prayer) {
        AppSettings.MuteMode mode = settings.quickQuietModeFor(prayer, homeDate);
        boolean on = mode != AppSettings.MuteMode.OFF;
        boolean locked = settings.prayersLocked();
        LinearLayout control = ui.row();
        control.setGravity(Gravity.CENTER);
        View icon = ui.quietModeIcon(mode, Ui.quietModeColor(mode), 28);
        control.addView(icon, new LinearLayout.LayoutParams(ui.dp(34), ui.dp(32)));
        String title = getString(R.string.prayer_quiet_shortcut, tr(prayer.label(homeDate)));
        int stateLabel = switch (mode) {
            case OFF -> R.string.prayer_quiet_mode_off;
            case VIBRATE -> R.string.prayer_quiet_mode_vibrate;
            case SILENT -> R.string.prayer_quiet_mode_silent;
            case DND -> R.string.prayer_quiet_mode_dnd;
        };
        String state = getString(stateLabel);
        String status = locked ? state + " · " + getString(R.string.prayer_state_locked) : state;
        control.setEnabled(!locked);
        control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        control.setContentDescription(Build.VERSION.SDK_INT >= 30 ? title : title + " · " + status);
        control.setSelected(on);
        if (Build.VERSION.SDK_INT >= 30) control.setStateDescription(status);
        if (!locked) ui.action(control, Color.TRANSPARENT, 9, () -> {
            if (!settings.toggleQuickQuiet(prayer, homeDate)) return;
            AppSettings.MuteMode updated = settings.quickQuietModeFor(prayer, homeDate);
            changed();
            if ((!on && updated != AppSettings.MuteMode.OFF) || updated == AppSettings.MuteMode.DND) {
                preferences.requestQuietAccess();
            }
        });
        return control;
    }

    private void tool(LinearLayout parent, String symbol, String label, String page) {
        LinearLayout cell = ui.column();
        cell.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cell.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        ui.pad(cell, 2, 2, 2);
        View icon = ui.icon(symbol, ACCENT, 23);
        icon.setBackground(ui.shape(SOFT, 8));
        int tileSize = ui.dp(36);
        cell.addView(icon, new LinearLayout.LayoutParams(tileSize, tileSize));
        TextView caption = ui.text(label, 11, INK, true);
        caption.setGravity(Gravity.CENTER);
        caption.setIncludeFontPadding(false);
        caption.setPadding(0, ui.dp(2), 0, 0);
        cell.addView(caption);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, MATCH, 1);
        if (parent.getChildCount() > 0) params.setMarginStart(ui.dp(7));
        parent.addView(cell, params);
        ui.action(cell, Color.TRANSPARENT, 8, () -> companion(page));
    }

    private void companion(String page) {
        if ("dhikr".equals(page)) {
            startActivity(new Intent(this, AdhkarActivity.class));
            return;
        }
        if ("moon".equals(page)) {
            startActivity(new Intent(this, MoonActivity.class));
            return;
        }
        if ("events".equals(page)) {
            schedules.openEvents();
            openTab(1);
            return;
        }
        startActivity(new Intent(this, CompanionActivity.class).putExtra("page", page)
            .putExtra("latitude", settings.latitude).putExtra("longitude", settings.longitude)
            .putExtra("locationName", L10n.city(settings.city)).putExtra("zone", settings.zoneId));
    }

    void note(LinearLayout container, String content) {
        TextView text = ui.text(content, 13, SUB, false);
        ui.pad(text, 3, 7, 6);
        container.addView(text);
    }

    void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    View shareDayControl(java.util.function.Supplier<LocalDate> date) {
        View share = ui.icon("share", ACCENT, 20);
        share.setContentDescription(getString(R.string.share_day));
        share.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        int target = ui.dp(TOUCH_TARGET_DP);
        share.setLayoutParams(new LinearLayout.LayoutParams(target, target));
        ui.action(share, Color.TRANSPARENT, CONTROL_RADIUS_DP,
                () -> sharePrayerImage(PrayerShareImage.day(this, settings, date.get())));
        return share;
    }

    void sharePrayerImage(PrayerShareImage.Plan plan) {
        if (sharingImage) return;
        sharingImage = true;
        var owner = new WeakReference<>(this);
        var application = getApplicationContext();
        SHARE_IMAGES.execute(() -> {
            Intent send;
            try {
                send = PrayerShareFiles.createIntent(application, plan);
            } catch (IOException | RuntimeException unavailable) {
                send = null;
            }
            MainActivity activity = owner.get();
            if (activity == null) return;
            Intent ready = send;
            activity.runOnUiThread(() -> activity.openPrayerShare(ready));
        });
    }

    private void openPrayerShare(Intent send) {
        sharingImage = false;
        if (isFinishing() || isDestroyed()) return;
        if (send == null) {
            toast(getString(R.string.share_prayer_image_failed));
            return;
        }
        try {
            startActivity(Intent.createChooser(send, getString(R.string.share_prayer_image)));
        } catch (android.content.ActivityNotFoundException unavailable) {
            toast(getString(R.string.share_prayer_image_failed));
        }
    }

    private void updateCountdown(Instant now) {
        if (next == null || countdown == null) return;
        long seconds = Math.max(0, Duration.between(now, next.at.toInstant()).getSeconds());
        countdown.setText(digits(String.format(Locale.ROOT, "%02d:%02d:%02d",
            seconds / 3600, (seconds / 60) % 60, seconds % 60)));
    }

    String time(ZonedDateTime value) {
        return ClockFormat.time(settings, value);
    }

    String clockTime(int hour, int minute) {
        return ClockFormat.clock(settings, hour, minute);
    }


}
