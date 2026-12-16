package com.awqat.masjid;

import static org.junit.Assert.*;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.function.Predicate;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ-w360dp-h800dp-night-mdpi")
public class AdhkarNavigationTest {
    @Test public void orderLockFromSettingsSurvivesRotationAndAllowsOpeningPrayer() {
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            String settings = activity.getString(R.string.dhikr_reader_settings);
            String title = activity.getString(R.string.post_title, PrayerEngine.Prayer.FAJR.label);
            description(layout(activity), settings).performClick();
            var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            var toggle = (android.widget.Switch) text(dialog.getWindow().getDecorView(), R.string.dhikr_order_lock);
            assertFalse(toggle.isChecked());
            toggle.performClick();
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            controller.recreate();
            activity = controller.get();
            assertTrue(new DhikrLibrary(activity).orderLocked());
            View prayer = description(layout(activity), title);
            assertFalse(prayer.isLongClickable());
            assertTrue(prayer.performClick());
            description(layout(activity), settings).performClick();
            dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            toggle = (android.widget.Switch) text(dialog.getWindow().getDecorView(), R.string.dhikr_order_lock);
            assertTrue(toggle.isChecked());
            assertNull(text(dialog.getWindow().getDecorView(), R.string.dhikr_reorder));
            toggle.performClick();
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            activity.onBackPressed();
            assertTrue(description(layout(activity), title).isLongClickable());
        }
    }

    private static View text(View root, int id) {
        return find(root, v -> v instanceof TextView label && v.getContext().getString(id).contentEquals(label.getText()));
    }

    @Test public void separatePrayerPagesAndOriginalSurviveRecreation() {
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            View home = layout(activity);
            View favorites = description(home, activity.getString(R.string.dhikr_favorites));
            View all = description(home, activity.getString(R.string.dhikr_all));
            assertTrue(favorites.getHeight() >= 48 && all.getHeight() >= 48);
            assertTrue(favorites.getLeft() > all.getLeft());
            for (var prayer : PrayerDhikr.PRAYERS) {
                String title = activity.getString(R.string.post_title, prayer.label);
                assertTrue(description(layout(activity), title).performClick());
                View page = layout(activity);
                assertNotNull(find(page, v -> v instanceof TextView text && title.contentEquals(text.getText())));
                String remove = activity.getString(R.string.post_remove, prayer.label);
                View hide = find(page, v -> v.getContentDescription() != null
                        && v.getContentDescription().toString().startsWith(remove));
                assertNull(hide);
                assertTrue(text(page,R.string.dhikr_manage).performClick());
                var box = (android.widget.CheckBox)find(layout(activity), v -> v instanceof android.widget.CheckBox);
                assertTrue(box.isChecked());
                box.performClick();
                controller.recreate();
                activity = controller.get();
                var restore = (android.widget.CheckBox)find(layout(activity), v -> v instanceof android.widget.CheckBox);
                assertFalse(restore.isChecked());
                restore.performClick();
                var reader = new DhikrLibrary(activity);
                assertEquals(reader.prayers.entries(prayer, true), reader.prayers.entries(prayer, false));
                activity.onBackPressed();
                activity.onBackPressed();
            }
        }
    }

    @Test public void changingOnlyNumberInPrayerEditorRetainsIdentityAfterRotation() {
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            String title = activity.getString(R.string.post_title, PrayerEngine.Prayer.FAJR.label);
            description(layout(activity), title).performClick();
            var original = new DhikrLibrary(activity).entry("prayer-seek-forgiveness");
            description(layout(activity), activity.getString(R.string.dhikr_edit) + " · " + original.title()).performClick();
            var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            var control = (NumberControl) find(dialog.getWindow().getDecorView(), v -> v instanceof NumberControl);
            assertNotNull(control);
            control.field().setText("٧");
            controller.recreate();
            dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            var reader = new DhikrLibrary(controller.get());
            var current = reader.prayers.entries(PrayerEngine.Prayer.FAJR, false).get(0);
            assertEquals(original.id(), current.id());
            assertEquals(7, current.repeats());
            assertFalse(reader.preferences().contains("personalEntries"));
            assertEquals(original, reader.prayers.entries(PrayerEngine.Prayer.DHUHR, false).get(0));
        }
    }

    @Test public void autoOpenQuietModeAndResumeKeepReaderControlsAvailable() {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        var lib = new DhikrLibrary(app);
        lib.preferences().edit().putBoolean("autoPrayer", true).putBoolean("quietReader", true).apply();
        var session = new DhikrResume(app);
        var prayer = session.current();
        var first = lib.prayers.entries(prayer, false).get(0);
        session.save(prayer.name(), prayer, first.id(), 0, 2);
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            View root = layout(activity);
            String title = activity.getString(R.string.post_title, prayer.label);
            assertNotNull(find(root, v -> v instanceof TextView t && title.contentEquals(t.getText())));
            String value = activity.getString(R.string.dhikr_count_goal, DisplayFormat.digits(2), DisplayFormat.digits(3));
            assertNotNull(find(root, v -> v instanceof TextView t && value.contentEquals(t.getText())));
            String edit = activity.getString(R.string.dhikr_edit) + " · " + first.title();
            assertNull(find(root, v -> v.getContentDescription() != null && edit.contentEquals(v.getContentDescription())));
            description(root, activity.getString(R.string.dhikr_exit_quiet)).performClick();
            description(layout(activity), edit);
            activity.onBackPressed();
            assertEquals(2, session.load(prayer.name(), prayer).count());
        }
    }

    @Test public void sortSurvivesBackupAndLeavesOtherPrayersAlone() throws Exception {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        var lib = new DhikrLibrary(app);
        var order = new DhikrOrder(lib.preferences());
        var items = lib.prayers.entries(PrayerEngine.Prayer.ASR, false);
        var second = items.get(1);
        order.save("ASR", java.util.Arrays.asList(second.id(), items.get(0).id()));
        var encoded = BackupData.capture(app).encode();
        lib.preferences().edit().clear().apply();
        BackupData.decode(encoded).restore(app);
        order.sort("DHUHR", items, DhikrCatalog.Entry::id);
        assertEquals(second, items.get(1));
        order.sort("ASR", items, DhikrCatalog.Entry::id);
        assertEquals(second, items.get(0));
        assertFalse(DhikrOrder.valid("dhikrOrder.ASR", "[\"x\",\"x\"]"));
        assertFalse(DhikrOrder.valid("dhikrOrder.SUNRISE", "[]"));
    }

    @Test public void scopedCountersAndCustomSectionsSurviveBackup() throws Exception {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        var lib = new DhikrLibrary(app);
        String first = lib.saveReadingList(null, "الأول").id();
        String second = lib.saveReadingList(null, "الثاني").id();
        assertTrue(lib.moveSection(second, -1));
        assertFalse(lib.moveSection(second, -1));
        lib.sectionCounting(first, false);
        lib.sectionCounting("ASR", false);
        var prayer = PrayerEngine.Prayer.FAJR;
        var base = lib.prayers.entries(prayer, false).get(0);
        var copy = lib.save(base, "ورد خاص", "أستغفر الله", 42, base.categories(), DhikrTopic.AFTER, prayer);
        lib.prayers.setVisible(prayer, copy, false);
        assertTrue(lib.toggleReadingListEntry(first, copy.id()));
        assertTrue(lib.byTopic(DhikrLibrary.Filter.ALL).values().stream().anyMatch(items -> items.contains(copy)));
        var data = BackupData.capture(app).encode();
        lib.preferences().edit().clear().apply();
        BackupData.decode(data).restore(app);
        var restored = new DhikrLibrary(app);
        assertEquals(second, restored.readingLists().get(0).id());
        assertFalse(restored.sectionCounting(first));
        assertTrue(restored.sectionCounting(second));
        assertFalse(restored.sectionCounting("ASR"));
        assertTrue(restored.sectionCounting("FAJR"));
        assertFalse(restored.prayers.entries(prayer, false).contains(copy));
        assertTrue(restored.prayers.manageable(prayer).contains(copy));
        restored.prayers.setVisible(prayer, copy, true);
        assertEquals(copy, restored.prayers.entries(prayer, false).get(0));
        assertTrue(restored.setHidden(copy, true));
        assertTrue(restored.entriesInReadingList(first).contains(copy));
        assertFalse(DhikrLibrary.validPreference("tapCount.xyz", true));
        assertFalse(DhikrLibrary.validPreference("hiddenPrayer.SUNRISE", "[]"));
        assertTrue(restored.deleteReadingList(first));
        assertFalse(restored.preferences().contains("tapCount." + first));
    }

    @Test public void homeHasNoCountSwitchAndMasterKeepsIndividualSetting() {
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            assertNull(text(layout(activity), R.string.dhikr_counter_toggle));
            String fajr = activity.getString(R.string.post_title, PrayerEngine.Prayer.FAJR.label);
            description(layout(activity), fajr).performClick();
            ((android.widget.Switch)text(layout(activity), R.string.dhikr_counter_toggle)).setChecked(false);
            description(layout(activity), activity.getString(R.string.post_title, PrayerEngine.Prayer.DHUHR.label)).performClick();
            assertTrue(((android.widget.Switch)text(layout(activity), R.string.dhikr_counter_toggle)).isChecked());
            description(layout(activity), activity.getString(R.string.dhikr_reader_settings)).performClick();
            var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            ((android.widget.Switch)text(dialog.getWindow().getDecorView(), R.string.dhikr_count_everywhere)).setChecked(false);
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertFalse(text(layout(activity), R.string.dhikr_counter_toggle).isEnabled());
            var lib = new DhikrLibrary(activity);
            assertFalse(lib.sectionCounting("FAJR"));
            assertTrue(lib.sectionCounting("DHUHR"));
        }
    }

    @Test public void personalReaderReturnsToItsActualParentAcrossRotation() {
        var library = new DhikrLibrary(org.robolectric.RuntimeEnvironment.getApplication());
        var section = library.saveReadingList(null, "ورد اليوم");
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            var main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper());
            text(layout(activity), R.string.dhikr_lists_title).performClick();
            var items = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getListView();
            items.performItemClick(items.getAdapter().getView(0, null, items), 0, 0);
            main.idle();
            var actions = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            text(actions.getWindow().getDecorView(), R.string.dhikr_list_open).performClick();
            main.idle();
            assertNotNull(text(layout(activity), R.string.dhikr_manage));
            controller.recreate();
            activity = controller.get();
            description(layout(activity), activity.getString(R.string.dhikr_back)).performClick();
            main.idle();
            actions = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(actions.isShowing());
            assertNotNull(text(actions.getWindow().getDecorView(), R.string.dhikr_list_open));
            actions.cancel();
            main.idle();
            var groups = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(groups.isShowing());
            assertNotNull(groups.getListView());
            groups.cancel();
            main.idle();
            // Direct shortcuts have no intermediate dialog to restore.
            find(layout(activity), v -> v instanceof TextView label && section.name().contentEquals(label.getText()))
                    .performClick();
            assertNotNull(text(layout(activity), R.string.dhikr_manage));
            activity.onBackPressed();
            main.idle();
            var unexpected = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(unexpected == null || !unexpected.isShowing());
            assertNotNull(text(layout(activity), R.string.dhikr_lists_title));
            assertFalse(activity.isFinishing());
        }
    }

    @Test public void pickByTopicAndReturnToPersonalSection() {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        var library = new DhikrLibrary(app);
        var section = library.saveReadingList(null, "ورد اليوم");
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            View shortcut = find(layout(activity), v -> v instanceof TextView label
                    && section.name().contentEquals(label.getText()));
            assertTrue(shortcut.performClick());
            text(layout(activity), R.string.dhikr_manage).performClick();
            text(layout(activity), R.string.dhikr_choose_section).performClick();
            var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            var items = dialog.getListView();
            int index = DhikrTopic.EVENING.ordinal() + 1;
            items.performItemClick(items.getAdapter().getView(index, null, items), index, index);
            controller.recreate();
            activity = controller.get();
            assertNotNull(text(layout(activity), R.string.topic_evening));
            View box = find(layout(activity), v -> v instanceof android.widget.CheckBox);
            assertNotNull(box);
            box.performClick();
            activity.onBackPressed();
            assertNotNull(text(layout(activity), R.string.dhikr_choose_section));
            description(layout(activity), activity.getString(R.string.dhikr_back)).performClick();
            assertNotNull(text(layout(activity), R.string.dhikr_manage));
            var entries = new DhikrLibrary(activity).entriesInReadingList(section.id());
            assertEquals(1, entries.size());
            assertTrue(entries.get(0).categories().contains(DhikrCatalog.Category.EVENING));
        }
    }

    @Test public void searchAndManagementRestoreTheirParentEvenWhenResumeIsOff() {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        new DhikrLibrary(app).preferences().edit().putBoolean("resumeReader", false).apply();
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            description(layout(activity), activity.getString(R.string.dhikr_all)).performClick();
            var search = (android.widget.EditText)find(layout(activity), v -> v instanceof android.widget.EditText);
            search.setText("الله");
            text(layout(activity), R.string.dhikr_manage).performClick();
            var field = (android.widget.EditText)find(layout(activity), v -> v instanceof android.widget.EditText);
            field.setText("الليل");
            controller.recreate();
            activity = controller.get();
            description(layout(activity), activity.getString(R.string.dhikr_back)).performClick();
            assertNotNull(text(layout(activity), R.string.dhikr_done));
            activity.onBackPressed();
            search = (android.widget.EditText)find(layout(activity), v -> v instanceof android.widget.EditText);
            assertEquals("الله", search.getText().toString());
            activity.onBackPressed();
            assertNotNull(text(layout(activity), R.string.dhikr_manage));
            activity.onBackPressed();
            assertNotNull(text(layout(activity), R.string.dhikr_list_new));
            assertFalse(activity.isFinishing());
            activity.onBackPressed();
            assertTrue(activity.isFinishing());
        }
    }

    @Test public void returningFromPickerRestoresScrolledPositionWithoutBookmark() {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        new DhikrLibrary(app).preferences().edit().putBoolean("resumeReader", false).apply();
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            description(layout(activity), activity.getString(R.string.post_title, PrayerEngine.Prayer.FAJR.label)).performClick();
            var list = (android.widget.ListView)find(layout(activity), v -> v instanceof android.widget.ListView);
            list.setSelectionFromTop(4, -17);
            layout(activity);
            assertEquals(4, list.getFirstVisiblePosition());
            description(layout(activity), activity.getString(R.string.dhikr_add)).performClick();
            controller.recreate();
            activity = controller.get();
            activity.onBackPressed();
            list = (android.widget.ListView)find(layout(activity), v -> v instanceof android.widget.ListView);
            assertEquals(4, list.getFirstVisiblePosition());
            assertEquals(-17, list.getChildAt(0).getTop());
        }
    }

    @Test public void textEditDefaultsToHereAndOriginalCanBeRecoveredFromBlocked() {
        try (var controller = Robolectric.buildActivity(AdhkarActivity.class).setup()) {
            var activity = controller.get();
            var app = org.robolectric.RuntimeEnvironment.getApplication();
            var base = new DhikrLibrary(app).entry("prayer-seek-forgiveness");
            description(layout(activity), activity.getString(R.string.post_title, PrayerEngine.Prayer.FAJR.label)).performClick();
            description(layout(activity), activity.getString(R.string.dhikr_edit) + " · " + base.title()).performClick();
            var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            var form = dialog.getWindow().getDecorView();
            assertTrue(text(form, R.string.dhikr_here).isSelected());
            assertFalse(text(form, R.string.dhikr_everywhere).isSelected());
            var body = (android.widget.EditText) find(form, v -> v instanceof android.widget.EditText field
                    && base.arabic().contentEquals(field.getText()));
            assertNotNull(body);
            body.setText("نص شخصي");
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            var lib = new DhikrLibrary(app);
            assertEquals("نص شخصي", lib.edits.resolve("FAJR", base).arabic());
            assertEquals(base, lib.edits.resolve("ASR", base));
            assertEquals(1, lib.edits.mine().size());
            activity.onBackPressed();
            description(layout(activity), activity.getString(R.string.dhikr_blocked)).performClick();
            description(layout(activity), activity.getString(R.string.dhikr_unhide) + " · " + base.title()).performClick();
            var choices = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getListView();
            choices.performItemClick(choices.getAdapter().getView(0, null, choices), 0, 0);
            var fresh = new DhikrLibrary(app);
            assertEquals(base, fresh.edits.resolve("FAJR", base));
            assertTrue(fresh.edits.blocked().isEmpty());
            assertEquals(1, fresh.edits.mine().size());
        }
    }

    @Test public void allSourcesAndNewPersonalItemsAreAvailableInPicker() {
        var app = org.robolectric.RuntimeEnvironment.getApplication();
        var lib = new DhikrLibrary(app);
        var added = lib.save(null, "دعاء", "نص شخصي", 3, java.util.Set.of(DhikrCatalog.Category.GENERAL));
        assertEquals(DhikrOrigin.OTHER, DhikrOrigin.of(lib, added));
        var groups = java.util.EnumSet.noneOf(DhikrOrigin.class);
        for (var items : lib.includingHidden().values()) for (var item : items)
            groups.add(DhikrOrigin.of(lib, item));
        assertEquals(java.util.EnumSet.allOf(DhikrOrigin.class), groups);
        assertEquals(DhikrOrigin.QURAN, DhikrOrigin.of(lib, lib.entry("prayer-kursi")));
        assertEquals(DhikrOrigin.QURAN_DUA, DhikrOrigin.of(lib, lib.entry("parents")));
        assertEquals(DhikrOrigin.COMPANIONS, DhikrOrigin.of(lib, lib.entry("hisn-63-1")));
    }

    private static View layout(AdhkarActivity activity) {
        View view = activity.findViewById(android.R.id.content);
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 360, 800);
        return view;
    }

    private static View description(View root, String name) {
        View match = find(root, v -> v.getContentDescription() != null && name.contentEquals(v.getContentDescription()));
        assertNotNull(name, match);
        return match;
    }

    private static View find(View view, Predicate<View> predicate) {
        if (predicate.test(view)) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), predicate);
                if (found != null) return found;
            }
        }
        return null;
    }
}
