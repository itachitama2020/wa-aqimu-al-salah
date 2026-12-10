package com.awqat.masjid;

import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class SoundLibraryActivityTest {
    private Context context;

    @Before public void setup() {
        context = org.robolectric.RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("voiceLibrary", "{\"content://audio-provider/voice\":\"My recording\"}").commit();
    }

    @Test public void libraryShowsBuiltInDownloadedAndUserAddedAudioInOneScreen() {
        try (var controller = Robolectric.buildActivity(SoundLibraryActivity.class).setup()) {
            View content = controller.get().findViewById(android.R.id.content);
            assertNotNull(findText(content, controller.get().getString(R.string.sound_library_builtin_heading)));
            assertNotNull(findText(content, controller.get().getString(R.string.preset_sound_click)));
            assertNotNull(findText(content, controller.get().getString(R.string.iqama_sound_bundled)));
            assertNotNull(findText(content, controller.get().getString(R.string.sound_library_downloads_heading)));
            assertNotNull(findText(content, controller.get().getString(R.string.sound_library_saved_heading)));
            assertNotNull(findText(content, "My recording"));
            assertNotNull(findText(content, controller.get().getString(R.string.sound_library_import)));
        }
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
