package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class SettingsBackupAgentTest {
    @Test public void everyPortableSettingWrittenByTheAppIsIncluded() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        AppSettings settings = new AppSettings(context);
        settings.prayerAlertsEnabled = false;
        settings.save();
        var missing = new java.util.TreeSet<>(prefs.getAll().keySet());
        missing.removeAll(BackupData.captureSettingsOnly(context).values.get(AppSettings.STORE).keySet());
        missing.remove("voiceLibrary");
        assertEquals(java.util.Collections.emptySet(), missing);
    }

    @Test public void portableSettingsKeepBuiltInsAndDestinationLibraryOnly() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        String path = "content://media/external/audio/media/1234";
        String reminder = new JSONObject().put("sound", "CUSTOM").put("customSound", path).toString();
        String preset = new JSONObject().put("enabled", true).put("clock", 60).put("days", 1)
                .put("sound", "CUSTOM").put("custom", path).toString();
        prefs.edit().clear().putString("city", "Baghdad").putString("adhanUri", path)
                .putString("profile_FAJR_recording", path).putString("profile_FAJR_earlySound", CueSounds.EARLY_DEFAULT)
                .putString("profile_FAJR_iqamaSound", AppSettings.IQAMA_NO_SOUND)
                .putString("reminders", "[" + reminder + "]").putString("presetFasting", preset)
                .putString("voiceLibrary", "device-only").putString("secret", "device-only").commit();
        byte[] encoded = SettingsBackupAgent.encode(context);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertFalse(json.contains("device-only"));
        assertFalse(json.contains("1234"));
        prefs.edit().clear().putString("voiceLibrary", "local-library").commit();
        SettingsBackupAgent.restore(context, encoded);
        assertEquals("Baghdad", prefs.getString("city", ""));
        assertEquals("local-library", prefs.getString("voiceLibrary", ""));
        assertEquals("", prefs.getString("profile_FAJR_recording", null));
        assertEquals(CueSounds.EARLY_DEFAULT, prefs.getString("profile_FAJR_earlySound", ""));
        assertEquals(AppSettings.IQAMA_NO_SOUND, prefs.getString("profile_FAJR_iqamaSound", ""));
        assertEquals("DEFAULT", new JSONArray(prefs.getString("reminders", "[]")).getJSONObject(0).getString("sound"));
        assertEquals("DEFAULT", new JSONObject(prefs.getString("presetFasting", "{}")).getString("sound"));
    }

    @Test public void malformedOrNewerSnapshotDoesNotOverwriteCurrentSettings() {
        Context context = RuntimeEnvironment.getApplication();
        var prefs = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putString("city", "Baghdad").commit();
        for (String payload : new String[]{"{", "{\"format\":1,\"settings\":{}}", "{\"format\":2}"}) {
            assertThrows(IOException.class, () -> SettingsBackupAgent.restore(context,
                    payload.getBytes(StandardCharsets.UTF_8)));
            assertEquals("Baghdad", prefs.getString("city", ""));
        }
    }
}
