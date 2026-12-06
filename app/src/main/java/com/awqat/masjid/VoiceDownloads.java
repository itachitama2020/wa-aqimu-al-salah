package com.awqat.masjid;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

final class VoiceDownloads {
    private static final String TAG = "PrayerVoiceDownload";
    private static final int TIMEOUT_MS = 12_000;
    private static final int BUFFER_SIZE = 8192;
    private static final long STREAM_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(35);
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Map<Source, CompletableFuture<String>> IN_PROGRESS = new EnumMap<>(Source.class);
    enum Source {
        AISHATU("أذان Aishatu98", "aishatu98.ogg", "a/a9/Muslim_calling_to_prayer.ogg",
            "Muslim_calling_to_prayer.ogg", "CC0 1.0", 820174,
            "3b350bc210d657727578ed977e32323c06b63c2088c3ebcea9fc9afb7d487702"),
        ISAAC("أذان Isaacayodele32", "isaacayodele32.ogg", "6/68/Call_to_prayer.ogg",
            "Call_to_prayer.ogg", "CC BY-SA 4.0", 625484,
            "8c8b41732334dd6cdb0d44596358c2fae0bb95f8feacb8ea7e04a10a6fe6f934");

        final String label, file, path, sourcePage, license, sha256;
        final int size;

        Source(String label, String file, String path, String sourcePage, String license, int size, String sha256) {
            this.label = label;
            this.file = file;
            this.path = path;
            this.sourcePage = "https://commons.wikimedia.org/wiki/File:" + sourcePage;
            this.license = license;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    private VoiceDownloads() {}

    static boolean available(Context context, Source source) {
        File file = file(context, source);
        return file.isFile() && file.length() == source.size;
    }

    static synchronized CompletableFuture<String> fetchAsync(Context context, Source source) {
        CompletableFuture<String> running = IN_PROGRESS.get(source);
        if (running != null) return running;

        Context app = context.getApplicationContext();
        CompletableFuture<String> result = new CompletableFuture<>();
        IN_PROGRESS.put(source, result);
        WORKER.execute(() -> {
            try {
                result.complete(fetch(app, source));
            } catch (IOException | RuntimeException error) {
                result.completeExceptionally(error);
            } finally {
                synchronized (VoiceDownloads.class) { IN_PROGRESS.remove(source); }
            }
        });
        return result;
    }

    static String fetch(Context context, Source source) throws IOException {
        File destination = file(context, source);
        if (available(context, source) && matchesDigest(destination, source)) return Uri.fromFile(destination).toString();
        Files.createDirectories(destination.getParentFile().toPath());
        HttpURLConnection connection = (HttpURLConnection) new URL(
            "https://upload.wikimedia.org/wikipedia/commons/" + source.path).openConnection();
        File temporary = null;
        try {
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "Awqat Android optional Wikimedia audio download");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("Audio unavailable");
            temporary = File.createTempFile("voice-", ".part", destination.getParentFile());
            try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(temporary.toPath())) {
                if (!verify(input, output, source)) throw new IOException("Audio verification failed");
            }
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return Uri.fromFile(destination).toString();
        } finally {
            connection.disconnect();
            if (temporary != null) delete(temporary);
        }
    }

    static void remove(Context context, String uri) {
        for (Source source : Source.values()) {
            File file = file(context, source);
            if (Uri.fromFile(file).toString().equals(uri)) {
                delete(file);
                return;
            }
        }
    }

    private static File file(Context context, Source source) {
        return new File(new File(context.getFilesDir(), "prayer_voices"), source.file);
    }

    private static void delete(File file) {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException error) {
            Log.w(TAG, "Could not remove a recording cache file");
        }
    }

    static boolean matchesDigest(File file, Source source) throws IOException {
        try (InputStream input = Files.newInputStream(file.toPath())) {
            return verify(input, null, source);
        }
    }

    private static boolean verify(InputStream input, OutputStream output, Source source) throws IOException {
        MessageDigest digest = sha256();
        long started = System.nanoTime();
        byte[] buffer = new byte[BUFFER_SIZE];
        int total = 0;
        for (int count; (count = input.read(buffer)) != -1;) {
            if (System.nanoTime() - started > STREAM_LIMIT_NANOS) throw new IOException("Recording read timed out");
            total += count;
            if (total > source.size) return false;
            digest.update(buffer, 0, count);
            if (output != null) output.write(buffer, 0, count);
        }
        return total == source.size && source.sha256.equals(hex(digest.digest()));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(Character.forDigit((value & 0xff) >> 4, 16)).append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }
}
