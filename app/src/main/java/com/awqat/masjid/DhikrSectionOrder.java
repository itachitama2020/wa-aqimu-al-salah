package com.awqat.masjid;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** A stable order for the home groups, independent of the order of entries inside each group. */
final class DhikrSectionOrder {
    static final String KEY = "directoryOrder";
    static final String POST = "post", DAILY = "daily", PRAYERS = "prayers",
            GENERAL = "general", EVENTS = "events", COUNTER = "counter";
    private static final List<String> BUILT_INS = Arrays.asList(POST, DAILY, PRAYERS, GENERAL, EVENTS, COUNTER);

    private DhikrSectionOrder() {}

    static boolean valid(Object raw) { return read(raw) != null; }

    private static List<String> read(Object raw) {
        if (!(raw instanceof String json) || json.length() > 2048) return null;
        try {
            JSONArray values = new JSONArray(json);
            if (values.length() > DhikrLists.MAX_LISTS + BUILT_INS.size()) return null;
            var ids = new ArrayList<String>();
            var seen = new HashSet<String>();
            for (int i = 0; i < values.length(); i++) {
                if (!(values.get(i) instanceof String id) || !seen.add(id)
                        || (!BUILT_INS.contains(id) && !DhikrLists.validId(id))) return null;
                ids.add(id);
            }
            return seen.containsAll(BUILT_INS) ? ids : null;
        } catch (JSONException invalid) {
            return null;
        }
    }

    static List<String> current(DhikrLibrary library) {
        var ids = read(library.preferences().getAll().get(KEY));
        if (ids == null) ids = new ArrayList<>(BUILT_INS);
        ids.removeIf(id -> !BUILT_INS.contains(id) && library.readingList(id) == null);
        int insert = ids.indexOf(POST) + 1;
        int pinned = 0;
        for (var section : library.readingLists()) {
            if (ids.contains(section.id())) continue;
            if (section.pinned()) {
                ids.add(pinned++, section.id());
                insert++;
            } else ids.add(insert++, section.id());
        }
        return ids;
    }

    static boolean move(DhikrLibrary library, String id, int to) {
        if (library.orderLocked()) return false;
        List<String> ids = current(library);
        int from = ids.indexOf(id);
        if (from < 0 || from == to || to < 0 || to >= ids.size()) return false;
        ids.add(to, ids.remove(from));
        library.preferences().edit().putString(KEY, new JSONArray(ids).toString()).apply();
        return true;
    }

    static void onPin(DhikrLibrary library, String id) {
        if (library.orderLocked()) return;
        var ids = current(library);
        ids.remove(id);
        ids.add(library.readingList(id).pinned() ? 0 : ids.indexOf(POST) + 1, id);
        library.preferences().edit().putString(KEY, new JSONArray(ids).toString()).apply();
    }

    static void onDelete(DhikrLibrary library, String id) {
        if (!library.preferences().contains(KEY)) return;
        var ids = current(library);
        ids.remove(id);
        library.preferences().edit().putString(KEY, new JSONArray(ids).toString()).apply();
    }
}
