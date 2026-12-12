package com.awqat.masjid;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

/** Long lists travel as files to keep their text outside the Android intent size limit. */
public final class DhikrShare extends FileProvider {
    private static final int INLINE_LIMIT = 32_000;
    private static final String DIRECTORY = "dhikr-shares";

    static Intent createIntent(Context context, String title, String text) throws IOException {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title);
        if (text.length() <= INLINE_LIMIT) return send.putExtra(Intent.EXTRA_TEXT, text);
        File directory = new File(context.getCacheDir(), DIRECTORY);
        Files.createDirectories(directory.toPath());
        long oldest = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1);
        File[] expired = directory.listFiles(file -> file.lastModified() < oldest);
        if (expired != null) for (File file : expired) file.delete();
        File file = File.createTempFile("adhkar-", ".txt", directory);
        try {
            Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
            Uri uri = getUriForFile(context, context.getPackageName() + ".dhikr-shares", file);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newRawUri(title, uri));
            return send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (IOException | IllegalArgumentException failure) {
            file.delete();
            throw failure;
        }
    }
}
