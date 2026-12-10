package com.awqat.masjid;

import android.app.AlertDialog;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletionException;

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
    private VoiceDownloads.Source downloading;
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

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = ui.column();
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));

        TextView importButton = ui.button(getString(R.string.sound_library_import), true, this::pickAudio);
        page.addView(importButton, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        renderLibrary();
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
        String name = SoundLibraryStore.displayName(this, uri);
        if (!SoundLibraryStore.importAudio(this, uri, name)) {
            Toast.makeText(this, R.string.sound_library_import_failed, Toast.LENGTH_LONG).show();
            return;
        }
        changed = true;
        Toast.makeText(this, R.string.sound_library_imported, Toast.LENGTH_SHORT).show();
        renderLibrary();
    }

    private void renderLibrary() {
        list.removeAllViews();
        Map<String, String> sounds = SoundLibraryStore.read(this);
        section(R.string.sound_library_builtin_heading);
        for (AppSettings.ReminderSound sound : AppSettings.ReminderSound.values()) {
            if (sound == AppSettings.ReminderSound.CUSTOM) continue;
            Uri uri = ReminderAudio.uri(this, sound, "");
            addSound("builtin:" + sound.name(), getString(builtinLabel(sound)), uri,
                    sound == AppSettings.ReminderSound.SILENT, false);
        }
        addSound("builtin:IQAMA", getString(R.string.iqama_sound_bundled), resourceUri("iqama"), false, false);
        addSound("builtin:PHONE_NOTIFICATION", getString(R.string.preset_sound_device),
                Settings.System.DEFAULT_NOTIFICATION_URI, false, false);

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

    private int builtinLabel(AppSettings.ReminderSound sound) {
        return switch (sound) {
            case DEFAULT -> R.string.preset_sound_click;
            case SINGLE_CLICK_ALT -> R.string.preset_sound_click_alt;
            case DOUBLE_CLICK -> R.string.preset_sound_double_click;
            case DOUBLE_CLICK_ALT -> R.string.preset_sound_double_click_alt;
            case BIRD_SHARP -> R.string.preset_sound_bird_sharp;
            case BIRD_SOFT -> R.string.preset_sound_bird_soft;
            case CANARY -> R.string.preset_sound_canary;
            case BIRDS_WATER -> R.string.preset_sound_birds_water;
            case SILENT -> R.string.preset_sound_silent;
            case ADHAN -> R.string.preset_sound_adhan;
            case TAKBIR -> R.string.preset_sound_takbir;
            case CUSTOM -> R.string.preset_sound_device;
        };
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
        String label = downloading == source ? getString(R.string.sound_library_downloading)
                : added ? getString(R.string.sound_library_added)
                : available ? getString(R.string.sound_library_add_download)
                : getString(R.string.sound_library_download);
        TextView action = ui.quietButton(label, () -> fetchDownload(source));
        action.setEnabled(downloading == null && !added);
        action.setContentDescription(label + " · " + L10n.tr(source.label));
        row.addView(action);
    }

    private Uri downloadableUri(VoiceDownloads.Source source) {
        return Uri.fromFile(new File(new File(getFilesDir(), "prayer_voices"), source.file));
    }

    private Uri resourceUri(String name) {
        return Uri.parse("android.resource://" + getPackageName() + "/raw/" + name);
    }

    private void fetchDownload(VoiceDownloads.Source source) {
        if (downloading != null) return;
        downloading = source;
        renderLibrary();
        VoiceDownloads.fetchAsync(this, source).whenComplete((uri, failure) -> main.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            downloading = null;
            Throwable error = failure instanceof CompletionException && failure.getCause() != null
                    ? failure.getCause() : failure;
            if (error != null || !SoundLibraryStore.addDownloaded(this, uri, source.label)) {
                Toast.makeText(this, R.string.sound_library_download_failed, Toast.LENGTH_LONG).show();
                renderLibrary();
                return;
            }
            changed = true;
            Toast.makeText(this, R.string.sound_library_downloaded, Toast.LENGTH_SHORT).show();
            renderLibrary();
        }));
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
        if (!SoundLibraryStore.remove(this, path)) {
            Toast.makeText(this, R.string.sound_library_remove_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        changed = true;
        renderLibrary();
    }

    private void finishWithResult() {
        stopPreview(false);
        if (changed) setResult(RESULT_OK, new Intent().putExtra("soundLibraryChanged", true));
        finish();
    }

    @Override protected void onPause() {
        stopPreview(false);
        super.onPause();
    }

    @Override public void onBackPressed() {
        finishWithResult();
    }
}
