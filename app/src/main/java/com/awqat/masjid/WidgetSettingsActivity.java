package com.awqat.masjid;

import android.os.Bundle;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** App-wide settings for how home-screen widgets respond to taps. */
public final class WidgetSettingsActivity extends LocalizedActivity {
    private static final String STATE_SAVED_ACTION = "widget_settings_saved_action";
    private static final String STATE_SELECTED_ACTION = "widget_settings_selected_action";
    private WidgetInteractionSettings.TapAction savedAction;
    private WidgetInteractionSettings.TapAction selectedAction;
    private TextView saveButton;
    private View saveGap;
    private boolean dark;
    private PageScroll scroll;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        AppSettings settings = new AppSettings(this);
        dark = applyAppearance(settings);
        Ui.applyColors(this, dark);
        savedAction = state == null ? WidgetInteractionSettings.tapAction(this)
                : AppSettings.readEnum(WidgetInteractionSettings.tapAction(this),
                        state.getString(STATE_SAVED_ACTION, ""));
        selectedAction = state == null ? savedAction
                : AppSettings.readEnum(savedAction, state.getString(STATE_SELECTED_ACTION, ""));

        Ui ui = new Ui(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(Ui.BG);
        Ui.insetPage(getWindow(), root, dark);

        LinearLayout header = ui.row();
        TextView back = ui.quietButton(L10n.previousArrow(), this::finish);
        back.setContentDescription(L10n.tr("رجوع إلى الإعدادات"));
        header.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        TextView title = ui.text(getString(R.string.widget_settings_title), 22, Ui.INK, true);
        title.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        header.addView(title, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        ui.pad(header, 12, 4, 4);
        root.addView(header);

        scroll = new PageScroll(this);
        if (state != null) scroll.restore(state.getInt("widgetY"));
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        LinearLayout page = ui.column();
        int horizontal = Math.max(20, (getResources().getConfiguration().screenWidthDp - 560) / 2);
        ui.pad(page, horizontal, 10, 16);
        scroll.addView(page, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        ui.title(page, getString(R.string.widget_settings_tap_title));
        page.addView(ui.text(getString(R.string.widget_settings_tap_summary), 14, Ui.SUB, false));
        ui.gap(page, 12);

        LinearLayout choices = ui.card(page);
        choices.setId(R.id.widget_settings_choices);
        choices.setOrientation(LinearLayout.VERTICAL);
        addChoice(choices, ui, WidgetInteractionSettings.TapAction.SETTINGS,
                getString(R.string.widget_settings_tap_settings),
                getString(R.string.widget_settings_tap_settings_summary));
        ui.line(choices);
        addChoice(choices, ui, WidgetInteractionSettings.TapAction.NONE,
                getString(R.string.widget_settings_tap_none),
                getString(R.string.widget_settings_tap_none_summary));

        ui.gap(page, 18);
        ui.title(page, getString(R.string.widget_settings_instances_title));
        addInstalledWidgets(page, ui);

        LinearLayout footer = ui.row();
        footer.setBackgroundColor(Ui.BG);
        ui.pad(footer, horizontal, 7, 10);
        TextView cancelButton = ui.button(getString(R.string.widget_settings_cancel), false, this::finish);
        footer.addView(cancelButton, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        saveGap = new View(this);
        footer.addView(saveGap, new LinearLayout.LayoutParams(ui.dp(8), 1));
        saveButton = ui.button(getString(R.string.settings_save), true, this::save);
        footer.addView(saveButton, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        root.addView(footer);
        updateSaveVisibility();

        if (android.os.Build.VERSION.SDK_INT >= 30) {
            footer.setOnApplyWindowInsetsListener((view, insets) -> {
                int bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).bottom;
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                view.setPaddingRelative(ui.dp(horizontal), ui.dp(7), ui.dp(horizontal),
                        ui.dp(10) + Math.max(0, keyboard - bars));
                return insets;
            });
        }
        setContentView(root);
    }

    private void addInstalledWidgets(LinearLayout page, Ui ui) {
        AppWidgetManager manager = AppWidgetManager.getInstance(getApplicationContext());
        LinearLayout card = ui.card(page);
        int count = 0;
        if (manager != null) {
            for (Class<?> provider : PrayerWidget.PROVIDERS) {
                int[] ids;
                try {
                    ids = manager.getAppWidgetIds(new ComponentName(this, provider));
                } catch (SecurityException | IllegalStateException unavailable) {
                    continue;
                }
                for (int id : ids) {
                    AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
                    if (info == null) continue;
                    if (count > 0) ui.line(card);
                    String label = PrayerWidget.widgetLabel(this, new ComponentName(this, provider));
                    TextView row = ui.button(label, false, () -> openInstanceSettings(provider, id));
                    row.setContentDescription(getString(R.string.widget_settings_edit_instance, label));
                    card.addView(row, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
                    count++;
                }
            }
        }
        if (count == 0) {
            card.addView(ui.text(getString(R.string.widget_settings_no_instances), 14, Ui.SUB, false));
        }
    }

    private void openInstanceSettings(Class<?> provider, int id) {
        Intent intent;
        if (provider == PrayerDayWidget.class) {
            intent = new Intent(this, PrayerDayWidgetSettingsActivity.class)
                    .setAction(PrayerDayWidgetSettingsActivity.ACTION_EDIT_EXISTING);
        } else {
            intent = new Intent(this, PrayerWidgetSettingsActivity.class)
                    .setAction(PrayerWidgetSettingsActivity.ACTION_EDIT_EXISTING);
        }
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        startActivity(intent);
    }

    private void addChoice(LinearLayout card, Ui ui, WidgetInteractionSettings.TapAction action,
                           String title, String detail) {
        LinearLayout row = ui.column();
        ui.pad(row, 13, 6, 6);
        row.setMinimumHeight(ui.dp(64));
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(view -> select(action));
        RadioButton radio = new RadioButton(this);
        radio.setText(title);
        radio.setTextSize(Ui.readableSize(16));
        radio.setTextColor(Ui.INK);
        radio.setLayoutDirection(L10n.layout());
        radio.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        radio.setChecked(selectedAction == action);
        radio.setFocusable(false);
        radio.setClickable(false);
        radio.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        radio.setTag(action);
        row.addView(radio, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        TextView description = ui.text(detail, 12, Ui.SUB, false);
        ui.pad(description, 14, 0, 0);
        description.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(description);
        card.addView(row, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        row.setTag(radio);
        updateChoiceDescription(row, action, title, detail);
    }

    private void select(WidgetInteractionSettings.TapAction action) {
        selectedAction = action;
        LinearLayout card = (LinearLayout) ((View) getWindow().getDecorView().findViewById(android.R.id.content))
                .findViewById(R.id.widget_settings_choices);
        if (card != null) {
            for (int index = 0; index < card.getChildCount(); index++) {
                View row = card.getChildAt(index);
                Object tag = row.getTag();
                if (tag instanceof RadioButton radio) {
                    boolean checked = index == 0
                            ? action == WidgetInteractionSettings.TapAction.SETTINGS
                            : action == WidgetInteractionSettings.TapAction.NONE;
                    radio.setChecked(checked);
                    WidgetInteractionSettings.TapAction rowAction =
                            (WidgetInteractionSettings.TapAction) radio.getTag();
                    String title = radio.getText().toString();
                    String detail = index == 0 ? getString(R.string.widget_settings_tap_settings_summary)
                            : getString(R.string.widget_settings_tap_none_summary);
                    updateChoiceDescription(row, rowAction, title, detail);
                }
            }
        }
        updateSaveVisibility();
    }

    private void updateChoiceDescription(View row, WidgetInteractionSettings.TapAction action,
                                         String title, String detail) {
        boolean checked = selectedAction == action;
        String state = getString(checked ? R.string.widget_settings_selected : R.string.widget_settings_not_selected);
        row.setContentDescription(title + ". " + detail + ". " + state);
    }

    private void updateSaveVisibility() {
        if (saveButton == null) return;
        int visibility = selectedAction == savedAction ? View.GONE : View.VISIBLE;
        saveButton.setVisibility(visibility);
        saveGap.setVisibility(visibility);
    }

    private void save() {
        if (selectedAction == savedAction) return;
        WidgetInteractionSettings.save(this, selectedAction);
        PrayerWidget.refresh(this);
        savedAction = selectedAction;
        setResult(RESULT_OK);
        Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("widgetY", scroll.position());
        state.putString(STATE_SAVED_ACTION, savedAction.name());
        state.putString(STATE_SELECTED_ACTION, selectedAction.name());
        super.onSaveInstanceState(state);
    }
}
