package com.hv.desktop;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

final class DrawerIcon {
    private static final int SIZE = 96;
    private static final int MIN_ALPHA = 24;

    private DrawerIcon() { }

    static Bitmap normalize(Drawable icon, int[] row) {
        if (icon == null || icon.getConstantState() == null) return null;
        Drawable copy = icon.getConstantState().newDrawable().mutate();
        int width = Math.max(1, copy.getIntrinsicWidth());
        int height = Math.max(1, copy.getIntrinsicHeight());
        float scale = (float) SIZE / Math.max(width, height);
        width = Math.max(1, Math.round(width * scale));
        height = Math.max(1, Math.round(height * scale));

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            copy.setBounds(0, 0, width, height);
            copy.draw(new Canvas(bitmap));
        } catch (RuntimeException ex) {
            bitmap.recycle();
            return null;
        }

        int left = width, top = height, right = -1, bottom = -1;
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) {
                if ((row[x] >>> 24) < MIN_ALPHA) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = y;
            }
        }
        if (right < left) {
            bitmap.recycle();
            return null;
        }

        // Leave a pixel around the artwork for antialiased edges.
        left = Math.max(0, left - 1);
        top = Math.max(0, top - 1);
        right = Math.min(width - 1, right + 1);
        bottom = Math.min(height - 1, bottom + 1);
        Bitmap cropped = Bitmap.createBitmap(bitmap, left, top, right - left + 1, bottom - top + 1);
        if (cropped != bitmap) bitmap.recycle();
        return cropped;
    }

    static int[] newPixelRow() {
        return new int[SIZE];
    }
}