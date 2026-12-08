package com.awqat.masjid;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class GitHubReleases {
    static final String APK_ASSET = "wa-aqimu-al-salah.apk";
    private static final int TIMEOUT_MS = 8_000;
    private static final int DOWNLOAD_CONNECT_TIMEOUT_MS = 25_000;
    private static final int DOWNLOAD_READ_TIMEOUT_MS = 60_000;
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final long RESPONSE_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(15);
    private static final long MAX_APK_BYTES = 64L * 1024 * 1024;
    private static final long DOWNLOAD_LIMIT_NANOS = TimeUnit.HOURS.toNanos(1);
    private static final int MAX_REDIRECTS = 4;
    private static final String ASSET_PATH = "/github-production-release-asset/";
    private static final Pattern REPOSITORY = Pattern.compile(
            "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}");
    private static final String VERSION_PART = "(0|[1-9][0-9]{0,8})";
    private static final Pattern VERSION = Pattern.compile("v?" + VERSION_PART + "\\." + VERSION_PART + "\\." + VERSION_PART);

    private final String repository;
    private final ConnectionFactory connections;
    private final LongSupplier clock;

    GitHubReleases(String repository) {
        this(repository, url -> (HttpURLConnection) url.openConnection());
    }

    GitHubReleases(String repository, ConnectionFactory connections) {
        this(repository, connections, System::nanoTime);
    }

    GitHubReleases(String repository, ConnectionFactory connections, LongSupplier clock) {
        if (!isValidRepository(repository)) throw new IllegalArgumentException("Invalid GitHub repository");
        this.repository = repository;
        this.connections = connections;
        this.clock = clock;
    }

    interface ConnectionFactory {
        HttpURLConnection open(URL url) throws IOException;
    }

    record Release(String version, URL downloadUrl, long size) {}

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
        Release release = latestReleaseAfter(installedVersion);
        return release == null ? null : release.version();
    }

    Release latestReleaseAfter(String installedVersion) throws IOException {
        if (version(installedVersion) == null) throw new IOException("Unrecognized installed version");
        URL endpoint = new URL("https://api.github.com/repos/" + repository + "/releases/latest");
        HttpURLConnection connection = connections.open(endpoint);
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
                return parseLatestRelease(readMetadata(input), installedVersion);
            }
        } finally {
            connection.disconnect();
        }
    }

    String parseLatestVersion(String body, String installedVersion) throws IOException {
        Release release = parseLatestRelease(body, installedVersion);
        return release == null ? null : release.version();
    }

    Release parseLatestRelease(String body, String installedVersion) throws IOException {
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
            String expectedUrl = versionedDownloadUrl(tag);
            for (int index = 0; index < assets.length(); index++) {
                JSONObject asset = assets.getJSONObject(index);
                String download = asset.optString("browser_download_url");
                long size = asset.optLong("size");
                if (APK_ASSET.equals(asset.optString("name")) && "uploaded".equals(asset.optString("state"))
                        && validSize(size) && matchesVersionedUrl(download, expectedUrl)) {
                    String number = latest.group(1) + "." + latest.group(2) + "." + latest.group(3);
                    return new Release(number, new URL(expectedUrl), size);
                }
            }
            return null;
        } catch (JSONException malformed) {
            throw new IOException("Invalid GitHub release metadata", malformed);
        }
    }

    // The caller owns the private temporary file and removes it if verification or installation fails.
    void download(Release release, File target) throws IOException {
        download(release, target, () -> true);
    }

    void download(Release release, File target, BooleanSupplier continueTransfer) throws IOException {
        if (release == null || release.downloadUrl() == null || !validSize(release.size())
                || !isVersionedAsset(release.downloadUrl(), release.version())) {
            throw new IOException("Invalid GitHub update asset");
        }
        long start = clock.getAsLong();
        try {
            transfer(release, target, start, continueTransfer);
        } catch (SocketTimeoutException | SocketException | EOFException interrupted) {
            // Reopen the versioned URL once to obtain a fresh signed redirect and restart the private file.
            transfer(release, target, start, continueTransfer);
        }
    }

    private void transfer(Release release, File target, long start, BooleanSupplier continueTransfer) throws IOException {
        URL url = release.downloadUrl();
        for (int redirects = 0; ; redirects++) {
            int timeout = remainingTimeout(start, continueTransfer);
            HttpURLConnection connection = connections.open(url);
            try {
                connection.setConnectTimeout(Math.min(timeout, DOWNLOAD_CONNECT_TIMEOUT_MS));
                connection.setReadTimeout(Math.min(timeout, DOWNLOAD_READ_TIMEOUT_MS));
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("User-Agent", "Awqat-Android");
                int status = connection.getResponseCode();
                remainingTimeout(start, continueTransfer);
                if (status == HttpURLConnection.HTTP_OK) {
                    copyApk(connection, target, release.size(), start, continueTransfer);
                    return;
                }
                if (redirects == MAX_REDIRECTS || !isRedirect(status)) {
                    throw new IOException("GitHub asset download failed: " + status);
                }
                url = redirectUrl(url, connection.getHeaderField("Location"), release.version());
            } finally {
                connection.disconnect();
            }
        }
    }

    private void copyApk(HttpURLConnection connection, File target, long size, long start,
                         BooleanSupplier continueTransfer) throws IOException {
        long length = connection.getContentLengthLong();
        String encoding = connection.getContentEncoding();
        if ((length >= 0 && length != size) || (encoding != null && !"identity".equalsIgnoreCase(encoding))) {
            throw new IOException("Unexpected GitHub asset response");
        }
        try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(target.toPath())) {
            byte[] buffer = new byte[32 * 1024];
            long received = 0;
            while (true) {
                remainingTimeout(start, continueTransfer);
                int count = input.read(buffer);
                remainingTimeout(start, continueTransfer);
                if (count == -1) break;
                if (count > size - received) throw new IOException("GitHub asset is longer than expected");
                output.write(buffer, 0, count);
                received += count;
            }
            if (received != size) throw new EOFException("GitHub asset is incomplete");
        }
    }

    private URL redirectUrl(URL previous, String location, String version) throws IOException {
        if (location == null) throw new IOException("GitHub asset redirect is missing its location");
        try {
            URI next = previous.toURI().resolve(new URI(location));
            if (!"https".equalsIgnoreCase(next.getScheme()) || next.getHost() == null || next.getUserInfo() != null
                    || (next.getPort() != -1 && next.getPort() != 443) || next.getFragment() != null) {
                throw new IOException("Untrusted GitHub asset redirect");
            }
            URL url = next.toURL();
            String host = next.getHost();
            boolean assetHost = "release-assets.githubusercontent.com".equalsIgnoreCase(host)
                    || "objects.githubusercontent.com".equalsIgnoreCase(host);
            if ((assetHost && next.getRawPath().startsWith(ASSET_PATH) && next.getRawPath().length() > ASSET_PATH.length())
                    || isVersionedAsset(url, version)) {
                return url;
            }
        } catch (IllegalArgumentException | URISyntaxException malformed) {
            throw new IOException("Invalid GitHub asset redirect", malformed);
        }
        throw new IOException("Untrusted GitHub asset redirect");
    }

    private boolean isVersionedAsset(URL url, String number) {
        return number != null && !number.startsWith("v") && version(number) != null
                && (matchesVersionedUrl(url.toExternalForm(), versionedDownloadUrl(number))
                || matchesVersionedUrl(url.toExternalForm(), versionedDownloadUrl("v" + number)));
    }

    private boolean matchesVersionedUrl(String actual, String expected) {
        int prefixLength = projectUrl().length();
        return actual.regionMatches(true, 0, expected, 0, prefixLength)
                && actual.length() == expected.length() && actual.substring(prefixLength).equals(expected.substring(prefixLength));
    }

    private String versionedDownloadUrl(String tag) {
        return releasesUrl() + "/download/" + tag + "/" + APK_ASSET;
    }

    private static boolean validSize(long size) {
        return size > 0 && size <= MAX_APK_BYTES;
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private int remainingTimeout(long start, BooleanSupplier continueTransfer) throws IOException {
        long remaining = DOWNLOAD_LIMIT_NANOS - (clock.getAsLong() - start);
        if (remaining <= 0 || Thread.currentThread().isInterrupted() || !continueTransfer.getAsBoolean()) {
            throw new InterruptedIOException("GitHub asset download canceled or timed out");
        }
        return (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining));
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
