package com.awqat.masjid;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** One private backup per deployment. Only a derived request key is provisioned to Apps Script. */
final class ScriptDriveStorage implements DriveCloudStorage {
    private static final String ID = "awqat-script-v1";
    private static final int LIMIT = 4 * 1024 * 1024;
    private static final int IV = 12;
    private static final int TAG = 16;
    private static final Pattern ENDPOINT = Pattern.compile("https://script[.]google[.]com/macros/s/[A-Za-z0-9_-]{20,256}/exec");
    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] auth;
    private final SecretKeySpec encryption;
    private final String account;
    private final ScriptTransport transport;

    ScriptDriveStorage(String webAppUrl, byte[] master) {
        this(webAppUrl, master, new ScriptTransport(webAppUrl, url -> (java.net.HttpURLConnection) url.openConnection()));
    }

    ScriptDriveStorage(String webAppUrl, byte[] master, ScriptTransport transport) {
        if (!validEndpoint(webAppUrl)) throw new IllegalArgumentException("Invalid Apps Script deployment");
        this.transport = transport;
        auth = authKey(master);
        encryption = new SecretKeySpec(hmac(master, "awqat-script-aes-v1"), "AES");
        account = "script-" + hex(hmac(master, "awqat-script-id-v1/" + webAppUrl));
    }

    static boolean validEndpoint(String url) {
        return url != null && ENDPOINT.matcher(url).matches();
    }

    static String authKeyHex(byte[] master) {
        return hex(authKey(master));
    }

    private static byte[] authKey(byte[] master) {
        if (master == null || master.length != 32) throw new IllegalArgumentException("Expected a 32-byte backup key");
        return hmac(master, "awqat-script-auth-v1");
    }

    private static byte[] hmac(byte[] key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("HMAC unavailable", unavailable);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) value.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return value.toString();
    }

    @Override public String accountId() { return account; }
    @Override public String newId() { return ID; }

    @Override public DriveAppData.Record find() throws IOException {
        Envelope response = exchange("", null);
        if (response == null) return null;
        // Verify the remote record before offering restore or permitting an overwrite.
        Arrays.fill(open(response), (byte) 0);
        return response.record;
    }

    @Override public DriveAppData.Record get(String id) throws IOException {
        checkId(id);
        return find();
    }

    private static void checkId(String id) throws IOException {
        if (!ID.equals(id)) throw new DriveAppData.ConflictException();
    }

    @Override public void download(DriveAppData.Record record, File destination) throws IOException {
        checkId(record.id);
        Envelope response = exchange("", null);
        if (response == null || !response.matches(record)) throw new DriveAppData.ConflictException();
        byte[] clear = open(response);
        try {
            Files.write(destination.toPath(), clear);
        } finally {
            Arrays.fill(clear, (byte) 0);
        }
    }

    @Override public DriveAppData.Record create(String id, File archive, BackupArchive.Header header) throws IOException {
        checkId(id);
        return upload("", archive, header);
    }

    @Override public DriveAppData.Record write(DriveAppData.Record existing, File archive, BackupArchive.Header header) throws IOException {
        checkId(existing.id);
        return upload(existing.revision, archive, header);
    }

    private DriveAppData.Record upload(String expected, File archive, BackupArchive.Header header) throws IOException {
        if (!archive.isFile() || archive.length() <= 0) throw invalid();
        if (archive.length() > LIMIT) throw new Failure(R.string.script_storage_limit);
        byte[] clear = Files.readAllBytes(archive.toPath());
        try {
            var record = new DriveAppData.Record(ID, header.revision, header.savedAt, clear.length, header.revision);
            byte[] iv = new byte[IV];
            RANDOM.nextBytes(iv);
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, iv, record).doFinal(clear);
            String encoded = Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV + encrypted.length)
                    .put(iv).put(encrypted).array());
            Envelope result = exchange(expected, new Envelope(record, encoded));
            if (result == null || !result.matches(record) || !encoded.equals(result.data)) throw invalid();
            return record;
        } catch (GeneralSecurityException unavailable) {
            throw invalid();
        } finally {
            Arrays.fill(clear, (byte) 0);
        }
    }

    private Cipher cipher(int mode, byte[] iv, DriveAppData.Record metadata) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, encryption, new GCMParameterSpec(TAG * 8, iv));
        String aad = ID + "/" + metadata.revision + "/" + metadata.savedAt + "/" + metadata.size;
        cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private byte[] open(Envelope envelope) throws IOException {
        DriveAppData.Record record = envelope.record;
        byte[] clear = null;
        try {
            byte[] packed = Base64.getDecoder().decode(envelope.data);
            if (packed.length != record.size + IV + TAG) throw invalid();
            clear = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(packed, IV), record)
                    .doFinal(packed, IV, packed.length - IV);
            BackupArchive.Header header = BackupArchive.readHeader(new ByteArrayInputStream(clear));
            if (!header.revision.equals(record.revision) || header.savedAt != record.savedAt) throw invalid();
            return clear;
        } catch (GeneralSecurityException | IllegalArgumentException | IOException invalidArchive) {
            if (clear != null) Arrays.fill(clear, (byte) 0);
            throw invalid();
        }
    }

    private Envelope exchange(String expected, Envelope upload) throws IOException {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        try {
            String body = new JSONObject().put("op", upload == null ? "get" : "set")
                    .put("ts", System.currentTimeMillis()).put("nonce", nonce).put("expected", expected)
                    .put("record", upload == null ? JSONObject.NULL : upload.json()).toString();
            String request = new JSONObject().put("body", body).put("mac", hex(hmac(auth, body))).toString();
            JSONObject response = new JSONObject(transport.post(request));
            if (!Boolean.TRUE.equals(response.opt("ok"))) {
                throw switch (response.optString("error")) {
                    case "auth" -> new Failure(R.string.script_storage_auth);
                    case "conflict" -> new DriveAppData.ConflictException();
                    case "limit" -> new Failure(R.string.script_storage_limit);
                    case "failed" -> new IOException("Apps Script unavailable");
                    default -> invalid();
                };
            }
            if (!nonce.equals(response.opt("nonce")) || !response.has("record")) throw invalid();
            if (response.isNull("record")) {
                verifyReply(response, nonce, "");
                return null;
            }
            JSONObject payload = response.getJSONObject("record");
            String revision = payload.getString("revision");
            if (revision.length() != 36) throw invalid();
            verifyReply(response, nonce, revision);
            long savedAt = payload.getLong("savedAt");
            long size = payload.getLong("size");
            String data = payload.getString("data");
            if (!revision.equals(UUID.fromString(revision).toString()) || savedAt <= 0 || size <= 0 || size > LIMIT
                    || data.length() != ((size + IV + TAG + 2) / 3) * 4) throw invalid();
            return new Envelope(new DriveAppData.Record(ID, revision, savedAt, size, revision), data);
        } catch (JSONException | IllegalArgumentException malformed) {
            throw invalid();
        }
    }

    // The URL is entered by the user. Echoing the request alone cannot prove the endpoint owns the key.
    private void verifyReply(JSONObject response, String nonce, String revision) throws IOException {
        String tag = response.optString("responseTag", "");
        if (tag.length() != 64 || !MessageDigest.isEqual(
                hex(hmac(auth, "reply/" + nonce + "/" + revision)).getBytes(StandardCharsets.US_ASCII),
                tag.getBytes(StandardCharsets.US_ASCII))) {
            throw new Failure(R.string.script_storage_auth);
        }
    }

    private record Envelope(DriveAppData.Record record, String data) {
        JSONObject json() throws JSONException {
            return new JSONObject().put("revision", record.revision).put("savedAt", record.savedAt)
                    .put("size", record.size).put("data", data);
        }

        boolean matches(DriveAppData.Record expected) {
            return record.revision.equals(expected.revision) && record.savedAt == expected.savedAt && record.size == expected.size;
        }
    }

    static Failure invalid() { return new Failure(R.string.script_storage_invalid); }

    static final class Failure extends IOException {
        final int message;
        Failure(int message) {
            super("Private backup request rejected");
            this.message = message;
        }
    }
}
