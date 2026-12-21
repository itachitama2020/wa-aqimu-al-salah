package com.awqat.masjid;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Locale;

final class UpdateProgressView extends LinearLayout {
    private long total;
    private final TextView status, percent, amount;
    private final ProgressBar bar;

    UpdateProgressView(Context context, long total) {
        super(context);
        this.total = total;
        Ui ui = new Ui(context);
        setOrientation(VERTICAL);
        setLayoutDirection(L10n.layout());
        ui.pad(this, 22, 12, 8);
        status = label(ui, 15, Ui.INK);
        percent = label(ui, 22, Ui.ACCENT);
        bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.LINE));
        bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.setMax(1000);
        addView(bar, new LayoutParams(Ui.MATCH, ui.dp(12)));
        ui.gap(this, 5);
        amount = label(ui, 14, Ui.SUB);
    }

    private TextView label(Ui ui, int size, int color) {
        TextView text = ui.text("", size, color, true);
        text.setGravity(Gravity.CENTER);
        addView(text, new LayoutParams(Ui.MATCH, Ui.WRAP));
        return text;
    }

    void update(long bytes, long total, boolean incremental) {
        this.total = total;
        update(bytes);
        if (incremental && bytes < total) status.setText(R.string.update_delta);
    }

    void update(long bytes) {
        status.setText(bytes == total ? R.string.update_verifying : R.string.update_install_downloading);
        bar.setProgress((int) (bytes * 1000 / total));
        percent.setText(DisplayFormat.digits("\u2066" + (bytes * 100 / total) + "%\u2069"));
        amount.setText(getContext().getString(R.string.update_amount, mb(bytes), mb(total)));
    }

    private static String mb(long bytes) {
        return DisplayFormat.digits(String.format(Locale.ROOT, "\u2066%.2f\u2069", bytes / 1_000_000d));
    }
}
