package com.awqat.masjid;

import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Exposes only the signed, standalone APK currently installed, through a temporary read grant. */
public final class InstalledApkShare extends ContentProvider {
    static final String MIME_TYPE = "application/vnd.android.package-archive";
    private static final String AUTHORITY_SUFFIX = ".installed-apk";

    static Intent sendIntent(Context context) {
        PackageInfo version = version(context);
        if (version == null || signedApk(context.getApplicationInfo()) == null) return null;
        Uri uri = apkUri(context, version);
        Intent send = new Intent(Intent.ACTION_SEND).setType(MIME_TYPE)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(context.getString(R.string.app_name), uri));
        return send;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        PackageInfo version = version(getContext());
        return accepts(uri, version) ? MIME_TYPE : null;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        Context context = getContext();
        PackageInfo version = version(context);
        File apk = accepts(uri, version) ? signedApk(context.getApplicationInfo()) : null;
        if (apk == null) return null;

        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor result = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = result.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(fileName(version));
            else if (OpenableColumns.SIZE.equals(column)) row.add(apk.length());
            else row.add(null);
        }
        return result;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (!"r".equals(mode) || !accepts(uri, version(context))) {
            throw new FileNotFoundException("Only the current APK can be opened for reading");
        }
        File apk = signedApk(context.getApplicationInfo());
        if (apk == null) throw new FileNotFoundException("The standalone APK is unavailable");
        return ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }

    private boolean accepts(Uri uri, PackageInfo version) {
        return version != null && apkUri(getContext(), version).equals(uri);
    }

    private static Uri apkUri(Context context, PackageInfo version) {
        long code = Build.VERSION.SDK_INT >= 28 ? version.getLongVersionCode() : version.versionCode;
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath("apk").appendPath(Long.toString(code)).appendPath(fileName(version)).build();
    }

    private static String fileName(PackageInfo version) {
        String name = version.versionName == null ? "current" : version.versionName.replaceAll("[^a-zA-Z0-9._-]", "_");
        return "wa-aqimu-al-salah-" + name + ".apk";
    }

    private static PackageInfo version(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException unavailable) {
            return null;
        }
    }

    private static File signedApk(ApplicationInfo app) {
        if (app.sourceDir == null || app.splitSourceDirs != null && app.splitSourceDirs.length != 0) return null;
        File file = new File(app.sourceDir);
        return file.isFile() && file.canRead() ? file : null;
    }
}
