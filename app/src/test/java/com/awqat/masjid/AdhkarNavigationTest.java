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
