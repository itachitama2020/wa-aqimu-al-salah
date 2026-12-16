package com.awqat.masjid;

import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** A null selection preserves different per-prayer choices until the user selects a common mode. */
final class AlertDisplayControls {
    private final Ui ui;
    private final NumberControl moves;
    private final TextView screen;
    private final TextView notification;
    private final TextView mixedStatus;
    private final Consumer<Boolean> save;
    private Boolean popup;
    private boolean allowed;

    AlertDisplayControls(MainActivity activity, LinearLayout group, String title, NumberControl moves,
                         Boolean popup, Consumer<Boolean> save) {
        this.ui = activity.ui;
        this.moves = moves;
        this.popup = popup;
        this.save = save;
        moves.field().setContentDescription(title + " · " + activity.getString(R.string.stop_moves));
        mixedStatus = popup == null
                ? ui.text(activity.getString(R.string.prayer_shared_mixed_behavior), 12, Ui.SUB, false) : null;
        if (mixedStatus != null) group.addView(mixedStatus);
        ui.gap(group, 5);
        LinearLayout choices = ui.row();
        ui.segments(choices);
        screen = ui.segment(activity.getString(R.string.alert_display_screen), Boolean.TRUE.equals(popup),
                () -> select(true));
        notification = ui.segment(activity.getString(R.string.alert_display_notice), Boolean.FALSE.equals(popup),
                () -> select(false));
        screen.setContentDescription(title + " · " + screen.getText());
        notification.setContentDescription(title + " · " + notification.getText());
        ui.weighted(choices, screen);
        ui.weighted(choices, notification);
        group.addView(choices);
    }

    void setAllowed(boolean enabled) {
        allowed = enabled;
        screen.setEnabled(enabled);
        notification.setEnabled(enabled);
        screen.setAlpha(enabled ? 1f : .4f);
        notification.setAlpha(enabled ? 1f : .4f);
        moves.setInputEnabled(enabled && !Boolean.FALSE.equals(popup));
    }

    private void select(boolean showScreen) {
        if (!allowed || Boolean.valueOf(showScreen).equals(popup)) return;
        popup = showScreen;
        ui.styleSegment(screen, showScreen, () -> select(true));
        ui.styleSegment(notification, !showScreen, () -> select(false));
        if (mixedStatus != null) mixedStatus.setText(R.string.alert_display_all_prayers);
        moves.setInputEnabled(showScreen);
        save.accept(showScreen);
    }
}
