package com.awqat.masjid;

import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;

/** Per-instance visibility, appearance, and tap controls for the compact widgets. */
public final class PrayerWidgetSettingsActivity extends LocalizedActivity {
    static final String ACTION_EDIT_EXISTING = "com.awqat.masjid.EDIT_PRAYER_WIDGET";
    private static final String STATE_SCROLL = "prayer_widget_settings_scroll";
    private static final String STATE_COLOR = "prayer_widget_settings_color";
    private static final String STATE_ACTION = "prayer_widget_settings_action";
    private static final String STATE_OPACITY = "prayer_widget_settings_opacity";
    private static final String STATE_INPUT_PREFIX = "prayer_widget_settings_input_";
    private static final String STATE_CHECK_PREFIX = "prayer_widget_settings_check_";

    private int widgetId;
    private Class<?> provider;
    private boolean daily;
    private boolean qibla;
    private boolean live;
    private boolean dark;
    private Ui ui;
    private AppSettings appSettings;
    private PrayerWidgetOptions saved;
    private int backgroundColor;
    private int opacity;
    private WidgetInteractionSettings.TapAction tapAction;
    private ScrollView scroll;
    private FrameLayout preview;
    private TextView saveButton;
    private View saveGap;
    private NumberControl dateSize;
    private NumberControl titleSize;
    private NumberControl valueSize;
    private NumberControl detailSize;
    private NumberControl namesSize;
    private NumberControl timesSize;
    private NumberControl opacityControl;
    private final java.util.Map<String, CheckBox> checks = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, NumberControl> numbers = new java.util.LinkedHashMap<>();
    private boolean launcherConfiguration;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        launcherConfiguration = AppWidgetManager.ACTION_APPWIDGET_CONFIGURE.equals(getIntent().getAction());
        setResult(RESULT_CANCELED, resultIntent());
        AppWidgetManager manager = AppWidgetManager.getInstance(getApplicationContext());
        AppWidgetProviderInfo info = null;
        try {
            if (widgetId > AppWidgetManager.INVALID_APPWIDGET_ID && manager != null) {
                info = manager.getAppWidgetInfo(widgetId);
            }
        } catch (SecurityException | IllegalStateException unavailable) {
            finish();
            return;
        }
        if (info == null || info.provider == null || !getPackageName().equals(info.provider.getPackageName())) {
            finish();
            return;
        }
        provider = providerClass(info.provider.getClassName());
        if (provider == null) {
            finish();
            return;
        }
        daily = provider == PrayerWidget.class;
        qibla = provider == PrayerWidget.Qibla.class;
        live = provider == PrayerWidget.Countdown.class || provider == PrayerWidget.Clock.class
                || provider == PrayerWidget.Iqama.class;

        appSettings = new AppSettings(this);
        dark = applyAppearance(appSettings);
        Ui.applyColors(this, dark);
        ui = new Ui(this);
        saved = PrayerWidgetOptions.load(this, widgetId);
        backgroundColor = state == null ? saved.backgroundColor() : state.getInt(STATE_COLOR, saved.backgroundColor());
        opacity = state == null ? saved.opacity() : state.getInt(STATE_OPACITY, saved.opacity());
        tapAction = state == null ? saved.tapAction()
                : AppSettings.readEnum(saved.tapAction(), state.getString(STATE_ACTION, ""));
        buildPage(info, state);
    }

    private void buildPage(AppWidgetProviderInfo info, Bundle state) {
        LinearLayout root = ui.column();
        root.setBackgroundColor(Ui.BG);
        Ui.insetPage(getWindow(), root, dark);
        LinearLayout header = ui.row();
        TextView back = ui.quietButton(L10n.previousArrow(), this::finish);
        back.setContentDescription(L10n.tr("رجوع إلى إعدادات التطبيقات المصغرة"));
        header.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        String widgetTitle = PrayerWidget.widgetLabel(this, info.provider);
        TextView title = ui.text(widgetTitle, 21, Ui.INK, true);
        header.addView(title, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        ui.pad(header, 12, 4, 4);
        root.addView(header);

        preview = new FrameLayout(this);
        preview.setContentDescription(getString(R.string.widget_settings_preview));
        int previewHeight = Math.max(95, Math.min(160, getResources().getConfiguration().screenHeightDp / 5));
        LinearLayout.LayoutParams previewSize = new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(previewHeight));
        previewSize.setMargins(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(10));
        root.addView(preview, previewSize);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        LinearLayout page = ui.column();
        int inset = Math.max(20, (getResources().getConfiguration().screenWidthDp - 560) / 2);
        ui.pad(page, inset, 4, 16);
        scroll.addView(page, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));

        addVisibility(page, state);
        addTextSizes(page, state);
        addBackground(page, state);
        addTap(page, state);

        LinearLayout footer = ui.row();
        footer.setBackgroundColor(Ui.BG);
        ui.pad(footer, inset, 7, 10);
        TextView cancel = ui.button(getString(R.string.widget_settings_cancel), false, this::finish);
        footer.addView(cancel, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        saveGap = new View(this);
        footer.addView(saveGap, new LinearLayout.LayoutParams(ui.dp(8), 1));
        saveButton = ui.button(getString(R.string.settings_save), true, this::save);
        footer.addView(saveButton, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        root.addView(footer);
        if (Build.VERSION.SDK_INT >= 30) {
            footer.setOnApplyWindowInsetsListener((view, insets) -> {
                int bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).bottom;
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                view.setPaddingRelative(ui.dp(inset), ui.dp(7), ui.dp(inset),
                        ui.dp(10) + Math.max(0, keyboard - bars));
                return insets;
            });
        }
        setContentView(root);
        renderPreview();
        updateSaveVisibility();
        if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt(STATE_SCROLL, 0)));
    }

    private void addVisibility(LinearLayout page, Bundle state) {
        ui.title(page, getString(R.string.widget_settings_contents));
        LinearLayout card = ui.card(page);
        addCheck(card, state, "hijri", R.string.widget_settings_show_hijri, saved.hijriVisible(), true);
        addCheck(card, state, "gregorian", R.string.widget_settings_show_gregorian, saved.gregorianVisible(), true);
        if (daily) {
            ui.line(card);
            addCheck(card, state, "city", R.string.widget_settings_show_city, saved.cityVisible(), true);
            ui.line(card);
            addCheck(card, state, "names", R.string.widget_settings_show_prayer_names, saved.prayerNamesVisible(), true);
            ui.line(card);
            addCheck(card, state, "times", R.string.widget_settings_show_prayer_times, saved.prayerTimesVisible(), true);
        } else {
            if (qibla) {
                ui.line(card);
                addCheck(card, state, "value", R.string.widget_settings_show_value, saved.valueVisible(), true);
            }
            ui.line(card);
            addCheck(card, state, "title", R.string.widget_settings_show_title, saved.titleVisible(), true);
            ui.line(card);
            addCheck(card, state, "detail", R.string.widget_settings_show_detail, saved.detailVisible(), true);
            if (live) {
                ui.line(card);
                addCheck(card, state, "live", R.string.widget_settings_show_live, saved.liveValueVisible(), true);
            }
        }
    }

    private void addTextSizes(LinearLayout page, Bundle state) {
        ui.gap(page, 14);
        ui.title(page, getString(R.string.widget_settings_text_size));
        LinearLayout card = ui.card(page);
        dateSize = addNumber(card, state, "date_size", R.string.widget_settings_date_size, saved.dateSize());
        if (daily) {
            ui.line(card);
            namesSize = addNumber(card, state, "name_size", R.string.widget_settings_prayer_names_size,
                    saved.prayerNameSize());
            ui.line(card);
            timesSize = addNumber(card, state, "time_size", R.string.widget_settings_prayer_times_size,
                    saved.prayerTimeSize());
        } else {
            ui.line(card);
            titleSize = addNumber(card, state, "title_size", R.string.widget_settings_title_size, saved.titleSize());
            if (qibla) {
                ui.line(card);
                valueSize = addNumber(card, state, "value_size", R.string.widget_settings_value_size, saved.valueSize());
            } else if (live) {
                ui.line(card);
                valueSize = addNumber(card, state, "value_size", R.string.widget_settings_live_size, saved.valueSize());
            }
            ui.line(card);
            detailSize = addNumber(card, state, "detail_size", R.string.widget_settings_detail_size, saved.detailSize());
        }
    }

    private void addBackground(LinearLayout page, Bundle state) {
        ui.gap(page, 14);
        ui.title(page, getString(R.string.widget_day_palette));
        LinearLayout card = ui.card(page);
        TextView color = ui.button(getString(R.string.widget_settings_choose_color), false, this::chooseColor);
        card.addView(color, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        ui.line(card);
        opacityControl = new NumberControl(this, ui, getString(R.string.widget_day_opacity), 0, 100,
                state == null ? opacity : state.getInt(STATE_OPACITY, opacity),
                state == null ? null : state.getString(STATE_INPUT_PREFIX + "opacity"));
        opacityControl.field().setTextSize(18);
        card.addView(opacityControl.withLabel(ui, getString(R.string.widget_day_opacity)),
                new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        opacityControl.field().addTextChangedListener(previewWatcher());
    }

    private void addTap(LinearLayout page, Bundle state) {
        ui.gap(page, 14);
        ui.title(page, getString(R.string.widget_settings_tap_title));
        LinearLayout card = ui.card(page);
        addTapChoice(card, WidgetInteractionSettings.TapAction.SETTINGS, R.string.widget_settings_tap_settings);
        ui.line(card);
        addTapChoice(card, WidgetInteractionSettings.TapAction.NONE, R.string.widget_settings_tap_none);
    }

    private void addTapChoice(LinearLayout card, WidgetInteractionSettings.TapAction action, int label) {
        android.widget.RadioButton radio = new android.widget.RadioButton(this);
        radio.setText(label);
        radio.setTextColor(Ui.INK);
        radio.setLayoutDirection(L10n.layout());
        radio.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        radio.setChecked(tapAction == action);
        radio.setMinHeight(ui.dp(Ui.TOUCH_TARGET_DP));
        radio.setContentDescription(getString(label));
        card.addView(radio);
        radio.setOnClickListener(view -> {
            tapAction = action;
            updateTapChoices(card);
            updatePreview();
        });
    }

    private void updateTapChoices(LinearLayout card) {
        if (card.getChildCount() < 2) return;
        for (int index = 0; index < card.getChildCount(); index++) {
            View item = card.getChildAt(index);
            if (item instanceof android.widget.RadioButton radio) {
                radio.setChecked(index == 0
                        ? tapAction == WidgetInteractionSettings.TapAction.SETTINGS
                        : tapAction == WidgetInteractionSettings.TapAction.NONE);
            }
        }
    }

    private void addCheck(LinearLayout card, Bundle state, String key, int label, boolean initial, boolean enabled) {
        boolean checked = state == null ? initial : state.getBoolean(STATE_CHECK_PREFIX + key, initial);
        CheckBox item = new CheckBox(this);
        item.setText(label);
        item.setTextSize(15);
        item.setTextColor(enabled ? Ui.INK : Ui.SUB);
        item.setTextDirection(L10n.direction());
        item.setChecked(checked);
        item.setEnabled(enabled);
        item.setMinHeight(ui.dp(Ui.TOUCH_TARGET_DP));
        item.setContentDescription(getString(label));
        checks.put(key, item);
        card.addView(item, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        item.setOnCheckedChangeListener((button, value) -> updatePreview());
    }

    private NumberControl addNumber(LinearLayout card, Bundle state, String key, int label, int initial) {
        NumberControl control = new NumberControl(this, ui, getString(label), 1, 100, initial,
                state == null ? null : state.getString(STATE_INPUT_PREFIX + key));
        control.field().setTextSize(18);
        numbers.put(key, control);
        card.addView(control.withLabel(ui, getString(label)), new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        control.field().addTextChangedListener(previewWatcher());
        return control;
    }

    private TextWatcher previewWatcher() {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                updatePreview();
            }
            @Override public void afterTextChanged(Editable text) {}
        };
    }

    private void chooseColor() {
        LinearLayout content = ui.column();
        ui.pad(content, 14, 12, 12);
        WidgetColorPicker picker = new WidgetColorPicker(this, ui, backgroundColor, color -> {
            backgroundColor = color;
            renderPreview();
        });
        content.addView(picker, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.widget_day_palette)
                .setView(content).setNegativeButton(R.string.widget_day_cancel, null)
                .setPositiveButton(R.string.widget_day_apply_color, null).create();
        ui.showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!picker.isValid()) return;
            backgroundColor = picker.color();
            renderPreview();
            updateSaveVisibility();
            dialog.dismiss();
        });
    }

    private PrayerWidgetOptions selected() {
        return new PrayerWidgetOptions(backgroundColor, opacityValue(), checked("hijri"), checked("gregorian"),
                checked("title"), checked("value"), checked("detail"), checked("city"), checked("names"),
                checked("times"), checked("live"), value(dateSize, saved.dateSize()),
                value(titleSize, saved.titleSize()), value(valueSize, saved.valueSize()),
                value(detailSize, saved.detailSize()), value(namesSize, saved.prayerNameSize()),
                value(timesSize, saved.prayerTimeSize()), tapAction);
    }

    private boolean checked(String key) {
        CheckBox check = checks.get(key);
        return check == null ? fallback(key) : check.isChecked();
    }

    private boolean fallback(String key) {
        return switch (key) {
            case "hijri" -> saved.hijriVisible();
            case "gregorian" -> saved.gregorianVisible();
            case "title" -> saved.titleVisible();
            case "value" -> saved.valueVisible();
            case "detail" -> saved.detailVisible();
            case "city" -> saved.cityVisible();
            case "names" -> saved.prayerNamesVisible();
            case "times" -> saved.prayerTimesVisible();
            case "live" -> saved.liveValueVisible();
            default -> false;
        };
    }

    private int opacityValue() {
        Integer value = opacityControl == null ? opacity : opacityControl.value();
        return value == null ? opacity : value;
    }

    private int value(NumberControl control, int fallback) {
        if (control == null) return fallback;
        Integer value = control.value();
        return value == null ? control.lastValidValue() : value;
    }

    private void renderPreview() {
        if (preview == null || provider == null || saved == null) return;
        preview.removeAllViews();
        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, Math.max(124,
                getResources().getConfiguration().screenWidthDp - 40));
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 130);
        android.widget.RemoteViews remote = PrayerWidget.views(this, provider, appSettings, Instant.now(), 130,
                selected(), widgetId, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH));
        remote.setOnClickPendingIntent(R.id.widget_root, null);
        preview.addView(remote.apply(this, preview), new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
    }

    private void updatePreview() {
        renderPreview();
        updateSaveVisibility();
    }

    private void updateSaveVisibility() {
        if (saveButton == null || saved == null) return;
        boolean changed = !selected().equals(saved);
        boolean show = launcherConfiguration || changed;
        saveButton.setText(changed ? R.string.settings_save : R.string.widget_settings_done);
        saveButton.setVisibility(show ? View.VISIBLE : View.GONE);
        saveGap.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void save() {
        PrayerWidgetOptions options = selected();
        if (options.equals(saved) && !launcherConfiguration) return;
        if (!options.equals(saved)) options.save(this, widgetId);
        PrayerWidget.updateWidgetInstance(this, widgetId);
        setResult(RESULT_OK, resultIntent());
        finish();
    }

    private Intent resultIntent() {
        return new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
    }

    private Class<?> providerClass(String name) {
        for (Class<?> candidate : PrayerWidget.PROVIDERS) {
            if (candidate != PrayerDayWidget.class && candidate.getName().equals(name)) return candidate;
        }
        return null;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt(STATE_SCROLL, scroll == null ? 0 : scroll.getScrollY());
        state.putInt(STATE_COLOR, backgroundColor);
        state.putInt(STATE_OPACITY, opacityValue());
        state.putString(STATE_ACTION, tapAction.name());
        for (var entry : checks.entrySet()) state.putBoolean(STATE_CHECK_PREFIX + entry.getKey(), entry.getValue().isChecked());
        for (var entry : numbers.entrySet()) state.putString(STATE_INPUT_PREFIX + entry.getKey(), entry.getValue().text());
        super.onSaveInstanceState(state);
    }
}
