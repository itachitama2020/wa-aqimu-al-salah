package com.awqat.masjid;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class GitHubReleases {
    static final String APK_ASSET = "wa-aqimu-al-salah.apk";
    private static final int TIMEOUT_MS = 8_000;
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final long RESPONSE_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(15);
    private static final Pattern REPOSITORY = Pattern.compile(
            "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}");
    private static final String VERSION_PART = "(0|[1-9][0-9]{0,8})";
    private static final Pattern VERSION = Pattern.compile("v?" + VERSION_PART + "\\." + VERSION_PART + "\\." + VERSION_PART);

    private final String repository;

    GitHubReleases(String repository) {
        if (!isValidRepository(repository)) throw new IllegalArgumentException("Invalid GitHub repository");
        this.repository = repository;
    }

    static boolean isValidRepository(String repository) {
        return repository != null && REPOSITORY.matcher(repository).matches() && repository.indexOf('/') <= 39
                && !repository.regionMatches(true, repository.length() - 4, ".git", 0, 4);
    }

    String projectUrl() {
        return "https://github.com/" + repository;
    }

    String releasesUrl() {
        return projectUrl() + "/releases";
    }

    String latestDownloadUrl() {
        return releasesUrl() + "/latest/download/" + APK_ASSET;
    }

    String latestVersionAfter(String installedVersion) throws IOException {
        if (version(installedVersion) == null) throw new IOException("Unrecognized installed version");
        URL endpoint = new URL("https://api.github.com/repos/" + repository + "/releases/latest");
        HttpURLConnection connection = (HttpURLConnection) endpoint.openConnection();
        try {
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
            connection.setRequestProperty("User-Agent", "Awqat-Android");
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return null;
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("GitHub release check failed: " + status);
            long length = connection.getContentLengthLong();
            if (length > MAX_RESPONSE_BYTES) throw new IOException("GitHub release response too large");
            try (InputStream input = connection.getInputStream()) {
                return parseLatestVersion(readMetadata(input), installedVersion);
            }
        } finally {
            connection.disconnect();
        }
    }

    String parseLatestVersion(String body, String installedVersion) throws IOException {
        Matcher installed = version(installedVersion);
        if (installed == null) throw new IOException("Unrecognized installed version");
        try {
            JSONObject release = new JSONObject(body);
            if (!(release.get("draft") instanceof Boolean) || !(release.get("prerelease") instanceof Boolean)) {
                throw new IOException("Invalid GitHub release status");
            }
            if (release.getBoolean("draft") || release.getBoolean("prerelease")) return null;
            String tag = release.getString("tag_name");
            Matcher latest = version(tag);
            if (latest == null || compare(latest, installed) <= 0) return null;
            JSONArray assets = release.getJSONArray("assets");
            String prefix = projectUrl();
            String path = "/releases/download/" + tag + "/" + APK_ASSET;
            for (int index = 0; index < assets.length(); index++) {
                JSONObject asset = assets.getJSONObject(index);
                String download = asset.optString("browser_download_url");
                if (APK_ASSET.equals(asset.optString("name")) && "uploaded".equals(asset.optString("state"))
                        && asset.optLong("size") > 0 && download.regionMatches(true, 0, prefix, 0, prefix.length())
                        && download.substring(prefix.length()).equals(path)) {
                    return latest.group(1) + "." + latest.group(2) + "." + latest.group(3);
                }
            }
            return null;
        } catch (JSONException malformed) {
            throw new IOException("Invalid GitHub release metadata", malformed);
        }
    }

    static String readMetadata(InputStream input) throws IOException {
        long start = System.nanoTime();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int count; (count = input.read(buffer)) != -1;) {
            if (System.nanoTime() - start > RESPONSE_LIMIT_NANOS) throw new IOException("GitHub release read timed out");
            if (count > MAX_RESPONSE_BYTES - bytes.size()) throw new IOException("GitHub release response too large");
            bytes.write(buffer, 0, count);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Matcher version(String value) {
        if (value == null) return null;
        Matcher result = VERSION.matcher(value);
        return result.matches() ? result : null;
    }

    private static int compare(Matcher first, Matcher second) {
        for (int component = 1; component <= 3; component++) {
            int comparison = Integer.compare(Integer.parseInt(first.group(component)), Integer.parseInt(second.group(component)));
            if (comparison != 0) return comparison;
        }
        return 0;
    }
}
