package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class SoundLibraryActivityTest {
    private Context context;

    @Before public void setup() {
        context = org.robolectric.RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("voiceLibrary", "{\"content://audio-provider/voice\":\"My recording\"}").commit();
    }

    @Test public void libraryShowsNewRecordingsAndKeepsUserAddedAudio() {
        try (var controller = Robolectric.buildActivity(SoundLibraryActivity.class).setup()) {
            SoundLibraryActivity screen = controller.get();
            View content = screen.findViewById(android.R.id.content);
            assertNotNull(findText(content, controller.get().getString(R.string.sound_library_builtin_heading)));
            assertNotNull(findText(content, controller.get().getString(R.string.preset_sound_click)));
            assertNull(findText(content, screen.getString(R.string.preset_sound_takbir)));
            assertNull(findText(content, screen.getString(R.string.preset_sound_device)));
            assertNotNull(findText(content, controller.get().getString(R.string.iqama_sound_bundled)));
            assertNotNull(findText(content, screen.getString(R.string.sound_library_prayer_recordings)));
            assertNull(findText(content, "أذان Aishatu98"));
            assertNull(findText(content, "أذان Isaacayodele32"));
            int recordings = 0;
            for (var entry : CueSounds.BUILT_IN.entrySet()) {
                CueSounds.Sound sound = entry.getValue();
                if (sound.raw() == null) continue;
                recordings++;
                assertNotNull(findText(content, screen.getString(sound.label())));
                Uri uri = Uri.parse(CueSounds.playbackPath(screen, entry.getKey()));
                assertEquals("android.resource", uri.getScheme());
                assertEquals("/raw/" + sound.raw(), uri.getPath());
            }
            assertEquals(11, recordings);
            assertEquals("", CueSounds.playbackPath(screen, CueSounds.RETIRED_HIJAZI_ADHAN));
            assertNotNull(findText(content, screen.getString(R.string.sound_recording_hayya_hijazi)));
            assertNotNull(findText(content, controller.get().getString(R.string.sound_library_saved_heading)));
            assertNotNull(findText(content, "My recording"));
            assertNotNull(findText(content, controller.get().getString(R.string.sound_library_import)));
        }
    }

    @Test public void nearLimitShowsUsageRemainingAndWarningWithoutCountingBuiltIns() throws Exception {
        seedAudio(AudioQuota.WARNING);
        try (var controller = Robolectric.buildActivity(SoundLibraryActivity.class).setup()) {
            SoundLibraryActivity screen = controller.get();
            View content = screen.findViewById(android.R.id.content);
            flushAudio();
            assertNotNull(findText(content, screen.getString(R.string.audio_quota_usage,
                    AudioQuotaUi.size(screen, AudioQuota.WARNING), AudioQuotaUi.size(screen, AudioQuota.LIMIT))));
            assertNotNull(findText(content, screen.getString(R.string.audio_quota_remaining,
                    AudioQuotaUi.size(screen, AudioQuota.LIMIT - AudioQuota.WARNING))));
            assertEquals(View.VISIBLE, findText(content, screen.getString(R.string.audio_quota_warning)).getVisibility());
        }
    }

    @Test public void fullLibraryRejectsAnotherImportAndOffersManagement() throws Exception {
        seedAudio(AudioQuota.LIMIT);
        File incoming = file("extra.ogg", 4096);
        try (var controller = Robolectric.buildActivity(SoundLibraryActivity.class).setup()) {
            SoundLibraryActivity screen = controller.get();
            View content = screen.findViewById(android.R.id.content);
            assertTrue(findText(content, screen.getString(R.string.sound_library_import)).performClick());
            var picker = Shadows.shadowOf(screen).getNextStartedActivityForResult();
            assertNotNull(picker);
            screen.onActivityResult(picker.requestCode, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(incoming)));
            flushAudio();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            assertEquals(screen.getString(R.string.audio_quota_manage),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
            assertNotNull(dialog.getButton(AlertDialog.BUTTON_NEGATIVE));
            assertEquals(screen.getString(R.string.audio_quota_insufficient_detail,
                    AudioQuotaUi.size(screen, incoming.length()), AudioQuotaUi.size(screen, 0)),
                    Shadows.shadowOf(dialog).getMessage().toString());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertEquals(1, SoundLibraryStore.read(screen).size());
        }
    }

    @Test public void oversizedPickerResultIsRejectedEvenAcrossRotation() throws Exception {
        seedAudio(AudioQuota.WARNING);
        File incoming = file("new.ogg", 3L * 1024 * 1024);
        try (var controller = Robolectric.buildActivity(SoundLibraryActivity.class).setup()) {
            SoundLibraryActivity screen = controller.get();
            View content = screen.findViewById(android.R.id.content);
            findText(content, screen.getString(R.string.sound_library_import)).performClick();
            var picker = Shadows.shadowOf(screen).getNextStartedActivityForResult();
            assertNotNull(picker);
            screen.onActivityResult(picker.requestCode, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(incoming)));
            controller.recreate();
            flushAudio();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            assertEquals(controller.get().getString(R.string.audio_quota_insufficient_detail,
                    AudioQuotaUi.size(screen, incoming.length()), AudioQuotaUi.size(screen, AudioQuota.LIMIT - AudioQuota.WARNING)),
                    Shadows.shadowOf(dialog).getMessage().toString());
            assertEquals(1, SoundLibraryStore.read(context).size());
        }
    }

    @Test public void backWaitsForRemovalBeforeReturningAnUpdatedLibrary() throws Exception {
        seedAudio(4096);
        try (var controller = Robolectric.buildActivity(SoundLibraryActivity.class).setup()) {
            SoundLibraryActivity screen = controller.get();
            View content = screen.findViewById(android.R.id.content);
            flushAudio();
            findText(content, screen.getString(R.string.sound_library_remove)).performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            var releaseWorker = new CompletableFuture<Void>();
            AudioQuotaUi.worker().execute(releaseWorker::join);
            try {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                screen.onBackPressed();
                assertTrue(!screen.isFinishing());
                assertNotNull(findText(content, screen.getString(R.string.audio_quota_busy)));
            } finally {
                releaseWorker.complete(null);
            }
            flushAudio();
            assertTrue(screen.isFinishing());
            assertEquals(Activity.RESULT_OK, Shadows.shadowOf(screen).getResultCode());
            assertTrue(SoundLibraryStore.read(context).isEmpty());
        }
    }

    private void seedAudio(long size) throws Exception {
        Uri uri = Uri.fromFile(file("saved.ogg", size));
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("voiceLibrary", new org.json.JSONObject().put(uri.toString(), "Saved").toString()).commit();
    }

    private File file(String name, long size) throws Exception {
        File file = new File(context.getFilesDir(), name);
        try (RandomAccessFile output = new RandomAccessFile(file, "rw")) { output.setLength(size); }
        return file;
    }

    private static void flushAudio() throws Exception {
        CompletableFuture.runAsync(() -> {}, AudioQuotaUi.worker()).get(5, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static TextView findText(View view, String value) {
        if (view instanceof TextView text && value.contentEquals(text.getText())) return text;
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                TextView found = findText(group.getChildAt(index), value);
                if (found != null) return found;
            }
        }
        return null;
    }
}
