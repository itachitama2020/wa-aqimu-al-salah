package com.awqat.masjid;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class ScriptDriveStorageTest {
    private static final String URL = "https://script.google.com/macros/s/test-endpoint-abcdefghijk/exec";
    private static final String REDIRECT = "https://script.googleusercontent.com/macros/echo?user_content_key=test";
    private static final byte[] KEY = new byte[32];
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private JSONObject stored;
    private String redirect;
    private boolean replay;
    private boolean echoOnly;
    private int contacts;

    @Test public void pairingAndLoopbackRejectInvalidAddressesAndKeys() {
        assertEquals("c4793c8b7679f5f9af9443ef00710a2f0f3452692ca254c6ac5a6dbc98a12d9a",
                ScriptDriveStorage.authKeyHex(KEY));
        assertTrue(ScriptDriveStorage.validEndpoint(URL));
        assertFalse(ScriptDriveStorage.validEndpoint(URL + "?q=bad"));
        assertFalse(ScriptDriveStorage.validEndpoint(URL.replace("google.com", "google.com@host.invalid")));
        assertFalse(ScriptDriveStorage.validEndpoint(URL.replace("https:", "http:")));
        assertThrows(IllegalArgumentException.class, () -> new ScriptDriveStorage(URL, new byte[16]));
    }

    @Test public void encryptedArchiveRoundTripsAndStaleWritesFail() throws Exception {
        var storage = storage(KEY);
        assertNull(storage.find());
        var header = header();
        File original = archive(header);
        var first = storage.create(storage.newId(), original, header);
        assertFalse(stored.toString().contains(Base64.getEncoder().encodeToString(Files.readAllBytes(original.toPath()))));
        var found = storage.find();
        assertEquals(header.revision, found.revision);
        File destination = folder.newFile();
        storage.download(found, destination);
        assertArrayEquals(Files.readAllBytes(original.toPath()), Files.readAllBytes(destination.toPath()));
        var updated = header();
        storage.write(first, archive(updated), updated);
        assertEquals(updated.revision, storage.find().revision);
        assertThrows(DriveAppData.ConflictException.class, () -> storage.download(found, destination));
        assertThrows(DriveAppData.ConflictException.class, () -> storage.write(first, original, header));
        assertEquals(updated.revision, storage.find().revision);
    }

    @Test public void alteredDataWrongKeysAndReplayedResponsesAreRejected() throws Exception {
        var storage = storage(KEY);
        var header = header();
        storage.create(storage.newId(), archive(header), header);
        byte[] wrong = KEY.clone();
        wrong[0] = 2;
        assertEquals(R.string.script_storage_auth,
                assertThrows(ScriptDriveStorage.Failure.class, () -> storage(wrong).find()).message);
        replay = true;
        assertThrows(IOException.class, storage::find);
        replay = false;
        stored.put("savedAt", header.savedAt + 1);
        assertThrows(IOException.class, storage::find);
        stored.put("savedAt", header.savedAt);
        byte[] data = Base64.getDecoder().decode(stored.getString("data"));
        data[14] ^= 4;
        stored.put("data", Base64.getEncoder().encodeToString(data));
        assertThrows(IOException.class, storage::find);
    }

    @Test public void contentRedirectNeverForwardsRequestOrLeavesAllowedHost() throws Exception {
        redirect = REDIRECT;
        assertNull(storage(KEY).find());
        assertEquals(2, contacts);
        redirect = REDIRECT.replace("googleusercontent.com", "googleusercontent.com.example");
        assertThrows(IOException.class, () -> storage(KEY).find());
        assertEquals(3, contacts);
    }

    @Test public void echoingNonceOrUploadWithoutAValidServerTagCannotConfirmBackup() throws Exception {
        echoOnly = true;
        var storage = storage(KEY);
        assertEquals(R.string.script_storage_auth, assertThrows(ScriptDriveStorage.Failure.class, storage::find).message);
        var header = header();
        assertEquals(R.string.script_storage_auth, assertThrows(ScriptDriveStorage.Failure.class,
                () -> storage.create(storage.newId(), archive(header), header)).message);
        assertEquals(R.string.script_storage_auth, assertThrows(ScriptDriveStorage.Failure.class, storage::find).message);
    }

    @Test public void oversizedArchiveCannotReplaceTheCloudFile() throws Exception {
        var storage = storage(KEY);
        File oversize = folder.newFile();
        try (var file = new java.io.RandomAccessFile(oversize, "rw")) {
            file.setLength(4L * 1024 * 1024 + 1);
        }
        assertEquals(R.string.script_storage_limit, assertThrows(ScriptDriveStorage.Failure.class,
                () -> storage.create(storage.newId(), oversize, header())).message);
        assertEquals(0, contacts);
    }

    private static BackupArchive.Header header() {
        return new BackupArchive.Header(UUID.randomUUID().toString(), System.currentTimeMillis());
    }

    private File archive(BackupArchive.Header header) throws Exception {
        File file = folder.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            zip.putNextEntry(new ZipEntry("backup.json"));
            zip.write(new JSONObject().put("kind", "com.awqat.masjid.backup").put("format", 1)
                    .put("revision", header.revision).put("savedAt", header.savedAt).toString().getBytes(UTF_8));
            zip.closeEntry();
        }
        return file;
    }

    private ScriptDriveStorage storage(byte[] key) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        ScriptTransport transport = new ScriptTransport(URL, url -> {
            contacts++;
            return new HttpURLConnection(url) {
                @Override public void connect() {}
                @Override public boolean usingProxy() { return false; }
                @Override public void disconnect() {}
                @Override public int getResponseCode() {
                    assertFalse(getInstanceFollowRedirects());
                    return redirect != null && method.equals("POST") ? 302 : 200;
                }
                @Override public String getHeaderField(String name) {
                    return "Location".equals(name) ? redirect : null;
                }
                @Override public OutputStream getOutputStream() {
                    assertEquals("POST", method);
                    assertEquals(ScriptDriveStorageTest.URL, url.toString());
                    payload.reset();
                    return payload;
                }
                @Override public InputStream getInputStream() throws IOException {
                    if (redirect != null) {
                        assertEquals("GET", method);
                        assertFalse(getDoOutput());
                    }
                    try {
                        return new ByteArrayInputStream(reply(new JSONObject(payload.toString("UTF-8"))).toString().getBytes(UTF_8));
                    } catch (GeneralSecurityException | JSONException invalid) {
                        throw new IOException(invalid);
                    }
                }
            };
        });
        return new ScriptDriveStorage(URL, key, transport);
    }

    private JSONObject reply(JSONObject request) throws JSONException, GeneralSecurityException {
        String body = request.getString("body");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(KEY, "HmacSHA256"));
        byte[] derived = mac.doFinal("awqat-script-auth-v1".getBytes(UTF_8));
        mac.init(new SecretKeySpec(derived, "HmacSHA256"));
        String expected = String.format("%064x", new java.math.BigInteger(1, mac.doFinal(body.getBytes(UTF_8))));
        if (!expected.equals(request.getString("mac"))) return new JSONObject().put("ok", false).put("error", "auth");
        JSONObject parsed = new JSONObject(body);
        if ("set".equals(parsed.getString("op"))) {
            String current = stored == null ? "" : stored.getString("revision");
            if (!current.equals(parsed.getString("expected"))) return new JSONObject().put("ok", false).put("error", "conflict");
            stored = parsed.getJSONObject("record");
        }
        String nonce = parsed.getString("nonce");
        String challenge = "reply/" + nonce + "/" + (stored == null ? "" : stored.getString("revision"));
        String responseTag = String.format("%064x", new java.math.BigInteger(1, mac.doFinal(challenge.getBytes(UTF_8))));
        return new JSONObject().put("ok", true).put("nonce", replay ? "old" : nonce)
                .put("responseTag", echoOnly ? request.getString("mac") : responseTag)
                .put("record", stored == null ? JSONObject.NULL : stored);
    }
}
