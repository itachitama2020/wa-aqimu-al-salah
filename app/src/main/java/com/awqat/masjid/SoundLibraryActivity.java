package com.awqat.masjid;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;

/** Standalone library for importing, previewing, and removing user audio files. */
public final class SoundLibraryActivity extends LocalizedActivity {
    private static final int PICK_AUDIO = 74;
    private Ui ui;
    private LinearLayout list;
    private boolean changed;

    @Override protected void onCreate(Bundle state) {
        AppSettings settings = new AppSettings(this);
        boolean dark = applyAppearance(settings);
        super.onCreate(state);
        if (state != null) changed = state.getBoolean("libraryChanged");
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
        back.setContentDescription(getString(R.string.sound_library_back));
        header.addView(back, new LinearLayout.LayoutParams(Ui.WRAP, ui.dp(Ui.TOUCH_TARGET_DP)));
        ui.weighted(header, ui.text(getString(R.string.sound_library_title), 23, Ui.INK, true));
        page.addView(header);

        TextView summary = ui.text(getString(R.string.sound_library_summary), 14, Ui.SUB, false);
        ui.pad(summary, 4, 4, 10);
        page.addView(summary);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = ui.column();
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));

        TextView importButton = ui.button(getString(R.string.sound_library_import), true, this::pickAudio);
        page.addView(importButton, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        renderLibrary();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("libraryChanged", changed);
        super.onSaveInstanceState(state);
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
        if (request != PICK_AUDIO || result != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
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
        if (sounds.isEmpty()) {
            TextView empty = ui.text(getString(R.string.sound_library_empty), 15, Ui.SUB, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(ui.dp(12), ui.dp(24), ui.dp(12), ui.dp(24));
            list.addView(empty);
            return;
        }
        for (var sound : sounds.entrySet()) addSound(sound.getKey(), sound.getValue());
    }

    private void addSound(String path, String name) {
        LinearLayout card = ui.card(list);
        LinearLayout.LayoutParams spacing = (LinearLayout.LayoutParams) card.getLayoutParams();
        spacing.bottomMargin = ui.dp(9);
        card.setLayoutParams(spacing);
        ui.pad(card, 13, 9, 9);

        TextView title = ui.text(name, 16, Ui.INK, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(title);
        card.addView(ui.text(getString(R.string.sound_library_phone_file), 12, Ui.SUB, false));

        LinearLayout actions = ui.row();
        TextView preview = ui.quietButton(getString(R.string.sound_library_preview), () -> preview(path));
        ui.weighted(actions, preview);
        TextView remove = ui.quietButton(getString(R.string.sound_library_remove), () -> confirmRemove(path, name));
        ui.weighted(actions, remove);
        card.addView(actions);
    }

    private void preview(String path) {
        if (!AlertScheduler.previewTone(this, path, AppSettings.Tone.ADHAN, 100, 0)) {
            Toast.makeText(this, R.string.sound_library_preview_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmRemove(String path, String name) {
        new AlertDialog.Builder(this).setTitle(R.string.sound_library_remove_title)
                .setMessage(getString(R.string.sound_library_remove_message, name))
                .setPositiveButton(R.string.sound_library_remove, (dialog, which) -> remove(path))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void remove(String path) {
        if (!SoundLibraryStore.remove(this, path)) {
            Toast.makeText(this, R.string.sound_library_remove_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        changed = true;
        renderLibrary();
    }

    private void finishWithResult() {
        if (changed) setResult(RESULT_OK, new Intent().putExtra("soundLibraryChanged", true));
        finish();
    }

    @Override public void onBackPressed() {
        finishWithResult();
    }
}
