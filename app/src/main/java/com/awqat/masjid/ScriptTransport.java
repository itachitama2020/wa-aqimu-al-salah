package com.awqat.masjid;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Apps Script's ContentService returns a one-time Google URL. Never forward a POST body there. */
final class ScriptTransport {
    private static final int TIMEOUT_MS = 30_000;
    private static final int RESPONSE_LIMIT = 6 * 1024 * 1024;
    private final String endpoint;
    private final DriveAppData.ConnectionOpener opener;

    ScriptTransport(String endpoint, DriveAppData.ConnectionOpener opener) {
        if (!ScriptDriveStorage.validEndpoint(endpoint)) throw new IllegalArgumentException("Invalid Apps Script URL");
        this.endpoint = endpoint;
        this.opener = opener;
    }

    String post(String payload) throws IOException {
        HttpURLConnection request = connection(new URL(endpoint), "POST");
        String location;
        try {
            request.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            request.setDoOutput(true);
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            request.setFixedLengthStreamingMode(bytes.length);
            try (var out = request.getOutputStream()) {
                out.write(bytes);
            }
            int code = request.getResponseCode();
            if (code != 302 && code != 303) return read(request, code);
            location = request.getHeaderField("Location");
        } finally {
            request.disconnect();
        }
        if (location == null || !location.startsWith("https://script.googleusercontent.com/macros/echo?")
                || location.contains("#") || location.contains("\\") || location.length() > 16_384) {
            throw ScriptDriveStorage.invalid();
        }
        HttpURLConnection result = connection(new URL(location), "GET");
        try {
            return read(result, result.getResponseCode());
        } finally {
            result.disconnect();
        }
    }

    private HttpURLConnection connection(URL url, String method) throws IOException {
        HttpURLConnection request = opener.open(url);
        request.setRequestMethod(method);
        request.setUseCaches(false);
        request.setInstanceFollowRedirects(false);
        request.setConnectTimeout(TIMEOUT_MS);
        request.setReadTimeout(TIMEOUT_MS);
        request.setRequestProperty("Accept", "application/json");
        return request;
    }

    private static String read(HttpURLConnection request, int code) throws IOException {
        if (code == 401 || code == 403) throw new ScriptDriveStorage.Failure(R.string.script_storage_auth);
        if (code >= 500 || code == 429) throw new IOException("Temporary Apps Script error");
        if (code != 200 || request.getContentLengthLong() > RESPONSE_LIMIT) throw ScriptDriveStorage.invalid();
        try (var input = request.getInputStream(); var output = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            long start = System.nanoTime();
            for (int count; (count = input.read(chunk)) != -1;) {
                if (output.size() + count > RESPONSE_LIMIT) throw ScriptDriveStorage.invalid();
                if (System.nanoTime() - start > 120_000_000_000L) throw new IOException("Backup transfer timed out");
                output.write(chunk, 0, count);
            }
            return output.toString("UTF-8");
        }
    }
}
