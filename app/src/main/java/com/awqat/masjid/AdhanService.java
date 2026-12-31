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
    private static final AudioAttributes ALARM = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private static final AudioAttributes MEDIA = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private HandlerThread audioThread;
    private Handler audioHandler;
    private volatile int requestGeneration;
    private long serviceRequestGeneration = -1L;
    private MediaPlayer player;
    private PrayerAudioFocus focus;
    private AudioAttributes playbackPolicy = MEDIA;
    private String key;
    private String title;
    private String body;
    private boolean iqama;
    private PhoneFlip phoneFlip;
    // Confined to the audio worker, including retries on a different source.
    private float adjustedVolume = 1f;
    private int fadeMillis;
    private boolean silentSession;
    private boolean clipOnly;
    private boolean earlyClip;
    private boolean usingPrayerStatus;
    private Bundle timedAlert;
    private Runnable pendingScreen;

    static boolean play(Context context, String key, String title, String body, String customSound, boolean iqama,
                        AppSettings.Tone tone, boolean flip, int volume, int fade, PendingIntent screen) {
        return play(context, key, title, body, customSound, iqama, tone, flip, volume, fade, screen, -1, 1);
    }

    static boolean play(Context context, String key, String title, String body, String customSound, boolean iqama,
                        AppSettings.Tone tone, boolean flip, int volume, int fade, PendingIntent screen,
                        int prayer, int moves) {
        AlertScheduler.registerChannels(context);
        Intent intent = new Intent(context, AdhanService.class)
                .putExtra("prayer", prayer).putExtra("stopMoves", moves)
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

    static boolean playQuietTransition(Context context, String sound, QuietCueType type) {
        return playQuietTransition(context, sound, type, 0);
    }

    static boolean playQuietTransition(Context context, String sound, QuietCueType type, long deadline) {
        if (AppSettings.IQAMA_NO_SOUND.equals(sound)) return false;
        String title = switch (type) {
            case START -> tr("بدأ الصامت");
            case END -> tr("انتهى الصامت");
            case BEFORE_DND -> L10n.localized(context).getString(R.string.cue_dnd_soon);
            case AFTER_DND -> L10n.localized(context).getString(R.string.cue_dnd_finished);
        };
        boolean warning = type == QuietCueType.BEFORE_DND;
        if (warning && deadline <= System.currentTimeMillis()) return false;
        return launchClip(context, "quiet-" + type.name(), title, tr("صامت أوقات الصلاة"),
                CueSounds.playbackPath(context, sound), warning ? AlertScheduler.DND_LEAD_MS : 60_000L,
                false, warning ? null : new QuietCue(sound, type), null, 0, warning ? deadline : 0);
    }

    static boolean previewQuietSound(Context context, String sound) {
        AdhanService current = instance;
        if (current != null && "quiet-preview".equals(current.key)) current.finishPlayback(false);
        if (AppSettings.IQAMA_NO_SOUND.equals(sound)) return false;
        return launchClip(context, "quiet-preview", tr("معاينة الصوت"), tr("صوت الصامت"),
                CueSounds.playbackPath(context, sound), 5_000L, false, null, null, 0, 0);
    }

    static boolean playTimedAlert(Context context, String key, String title, String body, Uri path,
                                  AlertOptions options, Bundle controls) {
        return launchClip(context, key, title, body, path.toString(),
                options.timed() ? options.durationMinutes() * 60_000L : EARLY_CLIP_LIMIT_MS,
                true, null, controls, options.fadeSeconds(), controls.getLong("alertDeadline"));
    }

    // Consult the actual playback session, not the much longer notification action lifetime.
    static synchronized boolean ownsScreen(String prayerKey, Bundle data) {
        AdhanService active = instance;
        if (active == null || active.key == null) return false;
        if (data == null) return !active.clipOnly && !active.iqama && active.key.equals(prayerKey);
        String token = data.getString("token");
        return active.timedAlert != null && token != null && token.equals(active.timedAlert.getString("token"));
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

    private static boolean launchClip(Context context, String key, String title, String body, String path,
                                      long timeout, boolean early, QuietCue queuedSound,
                                      Bundle controls, int fade, long deadline) {
        AlertScheduler.registerChannels(context);
        Intent intent = new Intent(context, AdhanService.class)
                .putExtra("key", key)
                .putExtra("title", title)
                .putExtra("body", body)
                .putExtra("customSound", path).putExtra("earlyClip", early)
                .putExtra("clipOnly", true).putExtra("clipTimeout", timeout).putExtra("clipDeadline", deadline)
                .putExtra(TimedAlerts.SERVICE_DATA, controls).putExtra("fade", fade);
        synchronized (AdhanService.class) {
            if (prayerAudioPlaying || quietAudioPlaying) {
                if (queuedSound != null) queuedQuietSounds.addLast(queuedSound);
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
            playQuietTransition(context, next.sound, next.type);
        }
    }

    private record QuietCue(String sound, QuietCueType type) {}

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
            if (key != null) {
                leaveNotification(false);
            }
            if (clipOnly) quietAudioPlaying = false;
            else prayerAudioPlaying = false;
            releasePlayer();
            key = requestedKey;
            silentSession = false;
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
        playbackPolicy = playbackAttributes(key);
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

        if (("quiet-" + QuietCueType.AFTER_DND.name()).equals(key)) {
            afterDnd(intent, screen, requestGeneration, SystemClock.elapsedRealtime() + 2000);
        } else {
            beginPlayback(intent, screen);
        }
        return START_NOT_STICKY;
    }

    private void afterDnd(Intent intent, PendingIntent screen, int generation, long deadline) {
        if (generation != requestGeneration) return;
        var manager = getSystemService(android.app.NotificationManager.class);
        if (manager != null && manager.getCurrentInterruptionFilter() == android.app.NotificationManager.INTERRUPTION_FILTER_ALL) {
            beginPlayback(intent, screen);
        } else if (SystemClock.elapsedRealtime() < deadline) {
            handler.postDelayed(() -> afterDnd(intent, screen, generation, deadline), 100);
        } else {
            finishPlayback(false);
        }
    }

    private void beginPlayback(Intent intent, PendingIntent screen) {
        long deadline = intent.getLongExtra("clipDeadline", 0);
        if (deadline > 0 && deadline <= System.currentTimeMillis()) {
            finishPlayback(false);
            return;
        }
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null) {
            finishPlayback(!clipOnly || earlyClip);
            return;
        }
        boolean alarm = playbackPolicy.getUsage() == AudioAttributes.USAGE_ALARM;
        boolean allowInSilent = getSharedPreferences(AppSettings.STORE, MODE_PRIVATE)
                .getBoolean(AppSettings.SOUND_IN_SILENT_KEY, false);
        boolean muted = alarm && alarmMuted(audio.getStreamVolume(AudioManager.STREAM_ALARM),
                audio.getRingerMode(), allowInSilent);
        boolean display = screen != null || timedAlert != null && timedAlert.getBoolean("useScreen", true);
        int prayer = timedAlert == null ? intent.getIntExtra("prayer", -1) : timedAlert.getInt("prayer", -1);
        int moves = timedAlert == null ? intent.getIntExtra("stopMoves", 1) : timedAlert.getInt("stopMoves", 1);
        long clipTimeout = intent.getLongExtra("clipTimeout", 60_000L);
        if (deadline > 0) clipTimeout = Math.min(clipTimeout, deadline - System.currentTimeMillis());
        silentSession = muted;
        if (muted) {
            if (!display) {
                finishPlayback(false);
                return;
            }
            // Keep the same playback clock without taking audio focus or emitting sound.
            synchronized (AdhanService.class) {
                if (clipOnly) quietAudioPlaying = false;
                else prayerAudioPlaying = false;
            }
        } else {
            focus = new PrayerAudioFocus(audio, handler, this::interruptPlayback);
            if (!focus.acquire(playbackPolicy, clipOnly && !earlyClip)) {
                interruptPlayback();
                return;
            }
        }
        if (display) {
            pendingScreen = () -> AlertPresentation.show(this, key, title, body, prayer, moves, timedAlert);
        }
        String customSound = intent.getStringExtra("customSound");
        boolean useIqama = iqama;
        String tone = intent.getStringExtra("tone");
        float target = muted ? 0f : Math.max(1, Math.min(100, intent.getIntExtra("volume", 100))) / 100f;
        int fadeSeconds = intent.getIntExtra("fade", 0);
        int fade = !muted && fadeSeconds > 0 ? 1000 * AppSettings.clampFadeSeconds(fadeSeconds) : 0;
        long timedDuration = timedAlert == null || !timedAlert.getBoolean("loop") ? 0 : clipTimeout;
        int generation = requestGeneration;
        if (intent.getBooleanExtra("flip", false)) phoneFlip = new PhoneFlip();
        audioHandler.post(() -> {
            if (generation != requestGeneration) return;
            adjustedVolume = target;
            fadeMillis = fade;
            if (clipOnly) {
                trySource(Uri.parse(customSound), 0, false, generation, timedDuration, deadline);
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

    static boolean alarmMuted(int alarmVolume, int ringerMode, boolean allowInSilent) {
        return alarmVolume == 0 || !allowInSilent && ringerMode != AudioManager.RINGER_MODE_NORMAL;
    }

    static AudioAttributes playbackAttributes(String key) {
        // Notification sounds are posted by TimedAlerts. Long scheduled alarms use
        // the same stream with or without a full-screen intent. Never use call audio.
        return key == null || "quiet-preview".equals(key) ? MEDIA : ALARM;
    }

    private void trySource(Uri uri, int stage, boolean useIqama, int generation) {
        trySource(uri, stage, useIqama, generation, 0, 0);
    }

    private void trySource(Uri uri, int stage, boolean useIqama, int generation, long timedDuration, long deadline) {
        if (generation != requestGeneration) return;
        releaseMedia();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(playbackPolicy);
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            player.setOnPreparedListener(ready -> {
                if (player != ready || generation != requestGeneration) return;
                try {
                    float volume = adjustedVolume;
                    int clipDuration = ready.getDuration();
                    int ramp = PlaybackFade.duration(fadeMillis, clipDuration, timedDuration > 0);
                    if (deadline > 0) {
                        ramp = PlaybackFade.withinDeadline(ramp, deadline - System.currentTimeMillis());
                    }
                    ready.setLooping(timedDuration > 0);
                    // Set the first frame explicitly. A device accepting a VolumeShaper
                    // does not tell us what gain it actually applied to the track.
                    float initial = ramp > 0 ? volume * PlaybackFade.gain(0) : volume;
                    ready.setVolume(initial, initial);
                    if (deadline > 0 && System.currentTimeMillis() >= deadline) {
                        complete(generation, false);
                        return;
                    }
                    ready.start();
                    handler.post(() -> {
                        if (generation != requestGeneration) return;
                        long remaining = deadline > 0 ? deadline - System.currentTimeMillis() : Long.MAX_VALUE;
                        if (remaining <= 0) {
                            finishPlayback(false);
                            return;
                        }
                        if (timedDuration > 0) {
                            handler.removeCallbacks(timeout);
                            handler.postDelayed(timeout, Math.min(remaining, timedDuration));
                        } else if (pendingScreen != null && clipDuration > 0) {
                            // Completion closes the screen. Only use a watchdog if the player stalls.
                            handler.removeCallbacks(timeout);
                            handler.postDelayed(timeout, Math.min(remaining, clipDuration + 5000L));
                        }
                        Runnable show = pendingScreen;
                        pendingScreen = null;
                        if (show != null) show.run();
                    });
                    if (ramp > 0) rampVolume(ready, generation, SystemClock.elapsedRealtime(), ramp, volume);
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

    private void rampVolume(MediaPlayer ready, int generation, long started, int ramp, float high) {
        if (player != ready || requestGeneration != generation) return;
        float fraction = Math.min(1, (SystemClock.elapsedRealtime() - started) / (float) ramp);
        float level = high * PlaybackFade.gain(fraction);
        try {
            ready.setVolume(level, level);
        } catch (IllegalStateException stopped) {
            return;
        }
        if (fraction < 1) audioHandler.postDelayed(() -> rampVolume(ready, generation, started, ramp, high),
                Math.max(1, Math.min(30, ramp / 16)));
    }

    private void complete(int generation, boolean fallbackSound) {
        handler.post(() -> {
            if (generation == requestGeneration) finishPlayback(fallbackSound);
        });
    }

    private void interruptPlayback() {
        synchronized (AdhanService.class) {
            queuedQuietSounds.clear();
        }
        finishPlayback(false);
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
            leaveNotification(fallbackSound && !silentSession);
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
                AlertPresentation.close(key, timedAlert);
                TimedAlerts.showFinished(this, title, body, timedAlert);
                timedAlert = null;
            } else if (earlyClip) {
                AlertScheduler.notify(this, key, title, body, fallbackSound ? AlertScheduler.EARLY_CHANNEL : AlertScheduler.QUIET_CHANNEL);
            }
            key = null;
            return;
        }
        if (!iqama) AlertPresentation.close(key, null);
        AlertScheduler.clearAdhanScreen(this, key);
        String channel = !fallbackSound ? AlertScheduler.QUIET_CHANNEL :
                iqama ? AlertScheduler.IQAMA_CHANNEL : AlertScheduler.ADHAN_CHANNEL;
        AlertScheduler.notify(this, key, title, body, channel);
        key = null;
    }

    private void releasePlayer() {
        pendingScreen = null;
        handler.removeCallbacks(timeout);
        if (phoneFlip != null) {
            phoneFlip.stop();
            phoneFlip = null;
        }
        requestGeneration++;
        audioHandler.post(this::releaseMedia);
        if (focus != null) {
            focus.close();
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
        if (key != null && !iqama && !clipOnly) AlertPresentation.close(key, null);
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
