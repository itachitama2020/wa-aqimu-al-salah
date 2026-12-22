package com.awqat.masjid;

import static com.awqat.masjid.AlertGesture.Result.*;
import static org.junit.Assert.*;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AlertGestureTest {
    @Test public void zeroAndOneHaveOneRandomStopAndThreeImmediateSnoozes() {
        Random random = new Random(42);
        var directions = new java.util.HashSet<Integer>();
        for (int n = 0; n <= 1; n++) {
            for (int sample = 0; sample < 48; sample++) {
                AlertGesture g = new AlertGesture(n, true, random);
                int red = 0;
                for (int d = 0; d < 4; d++) {
                    g.reset();
                    assertTrue(g.visible(d));
                    if (g.stops(d)) { red++; directions.add(d); }
                    assertEquals(g.stops(d) ? STOP : SNOOZE, g.hit(d));
                    assertEquals(NONE, g.release());
                    assertEquals(NONE, g.hit(d));
                }
                assertEquals(1, red);
                AlertGesture exhausted = new AlertGesture(n, false, random);
                int visible = 0;
                for (int d = 0; d < 4; d++) if (exhausted.visible(d)) {
                    visible++;
                    assertEquals(STOP, exhausted.hit(d));
                }
                assertEquals(1, visible);
            }
        }
        assertEquals(4, directions.size());
    }

    @Test public void directDragFinishesOnceAndZeroSurvivesReload() {
        Context app = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(app);
        settings.earlyStopMoves = settings.stopMoves = settings.adhanStopMoves = 0;
        settings.save();
        AppSettings restored = new AppSettings(app);
        assertEquals(0, restored.stopMoves);
        assertEquals(0, restored.earlyStopMoves);
        assertEquals(1, restored.adhanStopMoves);
        for (int n = 0; n <= 1; n++) {
            var results = new ArrayList<AlertGesture.Result>();
            TextView progress = new TextView(app);
            var v = new AlertSwipeView(app, n, true, progress, results::add);
            v.layout(0, 0, 360, 360);
            assertEquals(app.getString(R.string.swipe_choice), v.getContentDescription().toString());
            assertEquals(android.view.View.GONE, progress.getVisibility());
            for (int d = 0; d < 4; d++) assertTrue(v.showsArrow(d));
            touch(v, MotionEvent.ACTION_DOWN, 180);
            touch(v, MotionEvent.ACTION_MOVE, 53);
            assertEquals(1, results.size());
            touch(v, MotionEvent.ACTION_UP, 53);
            advance(501);
            assertEquals(1, results.size());
            for (int d = 0; d < 4; d++) assertFalse(v.showsArrow(d));
        }
    }
    @Test public void anyFirstDirectionThenOnlyAnotherDirectionAndOneTerminalAction() {
        for (int n = 2; n <= 10; n++) {
            for (int start = 0; start < 4; start++) {
                AlertGesture g = new AlertGesture(n, true, new Random(start));
                int dir = start;
                for (int i = 1; i <= n; i++) {
                    assertEquals(i, g.step());
                    if (i == 1 && n > 1) {
                        for (int d = 0; d < 4; d++) assertTrue(g.visible(d));
                    } else {
                        int count = 0;
                        for (int d = 0; d < 4; d++) {
                            if (g.visible(d)) { dir = d; count++; }
                            else assertEquals(NONE, g.hit(d));
                        }
                        assertEquals(1, count);
                    }
                    assertEquals(i == n ? STOP : NONE, g.hit(dir));
                    if (i < n) assertFalse(g.visible(dir));
                }
                assertEquals(NONE, g.release());
                assertEquals(NONE, g.hit(dir));
            }
        }
    }

    @Test public void adhanFollowsAllStepsWithoutSnoozing() {
        AlertGesture adhan = new AlertGesture(4, false, new Random(45));
        assertEquals(4, adhan.total);
        adhan.hit(0);
        assertEquals(NONE, adhan.release());
        adhan.reset();
        for (int step = 1; step <= 4; step++) {
            int d = 0;
            while (!adhan.visible(d)) d++;
            assertEquals(step == 4 ? STOP : NONE, adhan.hit(d));
        }
    }

    @Test public void everyPrayerGetsItsOwnScene() {
        var scenes = new java.util.HashSet<Integer>();
        for (var prayer : PrayerEngine.Prayer.values()) {
            if (prayer != PrayerEngine.Prayer.SUNRISE) assertTrue(scenes.add(AdhanScreen.scene(prayer.ordinal())));
        }
        assertEquals(5, scenes.size());
        assertEquals(R.drawable.alert_isha, AdhanScreen.scene(-1));
        for (var slot : SunriseAlerts.Slot.values()) {
            var data = new android.os.Bundle();
            data.putString("sunriseSlot", slot.name());
            assertTrue(scenes.add(AdhanScreen.scene(PrayerEngine.Prayer.SUNRISE.ordinal(), data)));
        }
    }

    @Test public void releaseAfterEachIntermediateStepSnoozesExactlyOnce() {
        for (int step = 1; step < 10; step++) {
            AlertGesture g = new AlertGesture(10, true, new Random(step));
            assertEquals(NONE, g.release());
            for (int i = 0; i < step; i++) {
                int dir = 0;
                while (!g.visible(dir)) dir++;
                assertEquals(NONE, g.hit(dir));
            }
            assertEquals(SNOOZE, g.release());
            assertEquals(NONE, g.release());
        }
    }

    @Test public void cancelledDragsTapsAndOutsideTouchesDoNothing() {
        Context app = RuntimeEnvironment.getApplication();
        var results = new ArrayList<AlertGesture.Result>();
        var v = new AlertSwipeView(app, 3, true, new TextView(app), results::add);
        v.layout(0, 0, 360, 360);
        assertFalse(touch(v, MotionEvent.ACTION_DOWN, 0));
        touch(v, MotionEvent.ACTION_DOWN, 180);
        touch(v, MotionEvent.ACTION_UP, 180);
        touch(v, MotionEvent.ACTION_DOWN, 180);
        touch(v, MotionEvent.ACTION_MOVE, 53);
        touch(v, MotionEvent.ACTION_CANCEL, 53);
        assertTrue(results.isEmpty());
        touch(v, MotionEvent.ACTION_DOWN, 180);
        touch(v, MotionEvent.ACTION_UP, 53);
        assertEquals(java.util.List.of(SNOOZE), results);
    }

    @Test public void continuousDragMustHitEachVisibleArrowToStop() {
        Context app = RuntimeEnvironment.getApplication();
        int[] x = {180, 307, 180, 53}, y = {53, 180, 307, 180};
        for (int n = 2; n <= 10; n++) {
            var results = new ArrayList<AlertGesture.Result>();
            var v = new AlertSwipeView(app, n, true, new TextView(app), results::add);
            v.layout(0, 0, 360, 360);
            touch(v, MotionEvent.ACTION_DOWN, 180);
            int previous = -1;
            for (int i = 0; i < n; i++) {
                if (i > 0) {
                    advance(49);
                    for (int d = 0; d < 4; d++) {
                        assertFalse(v.showsArrow(d));
                        move(v, x[d], y[d]);
                    }
                    move(v, 180, 180);
                    advance(1);
                    assertEquals(0, v.arrowOpacity());
                    advance(25);
                    assertEquals(127, v.arrowOpacity());
                    advance(25);
                    assertEquals(255, v.arrowOpacity());
                }
                int visible = 0, next = -1;
                for (int d = 0; d < 4; d++) {
                    if (v.showsArrow(d)) { visible++; next = d; }
                    else move(v, x[d], y[d]);
                }
                assertEquals(i == 0 && n > 1 ? 4 : 1, visible);
                assertNotEquals(previous, next);
                assertTrue(results.isEmpty());
                move(v, x[next], y[next]);
                previous = next;
            }
            touch(v, MotionEvent.ACTION_UP, 180);
            v.reset(); // onPause must not flash a new arrow after stop
            advance(501);
            for (int d = 0; d < 4; d++) assertFalse(v.showsArrow(d));
            assertEquals(java.util.List.of(STOP), results);
        }
    }

    private static void advance(int millis) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(millis));
    }

    @Test public void releaseDuringDelaySnoozesAndCancelledTimerCannotRevealNextDrag() {
        Context app = RuntimeEnvironment.getApplication();
        var results = new ArrayList<AlertGesture.Result>();
        var v = new AlertSwipeView(app, 2, true, new TextView(app), results::add);
        v.layout(0, 0, 360, 360);
        touch(v, MotionEvent.ACTION_DOWN, 180);
        touch(v, MotionEvent.ACTION_MOVE, 53);
        advance(30);
        touch(v, MotionEvent.ACTION_CANCEL, 53);
        touch(v, MotionEvent.ACTION_DOWN, 180);
        touch(v, MotionEvent.ACTION_MOVE, 53);
        advance(21);
        for (int d = 0; d < 4; d++) assertFalse(v.showsArrow(d));
        touch(v, MotionEvent.ACTION_UP, 53);
        advance(600);
        for (int d = 0; d < 4; d++) assertFalse(v.showsArrow(d));
        assertEquals(java.util.List.of(SNOOZE), results);
    }

    private static void move(AlertSwipeView view, int x, int y) {
        MotionEvent e = MotionEvent.obtain(0, 1, MotionEvent.ACTION_MOVE, x, y, 0);
        try { view.onTouchEvent(e); } finally { e.recycle(); }
    }

    private static boolean touch(AlertSwipeView v, int type, int y) {
        MotionEvent e = MotionEvent.obtain(0, 1, type, 180, y, 0);
        try { return v.onTouchEvent(e); } finally { e.recycle(); }
    }

    @Test public void settingsPersistAndStaleControlsCannotScheduleTwice() {
        Context app = RuntimeEnvironment.getApplication();
        var settings = new AppSettings(app);
        assertEquals(1, settings.stopMoves);
        assertEquals(1, settings.earlyStopMoves);
        assertEquals(1, settings.adhanStopMoves);
        settings.stopMoves = 11;
        settings.save();
        assertEquals(10, new AppSettings(app).stopMoves);
        assertEquals(1, AlertGesture.limit(-5));
        var data = new TimedAlerts.Turn("fajr", 1, 0).control(AlertOptions.DEFAULT);
        var prefs = app.getSharedPreferences("active_timed_alert", 0);
        prefs.edit().putLong(data.getString("token"), Long.MAX_VALUE).apply();
        assertNotNull(TimedAlerts.build(app, "a", "b", data, true, TimedAlerts.CHANNEL).contentIntent);
        assertTrue(TimedAlerts.complete(app, data, true));
        assertFalse(TimedAlerts.isCurrent(app, data));
        var scheduled = prefs.getAll();
        assertTrue(scheduled.containsKey("scheduled/" + data.getString("token")));
        assertTrue(TimedAlerts.complete(app, data, true));
        assertEquals(scheduled, prefs.getAll());
    }
}
