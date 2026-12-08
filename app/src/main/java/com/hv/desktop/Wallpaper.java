package com.hv.desktop;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

final class Wallpaper extends Drawable {
    private static final int TOP_COLOR = 0xff102824;
    private static final int BOTTOM_COLOR = 0xff1a4d3f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint contour = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private Bitmap customImage;

    Wallpaper() {
        contour.setStyle(Paint.Style.STROKE);
        contour.setStrokeWidth(1f);
    }

    void setCustomImage(Bitmap bitmap) {
        if (customImage != null) customImage.recycle();
        customImage = bitmap;
        invalidateSelf();
    }

    void clearCustomImage() {
        if (customImage != null) {
            customImage.recycle();
            customImage = null;
            invalidateSelf();
        }
    }

    boolean hasCustomImage() {
        return customImage != null;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;

        if (customImage != null && !customImage.isRecycled()) {
            canvas.drawBitmap(customImage, null, bounds, paint);
            return;
        }

        float w = bounds.width(), h = bounds.height();

        // 渐变背景
        canvas.drawColor(TOP_COLOR);
        paint.setShader(new LinearGradient(0, 0, 0, h,
                TOP_COLOR, BOTTOM_COLOR, Shader.TileMode.CLAMP));
        canvas.drawRect(bounds, paint);
        paint.setShader(null);

        // 轮廓装饰 - 增强可见度
        contour.setStrokeWidth(1.5f);  // 加粗线条
        for (int i = 0; i < 32; i++) {  // 增加层数到32
            float radius = w * (0.12f + i * 0.020f);
            
            // 增强透明度和对比度
            int alpha = (i % 6 == 0) ? 0x70 : 0x40;  // 提高透明度
            int baseColor = (i % 6 == 0) ? 0x5b9c88 : 0x4b8d78;
            contour.setColor(alpha << 24 | baseColor);
            
            path.reset();
            for (int j = 0; j <= 120; j++) {
                double angle = j * Math.PI / 60;
                double distortion = 1 + 0.13 * Math.sin(3 * angle + i * 0.023) + 0.08 * Math.cos(5 * angle - 0.4);
                float x = (float) (w * 0.99 + radius * distortion * Math.cos(angle));
                float y = (float) (h * 0.32 + radius * distortion * Math.sin(angle) * 0.85);
                
                if (j == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.close();
            canvas.drawPath(path, contour);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
