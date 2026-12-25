package com.awqat.masjid;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.util.Log;

import java.util.List;

/** One foreground playback session, owned and closed on the service's main thread. */
final class PrayerAudioFocus extends AudioManager.AudioPlaybackCallback
        implements AudioManager.OnAudioFocusChangeListener, AutoCloseable {
    private static final String TAG = "PrayerAudio";
    private final AudioManager audio;
    private final Handler handler;
    private final Runnable interrupted;
    private AudioFocusRequest request;
    private boolean observing;
    private int mediaCount;

    PrayerAudioFocus(AudioManager audio, Handler handler, Runnable interrupted) {
        this.audio = audio;
        this.handler = handler;
        this.interrupted = interrupted;
    }

    boolean acquire(AudioAttributes attributes) {
        return acquire(attributes, attributes.getUsage() == AudioAttributes.USAGE_MEDIA);
    }

    boolean acquire(AudioAttributes attributes, boolean quietCue) {
        AudioFocusRequest next = new AudioFocusRequest.Builder(quietCue
                ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK : AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(this, handler).build();
        try {
            if (audio.requestAudioFocus(next) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.w(TAG, "Audio focus unavailable", unavailable);
            return false;
        }
        request = next;
        // Some video players do not request focus. Observe playback changes only
        // while sounding an alert, without recording audio or polling the device.
        try {
            mediaCount = mediaStreams(audio.getActivePlaybackConfigurations());
            audio.registerAudioPlaybackCallback(this, handler);
            observing = true;
            // Cover a media start between the initial snapshot and registration.
            if (mediaStreams(audio.getActivePlaybackConfigurations()) > mediaCount) {
                close();
                return false;
            }
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.i(TAG, "Using audio focus without playback monitoring", unavailable);
        }
        return true;
    }

    @Override public void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) interrupt();
    }

    @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
        if (!observing) return;
        int active = mediaStreams(configs);
        if (active > mediaCount) interrupt();
        mediaCount = active;
    }

    private static int mediaStreams(List<AudioPlaybackConfiguration> configs) {
        int count = 0;
        for (AudioPlaybackConfiguration config : configs) {
            AudioAttributes attributes = config.getAudioAttributes();
            int usage = attributes.getUsage();
            if (usage == AudioAttributes.USAGE_GAME || usage == AudioAttributes.USAGE_MEDIA
                    && attributes.getContentType() != AudioAttributes.CONTENT_TYPE_SONIFICATION) count++;
        }
        return count;
    }

    private void interrupt() {
        if (request == null) return;
        close();
        interrupted.run();
    }

    @Override public void close() {
        if (request == null) return;
        AudioFocusRequest previous = request;
        request = null;
        if (observing) {
            observing = false;
            try {
                audio.unregisterAudioPlaybackCallback(this);
            } catch (IllegalArgumentException | IllegalStateException | SecurityException unavailable) {
                Log.i(TAG, "Playback monitor already unavailable", unavailable);
            }
        }
        try {
            audio.abandonAudioFocusRequest(previous);
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.i(TAG, "Audio focus already unavailable", unavailable);
        }
    }
}
