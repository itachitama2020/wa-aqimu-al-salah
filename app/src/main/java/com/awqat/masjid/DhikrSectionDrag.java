package com.awqat.masjid;

import android.content.ClipData;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.util.List;

/** One local drag target across the scrollable directory. Only a completed drop saves the order. */
final class DhikrSectionDrag {
    private final DhikrLibrary library;
    private final ListView list;
    private final LinearLayout sections;
    private final List<String> ids;
    private final Ui ui;
    private final ColorDrawable marker = new ColorDrawable(Ui.ACCENT);
    private final int[] location = new int[2];
    private int from = -1;
    private float pointerY;

    DhikrSectionDrag(DhikrLibrary library, Ui ui, ListView list, LinearLayout sections, List<String> ids) {
        this.library = library;
        this.ui = ui;
        this.list = list;
        this.sections = sections;
        this.ids = ids;
        list.setOnDragListener(library.orderLocked() ? null : (view, event) -> handle(event));
    }

    void bind(LinearLayout group, View heading, View handle, String title) {
        if (library.orderLocked()) {
            handle.setVisibility(View.GONE);
            bindLongPress(group, null);
            return;
        }
        handle.setContentDescription(list.getContext().getString(R.string.dhikr_drag_section, title));
        handle.setFocusable(true);
        handle.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                int index = sections.indexOfChild(group);
                if (index > 0) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.dhikr_move_up,
                        host.getContext().getString(R.string.dhikr_reorder_up, title)));
                if (index < ids.size() - 1) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        R.id.dhikr_move_down, host.getContext().getString(R.string.dhikr_reorder_down, title)));
            }

            @Override public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
                int index = sections.indexOfChild(group);
                if (action == R.id.dhikr_move_up) return move(index, index - 1);
                if (action == R.id.dhikr_move_down) return move(index, index + 1);
                return super.performAccessibilityAction(host, action, arguments);
            }
        });
        bindLongPress(group, v -> {
            if (library.orderLocked()) return false;
            from = sections.indexOfChild(group);
            if (from < 0) return false;
            if (v.startDragAndDrop(ClipData.newPlainText("section", ""),
                    new View.DragShadowBuilder(heading), this, 0)) {
                group.setAlpha(.45f);
            } else end();
            return true;
        });
    }

    private void bindLongPress(View view, View.OnLongClickListener start) {
        if (view.isClickable() || view.isFocusable() || view.getParent() == sections) {
            view.setOnLongClickListener(start);
            if (start == null) view.setLongClickable(false);
        }
        if (view instanceof ViewGroup parent) {
            for (int i = 0; i < parent.getChildCount(); i++) bindLongPress(parent.getChildAt(i), start);
        }
    }

    private boolean handle(DragEvent event) {
        if (event.getLocalState() != this || from < 0) return false;
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_LOCATION -> {
                pointerY = event.getY();
                clearMarker();
                track.run();
            }
            case DragEvent.ACTION_DROP -> {
                int source = from, target = target(event.getY());
                end();
                move(source, target);
            }
            case DragEvent.ACTION_DRAG_EXITED -> clearMarker();
            case DragEvent.ACTION_DRAG_ENDED -> end();
        }
        return true;
    }

    private int target(float y) {
        list.getLocationInWindow(location);
        int top = location[1];
        sections.getLocationInWindow(location);
        float inside = y + top - location[1];
        int i = 0;
        while (i < sections.getChildCount() - 1 && inside >= sections.getChildAt(i).getBottom()) i++;
        return i;
    }

    private final Runnable track = new Runnable() {
        @Override public void run() {
            if (from < 0 || !sections.isAttachedToWindow() || sections.getChildCount() != ids.size()) {
                end();
                return;
            }
            int edge = Math.min(list.getHeight() / 4, ui.dp(48));
            int direction = pointerY < edge ? -1 : pointerY > list.getHeight() - edge ? 1 : 0;
            if (direction != 0 && list.canScrollVertically(direction)) {
                list.scrollListBy(direction * ui.dp(5));
                list.postOnAnimation(this);
            }
            int to = target(pointerY);
            sections.getOverlay().remove(marker);
            if (to == from) return;
            View item = sections.getChildAt(to);
            int y = to < from ? item.getTop() : item.getBottom() - ui.dp(3);
            marker.setBounds(0, y, sections.getWidth(), y + ui.dp(3));
            sections.getOverlay().add(marker);
        }
    };

    private void clearMarker() {
        list.removeCallbacks(track);
        sections.getOverlay().remove(marker);
    }

    private void end() {
        clearMarker();
        if (from >= 0 && from < sections.getChildCount()) sections.getChildAt(from).setAlpha(1f);
        from = -1;
    }

    private boolean move(int source, int target) {
        if (source < 0 || source >= ids.size() || !DhikrSectionOrder.move(library, ids.get(source), target))
            return false;
        ids.add(target, ids.remove(source));
        View moved = sections.getChildAt(source);
        sections.removeViewAt(source);
        sections.addView(moved, target);
        return true;
    }
}
