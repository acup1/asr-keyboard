package io.github.asrkeyboard;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

final class KeyboardSurface extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();
    private final Bitmap image;
    private final BitmapShader shader;
    private final int background;
    private final int overlay;
    private final float radius;
    private int opacity;

    KeyboardSurface(int background, Bitmap image, float radius, int alpha, boolean floating) {
        this.background = background;
        // The docked keyboard draws text directly over photos, including the toolbar.
        int backing = KeyboardTheme.contrast(background) == Color.WHITE ? Color.BLACK : Color.WHITE;
        overlay = floating ? Color.argb(96, Color.red(background), Color.green(background), Color.blue(background))
                : (KeyboardTheme.blend(background, backing, 50) & 0x00ffffff) | 0xa8000000;
        this.image = image;
        this.radius = radius;
        opacity = alpha;
        shader = image == null ? null : new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    @Override protected void onBoundsChange(Rect bounds) {
        rect.set(bounds);
        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        if (image != null) {
            float scale = Math.max(rect.width() / image.getWidth(), rect.height() / image.getHeight());
            Matrix matrix = new Matrix();
            matrix.setScale(scale, scale);
            matrix.postTranslate(rect.centerX() - image.getWidth() * scale / 2f,
                    rect.centerY() - image.getHeight() * scale / 2f);
            shader.setLocalMatrix(matrix);
        }
    }

    @Override public void draw(Canvas canvas) {
        paint.setShader(null);
        paint.setColor(background);
        if (image == null) {
            paint.setAlpha(opacity);
            canvas.drawRoundRect(rect, radius, radius, paint);
            return;
        }

        int save = canvas.saveLayerAlpha(rect, opacity);
        canvas.clipPath(clip);
        canvas.drawRect(rect, paint);
        paint.setShader(shader);
        canvas.drawRect(rect, paint);
        paint.setShader(null);
        paint.setColor(overlay);
        canvas.drawRect(rect, paint);
        canvas.restoreToCount(save);
    }

    @Override public void getOutline(Outline outline) {
        outline.setRoundRect(getBounds(), radius);
    }

    @Override public void setAlpha(int alpha) {
        opacity = alpha;
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
