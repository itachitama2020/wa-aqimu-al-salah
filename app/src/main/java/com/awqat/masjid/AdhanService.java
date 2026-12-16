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
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;

public final class AdhanService extends Service {
    private static final String STOP = "com.awqat.masjid.STOP_PRAYER_AUDIO";
    private static final int PLAYER_NOTIFICATION_ID = 701;
    private static final long PLAYBACK_LIMIT_MS = 6 * 60_000L;
    private static final long EARLY_CLIP_LIMIT_MS = 15_000L;
    private static volatile boolean prayerAudioPlaying;
    private static volatile boolean quietAudioPlaying;
    private static final ArrayDeque<QuietCue> queuedQuietSounds = new ArrayDeque<>();
    private static long serviceRequestSequence;
    private static AdhanService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finishPlayback(false);
    private final AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private final AudioAttributes quietAttributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private final AudioAttributes noticeAttributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private HandlerThread audioThread;
    private Handler audioHandler;
    private volatile int requestGeneration;
    private long serviceRequestGeneration = -1L;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private String key;
    private String title;
    private String body;
    private boolean iqama;
    private PhoneFlip phoneFlip;
    private volatile float adjustedVolume = 1f;
    private volatile int fadeMillis;
    private boolean clipOnly;
    private boolean earlyClip;
    private boolean usingPrayerStatus;
    private Bundle timedAlert;

    static boolean play(Context context, String key, String title, String body, String customSound, boolean iqama,
                        AppSettings.Tone tone, boolean flip, int volume, int fade, PendingIntent screen) {
        AlertScheduler.registerChannels(context);
        Intent intent = new Intent(context, AdhanService.class)
                .putExtra("key", key).putExtra("title", title).putExtra("body", body)
                .putExtra("customSound", customSound).putExtra("iqama", iqama)
                .putExtra("tone", tone.name()).putExtra("flip", flip)
                .putExtra("volume", volume).putExtra("fade", fade).putExtra("screen", screen);
        synchronized (AdhanService.class) {
            boolean alreadyPlaying = prayerAudioPlaying;
            long sequence = ++serviceRequestSequence;
            intent.putExtra("serviceGeneration", sequence);
            prayerAudioPlaying = true;
            try {
                context.startForegroundService(intent);
                return true;
            } catch (IllegalStateException | SecurityException denied) {
                serviceRequestSequence--;
                prayerAudioPlaying = alreadyPlaying;
                Log.i("PrayerAudio", "Background playback is unavailable", denied);
                return false;
            }
        }
    }

    static boolean playQuietTransition(Context context, AppSettings.ReminderSound sound, boolean starting) {
        if (sound == AppSettings.ReminderSound.SILENT) return false;
        return launchQuietSound(context, sound, starting ? "quiet-start" : "quiet-end",
                tr(starting ? "بدأ الصامت" : "انتهى الصامت"), tr("صامت أوقات الصلاة"), 60_000L, true);
    }

    static boolean previewQuietSound(Context context, AppSettings.ReminderSound sound) {
        if (sound == AppSettings.ReminderSound.SILENT) return false;
        return launchQuietSound(context, sound, "quiet-preview", tr("معاينة الصوت"), tr("صوت الصامت"), 5_000L, false);
    }

    static boolean playTimedAlert(Context context, String key, String title, String body, Uri path,
                                  AlertOptions options, Bundle controls) {
        return launchClip(context, key, title, body, path.toString(),
                options.timed() ? options.durationMinutes() * 60_000L : EARLY_CLIP_LIMIT_MS,
                true, null, controls, options.fadeSeconds());
    }

    static void stopScreenPrayer(String key) {
        AdhanService active = instance;
        if (active != null && key != null && key.equals(active.key) && !active.clipOnly) {
            active.finishPlayback(false);
        }
    }

    static void stopTimedAlert(String token) {
        synchronized (AdhanService.class) {
            AdhanService active = instance;
            if (active == null || token == null) return;
            active.handler.post(() -> {
                if (active.timedAlert != null && token.equals(active.timedAlert.getString("token"))) {
                    active.finishPlayback(false);
                }
            });
        }
    }

    static boolean isPrayerAudioActive() {
        return prayerAudioPlaying || quietAudioPlaying;
    }

    private static boolean launchQuietSound(Context context, AppSettings.ReminderSound sound, String key,
                                            String title, String body, long timeout, boolean queueIfBusy) {
        Uri source = ReminderAudio.uri(context, sound, "");
        if (source == null) return false;
        return launchClip(context, key, title, body, source.toString(), timeout, false,
                queueIfBusy ? sound : null, null, 0);
    }

    private static boolean launchClip(Context context, String key, String title, String body, String path,
                                      long timeout, boolean early, AppSettings.ReminderSound queuedSound,
                                      Bundle controls, int fade) {
        AlertScheduler.registerChannels(context);
        Intent intent = new Intent(context, AdhanService.class)
                .putExtra("key", key)
                .putExtra("title", title)
                .putExtra("body", body)
                .putExtra("customSound", path).putExtra("earlyClip", early)
                .putExtra("clipOnly", true).putExtra("clipTimeout", timeout)
                .putExtra(TimedAlerts.SERVICE_DATA, controls).putExtra("fade", fade);
        synchronized (AdhanService.class) {
            if (prayerAudioPlaying || quietAudioPlaying) {
                if (queuedSound != null) queuedQuietSounds.addLast(new QuietCue(queuedSound, key.equals("quiet-start")));
                return queuedSound != null;
            }
            long sequence = ++serviceRequestSequence;
            intent.putExtra("serviceGeneration", sequence);
            quietAudioPlaying = true;
            try {
                context.startForegroundService(intent);
                return true;
            } catch (IllegalStateException | SecurityException denied) {
                serviceRequestSequence--;
                quietAudioPlaying = false;
                Log.i("PrayerAudio", "A prayer sound clip could not start", denied);
            }
        }
        playNextQuietSound(context);
        return false;
    }

    private static void playNextQuietSound(Context context) {
        synchronized (AdhanService.class) {
            if (prayerAudioPlaying || quietAudioPlaying || queuedQuietSounds.isEmpty()) return;
            QuietCue next = queuedQuietSounds.removeFirst();
            playQuietTransition(context, next.sound, next.starting);
        }
    }

    private static final class QuietCue {
        final AppSettings.ReminderSound sound;
        final boolean starting;

        QuietCue(AppSettings.ReminderSound sound, boolean starting) {
            this.sound = sound;
            this.starting = starting;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audioThread = new HandlerThread("PrayerAudio");
        audioThread.start();
        audioHandler = new Handler(audioThread.getLooper());
        synchronized (AdhanService.class) {
            instance = this;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            finishPlayback(false);
            return START_NOT_STICKY;
        }
        String requestedKey = intent.getStringExtra("key");
        if (key != null && requestedKey == null) return START_NOT_STICKY;
        synchronized (AdhanService.class) {
            serviceRequestGeneration = intent.getLongExtra("serviceGeneration", serviceRequestGeneration);
            if (key != null) leaveNotification(false);
            if (clipOnly) quietAudioPlaying = false;
            else if (key != null) prayerAudioPlaying = false;
            releasePlayer();
            key = requestedKey;
            title = intent.getStringExtra("title");
            body = intent.getStringExtra("body");
            iqama = intent.getBooleanExtra("iqama", false);
            clipOnly = intent.getBooleanExtra("clipOnly", false);
            earlyClip = clipOnly && intent.getBooleanExtra("earlyClip", false);
            timedAlert = intent.getBundleExtra(TimedAlerts.SERVICE_DATA);
            if (!clipOnly) prayerAudioPlaying = true;
            else quietAudioPlaying = true;
        }

        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, AdhanService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        @SuppressWarnings("deprecation")
        PendingIntent screen = intent.getParcelableExtra("screen");
        android.app.Notification prayerStatus = screen == null && timedAlert == null
                ? PrayerNotifications.forForegroundPlayback(this) : null;
        boolean previouslyShared = usingPrayerStatus;
        usingPrayerStatus = prayerStatus != null;
        android.app.Notification notice = timedAlert == null ? prayerStatus
                : TimedAlerts.build(this, title, body, timedAlert, true, TimedAlerts.CHANNEL);
        if (notice == null) {
            android.app.Notification.Builder playback = PrayerNotifications.builder(this,
                            screen == null ? AlertScheduler.PLAYBACK_CHANNEL : AlertScheduler.POPUP_CHANNEL, title, body)
                    .setOngoing(true).setOnlyAlertOnce(true)
                    .addAction(new android.app.Notification.Action.Builder(null, tr("إيقاف الصوت"), stop).build());
            if (screen != null) {
                playback.setCategory(android.app.Notification.CATEGORY_ALARM).setContentIntent(screen);
                if (AlertScheduler.canShowScreen(getSystemService(android.app.NotificationManager.class),
                        AlertScheduler.POPUP_CHANNEL)) playback.setFullScreenIntent(screen, true);
            } else if (Build.VERSION.SDK_INT >= 31) {
                playback.setForegroundServiceBehavior(android.app.Notification.FOREGROUND_SERVICE_DEFERRED);
            }
            notice = playback.build();
        }
        int notificationId = usingPrayerStatus ? PrayerNotifications.STATUS_ID : PLAYER_NOTIFICATION_ID;
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(notificationId, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(notificationId, notice);
        }
        if (previouslyShared && !usingPrayerStatus) refreshPrayerStatus();

        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null) {
            finishPlayback(!clipOnly || earlyClip);
            return START_NOT_STICKY;
        }
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(playbackAttributes())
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
        int fadeSeconds = intent.getIntExtra("fade", 0);
        fadeMillis = fadeSeconds > 0 ? 1000 * AppSettings.clampFadeSeconds(fadeSeconds) : 0;
        long clipTimeout = intent.getLongExtra("clipTimeout", 60_000L);
        long timedDuration = timedAlert == null || !timedAlert.getBoolean("loop") ? 0 : clipTimeout;
        int generation = requestGeneration;
        if (intent.getBooleanExtra("flip", false)) phoneFlip = new PhoneFlip();
        audioHandler.post(() -> {
            if (clipOnly) {
                trySource(Uri.parse(customSound), 0, false, generation, timedDuration);
            } else if (AppSettings.Tone.TAKBIR.name().equals(tone)) {
                trySource(bundled(R.raw.takbir), 1, false, generation);
            } else if (AppSettings.Tone.SYSTEM.name().equals(tone)) {
                tryFallback(2, false, generation);
            } else if (customSound != null && !customSound.isEmpty()) {
                trySource(Uri.parse(customSound), 0, useIqama, generation);
            } else {
                tryFallback(1, useIqama, generation);
            }
        });
        handler.postDelayed(timeout, clipOnly ? clipTimeout : PLAYBACK_LIMIT_MS);
        return START_NOT_STICKY;
    }

    private Uri bundled(int rawId) {
        return Uri.parse(ContentResolver.SCHEME_ANDROID_RESOURCE + "://" + getPackageName() + "/" + rawId);
    }

    private void tryFallback(int stage, boolean useIqama, int generation) {
        if (generation != requestGeneration) return;
        if (clipOnly) {
            complete(generation, earlyClip);
            return;
        }
        if (stage <= 1) {
            int rawId = useIqama ? R.raw.iqama : R.raw.adhan;
            trySource(bundled(rawId), 1, useIqama, generation);
        } else if (stage <= 2) {
            trySource(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), 2, useIqama, generation);
        } else {
            complete(generation, true);
        }
    }

    private AudioAttributes playbackAttributes() {
        if (earlyClip) return noticeAttributes;
        return clipOnly ? quietAttributes : attributes;
    }

    private void trySource(Uri uri, int stage, boolean useIqama, int generation) {
        trySource(uri, stage, useIqama, generation, 0);
    }

    private void trySource(Uri uri, int stage, boolean useIqama, int generation, long timedDuration) {
        if (generation != requestGeneration) return;
        releaseMedia();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(playbackAttributes());
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            player.setOnPreparedListener(ready -> {
                if (player != ready || generation != requestGeneration) return;
                try {
                    float volume = adjustedVolume;
                    int clipDuration = ready.getDuration();
                    int ramp = timedDuration == 0 && clipDuration > 0 ? Math.min(fadeMillis, clipDuration) : fadeMillis;
                    float starting = ramp == 0 ? volume : volume * 0.15f;
                    ready.setVolume(starting, starting);
                    ready.setLooping(timedDuration > 0);
                    ready.start();
                    if (timedDuration > 0) handler.post(() -> {
                        if (generation != requestGeneration) return;
                        handler.removeCallbacks(timeout);
                        handler.postDelayed(timeout, timedDuration);
                    });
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
        Context app = getApplicationContext();
        synchronized (AdhanService.class) {
            if (!clipOnly) {
                prayerAudioPlaying = false;
            } else {
                quietAudioPlaying = false;
            }
            releasePlayer();
            stopForeground(usingPrayerStatus ? STOP_FOREGROUND_DETACH : STOP_FOREGROUND_REMOVE);
            leaveNotification(fallbackSound);
            stopSelf();
        }
        if (usingPrayerStatus) {
            usingPrayerStatus = false;
            refreshPrayerStatus();
        }
        handler.postDelayed(() -> playNextQuietSound(app), 500L);
    }

    private void refreshPrayerStatus() {
        PrayerNotifications.updateStatus(this, new AppSettings(this), Instant.now());
    }

    private void leaveNotification(boolean fallbackSound) {
        if (key == null) return;
        if (clipOnly) {
            if (timedAlert != null) {
                TimedAlerts.showFinished(this, title, body, timedAlert);
                timedAlert = null;
            } else if (earlyClip) {
                AlertScheduler.notify(this, key, title, body, fallbackSound ? AlertScheduler.EARLY_CHANNEL : AlertScheduler.QUIET_CHANNEL);
            }
            key = null;
            return;
        }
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
        if (timedAlert != null) leaveNotification(false);
        if (usingPrayerStatus) {
            stopForeground(STOP_FOREGROUND_DETACH);
            refreshPrayerStatus();
        }
        releasePlayer();
        synchronized (AdhanService.class) {
            if (instance == this) instance = null;
            if (serviceRequestGeneration == serviceRequestSequence) {
                prayerAudioPlaying = false;
                quietAudioPlaying = false;
            }
        }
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
