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
                assertNotNull(hide);
                assertTrue(hide.performClick());
                View original = find(layout(activity), v -> v instanceof TextView text
                        && v.getContext().getString(R.string.post_original).contentEquals(text.getText()));
                assertNotNull(original);
                assertTrue(original.performClick());
                controller.recreate();
                activity = controller.get();
                View restore = find(layout(activity), v -> v instanceof TextView text
                        && v.getContext().getString(R.string.post_restore).contentEquals(text.getText()));
                assertNotNull(restore);
                assertTrue(restore.performClick());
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
