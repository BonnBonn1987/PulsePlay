package com.freebuff.pulseplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

import java.util.Random;

/** Soft moving gradient glows and small stars behind the whole screen. */
public final class AuroraBackgroundView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final float[] starX = new float[34];
    private final float[] starY = new float[34];
    private final float[] starR = new float[34];
    private final float[] starPhase = new float[34];

    /** RGB channels of the current and target accent colors. */
    private final float[] current = new float[6];
    private final float[] target = new float[6];

    private final float density;
    private boolean animating = false;
    private long lastNanos = 0L;
    private float time = 0f;

    public AuroraBackgroundView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        Random random = new Random(11);
        for (int i = 0; i < starX.length; i++) {
            starX[i] = random.nextFloat();
            starY[i] = random.nextFloat();
            starR[i] = 0.5f + random.nextFloat() * 1.2f;
            starPhase[i] = random.nextFloat() * 6.283f;
        }
        setAccentColors(0xFFFFC857, 0xFFFF6B6B, true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setAccentColors(int color1, int color2, boolean snap) {
        target[0] = Color.red(color1);
        target[1] = Color.green(color1);
        target[2] = Color.blue(color1);
        target[3] = Color.red(color2);
        target[4] = Color.green(color2);
        target[5] = Color.blue(color2);
        if (snap || !animating) {
            System.arraycopy(target, 0, current, 0, 6);
        }
        invalidate();
    }

    public void setAnimating(boolean on) {
        if (animating == on) {
            return;
        }
        animating = on;
        lastNanos = 0L;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }

        long now = System.nanoTime();
        float dt = 0f;
        if (lastNanos != 0L) {
            dt = Math.min(0.1f, (now - lastNanos) / 1e9f);
        }
        lastNanos = animating ? now : 0L;

        if (animating) {
            time += dt;
            float k = Math.min(1f, dt * 3.2f);
            for (int i = 0; i < 6; i++) {
                current[i] += (target[i] - current[i]) * k;
            }
        }

        int color1 = Color.rgb(clamp(current[0]), clamp(current[1]), clamp(current[2]));
        int color2 = Color.rgb(clamp(current[3]), clamp(current[4]), clamp(current[5]));

        basePaint.setShader(new LinearGradient(
                0f, 0f, 0f, h,
                new int[]{0xFF070B1C, 0xFF0D0B26, 0xFF160B2C, 0xFF090716},
                new float[]{0f, 0.33f, 0.68f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, w, h, basePaint);

        // Twinkling stars drift slowly upward.
        starPaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < starX.length; i++) {
            float twinkle = 0.5f + 0.5f * (float) Math.sin(time * 0.9f + starPhase[i]);
            float sy = (starY[i] - time * 0.0035f) % 1f;
            if (sy < 0f) {
                sy += 1f;
            }
            starPaint.setColor(Color.argb((int) (16 + 62 * twinkle), 255, 255, 255));
            canvas.drawCircle(starX[i] * w, sy * h, starR[i] * density, starPaint);
        }

        float x1 = w * (0.10f + 0.06f * (float) Math.sin(time * 0.12f));
        float y1 = h * (0.18f + 0.03f * (float) Math.sin(time * 0.09f + 1f));
        drawBlob(canvas, x1, y1, w * 0.95f, color1, 88);

        float x2 = w * (0.95f + 0.07f * (float) Math.sin(time * 0.10f + 2.1f));
        float y2 = h * (0.55f + 0.06f * (float) Math.sin(time * 0.08f + 0.6f));
        drawBlob(canvas, x2, y2, w * 1.05f, color2, 90);

        float x3 = w * (0.30f + 0.08f * (float) Math.sin(time * 0.07f + 4f));
        float y3 = h * 1.04f;
        drawBlob(canvas, x3, y3, w * 0.95f, 0xFF5B4BFF, 50);

        if (animating) {
            postInvalidateOnAnimation();
        }
    }

    private void drawBlob(Canvas canvas, float x, float y, float radius, int color, int alpha) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(
                x, y, radius,
                new int[]{
                        Color.argb(alpha, r, g, b),
                        Color.argb((int) (alpha * 0.45f), r, g, b),
                        Color.argb(0, r, g, b)
                },
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, radius, paint);
    }

    private static int clamp(float value) {
        return Math.max(0, Math.min(255, Math.round(value)));
    }
}
