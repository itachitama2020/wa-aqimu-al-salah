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
        return new LinkedHashMap<>(new AppSettings(context).voices);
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

    static boolean importAudio(Context context, Uri uri, String name) {
        if (uri == null || !"content".equals(uri.getScheme())) return false;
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
        AppSettings settings = new AppSettings(context);
        settings.voices.put(uri.toString(), name == null || name.isBlank()
                ? context.getString(R.string.sound_library_unknown_name) : name.trim());
        boolean stored = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("voiceLibrary", new JSONObject(settings.voices).toString()).commit();
        if (!stored && !alreadyGranted) releaseReadGrant(context, uri);
        return stored;
    }

    static boolean addDownloaded(Context context, String uri, String name) {
        if (uri == null || uri.isBlank()) return false;
        AppSettings settings = new AppSettings(context);
        settings.voices.put(uri, name == null || name.isBlank()
                ? context.getString(R.string.sound_library_unknown_name) : name.trim());
        return context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE).edit()
                .putString("voiceLibrary", new JSONObject(settings.voices).toString()).commit();
    }

    static boolean remove(Context context, String path) {
        if (path == null || path.isBlank()) return false;
        AppSettings settings = new AppSettings(context);
        if (!settings.voices.containsKey(path)) return false;
        settings.voices.remove(path);
        var preferences = context.getSharedPreferences(AppSettings.STORE, Context.MODE_PRIVATE);
        var editor = preferences.edit().putString("voiceLibrary", new JSONObject(settings.voices).toString());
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
