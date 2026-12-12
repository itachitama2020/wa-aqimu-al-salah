package com.awqat.masjid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Shared presentation for library use and rejected imports. All provider I/O goes on the worker. */
final class AudioQuotaUi {
    static final String MANAGE = "manageAudio";
    private static final Executor WORKER = Executors.newSingleThreadExecutor();
    private static final long KIB = 1024L;
    private static final long MIB = KIB * KIB;

    private final TextView usage;
    private final TextView remaining;
    private final TextView warning;
    private final ProgressBar bar;

    AudioQuotaUi(Activity activity, Ui ui, LinearLayout parent) {
        LinearLayout card = ui.card(parent);
        ui.pad(card, 12, 9, 9);
        usage = ui.text(activity.getString(R.string.audio_quota_pending), 15, Ui.INK, true);
        card.addView(usage);
        ui.gap(card, 5);
        bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax((int) AudioQuota.LIMIT);
        bar.setIndeterminate(true);
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.LINE));
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(bar, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(10)));
        ui.gap(card, 4);
        remaining = ui.text("", 13, Ui.SUB, false);
        remaining.setVisibility(View.GONE);
        card.addView(remaining);
        warning = ui.text("", 13, Ui.RED, true);
        warning.setVisibility(View.GONE);
        warning.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(warning);
    }

    static Executor worker() { return WORKER; }

    void show(AudioQuota.Usage value) {
        Context context = usage.getContext();
        usage.setText(context.getString(R.string.audio_quota_usage, size(context, value.used()),
                size(context, AudioQuota.LIMIT)));
        bar.setIndeterminate(false);
        bar.setProgressTintList(ColorStateList.valueOf(value.warn() ? Ui.RED : Ui.ACCENT));
        bar.setProgress((int) Math.min(value.used(), AudioQuota.LIMIT));
        remaining.setText(context.getString(R.string.audio_quota_remaining, size(context, value.remaining())));
        remaining.setVisibility(value.unavailable() ? View.GONE : View.VISIBLE);
        warning.setText(value.unavailable() ? R.string.audio_quota_unavailable : R.string.audio_quota_warning);
        warning.setVisibility(value.unavailable() || value.warn() ? View.VISIBLE : View.GONE);
    }

    static void showInsufficient(Activity activity, AudioQuota.Result result, Runnable manage) {
        if (activity.isDestroyed() || activity.isFinishing()) return;
        if (result.fileBytes() <= 0) {
            Toast.makeText(activity, R.string.sound_library_import_failed, Toast.LENGTH_LONG).show();
            return;
        }
        String file = size(activity, result.fileBytes());
        String available = size(activity, result.remaining());
        if (result.fileBytes() == AudioQuota.LIMIT + 1) {
            file = activity.getString(R.string.audio_quota_over_limit, size(activity, AudioQuota.LIMIT));
        } else if (file.equals(available)) {
            // A one-byte overage can round to the same displayed value.
            file = size(activity, result.fileBytes(), RoundingMode.UP);
            available = size(activity, result.remaining(), RoundingMode.DOWN);
        }
        String detail = result.unavailable() ? activity.getString(R.string.audio_quota_unavailable)
                : activity.getString(R.string.audio_quota_insufficient_detail, file, available);
        new AlertDialog.Builder(activity).setTitle(result.unavailable()
                        ? R.string.sound_library_title : R.string.audio_quota_insufficient)
                .setMessage(detail)
                .setPositiveButton(R.string.audio_quota_manage, (dialog, which) -> manage.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static String size(Context context, long bytes) {
        return size(context, bytes, RoundingMode.HALF_UP);
    }

    private static String size(Context context, long bytes, RoundingMode mode) {
        boolean small = bytes > 0 && bytes < MIB;
        BigDecimal value = BigDecimal.valueOf(bytes).divide(BigDecimal.valueOf(small ? KIB : MIB),
                small ? 3 : 2, mode);
        return context.getString(small ? R.string.audio_quota_kib : R.string.audio_quota_mib,
                DisplayFormat.digits(value.stripTrailingZeros().toPlainString()));
    }
}
