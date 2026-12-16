package com.awqat.masjid;

/** Persistent library selections for automatic mode changes. */
enum QuietCueType {
    START("quietCueStart", true), END("quietCueEnd", false),
    BEFORE_DND("quietCueBeforeDnd", true), AFTER_DND("quietCueAfterDnd", false);

    final String key;
    final boolean entering;

    QuietCueType(String key, boolean entering) {
        this.key = key;
        this.entering = entering;
    }

    String fromLegacy(String value) {
        AppSettings.ReminderSound fallback = entering ? AppSettings.ReminderSound.DEFAULT
                : AppSettings.ReminderSound.SINGLE_CLICK_ALT;
        var sound = AppSettings.readEnum(fallback, value);
        if (sound == AppSettings.ReminderSound.SILENT) return AppSettings.IQAMA_NO_SOUND;
        return "builtin:" + (sound == AppSettings.ReminderSound.CUSTOM ? fallback : sound).name();
    }

    static boolean isSelection(String key) {
        for (var type : values()) if (type.key.equals(key)) return true;
        return false;
    }
}
