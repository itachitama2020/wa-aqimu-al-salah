package com.awqat.masjid;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class PrayerAudioFocusTest {
    @Test public void automaticSoundsShareSystemPolicyAndNeverRequestBypass() {
        for (var key : List.of("FAJR/early", "ASR/early", "adhan", "iqama", "sunrise",
                "reminder", "quiet-START", "quiet-END", "quiet-BEFORE_DND", "quiet-AFTER_DND")) {
            for (boolean allow : new boolean[]{false, true}) {
                var policy = AdhanService.playbackAttributes(key, allow);
                assertEquals(allow ? AudioAttributes.USAGE_ALARM : AudioAttributes.USAGE_NOTIFICATION_EVENT,
                        policy.getUsage());
                assertEquals(0, policy.getFlags());
                var focus = session();
                boolean cue = key.startsWith("quiet-");
                assertTrue(focus.acquire(policy, cue));
                var request = shadowOf(audio).getLastAudioFocusRequest().audioFocusRequest;
                assertEquals(policy, request.getAudioAttributes());
                assertEquals(cue ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK :
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, request.getFocusGain());
                focus.close();
            }
        }
        assertEquals(AudioAttributes.USAGE_MEDIA, AdhanService.playbackAttributes(null, false).getUsage());
        assertEquals(AudioAttributes.USAGE_MEDIA, AdhanService.playbackAttributes("quiet-preview", true).getUsage());
    }
    private final AudioManager audio = RuntimeEnvironment.getApplication().getSystemService(AudioManager.class);
    private final Handler main = new Handler(Looper.getMainLooper());
    private int stops;

    private PrayerAudioFocus session() {
        return new PrayerAudioFocus(audio, main, () -> stops++);
    }

    private static AudioAttributes sound(int usage, int content) {
        return new AudioAttributes.Builder().setUsage(usage).setContentType(content).build();
    }

    @Test public void everyFocusLossStopsExactlyOnceAndGainNeverRestarts() {
        int[] losses = {AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK};
        for (int loss : losses) {
            var focus = session();
            assertTrue(focus.acquire(sound(AudioAttributes.USAGE_ALARM, AudioAttributes.CONTENT_TYPE_SPEECH)));
            var request = shadowOf(audio).getLastAudioFocusRequest().audioFocusRequest;
            assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, request.getFocusGain());
            assertTrue(request.willPauseWhenDucked());
            focus.onAudioFocusChange(loss);
            assertSame(request, shadowOf(audio).getLastAbandonedAudioFocusRequest());
            focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN);
            focus.onAudioFocusChange(loss);
            focus.close();
        }
        assertEquals(3, stops);
    }

    @Test public void newMediaStopsAlertWhileItsOwnAudioAndOrdinaryNotificationsDoNot() {
        var manager = shadowOf(audio);
        var ring = sound(AudioAttributes.USAGE_NOTIFICATION_RINGTONE, AudioAttributes.CONTENT_TYPE_SPEECH);
        var alarm = sound(AudioAttributes.USAGE_ALARM, AudioAttributes.CONTENT_TYPE_MUSIC);
        var notice = sound(AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.CONTENT_TYPE_SONIFICATION);
        var cue = sound(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SONIFICATION);
        var video = sound(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MOVIE);
        for (var own : List.of(ring, alarm, notice)) {
            int before = stops;
            manager.setActivePlaybackConfigurationsFor(List.of());
            var focus = session();
            assertTrue(focus.acquire(own));
            manager.setActivePlaybackConfigurationsFor(List.of(own, cue, notice), true);
            assertEquals(before, stops);
            manager.setActivePlaybackConfigurationsFor(List.of(own, video), true);
            assertEquals(before + 1, stops);
            manager.setActivePlaybackConfigurationsFor(List.of(), true);
            focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
            assertEquals(before + 1, stops);
        }
    }

    @Test public void mediaPlayingBeforeFocusCanPauseAndThenInterruptWhenResumed() {
        var media = sound(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC);
        var reminder = sound(AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.CONTENT_TYPE_SONIFICATION);
        shadowOf(audio).setActivePlaybackConfigurationsFor(List.of(media));
        var focus = session();
        assertTrue(focus.acquire(reminder));
        shadowOf(audio).setActivePlaybackConfigurationsFor(List.of(media, reminder), true);
        shadowOf(audio).setActivePlaybackConfigurationsFor(List.of(reminder), true);
        assertEquals(0, stops);
        shadowOf(audio).setActivePlaybackConfigurationsFor(List.of(media, reminder), true);
        assertEquals(1, stops);
    }

    @Test public void staleSessionAndDeniedFocusCannotStopLaterPlayback() {
        var previous = session();
        var cue = sound(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SONIFICATION);
        assertTrue(previous.acquire(cue));
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                shadowOf(audio).getLastAudioFocusRequest().audioFocusRequest.getFocusGain());
        previous.close();
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED);
        var declined = session();
        assertFalse(declined.acquire(cue));
        previous.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
        declined.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
        assertEquals(0, stops);
    }
}
