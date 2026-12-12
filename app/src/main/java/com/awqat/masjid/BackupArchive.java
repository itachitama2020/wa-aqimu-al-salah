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
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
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
    static final int DOCUMENT_LIMIT = 9 * 1024 * 1024;
    private static final long AUDIO_LIMIT = AudioQuota.LIMIT;
    private static final long LEGACY_AUDIO_LIMIT = 20L * 1024 * 1024;
    private static final int TOTAL_AUDIO_LIMIT = 48 * 1024 * 1024;
    private static final int MAX_RECORDINGS = 4096;
    private static final String MANIFEST = "backup.json";
    private static final String KIND = "com.awqat.masjid.backup";

    private BackupArchive() {}

    static Header write(Context context, File staged) throws IOException {
        try {
            return write(staged, BackupData.captureSettingsOnly(context), Collections.emptyMap());
        } catch (JSONException invalid) {
            throw new IOException("Could not capture settings", invalid);
        }
    }

    /** Reserve space for settings first. A missing permission or oversized clip must not lose settings. */
    static Header writeWithAudio(Context context, File staged, long budgetBytes) throws IOException {
        long budget = Math.min(FILE_LIMIT, budgetBytes);
        BackupData data = BackupData.capture(context);
        Header settings;
        try {
            BackupData portable = BackupData.decode(data.encode());
            portable.removeDeviceAudio();
            settings = write(staged, portable, Collections.emptyMap());
        } catch (JSONException invalid) {
            throw new IOException("Could not capture settings", invalid);
        }
        if (staged.length() > budget) throw new IOException("Settings exceed the backup quota");
        long available = Math.min(AudioQuota.LIMIT, budget - staged.length());
        if (available <= 0) return settings;
        File folder = null;
        try {
            Map<String, Long> sizes = new LinkedHashMap<>();
            Map<String, String> originals = new LinkedHashMap<>();
            data.remapAudio(path -> {
                Uri uri = Uri.parse(path);
                String original = originals.putIfAbsent(AudioQuota.identity(uri), path);
                if (original != null) return original;
                long size = "file".equals(uri.getScheme()) && uri.getPath() != null
                        ? new File(uri.getPath()).length() : Long.MAX_VALUE;
                sizes.put(path, size);
                return path;
            });
            if (sizes.isEmpty()) return settings;
            folder = Files.createTempDirectory(context.getCacheDir().toPath(), "backup-clips-").toFile();
            List<String> paths = new ArrayList<>(sizes.keySet());
            paths.sort(Comparator.comparingLong(sizes::get));
            Map<String, File> clips = new LinkedHashMap<>();
            for (String path : paths) {
                if (clips.size() >= MAX_RECORDINGS || available <= 0) break;
                long limit = Math.min(available, AUDIO_LIMIT);
                long size = sizes.get(path);
                if (size != Long.MAX_VALUE && size > limit) continue;
                File clip = new File(folder, "voice-" + clips.size() + ".audio");
                if (!stageClip(context, path, clip, limit)) continue;
                clips.put(path, clip);
                available -= clip.length();
            }
            // The voice library and ZIP headers also consume quota. Drop the largest clip if needed.
            File candidate = new File(folder, "candidate.zip");
            while (!clips.isEmpty()) {
                BackupData selected = BackupData.decode(data.encode());
                selected.remapAudio(path -> clips.containsKey(path) ? clips.get(path).getName() : "");
                Header header = write(candidate, selected, clips);
                if (candidate.length() <= budget) {
                    Files.move(candidate.toPath(), staged.toPath(), StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                    return header;
                }
                clips.values().remove(Collections.max(clips.values(), Comparator.comparingLong(File::length)));
            }
        } catch (IOException | JSONException | SecurityException unavailable) {
            if (!staged.isFile() || staged.length() == 0) throw new IOException("Could not stage backup", unavailable);
            android.util.Log.w("BackupArchive", "Only settings could be included in this backup");
        } finally {
            if (folder != null) discard(folder);
        }
        return settings;
    }

    private static boolean stageClip(Context context, String path, File clip, long limit) {
        try (InputStream source = BackupData.openAudio(context, path);
             OutputStream output = Files.newOutputStream(clip.toPath())) {
            return transfer(source, output, limit) > 0;
        } catch (IOException | SecurityException | IllegalArgumentException unavailable) {
            discard(clip);
            return false;
        }
    }

    private static Header write(File staged, BackupData data, Map<String, File> clips) throws IOException {
        Header header = new Header(UUID.randomUUID().toString(), System.currentTimeMillis());
        try {
            JSONObject manifest = new JSONObject().put("kind", KIND).put("format", FORMAT)
                    .put("revision", header.revision).put("savedAt", header.savedAt).put("data", data.encode());
            byte[] encoded = manifest.toString().getBytes(StandardCharsets.UTF_8);
            if (encoded.length > DOCUMENT_LIMIT) throw new IOException("Backup settings exceed the size limit");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(staged.toPath()))) {
                zip.putNextEntry(new ZipEntry(MANIFEST));
                zip.write(encoded);
                zip.closeEntry();
                for (File clip : clips.values()) {
                    zip.putNextEntry(new ZipEntry(clip.getName()));
                    try (InputStream source = Files.newInputStream(clip.toPath())) {
                        transfer(source, zip, AUDIO_LIMIT);
                    }
                    zip.closeEntry();
                }
            }
        } catch (JSONException invalid) {
            throw new IOException("Could not encode backup", invalid);
        }
        return header;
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
                if (!name.matches("voice-[0-9]{1,4}\\.audio") || audioPaths.size() >= MAX_RECORDINGS
                        || audioPaths.containsKey(name)) throw new IOException("Invalid recording in backup");
                Files.createDirectories(folder.toPath());
                File file = new File(folder, name);
                try (OutputStream output = Files.newOutputStream(file.toPath())) {
                    remaining -= transfer(zip, output, Math.min(remaining, LEGACY_AUDIO_LIMIT));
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
