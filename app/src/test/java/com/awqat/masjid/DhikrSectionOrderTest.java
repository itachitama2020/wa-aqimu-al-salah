package com.awqat.masjid;

import static org.junit.Assert.*;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ-w360dp-h800dp-night-mdpi")
public class DhikrSectionOrderTest {
    @Test public void sortingLockProtectsEntriesSectionsAndPinningAcrossBackup() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        var library = new DhikrLibrary(app);
        String id = library.saveReadingList(null, "ورد الصبح").id();
        library.saveReadingList(null, "دعاء السفر");
        assertFalse(library.orderLocked());
        assertFalse(DhikrLibrary.validPreference(DhikrOrder.LOCKED, "true"));
        var ids = List.of("prayer-kursi", "prayer-seek-forgiveness");
        assertTrue(library.order.save("FAJR", ids));
        assertTrue(library.order.save(id, ids));
        assertTrue(DhikrSectionOrder.move(library, id, 0));
        var before = DhikrSectionOrder.current(library);
        library.preferences().edit().putBoolean(DhikrOrder.LOCKED, true).apply();
        var encoded = BackupData.capture(app).encode();
        library.preferences().edit().clear().apply();
        BackupData.decode(encoded).restore(app);
        var restored = new DhikrLibrary(app);
        assertTrue(restored.orderLocked());
        assertFalse(restored.moveSection(id, 1));
        assertFalse(restored.toggleReadingListPin(id));
        assertFalse(DhikrSectionOrder.move(restored, id, 1));
        assertEquals(before, DhikrSectionOrder.current(restored));
        restored.order.clear("FAJR");
        assertFalse(restored.order.save("FAJR", List.of(ids.get(1), ids.get(0))));
        var rows = new java.util.ArrayList<>(List.of(ids.get(1), ids.get(0)));
        restored.order.sort("FAJR", rows, value -> value);
        assertEquals(ids, rows);
        assertTrue(restored.deleteReadingList(id));
        assertFalse(restored.order.has(id));
        restored.preferences().edit().putBoolean(DhikrOrder.LOCKED, false).apply();
        assertTrue(DhikrSectionOrder.move(restored, "daily", 0));
        restored.order.clear("FAJR");
        assertFalse(restored.order.has("FAJR"));
    }

    @Test public void personalSectionsMoveAcrossBuiltInsAndSurviveBackup() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        var library = new DhikrLibrary(app);
        String one = library.saveReadingList(null, "ورد الصباح").id();
        String two = library.saveReadingList(null, "ورد السفر").id();
        assertTrue(library.moveSection(two, -1));
        assertEquals(List.of("post", two, one, "daily", "prayers", "general", "events", "counter"),
                DhikrSectionOrder.current(library));
        assertTrue(DhikrSectionOrder.move(library, one, 5));
        assertTrue(DhikrSectionOrder.move(library, "events", 0));
        assertFalse(DhikrSectionOrder.move(library, "events", -1));
        assertFalse(DhikrSectionOrder.move(library, "unknown", 0));
        assertFalse(DhikrSectionOrder.move(library, "post", 8));
        var expected = List.of("events", "post", two, "daily", "prayers", "general", one, "counter");
        assertEquals(expected, DhikrSectionOrder.current(library));
        var data = BackupData.capture(app).encode();
        library.preferences().edit().clear().apply();
        BackupData.decode(data).restore(app);
        var restored = new DhikrLibrary(app);
        assertEquals(expected, DhikrSectionOrder.current(restored));
        assertTrue(restored.toggleReadingListPin(one));
        assertEquals(one, DhikrSectionOrder.current(restored).get(0));
        assertTrue(restored.toggleReadingListPin(one));
        assertEquals(one, DhikrSectionOrder.current(restored).get(2));
        assertTrue(restored.deleteReadingList(one));
        assertFalse(restored.preferences().getString(DhikrSectionOrder.KEY, "").contains(one));
        assertFalse(DhikrSectionOrder.current(restored).contains(one));
    }

    @Test public void corruptOrderDoesNotHideGroups() {
        var app = RuntimeEnvironment.getApplication();
        var library = new DhikrLibrary(app);
        String one = library.saveReadingList(null, "دعاء").id();
        var ids = DhikrSectionOrder.current(library);
        assertFalse(DhikrSectionOrder.valid("[]"));
        assertFalse(DhikrSectionOrder.valid(new JSONArray(ids).put(one).toString()));
        assertFalse(DhikrSectionOrder.valid(new JSONArray(ids).put("unexpected").toString()));
        library.preferences().edit().putString(DhikrSectionOrder.KEY, "{").apply();
        assertEquals(ids, DhikrSectionOrder.current(library));
    }

    @Test public void movingByAccessibilityUsesTheSameOrderAndKeepsTheSectionClickable() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var activity = controller.get();
            var library = new DhikrLibrary(activity);
            var section = library.saveReadingList(null, "ورد اليوم");
            var ui = new Ui(activity);
            var parent = ui.column();
            var list = new ListView(activity);
            var directory = new DhikrDirectory(activity, ui, prayer -> {}, topic -> {});
            var opened = new java.util.ArrayList<String>();
            directory.sections(parent, list, library, opened::add, () -> {});
            var row = (LinearLayout) parent.getChildAt(1);
            View handle = handle(row, activity.getString(R.string.dhikr_drag_section, section.name()));
            assertNotNull(handle);
            assertTrue(handle.isLongClickable());
            assertTrue(handle.performAccessibilityAction(R.id.dhikr_move_down, new Bundle()));
            assertSame(row, parent.getChildAt(2));
            assertEquals(section.id(), DhikrSectionOrder.current(new DhikrLibrary(activity)).get(2));
            assertTrue(handle.performAccessibilityAction(R.id.dhikr_move_up, new Bundle()));
            assertSame(row, parent.getChildAt(1));
            ((ViewGroup) handle.getParent()).getChildAt(0).performClick();
            assertEquals(List.of(section.id()), opened);
            library.preferences().edit().putBoolean(DhikrOrder.LOCKED, true).apply();
            assertFalse(handle.performAccessibilityAction(R.id.dhikr_move_down, new Bundle()));
            directory.sections(parent, list, library, opened::add, () -> {});
            assertNull(handle(parent, activity.getString(R.string.dhikr_drag_section, section.name())));
            assertFalse(parent.getChildAt(1).isLongClickable());
        }
    }

    private static View handle(View v, String description) {
        if (description.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = handle(group.getChildAt(i), description);
            if (found != null) return found;
        }
        return null;
    }

    @Test public void addMenuDistinguishesSectionAndDhikr() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var activity = controller.get();
            var directory = new DhikrDirectory(activity, new Ui(activity), prayer -> {}, topic -> {});
            var sections = new AtomicInteger();
            var entries = new AtomicInteger();
            for (int i = 0; i < 2; i++) {
                directory.addMenu(sections::incrementAndGet, entries::incrementAndGet);
                var options = ShadowAlertDialog.getLatestAlertDialog().getListView();
                options.performItemClick(options.getAdapter().getView(i, null, options), i, i);
                assertEquals(1, sections.get());
                assertEquals(i, entries.get());
            }
        }
    }
}
