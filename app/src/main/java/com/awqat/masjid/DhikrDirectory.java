package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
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

    void shortcuts(LinearLayout page, Runnable favorites, Runnable all) {
        LinearLayout row = ui.row();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        tile(row, R.string.dhikr_favorites, "star-filled", favorites);
        tile(row, R.string.dhikr_all, "list", all);
        page.addView(row);
        ui.gap(page, 9);
        LinearLayout card = ui.column();
        card.setBackground(ui.cardSurface());
        ui.pad(card, 5, 3, 4);
        LinearLayout header = ui.row();
        View hands = ui.icon("prayer-hands", ACCENT, 26);
        header.addView(hands, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(TOUCH_TARGET_DP)));
        TextView heading = ui.text(activity.getString(R.string.post_prayers), 17, ACCENT, true);
        ui.weighted(header, heading);
        header.setContentDescription(heading.getText() + " · "
                + activity.getString(R.string.post_title, L10n.tr(Prayer.FAJR.label)));
        ui.action(header, Color.TRANSPARENT, CONTROL_RADIUS_DP, () -> openPrayer.accept(Prayer.FAJR));
        card.addView(header);
        ui.line(card);
        prayerTabs(card, null);
        page.addView(card);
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

    void topics(LinearLayout page, Runnable tasbih) {
        section(page, R.string.dhikr_daily, "sunrise", DhikrTopic.MORNING, DhikrTopic.WAKE);
        section(page, R.string.topic_prayers, "prayer-hands", DhikrTopic.ADHAN, DhikrTopic.ISTIKHARA);
        section(page, R.string.topic_general, "home", DhikrTopic.HOUSE, DhikrTopic.SUPPLICATION);
        section(page, R.string.topic_events, "moon", DhikrTopic.DISTRESS, DhikrTopic.MANNERS);
        ui.gap(page, 10);
        page.addView(ui.quietButton(activity.getString(R.string.dhikr_tasbih), tasbih),
                new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void section(LinearLayout page, int title, String symbol, DhikrTopic first, DhikrTopic last) {
        LinearLayout heading = ui.row();
        heading.addView(ui.icon(symbol, ACCENT, 19), new LinearLayout.LayoutParams(ui.dp(31), ui.dp(43)));
        TextView label = ui.text(activity.getString(title), 15, ACCENT, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        ui.weighted(heading, label);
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
    }

    private void tile(LinearLayout row, int label, String icon, Runnable run) {
        LinearLayout tile = ui.row();
        tile.setLayoutDirection(L10n.layout());
        tile.setGravity(Gravity.CENTER);
        tile.addView(ui.icon(icon, ACCENT, 18), new LinearLayout.LayoutParams(ui.dp(28), ui.dp(48)));
        TextView text = ui.text(activity.getString(label), 13, INK, true);
        tile.addView(text);
        tile.setContentDescription(text.getText());
        ui.action(tile, PAPER, CONTROL_RADIUS_DP, run);
        tile.setMinimumHeight(ui.dp(TOUCH_TARGET_DP));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, WRAP, 1f);
        if (row.getChildCount() != 0) row.addView(new View(activity), new LinearLayout.LayoutParams(ui.dp(8), 1));
        row.addView(tile, size);
    }
}
