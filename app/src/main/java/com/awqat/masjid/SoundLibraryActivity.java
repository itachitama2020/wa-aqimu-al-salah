package com.awqat.masjid;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;

/** Standalone library for built-in, downloaded, and user-imported audio. */
public final class SoundLibraryActivity extends LocalizedActivity {
    private static final int PICK_AUDIO = 74;
    private static final long PREVIEW_LIMIT_MS = 5_000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Ui ui;
    private LinearLayout list;
    private LinearLayout sectionCard;
    private MediaPlayer previewPlayer;
    private String previewKey;
    private long previewRequest;
    private boolean changed;
    private ScrollView scroll;
    private TextView importButton;
    private AudioQuotaUi quota;
    private int usageRequest;
    private Pending pending;
    private boolean resumed;
    private boolean finishAfterSave;
    private OnBackInvokedCallback backCallback;

    private record Pending(VoiceDownloads.Source download, int success, int failure,
                           CompletableFuture<Outcome> work) {}

    private record Outcome(boolean saved, AudioQuota.Result rejected) {
        static Outcome completed(boolean saved) { return new Outcome(saved, null); }
        static Outcome rejected(AudioQuota.Result result) { return new Outcome(false, result); }
    }
    private final Runnable stopPreview = () -> stopPreview(true);

    @Override protected void onCreate(Bundle state) {
        AppSettings settings = new AppSettings(this);
        boolean dark = applyAppearance(settings);
        super.onCreate(state);
        Ui.applyColors(this, dark);
        ui = new Ui(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(Ui.BG);
        Ui.insetPage(getWindow(), root, dark);
        setContentView(root);

        LinearLayout page = ui.column();
        page.setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(12));
        root.addView(page, new LinearLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        LinearLayout header = ui.row();
        TextView back = ui.quietButton(getString(R.string.sound_library_back), this::finishWithResult);
        header.addView(back, new LinearLayout.LayoutParams(Ui.WRAP, ui.dp(Ui.TOUCH_TARGET_DP)));
        ui.weighted(header, ui.text(getString(R.string.sound_library_title), 23, Ui.INK, true));
        page.addView(header);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = ui.column();
        LinearLayout body = ui.column();
        scroll.addView(body);
        quota = new AudioQuotaUi(this, ui, body);
        body.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));

        importButton = ui.button(getString(R.string.sound_library_import), true, this::pickAudio);
        page.addView(importButton, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        changed = state != null && state.getBoolean("soundLibraryChanged");
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::finishWithResult;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
        finishAfterSave = state != null && state.getBoolean("finishAfterSave")
                && getLastNonConfigurationInstance() instanceof Pending;
        if (getLastNonConfigurationInstance() instanceof Pending operation) watch(operation);
        else renderLibrary();
        refreshQuota();
        if (state == null && getIntent().getBooleanExtra(AudioQuotaUi.MANAGE, false)) manageAudio();
    }

    private void manageAudio() {
        scroll.post(() -> scroll.smoothScrollTo(0, list.getTop() + sectionCard.getTop() - ui.dp(38)));
    }

    private void refreshQuota() {
        Context app = getApplicationContext();
        int request = ++usageRequest;
        var owner = new WeakReference<>(this);
        CompletableFuture.supplyAsync(() -> AudioQuota.usage(app, SoundLibraryStore.read(app)), AudioQuotaUi.worker())
                .thenAcceptAsync(value -> {
                    SoundLibraryActivity screen = owner.get();
                    if (screen != null && !screen.isDestroyed() && !screen.isFinishing()
                            && screen.usageRequest == request) screen.quota.show(value);
                }, main::post);
    }

    private void pickAudio() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*")
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(picker, PICK_AUDIO);
        } catch (android.content.ActivityNotFoundException unavailable) {
            Toast.makeText(this, R.string.sound_library_picker_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_AUDIO || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        Context app = getApplicationContext();
        watch(new Pending(null, R.string.sound_library_imported, R.string.sound_library_import_failed,
                CompletableFuture.supplyAsync(() -> {
                    AudioQuota.Result check = AudioQuota.check(app, SoundLibraryStore.read(app), uri);
                    if (!check.allowed()) return Outcome.rejected(check);
                    return Outcome.completed(SoundLibraryStore.importAudio(app, uri, SoundLibraryStore.displayName(app, uri)));
                }, AudioQuotaUi.worker())));
    }

    private void renderLibrary() {
        importButton.setEnabled(pending == null);
        importButton.setText(pending == null ? R.string.sound_library_import : R.string.audio_quota_busy);
        list.removeAllViews();
        Map<String, String> sounds = SoundLibraryStore.read(this);
        section(R.string.sound_library_builtin_heading);
        CueSounds.BUILT_IN.forEach((key, sound) -> addSound(key, getString(sound.label()), sound.uri(this, key),
                AppSettings.IQAMA_NO_SOUND.equals(key), false));

        section(R.string.sound_library_downloads_heading);
        for (VoiceDownloads.Source source : VoiceDownloads.Source.values()) addDownload(source, sounds);

        section(R.string.sound_library_saved_heading);
        if (sounds.isEmpty()) {
            TextView empty = ui.text(getString(R.string.sound_library_empty), 14, Ui.SUB, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(ui.dp(12), ui.dp(16), ui.dp(12), ui.dp(16));
            sectionCard.addView(empty);
        } else {
            for (var sound : sounds.entrySet()) {
                addSound(sound.getKey(), sound.getValue(), Uri.parse(sound.getKey()), false, true);
            }
        }
    }

    private void section(int title) {
        TextView heading = ui.text(getString(title), 17, Ui.ACCENT, true);
        ui.pad(heading, 3, 12, 4);
        list.addView(heading);
        sectionCard = ui.card(list);
    }

    private void addSound(String key, String name, Uri uri, boolean silent, boolean removable) {
        LinearLayout row = soundRow();
        TextView title = ui.text(name, 15, Ui.INK, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        ui.weighted(row, title);
        if (!silent && uri != null) {
            String label = key.equals(previewKey) ? getString(R.string.sound_library_stop)
                    : getString(R.string.sound_library_preview);
            TextView listen = ui.quietButton(label, () -> togglePreview(key, uri));
            listen.setContentDescription(label + " · " + name);
            row.addView(listen);
        }
        if (removable) {
            TextView remove = ui.quietButton(getString(R.string.sound_library_remove),
                    () -> confirmRemove(key, name));
            remove.setContentDescription(getString(R.string.sound_library_remove) + " · " + name);
            remove.setEnabled(pending == null);
            row.addView(remove);
        }
    }

    private LinearLayout soundRow() {
        if (sectionCard.getChildCount() != 0) ui.line(sectionCard);
        LinearLayout row = ui.row();
        ui.pad(row, 10, 0, 0);
        row.setMinimumHeight(ui.dp(Ui.TOUCH_TARGET_DP));
        sectionCard.addView(row);
        return row;
    }

    private void addDownload(VoiceDownloads.Source source, Map<String, String> sounds) {
        Uri uri = downloadableUri(source);
        boolean added = sounds.containsKey(uri.toString());
        boolean available = VoiceDownloads.available(this, source);
        LinearLayout row = soundRow();
        LinearLayout caption = ui.column();
        caption.addView(ui.text(L10n.tr(source.label), 14, Ui.INK, true));
        TextView attribution = ui.text(source.license + " · Wikimedia Commons", 11, Ui.SUB, false);
        ui.action(attribution, android.graphics.Color.TRANSPARENT, Ui.CONTROL_RADIUS_DP, () -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(source.sourcePage)));
            } catch (android.content.ActivityNotFoundException unavailable) {
                Toast.makeText(this, L10n.tr("تعذّر فتح رابط المصدر"), Toast.LENGTH_SHORT).show();
            }
        });
        caption.addView(attribution);
        ui.weighted(row, caption);
        String label = pending != null && pending.download() == source ? getString(R.string.sound_library_downloading)
                : added ? getString(R.string.sound_library_added)
                : available ? getString(R.string.sound_library_add_download)
                : getString(R.string.sound_library_download);
        TextView action = ui.quietButton(label, () -> fetchDownload(source));
        action.setEnabled(pending == null && !added);
        action.setContentDescription(label + " · " + L10n.tr(source.label));
        row.addView(action);
    }

    private Uri downloadableUri(VoiceDownloads.Source source) {
        return Uri.fromFile(new File(new File(getFilesDir(), "prayer_voices"), source.file));
    }

    private void fetchDownload(VoiceDownloads.Source source) {
        if (pending != null) return;
        Context app = getApplicationContext();
        var worker = AudioQuotaUi.worker();
        var result = CompletableFuture.supplyAsync(
                () -> AudioQuota.check(app, SoundLibraryStore.read(app), source.size), worker)
                .thenCompose(check -> {
                    if (!check.allowed()) return CompletableFuture.completedFuture(Outcome.rejected(check));
                    return VoiceDownloads.fetchAsync(app, source).thenApplyAsync(path -> {
                        // Library contents may have changed while the network transfer was running.
                        AudioQuota.Result fresh = AudioQuota.check(app, SoundLibraryStore.read(app), Uri.parse(path));
                        if (!fresh.allowed()) return Outcome.rejected(fresh);
                        return Outcome.completed(SoundLibraryStore.addDownloaded(app, path, source.label));
                    }, worker);
                });
        watch(new Pending(source, R.string.sound_library_downloaded, R.string.sound_library_download_failed, result));
    }

    private void watch(Pending operation) {
        pending = operation;
        renderLibrary();
        var owner = new WeakReference<>(this);
        operation.work().whenCompleteAsync((result, error) -> {
            SoundLibraryActivity screen = owner.get();
            if (screen != null && screen.pending == operation) screen.deliverIfReady();
        }, main::post);
    }

    private void deliverIfReady() {
        Pending operation = pending;
        if (operation == null || !operation.work().isDone() || !resumed || isDestroyed() || isFinishing()) return;
        pending = null;
        boolean leaveOnSuccess = finishAfterSave;
        finishAfterSave = false;
        Outcome result = operation.work().isCompletedExceptionally() ? null : operation.work().getNow(null);
        if (result != null && result.rejected() != null) {
            AudioQuotaUi.showInsufficient(this, result.rejected(), this::manageAudio);
        } else if (result == null || !result.saved()) {
            Toast.makeText(this, operation.failure(), Toast.LENGTH_LONG).show();
        } else {
            changed = true;
            if (operation.success() != 0) Toast.makeText(this, operation.success(), Toast.LENGTH_SHORT).show();
            if (leaveOnSuccess) {
                finishWithResult();
                return;
            }
        }
        renderLibrary();
        refreshQuota();
    }

    private void togglePreview(String key, Uri uri) {
        if (key.equals(previewKey)) {
            stopPreview(true);
            return;
        }
        stopPreview(false);
        long request = ++previewRequest;
        MediaPlayer player = new MediaPlayer();
        previewPlayer = player;
        previewKey = key;
        try {
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            player.setDataSource(this, uri);
            player.setOnPreparedListener(ready -> {
                if (request != previewRequest || previewPlayer != ready) {
                    return;
                }
                try {
                    ready.start();
                    main.removeCallbacks(stopPreview);
                    main.postDelayed(stopPreview, PREVIEW_LIMIT_MS);
                    renderLibrary();
                } catch (IllegalStateException unavailable) {
                    stopPreview(true);
                    Toast.makeText(this, R.string.sound_library_preview_failed, Toast.LENGTH_SHORT).show();
                }
            });
            player.setOnCompletionListener(done -> {
                if (request == previewRequest && previewPlayer == done) stopPreview(true);
            });
            player.setOnErrorListener((failed, what, extra) -> {
                if (request == previewRequest && previewPlayer == failed) {
                    stopPreview(true);
                    Toast.makeText(this, R.string.sound_library_preview_failed, Toast.LENGTH_SHORT).show();
                }
                return true;
            });
            player.prepareAsync();
            renderLibrary();
        } catch (IOException | IllegalArgumentException | IllegalStateException unavailable) {
            stopPreview(true);
            Toast.makeText(this, R.string.sound_library_preview_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void stopPreview(boolean redraw) {
        ++previewRequest;
        main.removeCallbacks(stopPreview);
        MediaPlayer previous = previewPlayer;
        previewPlayer = null;
        previewKey = null;
        if (previous != null) {
            try {
                if (previous.isPlaying()) previous.stop();
            } catch (IllegalStateException ignored) {
                // The player may still be preparing or already complete.
            }
            previous.release();
        }
        if (redraw && list != null && !isFinishing()) renderLibrary();
    }

    private void confirmRemove(String path, String name) {
        new AlertDialog.Builder(this).setTitle(R.string.sound_library_remove_title)
                .setMessage(getString(R.string.sound_library_remove_message, name))
                .setPositiveButton(R.string.sound_library_remove, (dialog, which) -> remove(path))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void remove(String path) {
        stopPreview(false);
        Context app = getApplicationContext();
        watch(new Pending(null, 0, R.string.sound_library_remove_failed, CompletableFuture.supplyAsync(
                () -> Outcome.completed(SoundLibraryStore.remove(app, path)),
                AudioQuotaUi.worker())));
    }

    private void finishWithResult() {
        stopPreview(false);
        if (pending != null) {
            // The caller reloads the library only after the worker commits its changes.
            finishAfterSave = true;
            Toast.makeText(this, R.string.audio_quota_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        if (changed) setResult(RESULT_OK, new Intent().putExtra("soundLibraryChanged", true));
        finish();
    }

    @Override public Object onRetainNonConfigurationInstance() { return pending; }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("soundLibraryChanged", changed);
        state.putBoolean("finishAfterSave", finishAfterSave);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        deliverIfReady();
    }

    @Override protected void onPause() {
        resumed = false;
        stopPreview(false);
        super.onPause();
    }

    @Override public void onBackPressed() {
        finishWithResult();
    }
}
