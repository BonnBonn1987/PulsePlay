package com.freebuff.pulseplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Slim gradient progress bar with a glowing position dot. */
public final class ProgressBarView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;

    private float progress = 0f;
    private int color1 = 0xFFFFC857;
    private int color2 = 0xFFFF6B6B;

    public ProgressBarView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setColors(int c1, int c2) {
        color1 = c1;
        color2 = c2;
        invalidate();
    }

    public void setProgress(float value) {
        float p = Math.max(0f, Math.min(1f, value));
        if (Math.abs(p - progress) > 0.0005f) {
            progress = p;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        float cy = h * 0.5f;
        float barH = 6f * density;
        float pad = 8f * density;
        float left = pad;
        float right = w - pad;
        float radius = barH * 0.5f;

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x26FFFFFF);
        rect.set(left, cy - barH * 0.5f, right, cy + barH * 0.5f);
        canvas.drawRoundRect(rect, radius, radius, paint);

        float px = left + (right - left) * progress;
        if (progress > 0.002f) {
            paint.setAlpha(255);
            paint.setShader(new LinearGradient(left, 0f, right, 0f, color1, color2, Shader.TileMode.CLAMP));
            rect.set(left, cy - barH * 0.5f, Math.max(left + barH, px), cy + barH * 0.5f);
            canvas.drawRoundRect(rect, radius, radius, paint);

            paint.setShader(null);
            paint.setColor(withAlpha(color2, 80));
            canvas.drawCircle(px, cy, 8f * density, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(px, cy, 4.2f * density, paint);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }
}
