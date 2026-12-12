package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.nio.file.Files;

import org.json.JSONObject;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class SoundLibraryStoreTest {
    private Context context;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void removingLibraryEntryClearsOnlyItsAssignmentsAndKeepsOtherSettings() {
        String uri = "content://audio-provider/document/recording";
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        preferences.edit().putString("voiceLibrary", "{\"" + uri + "\":\"Recording\",\"keep\":\"Keep\"}")
                .putString("adhanUri", uri).putBoolean("customPrayerSettings", true)
                .putString("profile_FAJR_recording", uri).putString("profile_FAJR_iqamaSound", uri)
                .putString("profile_FAJR_earlySound", uri)
                .putString("profile_DHUHR_recording", "keep")
                .putString("city", "Basra").commit();

        assertTrue(SoundLibraryStore.remove(context, uri));

        assertEquals("{\"keep\":\"Keep\"}", preferences.getString("voiceLibrary", ""));
        assertEquals("", preferences.getString("adhanUri", null));
        assertFalse(preferences.contains("profile_FAJR_recording"));
        assertFalse(preferences.contains("profile_FAJR_iqamaSound"));
        assertFalse(preferences.contains("profile_FAJR_earlySound"));
        assertEquals("keep", preferences.getString("profile_DHUHR_recording", null));
        assertEquals("Basra", preferences.getString("city", null));
    }

    @Test public void removingUnknownLibraryEntryDoesNotWriteSettings() {
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        preferences.edit().putString("voiceLibrary", "{}").putString("city", "Mosul").commit();
        assertFalse(SoundLibraryStore.remove(context, "content://audio-provider/missing"));
        assertEquals("Mosul", preferences.getString("city", null));
        assertEquals("{}", preferences.getString("voiceLibrary", null));
    }

    @Test public void downloadedAudioJoinsLibraryWithoutChangingPrayerSelections() throws Exception {
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        preferences.edit().putString("adhanUri", "existing-adhan")
                .putString("profile_FAJR_iqamaSound", "existing-iqama")
                .putString("profile_FAJR_earlySound", "existing-early").commit();

        File recording = new File(context.getFilesDir(), "voice.ogg");
        Files.write(recording.toPath(), new byte[]{79, 103, 103, 83});
        String path = Uri.fromFile(recording).toString();
        assertTrue(SoundLibraryStore.addDownloaded(context, path, "Downloaded voice"));

        JSONObject library = new JSONObject(preferences.getString("voiceLibrary", "{}"));
        assertEquals("Downloaded voice", library.getString(path));
        assertTrue(library.has("existing-adhan"));
        assertEquals("existing-adhan", preferences.getString("adhanUri", null));
        assertEquals("existing-iqama", preferences.getString("profile_FAJR_iqamaSound", null));
        assertEquals("existing-early", preferences.getString("profile_FAJR_earlySound", null));
    }
}
