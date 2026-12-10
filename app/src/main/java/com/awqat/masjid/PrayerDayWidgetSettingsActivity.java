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
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

import static com.awqat.masjid.PrayerDayWidgetOptions.CalendarDisplay;

import static com.awqat.masjid.PrayerDayWidgetOptions.FontWeights;
import static com.awqat.masjid.PrayerDayWidgetOptions.MonthFormat;
import static com.awqat.masjid.PrayerDayWidgetOptions.TapAction;

public final class PrayerDayWidgetSettingsActivity extends LocalizedActivity {
    static final String ACTION_EDIT_EXISTING = "com.awqat.masjid.EDIT_PRAYER_DAY_WIDGET";
    private static final String BASE_COLOR = "preview_base_color";
    private static final String COLOR_EDIT = "preview_color_edit";
    private static final String PRAYER_NAMES = "preview_prayer_names";
    private static final String PRAYER_TIMES = "preview_prayer_times";
    private static final String TAP_ACTION = "preview_tap_action";
    private static final String SCROLL = "preview_scroll";
    private static final String SHOW_TITLE = "preview_show_title";
    private static final String TITLE = "preview_title";
    private static final String HIJRI = "preview_hijri";
    private static final String GREGORIAN = "preview_gregorian";
    private static final String OPACITY = "preview_opacity";
    private static final String OPACITY_INPUT = "preview_opacity_input";
    private static final String OPACITY_CURSOR_START = "preview_opacity_cursor_start";
    private static final String OPACITY_CURSOR_END = "preview_opacity_cursor_end";
    private static final String HORIZONTAL_MARGIN = "preview_horizontal_external_margin";
    private static final String COUNTDOWN = "preview_countdown";
    private static final String VISIBLE = "visible";
    private static final String SIZE = "size_sp";
    private static final String INPUT = "input";
    private static final String CURSOR_START = "cursor_start";
    private static final String CURSOR_END = "cursor_end";
    private static final String MONTH = "month";
    private static final String BOLD = "bold";
    private static final String RESET = "preview_reset_to_defaults";
    private static final PrayerDayWidgetOptions DEFAULT_OPTIONS = new PrayerDayWidgetOptions(
            PrayerDayWidgetOptions.Palette.GOLD, PrayerDayWidgetOptions.FontSize.DEFAULT, false, "");
    private int widgetId;
    private Ui ui;
    private PrayerDayWidgetOptions savedOptions;
    private PrayerDayWidgetOptions draftBase;
    private boolean restoredDefaults;
    private boolean requiresChanges;
    private int baseColor;
    private CheckBox showTitle;
    private EditText customTitle;
    private DateControls hijri;
    private DateControls gregorian;
    private SizeControl prayerNames;
    private SizeControl prayerTimes;
    private SizeControl countdownText;
    private NumberControl horizontalMargin;
    private TapAction tapAction;
    private TextView touchNote;
    private ScrollView scroll;
    private NumberControl opacity;
    private TextView opacityError;
    private TextView saveButton;
    private View saveGap;
    private View swatchRow;
    private View swatch;
    private TextView swatchCode;
    private AppSettings previewSettings;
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
        restoredDefaults = savedState != null && savedState.getBoolean(RESET);
        previewSettings = settings;
        Ui.applyColors(this, dark);
        ui = new Ui(this);
        setTitle(R.string.widget_day_settings);
        showPage(dark, savedState == null ? Bundle.EMPTY : savedState);
        if (savedState != null) {
            scroll.post(() -> scroll.scrollTo(0, savedState.getInt(SCROLL)));
            Bundle colorEdit = savedState.getBundle(COLOR_EDIT);
            if (colorEdit == null) {
                opacity.restoreSelection(savedState.getInt(OPACITY_CURSOR_START, -1),
                        savedState.getInt(OPACITY_CURSOR_END, -1));
                hijri.size.restoreSelection(childState(childState(savedState, HIJRI), SIZE));
                gregorian.size.restoreSelection(childState(childState(savedState, GREGORIAN), SIZE));
                prayerNames.restoreSelection(childState(savedState, PRAYER_NAMES));
                prayerTimes.restoreSelection(childState(savedState, PRAYER_TIMES));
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

    private void showPage(boolean dark, Bundle savedState) {
        draftBase = restoredDefaults ? DEFAULT_OPTIONS : savedOptions;
        baseColor = savedState.getInt(BASE_COLOR, draftBase.baseColor());
        tapAction = AppSettings.readEnum(draftBase.tapAction(), savedState.getString(TAP_ACTION, ""));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        LinearLayout root = ui.column();
        root.setBackgroundColor(Ui.BG);
        Ui.insetPage(getWindow(), root, dark);

        int inset = Math.max(20, (getResources().getConfiguration().screenWidthDp - 560) / 2);
        LinearLayout header = ui.column();
        ui.pad(header, inset, 5, 0);
        preview = new WidgetPreview();
        preview.setContentDescription(getString(R.string.widget_day_expand_preview));
        preview.setOnClickListener(view -> openExpandedPreview());
        preview.setFocusable(true);
        header.addView(preview, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(preview.heightDp)));
        root.addView(header, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        LinearLayout page = ui.column();
        page.setFocusableInTouchMode(true);
        ui.pad(page, inset, 18, 16);
        scroll.addView(page, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        ui.title(page, getString(R.string.widget_day_settings));
        TextView reset = ui.quietButton(getString(R.string.widget_day_reset), () -> {
            restoredDefaults = true;
            showPage(dark, Bundle.EMPTY);
            Toast.makeText(this, R.string.widget_day_reset_draft, Toast.LENGTH_SHORT).show();
        });
        page.addView(reset);

        LinearLayout background = ui.card(page);
        addColorSwatch(background);
        ui.line(background);
        addOpacity(background, savedState.getInt(OPACITY, draftBase.backgroundOpacity()), savedState.getString(OPACITY_INPUT));
        ui.gap(page, 18);
        ui.title(page, getString(R.string.widget_day_dates));
        LinearLayout dates = ui.card(page);
        hijri = new DateControls(dates, R.string.widget_day_hijri_visible,
                R.string.widget_day_hijri_size, R.string.widget_day_hijri_month, draftBase.hijri(),
                draftBase.hijriMonthFormat(), draftBase.fontWeights().hijri(),
                childState(savedState, HIJRI));
        ui.line(dates);
        gregorian = new DateControls(dates, R.string.widget_day_gregorian_visible,
                R.string.widget_day_gregorian_size, R.string.widget_day_gregorian_month, draftBase.gregorian(),
                draftBase.gregorianMonthFormat(), draftBase.fontWeights().gregorian(),
                childState(savedState, GREGORIAN));
        ui.gap(page, 18);

        LinearLayout spacing = ui.card(page);
        ui.pad(spacing, 12, 7, 5);
        horizontalMargin = new NumberControl(this, ui, getString(R.string.widget_day_horizontal_margin), 0,
                PrayerDayWidgetOptions.MAX_HORIZONTAL_EXTERNAL_MARGIN_DP,
                savedState.getInt(HORIZONTAL_MARGIN, draftBase.horizontalExternalMarginDp()),
                savedState.getString(HORIZONTAL_MARGIN + "_input"));
        horizontalMargin.field().setTextSize(18);
        spacing.addView(horizontalMargin.withLabel(ui, getString(R.string.widget_day_horizontal_margin)),
                new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        horizontalMargin.field().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { updatePreview(); }
        });
        ui.gap(page, 18);

        ui.title(page, getString(R.string.widget_day_font));
        LinearLayout fonts = ui.card(page);
        ui.pad(fonts, 12, 3, 7);
        prayerNames = new SizeControl(fonts, R.string.widget_day_prayer_names_size, draftBase.prayerNameSize(),
                draftBase.fontWeights().names(), childState(savedState, PRAYER_NAMES));
        ui.gap(fonts, 6);
        prayerTimes = new SizeControl(fonts, R.string.widget_day_prayer_times_size, draftBase.prayerTimeSize(),
                draftBase.fontWeights().times(), childState(savedState, PRAYER_TIMES));
        ui.gap(fonts, 6);
        countdownText = new SizeControl(fonts, R.string.widget_day_countdown_size, draftBase.countdownTextSize(),
                draftBase.countdownBold(), childState(savedState, COUNTDOWN));
        TextView fitNote = ui.text(getString(R.string.widget_day_text_fit), 13, Ui.SUB, false);
        ui.pad(fitNote, 1, 6, 0);
        fonts.addView(fitNote);
        fonts.addView(ui.quietButton(getString(R.string.widget_day_expand_preview), this::openExpandedPreview));
        ui.gap(page, 18);

        ui.title(page, getString(R.string.widget_day_touch));
        LinearLayout touch = ui.card(page);
        ui.pad(touch, 12, 8, 8);
        new Choices<>(touch, TapAction.values(), tapAction, option -> option.label,
                R.string.widget_day_touch, option -> {
            tapAction = option;
            updatePreview();
        });
        touchNote = ui.text(getString(R.string.widget_day_reconfigure), 13, Ui.SUB, false);
        ui.pad(touchNote, 0, 8, 3);
        touch.addView(touchNote);
        ui.gap(page, 14);
        addTitleSettings(ui.card(page), savedState.getBoolean(SHOW_TITLE, draftBase.showTitle()),
                savedState.getString(TITLE, draftBase.customTitle()));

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
                boolean shortWindow = getResources().getConfiguration().screenHeightDp < 470;
                header.setVisibility(shortWindow && keyboard > bars ? View.GONE : View.VISIBLE);
                view.setPaddingRelative(ui.dp(inset), ui.dp(6), ui.dp(inset),
                        ui.dp(10) + Math.max(0, keyboard - bars));
                return insets;
            });
        }
        root.addView(footer);
        updatePreview();
        setContentView(root);
    }

    private void openExpandedPreview() {
        PrayerDayWidgetOptions options = selectedOptions(baseColor);
        int viewportWidth = Math.max(124, getResources().getConfiguration().screenWidthDp - 56);
        var size = PrayerDayWidget.expandedPreviewSize(this, previewSettings, options, Instant.now(), viewportWidth);
        WidgetPreview full = new WidgetPreview(size.getHeight(), size.getWidth());
        HorizontalScrollView across = new HorizontalScrollView(this);
        across.addView(full, new FrameLayout.LayoutParams(ui.dp(size.getWidth()), ui.dp(size.getHeight())));
        ScrollView down = new ScrollView(this);
        down.addView(across, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        full.render(options);
        ui.showDialog(new AlertDialog.Builder(this)
                .setTitle(R.string.widget_day_preview)
                .setView(down)
                .setPositiveButton(android.R.string.ok, null)
                .create());
    }

    private final class WidgetPreview extends FrameLayout {
        private final int heightDp;
        private final int contentWidthDp;
        private PrayerDayWidgetOptions options;
        private View widget;
        private int renderedWidth;
        private PrayerDayWidgetOptions renderedOptions;
        private PrayerStatusWindow window;
        private Instant nextRefresh = Instant.EPOCH;
        private final Runnable refresh = () -> {
            renderedOptions = null;
            if (options != null) render(options);
        };

        WidgetPreview() {
            this(Math.max(106, Math.min(220,
                    PrayerDayWidgetSettingsActivity.this.getResources().getConfiguration().screenHeightDp / 3)), 0);
        }

        WidgetPreview(int heightDp, int contentWidthDp) {
            super(PrayerDayWidgetSettingsActivity.this);
            this.heightDp = heightDp;
            this.contentWidthDp = contentWidthDp;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            setContentDescription(getString(R.string.widget_day_preview));
        }

        void render(PrayerDayWidgetOptions options) {
            this.options = options;
            int width = contentWidthDp > 0 ? contentWidthDp : getWidth() == 0
                    ? getResources().getConfiguration().screenWidthDp - 40 : widthDp(getWidth());
            renderAtWidth(width);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (contentWidthDp > 0) {
                widthSpec = MeasureSpec.makeMeasureSpec(ui.dp(contentWidthDp), MeasureSpec.EXACTLY);
            }
            if (options != null) renderAtWidth(widthDp(MeasureSpec.getSize(widthSpec)));
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (options != null) scheduleRefresh(Instant.now());
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(refresh);
            super.onDetachedFromWindow();
        }

        private int widthDp(int pixels) {
            return Math.round(pixels / getResources().getDisplayMetrics().density);
        }

        private void renderAtWidth(int widthDp) {
            int width = Math.max(124, widthDp);
            if (width == renderedWidth && options.equals(renderedOptions)) return;
            Instant now = Instant.now();
            if (!now.isBefore(nextRefresh)) {
                window = PrayerStatusWindow.forWidget(previewSettings, now);
                nextRefresh = window == null ? now.plusSeconds(60)
                        : window.nextVisualUpdate == null ? window.until : window.nextVisualUpdate;
            }
            var views = PrayerDayWidget.render(getContext(), previewSettings, now, width, heightDp, widgetId, options, window);
            // The preview uses the system widget layout but has no launcher click target.
            views.setOnClickPendingIntent(R.id.widget_day_root, null);
            if (widget == null) {
                widget = views.apply(getContext(), this);
                if (contentWidthDp == 0) {
                    widget.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                }
                addView(widget, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            } else {
                views.reapply(getContext(), widget);
            }
            int[] colors = options.appearance().light() ? new int[]{0xFFF5EDFC, 0xFFAAB9D0}
                    : new int[]{0xFF211B37, 0xFF516F7B};
            GradientDrawable backdrop = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
            backdrop.setCornerRadius(ui.dp(Ui.CARD_RADIUS_DP));
            setBackground(backdrop);
            renderedWidth = width;
            renderedOptions = options;
            if (isAttachedToWindow()) scheduleRefresh(now);
        }

        private void scheduleRefresh(Instant now) {
            removeCallbacks(refresh);
            postDelayed(refresh, Math.max(1, Duration.between(now, nextRefresh).toMillis() + 1));
        }
    }
    private void addOpacity(LinearLayout card, int initialValue, String initialText) {
        LinearLayout settings = ui.column();
        ui.pad(settings, 12, 7, 2);
        card.addView(settings);
        String label = getString(R.string.widget_day_opacity);
        opacity = new NumberControl(this, ui, label, 0, PrayerDayWidgetOptions.MAX_OPACITY,
                initialValue, initialText);
        if (Build.VERSION.SDK_INT >= 30) {
            opacity.onValueChanged(value -> describeOpacity());
            describeOpacity();
        }
        opacity.field().setTextSize(18);
        settings.addView(opacity.withLabel(ui, label), new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        String range = getString(R.string.prayer_inline_number_range, DisplayFormat.digits(0),
                DisplayFormat.digits(PrayerDayWidgetOptions.MAX_OPACITY));
        opacityError = ui.text(range, 13, Ui.RED, false);
        opacityError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        settings.addView(opacityError);
        opacity.field().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { updatePreview(); }
        });
    }

    private void describeOpacity() {
        if (Build.VERSION.SDK_INT < 30) return;
        int value = opacity.lastValidValue();
        String numeric = DisplayFormat.digits(value);
        opacity.field().setStateDescription(value == 0 ? getString(R.string.widget_day_opacity_clear, numeric)
                : value == PrayerDayWidgetOptions.MAX_OPACITY
                        ? getString(R.string.widget_day_opacity_opaque, numeric) : numeric);
    }

    private final class DateControls {
        private final Switch visible;
        private final SizeControl size;
        private final CalendarDisplay initial;
        private MonthFormat month;

        DateControls(LinearLayout card, int visibilityLabel, int sizeLabel, int monthLabel, CalendarDisplay initial,
                     MonthFormat defaultMonth, boolean bold, Bundle draft) {
            this.initial = initial;
            month = AppSettings.readEnum(defaultMonth, draft.getString(MONTH, ""));
            LinearLayout section = ui.column();
            ui.pad(section, 12, 3, 9);
            card.addView(section);
            visible = new Switch(PrayerDayWidgetSettingsActivity.this);
            visible.setText(visibilityLabel);
            visible.setTextSize(15);
            visible.setTextColor(Ui.INK);
            visible.setTextDirection(L10n.direction());
            visible.setMinHeight(ui.dp(Ui.TOUCH_TARGET_DP));
            visible.setChecked(draft.getBoolean(VISIBLE, initial.visible()));
            section.addView(visible, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            size = new SizeControl(section, sizeLabel, initial.textSize(), bold, childState(draft, SIZE));
            TextView monthTitle = ui.text(getString(monthLabel), 13, Ui.SUB, true);
            ui.pad(monthTitle, 2, 7, 5);
            section.addView(monthTitle);
            var choices = new Choices<>(section, MonthFormat.values(), month, format -> format.label, monthLabel, format -> {
                month = format;
                updatePreview();
            });
            size.setEnabled(visible.isChecked());
            choices.setEnabled(visible.isChecked());
            visible.setOnCheckedChangeListener((view, checked) -> {
                size.setEnabled(checked);
                choices.setEnabled(checked);
                updatePreview();
            });
        }

        CalendarDisplay selection() {
            return new CalendarDisplay(visible.isChecked(), initial.size(), size.value());
        }

        Bundle state() {
            Bundle state = new Bundle();
            state.putBoolean(VISIBLE, visible.isChecked());
            state.putString(MONTH, month.name());
            state.putBundle(SIZE, size.state());
            return state;
        }
    }

    private final class Choices<T extends Enum<T>> {
        private final T[] options;
        private final TextView[] buttons;
        private final Consumer<T> onChanged;
        private T selected;
        private boolean enabled = true;

        Choices(LinearLayout section, T[] options, T selected, ToIntFunction<T> label, int heading,
                Consumer<T> onChanged) {
            this.options = options;
            this.selected = selected;
            this.onChanged = onChanged;
            buttons = new TextView[options.length];
            LinearLayout group = ui.row();
            ui.segments(group);
            for (T value : options) {
                String title = getString(label.applyAsInt(value));
                TextView button = ui.quietButton(title, null);
                button.setContentDescription(getString(R.string.widget_day_named_choice, getString(heading), title));
                buttons[value.ordinal()] = button;
                ui.weighted(group, button);
            }
            section.addView(group);
            refresh();
        }

        void setEnabled(boolean allowed) {
            enabled = allowed;
            refresh();
        }

        private void refresh() {
            for (T option : options) {
                TextView button = buttons[option.ordinal()];
                ui.styleSegment(button, option == selected, () -> {
                    if (!enabled) return;
                    selected = option;
                    refresh();
                    onChanged.accept(option);
                });
                button.setEnabled(enabled);
                button.setAlpha(enabled ? 1f : .55f);
            }
        }
    }

    private final class SizeControl {
        private final NumberControl numeric;
        private final CheckBox bold;
        private final TextView error;
        private boolean enabled = true;

        SizeControl(LinearLayout parent, int labelResource, int savedValue, boolean boldDefault, Bundle draft) {
            String label = getString(labelResource);
            LinearLayout heading = ui.row();
            heading.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = ui.text(label, 15, Ui.INK, true);
            title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ui.weighted(heading, title);
            bold = new CheckBox(PrayerDayWidgetSettingsActivity.this);
            bold.setText(R.string.widget_day_bold);
            bold.setTextColor(Ui.INK);
            bold.setContentDescription(getString(R.string.widget_day_bold_named, label));
            bold.setMinHeight(ui.dp(Ui.TOUCH_TARGET_DP));
            bold.setChecked(draft.getBoolean(BOLD, boldDefault));
            bold.setOnCheckedChangeListener((view, checked) -> updatePreview());
            heading.addView(bold);
            parent.addView(heading);
            numeric = new NumberControl(PrayerDayWidgetSettingsActivity.this, ui, label,
                    PrayerDayWidgetOptions.MIN_TEXT_SIZE, PrayerDayWidgetOptions.MAX_TEXT_SIZE,
                    draft.getInt(SIZE, savedValue), draft.containsKey(SIZE) ? draft.getString(INPUT) : null);
            numeric.field().setTextSize(18);
            parent.addView(numeric, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            error = ui.text(getString(R.string.prayer_inline_number_range,
                    DisplayFormat.digits(PrayerDayWidgetOptions.MIN_TEXT_SIZE),
                    DisplayFormat.digits(PrayerDayWidgetOptions.MAX_TEXT_SIZE)), 13, Ui.RED, false);
            error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            parent.addView(error);
            numeric.field().addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable text) {
                    refresh();
                    updatePreview();
                }
            });
            refresh();
        }

        private void refresh() {
            error.setVisibility(isValid() ? View.GONE : View.VISIBLE);
        }

        void setEnabled(boolean allowed) {
            enabled = allowed;
            numeric.setInputEnabled(allowed);
            bold.setEnabled(allowed);
            bold.setAlpha(allowed ? 1f : .55f);
            refresh();
        }

        int value() { return numeric.lastValidValue(); }

        boolean isValid() { return !enabled || numeric.value() != null; }

        Bundle state() {
            Bundle state = new Bundle();
            state.putInt(SIZE, value());
            state.putString(INPUT, numeric.text());
            state.putBoolean(BOLD, bold.isChecked());
            EditText field = numeric.field();
            if (field.hasFocus()) {
                state.putInt(CURSOR_START, field.getSelectionStart());
                state.putInt(CURSOR_END, field.getSelectionEnd());
            }
            return state;
        }

        void restoreSelection(Bundle state) {
            if (enabled) numeric.restoreSelection(state.getInt(CURSOR_START, -1), state.getInt(CURSOR_END, -1));
        }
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
        colorPreview = new WidgetPreview();
        content.addView(colorPreview, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(colorPreview.heightDp)));
        ui.gap(content, 14);
        colorPicker = new WidgetColorPicker(this, ui, baseColor, this::updateColorSample);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(colorPicker, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        content.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        colorDialog = new AlertDialog.Builder(this)
                .setView(content)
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
        ui.field(customTitle);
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
        boolean numberValid = opacity.value() != null;
        opacityError.setVisibility(numberValid ? View.GONE : View.VISIBLE);
        saveButton.setEnabled(canSaveNumbers());
        saveButton.setVisibility(saveVisibility);
        saveGap.setVisibility(saveVisibility);
        touchNote.setVisibility(tapAction == TapAction.NONE ? View.VISIBLE : View.GONE);
    }

    private boolean canSaveNumbers() {
        return opacity.value() != null && hijri.size.isValid() && gregorian.size.isValid()
                && prayerNames.isValid() && prayerTimes.isValid() && countdownText.isValid()
                && horizontalMargin.value() != null;
    }

    private PrayerDayWidgetOptions selectedOptions(int color) {
        return new PrayerDayWidgetOptions(draftBase.palette(), draftBase.fontSize(), showTitle.isChecked(),
                customTitle.getText().toString(), hijri.selection(), gregorian.selection(),
                PrayerDayWidgetOptions.MAX_OPACITY - opacity.lastValidValue(),
                color, prayerTimes.value(), prayerNames.value(), gregorian.month, hijri.month, tapAction,
                new FontWeights(prayerNames.bold.isChecked(), prayerTimes.bold.isChecked(), hijri.size.bold.isChecked(),
                        gregorian.size.bold.isChecked()), draftBase.rowVerticalInsetDp(),
                horizontalMargin.lastValidValue(), countdownText.value(), countdownText.bold.isChecked());
    }

    private void saveOptions() {
        if (!canSaveNumbers()) return;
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
        state.putBoolean(RESET, restoredDefaults);
        if (colorPicker != null) state.putBundle(COLOR_EDIT, colorPicker.saveState());
        state.putBundle(PRAYER_NAMES, prayerNames.state());
        state.putBundle(PRAYER_TIMES, prayerTimes.state());
        state.putBundle(COUNTDOWN, countdownText.state());
        state.putString(TAP_ACTION, tapAction.name());
        state.putInt(SCROLL, scroll.getScrollY());
        state.putBoolean(SHOW_TITLE, showTitle.isChecked());
        state.putString(TITLE, customTitle.getText().toString());
        state.putInt(OPACITY, opacity.lastValidValue());
        state.putString(OPACITY_INPUT, opacity.text());
        state.putInt(HORIZONTAL_MARGIN, horizontalMargin.lastValidValue());
        state.putString(HORIZONTAL_MARGIN + "_input", horizontalMargin.text());
        if (opacity.field().hasFocus()) {
            state.putInt(OPACITY_CURSOR_START, opacity.field().getSelectionStart());
            state.putInt(OPACITY_CURSOR_END, opacity.field().getSelectionEnd());
        }
        state.putBundle(HIJRI, hijri.state());
        state.putBundle(GREGORIAN, gregorian.state());
    }

    private static Bundle childState(Bundle state, String key) {
        Bundle child = state == null ? null : state.getBundle(key);
        return child == null ? Bundle.EMPTY : child;
    }
}
