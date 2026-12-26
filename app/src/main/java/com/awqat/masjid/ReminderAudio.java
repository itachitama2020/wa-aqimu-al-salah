package com.awqat.masjid;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.net.Uri;
import android.provider.Settings;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;

/** Selects a system-managed notification channel for a user-chosen reminder sound. */
final class ReminderAudio {
    private static final Pattern MEDIA_AUDIO_PATH = Pattern.compile("/[0-9A-Za-z_-]+/audio/media/[0-9]+");

    private ReminderAudio() {}

    static boolean validCustomSound(String value) {
        if (value == null || value.isEmpty() || value.length() > 1024) return false;
        Uri uri = Uri.parse(value);
        if (Settings.System.DEFAULT_NOTIFICATION_URI.equals(uri) || Settings.System.DEFAULT_ALARM_ALERT_URI.equals(uri)
                || Settings.System.DEFAULT_RINGTONE_URI.equals(uri)) return true;
        String path = uri.getEncodedPath();
        // The system picker can return canonical MediaStore URIs with metadata in the query.
        return "content".equals(uri.getScheme()) && "media".equals(uri.getEncodedAuthority())
                && uri.getFragment() == null && path != null && MEDIA_AUDIO_PATH.matcher(path).matches();
    }

    static String channel(Context context, AppSettings.ReminderSound sound, String customSound, String baseChannel,
                          String channelName) {
        if (sound == AppSettings.ReminderSound.SILENT) return AlertScheduler.QUIET_CHANNEL;
        Uri audio = uri(context, sound, customSound);
        if (audio == null) return baseChannel;
        return channelForUri(context, audio, baseChannel, channelName);
    }

    static String channelForUri(Context context, Uri audio, String baseChannel, String channelName) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return baseChannel;
        NotificationChannel base = manager.getNotificationChannel(baseChannel);
        if (base == null || base.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) {
            return baseChannel;
        }
        // Android preserves a channel's original audio URI and user overrides after registration.
        String id = baseChannel + "_sound_" + UUID.nameUUIDFromBytes(audio.toString().getBytes(StandardCharsets.UTF_8));
        if (manager.getNotificationChannel(id) != null) return id;
        NotificationChannel channel = new NotificationChannel(id, channelName, base.getImportance());
        AudioAttributes attributes = base.getAudioAttributes();
        if (attributes == null) attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build();
        channel.setSound(audio, attributes);
        try {
            manager.createNotificationChannel(channel);
            return id;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException unavailable) {
            return baseChannel;
        }
    }

    static Uri uri(Context context, AppSettings.ReminderSound sound, String customSound) {
        String name = switch (sound) {
            case DEFAULT -> "click_short";
            case SINGLE_CLICK_ALT -> "click_alt";
            case DOUBLE_CLICK -> "click_double";
            case DOUBLE_CLICK_ALT -> "click_double_alt";
            case BIRD_SHARP -> "bird_sharp";
            case BIRD_SOFT -> "bird_soft";
            case CANARY -> "canary_song";
            case BIRDS_WATER -> "birds_water";
            case ADHAN -> "adhan";
            case TAKBIR -> "takbir";
            case TAKBIR_QATAMI -> "takbir_qatami";
            case CUSTOM, SILENT -> null;
        };
        if (sound == AppSettings.ReminderSound.CUSTOM && validCustomSound(customSound)) return Uri.parse(customSound);
        return name == null ? null : bundled(context, name);
    }

    static int label(AppSettings.ReminderSound sound) {
        return switch (sound) {
            case DEFAULT -> R.string.preset_sound_click;
            case SINGLE_CLICK_ALT -> R.string.preset_sound_click_alt;
            case DOUBLE_CLICK -> R.string.preset_sound_double_click;
            case DOUBLE_CLICK_ALT -> R.string.preset_sound_double_click_alt;
            case BIRD_SHARP -> R.string.preset_sound_bird_sharp;
            case BIRD_SOFT -> R.string.preset_sound_bird_soft;
            case CANARY -> R.string.preset_sound_canary;
            case BIRDS_WATER -> R.string.preset_sound_birds_water;
            case SILENT -> R.string.preset_sound_silent;
            case ADHAN -> R.string.preset_sound_adhan;
            case TAKBIR -> R.string.sound_recording_takbir_madani;
            case TAKBIR_QATAMI -> R.string.sound_recording_takbir_qatami;
            case CUSTOM -> R.string.preset_sound_device;
        };
    }

    static Uri bundled(Context context, String name) {
        return Uri.parse("android.resource://" + context.getPackageName() + "/raw/" + name);
    }
}
