package com.awqat.masjid;

import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Shares generated PNG files with a temporary read grant to the recipient. */
public final class PrayerShareFiles extends ContentProvider {
    private static final String MIME = "image/png";
    private static final String AUTHORITY_SUFFIX = ".prayer-images";
    private static final String DIRECTORY = "prayer-shares";
    private static final String PATH = "png";
    private static final Pattern FILE_NAME = Pattern.compile("awqat-[a-z0-9-]+-[a-f0-9]{32}\\.png");
    private static final long RETENTION = TimeUnit.HOURS.toMillis(24);

    static Intent createIntent(Context context, PrayerShareImage.Plan plan) throws IOException {
        File folder = directory(context);
        Files.createDirectories(folder.toPath());
        removeOldImages(folder);
        String kind = plan.singleDay() ? "day" : "schedule";
        String unique = UUID.randomUUID().toString().replace("-", "");
        File file = new File(folder, "awqat-" + kind + "-" + plan.days().get(0).date() + "-" + unique + ".png");
        Bitmap bitmap = PrayerShareImage.render(plan);
        boolean complete = false;
        try {
            try (FileOutputStream output = new FileOutputStream(file)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("PNG encoder failed");
            }
            complete = true;
        } finally {
            bitmap.recycle();
            if (!complete) Files.deleteIfExists(file.toPath());
        }
        Uri uri = new Uri.Builder().scheme("content").authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath(PATH).appendPath(file.getName()).build();
        Intent send = new Intent(Intent.ACTION_SEND).setType(MIME).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(plan.title(), uri));
        return send;
    }

    private static void removeOldImages(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return;
        long oldest = System.currentTimeMillis() - RETENTION;
        for (File file : files) {
            if (file.lastModified() >= oldest || !FILE_NAME.matcher(file.getName()).matches()) continue;
            try {
                Files.deleteIfExists(file.toPath());
            } catch (IOException ignored) {
                // A failed cache cleanup does not prevent exporting the selected schedule.
            }
        }
    }

    private static File directory(Context context) { return new File(context.getCacheDir(), DIRECTORY); }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return resolve(uri) == null ? null : MIME; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(uri);
        if (file == null || !"r".equals(mode)) throw new FileNotFoundException("Share image unavailable");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File file = resolve(uri);
        if (file == null) return null;
        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i] = file.getName();
            if (OpenableColumns.SIZE.equals(columns[i])) values[i] = file.length();
        }
        cursor.addRow(values);
        return cursor;
    }

    private File resolve(Uri uri) {
        Context context = getContext();
        if (context == null || !(context.getPackageName() + AUTHORITY_SUFFIX).equals(uri.getAuthority())) return null;
        var parts = uri.getPathSegments();
        if (parts.size() != 2 || !PATH.equals(parts.get(0)) || !FILE_NAME.matcher(parts.get(1)).matches()) return null;
        File file = new File(directory(context), parts.get(1));
        return file.isFile() ? file : null;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
