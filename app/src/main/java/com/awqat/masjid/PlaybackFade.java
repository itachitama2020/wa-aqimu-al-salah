package com.awqat.masjid;

import android.media.MediaPlayer;
import android.media.VolumeShaper;

/** Player-local gain. The device volume and the selected maximum remain untouched. */
final class PlaybackFade {
    private PlaybackFade() {}

    static int duration(int requestedMs, int clipMs, boolean looping) {
        if (requestedMs <= 0) return 0;
        if (looping || clipMs <= 0) return requestedMs;
        // Leave the last quarter of a short recording audible at its target.
        return Math.min(requestedMs, clipMs - Math.max(1, clipMs / 4));
    }

    static float gain(float fraction) {
        // Equal steps in dB, from -30 dB to the selected level.
        return (float) Math.pow(10, 1.5 * (Math.max(0f, Math.min(1f, fraction)) - 1));
    }

    static VolumeShaper start(MediaPlayer player, int durationMs) {
        float[] times = new float[17];
        float[] gains = new float[times.length];
        for (int i = 0; i < times.length; i++) {
            times[i] = i / (float) (times.length - 1);
            gains[i] = gain(times[i]);
        }
        VolumeShaper shaper = player.createVolumeShaper(new VolumeShaper.Configuration.Builder()
                .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_LINEAR)
                .setCurve(times, gains).setDuration(durationMs).build());
        if (shaper == null) throw new IllegalStateException("VolumeShaper unavailable");
        try {
            shaper.apply(VolumeShaper.Operation.PLAY);
            return shaper;
        } catch (RuntimeException unsupported) {
            shaper.close();
            throw unsupported;
        }
    }
}
