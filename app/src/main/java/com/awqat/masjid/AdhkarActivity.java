package com.awqat.masjid;

import static com.awqat.masjid.DisplayFormat.digits;
import static com.awqat.masjid.Ui.*;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.CheckBox;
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
import com.awqat.masjid.PrayerEngine.Prayer;

public final class AdhkarActivity extends LocalizedActivity {
    private static final int PAGE_MARGIN = 16;
    private static final int PAGE_WIDTH = 640;
    private String activeEntry;
    private DhikrResume progress;
    private DhikrOrder order;
    private DhikrReorder reorder;
    private boolean quiet, autoNext, haptic, resume, autoPrayer;
    private final Bundle deadlines = new Bundle();
    private final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable checkTime = this::checkTime;
    private boolean home = true;
    private boolean managing;
    private DhikrTopic browseTopic;
    private boolean picking;
    private Prayer prayer;
    private DhikrTopic topic;
    private DhikrDirectory directory;
    private LinearLayout index;
    private int homeTop;
    // Transient return points per navigation level, independent of the resume preference.
    private Bundle beforeManagement, beforeSearch, beforeTopic;
    private android.window.OnBackInvokedCallback systemBack;

    private Ui ui;
    private DhikrLibrary library;
    private boolean dark;
    private boolean meanings;
    private boolean tapCount;
    private int font;
    private Filter filter;
    private String searchText = "";
    private String selectedListId;
    private boolean viewingHidden;
    private ListView list;
    private Entries entryAdapter;
    private Editor editor;
    private DhikrListDialogs lists;

    private LinearLayout collections;
    private LinearLayout collectionTitle;

    @Override protected void onCreate(Bundle state) {
        dark = applyAppearance(new AppSettings(this));
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            systemBack = this::goBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, systemBack);
        }
        library = new DhikrLibrary(this);
        library.restoreSession(state);
        var preferences = library.preferences();
        filter = Filter.ALL;
        ui = new Ui(this);
        progress = new DhikrResume(this);
        order = new DhikrOrder(preferences);
        reorder = new DhikrReorder(this, ui);
        quiet = preferences.getBoolean("quietReader", false);
        autoNext = preferences.getBoolean("autoNext", true);
        haptic = preferences.getBoolean("completionHaptic", true);
        resume = preferences.getBoolean("resumeReader", true);
        autoPrayer = preferences.getBoolean("autoPrayer", false);
        if (state == null && autoPrayer) {
            home = false;
            prayer = progress.current();
        }
        if (state != null && state.getBundle("deadlines") != null) deadlines.putAll(state.getBundle("deadlines"));
        directory = new DhikrDirectory(this, ui, this::openPrayer, this::openTopic);
        meanings = preferences.getBoolean("meanings", L10n.english());
        tapCount = preferences.getBoolean("tapCount", true);
        font = Math.max(17, Math.min(34, preferences.getInt("font", 22)));
        if (state != null) {
            home = state.getBoolean("home", true);
            homeTop = state.getInt("homeTop");
            beforeManagement = state.getBundle("beforeManagement");
            beforeSearch = state.getBundle("beforeSearch");
            beforeTopic = state.getBundle("beforeTopic");
            activeEntry = state.getString("activeEntry");
            filter = Filter.fromStored(state.getString("screen"));
            prayer = (Prayer) state.getSerializable("prayer");
            topic = (DhikrTopic) state.getSerializable("topic");
            managing = state.getBoolean("managing");
            picking = state.getBoolean("picking");
            browseTopic = (DhikrTopic) state.getSerializable("browseTopic");
            searchText = state.getString("search", "");
            selectedListId = state.getString("readingList");
            if (selectedListId != null && library.readingList(selectedListId) == null) {
                home = true;
                selectedListId = null;
                picking = false;
                searchText = "";
            }
            viewingHidden = state.getBoolean("viewingHidden");
        }

        lists = new DhikrListDialogs(this, ui, library, this::refresh, this::openList, this::shareList, this::openHidden);
        if (state == null) enterReader();
        else render(state.getInt("first"), state.getInt("top"));
        Bundle draft = state == null ? null : state.getBundle("editor");
        if (draft != null) {
            String id = draft.getString("id");
            showEditor(prayer == null || id == null ? library.entry(id)
                    : library.withGoal(library.prayers.original(prayer, id), prayer), draft);
        }
        else if (state != null && state.getStringArrayList("orderDraft") != null) {
            reorderEntries();
            reorder.restore(state.getStringArrayList("orderDraft"));
        }
        else if (state != null) lists.restoreState(state.getBundle("listDialog"));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putStringArrayList("orderDraft", reorder.draftIds());
        state.putBundle("deadlines", deadlines);
        state.putBoolean("home", home);
        state.putInt("homeTop", homeTop);
        state.putBundle("beforeManagement", beforeManagement);
        state.putBundle("beforeSearch", beforeSearch);
        state.putBundle("beforeTopic", beforeTopic);
        state.putString("activeEntry", activeEntry);
        state.putString("screen", filter.name());
        state.putSerializable("prayer", prayer);
        state.putSerializable("topic", topic);
        state.putBoolean("managing", managing);
        state.putBoolean("picking", picking);
        state.putSerializable("browseTopic", browseTopic);
        state.putInt("first", list.getFirstVisiblePosition());
        state.putInt("top", listTop());
        state.putString("search", searchText);
        state.putString("readingList", selectedListId);
        state.putBoolean("viewingHidden", viewingHidden);
        if (editor != null) state.putBundle("editor", editor.draft());
        else state.putBundle("listDialog", lists.saveState());
        library.saveSession(state);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && systemBack != null)
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(systemBack);
        if (editor != null) editor.dialog.dismiss();
        timer.removeCallbacks(checkTime);
        reorder.dismiss();
        lists.dismiss();
        super.onDestroy();
    }

    private String scope() {
        if (prayer != null) return prayer.name();
        if (selectedListId != null) return selectedListId;
        return topic == null ? filter.name() : topic.name();
    }

    private boolean reading() {
        return !home && !managing && !picking && !viewingHidden && searchText.isEmpty();
    }

    private boolean expired() {
        return prayer != null && deadlines.getLong(prayer.name(), Long.MAX_VALUE) <= System.currentTimeMillis();
    }

    private void checkTime() {
        timer.removeCallbacks(checkTime);
        if (prayer == null) return;
        if (expired()) {
            activeEntry = null;
            beforeManagement = null;
            library.clearPrayerCounts(prayer);
            progress.clear(scope());
            deadlines.remove(prayer.name());
            if (reading()) {
                entryAdapter.notifyDataSetChanged();
                list.setSelectionFromTop(0, 0);
            }
        }
        if (!deadlines.containsKey(prayer.name())) deadlines.putLong(prayer.name(), progress.expiry(prayer));
        timer.postDelayed(checkTime, Math.max(1000, deadlines.getLong(prayer.name()) - System.currentTimeMillis()));
    }

    @Override protected void onResume() {
        super.onResume();
        checkTime();
    }

    @Override protected void onPause() {
        remember();
        timer.removeCallbacks(checkTime);
        super.onPause();
    }

    private void remember() {
        if (!resume || !reading() || expired() || list == null) return;
        int start = list.getFirstVisiblePosition();
        ReaderRow chosen = null;
        int offset = 0;
        for (int i = 0; i < list.getChildCount(); i++) {
            int position = start + i - list.getHeaderViewsCount();
            if (position < 0 || position >= entryAdapter.rows.size()) continue;
            ReaderRow row = entryAdapter.rows.get(position);
            View child = list.getChildAt(i);
            if (row.entry() == null || child.getBottom() < ui.dp(24)) continue;
            boolean active = row.key().equals(activeEntry);
            if (chosen != null && !active) continue;
            chosen = row;
            offset = start == 0 && listTop() >= 0 ? 1 : Math.min(child.getTop() - list.getPaddingTop(), 0);
            if (active) break;
        }
        if (chosen != null) progress.save(scope(), prayer, chosen.entry().id(), offset,
                library.count(chosen.entry(), chosen.topic().category), chosen.topic().name());
    }

    private void enterReader() {
        render(0, 0);
        checkTime();
        if (!reading() || !resume) return;
        var saved = progress.load(scope(), prayer);
        if (saved == null) return;
        for (int i = 0; i < entryAdapter.rows.size(); i++) {
            ReaderRow row = entryAdapter.rows.get(i);
            if (row.entry() == null || !saved.id().equals(row.entry().id())) continue;
            if (!saved.section().isEmpty() && !saved.section().equals(row.topic().name())) continue;
            activeEntry = row.key();
            library.restoreCount(row.entry(), row.topic().category, saved.count());
            if (saved.top() <= 0 && (i > 0 || saved.top() < 0))
                list.setSelectionFromTop(i + list.getHeaderViewsCount(), Math.min(0, saved.top()));
            return;
        }
        progress.clear(scope());
    }

    private void render(int first, int top) {
        library.countWithin(prayer);
        Ui.applyColors(this, dark);
        LinearLayout root = ui.column();
        root.setBackgroundColor(BG);
        root.setFocusableInTouchMode(true);
        Ui.insetPage(getWindow(), root, dark);
        LinearLayout pane = ui.column();
        int width = getResources().getConfiguration().screenWidthDp;
        LinearLayout.LayoutParams paneSize = new LinearLayout.LayoutParams(
                width > PAGE_WIDTH ? ui.dp(PAGE_WIDTH) : MATCH, 0, 1);
        paneSize.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(pane, paneSize);
        pane.addView(toolbar());

        list = new ListView(this);
        list.setLayoutDirection(L10n.layout());
        list.setDivider(null);
        list.setClipToPadding(false);
        list.setItemsCanFocus(true);
        ui.pad(list, PAGE_MARGIN, 0, PAGE_MARGIN);
        LinearLayout controls = ui.column();
        renderControls(controls);
        // Header and cards must be selectable for Android to restore scroll offsets
        // after leaving touch mode (keyboard, remote or accessibility navigation).
        list.addHeaderView(controls, null, true);
        entryAdapter = new Entries();
        list.setAdapter(entryAdapter);
        pane.addView(list, new LinearLayout.LayoutParams(MATCH, 0, 1));
        setContentView(root);
        root.requestFocus();
        list.setSelectionFromTop(Math.min(first, list.getCount() - 1), top);
        root.requestApplyInsets();
    }

    private int listTop() { return list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop(); }
    private Bundle position() {
        Bundle point = new Bundle();
        int first = list.getFirstVisiblePosition();
        point.putInt("first", first);
        point.putInt("top", listTop());
        int index = first - list.getHeaderViewsCount();
        if (index >= 0 && index < entryAdapter.rows.size())
            point.putString("row", entryAdapter.rows.get(index).anchor());
        return point;
    }

    private void restorePosition(Bundle point) {
        if (point == null) return;
        int first = point.getInt("first");
        String row = point.getString("row");
        if (row != null) {
            for (int i = 0; i < entryAdapter.rows.size(); i++) {
                if (!row.equals(entryAdapter.rows.get(i).anchor())) continue;
                first = i + list.getHeaderViewsCount();
                break;
            }
        }
        list.setSelectionFromTop(Math.min(first, list.getCount() - 1), point.getInt("top"));
    }

    private void startManagement(boolean pick) {
        remember();
        beforeManagement = position();
        beforeManagement.putString("search", searchText);
        beforeManagement.putBundle("beforeSearch", beforeSearch);
        beforeSearch = beforeTopic = null;
        managing = !pick;
        picking = pick;
        browseTopic = null;
        searchText = "";
        render(0, 0);
    }

    private void finishManagement() {
        picking = managing = false;
        browseTopic = null;
        beforeSearch = beforeTopic = null;
        searchText = "";
        if (expired()) checkTime();
        Bundle point = beforeManagement;
        beforeManagement = null;
        if (point == null) {
            enterReader();
            return;
        }
        searchText = point.getString("search", "");
        beforeSearch = point.getBundle("beforeSearch");
        render(0, 0);
        restorePosition(point);
    }

    private void refresh() {
        if (selectedListId != null && library.readingList(selectedListId) == null) {
            showDirectory();
            return;
        }
        Bundle point = position();
        updateCollections();
        entryAdapter.rebuild();
        entryAdapter.notifyDataSetChanged();
        restorePosition(point);
    }

    private LinearLayout toolbar() {
        LinearLayout row = ui.row();
        ui.pad(row, 8, 4, 5);
        row.addView(iconAction(L10n.english() ? "back-ltr" : "back-rtl", R.string.dhikr_back, INK,
                Color.TRANSPARENT, this::goBack));
        String pageTitle = getString(R.string.dhikr_toolbar_title);
        if (prayer != null) pageTitle = getString(picking ? R.string.post_add : R.string.post_title, L10n.tr(prayer.label));
        else if (topic != null) pageTitle = getString(topic.label);
        else if (!home && !viewingHidden && selectedListId == null)
            pageTitle = getString(filter == Filter.FAVORITES ? R.string.dhikr_favorites : R.string.dhikr_all);
        if (picking && selectedListId != null) pageTitle = getString(R.string.dhikr_manage);
        TextView title = ui.text(pageTitle, home ? 21 : 17, INK, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        ui.weighted(row, title);
        row.addView(iconAction("settings", R.string.dhikr_reader_settings, SUB, Color.TRANSPARENT, this::readerSettings));
        if (quiet && !home && !managing && !picking && !viewingHidden) {
            row.addView(iconAction("eye", R.string.dhikr_exit_quiet, ACCENT, SOFT, () -> {
                quiet = false;
                library.preferences().edit().putBoolean("quietReader", false).apply();
                render(list.getFirstVisiblePosition(), listTop());
            }));
        } else if (!picking && !managing && !viewingHidden) row.addView(iconAction("add", R.string.dhikr_add, ACCENT, SOFT,
                () -> {
                    if (prayer == null && selectedListId == null) showEditor(null, null);
                    else startManagement(true);
                }));
        return row;
    }

    private View iconAction(String icon, int label, int tint, int surface, Runnable action) {
        View button = ui.icon(icon, tint, 20);
        int size = ui.dp(TOUCH_TARGET_DP);
        button.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        button.setContentDescription(getString(label));
        ui.action(button, surface, CONTROL_RADIUS_DP, action);
        button.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        return button;
    }

    private void renderControls(LinearLayout page) {
        if (picking) {
            page.addView(ui.button(getString(R.string.post_new), false, () -> showEditor(null, null)),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            ui.gap(page, 8);
            page.addView(searchRow());
            if (selectedListId != null) {
                LinearLayout browse = ui.row();
                ui.weighted(browse, ui.quietButton(getString(browseTopic == null
                        ? R.string.dhikr_choose_section : browseTopic.label), this::chooseSection));
                browse.addView(ui.quietButton(getString(R.string.dhikr_done), this::finishManagement));
                page.addView(browse);
            } else ui.title(page, getString(R.string.post_choose));
        } else if (managing) {
            LinearLayout actions = ui.row();
            ui.weighted(actions, ui.quietButton(getString(R.string.dhikr_done), this::finishManagement));
            if (prayer != null) ui.weighted(actions, ui.quietButton(getString(R.string.post_reset), this::confirmRestore));
            page.addView(actions);
            page.addView(ui.text(getString(filter == Filter.FAVORITES ? R.string.dhikr_favorites_hint
                    : R.string.dhikr_visible_hint), 13, SUB, false));
            page.addView(searchRow());
        } else if (prayer != null) directory.prayerTabs(page, prayer);
        else page.addView(searchRow());
        index = ui.column();
        page.addView(index);
        if (home) {
            ui.gap(index, 9);
            directory.shortcuts(index, () -> openFilter(Filter.FAVORITES), () -> openFilter(Filter.ALL));
            LinearLayout heading = ui.row();
            ui.weighted(heading, ui.quietButton(getString(R.string.dhikr_lists_title), lists::manage));
            ui.weighted(heading, ui.quietButton(getString(R.string.dhikr_list_new), lists::createSection));
            index.addView(heading);
        } else if (!picking && !managing && !viewingHidden) {
            LinearLayout utilities = ui.row();
            TextView manage = ui.quietButton(getString(R.string.dhikr_manage),
                    () -> startManagement(selectedListId != null));
            manage.setTextSize(Ui.readableSize(13));
            ui.weighted(utilities, manage);
            Switch counter = new Switch(this);
            counter.setText(R.string.dhikr_counter_toggle);
            counter.setTextColor(SUB);
            counter.setTextSize(Ui.readableSize(12));
            counter.setChecked(tapCount && library.sectionCounting(scope()));
            counter.setEnabled(tapCount);
            counter.setAlpha(tapCount ? 1f : 0.45f);
            counter.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
            counter.setSwitchPadding(ui.dp(6));
            counter.setOnCheckedChangeListener((button, enabled) -> {
                library.sectionCounting(scope(), enabled);
                entryAdapter.notifyDataSetChanged();
            });
            ui.weighted(utilities, counter);
            page.addView(utilities);
        }
        collections = ui.column();
        if (home) index.addView(collections);
        collectionTitle = ui.row();
        page.addView(collectionTitle);
        if (home) directory.topics(index, () -> startActivity(new Intent(this, CompanionActivity.class)
                .putExtra("page", "dhikr").putExtra("fromAdhkar", true)));
        if (topic == DhikrTopic.TASBIH) page.addView(ui.text(getString(R.string.post_variant), 13, SUB, false));
        updateCollections();
    }

    private LinearLayout searchRow() {
        LinearLayout row = ui.row();
        row.setBackground(ui.cardSurface());
        View icon = ui.icon("search", SUB, 18);
        row.addView(icon, new LinearLayout.LayoutParams(ui.dp(38), ui.dp(TOUCH_TARGET_DP)));
        EditText search = new EditText(this);
        search.setHint(getString(R.string.dhikr_search));
        search.setHintTextColor(SUB);
        search.setTextColor(INK);
        search.setTextSize(Ui.readableSize(14));
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(DhikrLibrary.MAX_TITLE)});
        search.setText(searchText);
        search.setTextDirection(L10n.direction());
        search.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPaddingRelative(0, ui.dp(5), 0, ui.dp(5));
        search.setMinHeight(ui.dp(TOUCH_TARGET_DP));
        ui.weighted(row, search);
        View clear = iconAction("close", R.string.dhikr_clear_search, SUB, Color.TRANSPARENT,
                () -> search.setText(""));
        clear.setVisibility(searchText.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        row.addView(clear);
        search.setOnFocusChangeListener((view, focused) -> {
            var outline = ui.shape(PAPER, CARD_RADIUS_DP);
            outline.setStroke(ui.dp(focused ? 2 : 1), focused ? ACCENT : LINE);
            row.setBackground(outline);
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                if (searchText.isEmpty() && value.length() > 0) beforeSearch = position();
                searchText = value.toString();
                clear.setVisibility(searchText.isEmpty() ? View.INVISIBLE : View.VISIBLE);
                entryAdapter.rebuild();
                entryAdapter.notifyDataSetChanged();
                if (searchText.isEmpty()) {
                    restorePosition(beforeSearch);
                    beforeSearch = null;
                }
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        return row;
    }

    private void clearScreen() {
        remember();
        timer.removeCallbacks(checkTime);
        activeEntry = null;
        if (home && list.getFirstVisiblePosition() == 0) homeTop = listTop();
        home = false;
        beforeManagement = beforeSearch = beforeTopic = null;
        managing = false;
        browseTopic = null;
        picking = false;
        viewingHidden = false;
        topic = null;
        prayer = null;
        selectedListId = null;
        filter = Filter.ALL;
        searchText = "";
    }

    private void openFilter(Filter choice) {
        clearScreen();
        filter = choice;
        enterReader();
    }

    private void openTopic(DhikrTopic choice) {
        clearScreen();
        topic = choice;
        enterReader();
    }

    private void openPrayer(Prayer choice) {
        clearScreen();
        prayer = choice;
        enterReader();
    }

    private void showDirectory() {
        clearScreen();
        home = true;
        render(0, homeTop);
    }

    private void updateCollections() {
        collections.removeAllViews();
        if (home) {
            var sections = library.readingLists();
            for (int i = 0; i < sections.size(); i++) {
                var section = sections.get(i);
                LinearLayout row = ui.row();
                row.setBackground(ui.cardSurface());
                String label = section.pinned() ? getString(R.string.dhikr_list_pinned_name, section.name()) : section.name();
                ui.weighted(row, ui.quietButton(label, () -> openList(section.id())));
                for (int delta : new int[]{-1, 1}) {
                    int target = i + delta;
                    boolean allowed = target >= 0 && target < sections.size()
                            && sections.get(target).pinned() == section.pinned();
                    TextView move = ui.quietButton(delta < 0 ? "↑" : "↓", () -> {
                        if (library.moveSection(section.id(), delta)) updateCollections();
                    });
                    move.setContentDescription(getString(delta < 0 ? R.string.dhikr_reorder_up
                            : R.string.dhikr_reorder_down, section.name()));
                    move.setEnabled(allowed);
                    move.setAlpha(allowed ? 1f : 0.32f);
                    row.addView(move, new LinearLayout.LayoutParams(ui.dp(TOUCH_TARGET_DP), ui.dp(TOUCH_TARGET_DP)));
                }
                collections.addView(row);
                ui.gap(collections, 4);
            }
        }
        collectionTitle.removeAllViews();
        if (viewingHidden) {
            collectionTitle.setVisibility(View.VISIBLE);
            TextView title = ui.text(getString(R.string.dhikr_hidden_title), 17, INK, true);
            if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
            ui.weighted(collectionTitle, title);
            return;
        }
        var collection = selectedListId == null ? null : library.readingList(selectedListId);
        collectionTitle.setVisibility(collection == null ? View.GONE : View.VISIBLE);
        if (collection == null) return;
        TextView title = ui.text(picking ? getString(R.string.dhikr_destination, collection.name())
                : collection.name(), picking ? 14 : 17, picking ? SUB : INK, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        ui.weighted(collectionTitle, title);
        if (quiet || picking) return;
        collectionTitle.addView(iconAction("settings", R.string.dhikr_list_options, SUB, Color.TRANSPARENT,
                () -> lists.manage(collection.id())));
        collectionTitle.addView(iconAction("share", R.string.dhikr_list_share, ACCENT, Color.TRANSPARENT,
                () -> shareList(collection.id())));
    }

    private void openList(String id) {
        if (library.readingList(id) == null) return;
        clearScreen();
        selectedListId = id;
        enterReader();
    }

    private void openHidden() {
        clearScreen();
        viewingHidden = true;
        render(0, 0);
    }

    private void goBack() {
        if (!searchText.isEmpty()) {
            searchText = "";
            render(0, 0);
            restorePosition(beforeSearch);
            beforeSearch = null;
        } else if (picking && browseTopic != null) {
            browseTopic = null;
            render(0, 0);
            restorePosition(beforeTopic);
            beforeTopic = null;
        } else if (picking || managing) {
            finishManagement();
        } else if (viewingHidden) {
            showDirectory();
            lists.manage();
        } else if (!home) showDirectory();
        else finish();
    }

    @Override public void onBackPressed() { goBack(); }

    private void chooseSection() {
        DhikrTopic[] topics = DhikrTopic.values();
        String[] labels = new String[topics.length + 1];
        labels[0] = getString(R.string.dhikr_all);
        for (int i = 0; i < topics.length; i++) labels[i + 1] = getString(topics[i].label);
        ui.showDialog(new AlertDialog.Builder(this).setTitle(R.string.dhikr_choose_section)
                .setItems(labels, (dialog, position) -> {
                    if (browseTopic == null) beforeTopic = beforeSearch == null ? position() : beforeSearch;
                    beforeSearch = null;
                    browseTopic = position == 0 ? null : topics[position - 1];
                    searchText = "";
                    render(0, 0);
                }).create());
    }

    private void confirmRestore() {
        ui.showDialog(new AlertDialog.Builder(this)
                .setMessage(getString(R.string.post_confirm, L10n.tr(prayer.label)))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.post_reset, (dialog, which) -> {
                    library.prayers.restoreAll(prayer);
                    order.clear(scope());
                    progress.clear(scope());
                    library.clearPrayerCounts(prayer);
                    openPrayer(prayer);
                }).create());
    }

    private View choice(Entry entry, DhikrTopic section) {
        LinearLayout item = ui.column();
        ui.pad(item, 12, 9, 9);
        String title = digits(displayTitle(entry));
        if (library.isPersonal(entry)) title = getString(R.string.dhikr_personal) + " · " + title;
        item.addView(ui.text(title, 14, INK, true));
        TextView excerpt = ui.text(entry.arabic(), 13, SUB, false);
        excerpt.setMaxLines(2);
        excerpt.setEllipsize(TextUtils.TruncateAt.END);
        excerpt.setTextDirection(View.TEXT_DIRECTION_RTL);
        item.addView(excerpt);
        ui.action(item, PAPER, CONTROL_RADIUS_DP, () -> {
            Entry added = library.addToPrayer(prayer, entry);
            if (added == null) toast(R.string.dhikr_library_full);
            else showSaved(added);
        });
        item.setContentDescription(getString(R.string.post_add, L10n.tr(prayer.label)) + " · "
                + title + " · " + getString(section.label));
        LinearLayout wrapper = ui.column();
        wrapper.addView(item);
        ui.gap(wrapper, 6);
        return wrapper;
    }

    private void readerSettings() {
        LinearLayout content = ui.column();
        ui.pad(content, 18, 10, 10);
        String fontLabel = getString(R.string.dhikr_font);
        NumberControl fontSize = new NumberControl(this, ui, fontLabel, 17, 34, font, null);
        content.addView(fontSize.withLabel(ui, fontLabel));
        Switch globalCount = option(content, R.string.dhikr_count_everywhere, tapCount);
        Switch showMeanings = option(content, R.string.dhikr_meanings, meanings);
        Switch advance = option(content, R.string.dhikr_auto_next, autoNext);
        Switch vibration = option(content, R.string.dhikr_haptic, haptic);
        Switch latest = option(content, R.string.dhikr_auto_prayer, autoPrayer);
        Switch readingMode = option(content, R.string.dhikr_quiet, quiet);
        Switch bookmark = option(content, R.string.dhikr_resume, resume);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(R.string.dhikr_reader_settings).setView(scroll);
        if (reading() && !quiet && entryAdapter.rows.stream().filter(row -> row.entry() != null).limit(2).count() == 2) {
            builder.setNeutralButton(R.string.dhikr_reorder, null);
        }
        AlertDialog options = builder
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.settings_save, (dialog, action) -> {
                    font = fontSize.value() == null ? font : fontSize.value();
                    tapCount = globalCount.isChecked();
                    meanings = showMeanings.isChecked();
                    autoNext = advance.isChecked();
                    haptic = vibration.isChecked();
                    autoPrayer = latest.isChecked();
                    quiet = readingMode.isChecked();
                    if (resume && !bookmark.isChecked()) getSharedPreferences(DhikrResume.STORE, MODE_PRIVATE).edit().clear().apply();
                    resume = bookmark.isChecked();
                    library.preferences().edit().putInt("font", font).putBoolean("meanings", meanings).putBoolean("tapCount", tapCount)
                            .putBoolean("autoNext", autoNext).putBoolean("completionHaptic", haptic)
                            .putBoolean("autoPrayer", autoPrayer).putBoolean("quietReader", quiet)
                            .putBoolean("resumeReader", resume).apply();
                    render(list.getFirstVisiblePosition(), listTop());
                }).create();
        ui.showDialog(options);
        View sort = options.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (sort != null) sort.setOnClickListener(v -> reorderEntries());
    }

    private Switch option(LinearLayout content, int label, boolean checked) {
        Switch toggle = new Switch(this);
        toggle.setText(label);
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new android.content.res.ColorStateList(states, new int[]{ACCENT, SUB}));
        toggle.setTrackTintList(new android.content.res.ColorStateList(states,
                new int[]{(ACCENT & 0xffffff) | 0x66000000, (SUB & 0xffffff) | 0x33000000}));
        toggle.setTextColor(INK);
        toggle.setTextSize(Ui.readableSize(13));
        toggle.setSwitchPadding(ui.dp(8));
        toggle.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        toggle.setChecked(checked);
        content.addView(toggle, new LinearLayout.LayoutParams(MATCH, WRAP));
        return toggle;
    }

    private void reorderEntries() {
        var items = new java.util.LinkedHashMap<String,Entry>();
        for (ReaderRow row : entryAdapter.rows) if (row.entry() != null) items.put(row.entry().id(), row.entry());
        reorder.show(new ArrayList<>(items.values()), ids -> {
            order.save(scope(), ids);
            progress.clear(scope());
            refresh();
        });
    }

    private final class Entries extends BaseAdapter {
        private final List<ReaderRow> rows = new ArrayList<>();

        Entries() { rebuild(); }

        private void rebuild() {
            collect();
            if (!home && !managing && !picking && !viewingHidden && selectedListId == null
                    && order.has(scope())) {
                var seen = new java.util.HashSet<String>();
                rows.removeIf(row -> row.entry() == null || !seen.add(row.entry().id()));
                order.sort(scope(), rows, row -> row.entry().id());
            }
        }

        private void collect() {
            rows.clear();
            String key = DhikrLibrary.searchKey(searchText);
            index.setVisibility(home && key.isEmpty() ? View.VISIBLE : View.GONE);
            if (home && key.isEmpty()) return;
            if (prayer != null && !picking) {
                for (Entry entry : managing ? library.prayers.manageable(prayer) : library.prayers.entries(prayer, false)) {
                    if (!DhikrLibrary.matchesSearch(entry, key)) continue;
                    rows.add(new ReaderRow(DhikrTopic.AFTER, entry));
                }
                return;
            }
            if (viewingHidden || (selectedListId != null && !picking)) {
                List<Entry> items = viewingHidden ? library.hiddenEntries() : library.entriesInReadingList(selectedListId);
                for (Entry entry : items) {
                    if (DhikrLibrary.matchesSearch(entry, key))
                        rows.add(new ReaderRow(library.topic(entry, DhikrLibrary.firstCategory(entry)), entry));
                }
                return;
            }
            var groups = picking && prayer != null ? library.availableForPrayer(prayer)
                    : picking || (managing && filter != Filter.FAVORITES) ? library.includingHidden() : library.byTopic(filter);
            for (var group : groups.entrySet()) {
                DhikrTopic section = group.getKey();
                if (topic != null && section != topic) continue;
                if (picking && browseTopic != null && section != browseTopic) continue;
                boolean matchesTopic = DhikrLibrary.searchKey(getString(section.label)).contains(key);
                boolean first = true;
                for (Entry entry : group.getValue()) {
                    if (!matchesTopic && !DhikrLibrary.matchesSearch(entry, key)) continue;
                    if (first && topic == null) rows.add(new ReaderRow(section, null));
                    rows.add(new ReaderRow(section, entry));
                    first = false;
                }
            }
        }

        @Override public int getCount() {
            return home && DhikrLibrary.searchKey(searchText).isEmpty() ? 0 : Math.max(1, rows.size());
        }
        @Override public ReaderRow getItem(int position) { return rows.isEmpty() ? null : rows.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View reusable, ViewGroup parent) {
            ReaderRow row = getItem(position);
            if (row == null) {
                int empty = !DhikrLibrary.searchKey(searchText).isEmpty() ? R.string.dhikr_no_search_results
                        : viewingHidden ? R.string.dhikr_hidden_empty
                        : selectedListId != null ? R.string.dhikr_list_empty
                        : filter == Filter.FAVORITES ? R.string.dhikr_no_favorites : R.string.dhikr_no_visible_entries;
                TextView message = ui.text(getString(empty), 14, SUB, false);
                message.setGravity(Gravity.CENTER);
                ui.pad(message, 8, 26, 26);
                message.setBackground(ui.shape(PAPER, CARD_RADIUS_DP));
                return message;
            }
            if (row.entry() == null) {
                LinearLayout divider = ui.row();
                View marker = new View(AdhkarActivity.this);
                marker.setBackground(ui.shape(ACCENT, 2));
                divider.addView(marker, new LinearLayout.LayoutParams(ui.dp(3), ui.dp(15)));
                TextView heading = ui.text(getString(row.topic().label), 17, INK, true);
                if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
                ui.pad(heading, 8, 8, 8);
                ui.weighted(divider, heading);
                return divider;
            }
            if (managing || (picking && selectedListId != null)) {
                LinearLayout wrapper = ui.column();
                wrapper.addView(managementRow(row.entry()));
                ui.gap(wrapper, 5);
                return wrapper;
            }
            if (picking) return choice(row.entry(), row.topic());
            return renderEntry(row.entry(), row.topic().category);
        }
    }

    private record ReaderRow(DhikrTopic topic, Entry entry) {
        String key() { return topic.category.name() + ":" + entry.id(); }
        String anchor() { return topic.name() + ":" + (entry == null ? "" : entry.id()); }
    }

    private View managementRow(Entry entry) {
        LinearLayout panel = ui.column();
        panel.setBackground(ui.cardSurface());
        ui.pad(panel, 12, 4, 8);
        boolean membership = selectedListId != null;
        boolean favorite = filter == Filter.FAVORITES;
        CheckBox toggle = new CheckBox(this);
        toggle.setText(digits(displayTitle(entry)));
        toggle.setTextColor(INK);
        toggle.setTextSize(Ui.readableSize(15));
        toggle.setMinHeight(ui.dp(TOUCH_TARGET_DP));
        toggle.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        toggle.setChecked(membership ? library.readingList(selectedListId).entryIds().contains(entry.id())
                : favorite ? library.favorite(entry) : prayer != null ? library.prayers.visible(prayer, entry)
                : !library.isHidden(entry));
        toggle.setOnClickListener(view -> {
            boolean ok = true;
            if (membership) ok = library.toggleReadingListEntry(selectedListId, entry.id());
            else if (favorite) ok = library.toggleFavorite(entry);
            else if (prayer != null) ok = library.prayers.setVisible(prayer, entry, toggle.isChecked());
            else ok = library.setHidden(entry, !toggle.isChecked());
            if (!ok) {
                toggle.toggle();
                toast(membership ? R.string.dhikr_list_entries_full : R.string.dhikr_library_full);
            }
            entryAdapter.notifyDataSetChanged();
        });
        panel.addView(toggle, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView excerpt = ui.text(entry.arabic(), 13, SUB, false);
        excerpt.setMaxLines(2);
        excerpt.setEllipsize(TextUtils.TruncateAt.END);
        panel.addView(excerpt);
        Entry base = prayer == null ? null : library.prayers.restorable(prayer, entry);
        if (base != null) panel.addView(ui.quietButton(getString(R.string.dhikr_restore_entry), () ->
                ui.showDialog(new AlertDialog.Builder(this).setTitle(R.string.dhikr_restore_entry)
                        .setMessage(base.arabic()).setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.post_restore, (d, which) -> {
                            library.prayers.restore(prayer, base);
                            refresh();
                        }).create())));
        return panel;
    }

    private View renderEntry(Entry entry, Category category) {
        LinearLayout row = ui.column();
        LinearLayout card = ui.column();
        card.setBackground(ui.cardSurface());
        row.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout touchArea = ui.column();
        card.addView(touchArea, new LinearLayout.LayoutParams(MATCH, WRAP));

        boolean personal = library.isPersonal(entry);
        LinearLayout legend = ui.row();
        TextView title = ui.text(digits(displayTitle(entry)), 15, ACCENT, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        ui.weighted(legend, title);
        if (viewingHidden) {
            View restore = iconAction("eye", R.string.dhikr_unhide, ACCENT, Color.TRANSPARENT, () -> {
                if (library.setHidden(entry, false)) refresh();
            });
            restore.setContentDescription(getString(R.string.dhikr_unhide) + " · " + displayTitle(entry));
            legend.addView(restore);
        }
        touchArea.addView(legend);
        if (personal) touchArea.addView(ui.text(getString(R.string.dhikr_personal), 11, SUB, false));
        else if (!managing && library.originalGoal(entry, prayer) != entry.repeats())
            touchArea.addView(ui.text(getString(R.string.dhikr_custom_goal), 11, SUB, false));
        ui.gap(touchArea, 5);
        TextView arabic = ui.text(entry.arabic(), font, INK, false);
        arabic.setTextDirection(View.TEXT_DIRECTION_RTL);
        arabic.setGravity(Gravity.RIGHT | Gravity.TOP);
        arabic.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        arabic.setLineSpacing(ui.dp(6), 1.12f);
        touchArea.addView(arabic);
        if (meanings && !entry.pronunciation().isEmpty()) {
            ui.gap(touchArea, 7);
            touchArea.addView(latin(entry.pronunciation(), INK));
        }
        if (meanings && !entry.meaning().isEmpty()) {
            ui.gap(touchArea, 5);
            touchArea.addView(latin(entry.meaning(), SUB));
        }
        if (!home && tapCount && !viewingHidden && !managing && library.sectionCounting(scope())) installCounter(touchArea, entry, category);
        else if (entry.repeats() > 0) {
            touchArea.addView(ui.text(getString(R.string.dhikr_target, digits(entry.repeats())), 13, ACCENT, true));
        }
        ui.pad(touchArea, 16, 13, 5);
        if (viewingHidden || managing || quiet) {
            ui.gap(row, 12);
            return row;
        }
        ui.line(card);

        LinearLayout actions = ui.row();
        ui.pad(actions, 4, 2, 2);
        boolean favorite = library.favorite(entry);
        int favoriteAction = favorite ? R.string.dhikr_remove_favorite : R.string.dhikr_favorite;
        View favoriteButton = entryAction(favorite ? "star-filled" : "star",
                R.string.dhikr_action_favorite, favoriteAction, entry, favorite ? ACCENT : SUB, () -> {
            if (library.toggleFavorite(entry)) refresh();
            else toast(R.string.dhikr_library_full);
        });
        favoriteButton.setSelected(favorite);
        int edit = R.string.dhikr_edit;
        ui.weighted(actions, favoriteButton);
        ui.weighted(actions, entryAction("edit", edit, edit, entry, SUB, () -> showEditor(entry, null)));
        if (selectedListId == null) {
            ui.weighted(actions, entryAction("list", R.string.dhikr_action_lists, R.string.dhikr_list_choose,
                    entry, SUB, () -> lists.choose(entry)));
        } else {
            ui.weighted(actions, entryAction("close", R.string.dhikr_remove_entry,
                    R.string.dhikr_remove_entry_from_list, entry, SUB, () -> {
                        if (library.toggleReadingListEntry(selectedListId, entry.id())) refresh();
                    }));
        }
        ui.weighted(actions, entryAction("share", R.string.dhikr_share, R.string.dhikr_share,
                entry, SUB, () -> shareText(displayTitle(entry), entryText(entry, prayer))));
        card.addView(actions);
        if (!entry.link().isEmpty()) {
            boolean fromHisn = entry.id().startsWith("hisn-");
            String referenceLabel = fromHisn ? getString(R.string.dhikr_hisn_reference) : digits(entry.source());
            TextView reference = ui.quietButton(referenceLabel, () -> {
                if (fromHisn) showHisnReference(entry);
                else openSource(entry.link());
            });
            reference.setTextSize(Ui.readableSize(12));
            card.addView(reference, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        ui.gap(row, 12);
        return row;
    }

    private View entryAction(String icon, int label, int description, Entry entry, int tint, Runnable action) {
        LinearLayout button = ui.column();
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        ui.pad(button, 2, 4, 4);
        View glyph = ui.icon(icon, tint, 17);
        button.addView(glyph, new LinearLayout.LayoutParams(ui.dp(23), ui.dp(21)));
        TextView name = ui.text(getString(label), 10, tint, true);
        name.setGravity(Gravity.CENTER);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
        button.setContentDescription(getString(description) + " · " + displayTitle(entry));
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        ui.action(button, Color.TRANSPARENT, CONTROL_RADIUS_DP, action);
        return button;
    }

    private String entryText(Entry entry, Prayer scope) {
        String text = digits(displayTitle(entry)) + "\n" + entry.arabic();
        boolean custom = !library.isPersonal(entry) && library.originalGoal(entry, scope) != entry.repeats();
        if (custom) text += "\n" + getString(R.string.dhikr_custom_goal);
        if (entry.repeats() > 0) text += "\n" + getString(R.string.dhikr_target, digits(entry.repeats()));
        if (!entry.source().isEmpty()) text += "\n" + digits(entry.source());
        if (!entry.link().isEmpty()) text += "\n" + entry.link();
        return text;
    }

    private void shareList(String id) {
        var collection = library.readingList(id);
        if (collection == null) return;
        var entries = library.entriesInReadingList(id);
        if (entries.isEmpty()) {
            toast(R.string.dhikr_list_empty);
            return;
        }
        StringBuilder text = new StringBuilder(collection.name());
        for (Entry entry : entries) text.append("\n\n").append(entryText(entry, null));
        shareText(collection.name(), text.toString());
    }

    private void shareText(String title, String text) {
        try {
            Intent share = DhikrShare.createIntent(this, title, text);
            startActivity(Intent.createChooser(share, getString(R.string.dhikr_share)));
        } catch (java.io.IOException | ActivityNotFoundException | IllegalArgumentException unavailable) {
            toast(R.string.dhikr_share_unavailable);
        }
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
        android.widget.ProgressBar progress = hasTarget
                ? new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal) : null;
        if (progress != null) {
            progress.setMax(entry.repeats());
            progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
            progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(LINE));
            progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        Runnable update = () -> {
            int count = library.count(entry, category);
            String label = hasTarget ? getString(R.string.dhikr_count_goal, digits(count), digits(entry.repeats()))
                    : getString(R.string.dhikr_count, digits(count));
            value.setText(label);
            if (progress != null) progress.setProgress(count);
            if (android.os.Build.VERSION.SDK_INT >= 30) touchArea.setStateDescription(label);
            reset.setEnabled(count > 0);
            reset.setAlpha(count > 0 ? 1f : .5f);
        };
        reset.setOnClickListener(button -> {
            activeEntry = category.name() + ":" + entry.id();
            library.reset(entry, category);
            update.run();
        });
        status.addView(reset);
        touchArea.addView(status);
        if (progress != null) {
            touchArea.addView(progress, new LinearLayout.LayoutParams(MATCH, ui.dp(4)));
            ui.gap(touchArea, 7);
        }
        ui.action(touchArea, android.graphics.Color.TRANSPARENT, CARD_RADIUS_DP, () -> {
            if (expired()) { checkTime(); return; }
            activeEntry = category.name() + ":" + entry.id();
            int before = library.count(entry, category);
            int after = library.countNext(entry, category);
            update.run();
            if (!hasTarget || after != entry.repeats() || before == after) return;
            if (haptic) touchArea.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            if (!autoNext) return;
            int position = list.getPositionForView(touchArea) - list.getHeaderViewsCount();
            if (position < 0) return;
            for (int i = position + 1; i < entryAdapter.rows.size(); i++) {
                ReaderRow next = entryAdapter.rows.get(i);
                if (next.entry() == null) continue;
                activeEntry = next.key();
                list.setSelectionFromTop(i + list.getHeaderViewsCount(), 0);
                break;
            }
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
        private final int initialCategory;
        private int categoryIndex;

        Editor(Entry original, Bundle draft) {
            this.original = original;
            personal = original != null && library.isPersonal(original);
            DhikrTopic initial = prayer != null ? DhikrTopic.AFTER : topic != null ? topic
                    : original == null ? DhikrTopic.SUPPLICATION : library.topic(original, DhikrLibrary.firstCategory(original));
            int editorTitle = original == null ? R.string.dhikr_add : R.string.dhikr_edit_title;
            LinearLayout form = ui.column();
            ui.pad(form, 18, 12, 12);
            TextView formTitle = ui.text(getString(editorTitle), 19, INK, true);
            if (android.os.Build.VERSION.SDK_INT >= 28) formTitle.setAccessibilityHeading(true);
            form.addView(formTitle);
            ui.gap(form, 9);
            if (original != null && !personal) {
                form.addView(ui.text(getString(prayer == null ? R.string.dhikr_copy_note
                        : R.string.dhikr_prayer_copy_note), 12, SUB, false));
                ui.gap(form, 8);
            }
            String target = getString(R.string.dhikr_repeat_goal);
            repetitions = new NumberControl(AdhkarActivity.this, ui, target, 0, DhikrLibrary.MAX_REPETITIONS,
                    original == null ? 0 : original.repeats(), draft == null ? null : draft.getString("repetitions"));
            form.addView(repetitions.withLabel(ui, target));
            form.addView(ui.text(getString(R.string.dhikr_open_goal, digits(0)), 12, SUB, false));

            if (original != null && !personal) {
                int baseline = library.originalGoal(original, prayer);
                if (original.repeats() != baseline) {
                    TextView restore = ui.quietButton(getString(R.string.dhikr_restore_goal, digits(baseline)),
                            () -> repetitions.setValue(baseline));
                    form.addView(restore, new LinearLayout.LayoutParams(MATCH, WRAP));
                }
            }
            ui.gap(form, 7);
            title = textField(form, R.string.dhikr_field_title, DhikrLibrary.MAX_TITLE,
                    draft != null ? draft.getString("title") : original == null ? "" : displayTitle(original), false);
            text = textField(form, R.string.dhikr_field_text, DhikrLibrary.MAX_TEXT,
                    draft != null ? draft.getString("text") : original == null ? "" : original.arabic(), true);

            String categoryLabel = getString(R.string.dhikr_category);
            TextView heading = ui.text(categoryLabel, 14, INK, true);
            initialCategory = initial.ordinal();
            categoryIndex = draft == null ? initialCategory : draft.getInt("category", initialCategory);
            category = ui.selector(getString(DhikrTopic.values()[categoryIndex].label), this::chooseCategory);
            category.setId(View.generateViewId());
            heading.setLabelFor(category.getId());
            if (prayer == null) {
                form.addView(heading);
                form.addView(category, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            ui.gap(form, 6);

            ScrollView scroll = new ScrollView(AdhkarActivity.this);
            scroll.addView(form);
            AlertDialog.Builder builder = new AlertDialog.Builder(AdhkarActivity.this).setView(scroll)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.settings_save, null);
            if (personal && prayer == null) builder.setNeutralButton(R.string.dhikr_delete, null);
            dialog = builder.create();
        }

        void show() {
            ui.showDialog(dialog);
            dialog.setOnDismissListener(ignored -> {
                if (editor == this) editor = null;
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> save());
            if (personal && prayer == null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> confirmDelete());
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
            if (original != null && categoryIndex == initialCategory
                    && enteredTitle.trim().equals(displayTitle(original).trim())
                    && enteredText.trim().equals(original.arabic().trim())) {
                if (original.repeats() != count) {
                    if (personal) library.save(original, enteredTitle, enteredText, count, original.categories());
                    else library.setGoal(original, prayer, count);
                    refresh();
                }
                dialog.dismiss();
                return;
            }
            DhikrTopic selected = DhikrTopic.values()[categoryIndex];
            Set<Category> categories = original != null && selected == library.topic(original, DhikrLibrary.firstCategory(original))
                    ? original.categories() : EnumSet.of(selected.category);
            DhikrTopic override = categories.size() > 1 ? null : selected;
            Entry saved = library.save(original, enteredTitle, enteredText, count, categories, override, prayer);
            if (saved == null) {
                toast(R.string.dhikr_library_full);
                return;
            }
            dialog.dismiss();
            viewingHidden = false;
            var activeList = selectedListId == null ? null : library.readingList(selectedListId);
            if (activeList != null && !activeList.entryIds().contains(saved.id())
                    && !library.toggleReadingListEntry(activeList.id(), saved.id())) {
                toast(R.string.dhikr_list_entries_full);
                selectedListId = null;
            }
            if (filter == Filter.FAVORITES && !library.favorite(saved) && !library.toggleFavorite(saved))
                toast(R.string.dhikr_library_full);
            if (original != null) {
                // Keep the edited card in place, including a prayer-specific replacement.
                refresh();
                return;
            }
            if (prayer == null && selectedListId == null
                    && (home || (filter == Filter.FAVORITES && !library.favorite(saved)) || topic != null)) {
                clearScreen();
                topic = selected;
            }
            showSaved(saved);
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
            String[] labels = new String[DhikrTopic.values().length];
            for (int index = 0; index < DhikrTopic.values().length; index++) labels[index] = getString(DhikrTopic.values()[index].label);
            ui.showDialog(new AlertDialog.Builder(AdhkarActivity.this).setTitle(R.string.dhikr_category)
                    .setSingleChoiceItems(labels, categoryIndex, (picker, selected) -> {
                        categoryIndex = selected;
                        category.setText(labels[selected]);
                        picker.dismiss();
                    }).setNegativeButton(android.R.string.cancel, null).create());
        }
    }

    private void showSaved(Entry entry) {
        if (picking) {
            picking = false;
            browseTopic = null;
            beforeSearch = beforeManagement = beforeTopic = null;
            searchText = "";
        }
        if (!DhikrLibrary.matchesSearch(entry, DhikrLibrary.searchKey(searchText))) searchText = "";
        render(0, 0);
        for (int index = 0; index < entryAdapter.rows.size(); index++) {
            ReaderRow row = entryAdapter.rows.get(index);
            if (row.entry() != null && row.entry().id().equals(entry.id())) {
                list.setSelectionFromTop(index + list.getHeaderViewsCount(), 0);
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
