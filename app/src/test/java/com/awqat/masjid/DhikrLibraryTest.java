package com.awqat.masjid;

import static org.junit.Assert.*;

import android.content.Context;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import com.awqat.masjid.DhikrCatalog.Category;
import com.awqat.masjid.DhikrLibrary.Filter;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class DhikrLibraryTest {
    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
    }

    @Test public void completeHisnCollectionUsesStableIdsAndOriginalReaderFeatures() {
        var corpus = HisnAlMuslim.entries(context.getResources());
        assertEquals(302, corpus.size());
        assertEquals(302, corpus.stream().map(DhikrCatalog.Entry::id).distinct().count());
        assertEquals(133, corpus.stream().map(entry -> entry.id().split("-")[1]).distinct().count());
        assertTrue(corpus.stream().allMatch(entry -> entry.title().length() <= DhikrLibrary.MAX_TITLE
                && !entry.arabic().isBlank() && !entry.source().isBlank()));

        DhikrLibrary reader = new DhikrLibrary(context);
        var guidance = reader.entry("hisn-26-1");
        assertTrue(reader.entries(Filter.PRAYER, Category.AFTER_PRAYER).contains(guidance));
        assertTrue(DhikrLibrary.matchesSearch(guidance, DhikrLibrary.searchKey("الاستخارة")));
        assertTrue(DhikrLibrary.matchesSearch(guidance, DhikrLibrary.searchKey("Guidance")));
        assertFalse(DhikrLibrary.matchesSearch(guidance, DhikrLibrary.searchKey("زيارة القبور")));
        assertTrue(reader.toggleFavorite(guidance));
        assertTrue(new DhikrLibrary(context).entries(Filter.FAVORITES, Category.AFTER_PRAYER).contains(guidance));
        var copy = reader.save(guidance, guidance.title(), "اللهم يسّر أمري", 2, guidance.categories());
        assertTrue(reader.isPersonal(copy));
        assertEquals(guidance, reader.entry("hisn-26-1"));

        var morning = reader.entries(Filter.DAILY, Category.MORNING);
        assertTrue(morning.contains(reader.entry("hisn-27-9")));
        assertFalse(morning.contains(reader.entry("hisn-27-18")));
        assertTrue(morning.contains(reader.entry("daily-praise")));
        assertTrue(reader.entries(Filter.PRAYER, Category.IN_PRAYER).contains(reader.entry("hisn-17-1")));
        assertEquals(1, reader.countNext(reader.entry("hisn-17-1"), Category.IN_PRAYER));
        assertTrue(reader.entries(Filter.ALL, Category.TRAVEL).contains(reader.entry("hisn-119-1")));
    }

    @Test public void personalCopyAndFavoritesSurviveBackupWithoutChangingTheOriginal() throws Exception {
        DhikrLibrary writer = new DhikrLibrary(context);
        var original = writer.entries(Filter.PRAYER, Category.AFTER_PRAYER).get(0);
        var copy = writer.save(original, "دعاء شخصي", "اللهم اغفر لي", 3, Set.of(Category.AFTER_PRAYER));
        assertNotEquals(original.id(), copy.id());
        assertNotEquals(original.arabic(), copy.arabic());
        assertTrue(writer.toggleFavorite(copy));
        assertTrue(writer.toggleFavorite(original));
        writer.preferences().edit().putBoolean("tapCount", false).putString("filter", Filter.FAVORITES.name()).apply();

        var snapshot = BackupData.capture(context).encode();
        writer.preferences().edit().clear().apply();
        BackupData.decode(snapshot).restore(context);

        var reader = new DhikrLibrary(context);
        assertEquals(original, reader.entry(original.id()));
        assertEquals(copy, reader.entry(copy.id()));
        assertTrue(reader.isPersonal(copy));
        assertFalse(reader.isPersonal(original));
        assertTrue(reader.favorite(copy));
        assertTrue(reader.favorite(original));
        assertFalse(reader.preferences().getBoolean("tapCount", true));
        assertEquals(Filter.FAVORITES.name(), reader.preferences().getString("filter", ""));
        reader.delete(copy);
        assertNull(new DhikrLibrary(context).entry(copy.id()));
        assertEquals(original, new DhikrLibrary(context).entry(original.id()));
    }

    @Test public void countRespectsGoalAndSurvivesRotationWithinItsCategory() {
        DhikrLibrary writer = new DhikrLibrary(context);
        var entry = writer.save(null, "ذكر", "اللهم اغفر لي", 2, Set.of(Category.MORNING, Category.EVENING));
        assertEquals(1, writer.countNext(entry, Category.MORNING));
        assertEquals(2, writer.countNext(entry, Category.MORNING));
        assertEquals(2, writer.countNext(entry, Category.MORNING));
        assertEquals(0, writer.count(entry, Category.EVENING));
        Bundle state = new Bundle();
        writer.saveSession(state);

        DhikrLibrary recreated = new DhikrLibrary(context);
        recreated.restoreSession(state);
        assertEquals(2, recreated.count(entry, Category.MORNING));
        assertEquals(0, recreated.count(entry, Category.EVENING));
        assertEquals(0, new DhikrLibrary(context).count(entry, Category.MORNING));
        var edited = recreated.save(entry, entry.title(), entry.arabic(), 1, entry.categories());
        assertEquals(entry.id(), edited.id());
        assertEquals(0, recreated.count(edited, Category.MORNING));
        assertEquals(1, recreated.countNext(edited, Category.MORNING));
        recreated.reset(edited, Category.MORNING);
        assertEquals(0, recreated.count(edited, Category.MORNING));
    }

    @Test public void invalidRecordsAreExcludedFromRestore() {
        assertFalse(DhikrLibrary.validPreference("personalEntries", "[{\"id\":\"built-in\",\"title\":\"Test\"}]"));
        assertFalse(DhikrLibrary.validPreference("favoriteEntries", "[\"one\",\"one\"]"));
        assertFalse(DhikrLibrary.validPreference("favoriteEntries", "[\"a/b\"]"));
        assertFalse(DhikrLibrary.validPreference("filter", "UNKNOWN"));
    }

    @Test public void personalReadingListsRetainPinOrderRenamesAndReferencesAcrossBackup() throws Exception {
        DhikrLibrary writer = new DhikrLibrary(context);
        var original = writer.entry("hisn-26-1");
        var personal = writer.save(null, "My prayer", "اللهم اغفر لي", 3, Set.of(Category.AFTER_PRAYER));
        var first = writer.saveReadingList(null, "  First list  ");
        var second = writer.saveReadingList(null, "Second list");
        var third = writer.saveReadingList(null, "Third list");
        assertEquals("First list", first.name());
        assertNull(writer.saveReadingList(null, " "));
        assertFalse(writer.toggleReadingListEntry(first.id(), "unknown-entry"));
        assertTrue(writer.toggleReadingListEntry(first.id(), original.id()));
        assertTrue(writer.toggleReadingListEntry(first.id(), personal.id()));
        assertTrue(writer.toggleReadingListEntry(second.id(), personal.id()));
        assertTrue(writer.toggleReadingListPin(third.id()));
        assertTrue(writer.toggleReadingListPin(second.id()));
        assertEquals(List.of(second.id(), third.id(), first.id()),
                writer.readingLists().stream().map(DhikrLists.ReadingList::id).toList());
        var renamed = writer.saveReadingList(second.id(), "Renamed");
        assertTrue(renamed.pinned());
        assertEquals(List.of(personal.id()), renamed.entryIds());
        assertEquals(List.of(original, personal), writer.entriesInReadingList(first.id()));

        JSONObject saved = BackupData.capture(context).encode();
        writer.preferences().edit().clear().apply();
        BackupData.decode(saved).restore(context);
        DhikrLibrary restored = new DhikrLibrary(context);
        assertEquals("Renamed", restored.readingList(second.id()).name());
        assertEquals(List.of(second.id(), third.id(), first.id()),
                restored.readingLists().stream().map(DhikrLists.ReadingList::id).toList());
        assertEquals(List.of(original, personal), restored.entriesInReadingList(first.id()));

        restored.delete(personal);
        DhikrLibrary afterDelete = new DhikrLibrary(context);
        assertEquals(List.of(original), afterDelete.entriesInReadingList(first.id()));
        assertTrue(afterDelete.readingList(second.id()).entryIds().isEmpty());
        assertTrue(afterDelete.deleteReadingList(first.id()));
        assertEquals(original, afterDelete.entry(original.id()));
    }

    @Test public void readingListBackupRejectsMalformedRecordsButLocalReadRetainsValidNeighbors() throws Exception {
        String id = "list-01234567-89ab-cdef-0123-456789abcdef";
        JSONObject valid = new JSONObject().put("id", id).put("name", "Daily")
                .put("pinned", true).put("entries", new JSONArray(List.of("hisn-26-1")));
        JSONObject bad = new JSONObject().put("id", "bad-id").put("name", "Wrong ID")
                .put("pinned", false).put("entries", new JSONArray());
        String record = new JSONArray().put(valid).put(bad).toString();
        assertFalse(DhikrLibrary.validPreference(DhikrLists.PREFERENCE, record));
        assertTrue(DhikrLibrary.validPreference(DhikrLists.PREFERENCE, new JSONArray().put(valid).toString()));

        JSONObject backup = BackupData.capture(context).encode();
        backup.getJSONObject(BackupData.READER).put(DhikrLists.PREFERENCE, record);
        assertThrows(IOException.class, () -> BackupData.decode(backup));

        var preferences = context.getSharedPreferences(DhikrLibrary.STORE, Context.MODE_PRIVATE);
        preferences.edit().putString(DhikrLists.PREFERENCE, record).apply();
        assertEquals(1, new DhikrLibrary(context).readingLists().size());
        assertEquals("Daily", new DhikrLibrary(context).readingList(id).name());

        valid.put("entries", new JSONArray(List.of("hisn-26-1", "hisn-26-1")));
        assertFalse(DhikrLibrary.validPreference(DhikrLists.PREFERENCE, new JSONArray().put(valid).toString()));
    }

    @Test public void hidingDhikrSurvivesBackupWithoutLosingFavoritesOrListMembership() throws Exception {
        DhikrLibrary library = new DhikrLibrary(context);
        var original = library.entry("daily-praise");
        assertNotNull(original);
        assertTrue(original.categories().containsAll(Set.of(Category.MORNING, Category.EVENING)));
        var personal = library.save(null, "My prayer", "اللهم اغفر لي", 3, Set.of(Category.AFTER_PRAYER));
        var reading = library.saveReadingList(null, "My reading");
        assertTrue(library.toggleFavorite(original));
        assertTrue(library.toggleReadingListEntry(reading.id(), original.id()));
        assertTrue(library.toggleReadingListEntry(reading.id(), personal.id()));
        assertTrue(library.setHidden(original, true));
        assertFalse(library.setHidden(original, true));
        assertTrue(library.setHidden(personal, true));

        var backup = BackupData.capture(context).encode();
        library.preferences().edit().clear().apply();
        BackupData.decode(backup).restore(context);
        DhikrLibrary restored = new DhikrLibrary(context);
        assertEquals(original, restored.entry(original.id()));
        assertEquals(List.of(original, personal), restored.hiddenEntries());
        assertTrue(restored.favorite(original));
        assertFalse(restored.entries(Filter.ALL, Category.MORNING).contains(original));
        assertFalse(restored.entries(Filter.DAILY, Category.EVENING).contains(original));
        assertTrue(restored.entries(Filter.FAVORITES, Category.MORNING).contains(original));
        assertFalse(restored.entries(Filter.PRAYER, Category.AFTER_PRAYER).contains(personal));
        assertEquals(List.of(original.id(), personal.id()), restored.readingList(reading.id()).entryIds());
        assertEquals(List.of(original, personal), restored.entriesInReadingList(reading.id()));

        assertTrue(restored.setHidden(original, false));
        assertTrue(restored.entries(Filter.DAILY, Category.MORNING).contains(original));
        assertTrue(restored.entries(Filter.FAVORITES, Category.MORNING).contains(original));
        assertEquals(List.of(original, personal), restored.entriesInReadingList(reading.id()));
        restored.delete(personal);
        DhikrLibrary afterDelete = new DhikrLibrary(context);
        assertTrue(afterDelete.hiddenEntries().isEmpty());
        assertEquals(List.of(original), afterDelete.entriesInReadingList(reading.id()));
        assertFalse(DhikrLibrary.validPreference("hiddenEntries", "[\"invalid/id\"]"));
        assertFalse(DhikrLibrary.validPreference("hiddenEntries", "[\"daily-praise\",\"daily-praise\"]"));
    }
}
