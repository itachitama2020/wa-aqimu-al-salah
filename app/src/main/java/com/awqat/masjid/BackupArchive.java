package com.awqat.masjid;

import android.content.Context;
import android.net.Uri;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class BackupArchive {
    static final String FILE_TYPE = "application/zip";
    static final String DEFAULT_NAME = "wa-aqimu-al-salah-backup.zip";
    static final long FILE_LIMIT = 56L * 1024 * 1024;
    private static final int FORMAT = 1;
    private static final int DOCUMENT_LIMIT = 4 * 1024 * 1024;
    private static final int AUDIO_LIMIT = 12 * 1024 * 1024;
    private static final int TOTAL_AUDIO_LIMIT = 48 * 1024 * 1024;
    private static final int MAX_RECORDINGS = 64;
    private static final String MANIFEST = "backup.json";
    private static final String KIND = "com.awqat.masjid.backup";

    private BackupArchive() {}

    static Header write(Context context, File staged) throws IOException {
        BackupData data = BackupData.capture(context);
        Map<String, String> recordings = new LinkedHashMap<>();
        Header header = new Header(UUID.randomUUID().toString(), System.currentTimeMillis());
        try {
            data.remapAudio(path -> {
                String recorded = recordings.get(path);
                if (recorded != null) return recorded;
                if (recordings.size() >= MAX_RECORDINGS) throw new IOException("Too many backup recordings");
                String entry = "voice-" + recordings.size() + ".audio";
                recordings.put(path, entry);
                return entry;
            });
            JSONObject manifest = new JSONObject().put("kind", KIND).put("format", FORMAT)
                    .put("revision", header.revision).put("savedAt", header.savedAt).put("data", data.encode());
            byte[] encoded = manifest.toString().getBytes(StandardCharsets.UTF_8);
            if (encoded.length > DOCUMENT_LIMIT) throw new IOException("Backup settings exceed the size limit");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(staged.toPath()))) {
                zip.putNextEntry(new ZipEntry(MANIFEST));
                zip.write(encoded);
                zip.closeEntry();
                long remaining = TOTAL_AUDIO_LIMIT;
                for (var recording : recordings.entrySet()) {
                    zip.putNextEntry(new ZipEntry(recording.getValue()));
                    try (InputStream source = openRecording(context, recording.getKey())) {
                        remaining -= transfer(source, zip, Math.min(remaining, AUDIO_LIMIT));
                    }
                    zip.closeEntry();
                }
            }
        } catch (JSONException invalid) {
            throw new IOException("Could not encode backup", invalid);
        }
        return header;
    }

    private static InputStream openRecording(Context context, String path) throws IOException {
        try {
            return BackupData.openAudio(context, path);
        } catch (IOException | SecurityException unavailable) {
            throw new RecordingUnavailable(unavailable);
        }
    }

    static final class RecordingUnavailable extends IOException {
        RecordingUnavailable(Exception cause) { super("A local recording could not be read", cause); }
    }

    static Header readHeader(InputStream input) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(input)) {
            return decodeHeader(readManifest(zip));
        }
    }

    static Restored read(Context context, File zipFile) throws IOException {
        File folder = new File(new File(context.getFilesDir(), BackupData.RESTORED_AUDIO), UUID.randomUUID().toString());
        Map<String, String> audioPaths = new LinkedHashMap<>();
        try (ZipFile directory = new ZipFile(zipFile)) {
            if (directory.size() > 1 + MAX_RECORDINGS) throw new IOException("Too many entries in backup");
        }
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipFile.toPath()))) {
            JSONObject manifest = readManifest(zip);
            Header header = decodeHeader(manifest);
            BackupData data = BackupData.decode(manifest.getJSONObject("data"));
            long remaining = TOTAL_AUDIO_LIMIT;
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                String name = entry.getName();
                if (!name.matches("voice-[0-9]{1,2}\\.audio") || audioPaths.size() >= MAX_RECORDINGS
                        || audioPaths.containsKey(name)) throw new IOException("Invalid recording in backup");
                Files.createDirectories(folder.toPath());
                File file = new File(folder, name);
                try (OutputStream output = Files.newOutputStream(file.toPath())) {
                    remaining -= transfer(zip, output, Math.min(remaining, AUDIO_LIMIT));
                }
                audioPaths.put(name, Uri.fromFile(file).toString());
            }
            data.remapAudio(name -> {
                String uri = audioPaths.get(name);
                if (uri == null) throw new IOException("A recording referenced by the backup is missing");
                return uri;
            });
            return new Restored(header, data, folder);
        } catch (IOException | JSONException | RuntimeException invalid) {
            discard(folder);
            throw new IOException("Could not read backup", invalid);
        }
    }

    private static JSONObject readManifest(ZipInputStream zip) throws IOException {
        ZipEntry first = zip.getNextEntry();
        if (first == null || !MANIFEST.equals(first.getName())) throw new IOException("Backup manifest is missing");
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        transfer(zip, data, DOCUMENT_LIMIT);
        zip.closeEntry();
        try {
            return new JSONObject(new String(data.toByteArray(), StandardCharsets.UTF_8));
        } catch (JSONException invalid) {
            throw new IOException("Invalid backup manifest", invalid);
        }
    }

    private static Header decodeHeader(JSONObject manifest) throws IOException {
        String revision = manifest.optString("revision");
        long date = manifest.optLong("savedAt");
        if (!KIND.equals(manifest.optString("kind")) || manifest.optInt("format") != FORMAT || date <= 0
                || !revision.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")) {
            throw new IOException("Unsupported backup version");
        }
        return new Header(revision, date);
    }

    static long transfer(InputStream source, OutputStream target, long limit) throws IOException {
        byte[] buffer = new byte[8192];
        long bytes = 0;
        for (int count; (count = source.read(buffer)) != -1;) {
            bytes += count;
            if (bytes > limit) throw new IOException("Backup size limit exceeded");
            target.write(buffer, 0, count);
        }
        return bytes;
    }

    static void discard(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) discard(child);
        try { Files.deleteIfExists(file.toPath()); }
        catch (IOException unavailable) { android.util.Log.w("BackupArchive", "Could not clean up staged backup data"); }
    }

    static final class Header {
        final String revision;
        final long savedAt;

        Header(String revision, long savedAt) {
            this.revision = revision;
            this.savedAt = savedAt;
        }
    }

    static final class Restored {
        final Header header;
        final BackupData data;
        final File folder;

        Restored(Header header, BackupData data, File folder) {
            this.header = header;
            this.data = data;
            this.folder = folder;
        }
    }
}
