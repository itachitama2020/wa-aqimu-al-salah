package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.List;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class SettingsCollectionsTest {
    @Test public void validRowsAfterCorruptionSurviveRoundTripIncludingFixedOffset() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("savedPlaces", "[{\"name\":\"A\",\"lat\":1,\"lon\":2,\"zone\":\"Asia/Baghdad\"},false,"
                        + "{\"name\":\"B\",\"lat\":3,\"lon\":4,\"zone\":\"+03:00\"}]")
                .putString("voiceLibrary", "{\"a\":\"First\",\"broken\":{},\"b\":\"Last\"}").commit();

        new AppSettings(context).save();
        AppSettings loaded = new AppSettings(context);
        assertEquals(List.of("A", "B"), loaded.places.stream().map(place -> place.name).collect(Collectors.toList()));
        assertEquals("+03:00", loaded.places.get(1).zone);
        assertEquals("Last", loaded.voices.get("b"));
        assertFalse(loaded.voices.containsKey("broken"));
    }

    @Test public void audioWithCorrectLengthButIncorrectHashIsRejected() throws Exception {
        File file = File.createTempFile("awqat-audio", ".ogg");
        try {
            try (RandomAccessFile output = new RandomAccessFile(file, "rw")) {
                output.setLength(VoiceDownloads.Source.AISHATU.size);
            }
            assertFalse(VoiceDownloads.matchesDigest(file, VoiceDownloads.Source.AISHATU));
        } finally {
            java.nio.file.Files.deleteIfExists(file.toPath());
        }
    }
}
