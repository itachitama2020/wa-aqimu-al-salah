package com.awqat.masjid;

/** Player-local gain. The device volume and the selected maximum remain untouched. */
final class PlaybackFade {
    private PlaybackFade() {}

    static int duration(int requestedMs, int clipMs, boolean looping) {
        if (requestedMs <= 0) return 0;
        if (looping || clipMs <= 0) return requestedMs;
        // Leave the last quarter of a short recording audible at its target.
        return Math.min(requestedMs, clipMs - Math.max(1, clipMs / 4));
    }

    static int withinDeadline(int ramp, long remainingMs) {
        if (remainingMs <= 0) return 0;
        if (remainingMs >= ramp) return ramp;
        return duration(ramp, (int) remainingMs, false);
    }

    static float gain(float fraction) {
        // Equal steps in dB, from -30 dB to the selected level.
        return (float) Math.pow(10, 1.5 * (Math.max(0f, Math.min(1f, fraction)) - 1));
    }
}
