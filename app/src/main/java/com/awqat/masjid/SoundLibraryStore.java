package com.awqat.masjid;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.database.Cursor;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** Persistence and URI permissions for the user's imported audio library. */
final class SoundLibraryStore {
    private SoundLibraryStore() {}

    static Map<String, String> read(Context context) {
        return library(context, new AppSettings(context));
    }

    static Map<String, String> library(Context context, AppSettings settings) {
        Map<String, String> files = new LinkedHashMap<>(settings.voices);
        // Some legacy backups had a selected recording without a separate library entry.
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            AppSettings.PrayerProfile profile = settings.profile(prayer);
            for (String path : new String[]{profile.recording, profile.iqamaSound, profile.earlySound}) {
                if (path != null && AudioQuota.external(Uri.parse(path)) && !files.containsKey(path)) {
                    files.put(path, context.getString(R.string.sound_library_unknown_name));
                }
            }
        }
        return files;
    }

    static String displayName(Context context, Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                String name = cursor.getString(0);
                if (name != null && !name.isBlank()) return name;
            }
        } catch (RuntimeException ignored) {
            // Providers may not expose metadata; use a stable friendly fallback.
        }
        return context.getString(R.string.sound_library_unknown_name);
    }

    static synchronized boolean importAudio(Context context, Uri uri, String name) {
        if (uri == null || !"content".equals(uri.getScheme())) return false;
        Map<String, String> files = read(context);
        if (!AudioQuota.check(context, files, uri).allowed()) return false;
        var resolver = context.getContentResolver();
        boolean alreadyGranted = resolver.getPersistedUriPermissions().stream()
                .anyMatch(grant -> grant.isReadPermission() && uri.equals(grant.getUri()));
        if (!alreadyGranted) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException denied) {
                return false;
            }
        }
        boolean stored = insert(context, files, uri.toString(), name);
        if (!stored && !alreadyGranted) releaseReadGrant(context, uri);
        return stored;
    }

    static synchronized boolean addDownloaded(Context context, String uri, String name) {
        if (uri == null || uri.isBlank()) return false;
        Uri local = Uri.parse(uri);
        if (!"file".equals(local.getScheme())) return false;
        Map<String, String> files = read(context);
        if (!AudioQuota.check(context, files, local).allowed()) return false;
        return insert(context, files, uri, name);
    }

    private static boolean insert(Context context, Map<String, String> files, String uri, String name) {
        files.put(uri, name == null || name.isBlank()
                ? context.getString(R.string.sound_library_unknown_name) : name.trim());
        return context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("voiceLibrary", new JSONObject(files).toString()).commit();
    }

    static synchronized boolean remove(Context context, String path) {
        if (path == null || path.isBlank()) return false;
        AppSettings settings = new AppSettings(context);
        Map<String, String> files = library(context, settings);
        if (!files.containsKey(path)) return false;
        files.remove(path);
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        var editor = preferences.edit().putString("voiceLibrary", new JSONObject(files).toString());
        if (path.equals(settings.adhanUri)) editor.putString("adhanUri", "");
        for (PrayerEngine.Prayer prayer : PrayerEngine.Prayer.values()) {
            AppSettings.PrayerProfile profile = settings.profile(prayer);
            if (path.equals(profile.recording)) {
                editor.remove("profile_" + prayer.name() + "_recording");
            }
            if (path.equals(profile.iqamaSound)) editor.remove("profile_" + prayer.name() + "_iqamaSound");
            if (path.equals(profile.earlySound)) {
                editor.remove("profile_" + prayer.name() + "_earlySound");
            }
        }
        if (!editor.commit()) return false;
        Uri uri = Uri.parse(path);
        if ("content".equals(uri.getScheme())) releaseReadGrant(context, uri);
        return true;
    }

    private static void releaseReadGrant(Context context, Uri uri) {
        try {
            context.getContentResolver().releasePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // The grant may already have been revoked by the provider.
        }
    }
}
