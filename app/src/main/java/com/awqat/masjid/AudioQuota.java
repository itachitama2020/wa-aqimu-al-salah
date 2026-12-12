package com.awqat.masjid;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Counts library files once, independently of how many prayer profiles use them. Call on a worker. */
final class AudioQuota {
    static final long LIMIT = 15L * 1024 * 1024;
    static final long WARNING = LIMIT * 9 / 10;

    record Usage(long used, long remaining, boolean warn, boolean unavailable) {}
    record Result(boolean allowed, long fileBytes, long remaining, boolean unavailable) {}

    private AudioQuota() {}

    static Usage usage(Context context, Map<String, String> library) {
        long used = 0;
        boolean unavailable = false;
        Set<String> counted = new HashSet<>();
        for (String path : library.keySet()) {
            if (path == null || path.isBlank() || CueSounds.BUILT_IN.containsKey(path)) continue;
            Uri uri = Uri.parse(path);
            if (!external(uri) || !counted.add(identity(uri))) continue;
            long size = bytes(context, uri);
            if (size < 0) unavailable = true;
            else used += Math.min(size, Long.MAX_VALUE - used);
        }
        long remaining = unavailable ? 0 : Math.max(0, LIMIT - used);
        return new Usage(used, remaining, used >= WARNING, unavailable);
    }

    static Result check(Context context, Map<String, String> library, long fileBytes) {
        Usage usage = usage(context, library);
        return new Result(fileBytes > 0 && fileBytes <= usage.remaining(), fileBytes,
                usage.remaining(), usage.unavailable());
    }

    static Result check(Context context, Map<String, String> library, Uri uri) {
        Usage usage = usage(context, library);
        long fileBytes = uri != null && external(uri) ? bytes(context, uri) : -1;
        // Existing entries may be re-authorized or renamed even in an oversized legacy library.
        boolean duplicate = uri != null && library.containsKey(uri.toString());
        return new Result(fileBytes > 0 && (duplicate || fileBytes <= usage.remaining()),
                fileBytes, usage.remaining(), usage.unavailable());
    }

    static boolean external(Uri uri) {
        return "file".equals(uri.getScheme()) || "content".equals(uri.getScheme());
    }

    static String identity(Uri uri) {
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            try {
                return new File(uri.getPath()).getCanonicalPath();
            } catch (IOException | SecurityException ignored) {
                // Reading the file below will flag any lost access.
            }
        }
        return uri.toString();
    }

    private static long bytes(Context context, Uri uri) {
        try {
            if ("file".equals(uri.getScheme())) {
                if (uri.getPath() == null) return -1;
                File file = new File(uri.getPath());
                return file.isFile() && file.canRead() ? file.length() : -1;
            }
            // Some document providers omit SIZE or report a stale value. Measure the actual descriptor.
            try (var descriptor = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (descriptor == null) return -1;
                long size = descriptor.getLength();
                if (size >= 0) return size;
                try (InputStream input = descriptor.createInputStream()) {
                    return boundedSize(input);
                }
            }
        } catch (IOException | RuntimeException denied) {
            return -1;
        }
    }

    // One extra byte distinguishes an exact fit from an oversized stream, including pipes.
    static long boundedSize(InputStream input) throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0;
        while (total <= LIMIT) {
            int count = input.read(buffer, 0, (int) Math.min(buffer.length, LIMIT + 1 - total));
            if (count < 0) break;
            if (count == 0) throw new IOException("Unreadable audio stream");
            total += count;
        }
        return total;
    }
}
