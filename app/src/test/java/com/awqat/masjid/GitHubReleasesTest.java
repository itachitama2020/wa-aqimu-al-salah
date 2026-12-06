package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class GitHubReleasesTest {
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
        assertNull(releases.parseLatestVersion(complete.toString(), "1.0.0"));
        apk.put("browser_download_url", releases.releasesUrl() + "/download/v2.0.0/" + GitHubReleases.APK_ASSET);
        apk.put("state", "starter");
        assertNull(releases.parseLatestVersion(complete.toString(), "1.0.0"));
        apk.put("state", "uploaded").put("size", 0);
        assertNull(releases.parseLatestVersion(complete.toString(), "1.0.0"));
        complete.put("assets", new JSONArray());
        assertNull(releases.parseLatestVersion(complete.toString(), "1.0.0"));
        assertThrows(IOException.class, () -> releases.parseLatestVersion("{}", "1.0.0"));
    }

    @Test public void refusesOversizedMetadata() throws Exception {
        byte[] regular = "{\"name\":\"وَأَقِيمُوا الصَّلَاةَ\"}".getBytes(StandardCharsets.UTF_8);
        assertEquals("{\"name\":\"وَأَقِيمُوا الصَّلَاةَ\"}", GitHubReleases.readMetadata(new ByteArrayInputStream(regular)));
        assertThrows(IOException.class, () -> GitHubReleases.readMetadata(new ByteArrayInputStream(new byte[256 * 1024 + 1])));
    }

    private JSONObject complete(String tag) throws Exception {
        JSONObject asset = new JSONObject().put("name", GitHubReleases.APK_ASSET).put("state", "uploaded")
                .put("size", 55).put("browser_download_url", releases.releasesUrl() + "/download/" + tag + "/" + GitHubReleases.APK_ASSET);
        return new JSONObject().put("draft", false).put("prerelease", false).put("tag_name", tag)
                .put("assets", new JSONArray().put(asset));
    }
}
