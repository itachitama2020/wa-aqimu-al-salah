package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class DriveAppDataTest {
    private static final String FILE_ID = "1aBc_oP-rS";
    private static final String REVISION = "12345678-abcd-1234-abcd-123456789abc";
    private static final long SAVED_AT = 1_796_607_241_101L;
    private static final BackupArchive.Header HEADER = new BackupArchive.Header(REVISION, SAVED_AT);

    @Test public void distinguishesDriveServiceQuotaAndTransientErrorsFromPermissionFailure() throws Exception {
        var disabled = new JSONObject("{\"error\":{\"errors\":[{\"reason\":\"forbidden\"}],"
                + "\"details\":[{\"reason\":\"SERVICE_DISABLED\"}]}}");
        assertEquals(R.string.backup_drive_configuration,
                new DriveAppData.HttpException(403, DriveAppData.errorReason(disabled)).backupMessage());
        assertEquals(R.string.backup_drive_quota, new DriveAppData.HttpException(403, "storageQuotaExceeded").backupMessage());
        assertEquals(R.string.backup_drive_network, new DriveAppData.HttpException(403, "userRateLimitExceeded").backupMessage());
        assertEquals(R.string.backup_drive_session_expired, new DriveAppData.HttpException(401).backupMessage());
        var rejected = new JSONObject("{\"error\":{\"details\":[{\"reason\":\"ACCESS_TOKEN_SCOPE_INSUFFICIENT\"}]}}");
        var missingScope = new DriveAppData.HttpException(403, DriveAppData.errorReason(rejected));
        assertEquals(R.string.backup_drive_scope_required, missingScope.backupMessage());
        assertTrue(missingScope.rejectedToken());
        var restricted = new DriveAppData.HttpException(403, "domainPolicy");
        assertEquals(R.string.backup_drive_account_policy, restricted.backupMessage());
        assertFalse(restricted.rejectedToken());
    }

    @Test public void acceptsEitherAppDataScopeAndRejectsUnrelatedScopes() {
        assertTrue(DriveAuthorization.grantsAppData(java.util.List.of(DriveAuthorization.APP_DATA_SCOPE)));
        assertTrue(DriveAuthorization.grantsAppData(java.util.List.of("https://www.googleapis.com/auth/drive.appfolder")));
        assertFalse(DriveAuthorization.grantsAppData(java.util.List.of("https://www.googleapis.com/auth/drive.file")));
        assertFalse(DriveAuthorization.grantsAppData(java.util.List.of()));
    }

    @Test public void driveProfileAcceptsNoOtherPhotoHostAndKeepsTheVerifiedAccountId() throws Exception {
        var user = new JSONObject().put("permissionId", "device-linked-id").put("displayName", "Google User")
                .put("emailAddress", "user@example.test").put("photoLink", "https://lh3.googleusercontent.com/test");
        var profile = DriveAppData.readProfile(new JSONObject().put("user", user));
        assertEquals("device-linked-id", profile.id());
        assertEquals("Google User", profile.displayName());
        assertNotNull(DriveProfile.avatarAddress(profile.imageUrl()));
        assertNull(DriveProfile.avatarAddress("https://lh3.googleusercontent.com.example/avatar"));
        assertNull(DriveProfile.avatarAddress("http://lh3.googleusercontent.com/avatar"));
        assertNull(DriveProfile.avatarAddress("https://example@lh3.googleusercontent.com/avatar"));
    }

    @Test public void createsPrivatelyWithPregeneratedIdAndUpdatesOnlyBackupMetadata() throws Exception {
        JSONObject create = DriveAppData.metadata(FILE_ID, HEADER, true);
        assertEquals(FILE_ID, create.getString("id"));
        assertEquals("wa-aqimu-al-salah-backup.zip", create.getString("name"));
        assertEquals("application/zip", create.getString("mimeType"));
        assertEquals("appDataFolder", create.getJSONArray("parents").getString(0));
        JSONObject update = DriveAppData.metadata(FILE_ID, HEADER, false);
        assertEquals(REVISION, update.getJSONObject("appProperties").getString("revision"));
        assertEquals(Long.toString(SAVED_AT), update.getJSONObject("appProperties").getString("savedAt"));
        assertFalse(update.has("id"));
        assertFalse(update.has("parents"));
    }

    @Test public void emptyDriveThenFirstSaveUseThePrivateSpaceAndWholePropertiesMap() throws Exception {
        var replies = new ArrayDeque<String>();
        replies.add("{}");
        replies.add(new JSONObject().put("ids", new JSONArray().put(FILE_ID)).toString());
        replies.add(recordJson().put("size", "3").toString());
        var requests = new java.util.ArrayList<FixtureConnection>();
        DriveAppData drive = new DriveAppData("test-token", url -> {
            FixtureConnection request = new FixtureConnection(url, replies.removeFirst());
            requests.add(request);
            return request;
        });
        assertNull(drive.find());
        assertEquals(FILE_ID, drive.newId());
        var staged = Files.createTempFile("awqat-drive-test", ".zip");
        try {
            Files.write(staged, new byte[]{1, 2, 3});
            assertEquals(FILE_ID, drive.create(FILE_ID, staged.toFile(), HEADER).id);
        } finally {
            Files.deleteIfExists(staged);
        }
        String search = android.net.Uri.decode(requests.get(0).getURL().getQuery());
        assertTrue(search.contains("spaces=appDataFolder"));
        assertTrue(search.contains("files(id,name,mimeType,spaces,size,version,appProperties)"));
        assertFalse(search.contains("appProperties("));
        FixtureConnection upload = requests.get(2);
        assertEquals("POST", upload.getRequestMethod());
        assertEquals("Bearer test-token", upload.getRequestProperty("Authorization"));
        assertTrue(upload.getRequestProperty("Content-Type").startsWith("multipart/related"));
        assertTrue(upload.written.toString("UTF-8").contains("\"parents\":[\"appDataFolder\"]"));
    }

    private static final class FixtureConnection extends HttpURLConnection {
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        private final byte[] body;

        FixtureConnection(URL url, String body) {
            super(url);
            this.body = body.getBytes(StandardCharsets.UTF_8);
        }

        @Override public int getResponseCode() { return HTTP_OK; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(body); }
        @Override public OutputStream getOutputStream() { return written; }
        @Override public void connect() {}
        @Override public void disconnect() {}
        @Override public boolean usingProxy() { return false; }
    }

    @Test public void validatesLookupMetadataBeforeAnyBackupCanBeDownloaded() throws Exception {
        JSONObject record = recordJson();
        DriveAppData.Record parsed = DriveAppData.record(record);
        assertEquals(FILE_ID, parsed.id);
        assertEquals(REVISION, parsed.revision);
        assertEquals(SAVED_AT, parsed.savedAt);
        assertEquals(2048, parsed.size);
        assertEquals("25", parsed.version);

        assertThrows(IOException.class, () -> DriveAppData.record(record.put("size", BackupArchive.FILE_LIMIT + 1)));
        record.put("size", "2048");
        assertThrows(IOException.class, () -> DriveAppData.record(record.put("spaces", new JSONArray().put("drive"))));
        record.put("spaces", new JSONArray().put("appDataFolder"));
        assertThrows(IOException.class, () -> DriveAppData.record(record.put("appProperties", new JSONObject())));
        record.put("appProperties", DriveAppData.metadata(FILE_ID, HEADER, false).getJSONObject("appProperties"));
        assertThrows(IOException.class, () -> DriveAppData.record(record.put("mimeType", "text/plain")));
    }

    @Test public void rejectsTokensWithHeaderCharactersAndFileIdWithPathCharactersBeforeNetwork() {
        assertThrows(IllegalArgumentException.class, () -> new DriveAppData("fake\r\nX-Other: fake"));
        DriveAppData drive = new DriveAppData("fake.private-token");
        assertThrows(IOException.class, () -> drive.get("../files"));
        assertThrows(IOException.class, () -> drive.get("file?alt=media"));
        assertThrows(IOException.class, () -> drive.get("%2F.."));
    }

    @Test public void resumableSessionAcceptsOnlyTheExpectedDriveHttpsUploadEndpoint() throws Exception {
        String path = "/upload/drive/v3/files/" + FILE_ID;
        String query = "?uploadType=resumable&upload_id=abc_DEF-120";
        assertEquals(path + query, DriveAppData.sessionPath("https://www.googleapis.com" + path + query, path));
        assertThrows(IOException.class, () -> DriveAppData.sessionPath("http://www.googleapis.com" + path + query, path));
        assertThrows(IOException.class, () -> DriveAppData.sessionPath("https://www.googleapis.com.example" + path + query, path));
        assertThrows(IOException.class, () -> DriveAppData.sessionPath("https://attacker@www.googleapis.com" + path + query, path));
        assertThrows(IOException.class, () -> DriveAppData.sessionPath("https://www.googleapis.com/upload/drive/v3/files/other" + query, path));
        assertThrows(IOException.class, () -> DriveAppData.sessionPath("https://www.googleapis.com" + path + "?upload_id=bad%0Avalue", path));
    }

    private JSONObject recordJson() throws Exception {
        return DriveAppData.metadata(FILE_ID, HEADER, true).put("spaces", new JSONArray().put("appDataFolder"))
                .put("size", "2048").put("version", "25");
    }
}
