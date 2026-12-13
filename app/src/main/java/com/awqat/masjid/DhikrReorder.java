package com.awqat.masjid;

import static com.awqat.masjid.DisplayFormat.digits;
import static com.awqat.masjid.Ui.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A local draft. Moving an item never changes the library until Save is pressed. */
final class DhikrReorder extends BaseAdapter {
    private final Activity activity;
    private final Ui ui;
    private final List<DhikrCatalog.Entry> draft = new ArrayList<>();
    private final List<DhikrCatalog.Entry> initial = new ArrayList<>();
    private final ListView list;
    private AlertDialog dialog;
    private int source = -1, target = -1;
    private float pointerY;

    DhikrReorder(Activity activity, Ui ui) {
        this.activity = activity;
        this.ui = ui;
        list = new ListView(activity);
        list.setLayoutDirection(L10n.layout());
        list.setItemsCanFocus(true);
        list.setDivider(null);
        list.setOnDragListener((view, event) -> handleDrag(event));
        list.setAdapter(this);
    }

    void show(List<DhikrCatalog.Entry> entries, Consumer<List<String>> onSave) {
        if (entries.size() < 2) return;
        dismiss();
        if (list.getParent() instanceof ViewGroup parent) parent.removeView(list);
        initial.clear();
        initial.addAll(entries);
        draft.clear();
        draft.addAll(entries);
        notifyDataSetChanged();
        LinearLayout heading = ui.column();
        ui.pad(heading, 16, 10, 5);
        ui.title(heading, activity.getString(R.string.dhikr_reorder_title));
        heading.addView(ui.text(activity.getString(R.string.dhikr_reorder_hint), 12, SUB, false));
        dialog = new AlertDialog.Builder(activity).setCustomTitle(heading).setView(list)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.settings_save, (d, which) -> {
                    List<String> ids = new ArrayList<>(draft.size());
                    for (var entry : draft) ids.add(entry.id());
                    onSave.accept(ids);
                }).create();
        dialog.setOnDismissListener(ignored -> endDrag());
        ui.showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.INVISIBLE);
    }

    ArrayList<String> draftIds() {
        if (dialog == null || !dialog.isShowing()) return null;
        ArrayList<String> ids = new ArrayList<>();
        for (var entry : draft) ids.add(entry.id());
        return ids;
    }

    void restore(List<String> ids) {
        if (ids == null || ids.size() != draft.size() || dialog == null) return;
        var rank = new java.util.HashMap<String,Integer>();
        for (int i = 0; i < ids.size(); i++) rank.put(ids.get(i), i);
        draft.sort(java.util.Comparator.comparingInt(item -> rank.getOrDefault(item.id(), ids.size())));
        notifyDataSetChanged();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(draft.equals(initial) ? View.INVISIBLE : View.VISIBLE);
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
    }

    @Override public int getCount() { return draft.size(); }
    @Override public DhikrCatalog.Entry getItem(int position) { return draft.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View reusable, ViewGroup parent) {
        LinearLayout row = ui.row();
        ui.pad(row, 6, 2, 2);
        row.setBackgroundColor(position == target ? SOFT : Color.TRANSPARENT);
        TextView grip = ui.text("≡", 18, ACCENT, true);
        grip.setGravity(Gravity.CENTER);
        grip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(grip, new LinearLayout.LayoutParams(ui.dp(30), ui.dp(TOUCH_TARGET_DP)));
        String title = name(position);
        TextView label = ui.text(title, 13, INK, true);
        label.setMaxLines(3);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        ui.weighted(row, label);
        row.setOnLongClickListener(view -> {
            source = position;
            if (view.startDragAndDrop(android.content.ClipData.newPlainText("dhikr", ""), new View.DragShadowBuilder(view), this, 0)) return true;
            endDrag();
            return false;
        });
        arrow(row, position, -1, title);
        arrow(row, position, 1, title);
        return row;
    }

    private String name(int position) {
        var entry = getItem(position);
        return digits(L10n.english() && !entry.englishTitle().isEmpty() ? entry.englishTitle() : entry.title());
    }

    private void arrow(LinearLayout row, int index, int step, String name) {
        boolean up = step < 0;
        TextView button = ui.quietButton(up ? "↑" : "↓", () -> move(index, index + step));
        button.setContentDescription(activity.getString(up ? R.string.dhikr_reorder_up : R.string.dhikr_reorder_down, name));
        button.setEnabled(index + step >= 0 && index + step < getCount());
        button.setAlpha(button.isEnabled() ? 1f : .4f);
        button.setTextSize(Ui.readableSize(19));
        button.setPadding(0, 0, 0, 0);
        row.addView(button, new LinearLayout.LayoutParams(ui.dp(TOUCH_TARGET_DP), WRAP));
    }

    private void move(int from, int to) {
        if (from < 0 || from >= getCount() || to < 0 || to >= getCount() || from == to) return;
        draft.add(to, draft.remove(from));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(
                draft.equals(initial) ? View.INVISIBLE : View.VISIBLE);
        notifyDataSetChanged();
        list.smoothScrollToPosition(to);
        list.announceForAccessibility(activity.getString(R.string.dhikr_reorder_position,
                name(to), digits(to + 1), digits(getCount())));
    }

    private boolean handleDrag(DragEvent event) {
        if (event.getLocalState() != this || source < 0) return false;
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_LOCATION -> {
                pointerY = event.getY();
                list.removeCallbacks(edgeScroll);
                edgeScroll.run();
            }
            case DragEvent.ACTION_DROP -> {
                int from = source;
                int to = positionAt(event.getY());
                endDrag();
                move(from, to);
            }
            case DragEvent.ACTION_DRAG_EXITED -> clearTarget();
            case DragEvent.ACTION_DRAG_ENDED -> endDrag();
        }
        return true;
    }

    private int positionAt(float y) {
        int position = list.pointToPosition(list.getWidth() / 2, (int) y);
        return position >= 0 ? position : y < 0 ? list.getFirstVisiblePosition() : list.getLastVisiblePosition();
    }

    private final Runnable edgeScroll = new Runnable() {
        @Override public void run() {
            int edge = Math.min(ui.dp(42), list.getHeight() / 4);
            int direction = pointerY < edge ? -1 : pointerY > list.getHeight() - edge ? 1 : 0;
            if (direction != 0 && list.canScrollVertically(direction)) {
                list.scrollListBy(direction * ui.dp(5));
                list.postOnAnimation(this);
            }
            int next = positionAt(pointerY);
            if (next != target) {
                mark(target, Color.TRANSPARENT);
                target = next;
                mark(target, SOFT);
            }
        }
    };

    private void mark(int index, int color) {
        View row = list.getChildAt(index - list.getFirstVisiblePosition());
        if (row != null) row.setBackgroundColor(color);
    }

    private void clearTarget() {
        list.removeCallbacks(edgeScroll);
        mark(target, Color.TRANSPARENT);
        target = -1;
    }

    private void endDrag() {
        clearTarget();
        source = -1;
    }
}
