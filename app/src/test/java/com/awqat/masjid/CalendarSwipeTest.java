package com.awqat.masjid;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.util.function.Predicate;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "ar-rIQ-w384dp-h823dp-xhdpi")
public class CalendarSwipeTest {
    @Test public void numericDatePlacesDayOnRightAndYearOnLeftForBothDigitSets() {
        for (String value : new String[]{"07/12/2026", "٠٧/١٢/٢٠٢٦"}) {
            String rtl = DisplayFormat.gregorianDirection(value, false);
            java.text.Bidi bidi = new java.text.Bidi(rtl, java.text.Bidi.DIRECTION_RIGHT_TO_LEFT);
            byte[] levels = new byte[rtl.length()];
            Integer[] indices = new Integer[rtl.length()];
            for (int i = 0; i < rtl.length(); i++) {
                levels[i] = (byte) bidi.getLevelAt(i);
                indices[i] = i;
            }
            java.text.Bidi.reorderVisually(levels, 0, indices, 0, indices.length);
            StringBuilder visible = new StringBuilder();
            for (int i : indices) visible.append(rtl.charAt(i));
            org.junit.Assert.assertEquals("2026/12/07", DisplayFormat.asciiNumber(visible.toString()));
            org.junit.Assert.assertEquals(value, DisplayFormat.gregorianDirection(value, true));
        }
    }

    @Test public void diagonalDaySwipeKeepsSameScrollAndRows() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            activity.openTab(1);
            tapText(activity, "ميلادي");
            View month = measureMonth(activity);
            View day = locate(content(activity), v -> v instanceof SchedulePages.CalendarSwipeCard && v != month);
            ScrollView scroll = (ScrollView) day.getParent().getParent();
            scroll.scrollTo(0, day.getTop());
            int y = day.getTop() - scroll.getScrollY();
            float x = day.getLeft() + day.getWidth() / 2f;
            int direction = activity.today().getDayOfMonth() == 1 ? 1 : -1;
            float center = y + day.getHeight() / 2f;
            drag(scroll, x, center, x + direction * day.getWidth() / 3f, center + 90);
            org.junit.Assert.assertSame(month, measureMonth(activity));
            org.junit.Assert.assertSame(day, locate(content(activity), v -> v instanceof SchedulePages.CalendarSwipeCard && v != month));
            org.junit.Assert.assertEquals(y, day.getTop() - scroll.getScrollY());
            assertDayTimes(activity, activity.today().plusDays(direction));
        }
    }

    @Test public void arabicRightSwipeAdvancesAndRotationKeepsTheMonth() {
        try (var calendar = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = calendar.get();
            activity.openTab(1);
            tapText(activity, "ميلادي");
            LocalDate original = activity.today();
            LocalDate nextMonth = original.withDayOfMonth(1).plusMonths(1);

            dragMonth(activity, 1);
            assertSelectedDate(activity, nextMonth);
            calendar.recreate();
            activity = calendar.get();
            assertSelectedDate(activity, nextMonth);

            dragMonth(activity, -1);
            assertSelectedDate(activity, nextMonth.minusDays(1));
        }
    }

    @Test public void englishLeftSwipeAndNextArrowNavigateInTheSameDirection() {
        AppSettings saved = new AppSettings(RuntimeEnvironment.getApplication());
        saved.english = true;
        saved.save();

        try (var calendar = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = calendar.get();
            activity.openTab(1);
            tapText(activity, "Gregorian");
            LocalDate firstOfMonth = activity.today().withDayOfMonth(1);

            dragMonth(activity, -1);
            assertSelectedDate(activity, firstOfMonth.plusMonths(1));
            tapArrow(activity, "Next month");
            assertSelectedDate(activity, firstOfMonth.plusMonths(2));
            tapArrow(activity, "Previous month");
            assertSelectedDate(activity, firstOfMonth.plusMonths(2).minusDays(1));
        }
    }

    @Test public void hijriSwipeUsesTheSelectedHijriCalendarBoundaries() {
        try (var calendar = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = calendar.get();
            activity.openTab(1);
            AppSettings settings = activity.settings;
            HijriEngine.Date current = HijriEngine.date(activity.today(), settings.calendar, settings.hijriAdjustment);
            int targetYear = current.month == 12 ? current.year + 1 : current.year;
            int targetMonth = current.month % 12 + 1;
            LocalDate firstOfNextMonth = HijriEngine.gregorian(targetYear, targetMonth, 1,
                    settings.calendar, settings.hijriAdjustment);

            dragMonth(activity, 1);
            assertSelectedDate(activity, firstOfNextMonth);
        }
    }

    @Test public void aShortHorizontalDragDoesNotChangeTheMonthAndARealTapSelectsTheDay() {
        try (var calendar = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = calendar.get();
            activity.openTab(1);
            tapText(activity, "ميلادي");
            View month = measureMonth(activity);
            float centerX = month.getWidth() / 2f;
            float centerY = month.getHeight() / 2f;
            float shortDrag = ViewConfiguration.get(activity).getScaledTouchSlop() * 2.5f;
            drag(month, centerX, centerY, centerX + shortDrag, centerY);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertSelectedDate(activity, activity.today());

            month = measureMonth(activity);
            LocalDate picked = activity.today().withDayOfMonth(activity.today().getDayOfMonth() == 12 ? 15 : 12);
            String date = DisplayFormat.gregorianLabel(picked);
            View selectedCell = locate(month, view -> view.getContentDescription() != null
                    && view.getContentDescription().toString().contains(date));
            assertNotNull(selectedCell);
            View row = (View) selectedCell.getParent();
            float x = row.getLeft() + selectedCell.getLeft() + selectedCell.getWidth() / 2f;
            float y = row.getTop() + selectedCell.getTop() + selectedCell.getHeight() / 2f;
            long started = SystemClock.uptimeMillis();
            touch(month, started, started, MotionEvent.ACTION_DOWN, x, y);
            touch(month, started, started + 20, MotionEvent.ACTION_UP, x, y);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertSelectedDate(activity, picked);
        }
    }

    @Test public void verticalGestureStillScrollsPastTheCalendarWithoutChangingItsMonth() {
        try (var calendar = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = calendar.get();
            activity.openTab(1);
            View month = measureMonth(activity);
            ScrollView scroll = (ScrollView) month.getParent().getParent();
            float startX = month.getLeft() + month.getWidth() / 2f;
            float startY = month.getTop() + month.getHeight() / 2f;
            drag(scroll, startX, startY, startX + 4, startY - 260);
            assertTrue(scroll.getScrollY() > 0);
            assertSelectedDate(activity, activity.today());
        }
    }

    @Test public void daySwipeCrossesMonthBoundaryAndShowsTimesWithoutOpeningSettings() {
        try (var calendar = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = calendar.get();
            activity.openTab(1);
            tapText(activity, "ميلادي");
            tapArrow(activity, "الشهر التالي");
            LocalDate first = activity.today().withDayOfMonth(1).plusMonths(1);
            dragDay(activity, -1);
            assertDayTimes(activity, first.minusDays(1));
            dragDay(activity, 1);
            assertDayTimes(activity, first);
            calendar.recreate();
            assertDayTimes(calendar.get(), first);
        }
    }

    @Test public void englishDaySwipeMovesOneDayInEitherDirection() {
        AppSettings saved = new AppSettings(RuntimeEnvironment.getApplication());
        saved.english = true;
        saved.save();
        try (var calendar = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = calendar.get();
            activity.openTab(1);
            LocalDate today = activity.today();
            dragDay(activity, -1);
            assertDayTimes(activity, today.plusDays(1));
            dragDay(activity, 1);
            assertDayTimes(activity, today);
        }
    }

    private static void assertDayTimes(MainActivity activity, LocalDate date) {
        assertSelectedDate(activity, date);
        for (var time : activity.settings.prayerTimes(date).values()) {
            String expected = activity.time(time);
            assertNotNull(expected, locate(content(activity), view -> view instanceof TextView text
                    && expected.contentEquals(text.getText())));
        }
    }

    private static void dragDay(MainActivity activity, int direction) {
        View month = measureMonth(activity);
        View day = locate(content(activity), view -> view instanceof SchedulePages.CalendarSwipeCard && view != month);
        assertNotNull(day);
        ScrollView scroll = (ScrollView) day.getParent().getParent();
        scroll.scrollTo(0, day.getTop());
        float x = day.getLeft() + day.getWidth() / 2f;
        float y = day.getTop() - scroll.getScrollY() + day.getHeight() / 2f;
        drag(scroll, x, y, x + direction * day.getWidth() / 3f, y);
    }

    private static void dragMonth(MainActivity activity, int direction) {
        View month = measureMonth(activity);
        View scroll = (View) month.getParent().getParent();
        float x = month.getLeft() + month.getWidth() / 2f;
        float y = month.getTop() + month.getHeight() / 2f;
        drag(scroll, x, y, x + direction * month.getWidth() / 3f, y + 4);
    }

    private static void drag(View view, float fromX, float fromY, float toX, float toY) {
        long started = SystemClock.uptimeMillis();
        touch(view, started, started, MotionEvent.ACTION_DOWN, fromX, fromY);
        for (int fraction = 1; fraction <= 3; fraction++) {
            touch(view, started, started + fraction * 35L, MotionEvent.ACTION_MOVE,
                    fromX + fraction * (toX - fromX) / 4, fromY + fraction * (toY - fromY) / 4);
        }
        touch(view, started, started + 140, MotionEvent.ACTION_UP, toX, toY);
    }

    private static void touch(View view, long started, long at, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(started, at, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void tapText(MainActivity activity, String title) {
        View button = locate(content(activity), view -> view instanceof TextView text && title.contentEquals(text.getText()));
        assertNotNull(title, button);
        assertTrue(button.performClick());
    }

    private static void tapArrow(MainActivity activity, String label) {
        View button = locate(content(activity), view -> label.equals(view.getContentDescription()));
        assertNotNull(label, button);
        assertTrue(button.performClick());
    }

    private static void assertSelectedDate(MainActivity activity, LocalDate selected) {
        String date = DisplayFormat.gregorianLabel(selected);
        assertNotNull(date, locate(content(activity), view -> view instanceof TextView text && date.contentEquals(text.getText())));
    }

    private static View content(MainActivity activity) {
        return activity.findViewById(android.R.id.content);
    }

    private static View measureMonth(MainActivity activity) {
        View root = content(activity);
        root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1100, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 720, 1100);
        SchedulePages.CalendarSwipeCard month = (SchedulePages.CalendarSwipeCard)
                locate(root, SchedulePages.CalendarSwipeCard.class::isInstance);
        assertNotNull(month);
        return month;
    }

    private static View locate(View view, Predicate<View> predicate) {
        if (predicate.test(view)) return view;
        if (view instanceof ViewGroup children) {
            for (int index = 0; index < children.getChildCount(); index++) {
                View found = locate(children.getChildAt(index), predicate);
                if (found != null) return found;
            }
        }
        return null;
    }
}
