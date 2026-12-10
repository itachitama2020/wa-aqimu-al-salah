package com.awqat.masjid;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Private Drive app-data transport. Tokens are used only for the lifetime of a request client. */
final class DriveAppData implements DriveCloudStorage {
    private static final String AUTHORITY = "www.googleapis.com";
    private static final String HOST = "https://" + AUTHORITY;
    private static final String API = "/drive/v3";
    private static final String SPACE = "appDataFolder";
    private static final String NAME = "wa-aqimu-al-salah-backup.zip";
    private static final String ZIP = "application/zip";
    private static final String FIELDS = "id,name,mimeType,spaces,size,version,appProperties";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,256}");
    private static final Pattern REVISION = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final int TIMEOUT_MS = 12_000;
    private static final int JSON_LIMIT = 128 * 1024;
    private static final int PAGE_LIMIT = 8;
    private static final long MULTIPART_LIMIT = 5L * 1024 * 1024;
    private static final long TRANSFER_LIMIT_NANOS = TimeUnit.MINUTES.toNanos(2);

    private final String token;
    private final ConnectionOpener openConnection;

    DriveAppData(String token) {
        this(token, url -> (HttpURLConnection) url.openConnection());
    }

    DriveAppData(String token, ConnectionOpener openConnection) {
        if (token == null || !token.matches("[A-Za-z0-9_+/.=~-]{1,4096}")) {
            throw new IllegalArgumentException("Invalid Drive access token");
        }
        this.token = token;
        this.openConnection = openConnection;
    }

    @Override public String accountId() throws IOException {
        return profile().id();
    }

    @Override public DriveProfile profile() throws IOException {
        JSONObject about = getJson(API + "/about?fields=" + Uri.encode("user(permissionId,displayName,emailAddress,photoLink)"), false);
        return readProfile(about);
    }

    static DriveProfile readProfile(JSONObject about) throws IOException {
        JSONObject user = about.optJSONObject("user");
        if (user == null) throw new IOException("Missing linked Google account");
        return new DriveProfile(validId(user.optString("permissionId", "")),
                user.optString("displayName", "").trim(), user.optString("emailAddress", "").trim(),
                user.optString("photoLink", ""));
    }

    @Override public Record find() throws IOException {
        String query = API + "/files?spaces=" + SPACE + "&q=" + Uri.encode("name = '" + NAME + "'")
                + "&orderBy=modifiedTime%20desc&fields=" + Uri.encode("nextPageToken,files(" + FIELDS + ")")
                + "&pageSize=20";
        String page = "";
        for (int index = 0; index < PAGE_LIMIT; index++) {
            JSONObject result = getJson(query + (page.isEmpty() ? "" : "&pageToken=" + Uri.encode(page)), false);
            JSONArray files = result.optJSONArray("files");
            if (result.has("files") && files == null) throw new IOException("Invalid Drive file list");
            if (files != null && files.length() > 0) return record(files.optJSONObject(0));
            String next = result.optString("nextPageToken");
            if (next.isEmpty()) return null;
            if (next.equals(page) || next.length() > 2048) throw new IOException("Invalid Drive page token");
            page = next;
        }
        throw new IOException("Drive backup discovery limit exceeded");
    }

    @Override public String newId() throws IOException {
        JSONObject result = getJson(API + "/files/generateIds?count=1&type=files&space=" + SPACE, false);
        JSONArray ids = result.optJSONArray("ids");
        if (!SPACE.equals(result.optString("space", SPACE)) || ids == null || ids.length() != 1) {
            throw new IOException("Invalid generated Drive file ID");
        }
        return validId(ids.optString(0));
    }

    @Override public Record get(String id) throws IOException {
        JSONObject object = getJson(API + "/files/" + validId(id) + "?fields=" + Uri.encode(FIELDS), true);
        return object == null ? null : record(object);
    }

    @Override public void download(Record expected, File destination) throws IOException {
        if (expected.size <= 0 || expected.size > BackupArchive.FILE_LIMIT) throw new IOException("Invalid Drive backup size");
        HttpURLConnection connection = connect("GET", API + "/files/" + validId(expected.id) + "?alt=media", ZIP);
        try {
            requireSuccess(connection);
            long contentLength = connection.getContentLengthLong();
            if (contentLength > BackupArchive.FILE_LIMIT) throw new IOException("Drive backup is too large");
            try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(destination.toPath())) {
                if (copy(input, output, expected.size) != expected.size) {
                    throw new IOException("Drive backup is incomplete");
                }
            }
        } finally {
            connection.disconnect();
        }
        try (InputStream input = Files.newInputStream(destination.toPath())) {
            BackupArchive.Header header = BackupArchive.readHeader(input);
            if (!expected.revision.equals(header.revision) || expected.savedAt != header.savedAt) {
                throw new ConflictException();
            }
        }
    }

    @Override public Record create(String id, File archive, BackupArchive.Header header) throws IOException {
        try {
            return upload(validId(id), archive, header, true);
        } catch (HttpException rejected) {
            if (rejected.status != 409) throw rejected;
            Record current = get(id);
            if (current == null || !current.matches(header, archive.length())) throw new ConflictException();
            return current;
        }
    }

    @Override public Record write(Record expected, File archive, BackupArchive.Header header) throws IOException {
        if (expected == null) return create(newId(), archive, header);
        Record current = get(expected.id);
        if (current == null) throw new ConflictException();
        if (current.matches(header, archive.length())) return current;
        // Drive v3 does not document a media-upload precondition. Recheck the current head before writing.
        if (!current.version.equals(expected.version) || !current.revision.equals(expected.revision)) {
            throw new ConflictException();
        }
        return upload(expected.id, archive, header, false);
    }

    private Record upload(String id, File archive, BackupArchive.Header header, boolean create) throws IOException {
        long size = archive.length();
        if (!archive.isFile() || size <= 0 || size > BackupArchive.FILE_LIMIT || header.savedAt <= 0
                || !REVISION.matcher(header.revision).matches()) throw new IOException("Invalid staged Drive backup");
        String path = "/upload" + API + "/files" + (create ? "" : "/" + validId(id));
        String method = create ? "POST" : "PATCH";
        JSONObject metadata = metadata(id, header, create);
        Record saved = size > MULTIPART_LIMIT
                ? uploadResumable(id, method, path, archive, size, metadata)
                : uploadMultipart(method, path, archive, size, metadata);
        if (saved == null || !id.equals(saved.id) || !saved.matches(header, size)) {
            throw new IOException("Drive did not confirm the uploaded backup");
        }
        return saved;
    }

    private Record uploadMultipart(String method, String path, File archive, long size, JSONObject metadata) throws IOException {
        String boundary = "awqat-" + UUID.randomUUID().toString();
        byte[] prefix = ("--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                + metadata + "\r\n--" + boundary + "\r\nContent-Type: " + ZIP + "\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8);
        byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        HttpURLConnection connection = connect(method, path + "?uploadType=multipart&fields=" + Uri.encode(FIELDS), "application/json");
        try {
            uploadBody(connection, "multipart/related; boundary=" + boundary, size + prefix.length + suffix.length);
            try (InputStream input = Files.newInputStream(archive.toPath()); OutputStream output = connection.getOutputStream()) {
                output.write(prefix);
                if (copy(input, output, size) != size) throw new IOException("Staged Drive backup changed");
                output.write(suffix);
            }
            requireSuccess(connection);
            return record(readJson(connection));
        } finally {
            connection.disconnect();
        }
    }

    private Record uploadResumable(String id, String method, String path, File archive, long size, JSONObject metadata)
            throws IOException {
        byte[] data = metadata.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection initial = connect(method, path + "?uploadType=resumable&fields=" + Uri.encode(FIELDS), "application/json");
        String session;
        try {
            initial.setRequestProperty("X-Upload-Content-Type", ZIP);
            initial.setRequestProperty("X-Upload-Content-Length", Long.toString(size));
            uploadBody(initial, "application/json; charset=UTF-8", data.length);
            try (OutputStream output = initial.getOutputStream()) { output.write(data); }
            requireSuccess(initial);
            session = sessionPath(initial.getHeaderField("Location"), path);
        } finally {
            initial.disconnect();
        }

        HttpURLConnection upload = connect("PUT", session, "application/json");
        try {
            uploadBody(upload, ZIP, size);
            try (InputStream input = Files.newInputStream(archive.toPath()); OutputStream output = upload.getOutputStream()) {
                if (copy(input, output, size) != size) throw new IOException("Staged Drive backup changed");
            }
            requireSuccess(upload);
        } finally {
            upload.disconnect();
        }
        return get(id);
    }

    private static void uploadBody(HttpURLConnection connection, String contentType, long length) {
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", contentType);
        connection.setFixedLengthStreamingMode(length);
    }

    static String sessionPath(String location, String expectedPath) throws IOException {
        if (location == null || location.length() > 8192) throw new IOException("Invalid Drive upload session");
        try {
            URI url = new URI(location);
            if (!"https".equals(url.getScheme()) || !AUTHORITY.equals(url.getRawAuthority())
                    || !expectedPath.equals(url.getRawPath()) || url.getRawFragment() != null
                    || url.getRawQuery() == null || url.getRawQuery().isEmpty()) {
                throw new IOException("Invalid Drive upload session");
            }
            String id = Uri.parse(location).getQueryParameter("upload_id");
            if (id == null || !id.matches("[A-Za-z0-9_-]{1,4096}")) throw new IOException("Invalid Drive upload session");
            return expectedPath + "?" + url.getRawQuery();
        } catch (URISyntaxException malformed) {
            throw new IOException("Invalid Drive upload session");
        }
    }

    static JSONObject metadata(String id, BackupArchive.Header header, boolean create) throws IOException {
        try {
            JSONObject properties = new JSONObject().put("revision", header.revision).put("savedAt", Long.toString(header.savedAt));
            JSONObject file = new JSONObject().put("appProperties", properties);
            if (create) file.put("id", validId(id)).put("name", NAME).put("mimeType", ZIP)
                    .put("parents", new JSONArray().put(SPACE));
            return file;
        } catch (JSONException malformed) {
            throw new IOException("Invalid Drive backup metadata", malformed);
        }
    }

    static Record record(JSONObject object) throws IOException {
        if (object == null || !NAME.equals(object.optString("name")) || !ZIP.equals(object.optString("mimeType"))) {
            throw new IOException("Invalid Drive backup file");
        }
        JSONArray spaces = object.optJSONArray("spaces");
        if (spaces == null || spaces.length() != 1 || !SPACE.equals(spaces.optString(0))) {
            throw new IOException("Drive backup is outside the app-data folder");
        }
        JSONObject properties = object.optJSONObject("appProperties");
        String revision = properties == null ? "" : properties.optString("revision");
        long savedAt = properties == null ? 0 : properties.optLong("savedAt");
        long size = object.optLong("size");
        String version = object.optString("version");
        if (!REVISION.matcher(revision).matches() || savedAt <= 0 || size <= 0 || size > BackupArchive.FILE_LIMIT
                || !version.matches("[0-9]{1,20}")) throw new IOException("Invalid Drive backup properties");
        return new Record(validId(object.optString("id")), revision, savedAt, size, version);
    }

    private JSONObject getJson(String path, boolean allowMissing) throws IOException {
        HttpURLConnection connection = connect("GET", path, "application/json");
        try {
            if (allowMissing && connection.getResponseCode() == HttpURLConnection.HTTP_NOT_FOUND) return null;
            requireSuccess(connection);
            return readJson(connection);
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection connect(String method, String path, String media) throws IOException {
        HttpURLConnection connection = openConnection.open(new URL(HOST + path));
        connection.setRequestMethod(method);
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setRequestProperty("Accept", media);
        return connection;
    }

    private static void requireSuccess(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            String reason = "";
            InputStream response = connection.getErrorStream();
            if (response != null) {
                try (InputStream input = response; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    copy(input, output, 8192);
                    reason = errorReason(new JSONObject(output.toString("UTF-8")));
                } catch (IOException | JSONException ignored) {
                    // Keep the original HTTP status when the error body is absent or malformed.
                }
            }
            throw new HttpException(status, reason);
        }
    }

    static String errorReason(JSONObject body) {
        JSONObject error = body.optJSONObject("error");
        if (error == null) return "";
        JSONArray errors = error.optJSONArray("errors");
        JSONObject first = errors == null ? null : errors.optJSONObject(0);
        String reason = first == null ? "" : first.optString("reason");
        if (!reason.isEmpty() && !reason.equals("forbidden")) return reason;
        JSONArray details = error.optJSONArray("details");
        if (details == null) return reason;
        for (int index = 0; index < details.length(); index++) {
            JSONObject entry = details.optJSONObject(index);
            if (entry == null) continue;
            String detail = entry.optString("reason");
            if (!detail.isEmpty()) return detail;
        }
        return reason;
    }

    private static JSONObject readJson(HttpURLConnection connection) throws IOException {
        if (connection.getContentLengthLong() > JSON_LIMIT) throw new IOException("Drive response is too large");
        try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            copy(input, output, JSON_LIMIT);
            return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
        } catch (JSONException malformed) {
            throw new IOException("Invalid Drive response", malformed);
        }
    }

    private static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        long started = System.nanoTime();
        long size = 0;
        byte[] buffer = new byte[8192];
        for (int read; (read = input.read(buffer)) != -1;) {
            size += read;
            if (size > limit) throw new IOException("Drive transfer exceeds the permitted size");
            if (System.nanoTime() - started > TRANSFER_LIMIT_NANOS) throw new IOException("Drive transfer timed out");
            output.write(buffer, 0, read);
        }
        return size;
    }

    private static String validId(String id) throws IOException {
        if (id == null || !ID.matcher(id).matches()) throw new IOException("Invalid Drive identifier");
        return id;
    }

    static final class Record {
        final String id;
        final String revision;
        final long savedAt;
        final long size;
        final String version;

        Record(String id, String revision, long savedAt, long size, String version) {
            this.id = id;
            this.revision = revision;
            this.savedAt = savedAt;
            this.size = size;
            this.version = version;
        }

        private boolean matches(BackupArchive.Header header, long archiveSize) {
            return revision.equals(header.revision) && savedAt == header.savedAt && size == archiveSize;
        }
    }

    static final class ConflictException extends IOException {
        ConflictException() { super("Drive backup changed on another device"); }
    }

    static final class HttpException extends IOException {
        final int status;
        private final String reason;

        HttpException(int status) {
            this(status, "");
        }

        HttpException(int status, String reason) {
            super("Drive request failed: " + status);
            this.status = status;
            this.reason = reason;
        }

        int backupMessage() {
            if (status == 429 || status >= 500) return R.string.backup_drive_network;
            if (status == 401) return R.string.backup_drive_session_expired;
            if (status == 400) return R.string.backup_drive_bad_response;
            if (status != 403) return 0;
            return switch (reason) {
                case "accessNotConfigured", "SERVICE_DISABLED", "API_DISABLED" -> R.string.backup_drive_configuration;
                case "insufficientPermissions", "ACCESS_TOKEN_SCOPE_INSUFFICIENT" -> R.string.backup_drive_scope_required;
                case "domainPolicy", "ORG_RESTRICTION_VIOLATION" -> R.string.backup_drive_account_policy;
                case "storageQuotaExceeded" -> R.string.backup_drive_quota;
                case "rateLimitExceeded", "userRateLimitExceeded", "dailyLimitExceeded", "RATE_LIMIT_EXCEEDED" ->
                        R.string.backup_drive_network;
                default -> R.string.backup_drive_forbidden;
            };
        }

        boolean rejectedToken() {
            return status == 401 || status == 403 && backupMessage() == R.string.backup_drive_scope_required;
        }
    }

    interface ConnectionOpener {
        HttpURLConnection open(URL url) throws IOException;
    }
}
