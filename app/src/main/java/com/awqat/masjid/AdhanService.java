package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;

public final class AdhanService extends Service {
    private static final String STOP = "com.awqat.masjid.STOP_PRAYER_AUDIO";
    private static final int PLAYER_NOTIFICATION_ID = 701;
    private static final long PLAYBACK_LIMIT_MS = 6 * 60_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finishPlayback(false);
    private final AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private HandlerThread audioThread;
    private Handler audioHandler;
    private volatile int requestGeneration;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private String key;
    private String title;
    private String body;
    private boolean iqama;
    private PhoneFlip phoneFlip;
    private volatile float adjustedVolume = 1f;
    private volatile int fadeMillis;

    static boolean play(Context context, String key, String title, String body, String customSound, boolean iqama,
                        AppSettings.Tone tone, boolean flip, int volume, int fade, PendingIntent screen) {
        AlertScheduler.registerChannels(context);
        Intent intent = new Intent(context, AdhanService.class)
                .putExtra("key", key).putExtra("title", title).putExtra("body", body)
                .putExtra("customSound", customSound).putExtra("iqama", iqama)
                .putExtra("tone", tone.name()).putExtra("flip", flip)
                .putExtra("volume", volume).putExtra("fade", fade).putExtra("screen", screen);
        try {
            context.startForegroundService(intent);
            return true;
        } catch (IllegalStateException | SecurityException denied) {
            Log.i("PrayerAudio", "Background playback is unavailable", denied);
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audioThread = new HandlerThread("PrayerAudio");
        audioThread.start();
        audioHandler = new Handler(audioThread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            finishPlayback(false);
            return START_NOT_STICKY;
        }
        String requestedKey = intent.getStringExtra("key");
        if (key != null && requestedKey == null) return START_NOT_STICKY;
        if (key != null) leaveNotification(false);
        releasePlayer();
        key = requestedKey;
        title = intent.getStringExtra("title");
        body = intent.getStringExtra("body");
        iqama = intent.getBooleanExtra("iqama", false);

        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, AdhanService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        @SuppressWarnings("deprecation")
        PendingIntent screen = intent.getParcelableExtra("screen");
        android.app.Notification.Builder notice = PrayerNotifications.builder(this,
                        screen == null ? AlertScheduler.PLAYBACK_CHANNEL : AlertScheduler.POPUP_CHANNEL, title, body)
                .setOngoing(true).setOnlyAlertOnce(true)
                .setGroup(PrayerNotifications.eventGroup(key == null ? "audio-preview" : key))
                .addAction(new android.app.Notification.Action.Builder(null, tr("إيقاف الصوت"), stop).build());
        if (screen != null) notice.setCategory(android.app.Notification.CATEGORY_ALARM)
                .setContentIntent(screen).setFullScreenIntent(screen, true);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(PLAYER_NOTIFICATION_ID, notice.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(PLAYER_NOTIFICATION_ID, notice.build());
        }

        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null) {
            finishPlayback(true);
            return START_NOT_STICKY;
        }
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(change -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        finishPlayback(false);
                    }
                }, handler).build();
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            finishPlayback(false);
            return START_NOT_STICKY;
        }
        String customSound = intent.getStringExtra("customSound");
        boolean useIqama = iqama;
        String tone = intent.getStringExtra("tone");
        adjustedVolume = Math.max(1, Math.min(100, intent.getIntExtra("volume", 100))) / 100f;
        fadeMillis = 1000 * Math.max(0, Math.min(45, intent.getIntExtra("fade", 0)));
        int generation = requestGeneration;
        if (intent.getBooleanExtra("flip", false)) phoneFlip = new PhoneFlip();
        audioHandler.post(() -> {
            if (AppSettings.Tone.TAKBIR.name().equals(tone)) {
                trySource(bundled(R.raw.takbir), 1, false, generation);
            } else if (AppSettings.Tone.SYSTEM.name().equals(tone)) {
                tryFallback(2, false, generation);
            } else if (!useIqama && customSound != null && !customSound.isEmpty()) {
                trySource(Uri.parse(customSound), 0, false, generation);
            } else {
                tryFallback(1, useIqama, generation);
            }
        });
        handler.postDelayed(timeout, PLAYBACK_LIMIT_MS);
        return START_NOT_STICKY;
    }

    private Uri bundled(int rawId) {
        return Uri.parse(ContentResolver.SCHEME_ANDROID_RESOURCE + "://" + getPackageName() + "/" + rawId);
    }

    private void tryFallback(int stage, boolean useIqama, int generation) {
        if (generation != requestGeneration) return;
        if (stage <= 1) {
            int rawId = useIqama ? R.raw.iqama : R.raw.adhan;
            trySource(bundled(rawId), 1, useIqama, generation);
        } else if (stage <= 2) {
            trySource(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), 2, useIqama, generation);
        } else {
            complete(generation, true);
        }
    }

    private void trySource(Uri uri, int stage, boolean useIqama, int generation) {
        if (generation != requestGeneration) return;
        releaseMedia();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(attributes);
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            player.setOnPreparedListener(ready -> {
                if (player != ready || generation != requestGeneration) return;
                try {
                    float volume = adjustedVolume;
                    int ramp = Math.min(fadeMillis, Math.max(1, ready.getDuration() / 2));
                    float starting = ramp == 0 ? volume : volume * 0.15f;
                    ready.setVolume(starting, starting);
                    ready.start();
                    if (ramp > 0) rampVolume(ready, generation, SystemClock.elapsedRealtime(), ramp, starting, volume);
                } catch (IllegalStateException unableToStart) {
                    tryFallback(stage + 1, useIqama, generation);
                }
            });
            player.setOnCompletionListener(finished -> {
                if (player == finished) complete(generation, false);
            });
            player.setOnErrorListener((failed, what, extra) -> {
                if (player == failed) tryFallback(stage + 1, useIqama, generation);
                return true;
            });
            player.setDataSource(this, uri);
            player.prepareAsync();
        } catch (IOException | RuntimeException error) {
            Log.w("PrayerAudio", "Could not open prayer audio: " + error.getClass().getSimpleName());
            tryFallback(stage + 1, useIqama, generation);
        }
    }

    private void rampVolume(MediaPlayer ready, int generation, long started, int ramp, float low, float high) {
        if (player != ready || requestGeneration != generation) return;
        float fraction = Math.min(1, (SystemClock.elapsedRealtime() - started) / (float) ramp);
        float level = low + (high - low) * fraction;
        ready.setVolume(level, level);
        if (fraction < 1) audioHandler.postDelayed(() -> rampVolume(ready, generation, started, ramp, low, high), 125);
    }

    private void complete(int generation, boolean fallbackSound) {
        handler.post(() -> {
            if (generation == requestGeneration) finishPlayback(fallbackSound);
        });
    }

    private void finishPlayback(boolean fallbackSound) {
        releasePlayer();
        stopForeground(STOP_FOREGROUND_REMOVE);
        leaveNotification(fallbackSound);
        stopSelf();
    }

    private void leaveNotification(boolean fallbackSound) {
        if (key == null) return;
        AlertScheduler.clearAdhanScreen(this, key);
        String channel = !fallbackSound ? AlertScheduler.QUIET_CHANNEL :
                iqama ? AlertScheduler.IQAMA_CHANNEL : AlertScheduler.ADHAN_CHANNEL;
        AlertScheduler.notify(this, key, title, body, channel);
        key = null;
    }

    private void releasePlayer() {
        handler.removeCallbacks(timeout);
        if (phoneFlip != null) {
            phoneFlip.stop();
            phoneFlip = null;
        }
        requestGeneration++;
        audioHandler.post(this::releaseMedia);
        if (focus != null) {
            AudioManager audio = getSystemService(AudioManager.class);
            if (audio != null) audio.abandonAudioFocusRequest(focus);
            focus = null;
        }
    }

    private void releaseMedia() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    @Override
    public void onDestroy() {
        releasePlayer();
        audioThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private final class PhoneFlip implements SensorEventListener {
        private final SensorManager manager = getSystemService(SensorManager.class);
        private boolean armed;
        private boolean initialized;
        private long faceDownSince;
        private float z;
        private boolean filtered;

        PhoneFlip() {
            if (manager == null) return;
            Sensor sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY);
            if (sensor == null) {
                sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                filtered = true;
            }
            if (sensor != null) manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler);
        }

        @Override public void onSensorChanged(SensorEvent event) {
            z = filtered && initialized ? z * 0.75f + event.values[2] * 0.25f : event.values[2];
            initialized = true;
            if (z > -4f) armed = true;
            if (!armed || z > -8.3f) {
                faceDownSince = 0;
                return;
            }
            if (faceDownSince == 0) faceDownSince = event.timestamp;
            if (event.timestamp - faceDownSince >= 350_000_000L) finishPlayback(false);
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

        void stop() {
            if (manager != null) manager.unregisterListener(this);
        }
    }
}
