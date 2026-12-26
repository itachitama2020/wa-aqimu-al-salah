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
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class GitHubReleases {
    static final String APK_ASSET = "wa-aqimu-al-salah.apk";
    private static final int TIMEOUT_MS = 20_000;
    private static final int DOWNLOAD_CONNECT_TIMEOUT_MS = 25_000;
    private static final int DOWNLOAD_READ_TIMEOUT_MS = 60_000;
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final long RESPONSE_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(45);
    private static final long MAX_APK_BYTES = 64L * 1024 * 1024;
    private static final long DOWNLOAD_LIMIT_NANOS = TimeUnit.HOURS.toNanos(1);
    private static final int MAX_REDIRECTS = 4;
    private static final String ASSET_PATH = "/github-production-release-asset/";
    private static final Pattern REPOSITORY = Pattern.compile(
            "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}");
    private static final String VERSION_PART = "(0|[1-9][0-9]{0,8})";
    private static final Pattern VERSION = Pattern.compile("v?" + VERSION_PART + "\\." + VERSION_PART + "\\." + VERSION_PART);
    private static final Pattern DIGEST = Pattern.compile("sha256:([0-9a-fA-F]{64})");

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

    record Release(String version, URL downloadUrl, long size, String sha256, Release delta) {
        Release(String version, URL downloadUrl, long size, String sha256) {
            this(version, downloadUrl, size, sha256, null);
        }

        long transferSize() { return delta == null ? size : delta.size(); }

        Release(String version, URL downloadUrl, long size) {
            this(version, downloadUrl, size, null);
        }
    }

    enum Failure { RATE_LIMIT, UNAVAILABLE, RESPONSE, STORAGE, INTEGRITY }

    static final class RequestFailure extends IOException {
        final Failure reason;
        final boolean retryable;

        RequestFailure(Failure reason, boolean retryable) {
            super(reason.name());
            this.reason = reason;
            this.retryable = retryable;
        }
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
            if (status != HttpURLConnection.HTTP_OK) throw failedResponse(connection, status, false);
            long length = connection.getContentLengthLong();
            if (length > MAX_RESPONSE_BYTES) throw new RequestFailure(Failure.RESPONSE, false);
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
                    String digest = asset.isNull("digest") ? "" : asset.optString("digest", "");
                    Matcher sha256 = DIGEST.matcher(digest);
                    if (!digest.isEmpty() && !sha256.matches()) throw new RequestFailure(Failure.RESPONSE, false);
                    Release patch = digest.isEmpty() ? null : findDelta(assets, installed, tag, number, size);
                    return new Release(number, new URL(expectedUrl), size, digest.isEmpty() ? null : sha256.group(1), patch);
                }
            }
            throw new RequestFailure(Failure.UNAVAILABLE, false);
        } catch (JSONException malformed) {
            throw new RequestFailure(Failure.RESPONSE, false);
        }
    }

    private Release findDelta(JSONArray assets, Matcher installed, String tag, String number, long size) throws IOException {
        String name = "from-" + installed.group(1) + "." + installed.group(2) + "." + installed.group(3) + ".aqd";
        String url = releasesUrl() + "/download/" + tag + "/" + name;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null || !name.equals(asset.optString("name"))) continue;
            long bytes = asset.optLong("size");
            Matcher hash = DIGEST.matcher(asset.optString("digest"));
            if (bytes > 4 && bytes < size && hash.matches() && "uploaded".equals(asset.optString("state"))
                    && matchesVersionedUrl(asset.optString("browser_download_url"), url)) {
                return new Release(number, new URL(url), bytes, hash.group(1));
            }
        }
        return null;
    }

    void downloadUpdate(Release release, File base, File target, BooleanSupplier active,
                        LongConsumer progress, LongConsumer fullProgress, Runnable switchToFull) throws IOException {
        Release delta = release.delta();
        if (delta != null) {
            File patch = new File(target.getPath() + ".aqd");
            try {
                Files.deleteIfExists(patch.toPath());
                // Only findDelta constructs the pinned, version-specific patch URL.
                fetch(delta, patch, active, progress);
                try {
                    ApkDelta.apply(base, patch, target, release.size(), active);
                } catch (java.util.zip.ZipException | EOFException invalid) {
                    throw new RequestFailure(Failure.INTEGRITY, false);
                } catch (InterruptedIOException canceled) {
                    throw canceled;
                } catch (IOException storage) {
                    throw new RequestFailure(Failure.STORAGE, false);
                }
                verifyDigest(release, target);
                return;
            } catch (IOException failure) {
                Files.deleteIfExists(target.toPath());
                if (!active.getAsBoolean() || Thread.currentThread().isInterrupted()
                        || !(failure instanceof RequestFailure request)
                        || (request.reason != Failure.INTEGRITY && request.reason != Failure.UNAVAILABLE)) throw failure;
                switchToFull.run();
            } finally {
                Files.deleteIfExists(patch.toPath());
            }
        }
        download(release, target, active, delta == null ? progress : fullProgress);
    }

    // The caller owns the private temporary file and removes it if verification or installation fails.
    void download(Release release, File target) throws IOException {
        download(release, target, () -> true);
    }

    void download(Release release, File target, BooleanSupplier continueTransfer) throws IOException {
        download(release, target, continueTransfer, bytes -> {});
    }

    void download(Release release, File target, BooleanSupplier continueTransfer, LongConsumer progress) throws IOException {
        if (release == null || release.downloadUrl() == null || !validSize(release.size())
                || !isVersionedAsset(release.downloadUrl(), release.version())) {
            throw new IOException("Invalid GitHub update asset");
        }
        fetch(release, target, continueTransfer, progress);
    }

    private void fetch(Release release, File target, BooleanSupplier continueTransfer, LongConsumer progress) throws IOException {
        long start = clock.getAsLong();
        try {
            transfer(release, target, 0, start, continueTransfer, progress);
        } catch (SocketTimeoutException | SocketException | EOFException interrupted) {
            // Reopen the versioned URL for a fresh signed redirect and continue a verified asset.
            retryTransfer(release, target, start, continueTransfer, progress);
        } catch (RequestFailure failure) {
            if (!failure.retryable) throw failure;
            retryTransfer(release, target, start, continueTransfer, progress);
        }
        progress.accept(release.size());
        verifyDigest(release, target);
    }

    private void retryTransfer(Release release, File target, long start, BooleanSupplier continueTransfer, LongConsumer progress) throws IOException {
        long written = release.sha256() != null ? target.length() : 0;
        long offset = written < release.size() ? written : 0;
        transfer(release, target, offset, start, continueTransfer, progress);
    }

    private void transfer(Release release, File target, long offset, long start,
                          BooleanSupplier continueTransfer, LongConsumer progress) throws IOException {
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
                connection.setUseCaches(false);
                if (offset > 0) connection.setRequestProperty("Range", "bytes=" + offset + "-");
                int status = connection.getResponseCode();
                remainingTimeout(start, continueTransfer);
                if (status == HttpURLConnection.HTTP_OK) {
                    copyApk(connection, target, 0, release.size(), start, continueTransfer, progress);
                    return;
                }
                if (status == HttpURLConnection.HTTP_PARTIAL && offset > 0) {
                    String expected = "bytes " + offset + "-" + (release.size() - 1) + "/" + release.size();
                    if (!expected.equals(connection.getHeaderField("Content-Range"))) {
                        throw new RequestFailure(Failure.RESPONSE, false);
                    }
                    copyApk(connection, target, offset, release.size(), start, continueTransfer, progress);
                    return;
                }
                if (!isRedirect(status)) throw failedResponse(connection, status, redirects > 0);
                if (redirects == MAX_REDIRECTS) throw new RequestFailure(Failure.RESPONSE, false);
                url = redirectUrl(url, connection.getHeaderField("Location"), release.version());
            } finally {
                connection.disconnect();
            }
        }
    }

    private void copyApk(HttpURLConnection connection, File target, long offset, long size, long start,
                         BooleanSupplier continueTransfer, LongConsumer progress) throws IOException {
        long length = connection.getContentLengthLong();
        String encoding = connection.getContentEncoding();
        if (length > size - offset || (encoding != null && !"identity".equalsIgnoreCase(encoding))) {
            throw new RequestFailure(Failure.RESPONSE, false);
        }
        if (length >= 0 && length < size - offset) throw new EOFException();
        try (InputStream input = connection.getInputStream(); OutputStream output = apkOutput(target, offset)) {
            byte[] buffer = new byte[32 * 1024];
            long received = offset;
            progress.accept(received);
            while (true) {
                remainingTimeout(start, continueTransfer);
                int count = input.read(buffer);
                remainingTimeout(start, continueTransfer);
                if (count == -1) break;
                if (count > size - received) throw new RequestFailure(Failure.RESPONSE, false);
                try {
                    output.write(buffer, 0, count);
                } catch (IOException unavailable) {
                    throw new RequestFailure(Failure.STORAGE, false);
                }
                received += count;
                if (received < size) progress.accept(received);
            }
            if (received != size) throw new EOFException("GitHub asset is incomplete");
        }
    }

    private static OutputStream apkOutput(File target, long offset) throws IOException {
        try {
            return offset == 0 ? Files.newOutputStream(target.toPath())
                    : Files.newOutputStream(target.toPath(), StandardOpenOption.APPEND);
        } catch (IOException unavailable) {
            throw new RequestFailure(Failure.STORAGE, false);
        }
    }

    private static void verifyDigest(Release release, File target) throws IOException {
        if (release.sha256() == null) return;
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
        try (InputStream input = Files.newInputStream(target.toPath())) {
            byte[] buffer = new byte[32 * 1024];
            for (int count; (count = input.read(buffer)) != -1;) digest.update(buffer, 0, count);
        } catch (IOException unavailable) {
            throw new RequestFailure(Failure.STORAGE, false);
        }
        StringBuilder actual = new StringBuilder(64);
        for (byte value : digest.digest()) {
            actual.append(Character.forDigit((value >> 4) & 15, 16)).append(Character.forDigit(value & 15, 16));
        }
        if (!release.sha256().equalsIgnoreCase(actual.toString())) {
            throw new RequestFailure(Failure.INTEGRITY, false);
        }
    }

    private static RequestFailure failedResponse(HttpURLConnection connection, int status, boolean redirected) {
        if (status == 429 || (status == 403
                && ("0".equals(connection.getHeaderField("X-RateLimit-Remaining"))
                || connection.getHeaderField("Retry-After") != null))) {
            return new RequestFailure(Failure.RATE_LIMIT, false);
        }
        if (status == 403 || status == 404 || status == 410) {
            return new RequestFailure(Failure.UNAVAILABLE, redirected);
        }
        return new RequestFailure(Failure.RESPONSE, status == 408 || (status >= 500 && status <= 599));
    }

    private URL redirectUrl(URL previous, String location, String version) throws IOException {
        if (location == null) throw new RequestFailure(Failure.RESPONSE, false);
        try {
            URI next = previous.toURI().resolve(new URI(location));
            if (!"https".equalsIgnoreCase(next.getScheme()) || next.getHost() == null || next.getUserInfo() != null
                    || (next.getPort() != -1 && next.getPort() != 443) || next.getFragment() != null) {
                throw new RequestFailure(Failure.RESPONSE, false);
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
            throw new RequestFailure(Failure.RESPONSE, false);
        }
        throw new RequestFailure(Failure.RESPONSE, false);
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
            if (System.nanoTime() - start > RESPONSE_LIMIT_NANOS) throw new SocketTimeoutException();
            if (count > MAX_RESPONSE_BYTES - bytes.size()) throw new RequestFailure(Failure.RESPONSE, false);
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
        // The first public series starts at 0.0.1. Never offer an archived
        // pre-reset 1.0.x build to a 0.x device, even if GitHub changes "latest".
        if (second.group(1).equals("0") && first.group(1).equals("1")
                && first.group(2).equals("0") && Integer.parseInt(first.group(3)) <= 69) return -1;
        for (int component = 1; component <= 3; component++) {
            int comparison = Integer.compare(Integer.parseInt(first.group(component)), Integer.parseInt(second.group(component)));
            if (comparison != 0) return comparison;
        }
        return 0;
    }
}
