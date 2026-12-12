package com.awqat.masjid;

import static org.junit.Assert.*;

import android.content.Context;
import android.os.Bundle;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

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
}
