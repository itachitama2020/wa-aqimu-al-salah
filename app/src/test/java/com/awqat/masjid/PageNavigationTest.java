package com.awqat.masjid;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ-w360dp-h540dp-mdpi")
public class PageNavigationTest {
    private static View find(View view, String label) {
        if (label == null && view instanceof PageScroll) return view;
        if (label != null && view instanceof TextView text && label.contentEquals(text.getText())) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), label);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static PageScroll layout(MainActivity activity) {
        View content = activity.findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, 360, 540);
        return (PageScroll) find(content, null);
    }

    private static void tap(MainActivity activity, String name) {
        View view = find(layout(activity), name);
        assertNotNull(name, view);
        while (!view.isClickable()) view = (View) view.getParent();
        assertTrue(view.performClick());
    }

    @Test public void nestedSettingsAndDistinctTabsReturnToTheirParentAfterRotation() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var a = controller.get();
            a.openTab(1);
            a.openTab(2);
            a.openTab(2);
            a.openTab(3);
            PageScroll root = layout(a);
            root.scrollTo(0, 87);
            assertEquals(87, root.getScrollY());
            tap(a, "إعدادات الصلوات");
            tap(a, "الفجر");
            assertNull(find(layout(a), "بدء الصامت"));
            assertNull(find(layout(a), "صوت الأذان"));
            assertNotNull(find(layout(a), a.getString(R.string.alert_snooze_count)));
            controller.recreate();
            a = controller.get();
            a.onBackPressed();
            assertNotNull(find(layout(a), a.getString(R.string.advanced_prayer_alerts)));
            a.onBackPressed();
            assertEquals(87, layout(a).getScrollY());
            a.onBackPressed();
            assertNotNull(find(layout(a), "تذكيرات الصيام"));
            a.onBackPressed();
            assertNotNull(find(layout(a), "المواقيت"));
            a.onBackPressed();
            assertNotNull(find(layout(a), "صلوات اليوم"));
        }
    }

    @Test public void changesKeepTheSameViewportEvenWhenTwoRendersPrecedeLayout() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var a = controller.get();
            a.openTab(3);
            tap(a, "الإشعارات");
            PageScroll scroll = layout(a);
            scroll.scrollTo(0, 195);
            Switch control = (Switch)find(scroll, a.getString(R.string.settings_other_notifications));
            control.toggle();
            assertSame(scroll, layout(a));
            assertEquals(195, scroll.getScrollY());
            control.toggle();
            a.render(false);
            a.render(false);
            assertEquals(195, layout(a).getScrollY());
            a.onBackPressed();
            assertNotNull(find(layout(a), "إعدادات الصلوات"));
        }
    }

    @Test public void dayOpenedFromTimetableReturnsToTableInsteadOfLeavingCalendar() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var a = controller.get();
            a.openTab(1);
            tap(a, "المواقيت");
            tap(a, "شهر");
            PageScroll table = layout(a);
            table.scrollTo(0, 145);
            View row = find(table, "الفجر");
            assertNotNull(row);
            ViewGroup rows = (ViewGroup)row.getParent().getParent();
            assertTrue(rows.getChildAt(2).performClick());
            assertNotNull(find(layout(a), "إضافة تذكير لهذا اليوم"));
            a.onBackPressed();
            assertEquals(145, layout(a).getScrollY());
            assertNotNull(find(layout(a), "مشاركة الجدول"));
            a.onBackPressed();
            assertNotNull(find(layout(a), "صلوات اليوم"));
        }
    }
}
