package com.awqat.masjid;

import static org.junit.Assert.*;

import android.content.Context;

import com.awqat.masjid.DhikrCatalog.Entry;
import com.awqat.masjid.PrayerEngine.Prayer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class DhikrEditsTest {
    private Context context;
    private DhikrLibrary library;
    private DhikrEdits edits;
    private Entry original;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        library = new DhikrLibrary(context);
        edits = library.edits;
        original = library.entry("prayer-ikhlas");
    }

    @Test public void goalsNeverCreateCopiesAndResetRespectsPrayerSpecificDefaults() {
        assertEquals(3, edits.resolve("FAJR", original).repeats());
        edits.setGoal("FAJR", original, 11, false);
        assertEquals(11, edits.resolve("FAJR", original).repeats());
        assertEquals(3, edits.resolve("MAGHRIB", original).repeats());
        edits.setGoal("AFTER", original, 20, true);
        assertEquals(20, edits.resolve("FAJR", original).repeats());
        edits.reset("FAJR");
        assertEquals(3, edits.resolve("FAJR", original).repeats());
        assertEquals(20, edits.resolve("MAGHRIB", original).repeats());
        edits.restore("MAGHRIB", original, true);
        assertEquals(3, edits.resolve("MAGHRIB", original).repeats());
        assertEquals(original, edits.resolve("ALL", original));
        assertTrue(edits.mine().isEmpty());
    }

    @Test public void hiddenInOneTopicDoesNotHideEverywhereAndGlobalHideExemptsPrivateViews() {
        var list = library.saveReadingList(null, "خاص");
        library.toggleReadingListEntry(list.id(), original.id());
        library.toggleFavorite(original);
        edits.hide("AFTER", original, true, false);
        assertTrue(edits.hidden("AFTER", original));
        assertFalse(edits.hidden("ALL", original));
        edits.hide("FAJR", original, true, true);
        assertTrue(edits.hidden("ALL", original));
        assertFalse(edits.hidden("FAVORITES", original));
        assertFalse(edits.hidden(list.id(), original));
        edits.hide("FAJR", original, false, false);
        assertFalse(edits.hidden("FAJR", original));
        assertTrue(edits.hidden("ISHA", original));
        edits.unhide(original);
        assertFalse(edits.hidden("ISHA", original));
        assertTrue(edits.blocked().isEmpty());
    }

    @Test public void personalVersionAndBlockedOriginalSurviveBackupWithoutLeakingIntoUnrelatedSections() throws Exception {
        var copy = edits.replace("FAJR", original, "عنوان", "نسخة الفجر", 8, DhikrTopic.AFTER, false);
        edits.setOrigin(copy, 4);
        var backup = BackupData.capture(context).encode();
        library.preferences().edit().clear().apply();
        BackupData.decode(backup).restore(context);
        var restored = new DhikrLibrary(context);
        assertEquals(4, restored.edits.origin(copy));
        assertEquals(copy, restored.edits.resolve("FAJR", original));
        assertEquals(original, restored.edits.resolve("ALL", original));
        assertTrue(restored.edits.blocked().contains(original));
        assertTrue(restored.edits.blockedScopes(original).contains("FAJR"));
        assertFalse(restored.includingHidden().get(DhikrTopic.AFTER).contains(copy));
        restored.edits.unblock("FAJR", original);
        assertEquals(original.id(), restored.edits.resolve("FAJR", original).id());
        assertEquals(3, restored.edits.resolve("FAJR", original).repeats());
        assertTrue(restored.edits.mine().contains(copy));
        assertTrue(restored.edits.blocked().isEmpty());
    }

    @Test public void deletionRemovesReplacementsAndRevealsTheOriginal() {
        var list = library.saveReadingList(null, "مكتبتي");
        library.toggleReadingListEntry(list.id(), original.id());
        var copy = edits.replace("FAJR", original, "عنوان", "نص جديد", 8, DhikrTopic.AFTER, true);
        assertEquals(copy, edits.resolve(list.id(), original));
        assertEquals(copy, edits.resolve("FAVORITES", original));
        assertEquals(original.id(), edits.base(list.id(), copy).id());
        edits.reset("FAJR");
        assertEquals(original.id(), edits.resolve("FAJR", original).id());
        assertEquals(copy, edits.resolve("ISHA", original));
        library.delete(copy);
        edits = new DhikrLibrary(context).edits;
        assertTrue(edits.mine().isEmpty());
        assertTrue(edits.blocked().isEmpty());
        assertEquals(original, edits.resolve("ALL", original));
        assertEquals(3, edits.resolve("MAGHRIB", original).repeats());
    }

    @Test public void oldPrayerVisibilityAndReplacementsAreRecoverable() {
        library.prayers.setVisible(Prayer.ISHA, original, false);
        var old = library.save(original, "قديمة", "صيغة قديمة", 5, original.categories(), DhikrTopic.AFTER, Prayer.ASR);
        edits = new DhikrLibrary(context).edits;
        assertTrue(edits.hidden("ISHA", original));
        assertTrue(edits.blockedScopes(original).contains("ISHA"));
        assertTrue(edits.blockedScopes(original).contains("ASR"));
        edits.unhide(original);
        var fresh = new DhikrLibrary(context);
        assertFalse(fresh.edits.hidden("ISHA", original));
        assertTrue(fresh.prayers.entries(Prayer.ASR, false).contains(original));
        assertTrue(fresh.edits.mine().contains(old));
    }

    @Test public void rejectsMalformedBackupValues() {
        assertFalse(DhikrLibrary.validPreference("scopedDhikr.goal.FAJR", "{\"prayer-peace\":\"10000\"}"));
        assertFalse(DhikrLibrary.validPreference("scopedDhikr.text.ALL", "{\"prayer-peace\":\"prayer-help\"}"));
        assertFalse(DhikrLibrary.validPreference("scopedDhikr.hide.UNKNOWN", "{}"));
        assertFalse(DhikrLibrary.validPreference("scopedDhikr.origin.*", "{\"prayer-peace\":\"6\"}"));
    }

    @Test public void editingMineUpdatesTheExactCopyAndNeverAddsAnotherItem() {
        var copy = edits.replace("FAJR", original, "نسخة", "الفجر", 8, DhikrTopic.AFTER, false);
        var updated = edits.replace("MINE", copy, "مراجعة", "صيغة جديدة", 11, DhikrTopic.AFTER, false);
        assertEquals(copy.id(), updated.id());
        assertEquals(1, edits.mine().size());
        assertEquals(updated, edits.resolve("FAJR", original));
        assertEquals(original.id(), edits.resolve("ASR", original).id());
        var count = edits.setGoal("MINE", updated, 15, false);
        assertEquals(15, count.repeats());
        assertEquals(count, edits.resolve("FAJR", original));
        assertEquals(1, edits.mine().size());
        library.delete(count);
        assertTrue(edits.mine().isEmpty());
        assertEquals(3, edits.resolve("FAJR", original).repeats());
    }

    @Test public void explicitlyFavoritedPersonalCopyRemainsAfterUnblockingOriginal() {
        var copy = edits.replace("FAJR", original, "نسخة", "الفجر", 8, DhikrTopic.AFTER, false);
        var list = library.saveReadingList(null, "ورد");
        library.toggleFavorite(edits.base("MINE", copy));
        library.toggleReadingListEntry(list.id(), copy.id());
        edits.unhide(original);
        assertEquals(copy, edits.resolve("FAVORITES", copy));
        assertEquals(copy, edits.resolve(list.id(), copy));
        library.delete(copy);
        assertFalse(library.favorite(copy));
        assertTrue(library.entriesInReadingList(list.id()).isEmpty());
    }

    @Test public void onePersonalEntryAcrossPrayersUsesOneIdAndDeletesEverywhere() throws Exception {
        var added = library.save(null, "عنوان", "ذكر شخصي", 9, original.categories());
        for (var p : PrayerDhikr.PRAYERS) assertEquals(added.id(), library.addToPrayer(p, added).id());
        var raw = BackupData.capture(context).encode();
        library.preferences().edit().clear().apply();
        BackupData.decode(raw).restore(context);
        var reader = new DhikrLibrary(context);
        for (var p : PrayerDhikr.PRAYERS) assertTrue(reader.prayers.manageable(p).contains(added));
        reader.delete(added);
        for (var p : PrayerDhikr.PRAYERS) assertFalse(reader.prayers.manageable(p).contains(added));
    }

    @Test public void deletingAddedDhikrClearsMembershipVisibilityAndClassification() {
        var list = library.saveReadingList(null, "قائمتي");
        var added = library.save(null, "عنوان", "ذكر شخصي", 9, original.categories(), DhikrTopic.AFTER, Prayer.FAJR);
        edits.setOrigin(added, 5);
        library.toggleFavorite(added);
        library.toggleReadingListEntry(list.id(), added.id());
        edits.hide("AFTER", added, true, false);
        library.delete(added);
        var restored = new DhikrLibrary(context);
        assertNull(restored.entry(added.id()));
        assertTrue(restored.edits.blocked().isEmpty());
        assertEquals(-1, restored.edits.origin(added));
        assertFalse(restored.favorite(added));
        assertTrue(restored.entriesInReadingList(list.id()).isEmpty());
        assertFalse(restored.prayers.manageable(Prayer.FAJR).contains(added));
    }
}
