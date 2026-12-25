package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.io.File;
import java.nio.file.Files;
import java.util.zip.ZipFile;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class SettingsBackupAgentTest {
    @Test public void soundInSilentIsOptInAndSurvivesDraftSaveAndRestore() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putString("city", "Basra").apply();
        var oldBackup = BackupData.decode(BackupData.capture(app).encode());
        var settings = new AppSettings(app);
        assertFalse(settings.soundInSilent);
        var baseline = settings.snapshot();
        settings.soundInSilent = true;
        var rotated = new AppSettings(app);
        rotated.restoreSnapshot(settings.snapshot());
        assertTrue(rotated.soundInSilent);
        rotated.saveChanges(baseline);
        assertTrue(new AppSettings(app).soundInSilent);
        var enabledBackup = BackupData.decode(BackupData.capture(app).encode());
        oldBackup.restore(app);
        assertFalse(new AppSettings(app).soundInSilent);
        enabledBackup.restore(app);
        assertTrue(new AppSettings(app).soundInSilent);
        settings.soundInSilent = false;
        settings.save();
        assertFalse(new AppSettings(app).soundInSilent);
        assertEquals("Basra", prefs.getString("city", null));
    }

    @Test public void manualModeNeverUploadsUnsavedSettingsOrWidgets() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("drive_backup", Context.MODE_PRIVATE).edit().putBoolean("automatic", false).commit();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putString("city", "Baghdad").commit();
        WidgetInteractionSettings.save(app, WidgetInteractionSettings.TapAction.NONE);
        assertFalse(SystemSnapshot.available(app));
        assertEquals(0L, SystemSnapshot.lastSaved(app));
        assertThrows(IOException.class, () -> SettingsBackupAgent.stage(app, -1));
        long saved = SystemSnapshot.save(app);
        assertEquals(saved, SystemSnapshot.lastSaved(app));

        prefs.edit().putString("city", "Basra").commit();
        WidgetInteractionSettings.save(app, WidgetInteractionSettings.TapAction.SETTINGS);
        assertThrows(IOException.class, () -> SettingsBackupAgent.stage(app, 1));
        assertEquals(saved, SystemSnapshot.lastSaved(app));
        File staged = SettingsBackupAgent.stage(app, -1);
        assertEquals("Basra", prefs.getString("city", null));
        try (var input = Files.newInputStream(staged.toPath())) {
            assertEquals(saved, BackupArchive.readHeader(input).savedAt);
        }
        SettingsBackupAgent.restoreArchive(app, staged);
        assertEquals("Baghdad", prefs.getString("city", null));
        assertEquals(WidgetInteractionSettings.TapAction.NONE, WidgetInteractionSettings.tapAction(app));
        assertEquals(saved, SystemSnapshot.lastSaved(app));
        prefs.edit().putString("city", "Basra").commit();
        SystemSnapshot.restore(app);
        assertEquals("Baghdad", prefs.getString("city", null));
    }

    @Test public void singleRecordingUsingWholeQuotaIsKeptInBackup() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        File source = new File(app.getFilesDir(), "prayer_voices/large.ogg");
        Files.createDirectories(source.getParentFile().toPath());
        try (var file = new java.io.RandomAccessFile(source, "rw")) {
            file.setLength(AudioQuota.LIMIT);
        }
        String uri = Uri.fromFile(source).toString();
        app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear()
                .putString("voiceLibrary", new JSONObject().put(uri, "Large").toString())
                .putString("adhanUri", uri).commit();
        long saved = SystemSnapshot.save(app);
        assertEquals(saved, SystemSnapshot.lastSaved(app));
        Files.delete(source.toPath());
        SystemSnapshot.restore(app);
        String path = new AppSettings(app).adhanUri;
        assertEquals(AudioQuota.LIMIT, new File(Uri.parse(path).getPath()).length());
    }

    @Test public void automaticModeRefreshesFromLiveSettingsAndRetainsRecoveryPointAfterRestore() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().putString("city", "Baghdad").commit();
        SystemSnapshot.save(app);
        prefs.edit().putString("city", "Basra").commit();
        File staged = SettingsBackupAgent.stage(app, -1);
        Files.delete(new File(app.getNoBackupFilesDir(), SettingsBackupAgent.ARCHIVE).toPath());
        prefs.edit().clear().commit();
        SettingsBackupAgent.restoreArchive(app, staged);
        assertEquals("Basra", prefs.getString("city", null));
        assertEquals("Basra", SystemSnapshot.read(app).data.values.get(AppSettings.STORE).get("city"));
        assertFalse(SystemSnapshot.lastSaved(app) <= 0);
        prefs.edit().clear().commit();
        SettingsBackupAgent.restoreArchive(app, staged);
        assertEquals("Basra", prefs.getString("city", null));
        prefs.edit().clear().commit();
        SettingsBackupAgent.restoreArchive(app, new File(app.getNoBackupFilesDir(), SettingsBackupAgent.ARCHIVE));
        assertEquals("Basra", prefs.getString("city", null));
    }

    @Test public void automaticBackupRestoresSharedRecordingOnceAndSkipsMissingAndOversize() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        File dir = new File(app.getFilesDir(), "prayer_voices");
        Files.createDirectories(dir.toPath());
        File clip = new File(dir, "shared.ogg");
        File large = new File(dir, "large.ogg");
        byte[] sample = {79, 103, 103, 83, 0, 12};
        Files.write(clip.toPath(), sample);
        Files.write(large.toPath(), new byte[32 * 1024]);
        String sound = Uri.fromFile(clip).toString();
        String missing = Uri.fromFile(new File(dir, "gone.ogg")).toString();
        String library = new JSONObject().put(sound, "صوتي").put(missing, "مفقود")
                .put(Uri.fromFile(large).toString(), "كبير").toString();
        prefs.edit().clear().putString("city", "أم قصر").putString("voiceLibrary", library)
                .putString("adhanUri", sound).putString("profile_FAJR_iqamaSound", sound)
                .putString("profile_ASR_recording", missing).putString("profile_FAJR_earlySound", CueSounds.EARLY_DEFAULT)
                .putString("reminders", "[{\"title\":\"تذكير\"}]").commit();
        File snapshot = SettingsBackupAgent.stage(app, (128 + 8) * 1024);
        assertEquals(SettingsBackupAgent.ARCHIVE, snapshot.getName());
        assertFalse(snapshot.length() > 8192);
        try (ZipFile zip = new ZipFile(snapshot)) {
            assertEquals(2, zip.size());
            String manifest = new String(zip.getInputStream(zip.getEntry("backup.json")).readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(manifest.contains("shared.ogg"));
            assertFalse(manifest.contains("gone.ogg"));
        }
        Files.delete(clip.toPath());
        prefs.edit().clear().commit();
        SettingsBackupAgent.restoreArchive(app, snapshot);
        String restored = prefs.getString("adhanUri", "");
        assertEquals("أم قصر", prefs.getString("city", ""));
        assertEquals("تذكير", new JSONArray(prefs.getString("reminders","")).getJSONObject(0).getString("title"));
        assertEquals("", prefs.getString("profile_ASR_recording", null));
        assertEquals(restored, prefs.getString("profile_FAJR_iqamaSound", ""));
        assertEquals(CueSounds.EARLY_DEFAULT, prefs.getString("profile_FAJR_earlySound", ""));
        JSONObject saved = new JSONObject(prefs.getString("voiceLibrary", ""));
        assertEquals(1, saved.length());
        assertEquals("صوتي", saved.getString(restored));
        try (var stream = BackupData.openAudio(app, restored)) {
            org.junit.Assert.assertArrayEquals(sample, stream.readAllBytes());
        }
        try (ZipFile again = new ZipFile(SettingsBackupAgent.stage(app, -1))) {
            assertEquals(2, again.size());
        }
    }

    @Test public void noReadableRecordingStillRestoresSettingsAndRejectsTruncatedArchive() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().clear().putString("city", "مكة").putString("adhanUri", "content://missing/1").commit();
        File snapshot = SettingsBackupAgent.stage(app, 25L * 1024 * 1024);
        prefs.edit().clear().commit();
        SettingsBackupAgent.restoreArchive(app, snapshot);
        assertEquals("مكة", prefs.getString("city", ""));
        assertEquals("", prefs.getString("adhanUri", null));
        Files.write(snapshot.toPath(), new byte[4]);
        prefs.edit().putString("city", "المدينة").commit();
        assertThrows(IOException.class, () -> SettingsBackupAgent.restoreArchive(app, snapshot));
        assertEquals("المدينة", prefs.getString("city", ""));
    }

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
