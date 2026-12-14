package com.awqat.masjid;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.function.Function;

final class DhikrOrder {
    static final String LOCKED = "dhikrOrderLocked";
    private static final String PREFIX = "dhikrOrder.";
    private final SharedPreferences prefs;

    DhikrOrder(SharedPreferences prefs) { this.prefs = prefs; }

    static boolean valid(String key, Object value) {
        if (!key.startsWith(PREFIX) || !(value instanceof String json) || json.length() > 84002) return false;
        String scope = key.substring(PREFIX.length());
        return validScope(scope) && ranks(json) != null;
    }

    static boolean validScope(String scope) {
        if (!DhikrLists.validId(scope) && !scope.equals("MINE") && !scope.equals("ALL") && !scope.equals("FAVORITES")
                && PrayerDhikr.PRAYERS.stream().noneMatch(p -> p.name().equals(scope))) {
            try { DhikrTopic.valueOf(scope); }
            catch (IllegalArgumentException invalid) { return false; }
        }
        return true;
    }

    private static Map<String,Integer> ranks(String json) {
        Map<String,Integer> result = new HashMap<>();
        try {
            JSONArray ids = new JSONArray(json);
            if (ids.length() > 1000) return null;
            for (int i = 0; i < ids.length(); i++) {
                if (!(ids.get(i) instanceof String id) || !DhikrLibrary.validEntryId(id)
                        || result.put(id, i) != null) return null;
            }
            return result;
        } catch (JSONException invalid) { return null; }
    }

    boolean locked() { return prefs.getBoolean(LOCKED, false); }

    boolean save(String scope, List<String> ids) {
        if (locked()) return false;
        String json = new JSONArray(ids).toString();
        if (!valid(PREFIX + scope, json)) throw new IllegalArgumentException("Invalid dhikr order");
        prefs.edit().putString(PREFIX + scope, json).apply();
        return true;
    }

    boolean has(String scope) { return prefs.contains(PREFIX + scope); }

    void clear(String scope) {
        if (!locked()) dropScope(scope);
    }

    void dropScope(String scope) { prefs.edit().remove(PREFIX + scope).apply(); }

    <T> void sort(String scope, List<T> items, Function<T,String> id) {
        if (!prefs.contains(PREFIX + scope)) return;
        var rank = ranks(prefs.getString(PREFIX + scope, "[]"));
        if (rank != null) items.sort(Comparator.comparingInt(item -> rank.getOrDefault(id.apply(item), Integer.MAX_VALUE)));
    }
}
