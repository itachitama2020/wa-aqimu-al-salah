package com.awqat.masjid;

import android.content.SharedPreferences;

import com.awqat.masjid.DhikrCatalog.Entry;
import com.awqat.masjid.PrayerEngine.Prayer;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Per-prayer deviations from an immutable order. Store references, never duplicate the book. */
final class PrayerDhikr {
    static final String KEY = "prayerDhikr";
    static final List<Prayer> PRAYERS = Collections.unmodifiableList(Arrays.asList(
            Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA));
    private static final int MAX_ROWS = 5 * (DhikrLibrary.MAX_CUSTOM + 500);
    private static final List<String> SURAHS = Arrays.asList("prayer-ikhlas", "prayer-falaq", "prayer-nas");
    private final Map<Prayer, Map<String,String>> changes = new EnumMap<>(Prayer.class);
    private final DhikrLibrary library;

    PrayerDhikr(DhikrLibrary library) {
        this.library = library;
        if (!decode(library.preferences().getString(KEY, "[]"), changes)) changes.clear();
    }

    private static boolean dawnOrSunset(Prayer prayer) {
        return prayer == Prayer.FAJR || prayer == Prayer.MAGHRIB;
    }

    private static List<String> defaults(Prayer prayer) {
        List<String> ids = new ArrayList<>(Arrays.asList("prayer-seek-forgiveness", "prayer-peace",
                "prayer-no-preventer", "prayer-ibn-zubayr"));
        if (dawnOrSunset(prayer)) ids.add("hisn-25-7");
        Collections.addAll(ids, "prayer-tasbih", "prayer-tahmid", "prayer-takbir", "prayer-tahlil",
                "prayer-help", "prayer-kursi");
        ids.addAll(SURAHS);
        if (prayer == Prayer.FAJR) ids.add("fajr-benefit");
        return ids;
    }

    private Map<String,String> slots(Prayer prayer) {
        if (!PRAYERS.contains(prayer)) throw new IllegalArgumentException("Not a daily prayer");
        return changes.computeIfAbsent(prayer, ignored -> new LinkedHashMap<>());
    }

    Entry original(Prayer prayer, String id) {
        Entry base = library.source(id);
        if (base == null || !dawnOrSunset(prayer) || !SURAHS.contains(id)) return base;
        return new Entry(id, base.title(), base.englishTitle(), base.arabic(), base.pronunciation(),
                base.meaning(), 3, "حصن المسلم 70", "https://sunnah.com/hisn/70", base.categories());
    }

    List<Entry> entries(Prayer prayer, boolean originals) {
        List<Entry> result = new ArrayList<>();
        Map<String,String> edits = slots(prayer);
        List<String> ids = defaults(prayer);
        if (!originals) for (String slot : edits.keySet()) if (!ids.contains(slot)) ids.add(slot);
        for (String id : ids) {
            Entry base = original(prayer, id);
            if (originals) {
                if (base != null) result.add(base);
                continue;
            }
            String ref = edits.get(id);
            if ("".equals(ref)) continue;
            Entry current = ref == null || ref.equals(id) ? base : library.entry(ref);
            if (current == null) current = base;
            if (current != null && (!library.isHidden(current) || current.id().equals(ref))) result.add(library.withGoal(current, prayer));
        }
        return result;
    }

    private String slotFor(Prayer prayer, String entryId) {
        for (var edit : slots(prayer).entrySet()) if (edit.getValue().equals(entryId)) return edit.getKey();
        return entryId;
    }

    void remove(Prayer prayer, Entry entry) {
        String slot = slotFor(prayer, entry.id());
        if (defaults(prayer).contains(slot)) slots(prayer).put(slot, "");
        else slots(prayer).remove(slot);
        var transaction = library.preferences().edit();
        resetGoal(prayer, slot, transaction);
        transaction.putString(KEY, encode()).apply();
    }

    boolean replaced(Prayer prayer, Entry base) {
        String ref = slots(prayer).get(base.id());
        return ref != null && DhikrLibrary.personalId(ref) && library.entry(ref) != null;
    }

    boolean needsRestore(Prayer prayer, Entry base) {
        String ref = slots(prayer).get(base.id());
        if (library.preferences().contains(DhikrLibrary.goalKey(prayer, base.id()))) return true;
        return ref == null ? library.isHidden(base) : !base.id().equals(ref);
    }

    void restore(Prayer prayer, Entry base) {
        if (!defaults(prayer).contains(base.id())) return;
        slots(prayer).remove(base.id());
        if (library.isHidden(base)) slots(prayer).put(base.id(), base.id());
        var transaction = library.preferences().edit();
        resetGoal(prayer, base.id(), transaction);
        transaction.putString(KEY, encode()).apply();
    }

    private void resetGoal(Prayer prayer, String id, SharedPreferences.Editor transaction) {
        transaction.remove(DhikrLibrary.goalKey(prayer, id));
        Entry original = original(prayer, id);
        if (original != null) library.clampCounts(prayer, id, original.repeats());
    }

    void restoreAll(Prayer prayer) {
        Map<String,String> edits = slots(prayer);
        var transaction = library.preferences().edit();
        for (String id : edits.keySet()) resetGoal(prayer, id, transaction);
        edits.clear();
        for (Entry entry : entries(prayer, true)) {
            resetGoal(prayer, entry.id(), transaction);
            if (library.isHidden(entry)) edits.put(entry.id(), entry.id());
        }
        transaction.putString(KEY, encode()).apply();
    }

    void addSource(Prayer prayer, Entry entry) {
        slots(prayer).put(entry.id(), entry.id());
        save();
    }

    void replace(Prayer prayer, Entry previous, Entry copy, SharedPreferences.Editor transaction) {
        String slot = previous == null ? copy.id() : slotFor(prayer, previous.id());
        Map<String,String> edits = slots(prayer);
        if (previous != null && !library.isPersonal(previous)) resetGoal(prayer, previous.id(), transaction);
        if (!defaults(prayer).contains(slot) && !slot.equals(copy.id())) {
            edits.remove(slot);
            slot = copy.id();
        }
        edits.put(slot, copy.id());
        transaction.putString(KEY, encode());
    }

    void onDelete(String id, SharedPreferences.Editor transaction) {
        boolean changed = false;
        for (var edits : changes.values()) changed |= edits.values().removeIf(id::equals);
        if (changed) transaction.putString(KEY, encode());
    }

    private void save() { library.preferences().edit().putString(KEY, encode()).apply(); }

    private String encode() {
        JSONArray encoded = new JSONArray();
        changes.forEach((prayer, edits) -> edits.forEach((slot, id) ->
                encoded.put(new JSONArray().put(prayer.name()).put(slot).put(id))));
        return encoded.toString();
    }

    static boolean isSource(String id) {
        if (id.matches("hisn-[1-9][0-9]{0,2}-[1-9][0-9]{0,2}")) return true;
        for (Entry item : DhikrCatalog.ENTRIES) if (id.equals(item.id())) return true;
        return false;
    }

    static boolean valid(String raw) { return decode(raw, new EnumMap<>(Prayer.class)); }

    private static boolean decode(String raw, Map<Prayer, Map<String,String>> into) {
        if (raw.length() > MAX_ROWS * 180) return false;
        try {
            JSONArray rows = new JSONArray(raw);
            if (rows.length() > MAX_ROWS) return false;
            Set<String> copies = new HashSet<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONArray row = rows.getJSONArray(i);
                if (row.length() != 3 || !(row.get(0) instanceof String name)
                        || !(row.get(1) instanceof String slot) || !(row.get(2) instanceof String id)) return false;
                Prayer prayer = Prayer.valueOf(name);
                if (!PRAYERS.contains(prayer)) return false;
                boolean personal = DhikrLibrary.personalId(id);
                if (personal && !copies.add(id)) return false;
                if (defaults(prayer).contains(slot)) {
                    if (!id.isEmpty() && !id.equals(slot) && !personal) return false;
                } else if (!id.equals(slot) || !DhikrLibrary.validEntryId(id)
                        || (!personal && !isSource(id))) return false;
                if (into.computeIfAbsent(prayer, ignored -> new LinkedHashMap<>()).put(slot, id) != null) return false;
            }
            return true;
        } catch (JSONException | IllegalArgumentException invalid) {
            return false;
        }
    }
}
