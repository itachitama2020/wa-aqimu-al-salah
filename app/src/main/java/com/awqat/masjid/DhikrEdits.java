package com.awqat.masjid;

import android.content.SharedPreferences;

import com.awqat.masjid.DhikrCatalog.Entry;
import com.awqat.masjid.PrayerEngine.Prayer;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** A displayed copy keeps the stable library slot for order, membership and scoped preferences. */
final class DhikrEdits {
    static final String PREFIX = "scopedDhikr.";
    private static final String GLOBAL = "*", MINE = "MINE";
    private static final String TEXT = "text", GOAL = "goal", HIDE = "hide", SOURCE = "source", ORIGIN = "origin";
    private final Map<String,Map<String,String>> tables = new LinkedHashMap<>();
    private final DhikrLibrary library;

    DhikrEdits(DhikrLibrary library) {
        this.library = library;
        library.preferences().getAll().forEach((key, raw) -> {
            if (key.startsWith(PREFIX)) {
                var values = decode(key, raw);
                if (values != null) tables.put(key, values);
            }
        });
    }

    private static String key(String field, String scope) { return PREFIX + field + "." + scope; }

    static boolean valid(String key, Object raw) { return decode(key, raw) != null; }

    private static Map<String,String> decode(String key, Object raw) {
        if (!key.startsWith(PREFIX) || !(raw instanceof String json) || json.length() > 300000) return null;
        int split = key.indexOf('.', PREFIX.length());
        if (split < 0) return null;
        String field = key.substring(PREFIX.length(), split);
        String scope = key.substring(split + 1);
        if (!GLOBAL.equals(scope) && !MINE.equals(scope) && !DhikrOrder.validScope(scope)) return null;
        boolean meta = SOURCE.equals(field) || ORIGIN.equals(field);
        if (meta ? !GLOBAL.equals(scope) : !TEXT.equals(field) && !GOAL.equals(field) && !HIDE.equals(field)) return null;
        try {
            JSONObject data = new JSONObject(json);
            if (data.length() > (meta ? DhikrLibrary.MAX_CUSTOM : DhikrLibrary.MAX_HIDDEN)) return null;
            var result = new LinkedHashMap<String,String>();
            var ids = data.keys();
            while (ids.hasNext()) {
                String id = ids.next();
                if (!(data.get(id) instanceof String value) || !DhikrLibrary.validEntryId(id)
                        || (meta && !DhikrLibrary.personalId(id))) return null;
                boolean valid = switch (field) {
                    case SOURCE -> DhikrLibrary.validEntryId(value) && !value.equals(id);
                    case ORIGIN -> value.matches("[0-5]");
                    case TEXT -> value.equals(id) || DhikrLibrary.personalId(value);
                    case HIDE -> value.equals("0") || value.equals("1");
                    case GOAL -> value.equals("-1") || value.matches("[0-9]{1,4}");
                    default -> false;
                };
                if (!valid) return null;
                result.put(id, value);
            }
            return result;
        } catch (JSONException invalid) { return null; }
    }

    private Map<String,String> table(String field, String scope) {
        return tables.getOrDefault(key(field, scope), Collections.emptyMap());
    }

    private String value(String field, String scope, String id) {
        return table(field, scope).getOrDefault(id, table(field, GLOBAL).get(id));
    }

    private void persist(SharedPreferences.Editor edit, String name) {
        var values = tables.get(name);
        if (values == null || values.isEmpty()) edit.remove(name);
        else edit.putString(name, new JSONObject(values).toString());
    }

    private void put(SharedPreferences.Editor edit, String field, String scope, String id, String value, boolean all) {
        if (all) {
            tables.forEach((name, rows) -> {
                if (name.startsWith(key(field, "")) && rows.remove(id) != null) persist(edit, name);
            });
        }
        String name = key(field, all ? GLOBAL : scope);
        if (value != null) tables.computeIfAbsent(name, ignored -> new LinkedHashMap<>()).put(id, value);
        else if (tables.containsKey(name)) tables.get(name).remove(id);
        persist(edit, name);
    }

    private static Prayer prayer(String scope) {
        for (Prayer p : PrayerDhikr.PRAYERS) if (p.name().equals(scope)) return p;
        return null;
    }

    List<Entry> mine() { return library.personalEntries(); }

    boolean isCopy(Entry entry) { return table(SOURCE, GLOBAL).containsKey(entry.id()); }

    int origin(Entry entry) { return Integer.parseInt(table(ORIGIN, GLOBAL).getOrDefault(entry.id(), "-1")); }

    void setOrigin(Entry entry, int index) {
        if (!library.isPersonal(entry) || index < -1 || index > 5) throw new IllegalArgumentException("Invalid origin");
        var edit = library.preferences().edit();
        put(edit, ORIGIN, GLOBAL, entry.id(), index == -1 ? null : Integer.toString(index), false);
        edit.apply();
    }

    Entry base(String scope, Entry entry) {
        if (entry == null || MINE.equals(scope)) return entry;
        if (isCopy(entry)) {
            // A copy explicitly added from My Adhkar is an independent member, even after restoration.
            if ("FAVORITES".equals(scope) && library.favorite(entry)) return entry;
            var list = library.readingList(scope);
            if (list != null && list.entryIds().contains(entry.id())) return entry;
        }
        String id = table(SOURCE, GLOBAL).getOrDefault(entry.id(), entry.id());
        Prayer p = prayer(scope);
        Entry base = p == null ? library.source(id) : library.prayers.original(p, id);
        return base == null ? entry : base;
    }

    int prayerGoal(Prayer prayer, Entry base, int legacy) {
        String target = value(GOAL, prayer.name(), base.id());
        return target == null ? legacy : target.equals("-1") ? base.repeats() : Integer.parseInt(target);
    }

    Entry resolve(String scope, Entry entry) {
        if (entry == null || MINE.equals(scope)) return entry;
        Entry original = base(scope, entry);
        String id = original.id();
        String replacement = value(TEXT, scope, id);
        Entry copy = replacement == null || id.equals(replacement) ? null : library.source(replacement);
        String target = value(GOAL, scope, id);
        Entry current = copy != null ? copy : target == null ? library.withGoal(original, prayer(scope)) : original;
        if (target == null || target.equals("-1")) return current;
        int repeats = Integer.parseInt(target);
        if (current.repeats() == repeats) return current;
        return new Entry(current.id(), current.title(), current.englishTitle(), current.arabic(), current.pronunciation(),
                current.meaning(), repeats, current.source(), current.link(), current.categories());
    }

    boolean hidden(String scope, Entry entry) {
        if ("FAVORITES".equals(scope) || MINE.equals(scope) || DhikrLists.validId(scope)) return false;
        Entry root = base(scope, entry);
        String flag = value(HIDE, scope, root.id());
        if (flag != null) return flag.equals("1");
        Prayer p = prayer(scope);
        return p == null ? library.isHidden(root) : !library.prayers.visible(p, root);
    }

    void hide(String scope, Entry entry, boolean hide, boolean all) {
        Entry root = base(scope, entry);
        if (all && !hide) {
            clearLegacyHidden(root);
        } else if (!hide && prayer(scope) != null && !library.prayers.visible(prayer(scope), root)) {
            library.prayers.setVisible(prayer(scope), root, true);
        }
        var edit = library.preferences().edit();
        put(edit, HIDE, scope, root.id(), hide ? "1" : all ? null : "0", all);
        edit.apply();
    }

    private void clearLegacyHidden(Entry entry) {
        if (library.isHidden(entry)) library.setHidden(entry, false);
        for (Prayer p : PrayerDhikr.PRAYERS) {
            if (!library.prayers.visible(p, entry)) library.prayers.setVisible(p, entry, true);
        }
    }

    Entry setGoal(String scope, Entry entry, int repeats, boolean all) {
        if (repeats < 0 || repeats > DhikrLibrary.MAX_REPETITIONS) throw new IllegalArgumentException("Invalid goal");
        if (MINE.equals(scope) && library.isPersonal(entry)) {
            return updateMine(entry, entry.title(), entry.arabic(), repeats, null, all);
        }
        Entry root = base(scope, entry);
        var edit = library.preferences().edit();
        put(edit, GOAL, scope, root.id(), Integer.toString(repeats), all);
        edit.apply();
        if (all) {
            for (Prayer p : PrayerDhikr.PRAYERS) library.clampCounts(p, entry.id(), repeats);
        }
        library.clampCounts(all ? null : prayer(scope), entry.id(), repeats);
        return resolve(scope, entry);
    }

    Entry replace(String scope, Entry original, String title, String text, int repeats, DhikrTopic topic, boolean all) {
        if (MINE.equals(scope) && library.isPersonal(original)) {
            return updateMine(original, title, text, repeats, topic, all);
        }
        Entry root = base(scope, original);
        String id = root.id();
        DhikrTopic subject = topic == null ? library.topic(original, DhikrLibrary.firstCategory(original)) : topic;
        if (original.arabic().trim().equals(text.trim()) && (original.title().trim().equals(title.trim())
                || original.englishTitle().trim().equals(title.trim()))
                && subject == library.topic(original, DhikrLibrary.firstCategory(original))) {
            return setGoal(scope, original, repeats, all);
        }
        String local = table(TEXT, all ? GLOBAL : scope).get(id);
        Entry existing = isCopy(original) && original.id().equals(local) ? original : null;
        var edit = library.preferences().edit();
        Entry copy = library.stageSave(existing, title, text, repeats, EnumSet.of(subject.category), subject, null, edit);
        if (copy == null) return null;
        put(edit, SOURCE, GLOBAL, copy.id(), id, false);
        put(edit, TEXT, scope, id, copy.id(), all);
        put(edit, GOAL, scope, id, Integer.toString(repeats), all);
        if (origin(original) >= 0) put(edit, ORIGIN, GLOBAL, copy.id(), Integer.toString(origin(original)), false);
        edit.apply();
        return copy;
    }

    private Entry updateMine(Entry entry, String title, String text, int repeats, DhikrTopic topic, boolean all) {
        var transaction = library.preferences().edit();
        Entry saved = library.stageSave(entry, title, text, repeats, topic == null ? entry.categories()
                : EnumSet.of(topic.category), topic, null, transaction);
        String id = table(SOURCE, GLOBAL).getOrDefault(entry.id(), entry.id());
        if (all) {
            if (isCopy(entry)) put(transaction, TEXT, GLOBAL, id, saved.id(), true);
            put(transaction, GOAL, GLOBAL, id, Integer.toString(repeats), true);
        } else if (entry.repeats() != repeats && isCopy(entry)) {
            // Updating a personal copy must only change the sections still using that exact copy.
            for (String name : new ArrayList<>(tables.keySet())) {
                if (name.startsWith(key(TEXT, "")) && entry.id().equals(tables.get(name).get(id))) {
                    String scope = name.substring(name.lastIndexOf('.') + 1);
                    put(transaction, GOAL, scope, id, Integer.toString(repeats), false);
                }
            }
        }
        transaction.apply();
        return saved;
    }

    boolean hasOverride(String scope, Entry entry) {
        Entry root = base(scope, entry);
        Entry current = resolve(scope, entry);
        Prayer p = prayer(scope);
        return hidden(scope, entry) || !root.id().equals(current.id()) || root.repeats() != current.repeats()
                || (p != null && library.prayers.restorable(p, root) != null);
    }

    void restore(String scope, Entry entry, boolean all) {
        Entry original = base(scope, entry);
        Prayer p = prayer(scope);
        if (p != null) {
            Entry prior = library.prayers.restorable(p, original);
            if (prior != null) {
                library.prayers.restore(p, prior);
                original = prior;
            }
        }
        String id = original.id();
        if (all) {
            clearLegacyHidden(original);
            for (Prayer daily : PrayerDhikr.PRAYERS) library.prayers.restore(daily, original);
        }
        var edit = library.preferences().edit();
        if (all) edit.remove(DhikrLibrary.goalKey(null, id));
        put(edit, TEXT, scope, id, all || !table(TEXT, GLOBAL).containsKey(id) ? null : id, all);
        put(edit, GOAL, scope, id, all ? null : "-1", all);
        put(edit, HIDE, scope, id, all ? null : "0", all);
        edit.apply();
    }

    void dropScope(String scope) {
        var edit = library.preferences().edit();
        for (String field : new String[]{TEXT, GOAL, HIDE}) {
            tables.remove(key(field, scope));
            edit.remove(key(field, scope));
        }
        edit.apply();
    }

    void reset(String scope) {
        Prayer p = prayer(scope);
        if (p != null) library.prayers.restoreAll(p);
        dropScope(scope);
        var edit = library.preferences().edit();
        for (String field : new String[]{TEXT, GOAL, HIDE}) {
            var rows = new LinkedHashMap<String,String>();
            for (String id : table(field, GLOBAL).keySet()) {
                rows.put(id, field.equals(TEXT) ? id : field.equals(GOAL) ? "-1" : "0");
            }
            if (p == null && field.equals(HIDE)) {
                for (Entry entry : library.hiddenEntries()) rows.put(entry.id(), "0");
            }
            if (p == null && field.equals(GOAL)) {
                String prefix = DhikrLibrary.goalKey(null, "");
                for (String k : library.preferences().getAll().keySet()) {
                    if (k.startsWith(prefix)) rows.put(k.substring(prefix.length()), "-1");
                }
            }
            if (!rows.isEmpty()) {
                tables.put(key(field, scope), rows);
                persist(edit, key(field, scope));
            }
        }
        edit.apply();
    }

    private static boolean blocked(String name, String id, String value) {
        return name.startsWith(key(TEXT, "")) && !id.equals(value)
                || name.startsWith(key(HIDE, "")) && "1".equals(value);
    }

    List<Entry> blocked() {
        var result = new LinkedHashMap<String,Entry>();
        for (Entry e : library.hiddenEntries()) result.put(e.id(), e);
        for (Prayer p : PrayerDhikr.PRAYERS) {
            for (Entry e : library.prayers.manageable(p)) {
                if (!library.prayers.visible(p, e)) result.put(e.id(), e);
            }
            for (Entry e : library.prayers.entries(p, true)) {
                if (library.prayers.replaced(p, e)) result.put(e.id(), e);
            }
        }
        tables.forEach((name, rows) -> rows.forEach((id, val) -> {
            if (blocked(name, id, val)) result.computeIfAbsent(id, library::source);
        }));
        return new ArrayList<>(result.values());
    }

    List<String> blockedScopes(Entry entry) {
        var scopes = new LinkedHashSet<String>();
        if (library.isHidden(entry)) scopes.add(GLOBAL);
        for (Prayer p : PrayerDhikr.PRAYERS) {
            if (library.prayers.replaced(p, entry) || (!library.isHidden(entry) && !library.prayers.visible(p, entry))) {
                scopes.add(p.name());
            }
        }
        tables.forEach((name, rows) -> {
            String val = rows.get(entry.id());
            if (val != null && blocked(name, entry.id(), val)) scopes.add(name.substring(name.lastIndexOf('.') + 1));
        });
        return new ArrayList<>(scopes);
    }

    void unblock(String scope, Entry entry) {
        if (GLOBAL.equals(scope)) {
            if (library.isHidden(entry)) library.setHidden(entry, false);
        } else {
            Prayer p = prayer(scope);
            if (p != null) {
                if (library.prayers.replaced(p, entry)) library.prayers.restore(p, entry);
                if (!library.prayers.visible(p, entry)) library.prayers.setVisible(p, entry, true);
            }
        }
        String id = entry.id();
        var edit = library.preferences().edit();
        if (table(TEXT, scope).containsKey(id) && !id.equals(table(TEXT, scope).get(id))) {
            put(edit, TEXT, scope, id, null, false);
            put(edit, GOAL, scope, id, null, false);
        }
        put(edit, HIDE, scope, id, null, false);
        edit.apply();
    }

    void unhide(Entry entry) {
        for (String scope : blockedScopes(entry)) unblock(scope, entry);
    }

    void onDelete(String id, SharedPreferences.Editor edit) {
        tables.forEach((name, rows) -> {
            if (name.startsWith(key(TEXT, ""))) {
                String scope = name.substring(name.lastIndexOf('.') + 1);
                rows.forEach((root, copy) -> {
                    if (id.equals(copy)) {
                        var goals = tables.get(key(GOAL, scope));
                        if (goals != null && goals.remove(root) != null) persist(edit, key(GOAL, scope));
                    }
                });
            }
            boolean changed = rows.remove(id) != null;
            if (rows.values().removeIf(id::equals) || changed) persist(edit, name);
        });
    }
}
