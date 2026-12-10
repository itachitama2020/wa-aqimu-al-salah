package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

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
                .putString("profile_DHUHR_recording", "keep")
                .putString("city", "Basra").commit();

        assertTrue(SoundLibraryStore.remove(context, uri));

        assertEquals("{\"keep\":\"Keep\"}", preferences.getString("voiceLibrary", ""));
        assertEquals("", preferences.getString("adhanUri", null));
        assertFalse(preferences.contains("profile_FAJR_recording"));
        assertFalse(preferences.contains("profile_FAJR_iqamaSound"));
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
}
