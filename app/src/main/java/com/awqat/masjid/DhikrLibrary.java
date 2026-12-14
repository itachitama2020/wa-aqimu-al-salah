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

import com.awqat.masjid.PrayerEngine.Prayer;
import com.awqat.masjid.DhikrCatalog.Category;
import com.awqat.masjid.DhikrCatalog.Entry;

/** Stores personal dhikr independently from the bundled catalog. */
final class DhikrLibrary {
    static final String STORE = "adhkar_reader";
    static final int MAX_TITLE = 100, MAX_TEXT = 4000, MAX_REPETITIONS = 9999;
    static final int MAX_CUSTOM = 250, MAX_FAVORITES = 1000, MAX_HIDDEN = 2000;
    private static final String PERSONAL = "personalEntries";
    private static final String FAVORITES = "favoriteEntries";
    private static final String HIDDEN = "hiddenEntries";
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

    final PrayerDhikr prayers;
    final DhikrEdits edits;
    final DhikrOrder order;
    private final Map<String, DhikrTopic> topics = new LinkedHashMap<>();
    private PrayerEngine.Prayer counterPrayer;
    private final SharedPreferences preferences;
    private final List<Entry> hisn;
    private final Map<String, Entry> catalogById = new java.util.HashMap<>();
    private final DhikrLists readingLists;
    private final Map<String, Entry> personal = new LinkedHashMap<>();
    private final Set<String> favorites = new LinkedHashSet<>();
    private final Set<String> hidden = new LinkedHashSet<>();
    private final Map<String, Integer> counts = new LinkedHashMap<>();

    DhikrLibrary(Context context) {
        preferences = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        order = new DhikrOrder(preferences);
        hisn = HisnAlMuslim.entries(context.getResources());
        for (Entry entry : DhikrCatalog.ENTRIES) catalogById.put(entry.id(), entry);
        for (Entry entry : hisn) catalogById.put(entry.id(), entry);
        readingLists = new DhikrLists(preferences.getString(DhikrLists.PREFERENCE, "[]"));
        readPersonal(preferences.getString(PERSONAL, "[]"), personal, topics, false);
        prayers = new PrayerDhikr(this);
        edits = new DhikrEdits(this);
        readEntryIds(preferences.getString(FAVORITES, "[]"), favorites, MAX_FAVORITES, false);
        readEntryIds(preferences.getString(HIDDEN, "[]"), hidden, MAX_HIDDEN, false);
    }

    SharedPreferences preferences() { return preferences; }
    boolean orderLocked() { return order.locked(); }
    List<Entry> personalEntries() { return new ArrayList<>(personal.values()); }

    List<DhikrLists.ReadingList> readingLists() { return readingLists.all(); }

    DhikrLists.ReadingList readingList(String id) { return readingLists.get(id); }

    DhikrLists.ReadingList saveReadingList(String id, String name) {
        DhikrLists.ReadingList list = readingLists.save(id, name);
        if (list != null) saveReadingLists();
        return list;
    }

    boolean moveSection(String id, int delta) {
        if (orderLocked() || !readingLists.move(id, delta)) return false;
        saveReadingLists();
        return true;
    }

    boolean sectionCounting(String scope) {
        return preferences.getBoolean("tapCount." + scope, true);
    }

    void sectionCounting(String scope, boolean enabled) {
        if (!DhikrOrder.validScope(scope)) throw new IllegalArgumentException("Invalid reading section");
        preferences.edit().putBoolean("tapCount." + scope, enabled).apply();
    }

    boolean deleteReadingList(String id) {
        if (!readingLists.delete(id)) return false;
        DhikrSectionOrder.onDelete(this, id);
        edits.dropScope(id);
        order.dropScope(id);
        preferences.edit().remove("tapCount." + id).apply();
        saveReadingLists();
        return true;
    }

    boolean toggleReadingListPin(String id) {
        if (orderLocked() || !readingLists.togglePin(id)) return false;
        DhikrSectionOrder.onPin(this, id);
        saveReadingLists();
        return true;
    }

    boolean toggleReadingListEntry(String listId, String entryId) {
        if (!readingLists.toggleEntry(listId, entryId, entry(entryId) != null)) return false;
        saveReadingLists();
        return true;
    }

    List<Entry> entriesInReadingList(String id) {
        List<Entry> result = new ArrayList<>();
        DhikrLists.ReadingList list = readingList(id);
        if (list == null) return result;
        for (String entryId : list.entryIds()) {
            Entry available = entry(entryId);
            if (available != null) result.add(available);
        }
        order.sort(id, result, Entry::id);
        return result;
    }

    private void saveReadingLists() {
        preferences.edit().putString(DhikrLists.PREFERENCE, readingLists.encode()).apply();
    }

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
        for (Entry entry : personal.values()) {
            if (filter == Filter.FAVORITES || !edits.isCopy(entry)) addMatching(entry, filter, category, result);
        }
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
        return searchKey.isEmpty() || arabicMatch(searchKey(entry.title()), searchKey)
                || searchKey(entry.englishTitle()).contains(searchKey) || arabicMatch(searchKey(entry.arabic()), searchKey);
    }

    // The preposition ل contracts the definite article, as in للوالدين.
    private static boolean arabicMatch(String text, String query) {
        return text.contains(query) || (query.length() > 3 && query.startsWith("ال")
                && text.contains("ل" + query.substring(1)));
    }

    private void addMatching(Entry entry, Filter filter, Category category, List<Entry> into) {
        if (!entry.categories().contains(category) || (filter != Filter.FAVORITES && isHidden(entry))) return;
        if (filter == Filter.FAVORITES && (!favorite(entry) || firstCategory(entry) != category)) return;
        into.add(withGoal(entry, null));
    }

    Map<DhikrTopic, List<Entry>> availableForPrayer(PrayerEngine.Prayer prayer) {
        var choices = byTopic(Filter.ALL);
        Set<String> excluded = new LinkedHashSet<>();
        Set<String> existing = new LinkedHashSet<>();
        for (Entry current : prayers.manageable(prayer)) {
            excluded.add(current.id());
            existing.add(textKey(current));
        }
        // The original of an edited slot belongs in the restore screen, never replace a copy implicitly.
        for (Entry base : prayers.entries(prayer, true)) {
            if (prayers.replaced(prayer, base)) excluded.add(base.id());
        }
        for (List<Entry> section : choices.values()) {
            section.removeIf(entry -> !excluded.add(entry.id()) || existing.contains(textKey(entry)));
        }
        return choices;
    }

    Entry addToPrayer(PrayerEngine.Prayer prayer, Entry item) {
        for (Entry current : prayers.manageable(prayer)) {
            if (current.id().equals(item.id()) || textKey(current).equals(textKey(item))) {
                if (!prayers.visible(prayer, current)) prayers.setVisible(prayer, current, true);
                return current;
            }
        }
        for (Entry base : prayers.entries(prayer, true)) {
            if (base.id().equals(item.id())) {
                if (prayers.replaced(prayer, base)) return null;
                prayers.restore(prayer, base);
                return base;
            }
        }
        // Membership uses one stable ID. Edits are scoped separately by DhikrEdits.
        prayers.addSource(prayer, item);
        return item;
    }

    Map<DhikrTopic, List<Entry>> byTopic(Filter filter) {
        Map<DhikrTopic, List<Entry>> groups = new java.util.EnumMap<>(DhikrTopic.class);
        for (Category category : Category.values()) {
            for (Entry entry : entries(filter, category)) {
                groups.computeIfAbsent(topic(entry, category), ignored -> new ArrayList<>()).add(entry);
            }
        }
        return groups;
    }

    Map<DhikrTopic,List<Entry>> includingHidden() {
        var groups = byTopic(Filter.ALL);
        for (Entry entry : hiddenEntries()) {
            if (edits.isCopy(entry)) continue;
            for (Category category : entry.categories()) {
                var items = groups.computeIfAbsent(topic(entry, category), ignored -> new ArrayList<>());
                if (items.stream().noneMatch(item -> item.id().equals(entry.id()))) items.add(entry);
            }
        }
        return groups;
    }

    DhikrTopic topic(Entry entry, Category category) {
        return topics.getOrDefault(entry.id(), DhikrTopic.forEntry(entry, category));
    }

    static Category firstCategory(Entry entry) {
        return EnumSet.copyOf(entry.categories()).iterator().next();
    }

    Entry entry(String id) {
        return withGoal(source(id), null);
    }

    Entry source(String id) {
        return personal.getOrDefault(id, catalogById.get(id));
    }

    private static final String GOAL = "dhikrGoal.";

    static String goalKey(Prayer prayer, String id) {
        return GOAL + (prayer == null ? "library" : prayer.name()) + "." + id;
    }

    private static boolean validGoal(String key, Object value) {
        if (!(value instanceof Integer n) || !validRepeats(n) || !key.startsWith(GOAL)) return false;
        int end = key.indexOf('.', GOAL.length());
        if (end < 0) return false;
        String scope = key.substring(GOAL.length(), end);
        if (!scope.equals("library") && PrayerDhikr.PRAYERS.stream().noneMatch(p -> p.name().equals(scope))) return false;
        return PrayerDhikr.isSource(key.substring(end + 1));
    }

    Entry withGoal(Entry base, Prayer prayer) {
        if (base == null) return null;
        int goal = isPersonal(base) ? base.repeats() : preferences.getInt(goalKey(prayer, base.id()), base.repeats());
        if (prayer != null) goal = edits.prayerGoal(prayer, base, goal);
        if (!validRepeats(goal) || goal == base.repeats()) return base;
        return new Entry(base.id(), base.title(), base.englishTitle(), base.arabic(), base.pronunciation(),
                base.meaning(), goal, base.source(), base.link(), base.categories());
    }

    int originalGoal(Entry entry, Prayer prayer) {
        Entry base = prayer == null ? source(entry.id()) : prayers.original(prayer, entry.id());
        return base.repeats();
    }

    Entry setGoal(Entry entry, Prayer prayer, int goal) {
        if (!validRepeats(goal) || isPersonal(entry) || (prayer != null && !PrayerDhikr.PRAYERS.contains(prayer))) {
            throw new IllegalArgumentException("Invalid bundled dhikr goal");
        }
        Entry base = prayer == null ? source(entry.id()) : prayers.original(prayer, entry.id());
        if (base == null) throw new IllegalArgumentException("Unknown dhikr");
        String key = goalKey(prayer, base.id());
        if (goal == base.repeats()) preferences.edit().remove(key).apply();
        else preferences.edit().putInt(key, goal).apply();
        clampCounts(prayer, base.id(), goal);
        return withGoal(base, prayer);
    }

    void clampCounts(Prayer prayer, String id, int goal) {
        if (goal == 0) return;
        if (prayer == null) {
            for (Category category : Category.values())
                counts.computeIfPresent(category.name() + ':' + id, (key, count) -> Math.min(count, goal));
        } else counts.computeIfPresent("prayer-" + prayer.name() + ':' + id, (key, count) -> Math.min(count, goal));
    }

    boolean isPersonal(Entry entry) { return personal.containsKey(entry.id()); }
    boolean favorite(Entry entry) { return favorites.contains(entry.id()); }
    boolean isHidden(Entry entry) { return hidden.contains(entry.id()); }

    boolean setHidden(Entry entry, boolean hide) {
        String id = entry.id();
        boolean changed;
        if (hide) {
            if (hidden.size() >= MAX_HIDDEN || entry(id) == null) return false;
            changed = hidden.add(id);
        } else {
            changed = hidden.remove(id);
        }
        if (changed) preferences.edit().putString(HIDDEN, new JSONArray(hidden).toString()).apply();
        return changed;
    }

    List<Entry> hiddenEntries() {
        List<Entry> result = new ArrayList<>();
        for (String id : hidden) {
            Entry hiddenEntry = entry(id);
            if (hiddenEntry != null) result.add(hiddenEntry);
        }
        return result;
    }

    boolean toggleFavorite(Entry entry) {
        if (!favorites.remove(entry.id())) {
            if (favorites.size() >= MAX_FAVORITES) return false;
            favorites.add(entry.id());
        }
        saveFavorites();
        return true;
    }

    Entry save(Entry original, String title, String arabic, int repetitions, Set<Category> categories) {
        return save(original, title, arabic, repetitions, categories, null, null);
    }

    Entry save(Entry original, String title, String arabic, int repetitions, Set<Category> categories,
               DhikrTopic topic, PrayerEngine.Prayer prayer) {
        var transaction = preferences.edit();
        Entry saved = stageSave(original, title, arabic, repetitions, categories, topic, prayer, transaction);
        transaction.apply();
        return saved;
    }

    Entry stageSave(Entry original, String title, String arabic, int repetitions, Set<Category> categories,
                    DhikrTopic topic, PrayerEngine.Prayer prayer, SharedPreferences.Editor transaction) {
        title = title.trim();
        arabic = arabic.trim();
        if (!validText(title, MAX_TITLE) || !validText(arabic, MAX_TEXT) || !validRepeats(repetitions)
                || categories.isEmpty()) throw new IllegalArgumentException("Invalid personal dhikr");
        boolean editing = original != null && isPersonal(original);
        if (original != null && !editing && original.arabic().trim().equals(arabic)
                && (original.title().trim().equals(title) || original.englishTitle().trim().equals(title))
                && (prayer != null || (categories.equals(original.categories())
                && (topic == null || topic == topic(original, firstCategory(original)))))) {
            return setGoal(original, prayer, repetitions);
        }
        if (!editing && personal.size() >= MAX_CUSTOM) return null;
        String id = editing ? original.id() : "personal-" + UUID.randomUUID();
        Entry entry = new Entry(id, title, title, arabic, "", "", repetitions, "", "", categories);
        if (editing && (original.repeats() != repetitions || !original.arabic().equals(arabic)
                || !original.categories().equals(categories))) {
            clearCounts(original);
        }
        personal.put(id, entry);
        if (topic != null) topics.put(id, topic);
        transaction.putString(PERSONAL, encodedPersonal());
        if (prayer != null) prayers.replace(prayer, original, entry, transaction);
        return entry;
    }

    void delete(Entry entry) {
        if (personal.remove(entry.id()) == null) return;
        topics.remove(entry.id());
        favorites.remove(entry.id());
        clearCounts(entry);
        var changes = preferences.edit().putString(PERSONAL, encodedPersonal())
                .putString(FAVORITES, encodedFavorites());
        prayers.onDelete(entry.id(), changes);
        edits.onDelete(entry.id(), changes);
        if (readingLists.removeEntry(entry.id())) changes.putString(DhikrLists.PREFERENCE, readingLists.encode());
        if (hidden.remove(entry.id())) changes.putString(HIDDEN, new JSONArray(hidden).toString());
        changes.apply();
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

    void reset(Entry entry, Category category) { counts.put(countKey(entry, category), 0); }

    void restoreCount(Entry entry, Category category, int value) {
        int maximum = entry.repeats() == 0 ? Integer.MAX_VALUE : entry.repeats();
        counts.putIfAbsent(countKey(entry, category), Math.max(0, Math.min(maximum, value)));
    }

    void clearPrayerCounts(Prayer prayer) {
        counts.keySet().removeIf(key -> key.startsWith("prayer-" + prayer.name() + ":"));
    }

    void countWithin(PrayerEngine.Prayer prayer) { counterPrayer = prayer; }

    private void clearCounts(Entry entry) {
        counts.keySet().removeIf(key -> key.endsWith(":" + entry.id()));
    }

    private String countKey(Entry entry, Category category) {
        if (counterPrayer != null) return "prayer-" + counterPrayer.name() + ':' + entry.id();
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
                JSONObject item = new JSONObject().put("id", entry.id()).put("title", entry.title())
                        .put("text", entry.arabic()).put("repeats", entry.repeats()).put("categories", categories);
                if (topics.containsKey(entry.id())) item.put("topic", topics.get(entry.id()).name());
                array.put(item);
            } catch (JSONException impossible) {
                throw new IllegalStateException("Cannot serialize dhikr", impossible);
            }
        }
        return array.toString();
    }

    static boolean readEntryIds(String raw, Set<String> into, int limit, boolean strict) {
        if (raw.length() > limit * 84 + 2) return false;
        try {
            JSONArray list = new JSONArray(raw);
            if (list.length() > limit) return false;
            for (int i = 0; i < list.length(); i++) {
                Object value = list.get(i);
                if (value instanceof String id && validEntryId(id) && into.add(id)) continue;
                if (strict) return false;
            }
            return true;
        } catch (JSONException invalid) {
            return false;
        }
    }

    private static boolean readPersonal(String raw, Map<String, Entry> into, Map<String, DhikrTopic> topics, boolean strict) {
        if (raw.length() > MAX_CUSTOM * (6 * (MAX_TITLE + MAX_TEXT) + 300) + 2) return false;
        try {
            JSONArray list = new JSONArray(raw);
            if (list.length() > MAX_CUSTOM) return false;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                Entry entry = readEntry(item);
                if (entry != null && into.putIfAbsent(entry.id(), entry) == null) {
                    if (item.has("topic")) {
                        try {
                            topics.put(entry.id(), DhikrTopic.valueOf(item.optString("topic")));
                        } catch (IllegalArgumentException invalid) {
                            if (strict) return false;
                        }
                    }
                    continue;
                }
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

    static boolean personalId(String id) { return PERSONAL_ID.matcher(id).matches(); }

    static boolean validEntryId(String value) { return value != null && ID.matcher(value).matches(); }

    private static boolean validRepeats(int value) { return value >= 0 && value <= MAX_REPETITIONS; }

    static boolean validPreference(String key, Object value) {
        if (key.startsWith(DhikrEdits.PREFIX)) return DhikrEdits.valid(key, value);
        if (key.startsWith("tapCount.")) return value instanceof Boolean && DhikrOrder.validScope(key.substring(9));
        if (key.startsWith(PrayerDhikr.HIDDEN_PREFIX)) return value instanceof String raw
                && PrayerDhikr.PRAYERS.stream().anyMatch(p -> key.equals(PrayerDhikr.HIDDEN_PREFIX + p.name()))
                && readEntryIds(raw, new LinkedHashSet<>(), MAX_HIDDEN, true);
        return switch (key) {
            case DhikrSectionOrder.KEY -> DhikrSectionOrder.valid(value);
            case "meanings", "tapCount", "autoNext", "completionHaptic", "autoPrayer", "quietReader", "resumeReader",
                    DhikrOrder.LOCKED -> value instanceof Boolean;
            case "font" -> value instanceof Integer font && font >= 17 && font <= 34;
            case "group" -> value instanceof Integer group && group >= 0 && group <= 3;
            case "filter" -> value instanceof String stored && Filter.fromStored(stored).name().equals(stored);
            case PERSONAL -> value instanceof String stored && readPersonal(stored, new LinkedHashMap<>(), new LinkedHashMap<>(), true);
            case PrayerDhikr.KEY -> value instanceof String stored && PrayerDhikr.valid(stored);
            case FAVORITES -> value instanceof String stored
                    && readEntryIds(stored, new LinkedHashSet<>(), MAX_FAVORITES, true);
            case HIDDEN -> value instanceof String stored
                    && readEntryIds(stored, new LinkedHashSet<>(), MAX_HIDDEN, true);
            case DhikrLists.PREFERENCE -> value instanceof String stored && DhikrLists.validPreference(stored);
            default -> validGoal(key, value) || DhikrOrder.valid(key, value);
        };
    }
}
