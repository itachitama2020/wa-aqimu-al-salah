package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import com.awqat.masjid.DhikrCatalog.Category;
import com.awqat.masjid.DhikrLibrary.Filter;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class DhikrListDialogsTest {
    @Test public void createFromPickerRestoresDraftAndAddsOnlyTheChosenDhikr() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            var library = new DhikrLibrary(activity);
            var entry = library.entries(Filter.ALL, Category.BEFORE_PRAYER).get(0);
            List<String> opened = new ArrayList<>();
            DhikrListDialogs first = dialogs(activity, library, opened);
            first.choose(entry);
            press(AlertDialog.BUTTON_POSITIVE);
            edit().setText("ورد اليوم");
            var state = first.saveState();
            first.dismiss();
            DhikrListDialogs recreated = dialogs(activity, library, opened);
            recreated.restoreState(state);
            assertEquals("ورد اليوم", edit().getText().toString());
            press(AlertDialog.BUTTON_POSITIVE);
            assertEquals(1, library.readingLists().size());
            var list = library.readingLists().get(0);
            assertEquals("ورد اليوم", list.name());
            assertEquals(List.of(entry.id()), list.entryIds());
            assertTrue(opened.isEmpty());

            var check = (CheckBox) find(decor(), view -> view instanceof CheckBox);
            assertNotNull(check);
            assertTrue(check.isChecked());
            check.performClick();
            assertFalse(check.isChecked());
            assertTrue(library.readingList(list.id()).entryIds().isEmpty());
            recreated.dismiss();
        }
    }

    @Test public void pinRenameAndDeleteExposeSeparateActionsAndConfirmRemoval() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            var library = new DhikrLibrary(activity);
            var entry = library.entries(Filter.ALL, Category.BEFORE_PRAYER).get(0);
            var list = library.saveReadingList(null, "ورد الصباح");
            String id = list.id();
            assertTrue(library.toggleReadingListEntry(id, entry.id()));
            List<String> shared = new ArrayList<>();
            DhikrListDialogs dialogs = new DhikrListDialogs(activity, new Ui(activity), library,
                    () -> {}, (idIgnored, parent) -> {}, shared::add, () -> {});
            dialogs.manage(id);
            click(activity, R.string.dhikr_list_pin);
            assertTrue(library.readingList(id).pinned());
            click(activity, R.string.dhikr_list_rename);
            edit().setText("ورد الجمعة");
            press(AlertDialog.BUTTON_POSITIVE);
            assertEquals("ورد الجمعة", library.readingList(id).name());
            assertTrue(library.readingList(id).pinned());
            click(activity, R.string.dhikr_list_share);
            assertEquals(List.of(id), shared);
            dialogs.manage(id);
            click(activity, R.string.dhikr_list_delete);
            assertNotNull(library.readingList(id));
            press(AlertDialog.BUTTON_NEGATIVE);
            assertNotNull(library.readingList(id));
            click(activity, R.string.dhikr_list_delete);
            press(AlertDialog.BUTTON_POSITIVE);
            assertNull(library.readingList(id));
            assertEquals(entry, library.entry(entry.id()));
            dialogs.dismiss();
        }
    }

    @Test public void hiddenDhikrActionIsAvailableBeforeAnyListIsCreated() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            var library = new DhikrLibrary(activity);
            var hidden = new java.util.concurrent.atomic.AtomicBoolean();
            var dialogs = new DhikrListDialogs(activity, new Ui(activity), library,
                    () -> {}, (id, parent) -> {}, ignored -> {}, () -> hidden.set(true));
            dialogs.manage();
            assertTrue(library.readingLists().isEmpty());
            press(AlertDialog.BUTTON_NEUTRAL);
            assertTrue(hidden.get());
            dialogs.dismiss();
        }
    }

    @Test public void dismissOnlyReturnsToAnActualParent() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            var library = new DhikrLibrary(activity);
            var section = library.saveReadingList(null, "ورد");
            var dialogs = dialogs(activity, library, new ArrayList<>());
            dialogs.createSection();
            press(AlertDialog.BUTTON_NEGATIVE);
            assertNull(dialogs.saveState());
            dialogs.manage();
            var items = ShadowAlertDialog.getLatestAlertDialog().getListView();
            items.performItemClick(items.getAdapter().getView(0, null, items), 0, 0);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("ACTIONS", dialogs.saveState().getString("mode"));
            ShadowAlertDialog.getLatestAlertDialog().cancel();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("MANAGE", dialogs.saveState().getString("mode"));
            dialogs.manage(section.id());
            ShadowAlertDialog.getLatestAlertDialog().cancel();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNull(dialogs.saveState());
        }
    }

    private static DhikrListDialogs dialogs(Activity activity, DhikrLibrary library, List<String> opened) {
        return new DhikrListDialogs(activity, new Ui(activity), library, () -> {}, (id, parent) -> opened.add(id),
                ignored -> {}, () -> {});
    }

    private static EditText edit() {
        EditText value = (EditText) find(decor(), view -> view instanceof EditText);
        assertNotNull(value);
        return value;
    }

    private static void press(int action) {
        assertTrue(ShadowAlertDialog.getLatestAlertDialog().getButton(action).performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static void click(Activity activity, int label) {
        String text = activity.getString(label);
        View action = find(decor(), view -> view instanceof TextView item && text.contentEquals(item.getText()));
        assertNotNull(action);
        assertTrue(action.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static View decor() { return ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(); }

    private static View find(View view, Predicate<View> condition) {
        if (condition.test(view)) return view;
        if (view instanceof ViewGroup parent) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View match = find(parent.getChildAt(i), condition);
                if (match != null) return match;
            }
        }
        return null;
    }
}
