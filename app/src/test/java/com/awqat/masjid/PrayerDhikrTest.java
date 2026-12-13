package com.awqat.masjid;

import static org.junit.Assert.*;
import static com.awqat.masjid.PrayerEngine.Prayer.*;

import android.content.Context;
import android.os.Bundle;

import com.awqat.masjid.DhikrCatalog.Category;
import com.awqat.masjid.DhikrLibrary.Filter;

import java.util.HashSet;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class PrayerDhikrTest {
    private Context context;
    private DhikrLibrary reader;

    @Before public void before() {
        context = RuntimeEnvironment.getApplication();
        reader = new DhikrLibrary(context);
    }

    @Test public void directoryIncludesAllVisibleSectionsAndSpecificGeneralTopics() {
        var sections = reader.byTopic(Filter.ALL);
        assertEquals(DhikrTopic.values().length, sections.size());
        var actual = new HashSet<DhikrCatalog.Entry>();
        sections.values().forEach(actual::addAll);
        var expected = new HashSet<DhikrCatalog.Entry>();
        for (Category category : Category.values()) expected.addAll(reader.entries(Filter.ALL, category));
        assertEquals(expected, actual);
        assertTrue(sections.get(DhikrTopic.MARKET).contains(reader.entry("hisn-99-1")));
        assertTrue(sections.get(DhikrTopic.MOSQUE).contains(reader.entry("mosque-enter")));
        assertTrue(sections.get(DhikrTopic.MOSQUE).contains(reader.entry("hisn-14-1")));
        assertTrue(sections.get(DhikrTopic.TOILET).contains(reader.entry("hisn-6-1")));
        assertTrue(sections.get(DhikrTopic.CLOTHING).contains(reader.entry("hisn-2-1")));
        assertTrue(sections.get(DhikrTopic.HOUSE).contains(reader.entry("hisn-11-1")));
        assertTrue(sections.get(DhikrTopic.WITR).contains(reader.entry("prayer-witr")));
        assertTrue(sections.get(DhikrTopic.ISTIKHARA).contains(reader.entry("hisn-26-1")));
    }

    @Test public void afterSalamVariesOnlyWhereSupportedAndLeavesOriginalCountsAlone() {
        assertEquals(5, PrayerDhikr.PRAYERS.size());
        assertFalse(PrayerDhikr.PRAYERS.contains(SUNRISE));
        for (var prayer : PrayerDhikr.PRAYERS) {
            var entries = reader.prayers.entries(prayer, false);
            assertEquals(entries, reader.prayers.entries(prayer, true));
            var ids = entries.stream().map(DhikrCatalog.Entry::id).toList();
            boolean twilight = prayer == FAJR || prayer == MAGHRIB;
            assertEquals("prayer-seek-forgiveness", ids.get(0));
            assertEquals(3, entries.get(0).repeats());
            assertEquals(prayer == FAJR, ids.contains("fajr-benefit"));
            assertEquals(twilight, ids.contains("hisn-25-7"));
            assertTrue(ids.contains("prayer-kursi"));
            assertFalse(ids.contains("hisn-26-1"));
            assertFalse(ids.contains("prayer-witr"));
            assertFalse(ids.contains("prayer-takbir-alternative"));
            for (String id : new String[]{"prayer-ikhlas", "prayer-nas", "prayer-falaq"}) {
                assertEquals(twilight ? 3 : 1, entries.get(ids.indexOf(id)).repeats());
                assertEquals(1, reader.entry(id).repeats());
            }
        }
    }

    @Test public void independentEditsCountAndRestorationSurviveBackup() throws Exception {
        var original = reader.prayers.entries(FAJR, true).get(0);
        reader.toggleFavorite(original);
        var list = reader.saveReadingList(null, "وردي");
        reader.toggleReadingListEntry(list.id(), original.id());
        reader.countWithin(FAJR);
        reader.countNext(original, Category.AFTER_PRAYER);
        Bundle state = new Bundle();
        reader.saveSession(state);
        var copy = reader.save(original, "نسختي", "أستغفر الله", 7, original.categories(), DhikrTopic.AFTER, FAJR);
        var addition = reader.addToPrayer(FAJR, reader.entry("parents"));
        reader.prayers.remove(DHUHR, original);
        var snapshot = BackupData.capture(context).encode();
        reader.preferences().edit().clear().apply();
        BackupData.decode(snapshot).restore(context);
        reader = new DhikrLibrary(context);
        reader.restoreSession(state);
        reader.countWithin(DHUHR);
        assertEquals(0, reader.count(original, Category.AFTER_PRAYER));
        reader.countWithin(FAJR);
        assertEquals(1, reader.count(original, Category.AFTER_PRAYER));
        assertEquals(copy, reader.prayers.entries(FAJR, false).get(0));
        assertFalse(reader.prayers.entries(DHUHR, false).contains(original));
        assertTrue(reader.prayers.entries(ASR, false).contains(original));
        reader.prayers.restore(FAJR, original);
        assertEquals(original, reader.prayers.entries(FAJR, false).get(0));
        assertTrue(reader.prayers.entries(FAJR, false).contains(addition));
        reader.prayers.restoreAll(FAJR);
        assertEquals(reader.prayers.entries(FAJR, true), reader.prayers.entries(FAJR, false));
        assertEquals(addition, reader.entry(addition.id()));
        assertEquals(copy, reader.entry(copy.id()));
        assertTrue(reader.favorite(original));
        assertTrue(reader.entriesInReadingList(list.id()).contains(original));
        assertFalse(reader.prayers.entries(DHUHR, false).contains(original));
    }

    @Test public void restoredOnlyForOnePrayerAndDeleteRemovesReferences() {
        var original = reader.entry("prayer-peace");
        reader.setHidden(original, true);
        reader.prayers.restore(MAGHRIB, original);
        assertTrue(reader.prayers.entries(MAGHRIB, false).contains(original));
        assertFalse(reader.prayers.entries(ASR, false).contains(original));
        assertTrue(reader.isHidden(original));
        var copy = reader.save(null, "ذكر", "الحمد لله", 1, Set.of(Category.AFTER_PRAYER), DhikrTopic.AFTER, ASR);
        reader.delete(copy);
        assertFalse(reader.preferences().getString(PrayerDhikr.KEY, "").contains(copy.id()));
        assertFalse(new DhikrLibrary(context).prayers.entries(ASR, false).contains(copy));
    }

    @Test public void allFiveListsCanDivergeAndRestoreWithoutCrossingPrayerBoundaries() {
        var original = reader.entry("prayer-peace");
        int n = 0;
        for (var prayer : PrayerDhikr.PRAYERS) {
            var copy = reader.save(original, prayer.label, "ذكر " + prayer.label, ++n, original.categories(),
                    DhikrTopic.AFTER, prayer);
            assertFalse(reader.availableForPrayer(prayer).values().stream()
                    .anyMatch(items -> items.contains(original)));
            assertEquals(copy, reader.prayers.entries(prayer, false).get(1));
            var custom = reader.addToPrayer(prayer, reader.entry("parents"));
            assertEquals(custom, reader.addToPrayer(prayer, reader.entry("parents")));
        }
        reader = new DhikrLibrary(context);
        for (var prayer : PrayerDhikr.PRAYERS) {
            var current = reader.prayers.entries(prayer, false);
            assertEquals(prayer.label, current.get(1).title());
            assertEquals(1, current.stream().filter(e -> e.title().equals(reader.entry("parents").title())).count());
            reader.prayers.restoreAll(prayer);
            assertEquals(original, reader.prayers.entries(prayer, false).get(1));
        }
    }

    @Test public void reusingLibraryTextOnlyCopiesItAfterAnEdit() {
        var parents = reader.entry("parents");
        assertTrue(DhikrLibrary.matchesSearch(parents, DhikrLibrary.searchKey("الوالدين")));
        for (var prayer : PrayerDhikr.PRAYERS) assertEquals(parents, reader.addToPrayer(prayer, parents));
        reader = new DhikrLibrary(context);
        assertFalse(reader.preferences().contains("personalEntries"));
        var edited = reader.save(parents, "تعديل", "رب اغفر لي", 2,
                Set.of(Category.AFTER_PRAYER), DhikrTopic.AFTER, FAJR);
        reader = new DhikrLibrary(context);
        assertTrue(reader.prayers.entries(FAJR, false).contains(edited));
        assertFalse(reader.prayers.entries(FAJR, false).contains(parents));
        assertTrue(reader.prayers.entries(ISHA, false).contains(parents));
        assertEquals(parents, reader.entry("parents"));
    }

    @Test public void changeOnlyGoalInLibraryAndPrayersWithoutCopyingText() throws Exception {
        var original = reader.entry("prayer-ikhlas");
        var list = reader.saveReadingList(null, "وردي");
        reader.toggleReadingListEntry(list.id(), original.id());
        reader.toggleFavorite(original);
        var saved = reader.save(original, original.title(), original.arabic(), 8, original.categories());
        assertEquals(original.id(), saved.id());
        assertEquals(original.link(), saved.link());
        assertEquals(8, reader.entriesInReadingList(list.id()).get(0).repeats());
        assertEquals(8, reader.entries(Filter.FAVORITES, Category.AFTER_PRAYER).get(0).repeats());
        assertEquals(3, reader.prayers.original(FAJR, original.id()).repeats());
        assertEquals(1, reader.prayers.original(ASR, original.id()).repeats());
        for (var prayer : PrayerDhikr.PRAYERS) {
            var base = reader.prayers.original(prayer, original.id());
            reader.save(base, base.englishTitle(), base.arabic(), 10 + prayer.ordinal(),
                    base.categories(), DhikrTopic.AFTER, prayer);
        }
        var snapshot = BackupData.capture(context).encode();
        reader.preferences().edit().clear().apply();
        BackupData.decode(snapshot).restore(context);
        reader = new DhikrLibrary(context);
        assertFalse(reader.preferences().contains("personalEntries"));
        assertEquals(8, reader.entry(original.id()).repeats());
        for (var prayer : PrayerDhikr.PRAYERS) {
            var base = reader.prayers.original(prayer, original.id());
            var active = reader.prayers.entries(prayer, false).stream()
                    .filter(item -> item.id().equals(original.id())).findFirst().orElseThrow();
            assertEquals(10 + prayer.ordinal(), active.repeats());
            assertTrue(reader.prayers.needsRestore(prayer, base));
            assertEquals(prayer == FAJR || prayer == MAGHRIB ? 3 : 1, base.repeats());
            if (prayer == FAJR) reader.prayers.restore(prayer, base);
            else reader.prayers.restoreAll(prayer);
            assertFalse(reader.prayers.needsRestore(prayer, base));
            assertTrue(reader.prayers.entries(prayer, false).contains(base));
        }
        assertEquals(saved, reader.entry(original.id()));
        assertEquals(original, reader.setGoal(saved, null, 1));
        assertFalse(reader.preferences().contains(DhikrLibrary.goalKey(null, original.id())));
    }

    @Test public void openAndLowerGoalsPreserveProgressOnlyUpToCurrentTarget() {
        var base = reader.entry("hisn-25-7");
        for (var prayer : new PrayerEngine.Prayer[]{FAJR, MAGHRIB}) {
            reader.countWithin(prayer);
            for (int i = 0; i < 4; i++) reader.countNext(base, Category.AFTER_PRAYER);
        }
        reader.setGoal(base, FAJR, 2);
        assertEquals(4, reader.count(base, Category.AFTER_PRAYER));
        reader.countWithin(FAJR);
        var open = reader.setGoal(base, FAJR, 0);
        assertEquals(2, reader.count(open, Category.AFTER_PRAYER));
        assertEquals(3, reader.countNext(open, Category.AFTER_PRAYER));
        reader.setGoal(base, FAJR, 9999);
        assertEquals(3, reader.count(open, Category.AFTER_PRAYER));
        assertFalse(reader.preferences().contains("personalEntries"));
        assertFalse(DhikrLibrary.validPreference(DhikrLibrary.goalKey(FAJR, base.id()), -1));
        assertFalse(DhikrLibrary.validPreference(DhikrLibrary.goalKey(ASR, base.id()), 10000));
        assertFalse(DhikrLibrary.validPreference(DhikrLibrary.goalKey(SUNRISE, base.id()), 3));
        assertFalse(DhikrLibrary.validPreference(DhikrLibrary.goalKey(null, "garbage"), 1));
        assertTrue(DhikrLibrary.validPreference(DhikrLibrary.goalKey(null, base.id()), 0));
    }

    @Test public void additionalSourceGoalIsIndependentAndRemovedWithItsSlot() {
        var entry = reader.entry("parents");
        reader.addToPrayer(ISHA, entry);
        var active = reader.save(entry, entry.title(), entry.arabic(), 15, Set.of(Category.AFTER_PRAYER),
                DhikrTopic.AFTER, ISHA);
        assertEquals(entry.id(), active.id());
        assertTrue(reader.prayers.entries(ISHA, false).contains(active));
        assertEquals(entry, reader.entry(entry.id()));
        reader.prayers.remove(ISHA, active);
        reader.addToPrayer(ISHA, entry);
        assertTrue(reader.prayers.entries(ISHA, false).contains(entry));
        assertFalse(reader.preferences().contains("personalEntries"));
    }

    @Test public void invalidPrayerAndSlotReferencesFailClosed() {
        for (String raw : new String[]{"{}", "[[1,2,3]]", "[['SUNRISE','prayer-help','']]",
                "[['FAJR','prayer-witr','']]", "[['ASR','prayer-help','prayer-kursi']]",
                "[['FAJR','prayer-help',''],['FAJR','prayer-help','']]"}) {
            assertFalse(DhikrLibrary.validPreference(PrayerDhikr.KEY, raw));
            reader.preferences().edit().putString(PrayerDhikr.KEY, raw).apply();
            assertEquals(reader.prayers.entries(FAJR, true), new DhikrLibrary(context).prayers.entries(FAJR, false));
        }
    }
}
