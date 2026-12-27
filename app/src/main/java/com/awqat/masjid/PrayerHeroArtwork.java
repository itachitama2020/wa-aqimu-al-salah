package com.awqat.masjid;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/** Paints the mosque photograph within the prayer card without imposing its intrinsic dimensions. */
final class PrayerHeroArtwork extends Drawable {
    private final float radius;
    private final boolean rtl;
    private final int background;
    private final int fade;
    private final Paint photograph = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint overlay = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF();
    private final Bitmap bitmap;

    PrayerHeroArtwork(Context context, float radius, boolean rtl) {
        this.radius = radius;
        this.rtl = rtl;
        boolean calm = context instanceof LocalizedActivity activity && activity.calm();
        background = context.getColor(calm ? R.color.panel_calm : R.color.panel_background);
        fade = context.getColor(calm ? R.color.panel_overlay_calm : R.color.panel_overlay);
        BitmapDrawable resource = (BitmapDrawable) context.getDrawable(R.drawable.mosque_night);
        bitmap = resource.getBitmap();
        ColorMatrix neutral = new ColorMatrix();
        neutral.setSaturation(0);
        photograph.setColorFilter(new ColorMatrixColorFilter(neutral));
    }

    @Override protected void onBoundsChange(Rect bounds) {
        frame.set(bounds);
        if (bounds.isEmpty()) return;
        float scale = Math.max(frame.width() / bitmap.getWidth(), frame.height() / bitmap.getHeight());
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        if (!rtl) matrix.setScale(-scale, scale);
        else matrix.setScale(scale, scale);
        matrix.postTranslate(rtl ? frame.left : frame.right, frame.bottom - bitmap.getHeight() * scale);
        shader.setLocalMatrix(matrix);
        photograph.setShader(shader);
        overlay.setShader(new LinearGradient(rtl ? frame.left : frame.right, 0, rtl ? frame.right : frame.left, 0,
                new int[]{0x2031363d, fade, background}, new float[]{0, .57f, 1}, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        canvas.drawRoundRect(frame, radius, radius, photograph);
        canvas.drawRoundRect(frame, radius, radius, overlay);
    }

    @Override public void getOutline(Outline outline) {
        outline.setRoundRect(getBounds(), radius);
    }

    @Override public void setAlpha(int alpha) {
        photograph.setAlpha(alpha);
        overlay.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        overlay.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
