package com.awqat.masjid;

final class ReminderColors {
    static final int DEFAULT_ACCENT = 0xffd6ad59;
    static final int PRESET_ACCENT = 0xff8b8aab;
    static final int[] SWATCHES = {
            DEFAULT_ACCENT, 0xffe27172, 0xffcc7baf, 0xff9b8aea,
            0xff6099e4, 0xff45b7c6, 0xff55b48b, 0xffd98b53
    };
    static final int[] NAMES = {
            R.string.reminder_color_gold, R.string.reminder_color_red, R.string.reminder_color_pink,
            R.string.reminder_color_purple, R.string.reminder_color_blue, R.string.reminder_color_turquoise,
            R.string.reminder_color_green, R.string.reminder_color_orange
    };

    private ReminderColors() {}

    static int opaque(int color) { return color | 0xff000000; }

    static int indexOf(int color) {
        for (int i = 0; i < SWATCHES.length; i++) if (SWATCHES[i] == color) return i;
        return -1;
    }

    static int blend(int base, int tint, int percent) {
        int red = blendChannel(base >> 16, tint >> 16, percent);
        int green = blendChannel(base >> 8, tint >> 8, percent);
        int blue = blendChannel(base, tint, percent);
        return opaque(red << 16 | green << 8 | blue);
    }

    private static int blendChannel(int base, int tint, int percent) {
        return ((base & 0xff) * (100 - percent) + (tint & 0xff) * percent) / 100;
    }
}
