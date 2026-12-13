package com.awqat.masjid;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Ordered references to catalog and personal entries. The original entries are stored separately. */
final class DhikrLists {
    static final String PREFERENCE = "readingLists";
    static final int MAX_LISTS = 32;
    static final int MAX_ENTRIES = 1000;
    static final int MAX_NAME = DhikrLibrary.MAX_TITLE;
    private static final int MAX_JSON_LENGTH = MAX_LISTS * (MAX_ENTRIES * 84 + MAX_NAME * 6 + 100) + 2;
    private static final Pattern ID = Pattern.compile("list-[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}");

    record ReadingList(String id, String name, boolean pinned, List<String> entryIds) {
        ReadingList {
            entryIds = Collections.unmodifiableList(new ArrayList<>(entryIds));
        }
    }

    private final Map<String, ReadingList> lists = new LinkedHashMap<>();

    DhikrLists(String stored) { read(stored, lists, false); }

    static boolean validPreference(String stored) {
        return read(stored, new LinkedHashMap<>(), true);
    }

    List<ReadingList> all() {
        List<ReadingList> ordered = new ArrayList<>(lists.size());
        for (ReadingList list : lists.values()) if (list.pinned()) ordered.add(list);
        for (ReadingList list : lists.values()) if (!list.pinned()) ordered.add(list);
        return ordered;
    }

    ReadingList get(String id) { return lists.get(id); }

    ReadingList save(String id, String name) {
        if (name == null) return null;
        String title = name.trim();
        if (!DhikrLibrary.validText(title, MAX_NAME)) return null;
        ReadingList previous = get(id);
        ReadingList result;
        if (id == null) {
            if (lists.size() >= MAX_LISTS) return null;
            result = new ReadingList("list-" + UUID.randomUUID(), title, false, Collections.emptyList());
        } else {
            if (previous == null) return null;
            result = new ReadingList(id, title, previous.pinned(), previous.entryIds());
        }
        lists.put(result.id(), result);
        return result;
    }

    static boolean validId(String id) { return ID.matcher(id).matches(); }

    boolean move(String id, int delta) {
        if (delta != 1 && delta != -1) return false;
        var ordered = all();
        int from = ordered.indexOf(get(id));
        int to = from + delta;
        if (from < 0 || to < 0 || to >= ordered.size()
                || ordered.get(from).pinned() != ordered.get(to).pinned()) return false;
        Collections.swap(ordered, from, to);
        lists.clear();
        for (ReadingList item : ordered) lists.put(item.id(), item);
        return true;
    }

    boolean delete(String id) { return lists.remove(id) != null; }

    boolean togglePin(String id) {
        ReadingList previous = get(id);
        if (previous == null) return false;
        lists.put(id, new ReadingList(id, previous.name(), !previous.pinned(), previous.entryIds()));
        return true;
    }

    boolean toggleEntry(String listId, String entryId, boolean entryExists) {
        ReadingList previous = get(listId);
        if (previous == null || !DhikrLibrary.validEntryId(entryId)) return false;
        List<String> updated = new ArrayList<>(previous.entryIds());
        if (!updated.remove(entryId)) {
            if (!entryExists || updated.size() >= MAX_ENTRIES) return false;
            updated.add(entryId);
        }
        lists.put(listId, new ReadingList(listId, previous.name(), previous.pinned(), updated));
        return true;
    }

    boolean removeEntry(String entryId) {
        boolean changed = false;
        for (Map.Entry<String, ReadingList> item : lists.entrySet()) {
            ReadingList list = item.getValue();
            if (!list.entryIds().contains(entryId)) continue;
            List<String> updated = new ArrayList<>(list.entryIds());
            updated.remove(entryId);
            item.setValue(new ReadingList(list.id(), list.name(), list.pinned(), updated));
            changed = true;
        }
        return changed;
    }

    String encode() {
        JSONArray encoded = new JSONArray();
        try {
            for (ReadingList list : lists.values()) {
                encoded.put(new JSONObject()
                        .put("id", list.id())
                        .put("name", list.name())
                        .put("pinned", list.pinned())
                        .put("entries", new JSONArray(list.entryIds())));
            }
        } catch (JSONException invalid) {
            throw new IllegalStateException("Could not encode personal dhikr lists", invalid);
        }
        return encoded.toString();
    }

    private static boolean read(String raw, Map<String, ReadingList> into, boolean strict) {
        if (raw.length() > MAX_JSON_LENGTH) return false;
        try {
            JSONArray encoded = new JSONArray(raw);
            if (encoded.length() > MAX_LISTS) return false;
            for (int index = 0; index < encoded.length(); index++) {
                ReadingList list = readList(encoded.optJSONObject(index));
                if (list != null && into.putIfAbsent(list.id(), list) == null) continue;
                if (strict) return false;
            }
            return true;
        } catch (JSONException invalid) {
            return false;
        }
    }

    private static ReadingList readList(JSONObject value) {
        if (value == null || !(value.opt("id") instanceof String id) || !ID.matcher(id).matches()
                || !(value.opt("name") instanceof String name) || !DhikrLibrary.validText(name, MAX_NAME)
                || !(value.opt("pinned") instanceof Boolean pinned)) return null;
        JSONArray entries = value.optJSONArray("entries");
        if (entries == null || entries.length() > MAX_ENTRIES) return null;
        var ids = new LinkedHashSet<String>();
        for (int index = 0; index < entries.length(); index++) {
            if (!(entries.opt(index) instanceof String entryId) || !DhikrLibrary.validEntryId(entryId)
                    || !ids.add(entryId)) return null;
        }
        return new ReadingList(id, name, pinned, new ArrayList<>(ids));
    }
}
