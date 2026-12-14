package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.awqat.masjid.PrayerEngine.Prayer;

import java.util.function.Consumer;

final class DhikrDirectory {
    private final Activity activity;
    private final Ui ui;
    private final Consumer<Prayer> openPrayer;
    private final Consumer<DhikrTopic> openTopic;

    DhikrDirectory(Activity activity, Ui ui, Consumer<Prayer> openPrayer, Consumer<DhikrTopic> openTopic) {
        this.activity = activity;
        this.ui = ui;
        this.openPrayer = openPrayer;
        this.openTopic = openTopic;
    }

    void addMenu(Runnable create, Runnable add) {
        String[] options = {activity.getString(R.string.dhikr_list_new), activity.getString(R.string.dhikr_add)};
        ui.showDialog(new AlertDialog.Builder(activity).setTitle(R.string.dhikr_add_menu)
                .setItems(options, (dialog, which) -> (which == 0 ? create : add).run())
                .setNegativeButton(android.R.string.cancel, null).create());
    }

    private void post(LinearLayout page, DhikrSectionDrag drag) {
        LinearLayout card = ui.column();
        card.setBackground(ui.cardSurface());
        ui.pad(card, 5, 3, 4);
        LinearLayout header = ui.row();
        View hands = ui.icon("prayer-hands", ACCENT, 26);
        header.addView(hands, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(TOUCH_TARGET_DP)));
        TextView heading = ui.text(activity.getString(R.string.post_prayers), 17, ACCENT, true);
        ui.weighted(header, heading);
        header.setContentDescription(heading.getText());
        ui.action(header, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> openPrayer.accept(new DhikrResume(activity).current()));
        TextView grip = grip(header);
        card.addView(header);
        ui.line(card);
        prayerTabs(card, null);
        page.addView(card);
        drag.bind(page, header, grip, heading.getText().toString());
    }

    void prayerTabs(LinearLayout page, Prayer selected) {
        var config = activity.getResources().getConfiguration();
        int width = (int) (config.screenWidthDp / Math.max(1f, config.fontScale));
        int columns = width >= (L10n.english() ? 395 : 340) ? 5 : 3;
        LinearLayout row = null;
        for (int i = 0; i < PrayerDhikr.PRAYERS.size(); i++) {
            if (i % columns == 0) {
                row = ui.row();
                page.addView(row);
            }
            Prayer prayer = PrayerDhikr.PRAYERS.get(i);
            String name = L10n.tr(prayer.label);
            TextView tab = ui.segment(name, prayer == selected, () -> openPrayer.accept(prayer));
            tab.setTextSize(Ui.readableSize(12));
            tab.setContentDescription(activity.getString(R.string.post_title, name));
            if (prayer != selected) tab.setTextColor(INK);
            ui.weighted(row, tab);
        }
    }

    void sections(LinearLayout parent, ListView list, DhikrLibrary library, Consumer<String> openList, Runnable tasbih) {
        parent.removeAllViews();
        var ids = DhikrSectionOrder.current(library);
        DhikrSectionDrag drag = new DhikrSectionDrag(library, ui, list, parent, ids);
        for (String id : ids) {
            LinearLayout page = ui.column();
            parent.addView(page, new LinearLayout.LayoutParams(MATCH, WRAP));
            ui.gap(page, 6);
            switch (id) {
                case DhikrSectionOrder.POST -> post(page, drag);
                case DhikrSectionOrder.DAILY -> section(page, drag, R.string.dhikr_daily, "sunrise", DhikrTopic.MORNING, DhikrTopic.WAKE);
                case DhikrSectionOrder.PRAYERS -> section(page, drag, R.string.topic_prayers, "prayer-hands", DhikrTopic.ADHAN, DhikrTopic.ISTIKHARA);
                case DhikrSectionOrder.GENERAL -> section(page, drag, R.string.topic_general, "home", DhikrTopic.HOUSE, DhikrTopic.SUPPLICATION);
                case DhikrSectionOrder.EVENTS -> section(page, drag, R.string.topic_events, "moon", DhikrTopic.DISTRESS, DhikrTopic.MANNERS);
                case DhikrSectionOrder.COUNTER -> shortcut(page, drag, activity.getString(R.string.dhikr_tasbih), tasbih);
                default -> {
                    var item = library.readingList(id);
                    String label = item.pinned() ? activity.getString(R.string.dhikr_list_pinned_name, item.name()) : item.name();
                    shortcut(page, drag, label, () -> openList.accept(id));
                }
            }
        }
    }

    private TextView grip(LinearLayout heading) {
        TextView handle = ui.text("≡", 19, SUB, true);
        handle.setGravity(Gravity.CENTER);
        heading.addView(handle, new LinearLayout.LayoutParams(ui.dp(TOUCH_TARGET_DP), ui.dp(TOUCH_TARGET_DP)));
        return handle;
    }

    private void shortcut(LinearLayout page, DhikrSectionDrag drag, String label, Runnable open) {
        LinearLayout row = ui.row();
        row.setBackground(ui.cardSurface());
        ui.weighted(row, ui.quietButton(label, open));
        TextView handle = grip(row);
        page.addView(row);
        drag.bind(page, row, handle, label);
    }

    private void section(LinearLayout page, DhikrSectionDrag drag, int title, String symbol, DhikrTopic first, DhikrTopic last) {
        LinearLayout heading = ui.row();
        heading.addView(ui.icon(symbol, ACCENT, 19), new LinearLayout.LayoutParams(ui.dp(31), ui.dp(43)));
        TextView label = ui.text(activity.getString(title), 15, ACCENT, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        ui.weighted(heading, label);
        TextView handle = grip(heading);
        page.addView(heading);
        LinearLayout group = ui.column();
        group.setBackground(ui.cardSurface());
        ui.pad(group, 5, 4, 4);
        page.addView(group);
        LinearLayout row = null;
        int count = 0;
        int columns = activity.getResources().getConfiguration().fontScale > 1.45f ? 1 : 2;
        for (DhikrTopic item : java.util.EnumSet.range(first, last)) {
            if (count++ % columns == 0) {
                if (row != null) ui.line(group);
                row = ui.row();
                group.addView(row);
            } else {
                View divider = new View(activity);
                divider.setBackgroundColor(LINE);
                row.addView(divider, new LinearLayout.LayoutParams(ui.dp(1), ui.dp(22)));
            }
            TextView button = ui.segment(activity.getString(item.label), false, () -> openTopic.accept(item));
            button.setTextColor(INK);
            button.setTextSize(Ui.readableSize(13));
            ui.weighted(row, button);
        }
        drag.bind(page, heading, handle, label.getText().toString());
    }
}
