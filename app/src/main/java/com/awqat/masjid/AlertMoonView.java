package com.awqat.masjid;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** The same textured near side is lit from the right while waxing and left while waning. */
final class AlertMoonView extends View {
    private final Bitmap disk;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds = new RectF();
    private final Paint halo = new Paint();

    AlertMoonView(Context context, int day) {
        this(context, Math.min(30, Math.max(1, day)) * 360.0 / 29.53059);
    }

    AlertMoonView(Context context, double degrees) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Bitmap map = BitmapFactory.decodeResource(getResources(), R.drawable.lunar_surface);
        int size = map.getWidth();
        int[] pixels = new int[size * size];
        map.getPixels(pixels, 0, size, 0, 0, size, size);
        double phase = Math.toRadians(degrees);
        double horizontal = Math.sin(phase), depth = -Math.cos(phase);
        for (int i = 0; i < pixels.length; i++) {
            double x = (2.0 * (i % size) + 1) / size - 1;
            double y = (2.0 * (i / size) + 1) / size - 1;
            double z2 = 1 - x*x - y*y;
            if (z2 <= 0) {
                pixels[i] = 0;
                continue;
            }
            double z = Math.sqrt(z2);
            double sun = x * horizontal + z * depth;
            double light = sun <= 0 ? 0 : Math.sqrt(2 * sun / (sun + z + .035));
            int albedo = (pixels[i] >> 8) & 255;
            int v = (int) (albedo * (.065 + .99 * light));
            pixels[i] = 0xff000000 | Math.min(255, v + 3) << 16
                    | Math.min(255, v + 8) << 8 | Math.min(255, v + 17);
        }
        disk = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
        halo.setAlpha((int)(75 + 84 * (1 + depth)));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float radius = Math.min(w, h) * .45f;
        if (radius <= 0) return;
        bounds.set(w/2f-radius,h/2f-radius,w/2f+radius,h/2f+radius);
        halo.setShader(new RadialGradient(w/2f, h/2f, radius * 1.11f,
                new int[]{0x5078afff,0x427daaff,0x007daaff}, new float[]{0,.89f,1}, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawPaint(halo);
        canvas.drawBitmap(disk, null, bounds, paint);
    }
}
