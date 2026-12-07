package com.awqat.masjid;

import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Map;

import static com.awqat.masjid.PrayerDayWidgetOptions.CalendarDisplay;
import static com.awqat.masjid.PrayerDayWidgetOptions.FontSize;

public final class PrayerDayWidgetSettingsActivity extends LocalizedActivity {
    static final String ACTION_EDIT_EXISTING = "com.awqat.masjid.EDIT_PRAYER_DAY_WIDGET";
    private static final String BASE_COLOR = "preview_base_color";
    private static final String COLOR_EDIT = "preview_color_edit";
    private static final String FONT_SIZE = "preview_font_size";
    private static final String SHOW_TITLE = "preview_show_title";
    private static final String TITLE = "preview_title";
    private static final String HIJRI = "preview_hijri";
    private static final String GREGORIAN = "preview_gregorian";
    private static final String TRANSPARENCY = "preview_transparency";
    private static final String TRANSPARENCY_INPUT = "preview_transparency_input";
    private static final String TRANSPARENCY_CURSOR_START = "preview_transparency_cursor_start";
    private static final String TRANSPARENCY_CURSOR_END = "preview_transparency_cursor_end";
    private static final String VISIBLE = "visible";
    private static final String SIZE = "size";
    private static final FontSize[] SIZES = FontSize.values();
    private int widgetId;
    private Ui ui;
    private PrayerDayWidgetOptions savedOptions;
    private boolean requiresChanges;
    private int baseColor;
    private FontSize fontSize;
    private CheckBox showTitle;
    private EditText customTitle;
    private DateControls hijri;
    private DateControls gregorian;
    private NumberControl transparency;
    private TextView transparencyError;
    private TextView saveButton;
    private View saveGap;
    private View swatchRow;
    private View swatch;
    private TextView swatchCode;
    private PreviewContent previewContent;
    private WidgetPreview preview;
    private AlertDialog colorDialog;
    private WidgetColorPicker colorPicker;
    private WidgetPreview colorPreview;

    @Override protected void onCreate(Bundle savedState) {
        AppSettings settings = new AppSettings(this);
        boolean dark = applyAppearance(settings);
        super.onCreate(savedState);
        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        setResult(RESULT_CANCELED, widgetResult());
        if (!isDayWidget()) {
            finish();
            return;
        }

        savedOptions = PrayerDayWidgetOptions.load(this, widgetId);
        requiresChanges = ACTION_EDIT_EXISTING.equals(getIntent().getAction());
        baseColor = savedState == null ? savedOptions.baseColor()
                : savedState.getInt(BASE_COLOR, savedOptions.baseColor());
        fontSize = savedState == null ? savedOptions.fontSize()
                : AppSettings.readEnum(savedOptions.fontSize(), savedState.getString(FONT_SIZE, ""));
        boolean titleVisible = savedState == null ? savedOptions.showTitle()
                : savedState.getBoolean(SHOW_TITLE, savedOptions.showTitle());
        String title = savedState == null ? savedOptions.customTitle()
                : savedState.getString(TITLE, savedOptions.customTitle());
        int backgroundTransparency = savedState == null ? savedOptions.transparency()
                : savedState.getInt(TRANSPARENCY, savedOptions.transparency());
        String transparencyInput = savedState == null ? null : savedState.getString(TRANSPARENCY_INPUT);

        Ui.applyColors(this, dark);
        ui = new Ui(this);
        setTitle(R.string.widget_day_settings);
        showPage(settings, dark, titleVisible, title, restoreDate(savedState, HIJRI, savedOptions.hijri()),
                restoreDate(savedState, GREGORIAN, savedOptions.gregorian()), backgroundTransparency, transparencyInput);
        if (savedState != null) {
            Bundle colorEdit = savedState.getBundle(COLOR_EDIT);
            if (colorEdit == null) {
                transparency.restoreSelection(savedState.getInt(TRANSPARENCY_CURSOR_START, -1),
                        savedState.getInt(TRANSPARENCY_CURSOR_END, -1));
            } else {
                openColorPicker(colorEdit);
            }
        }
    }

    private boolean isDayWidget() {
        if (widgetId <= AppWidgetManager.INVALID_APPWIDGET_ID) return false;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(getApplicationContext());
            if (manager == null) return false;
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(widgetId);
            return info != null && new ComponentName(this, PrayerDayWidget.class).equals(info.provider);
        } catch (SecurityException | IllegalStateException unavailable) {
            return false;
        }
    }

    private void showPage(AppSettings settings, boolean dark, boolean titleVisible, String title,
                          CalendarDisplay hijriDraft, CalendarDisplay gregorianDraft, int backgroundTransparency,
                          String transparencyInput) {
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        LinearLayout root = ui.column();
        root.setBackgroundColor(Ui.BG);
        Ui.insetPage(getWindow(), root, dark);

        int inset = Math.max(20, (getResources().getConfiguration().screenWidthDp - 560) / 2);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        LinearLayout page = ui.column();
        page.setFocusableInTouchMode(true);
        ui.pad(page, inset, 18, 16);
        scroll.addView(page, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        ui.title(page, getString(R.string.widget_day_settings));
        addPreview(page, settings);
        ui.gap(page, 18);

        LinearLayout background = ui.card(page);
        addColorSwatch(background);
        ui.line(background);
        addTransparency(background, backgroundTransparency, transparencyInput);
        ui.gap(page, 18);
        ui.title(page, getString(R.string.widget_day_dates));
        LinearLayout dates = ui.card(page);
        hijri = new DateControls(dates, R.string.widget_day_hijri_visible,
                R.string.widget_day_hijri_size_description, hijriDraft);
        ui.line(dates);
        gregorian = new DateControls(dates, R.string.widget_day_gregorian_visible,
                R.string.widget_day_gregorian_size_description, gregorianDraft);
        ui.gap(page, 18);

        ui.title(page, getString(R.string.widget_day_font));
        addFontChoices(ui.card(page));
        ui.gap(page, 14);
        addTitleSettings(ui.card(page), titleVisible, title);

        LinearLayout footer = ui.row();
        footer.setBackgroundColor(Ui.BG);
        ui.pad(footer, inset, 6, 10);
        ui.weighted(footer, ui.button(getString(R.string.widget_day_cancel), false, this::finish));
        saveGap = new View(this);
        footer.addView(saveGap, new LinearLayout.LayoutParams(ui.dp(8), 1));
        saveButton = ui.button(getString(R.string.settings_save), true, this::saveOptions);
        ui.weighted(footer, saveButton);
        if (Build.VERSION.SDK_INT >= 30) {
            footer.setOnApplyWindowInsetsListener((view, insets) -> {
                int bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).bottom;
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                view.setPaddingRelative(ui.dp(inset), ui.dp(6), ui.dp(inset),
                        ui.dp(10) + Math.max(0, keyboard - bars));
                return insets;
            });
        }
        root.addView(footer);
        updatePreview();
        setContentView(root);
    }

    private void addPreview(LinearLayout page, AppSettings settings) {
        Instant now = Instant.now();
        PrayerStatusWindow schedule = PrayerStatusWindow.forWidget(settings, now);
        LocalDate date = schedule == null ? now.atZone(settings.zone()).toLocalDate() : schedule.slot.date;
        PrayerEngine.Prayer first = PrayerEngine.Prayer.FAJR;
        Map<PrayerEngine.Prayer, ZonedDateTime> times = settings.prayerTimes(date);
        ZonedDateTime fajr = times.get(first);
        previewContent = new PreviewContent(
                DisplayFormat.hijriLabel(HijriEngine.date(date, settings.calendar, settings.hijriAdjustment)),
                PrayerWidget.gregorianDate(settings, date), L10n.tr(first.label),
                fajr == null ? "—" : ClockFormat.time(settings, fajr));
        preview = new WidgetPreview(previewContent);
        page.addView(preview, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
    }

    private record PreviewContent(String hijri, String gregorian, String prayer, String time) {}

    private final class WidgetPreview extends FrameLayout {
        private final LinearLayout surface;
        private final TextView hijriDate;
        private final TextView gregorianDate;
        private final TextView title;
        private final TextView prayer;
        private final TextView time;

        WidgetPreview(PreviewContent labels) {
            super(PrayerDayWidgetSettingsActivity.this);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            surface = ui.column();
            ui.pad(surface, 14, 11, 11);
            addView(surface, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            hijriDate = header(labels.hijri(), true);
            hijriDate.setId(R.id.widget_day_preview_hijri);
            gregorianDate = header(labels.gregorian(), false);
            gregorianDate.setId(R.id.widget_day_preview_gregorian);
            title = header("", true);
            LinearLayout times = ui.row();
            ui.pad(times, 1, 4, 1);
            prayer = ui.text(labels.prayer(), 14, Ui.INK, true);
            ui.weighted(times, prayer);
            time = ui.number(labels.time(), 14, Ui.SUB);
            times.addView(time);
            surface.addView(times);
        }

        private TextView header(String label, boolean bold) {
            TextView text = ui.text(label, 13, Ui.INK, bold);
            text.setGravity(Gravity.CENTER);
            text.setMaxLines(1);
            text.setEllipsize(TextUtils.TruncateAt.END);
            surface.addView(text, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            return text;
        }

        void render(PrayerDayWidgetOptions options) {
            var appearance = options.appearance();
            // A sample backing surface keeps changes to transparency visible here.
            int[] backdrop = appearance.light() ? new int[]{0xFFE3E7EC, 0xFFACAFC0}
                    : new int[]{0xFF343747, 0xFF52596F};
            GradientDrawable sample = new GradientDrawable(GradientDrawable.Orientation.TL_BR, backdrop);
            sample.setCornerRadius(ui.dp(Ui.CARD_RADIUS_DP));
            setBackground(sample);
            surface.setBackground(ui.shape(options.backgroundColor(), Ui.CARD_RADIUS_DP));
            renderDate(hijriDate, options.hijri(), appearance.title());
            renderDate(gregorianDate, options.gregorian(), appearance.secondary());
            title.setVisibility(options.hasVisibleTitle() ? View.VISIBLE : View.GONE);
            title.setText(options.customTitle());
            title.setTextColor(appearance.title());
            title.setTextSize(16 * options.fontSize().scale);
            prayer.setTextColor(appearance.text());
            prayer.setTextSize(14 * options.fontSize().scale);
            time.setTextColor(appearance.secondary());
            time.setTextSize(14 * options.fontSize().scale);
        }
    }

    private void addTransparency(LinearLayout card, int initialValue, String initialText) {
        LinearLayout settings = ui.column();
        ui.pad(settings, 12, 7, 2);
        card.addView(settings);
        String label = getString(R.string.widget_day_transparency);
        settings.addView(ui.text(label, 15, Ui.INK, true));
        ui.gap(settings, 5);
        transparency = new NumberControl(this, ui, label, 0, PrayerDayWidgetOptions.MAX_TRANSPARENCY,
                initialValue, initialText, false);
        transparency.field().setTextSize(18);
        settings.addView(transparency, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        String range = getString(R.string.prayer_inline_number_range, DisplayFormat.digits(0),
                DisplayFormat.digits(PrayerDayWidgetOptions.MAX_TRANSPARENCY));
        transparencyError = ui.text(range, 13, Ui.RED, false);
        transparencyError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        settings.addView(transparencyError);
        transparency.field().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { updatePreview(); }
        });
    }

    private final class DateControls {
        private final Switch visible;
        private final TextView[] sizes = new TextView[SIZES.length];
        private FontSize size;

        DateControls(LinearLayout card, int visibilityLabel, int sizeDescription, CalendarDisplay draft) {
            size = draft.size();
            LinearLayout section = ui.column();
            ui.pad(section, 12, 3, 9);
            card.addView(section);

            visible = new Switch(PrayerDayWidgetSettingsActivity.this);
            visible.setText(visibilityLabel);
            visible.setTextSize(15);
            visible.setTextColor(Ui.INK);
            visible.setTextDirection(L10n.direction());
            visible.setMinHeight(ui.dp(Ui.TOUCH_TARGET_DP));
            visible.setChecked(draft.visible());
            section.addView(visible, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

            LinearLayout choices = ui.row();
            ui.segments(choices);
            for (FontSize value : SIZES) {
                String label = getString(value.label);
                TextView button = ui.quietButton(label, null);
                button.setContentDescription(getString(sizeDescription, label));
                sizes[value.ordinal()] = button;
                ui.weighted(choices, button);
            }
            section.addView(choices);
            syncSizes();
            visible.setOnCheckedChangeListener((view, checked) -> {
                syncSizes();
                updatePreview();
            });
        }

        private void syncSizes() {
            boolean enabled = visible.isChecked();
            for (FontSize value : SIZES) {
                TextView button = sizes[value.ordinal()];
                ui.styleSegment(button, size == value, () -> {
                    size = value;
                    syncSizes();
                    updatePreview();
                });
                button.setEnabled(enabled);
                button.setAlpha(enabled ? 1f : .55f);
            }
        }

        CalendarDisplay selection() {
            return new CalendarDisplay(visible.isChecked(), size);
        }
    }

    private void addFontChoices(LinearLayout card) {
        RadioGroup choices = new RadioGroup(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        ui.pad(choices, 12, 4, 4);
        card.addView(choices);
        int checkedId = View.NO_ID;
        for (FontSize value : SIZES) {
            RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setText(value.label);
            option.setTextSize(15);
            option.setTextColor(Ui.INK);
            option.setTextDirection(L10n.direction());
            option.setMinimumHeight(ui.dp(Ui.TOUCH_TARGET_DP));
            choices.addView(option, new RadioGroup.LayoutParams(Ui.MATCH, Ui.WRAP));
            if (value == fontSize) checkedId = option.getId();
        }
        choices.check(checkedId);
        choices.setOnCheckedChangeListener((group, id) -> {
            for (int index = 0; index < SIZES.length; index++) {
                if (group.getChildAt(index).getId() == id) {
                    fontSize = SIZES[index];
                    updatePreview();
                    return;
                }
            }
        });
    }

    private void addColorSwatch(LinearLayout card) {
        LinearLayout row = ui.row();
        row.setId(R.id.widget_color_open);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(54));
        ui.pad(row, 12, 4, 12);
        ui.weighted(row, ui.text(getString(R.string.widget_day_palette), 15, Ui.INK, true));
        swatchCode = ui.number("", 13, Ui.SUB);
        row.addView(swatchCode);
        swatch = new View(this);
        var bounds = new LinearLayout.LayoutParams(ui.dp(34), ui.dp(28));
        bounds.setMarginStart(ui.dp(10));
        row.addView(swatch, bounds);
        for (int i = 0; i < row.getChildCount(); i++) {
            row.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        row.setFocusable(true);
        row.setOnClickListener(view -> openColorPicker(null));
        android.util.TypedValue selectable = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, selectable, true)) {
            row.setBackgroundResource(selectable.resourceId);
        }
        swatchRow = row;
        card.addView(row, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
    }

    private void openColorPicker(Bundle draft) {
        if (colorDialog != null) return;
        LinearLayout content = ui.column();
        ui.pad(content, 16, 16, 16);
        content.setFocusableInTouchMode(true);
        ui.title(content, getString(R.string.widget_day_palette));
        ui.gap(content, 4);
        colorPreview = new WidgetPreview(previewContent);
        content.addView(colorPreview, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        ui.gap(content, 14);
        colorPicker = new WidgetColorPicker(this, ui, baseColor, this::updateColorSample);
        content.addView(colorPicker, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        colorDialog = new AlertDialog.Builder(this)
                .setView(scroll)
                .setNegativeButton(R.string.widget_day_cancel, null)
                .setPositiveButton(R.string.widget_day_apply_color, null)
                .create();
        colorDialog.setOnDismissListener(ignored -> {
            colorDialog = null;
            colorPicker = null;
            colorPreview = null;
        });
        ui.showDialog(colorDialog);
        colorDialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        content.requestFocus();
        colorDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!colorPicker.isValid()) return;
            baseColor = colorPicker.color();
            updatePreview();
            colorDialog.dismiss();
        });
        if (draft != null) colorPicker.restoreState(draft);
        updateColorSample(colorPicker.color());
    }

    private void updateColorSample(int color) {
        if (colorPreview != null) colorPreview.render(selectedOptions(color));
        if (colorDialog != null && colorPicker != null && colorDialog.isShowing()) {
            colorDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(colorPicker.isValid());
        }
    }

    private void addTitleSettings(LinearLayout card, boolean titleVisible, String title) {
        ui.pad(card, 12, 4, 9);
        showTitle = new CheckBox(this);
        showTitle.setText(R.string.widget_day_show_title);
        showTitle.setTextSize(15);
        showTitle.setTextColor(Ui.INK);
        showTitle.setTextDirection(L10n.direction());
        showTitle.setMinimumHeight(ui.dp(Ui.TOUCH_TARGET_DP));
        showTitle.setChecked(titleVisible);
        card.addView(showTitle, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        customTitle = new EditText(this);
        customTitle.setId(View.generateViewId());
        customTitle.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        customTitle.setSingleLine(true);
        customTitle.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PrayerDayWidgetOptions.MAX_TITLE_LENGTH)});
        customTitle.setTextColor(Ui.INK);
        customTitle.setHintTextColor(Ui.SUB);
        customTitle.setHint(getString(R.string.widget_day_custom_title_hint));
        customTitle.setTextSize(15);
        customTitle.setText(title);
        ui.field(customTitle, false);
        TextView titleLabel = ui.text(getString(R.string.widget_day_custom_title), 13, Ui.SUB, true);
        titleLabel.setLabelFor(customTitle.getId());
        ui.pad(titleLabel, 1, 3, 5);
        card.addView(titleLabel);
        card.addView(customTitle, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        titleLabel.setVisibility(titleVisible ? View.VISIBLE : View.GONE);
        customTitle.setVisibility(titleVisible ? View.VISIBLE : View.GONE);
        showTitle.setOnCheckedChangeListener((button, checked) -> {
            titleLabel.setVisibility(checked ? View.VISIBLE : View.GONE);
            customTitle.setVisibility(checked ? View.VISIBLE : View.GONE);
            updatePreview();
        });
        customTitle.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { updatePreview(); }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private void updatePreview() {
        PrayerDayWidgetOptions options = selectedOptions(baseColor);
        preview.render(options);
        GradientDrawable sample = ui.shape(baseColor, 7);
        sample.setStroke(ui.dp(1), Ui.LINE);
        swatch.setBackground(sample);
        String code = WidgetColorPicker.hex(baseColor);
        swatchCode.setText(code);
        swatchRow.setContentDescription(getString(R.string.widget_day_choose_color, code));
        int saveVisibility = !requiresChanges || !options.equals(savedOptions) ? View.VISIBLE : View.GONE;
        boolean numberValid = transparency.value() != null;
        transparencyError.setVisibility(numberValid ? View.GONE : View.VISIBLE);
        saveButton.setEnabled(numberValid);
        saveButton.setVisibility(saveVisibility);
        saveGap.setVisibility(saveVisibility);
    }

    private void renderDate(TextView view, CalendarDisplay calendar, int color) {
        view.setVisibility(calendar.visible() ? View.VISIBLE : View.GONE);
        view.setTextSize(13 * calendar.size().scale);
        view.setTextColor(color);
    }

    private PrayerDayWidgetOptions selectedOptions(int color) {
        return new PrayerDayWidgetOptions(savedOptions.palette(), fontSize, showTitle.isChecked(), customTitle.getText().toString(),
                hijri.selection(), gregorian.selection(), transparency.sliderValue(), color);
    }

    private void saveOptions() {
        if (transparency.value() == null) return;
        if (!isDayWidget()) {
            Toast.makeText(this, R.string.widget_day_unavailable, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        PrayerDayWidgetOptions chosen = selectedOptions(baseColor);
        if (requiresChanges && chosen.equals(savedOptions)) return;
        chosen.save(this, widgetId);
        PrayerWidget.updateDayWidget(getApplicationContext(), widgetId);
        setResult(RESULT_OK, widgetResult());
        finish();
    }

    private Intent widgetResult() {
        return new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (customTitle == null) return;
        state.putInt(BASE_COLOR, baseColor);
        if (colorPicker != null) state.putBundle(COLOR_EDIT, colorPicker.saveState());
        state.putString(FONT_SIZE, fontSize.name());
        state.putBoolean(SHOW_TITLE, showTitle.isChecked());
        state.putString(TITLE, customTitle.getText().toString());
        state.putInt(TRANSPARENCY, transparency.sliderValue());
        state.putString(TRANSPARENCY_INPUT, transparency.text());
        if (transparency.field().hasFocus()) {
            state.putInt(TRANSPARENCY_CURSOR_START, transparency.field().getSelectionStart());
            state.putInt(TRANSPARENCY_CURSOR_END, transparency.field().getSelectionEnd());
        }
        saveDate(state, HIJRI, hijri.selection());
        saveDate(state, GREGORIAN, gregorian.selection());
    }

    private static void saveDate(Bundle state, String key, CalendarDisplay calendar) {
        Bundle date = new Bundle();
        date.putBoolean(VISIBLE, calendar.visible());
        date.putString(SIZE, calendar.size().name());
        state.putBundle(key, date);
    }

    private static CalendarDisplay restoreDate(Bundle state, String key, CalendarDisplay saved) {
        Bundle date = state == null ? null : state.getBundle(key);
        if (date == null) return saved;
        return new CalendarDisplay(date.getBoolean(VISIBLE, saved.visible()),
                AppSettings.readEnum(saved.size(), date.getString(SIZE, "")));
    }
}
