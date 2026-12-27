package com.awqat.masjid;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;

/** A thin, tinted reflection on the edge. No blur or offscreen render pass. */
final class GlassSurface extends GradientDrawable {
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF();
    private final float radius;
    private final int light;

    GlassSurface(int radius, float density, boolean calm, boolean dark) {
        this.radius = radius;
        light = calm ? 0x996EDBC0 : dark ? 0x6685BAD1 : 0x80D2AE70;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, density * .8f));
    }

    @Override protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        frame.set(bounds);
        float half = rim.getStrokeWidth() / 2;
        frame.inset(half, half);
        if (!frame.isEmpty()) {
            rim.setShader(new LinearGradient(frame.left, frame.top, frame.right, frame.bottom,
                    new int[]{light, 0, 0, light}, new float[]{0, .37f, .76f, 1}, Shader.TileMode.CLAMP));
        }
    }

    @Override public void draw(Canvas canvas) {
        super.draw(canvas);
        if (frame.isEmpty()) return;
        rim.setAlpha(getAlpha());
        float r = radius - rim.getStrokeWidth() / 2;
        canvas.drawRoundRect(frame, r, r, rim);
    }
}
