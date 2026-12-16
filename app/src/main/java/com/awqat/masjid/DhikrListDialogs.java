package com.awqat.masjid;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Small management surfaces for personal dhikr lists and their membership. */
final class DhikrListDialogs {
    private enum Mode { MANAGE, ACTIONS, PICK, NAME, DELETE }

    private final Activity activity;
    private final Ui ui;
    private final DhikrLibrary library;
    private final Runnable onChanged;
    private final BiConsumer<String, Bundle> openList;
    private final Consumer<String> shareList;
    private final Runnable openHidden;
    private AlertDialog dialog;
    private EditText nameField;
    private Mode mode;
    private String listId;
    private String entryId;
    private boolean fromDirectory;

    DhikrListDialogs(Activity activity, Ui ui, DhikrLibrary library, Runnable onChanged,
                     BiConsumer<String, Bundle> openList, Consumer<String> shareList, Runnable openHidden) {
        this.activity = activity;
        this.ui = ui;
        this.library = library;
        this.onChanged = onChanged;
        this.openList = openList;
        this.shareList = shareList;
        this.openHidden = openHidden;
    }

    void createSection() {
        fromDirectory = false;
        editName(null, null, null);
    }

    void manage() {
        fromDirectory = true;
        var lists = library.readingLists();
        var builder = new AlertDialog.Builder(activity).setCustomTitle(heading(activity.getString(R.string.dhikr_lists_title)))
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.dhikr_hidden_title, (pressed, which) -> openHidden.run())
                .setPositiveButton(R.string.dhikr_list_new, (pressed, which) -> editName(null, null, null));
        if (lists.isEmpty()) {
            builder.setMessage(R.string.dhikr_lists_empty);
        } else {
            String[] names = new String[lists.size()];
            for (int i = 0; i < lists.size(); i++) {
                var item = lists.get(i);
                names[i] = item.pinned() ? activity.getString(R.string.dhikr_list_pinned_name, item.name()) : item.name();
            }
            builder.setItems(names, (pressed, position) -> actions(lists.get(position).id()));
        }
        show(builder.create(), Mode.MANAGE, null, null);
    }

    void manage(String id) {
        fromDirectory = false;
        actions(id);
    }

    private void actions(String id) {
        var list = library.readingList(id);
        if (list == null) {
            manage();
            return;
        }
        LinearLayout actions = form();
        addAction(actions, R.string.dhikr_list_open, () -> openList.accept(id,
                fromDirectory ? dialogState(Mode.ACTIONS, id, null) : null), true);
        addAction(actions, R.string.dhikr_list_share, () -> shareList.accept(id), !library.entriesInReadingList(id).isEmpty());
        addAction(actions, R.string.dhikr_list_rename, () -> editName(id, null, null), true);
        addAction(actions, list.pinned() ? R.string.dhikr_list_unpin : R.string.dhikr_list_pin, () -> {
            if (library.toggleReadingListPin(id)) onChanged.run();
            actions(id);
        }, !library.orderLocked());
        addAction(actions, R.string.dhikr_list_delete, () -> confirmDelete(id), true);
        var pane = new AlertDialog.Builder(activity).setCustomTitle(heading(list.name())).setView(scroll(actions))
                .setNegativeButton(fromDirectory ? R.string.dhikr_lists_back : android.R.string.cancel,
                        (pressed, which) -> returnToDirectory()).create();
        pane.setOnCancelListener(pressed -> returnToDirectory());
        show(pane, Mode.ACTIONS, id, null);
    }

    private void returnToDirectory() {
        if (fromDirectory) manage();
    }

    void choose(DhikrCatalog.Entry entry) {
        fromDirectory = false;
        var lists = library.readingLists();
        String id = entry.id();
        var builder = new AlertDialog.Builder(activity).setCustomTitle(heading(activity.getString(R.string.dhikr_list_choose)))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.dhikr_list_new, (pressed, which) -> editName(null, id, null));
        if (lists.isEmpty()) {
            builder.setMessage(R.string.dhikr_lists_empty);
        } else {
            LinearLayout choices = form();
            for (var list : lists) {
                CheckBox membership = new CheckBox(activity);
                membership.setText(list.name());
                membership.setTextColor(Ui.INK);
                membership.setTextSize(Ui.readableSize(14));
                membership.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                membership.setMinimumHeight(ui.dp(Ui.TOUCH_TARGET_DP));
                membership.setChecked(list.entryIds().contains(id));
                membership.setOnClickListener(view -> {
                    if (library.toggleReadingListEntry(list.id(), id)) onChanged.run();
                    else {
                        var current = library.readingList(list.id());
                        membership.setChecked(current != null && current.entryIds().contains(id));
                        toast(R.string.dhikr_list_entries_full);
                    }
                });
                choices.addView(membership, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            }
            builder.setView(scroll(choices)).setNegativeButton(android.R.string.ok, null);
        }
        show(builder.create(), Mode.PICK, null, id);
    }

    private void editName(String id, String fromEntry, String draft) {
        var list = id == null ? null : library.readingList(id);
        if (id != null && list == null) {
            manage();
            return;
        }
        LinearLayout form = form();
        TextView label = ui.text(activity.getString(R.string.dhikr_list_name), 14, Ui.INK, true);
        EditText field = new EditText(activity);
        field.setId(View.generateViewId());
        label.setLabelFor(field.getId());
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setSingleLine(true);
        field.setTextColor(Ui.INK);
        field.setTextSize(Ui.readableSize(15));
        field.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(DhikrLists.MAX_NAME)});
        field.setText(draft == null ? list == null ? "" : list.name() : draft);
        field.setSelection(field.length());
        ui.field(field);
        ui.pad(field, 11, 2, 2);
        form.addView(label);
        ui.gap(form, 4);
        form.addView(field, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        var pane = new AlertDialog.Builder(activity)
                .setCustomTitle(heading(activity.getString(id == null ? R.string.dhikr_list_new : R.string.dhikr_list_rename)))
                .setView(form).setNegativeButton(android.R.string.cancel, (pressed, which) -> returnFromName(id, fromEntry))
                .setPositiveButton(R.string.settings_save, null).create();
        show(pane, Mode.NAME, id, fromEntry);
        nameField = field;
        pane.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = field.getText().toString().trim();
            if (!DhikrLibrary.validText(name, DhikrLists.MAX_NAME)) {
                field.setError(activity.getString(R.string.dhikr_list_name_required));
                return;
            }
            var saved = library.saveReadingList(id, name);
            if (saved == null) {
                field.setError(activity.getString(R.string.dhikr_lists_full));
                return;
            }
            if (fromEntry != null && !library.toggleReadingListEntry(saved.id(), fromEntry)) {
                toast(R.string.dhikr_list_entries_full);
            }
            onChanged.run();
            if (fromEntry == null && id == null) {
                pane.dismiss();
                // Returning from a newly created section must not reopen the completed name form.
                openList.accept(saved.id(), fromDirectory ? dialogState(Mode.MANAGE, null, null) : null);
            } else {
                returnFromName(saved.id(), fromEntry);
            }
        });
        pane.setOnCancelListener(pressed -> returnFromName(id, fromEntry));
        field.requestFocus();
        if (pane.getWindow() != null) pane.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void returnFromName(String id, String fromEntry) {
        DhikrCatalog.Entry entry = fromEntry == null ? null : library.entry(fromEntry);
        if (entry != null) choose(entry);
        else if (id != null) actions(id);
        else returnToDirectory();
    }

    private void confirmDelete(String id) {
        var list = library.readingList(id);
        if (list == null) {
            manage();
            return;
        }
        var pane = new AlertDialog.Builder(activity).setCustomTitle(heading(activity.getString(R.string.dhikr_list_delete)))
                .setMessage(activity.getString(R.string.dhikr_list_delete_confirm, list.name()))
                .setNegativeButton(android.R.string.cancel, (pressed, which) -> actions(id))
                .setPositiveButton(R.string.dhikr_list_delete, (pressed, which) -> {
                    if (library.deleteReadingList(id)) onChanged.run();
                    returnToDirectory();
                }).create();
        show(pane, Mode.DELETE, id, null);
        pane.setOnCancelListener(pressed -> actions(id));
    }

    Bundle saveState() {
        if (mode == null) return null;
        Bundle state = dialogState(mode, listId, entryId);
        if (nameField != null) state.putString("name", nameField.getText().toString());
        return state;
    }

    private Bundle dialogState(Mode mode, String listId, String entryId) {
        Bundle state = new Bundle();
        state.putString("mode", mode.name());
        state.putBoolean("directory", fromDirectory);
        state.putString("list", listId);
        state.putString("entry", entryId);
        return state;
    }

    void restoreState(Bundle state) {
        if (state == null) return;
        fromDirectory = state.getBoolean("directory");
        String id = state.getString("list");
        String entry = state.getString("entry");
        String restored = state.getString("mode", "");
        for (Mode candidate : Mode.values()) {
            if (!candidate.name().equals(restored)) continue;
            switch (candidate) {
                case MANAGE -> manage();
                case ACTIONS -> actions(id);
                case PICK -> {
                    DhikrCatalog.Entry selected = entry == null ? null : library.entry(entry);
                    if (selected != null) choose(selected);
                }
                case NAME -> editName(id, entry, state.getString("name"));
                case DELETE -> confirmDelete(id);
            }
            return;
        }
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        nameField = null;
        mode = null;
        listId = null;
        entryId = null;
    }

    private void addAction(LinearLayout actions, int label, Runnable action, boolean enabled) {
        View button = ui.quietButton(activity.getString(label), () -> {
            dismiss();
            action.run();
        });
        button.setEnabled(enabled);
        if (!enabled) button.setAlpha(.5f);
        actions.addView(button, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
    }

    private LinearLayout form() {
        LinearLayout result = ui.column();
        ui.pad(result, 18, 8, 8);
        return result;
    }

    private TextView heading(String title) {
        TextView result = ui.text(title, 17, Ui.INK, true);
        ui.pad(result, 18, 16, 2);
        if (android.os.Build.VERSION.SDK_INT >= 28) result.setAccessibilityHeading(true);
        return result;
    }

    private ScrollView scroll(LinearLayout content) {
        ScrollView view = new ScrollView(activity);
        view.addView(content);
        return view;
    }

    private void show(AlertDialog next, Mode nextMode, String list, String entry) {
        dismiss();
        dialog = next;
        mode = nextMode;
        listId = list;
        entryId = entry;
        ui.showDialog(next);
        next.setOnDismissListener(pressed -> {
            if (dialog == next) dismiss();
        });
    }

    private void toast(int message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
