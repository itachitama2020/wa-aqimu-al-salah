package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import android.content.Context;
import android.net.Uri;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class AudioQuotaTest {
    private Context app;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit().clear().commit();
    }

    private Uri sample(String path, long bytes) throws IOException {
        File file = new File(app.getFilesDir(), path);
        Files.createDirectories(file.getParentFile().toPath());
        try (RandomAccessFile audio = new RandomAccessFile(file, "rw")) {
            audio.setLength(bytes);
        }
        return Uri.fromFile(file);
    }

    @Test public void ninetyPercentWarningAndExactFitDoNotCountBuiltinsOrFileAliases() throws Exception {
        Map<String, String> sounds = new LinkedHashMap<>();
        sounds.put(CueSounds.IQAMA_DEFAULT, "iqama");
        sounds.put(AppSettings.IQAMA_NO_SOUND, "silent");
        Uri first = sample("prayer_voices/first.ogg", 13_824L * 1024 - 1);
        sounds.put(first.toString(), "first");
        sounds.put(first.toString().replace("/first.ogg", "/./first.ogg"), "same file");
        assertFalse(AudioQuota.usage(app, sounds).warn());
        String restored = sample("backup_audio/session/clip.ogg", 1).toString();
        sounds.put(restored, "restored");
        var usage = AudioQuota.usage(app, sounds);
        assertEquals(13_824L * 1024, usage.used());
        assertTrue(usage.warn());
        assertEquals(1_536L * 1024, usage.remaining());
        assertTrue(AudioQuota.check(app, sounds, usage.remaining()).allowed());
        assertFalse(AudioQuota.check(app, sounds, usage.remaining() + 1).allowed());
        assertFalse(AudioQuota.check(app, sounds, 0L).allowed());
    }

    @Test public void storeRejectsExcessWithoutLosingExistingEntriesAndRemovalFreesCapacity() throws Exception {
        String first = sample("prayer_voices/first.ogg", AudioQuota.LIMIT).toString();
        String extra = sample("prayer_voices/extra.ogg", 1).toString();
        assertTrue(SoundLibraryStore.addDownloaded(app, first, "first"));
        assertTrue(SoundLibraryStore.addDownloaded(app, first, "rename"));
        assertFalse(SoundLibraryStore.addDownloaded(app, extra, "extra"));
        assertEquals(Map.of(first, "rename"), SoundLibraryStore.read(app));
        assertTrue(SoundLibraryStore.remove(app, first));
        assertTrue(SoundLibraryStore.addDownloaded(app, extra, "extra"));
        assertEquals(1L, AudioQuota.usage(app, SoundLibraryStore.read(app)).used());
    }

    @Test public void unreadableLegacyEntryBlocksNewFilesUntilRemoved() throws Exception {
        String missing = sample("prayer_voices/missing.ogg", 1).toString();
        assertTrue(SoundLibraryStore.addDownloaded(app, missing, "lost"));
        Files.delete(new File(Uri.parse(missing).getPath()).toPath());
        Uri added = sample("prayer_voices/second.ogg", 1);
        var check = AudioQuota.check(app, SoundLibraryStore.read(app), added);
        assertTrue(check.unavailable());
        assertFalse(check.allowed());
        assertEquals(0L, check.remaining());
        assertFalse(SoundLibraryStore.addDownloaded(app, added.toString(), "new"));
        assertEquals("lost", SoundLibraryStore.read(app).get(missing));
        assertTrue(SoundLibraryStore.remove(app, missing));
        assertTrue(SoundLibraryStore.addDownloaded(app, added.toString(), "new"));
    }

    @Test public void unknownSizeStreamsStopAtFirstExcessByte() throws Exception {
        assertEquals(3, AudioQuota.boundedSize(new ByteArrayInputStream(new byte[3])));
        assertEquals(AudioQuota.LIMIT + 1, AudioQuota.boundedSize(new InputStream() {
            @Override public int read() { return 1; }
            @Override public int read(byte[] buffer, int offset, int length) { return length; }
        }));
        assertThrows(IOException.class, () -> AudioQuota.boundedSize(new InputStream() {
            @Override public int read() { return 0; }
            @Override public int read(byte[] buffer, int offset, int length) { return 0; }
        }));
    }
}
