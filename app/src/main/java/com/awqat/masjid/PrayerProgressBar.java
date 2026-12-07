package com.awqat.masjid;

import android.animation.ArgbEvaluator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

final class PrayerProgressBar {
    private static final int WIDTH = 200;
    private static final int HEIGHT = 8;
    private static final ArgbEvaluator COLORS = new ArgbEvaluator();

    private PrayerProgressBar() {}

    static int color(PrayerStatusWindow window, int green, int yellow, int red) {
        return window.phase == PrayerStatusWindow.RED ? red : (int) COLORS.evaluate(window.yellowAmount, green, yellow);
    }

    static Bitmap render(int progress, int color, int track, boolean rightToLeft) {
        Bitmap bar = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bar);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float radius = HEIGHT / 2f;
        paint.setColor(track);
        canvas.drawRoundRect(0, 0, WIDTH, HEIGHT, radius, radius, paint);
        paint.setColor(color);
        float width = (float) WIDTH * progress / PrayerStatusWindow.MAX_PROGRESS;
        float start = rightToLeft ? WIDTH - width : 0;
        canvas.drawRoundRect(start, 0, start + width, HEIGHT, radius, radius, paint);
        return bar;
    }
}
