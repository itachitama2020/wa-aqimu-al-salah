package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.awqat.masjid.DhikrCatalog.Category;
import com.awqat.masjid.DhikrCatalog.Entry;

/** Stores personal dhikr independently from the bundled catalog. */
final class DhikrLibrary {
    static final String STORE = "adhkar_reader";
    static final int MAX_TITLE = 100, MAX_TEXT = 4000, MAX_REPETITIONS = 9999;
    private static final int MAX_CUSTOM = 250, MAX_FAVORITES = 1000;
    private static final String PERSONAL = "personalEntries";
    private static final String FAVORITES = "favoriteEntries";
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,80}");
    private static final Pattern PERSONAL_ID = Pattern.compile("personal-[a-f0-9-]{36}");
    private static final Pattern TEXT_MARKS = Pattern.compile("[\\p{M}\\p{P}\\p{S}\\s\u0640]+");
    private static final Map<Category, Set<String>> EXISTING_TEXT = existingText();

    enum Filter {
        ALL, PRAYER, DAILY, FAVORITES;

        boolean includes(Category category) {
            return switch (this) {
                case ALL, FAVORITES -> true;
                case PRAYER -> category == Category.BEFORE_PRAYER || category == Category.AFTER_PRAYER
                        || category == Category.AFTER_ADHAN || category == Category.IN_PRAYER;
                case DAILY -> category == Category.MORNING || category == Category.EVENING
                        || category == Category.BEDTIME;
            };
        }

        static Filter fromStored(String value) {
            for (Filter choice : values()) if (choice.name().equals(value)) return choice;
            return ALL;
        }
    }

    private final SharedPreferences preferences;
    private final List<Entry> hisn;
    private final Map<String, Entry> personal = new LinkedHashMap<>();
    private final Set<String> favorites = new LinkedHashSet<>();
    private final Map<String, Integer> counts = new LinkedHashMap<>();

    DhikrLibrary(Context context) {
        preferences = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        hisn = HisnAlMuslim.entries(context.getResources());
        readPersonal(preferences.getString(PERSONAL, "[]"), personal, false);
        readFavorites(preferences.getString(FAVORITES, "[]"), favorites, false);
    }

    SharedPreferences preferences() { return preferences; }

    List<Entry> entries(Filter filter, Category category) {
        List<Entry> result = new ArrayList<>();
        if (!filter.includes(category)) return result;
        for (Entry entry : DhikrCatalog.ENTRIES) addMatching(entry, filter, category, result);
        for (Entry entry : hisn) {
            if (entry.categories().contains(category)
                    && (filter == Filter.FAVORITES || !EXISTING_TEXT.get(category).contains(textKey(entry)))) {
                addMatching(entry, filter, category, result);
            }
        }
        for (Entry entry : personal.values()) addMatching(entry, filter, category, result);
        return result;
    }

    private static Map<Category, Set<String>> existingText() {
        Map<Category, Set<String>> result = new java.util.EnumMap<>(Category.class);
        for (Category category : Category.values()) result.put(category, new LinkedHashSet<>());
        for (Entry entry : DhikrCatalog.ENTRIES) {
            for (Category category : entry.categories()) result.get(category).add(textKey(entry));
        }
        return result;
    }

    private static String textKey(Entry entry) {
        return entry.repeats() + ":" + searchKey(entry.arabic());
    }

    static String searchKey(String text) {
        return TEXT_MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT);
    }

    static boolean matchesSearch(Entry entry, String searchKey) {
        return searchKey.isEmpty() || searchKey(entry.title()).contains(searchKey)
                || searchKey(entry.englishTitle()).contains(searchKey) || searchKey(entry.arabic()).contains(searchKey);
    }

    private void addMatching(Entry entry, Filter filter, Category category, List<Entry> into) {
        if (!entry.categories().contains(category)) return;
        if (filter == Filter.FAVORITES && (!favorite(entry) || firstCategory(entry) != category)) return;
        into.add(entry);
    }

    static Category firstCategory(Entry entry) {
        return EnumSet.copyOf(entry.categories()).iterator().next();
    }

    Entry entry(String id) {
        Entry custom = personal.get(id);
        if (custom != null) return custom;
        for (Entry candidate : DhikrCatalog.ENTRIES) {
            if (candidate.id().equals(id)) return candidate;
        }
        for (Entry candidate : hisn) {
            if (candidate.id().equals(id)) return candidate;
        }
        return null;
    }

    boolean isPersonal(Entry entry) { return personal.containsKey(entry.id()); }
    boolean favorite(Entry entry) { return favorites.contains(entry.id()); }

    boolean toggleFavorite(Entry entry) {
        if (!favorites.remove(entry.id())) {
            if (favorites.size() >= MAX_FAVORITES) return false;
            favorites.add(entry.id());
        }
        saveFavorites();
        return true;
    }

    Entry save(Entry original, String title, String arabic, int repetitions, Set<Category> categories) {
        title = title.trim();
        arabic = arabic.trim();
        if (!validText(title, MAX_TITLE) || !validText(arabic, MAX_TEXT) || !validRepeats(repetitions)
                || categories.isEmpty()) throw new IllegalArgumentException("Invalid personal dhikr");
        boolean editing = original != null && isPersonal(original);
        if (!editing && personal.size() >= MAX_CUSTOM) return null;
        String id = editing ? original.id() : "personal-" + UUID.randomUUID();
        Entry entry = new Entry(id, title, title, arabic, "", "", repetitions, "", "", categories);
        if (editing && (original.repeats() != repetitions || !original.arabic().equals(arabic)
                || !original.categories().equals(categories))) {
            for (Category category : original.categories()) reset(original, category);
        }
        personal.put(id, entry);
        savePersonal();
        return entry;
    }

    void delete(Entry entry) {
        if (personal.remove(entry.id()) == null) return;
        favorites.remove(entry.id());
        for (Category category : Category.values()) reset(entry, category);
        preferences.edit().putString(PERSONAL, encodedPersonal()).putString(FAVORITES, encodedFavorites()).apply();
    }

    int count(Entry entry, Category category) {
        return counts.getOrDefault(countKey(entry, category), 0);
    }

    int countNext(Entry entry, Category category) {
        String key = countKey(entry, category);
        int maximum = entry.repeats() == 0 ? Integer.MAX_VALUE : entry.repeats();
        int current = count(entry, category);
        int next = current >= maximum ? maximum : current + 1;
        counts.put(key, next);
        return next;
    }

    void reset(Entry entry, Category category) { counts.remove(countKey(entry, category)); }

    private static String countKey(Entry entry, Category category) {
        return category.name() + ':' + entry.id();
    }

    void saveSession(android.os.Bundle state) {
        android.os.Bundle session = new android.os.Bundle();
        counts.forEach(session::putInt);
        state.putBundle("counts", session);
    }

    void restoreSession(android.os.Bundle state) {
        if (state == null) return;
        android.os.Bundle session = state.getBundle("counts");
        if (session == null) return;
        for (String key : session.keySet()) {
            int count = session.getInt(key, 0);
            if (count > 0) counts.put(key, count);
        }
    }

    private void savePersonal() { preferences.edit().putString(PERSONAL, encodedPersonal()).apply(); }
    private void saveFavorites() { preferences.edit().putString(FAVORITES, encodedFavorites()).apply(); }
    private String encodedFavorites() { return new JSONArray(favorites).toString(); }

    private String encodedPersonal() {
        JSONArray array = new JSONArray();
        for (Entry entry : personal.values()) {
            try {
                JSONArray categories = new JSONArray();
                for (Category category : Category.values()) {
                    if (entry.categories().contains(category)) categories.put(category.name());
                }
                array.put(new JSONObject().put("id", entry.id()).put("title", entry.title())
                        .put("text", entry.arabic()).put("repeats", entry.repeats()).put("categories", categories));
            } catch (JSONException impossible) {
                throw new IllegalStateException("Cannot serialize dhikr", impossible);
            }
        }
        return array.toString();
    }

    private static boolean readFavorites(String raw, Set<String> into, boolean strict) {
        if (raw.length() > MAX_FAVORITES * 84 + 2) return false;
        try {
            JSONArray list = new JSONArray(raw);
            if (list.length() > MAX_FAVORITES) return false;
            for (int i = 0; i < list.length(); i++) {
                Object value = list.get(i);
                if (value instanceof String id && ID.matcher(id).matches() && into.add(id)) continue;
                if (strict) return false;
            }
            return true;
        } catch (JSONException invalid) {
            return false;
        }
    }

    private static boolean readPersonal(String raw, Map<String, Entry> into, boolean strict) {
        if (raw.length() > MAX_CUSTOM * (6 * (MAX_TITLE + MAX_TEXT) + 300) + 2) return false;
        try {
            JSONArray list = new JSONArray(raw);
            if (list.length() > MAX_CUSTOM) return false;
            for (int i = 0; i < list.length(); i++) {
                Entry entry = readEntry(list.optJSONObject(i));
                if (entry != null && into.putIfAbsent(entry.id(), entry) == null) continue;
                if (strict) return false;
            }
            return true;
        } catch (JSONException invalid) {
            return false;
        }
    }

    private static Entry readEntry(JSONObject item) {
        if (item == null || !(item.opt("id") instanceof String id) || !PERSONAL_ID.matcher(id).matches()
                || !(item.opt("title") instanceof String title) || !validText(title, MAX_TITLE)
                || !(item.opt("text") instanceof String text) || !validText(text, MAX_TEXT)
                || !(item.opt("repeats") instanceof Integer repeats) || !validRepeats(repeats)) return null;
        JSONArray stored = item.optJSONArray("categories");
        if (stored == null || stored.length() == 0 || stored.length() > Category.values().length) return null;
        Set<Category> categories = EnumSet.noneOf(Category.class);
        for (int i = 0; i < stored.length(); i++) {
            try {
                if (!categories.add(Category.valueOf(stored.getString(i)))) return null;
            } catch (JSONException | IllegalArgumentException invalid) {
                return null;
            }
        }
        return new Entry(id, title, title, text, "", "", repeats, "", "", categories);
    }

    static boolean validText(String value, int limit) {
        if (value.length() > limit) return false;
        for (int index = 0; index < value.length(); index++) {
            if (!Character.isWhitespace(value.charAt(index))) return true;
        }
        return false;
    }
    private static boolean validRepeats(int value) { return value >= 0 && value <= MAX_REPETITIONS; }

    static boolean validPreference(String key, Object value) {
        return switch (key) {
            case "meanings", "tapCount" -> value instanceof Boolean;
            case "font" -> value instanceof Integer font && font >= 17 && font <= 34;
            case "group" -> value instanceof Integer group && group >= 0 && group <= 3;
            case "filter" -> value instanceof String stored && Filter.fromStored(stored).name().equals(stored);
            case PERSONAL -> value instanceof String stored && readPersonal(stored, new LinkedHashMap<>(), true);
            case FAVORITES -> value instanceof String stored && readFavorites(stored, new LinkedHashSet<>(), true);
            default -> false;
        };
    }
}
