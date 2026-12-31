package com.awqat.masjid;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackFadeTest {
    @Test public void lateDeliveryStillReachesTargetBeforeCutoff() {
        assertEquals(2250, PlaybackFade.withinDeadline(60000, 3000));
        assertEquals(3000, PlaybackFade.withinDeadline(3000, 3000));
        assertEquals(0, PlaybackFade.withinDeadline(60000, -1));
    }
    @Test public void perceptualGainIsSteadyAndReachesSelectedMaximum() {
        assertEquals(0.03162, PlaybackFade.gain(0), 0.0001);
        assertEquals(0.17783, PlaybackFade.gain(.5f), 0.0001);
        for (int i = 1; i <= 100; i++) {
            assertTrue(PlaybackFade.gain(i / 100f) > PlaybackFade.gain((i-1) / 100f));
        }
        assertEquals(1f, PlaybackFade.gain(1f), 0f);
        assertEquals(1f, PlaybackFade.gain(1.2f), 0f);
    }

    @Test public void oneShotLeavesAnAudiblePeakButLoopsKeepFullRamp() {
        assertEquals(75, PlaybackFade.duration(3000, 100, false));
        assertEquals(3000, PlaybackFade.duration(3000, 180000, false));
        assertEquals(60000, PlaybackFade.duration(60000, 100, true));
        assertEquals(0, PlaybackFade.duration(0, 4000, false));
        assertEquals(0, PlaybackFade.duration(0, 100, true));
    }
}
