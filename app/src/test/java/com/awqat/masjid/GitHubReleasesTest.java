package com.awqat.masjid;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class GitHubReleasesTest {
    @Test public void firstStableSeriesUsesFullNumbersAndIgnoresArchivedBuilds() throws Exception {
        assertEquals(DisplayFormat.digits("0.0.1"), DisplayFormat.releaseLabel("0.0.1"));
        assertNull(releases.parseLatestVersion(complete("v1.0.69").toString(), "0.0.1"));
        assertNull(releases.parseLatestVersion(complete("v0.0.1").toString(), "0.0.1"));
        assertEquals("0.0.2", releases.parseLatestVersion(complete("v0.0.2").toString(), "0.0.1"));
    }
    @Test public void publicReleaseNumbersRestartAtZeroOnlyForTheNewSeries() {
        assertEquals(DisplayFormat.digits(0), DisplayFormat.releaseLabel("1.0.67"));
        assertEquals(DisplayFormat.digits(1), DisplayFormat.releaseLabel("1.0.68"));
        assertEquals(DisplayFormat.digits("1.0.66"), DisplayFormat.releaseLabel("1.0.66"));
        assertEquals(DisplayFormat.digits("2.0.0"), DisplayFormat.releaseLabel("2.0.0"));
    }
    @Rule public TemporaryFolder files = new TemporaryFolder();

    private final GitHubReleases releases = new GitHubReleases("Owner/wa-aqimu-al-salah");

    @Test public void canonicalUrlsUseOnlyTheConfiguredRepositoryAndAsset() {
        assertEquals("https://github.com/Owner/wa-aqimu-al-salah", releases.projectUrl());
        assertEquals(releases.projectUrl() + "/releases", releases.releasesUrl());
        assertEquals(releases.releasesUrl() + "/latest/download/wa-aqimu-al-salah.apk", releases.latestDownloadUrl());
        assertTrue(GitHubReleases.isValidRepository("owner-2/example_repo.v2"));
        for (String invalid : new String[]{"", "owner", "owner/..", "owner/project/other", "owner/project?x=1", "owner/project#foo",
                "owner/project.git", "other.example@host/project", "https://github.com/owner/project", "owner/a%2Fb", "-owner/project"}) {
            assertFalse(invalid, GitHubReleases.isValidRepository(invalid));
            assertThrows(IllegalArgumentException.class, () -> new GitHubReleases(invalid));
        }
    }

    @Test public void versionsCompareByNumericComponentAndRejectUnrecognizedVersions() throws Exception {
        assertEquals("1.10.0", releases.parseLatestVersion(complete("v1.10.0").toString(), "1.9.9"));
        assertEquals("2.0.0", releases.parseLatestVersion(complete("2.0.0").toString(), "v1.99.999"));
        assertNull(releases.parseLatestVersion(complete("v1.10.0").toString(), "1.10.0"));
        assertNull(releases.parseLatestVersion(complete("v1.9.9").toString(), "1.10.0"));
        assertNull(releases.parseLatestVersion(complete("v2.0.0-beta.1").toString(), "1.9.9"));
        assertNull(releases.parseLatestVersion(complete("v9999999999.1.1").toString(), "1.9.9"));
        assertThrows(IOException.class, () -> releases.parseLatestVersion(complete("v2.0.0").toString(), "1..9"));
    }

    @Test public void onlyPublishedStableReleasesWithACompleteCanonicalApkAreAvailable() throws Exception {
        JSONObject complete = complete("v2.0.0");
        assertNull(releases.parseLatestVersion(complete.put("draft", true).toString(), "1.0.0"));
        complete.put("draft", false).put("prerelease", true);
        assertNull(releases.parseLatestVersion(complete.toString(), "1.0.0"));
        complete.put("prerelease", false);
        JSONObject apk = complete.getJSONArray("assets").getJSONObject(0);
        apk.put("browser_download_url", "https://github.com/OWNER/wa-aqimu-al-salah/releases/download/v2.0.0/" + GitHubReleases.APK_ASSET);
        assertEquals("2.0.0", releases.parseLatestVersion(complete.toString(), "1.0.0"));
        apk.put("browser_download_url", "https://example.org/wa-aqimu-al-salah.apk");
        assertUnavailable(complete);
        apk.put("browser_download_url", releases.releasesUrl() + "/download/v2.0.0/" + GitHubReleases.APK_ASSET);
        apk.put("state", "starter");
        assertUnavailable(complete);
        apk.put("state", "uploaded").put("size", 0);
        assertUnavailable(complete);
        complete.put("assets", new JSONArray());
        assertUnavailable(complete);
        assertThrows(IOException.class, () -> releases.parseLatestVersion("{}", "1.0.0"));
    }

    @Test public void refusesOversizedMetadata() throws Exception {
        byte[] regular = "{\"name\":\"وَأَقِيمُوا الصَّلَاةَ\"}".getBytes(StandardCharsets.UTF_8);
        assertEquals("{\"name\":\"وَأَقِيمُوا الصَّلَاةَ\"}", GitHubReleases.readMetadata(new ByteArrayInputStream(regular)));
        assertThrows(IOException.class, () -> GitHubReleases.readMetadata(new ByteArrayInputStream(new byte[256 * 1024 + 1])));
    }

    @Test public void metadataKeepsAnExactVersionedAssetAndRejectsLargeFiles() throws Exception {
        JSONObject body = complete("v2.0.0");
        GitHubReleases.Release release = releases.parseLatestRelease(body.toString(), "1.0.0");
        assertNotNull(release);
        assertEquals("2.0.0", release.version());
        assertEquals(releases.releasesUrl() + "/download/v2.0.0/" + GitHubReleases.APK_ASSET,
                release.downloadUrl().toExternalForm());
        assertEquals(55, release.size());
        JSONObject asset = body.getJSONArray("assets").getJSONObject(0);
        assertNull(release.sha256());
        asset.put("digest", JSONObject.NULL);
        assertNull(releases.parseLatestRelease(body.toString(), "1.0.0").sha256());
        asset.put("digest", "sha256:" + "a".repeat(64));
        assertEquals("a".repeat(64), releases.parseLatestRelease(body.toString(), "1.0.0").sha256());
        asset.put("digest", "sha256:wrong");
        assertEquals(GitHubReleases.Failure.RESPONSE, assertThrows(GitHubReleases.RequestFailure.class,
                () -> releases.parseLatestRelease(body.toString(), "1.0.0")).reason);
        asset.put("size", 64L * 1024 * 1024 + 1);
        assertUnavailable(body);
    }

    @Test public void resumesAnInterruptedPublishedAssetAndVerifiesItsDigest() throws Exception {
        byte[] complete = "hello".getBytes(StandardCharsets.UTF_8);
        var base = release(complete.length);
        var verified = new GitHubReleases.Release(base.version(), base.downloadUrl(), base.size(),
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824");
        var target = files.newFile();
        String edge = "https://release-assets.githubusercontent.com/github-production-release-asset/example";
        List<HttpURLConnection> requests = new ArrayList<>();
        GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
            HttpURLConnection reply = switch (requests.size()) {
                case 0, 2 -> response(url, 302, edge, -1, new byte[0]);
                case 1 -> response(url, 200, null, complete.length, new byte[]{'h', 'e'});
                default -> response(url, 206, "bytes 2-4/5", 3, new byte[]{'l', 'l', 'o'});
            };
            requests.add(reply);
            return reply;
        });
        List<Long> samples = new ArrayList<>();
        client.download(verified, target, () -> true, samples::add);
        assertEquals(java.util.Arrays.asList(0L, 2L, 2L, 5L), samples);
        assertArrayEquals(complete, Files.readAllBytes(target.toPath()));
        assertNull(requests.get(1).getRequestProperty("Range"));
        assertEquals("bytes=2-", requests.get(3).getRequestProperty("Range"));

        var corrupt = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> response(url, 200, null, 5, new byte[5]));
        var mismatch = assertThrows(GitHubReleases.RequestFailure.class, () -> corrupt.download(verified, target));
        assertEquals(GitHubReleases.Failure.INTEGRITY, mismatch.reason);
    }

    @Test public void acceptsACompleteNewBodyWhenTheServerIgnoresRange() throws Exception {
        var base = release(5);
        var verified = new GitHubReleases.Release(base.version(), base.downloadUrl(), base.size(),
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824");
        var target = files.newFile();
        var received = new java.util.concurrent.atomic.AtomicInteger();
        var client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> received.getAndIncrement() == 0
                ? response(url, 200, null, 5, new byte[]{'h', 'e'})
                : response(url, 200, null, 5, "hello".getBytes(StandardCharsets.UTF_8)));
        List<Long> samples = new ArrayList<>();
        client.download(verified, target, () -> true, samples::add);
        assertEquals(java.util.Arrays.asList(0L, 2L, 0L, 5L), samples);
        assertEquals("hello", new String(Files.readAllBytes(target.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(2, received.get());
    }

    @Test public void checksTheErrorForRateLimitsAndRetriesAnExpiredAssetRedirect() throws Exception {
        var throttled = new GitHubReleases("Owner/wa-aqimu-al-salah",
                url -> response(url, 429, null, 0, new byte[0]));
        var failure = assertThrows(GitHubReleases.RequestFailure.class, () -> throttled.latestReleaseAfter("1.0.0"));
        assertEquals(GitHubReleases.Failure.RATE_LIMIT, failure.reason);

        var target = files.newFile();
        var requested = release(5);
        var count = new java.util.concurrent.atomic.AtomicInteger();
        String edge = "https://release-assets.githubusercontent.com/github-production-release-asset/example";
        var refreshed = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> switch (count.getAndIncrement()) {
            case 0, 2 -> response(url, 302, edge, -1, new byte[0]);
            case 1 -> response(url, 403, null, 0, new byte[0]);
            default -> response(url, 200, null, 5, new byte[5]);
        });
        refreshed.download(requested, target);
        assertEquals(4, count.get());
    }

    @Test public void followsTheGitHubAssetRedirectAndWritesTheExactBody() throws Exception {
        byte[] apk = "fake APK".getBytes(StandardCharsets.UTF_8);
        String asset = "https://release-assets.githubusercontent.com/github-production-release-asset/example?signature=example";
        List<String> visited = new ArrayList<>();
        GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
            visited.add(url.toExternalForm());
            return visited.size() == 1 ? response(url, 302, asset, -1, new byte[0])
                    : response(url, 200, null, apk.length, apk);
        });
        GitHubReleases.Release release = release(apk.length);
        File target = files.newFile();

        client.download(release, target);

        assertEquals(List.of(release.downloadUrl().toExternalForm(), asset), visited);
        assertEquals("fake APK", new String(Files.readAllBytes(target.toPath()), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void acceptsAProgressingDownloadAfterTenMinutesButEnforcesTheHourLimit() throws Exception {
        AtomicLong clock = new AtomicLong();
        var target = files.newFile();
        var release = release(20);
        for (int secondsPerRead : new int[]{50, 180}) {
            clock.set(0);
            GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> response(url, 200, null, 20,
                    new InputStream() {
                        int bytesLeft = 20;

                        @Override public int read() {
                            clock.addAndGet(TimeUnit.SECONDS.toNanos(secondsPerRead));
                            return bytesLeft-- > 0 ? 1 : -1;
                        }

                        @Override public int read(byte[] buffer, int offset, int length) {
                            int next = read();
                            if (next == -1) return -1;
                            buffer[offset] = (byte) next;
                            return 1;
                        }
                    }), clock::get);
            if (secondsPerRead == 50) {
                client.download(release, target);
                assertEquals(20, Files.size(target.toPath()));
            } else {
                assertThrows(InterruptedIOException.class, () -> client.download(release, target));
                assertEquals(19, Files.size(target.toPath()));
            }
        }
    }

    @Test public void retriesOneTimedOutTransferUsingTheOriginalVersionedUrl() throws Exception {
        var release = release(5);
        var target = files.newFile();
        List<String> requests = new ArrayList<>();
        for (boolean succeeds : new boolean[]{true, false}) {
            requests.clear();
            GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
                requests.add(url.toExternalForm());
                if (requests.size() == 1 || !succeeds) {
                    return response(url, 200, null, 5, new InputStream() {
                        boolean firstRead = true;

                        @Override public int read() throws IOException {
                            if (!firstRead) throw new SocketTimeoutException();
                            firstRead = false;
                            return 1;
                        }

                        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                            buffer[offset] = (byte) read();
                            return 1;
                        }
                    });
                }
                return response(url, 200, null, 5, new byte[5]);
            });
            if (succeeds) {
                client.download(release, target);
                assertArrayEquals(new byte[5], Files.readAllBytes(target.toPath()));
            } else {
                assertThrows(SocketTimeoutException.class, () -> client.download(release, target));
            }
            String expected = release.downloadUrl().toExternalForm();
            assertEquals(List.of(expected, expected), requests);
        }
    }

    @Test public void refusesUntrustedRedirectsAndNonVersionedStartingUrlsBeforeConnecting() throws Exception {
        GitHubReleases.Release release = release(1);
        File target = files.newFile();
        for (String location : List.of("http://release-assets.githubusercontent.com/github-production-release-asset/1",
                "https://release-assets.githubusercontent.com.evil.test/github-production-release-asset/1",
                "https://other@release-assets.githubusercontent.com/github-production-release-asset/1",
                "https://release-assets.githubusercontent.com:123/github-production-release-asset/1",
                "https://release-assets.githubusercontent.com/wrong/path",
                releases.latestDownloadUrl())) {
            List<String> visited = new ArrayList<>();
            GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
                visited.add(url.toExternalForm());
                return response(url, 302, location, -1, new byte[0]);
            });
            assertThrows(location, IOException.class, () -> client.download(release, target));
            assertEquals(List.of(release.downloadUrl().toExternalForm()), visited);
        }
        var badRelease = new GitHubReleases.Release(release.version(), new URL(releases.latestDownloadUrl()), 1);
        GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
            throw new AssertionError("Unexpected connection to " + url);
        });
        assertThrows(IOException.class, () -> client.download(badRelease, target));
    }

    @Test public void rejectsTruncationOversizedBodiesAndRedirectLoops() throws Exception {
        GitHubReleases.Release release = release(5);
        File target = files.newFile();
        for (byte[] invalid : List.of(new byte[4], new byte[6])) {
            GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah",
                    url -> response(url, 200, null, -1, invalid));
            assertThrows(IOException.class, () -> client.download(release, target));
        }
        List<URL> redirects = new ArrayList<>();
        GitHubReleases looping = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
            redirects.add(url);
            return response(url, 302, release.downloadUrl().toExternalForm(), -1, new byte[0]);
        });
        assertThrows(IOException.class, () -> looping.download(release, target));
        assertEquals(5, redirects.size());
    }

    @Test public void canceledTransferSkipsTheConnectionAndDiscardsTheCurrentChunk() throws Exception {
        GitHubReleases.Release release = release(5);
        File target = files.newFile();
        AtomicBoolean active = new AtomicBoolean(false);
        List<URL> visited = new ArrayList<>();
        GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
            visited.add(url);
            return response(url, 200, null, 5, new ByteArrayInputStream(new byte[5]) {
                @Override public synchronized int read(byte[] bytes, int offset, int count) {
                    int result = super.read(bytes, offset, count);
                    active.set(false);
                    return result;
                }
            });
        });

        assertThrows(InterruptedIOException.class, () -> client.download(release, target, active::get));
        assertTrue(visited.isEmpty());
        active.set(true);
        assertThrows(InterruptedIOException.class, () -> client.download(release, target, active::get));
        assertEquals(1, visited.size());
        assertEquals(0, Files.size(target.toPath()));
    }

    private GitHubReleases.Release release(long size) throws Exception {
        JSONObject body = complete("v2.0.0");
        body.getJSONArray("assets").getJSONObject(0).put("size", size);
        return releases.parseLatestRelease(body.toString(), "1.0.0");
    }

    private void assertUnavailable(JSONObject release) {
        var failure = assertThrows(GitHubReleases.RequestFailure.class,
                () -> releases.parseLatestVersion(release.toString(), "1.0.0"));
        assertEquals(GitHubReleases.Failure.UNAVAILABLE, failure.reason);
    }

    private static HttpURLConnection response(URL url, int status, String location, long size, byte[] bytes) {
        return response(url, status, location, size, new ByteArrayInputStream(bytes));
    }

    private static HttpURLConnection response(URL url, int status, String location, long size, InputStream input) {
        return new HttpURLConnection(url) {
            @Override public void connect() {}
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public int getResponseCode() { return status; }
            @Override public String getHeaderField(String name) {
                if (status == 206) return "Content-Range".equals(name) ? location : null;
                return "Location".equals(name) ? location : null;
            }
            @Override public long getContentLengthLong() { return size; }
            @Override public InputStream getInputStream() { return input; }
        };
    }

    private String digest(byte[] data) throws Exception {
        return "sha256:" + String.format("%064x", new java.math.BigInteger(1,
                java.security.MessageDigest.getInstance("SHA-256").digest(data)));
    }

    @Test public void incrementalDownloadMatchesInstalledVersionAndChecksRebuiltApk() throws Exception {
        byte[] apk = new byte[55];
        apk[54] = 7;
        byte[] patch = java.nio.ByteBuffer.allocate(17).putInt(0x41514431).putInt(-54)
                .putInt(0).putInt(1).put((byte) 7).array();
        JSONObject metadata = complete("v1.0.2");
        JSONArray assets = metadata.getJSONArray("assets");
        assets.getJSONObject(0).put("digest", digest(apk));
        JSONObject part = new JSONObject().put("name", "from-1.0.1.aqd").put("state", "uploaded")
                .put("browser_download_url", releases.releasesUrl() + "/download/v1.0.2/from-1.0.1.aqd")
                .put("digest", digest(patch)).put("size", patch.length);
        assets.put(part);
        assertNull(releases.parseLatestRelease(metadata.toString(), "1.0.0").delta());
        GitHubReleases.Release release = releases.parseLatestRelease(metadata.toString(), "1.0.1");
        assertEquals(17, release.transferSize());
        List<URL> visits = new ArrayList<>();
        GitHubReleases client = new GitHubReleases("Owner/wa-aqimu-al-salah", url -> {
            visits.add(url);
            byte[] body = url.getPath().endsWith(".aqd") ? patch : apk;
            return response(url, 200, null, body.length, body);
        });
        File base = files.newFile(), target = files.newFile();
        Files.write(base.toPath(), new byte[54]);
        AtomicBoolean fallback = new AtomicBoolean();
        client.downloadUpdate(release, base, target, () -> true, b -> {}, b -> {}, () -> fallback.set(true));
        assertArrayEquals(apk, Files.readAllBytes(target.toPath()));
        assertEquals(1, visits.size());
        assertFalse(fallback.get());
        byte[] wrong = new byte[54];
        wrong[2] = 9;
        Files.write(base.toPath(), wrong);
        client.downloadUpdate(release, base, target, () -> true, b -> {}, b -> {}, () -> fallback.set(true));
        assertTrue(fallback.get());
        assertEquals(3, visits.size());
        assertArrayEquals(apk, Files.readAllBytes(target.toPath()));
        assertFalse(new File(target + ".aqd").exists());
        assertThrows(IOException.class, () -> client.downloadUpdate(release, base, target,
                () -> false, b -> {}, b -> {}, () -> org.junit.Assert.fail()));
        assertEquals(3, visits.size());
        GitHubReleases.RequestFailure storage = assertThrows(GitHubReleases.RequestFailure.class,
                () -> client.downloadUpdate(release, new File(files.getRoot(), "absent.apk"), target,
                        () -> true, b -> {}, b -> {}, () -> org.junit.Assert.fail()));
        assertEquals(GitHubReleases.Failure.STORAGE, storage.reason);
        assertEquals(4, visits.size());
        part.put("browser_download_url", "https://example.org/from-1.0.1.aqd");
        assertNull(client.parseLatestRelease(metadata.toString(), "1.0.1").delta());
    }


    private JSONObject complete(String tag) throws Exception {
        JSONObject asset = new JSONObject().put("name", GitHubReleases.APK_ASSET).put("state", "uploaded")
                .put("size", 55).put("browser_download_url", releases.releasesUrl() + "/download/" + tag + "/" + GitHubReleases.APK_ASSET);
        return new JSONObject().put("draft", false).put("prerelease", false).put("tag_name", tag)
                .put("assets", new JSONArray().put(asset));
    }
}
