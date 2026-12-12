package com.awqat.masjid;

import static com.awqat.masjid.DisplayFormat.digits;
import static com.awqat.masjid.Ui.*;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.awqat.masjid.DhikrCatalog.Category;
import com.awqat.masjid.DhikrCatalog.Entry;
import com.awqat.masjid.DhikrLibrary.Filter;

public final class AdhkarActivity extends LocalizedActivity {
    private static final Category[] SECTIONS = {
        Category.BEFORE_PRAYER, Category.AFTER_PRAYER, Category.AFTER_ADHAN,
        Category.MORNING, Category.EVENING, Category.BEDTIME, Category.GENERAL,
        Category.IN_PRAYER, Category.TRAVEL, Category.OCCASIONS
    };

    private Ui ui;
    private DhikrLibrary library;
    private boolean dark;
    private boolean meanings;
    private boolean tapCount;
    private int font;
    private Filter filter;
    private String searchText = "";
    private ListView list;
    private Entries entryAdapter;
    private Editor editor;

    @Override protected void onCreate(Bundle state) {
        dark = applyAppearance(new AppSettings(this));
        super.onCreate(state);
        library = new DhikrLibrary(this);
        library.restoreSession(state);
        var preferences = library.preferences();
        Filter initial = preferences.contains("group")
                ? preferences.getInt("group", 0) == 2 ? Filter.PRAYER : Filter.DAILY
                : Filter.ALL;
        filter = Filter.fromStored(preferences.getString("filter", initial.name()));
        meanings = preferences.getBoolean("meanings", L10n.english());
        tapCount = preferences.getBoolean("tapCount", true);
        font = Math.max(17, Math.min(34, preferences.getInt("font", 22)));
        if (state != null) searchText = state.getString("search", "");
        ui = new Ui(this);
        render(state == null ? 0 : state.getInt("first"), state == null ? 0 : state.getInt("top"));
        Bundle draft = state == null ? null : state.getBundle("editor");
        if (draft != null) showEditor(library.entry(draft.getString("id")), draft);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("first", list.getFirstVisiblePosition());
        state.putInt("top", listTop());
        state.putString("search", searchText);
        if (editor != null) state.putBundle("editor", editor.draft());
        library.saveSession(state);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (editor != null) editor.dialog.dismiss();
        super.onDestroy();
    }

    private void render(int first, int top) {
        Ui.applyColors(this, dark);
        LinearLayout root = ui.column();
        root.setBackgroundColor(BG);
        Ui.insetPage(getWindow(), root, dark);
        LinearLayout title = ui.row();
        ui.pad(title, 16, 8, 8);
        ui.weighted(title, ui.text(getString(R.string.dhikr_title), 25, INK, true));
        title.addView(ui.button(getString(R.string.dhikr_back), false, this::finish));
        root.addView(title);

        list = new ListView(this);
        list.setLayoutDirection(L10n.layout());
        list.setDivider(null);
        list.setClipToPadding(false);
        list.setItemsCanFocus(true);
        ui.pad(list, 16, 0, 16);
        LinearLayout controls = ui.column();
        renderControls(controls);
        list.addHeaderView(controls, null, false);
        entryAdapter = new Entries();
        list.setAdapter(entryAdapter);
        root.addView(list, new LinearLayout.LayoutParams(MATCH, 0, 1));
        setContentView(root);
        list.setSelectionFromTop(Math.min(first, list.getCount() - 1), top);
        root.requestApplyInsets();
    }

    private int listTop() { return list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop(); }
    private void refresh() { render(list.getFirstVisiblePosition(), listTop()); }

    private void renderControls(LinearLayout page) {
        Filter[] choices = Filter.values();
        for (int pair = 0; pair < choices.length; pair += 2) {
            LinearLayout row = ui.row();
            for (int index = pair; index < pair + 2; index++) {
                Filter choice = choices[index];
                TextView button = ui.button(getString(filterName(choice)), choice == filter, () -> {
                    if (choice == filter) return;
                    filter = choice;
                    library.preferences().edit().putString("filter", filter.name()).apply();
                    render(0, 0);
                });
                button.setSelected(choice == filter);
                ui.weighted(row, button);
                if (index == pair) row.addView(new View(this), new LinearLayout.LayoutParams(ui.dp(5), 1));
            }
            page.addView(row);
            ui.gap(page, 5);
        }

        LinearLayout actions = ui.row();
        ui.weighted(actions, ui.button(getString(R.string.dhikr_add), false, () -> showEditor(null, null)));
        actions.addView(new View(this), new LinearLayout.LayoutParams(ui.dp(5), 1));
        ui.weighted(actions, ui.button(getString(R.string.dhikr_reader_settings), false, this::readerSettings));
        page.addView(actions);

        Switch counter = new Switch(this);
        counter.setText(getString(R.string.dhikr_counter_toggle));
        counter.setTextColor(INK);
        counter.setTextSize(Ui.readableSize(14));
        counter.setChecked(tapCount);
        counter.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        ui.pad(counter, 8, 2, 2);
        counter.setOnCheckedChangeListener((button, enabled) -> {
            tapCount = enabled;
            library.preferences().edit().putBoolean("tapCount", enabled).apply();
            entryAdapter.notifyDataSetChanged();
        });
        page.addView(counter);

        EditText search = new EditText(this);
        search.setHint(R.string.dhikr_search);
        search.setHintTextColor(SUB);
        search.setTextColor(INK);
        search.setTextSize(Ui.readableSize(14));
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(DhikrLibrary.MAX_TITLE)});
        search.setText(searchText);
        search.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        search.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        ui.field(search);
        ui.pad(search, 10, 3, 3);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                searchText = value.toString();
                entryAdapter.rebuild();
                entryAdapter.notifyDataSetChanged();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        page.addView(search, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void readerSettings() {
        LinearLayout content = ui.column();
        ui.pad(content, 18, 10, 10);
        String fontLabel = getString(R.string.dhikr_font);
        NumberControl fontSize = new NumberControl(this, ui, fontLabel, 17, 34, font, null);
        content.addView(fontSize.withLabel(ui, fontLabel));
        Switch showMeanings = new Switch(this);
        showMeanings.setText(getString(R.string.dhikr_meanings));
        showMeanings.setTextColor(INK);
        showMeanings.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        showMeanings.setChecked(meanings);
        content.addView(showMeanings);
        ui.showDialog(new AlertDialog.Builder(this).setTitle(R.string.dhikr_reader_settings).setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.settings_save, (dialog, action) -> {
                    font = fontSize.value() == null ? font : fontSize.value();
                    meanings = showMeanings.isChecked();
                    library.preferences().edit().putInt("font", font).putBoolean("meanings", meanings).apply();
                    refresh();
                }).create());
    }

    private final class Entries extends BaseAdapter {
        private final List<ReaderRow> rows = new ArrayList<>();

        Entries() { rebuild(); }

        private void rebuild() {
            rows.clear();
            String key = DhikrLibrary.searchKey(searchText);
            for (Category category : SECTIONS) {
                List<Entry> section = library.entries(filter, category);
                section.removeIf(entry -> !DhikrLibrary.matchesSearch(entry, key));
                if (section.isEmpty()) continue;
                rows.add(new ReaderRow(category, null));
                for (Entry entry : section) rows.add(new ReaderRow(category, entry));
            }
        }

        @Override public int getCount() { return Math.max(1, rows.size()); }
        @Override public ReaderRow getItem(int position) { return rows.isEmpty() ? null : rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean isEnabled(int position) { return false; }
        @Override public boolean areAllItemsEnabled() { return false; }

        @Override public View getView(int position, View reusable, ViewGroup parent) {
            ReaderRow row = getItem(position);
            if (row == null) {
                TextView message = ui.text(getString(DhikrLibrary.searchKey(searchText).isEmpty()
                        ? R.string.dhikr_no_favorites : R.string.dhikr_no_search_results), 14, SUB, false);
                ui.pad(message, 6, 14, 14);
                return message;
            }
            if (row.entry() == null) {
                TextView heading = ui.text(getString(categoryName(row.category())), 17, INK, true);
                if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
                ui.pad(heading, 4, 10, 8);
                return heading;
            }
            return renderEntry(row.entry(), row.category());
        }
    }

    private record ReaderRow(Category category, Entry entry) {}

    private View renderEntry(Entry entry, Category category) {
        LinearLayout row = ui.column();
        LinearLayout card = ui.card(row);
        LinearLayout touchArea = ui.column();
        card.addView(touchArea, new LinearLayout.LayoutParams(MATCH, WRAP));

        boolean personal = library.isPersonal(entry);
        touchArea.addView(ui.text(digits(displayTitle(entry)), 16, ACCENT, true));
        if (personal) touchArea.addView(ui.text(getString(R.string.dhikr_personal), 11, SUB, false));
        ui.gap(touchArea, 5);
        TextView arabic = ui.text(entry.arabic(), font, INK, false);
        arabic.setTextDirection(View.TEXT_DIRECTION_RTL);
        arabic.setLineSpacing(ui.dp(5), 1);
        touchArea.addView(arabic);
        if (meanings && !entry.pronunciation().isEmpty()) {
            ui.gap(touchArea, 7);
            touchArea.addView(latin(entry.pronunciation(), INK));
        }
        if (meanings && !entry.meaning().isEmpty()) {
            ui.gap(touchArea, 5);
            touchArea.addView(latin(entry.meaning(), SUB));
        }
        if (tapCount) installCounter(touchArea, entry, category);
        else if (entry.repeats() > 0) {
            touchArea.addView(ui.text(getString(R.string.dhikr_target, digits(entry.repeats())), 13, ACCENT, true));
        }
        ui.pad(touchArea, 14, 12, 10);
        ui.line(card);

        LinearLayout actions = ui.row();
        ui.pad(actions, 10, 5, 5);
        boolean favorite = library.favorite(entry);
        int favoriteAction = favorite ? R.string.dhikr_remove_favorite : R.string.dhikr_favorite;
        TextView favoriteButton = ui.quietButton(getString(favoriteAction), () -> {
            if (library.toggleFavorite(entry)) refresh();
            else toast(R.string.dhikr_library_full);
        });
        favoriteButton.setSelected(favorite);
        favoriteButton.setContentDescription(getString(favoriteAction) + " · " + displayTitle(entry));
        ui.weighted(actions, favoriteButton);
        int edit = personal ? R.string.dhikr_edit : R.string.dhikr_edit_copy;
        TextView editButton = ui.quietButton(getString(edit), () -> showEditor(entry, null));
        editButton.setContentDescription(getString(edit) + " · " + displayTitle(entry));
        ui.weighted(actions, editButton);
        card.addView(actions);
        if (!entry.link().isEmpty()) {
            boolean fromHisn = entry.id().startsWith("hisn-");
            String referenceLabel = fromHisn ? getString(R.string.dhikr_hisn_reference) : digits(entry.source());
            TextView reference = ui.quietButton(referenceLabel, () -> {
                if (fromHisn) showHisnReference(entry);
                else openSource(entry.link());
            });
            card.addView(reference, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        ui.gap(row, 9);
        return row;
    }

    private void showHisnReference(Entry entry) {
        ui.showDialog(new AlertDialog.Builder(this).setTitle(R.string.dhikr_hisn_reference)
                .setMessage(digits(entry.source()))
                .setPositiveButton(R.string.dhikr_open_hisn, (dialog, which) -> openSource(entry.link()))
                .setNegativeButton(android.R.string.ok, null).create());
    }

    private void installCounter(LinearLayout touchArea, Entry entry, Category category) {
        boolean hasTarget = entry.repeats() > 0;
        LinearLayout status = ui.row();
        TextView value = ui.text("", 15, ACCENT, true);
        ui.weighted(status, value);
        TextView reset = ui.quietButton(getString(R.string.dhikr_reset), null);
        reset.setContentDescription(getString(R.string.dhikr_reset) + " · " + displayTitle(entry));
        Runnable update = () -> {
            int count = library.count(entry, category);
            String label = hasTarget ? getString(R.string.dhikr_count_goal, digits(count), digits(entry.repeats()))
                    : getString(R.string.dhikr_count, digits(count));
            value.setText(label);
            if (android.os.Build.VERSION.SDK_INT >= 30) touchArea.setStateDescription(label);
            reset.setEnabled(count > 0);
            reset.setAlpha(count > 0 ? 1f : .5f);
        };
        reset.setOnClickListener(button -> {
            library.reset(entry, category);
            update.run();
        });
        status.addView(reset);
        touchArea.addView(status);
        ui.action(touchArea, android.graphics.Color.TRANSPARENT, CARD_RADIUS_DP, () -> {
            library.countNext(entry, category);
            update.run();
        });
        touchArea.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,
                        getString(R.string.dhikr_count_action, displayTitle(entry))));
            }
        });
        update.run();
    }

    private void showEditor(Entry original, Bundle draft) {
        editor = new Editor(original, draft);
        editor.show();
    }

    private final class Editor {
        private final Entry original;
        private final EditText title;
        private final EditText text;
        private final TextView category;
        private final NumberControl repetitions;
        private final boolean personal;
        private final AlertDialog dialog;
        private int categoryIndex;

        Editor(Entry original, Bundle draft) {
            this.original = original;
            personal = original != null && library.isPersonal(original);
            Category initial = original == null ? Category.GENERAL : DhikrLibrary.firstCategory(original);
            int editorTitle = original == null ? R.string.dhikr_add : personal ? R.string.dhikr_edit : R.string.dhikr_edit_copy;
            LinearLayout form = ui.column();
            ui.pad(form, 18, 12, 12);
            TextView formTitle = ui.text(getString(editorTitle), 19, INK, true);
            if (android.os.Build.VERSION.SDK_INT >= 28) formTitle.setAccessibilityHeading(true);
            form.addView(formTitle);
            ui.gap(form, 9);
            if (original != null && !personal) {
                form.addView(ui.text(getString(R.string.dhikr_copy_note), 13, SUB, false));
                ui.gap(form, 8);
            }
            title = textField(form, R.string.dhikr_field_title, DhikrLibrary.MAX_TITLE,
                    draft != null ? draft.getString("title") : original == null ? "" : displayTitle(original), false);
            text = textField(form, R.string.dhikr_field_text, DhikrLibrary.MAX_TEXT,
                    draft != null ? draft.getString("text") : original == null ? "" : original.arabic(), true);

            String categoryLabel = getString(R.string.dhikr_category);
            TextView heading = ui.text(categoryLabel, 14, INK, true);
            int index = java.util.Arrays.asList(SECTIONS).indexOf(initial);
            categoryIndex = draft == null ? index : draft.getInt("category", index);
            category = ui.selector(getString(categoryName(SECTIONS[categoryIndex])), this::chooseCategory);
            category.setId(View.generateViewId());
            heading.setLabelFor(category.getId());
            form.addView(heading);
            form.addView(category, new LinearLayout.LayoutParams(MATCH, WRAP));
            ui.gap(form, 6);

            String target = getString(R.string.dhikr_repeat_goal);
            repetitions = new NumberControl(AdhkarActivity.this, ui, target, 0, DhikrLibrary.MAX_REPETITIONS,
                    original == null ? 0 : original.repeats(), draft == null ? null : draft.getString("repetitions"));
            form.addView(repetitions.withLabel(ui, target));
            form.addView(ui.text(getString(R.string.dhikr_open_goal, digits(0)), 12, SUB, false));

            ScrollView scroll = new ScrollView(AdhkarActivity.this);
            scroll.addView(form);
            AlertDialog.Builder builder = new AlertDialog.Builder(AdhkarActivity.this).setView(scroll)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(original != null && !personal ? R.string.dhikr_save_copy : R.string.settings_save, null);
            if (personal) builder.setNeutralButton(R.string.dhikr_delete, null);
            dialog = builder.create();
        }

        void show() {
            ui.showDialog(dialog);
            dialog.setOnDismissListener(ignored -> {
                if (editor == this) editor = null;
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> save());
            if (personal) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> confirmDelete());
        }

        Bundle draft() {
            Bundle draft = new Bundle();
            draft.putString("id", original == null ? null : original.id());
            draft.putString("title", title.getText().toString());
            draft.putString("text", text.getText().toString());
            draft.putInt("category", categoryIndex);
            draft.putString("repetitions", repetitions.text());
            return draft;
        }

        private void save() {
            String enteredTitle = title.getText().toString();
            String enteredText = text.getText().toString();
            if (!DhikrLibrary.validText(enteredTitle.trim(), DhikrLibrary.MAX_TITLE)) {
                title.setError(getString(R.string.dhikr_required_title));
                title.requestFocus();
                return;
            }
            if (!DhikrLibrary.validText(enteredText.trim(), DhikrLibrary.MAX_TEXT)) {
                text.setError(getString(R.string.dhikr_required_text));
                text.requestFocus();
                return;
            }
            Integer count = repetitions.value();
            if (count == null) {
                repetitions.field().setError(getString(R.string.dhikr_invalid_goal, digits(DhikrLibrary.MAX_REPETITIONS)));
                repetitions.field().requestFocus();
                return;
            }
            Category selected = SECTIONS[categoryIndex];
            Set<Category> categories = original != null && selected == DhikrLibrary.firstCategory(original)
                    ? original.categories() : EnumSet.of(selected);
            Entry saved = library.save(original, enteredTitle, enteredText, count, categories);
            if (saved == null) {
                toast(R.string.dhikr_library_full);
                return;
            }
            dialog.dismiss();
            if ((filter == Filter.FAVORITES && !library.favorite(saved)) || !filter.includes(selected)) {
                filter = Filter.ALL;
                library.preferences().edit().putString("filter", filter.name()).apply();
            }
            showSaved(saved, selected);
        }

        private void confirmDelete() {
            ui.showDialog(new AlertDialog.Builder(AdhkarActivity.this)
                    .setTitle(R.string.dhikr_delete).setMessage(original.title())
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.dhikr_delete, (confirmation, action) -> {
                        library.delete(original);
                        dialog.dismiss();
                        refresh();
                    }).create());
        }

        private void chooseCategory() {
            String[] labels = new String[SECTIONS.length];
            for (int index = 0; index < SECTIONS.length; index++) labels[index] = getString(categoryName(SECTIONS[index]));
            ui.showDialog(new AlertDialog.Builder(AdhkarActivity.this).setTitle(R.string.dhikr_category)
                    .setSingleChoiceItems(labels, categoryIndex, (picker, selected) -> {
                        categoryIndex = selected;
                        category.setText(labels[selected]);
                        picker.dismiss();
                    }).setNegativeButton(android.R.string.cancel, null).create());
        }
    }

    private void showSaved(Entry entry, Category category) {
        if (!DhikrLibrary.matchesSearch(entry, DhikrLibrary.searchKey(searchText))) searchText = "";
        render(0, 0);
        if (filter == Filter.FAVORITES) category = DhikrLibrary.firstCategory(entry);
        for (int index = 0; index < entryAdapter.rows.size(); index++) {
            ReaderRow row = entryAdapter.rows.get(index);
            if (row.entry() != null && row.category() == category && row.entry().id().equals(entry.id())) {
                list.setSelectionFromTop(index + 1, 0);
                return;
            }
        }
    }

    private EditText textField(LinearLayout form, int label, int limit, String entered, boolean multiline) {
        TextView title = ui.text(getString(label), 14, INK, true);
        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        title.setLabelFor(input.getId());
        input.setInputType(InputType.TYPE_CLASS_TEXT | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (!multiline) input.setSingleLine(true);
        input.setHorizontallyScrolling(false);
        input.setMinLines(multiline ? 4 : 1);
        input.setMaxLines(multiline ? 8 : 1);
        input.setTextColor(INK);
        input.setTextSize(Ui.readableSize(15));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        ui.field(input);
        input.setGravity(android.view.Gravity.START | (multiline ? android.view.Gravity.TOP : android.view.Gravity.CENTER_VERTICAL));
        input.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        ui.pad(input, 12, 9, 9);
        input.setText(entered);
        form.addView(title);
        form.addView(input, new LinearLayout.LayoutParams(MATCH, WRAP));
        ui.gap(form, 10);
        return input;
    }

    private static int filterName(Filter filter) {
        return switch (filter) {
            case ALL -> R.string.dhikr_all;
            case PRAYER -> R.string.dhikr_prayer;
            case DAILY -> R.string.dhikr_daily;
            case FAVORITES -> R.string.dhikr_favorites;
        };
    }

    private static int categoryName(Category category) {
        return switch (category) {
            case BEFORE_PRAYER -> R.string.dhikr_before_prayer;
            case AFTER_PRAYER -> R.string.dhikr_after_prayer;
            case AFTER_ADHAN -> R.string.dhikr_after_adhan;
            case MORNING -> R.string.preset_dhikr_morning;
            case EVENING -> R.string.preset_dhikr_evening;
            case BEDTIME -> R.string.dhikr_bedtime;
            case GENERAL -> R.string.dhikr_general;
            case IN_PRAYER -> R.string.dhikr_in_prayer;
            case TRAVEL -> R.string.dhikr_travel;
            case OCCASIONS -> R.string.dhikr_occasions;
        };
    }

    private String displayTitle(Entry entry) {
        return L10n.english() && !entry.englishTitle().isEmpty() ? entry.englishTitle() : entry.title();
    }

    private TextView latin(String value, int color) {
        TextView text = ui.text(value, 14, color, false);
        text.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        text.setTextDirection(View.TEXT_DIRECTION_LTR);
        return text;
    }

    private void openSource(String link) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)));
        } catch (ActivityNotFoundException ignored) {
            // The reference remains readable offline on the card.
        }
    }

    private void toast(int message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show();
    }
}
