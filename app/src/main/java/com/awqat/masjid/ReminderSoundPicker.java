package com.awqat.masjid;

import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

final class ReminderSoundPicker {
    private ReminderSoundPicker() {}

    static Intent deviceIntent(MainActivity activity, AppSettings.ReminderSound sound, String custom) {
        Uri selected = switch (sound) {
            case SILENT -> null;
            case DEFAULT, SINGLE_CLICK_ALT, DOUBLE_CLICK, DOUBLE_CLICK_ALT -> null;
            case CUSTOM -> ReminderAudio.validCustomSound(custom) ? Uri.parse(custom) : null;
            default -> null;
        };
        return new Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, selected)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, activity.getString(R.string.preset_sound_device));
    }

    @SuppressWarnings("deprecation")
    static PresetReminders.Sound parseResult(Intent data) {
        if (data == null || !data.hasExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)) return null;
        Uri uri = Build.VERSION.SDK_INT >= 33
                ? data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri.class)
                : data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
        if (uri == null) return new PresetReminders.Sound(AppSettings.ReminderSound.SILENT, "");
        if (RingtoneManager.isDefault(uri)) return PresetReminders.Sound.SYSTEM;
        String stored = uri.toString();
        return ReminderAudio.validCustomSound(stored)
                ? new PresetReminders.Sound(AppSettings.ReminderSound.CUSTOM, stored) : null;
    }

    static String label(MainActivity activity, AppSettings.ReminderSound sound, String custom) {
        return activity.getString(switch (sound) {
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
            case TAKBIR -> R.string.preset_sound_takbir;
            case CUSTOM -> R.string.preset_sound_device;
        });
    }
}
