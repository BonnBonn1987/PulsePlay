package com.freebuff.pulseplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Round media button with a crisp, hand-drawn icon. No image assets needed. */
public final class IconButtonView extends View {

    public static final int PLAY = 0;
    public static final int PAUSE = 1;
    public static final int STOP = 2;
    public static final int PREV = 3;
    public static final int NEXT = 4;

    private final boolean primary;
    private final int sizePx;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    private int icon;
    private int color1 = 0xFFFF5FA2;
    private int color2 = 0xFF8B5CFF;

    public IconButtonView(Context context, int icon, int sizePx, boolean primary) {
        super(context);
        this.icon = icon;
        this.sizePx = sizePx;
        this.primary = primary;
        setClickable(true);
        setFocusable(true);
        setHapticFeedbackEnabled(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateDescription();
    }

    public void setIcon(int newIcon) {
        if (icon != newIcon) {
            icon = newIcon;
            updateDescription();
            invalidate();
        }
    }

    public int getIcon() {
        return icon;
    }

    public void setAccentColors(int c1, int c2) {
        color1 = c1;
        color2 = c2;
        invalidate();
    }

    private void updateDescription() {
        switch (icon) {
            case PAUSE: setContentDescription("Pause"); break;
            case STOP: setContentDescription("Stop"); break;
            case PREV: setContentDescription("Previous track"); break;
            case NEXT: setContentDescription("Next track"); break;
            default: setContentDescription("Play"); break;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(sizePx, widthMeasureSpec), resolveSize(sizePx, heightMeasureSpec));
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float radius = Math.min(w, h) * 0.5f;
        float press = isPressed() ? 0.93f : 1f;

        canvas.save();
        canvas.scale(press, press, cx, cy);

        paint.setShader(null);
        paint.setAlpha(255);
        if (primary) {
            float glowRadius = radius * 0.98f;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(
                    cx, cy, glowRadius,
                    new int[]{
                            withAlpha(color1, 0),
                            withAlpha(color1, 105),
                            withAlpha(color2, 45),
                            withAlpha(color2, 0)
                    },
                    new float[]{0f, 0.66f, 0.86f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, glowRadius, paint);

            float circleR = radius * 0.80f;
            paint.setShader(new LinearGradient(
                    cx - circleR, cy - circleR, cx + circleR, cy + circleR,
                    color1, color2, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, circleR, paint);

            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.2f));
            paint.setColor(0x40FFFFFF);
            canvas.drawCircle(cx, cy, circleR - dp(0.6f), paint);
        } else {
            float circleR = radius * 0.90f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(isPressed() ? 0x30FFFFFF : 0x14FFFFFF);
            canvas.drawCircle(cx, cy, circleR, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1f));
            paint.setColor(isPressed() ? 0x55FFFFFF : 0x26FFFFFF);
            canvas.drawCircle(cx, cy, circleR - dp(0.5f), paint);
        }

        drawIcon(canvas, cx, cy, radius);
        canvas.restore();
    }

    private void drawIcon(Canvas canvas, float cx, float cy, float radius) {
        float half = radius * (primary ? 0.36f : 0.37f);
        paint.setShader(null);
        paint.setColor(0xFFFFFFFF);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);

        switch (icon) {
            case PAUSE: {
                float barW = half * 0.48f;
                float barH = half * 1.85f;
                float gap = half * 0.42f;
                paint.setStyle(Paint.Style.FILL);
                rect.set(cx - gap * 0.5f - barW, cy - barH * 0.5f, cx - gap * 0.5f, cy + barH * 0.5f);
                canvas.drawRoundRect(rect, barW * 0.34f, barW * 0.34f, paint);
                rect.set(cx + gap * 0.5f, cy - barH * 0.5f, cx + gap * 0.5f + barW, cy + barH * 0.5f);
                canvas.drawRoundRect(rect, barW * 0.34f, barW * 0.34f, paint);
                break;
            }
            case STOP: {
                float side = half * 1.62f;
                paint.setStyle(Paint.Style.FILL);
                rect.set(cx - side * 0.5f, cy - side * 0.5f, cx + side * 0.5f, cy + side * 0.5f);
                canvas.drawRoundRect(rect, side * 0.24f, side * 0.24f, paint);
                break;
            }
            case PREV: {
                float barW = half * 0.34f;
                float full = half * 1.92f;
                float left = cx - full * 0.5f;
                float right = cx + full * 0.5f;
                float tipX = left + barW + half * 0.22f;
                paint.setStyle(Paint.Style.FILL);
                rect.set(left, cy - half * 0.95f, left + barW, cy + half * 0.95f);
                canvas.drawRoundRect(rect, barW * 0.4f, barW * 0.4f, paint);
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(dp(1.4f));
                path.reset();
                path.moveTo(tipX, cy);
                path.lineTo(right, cy - half * 0.95f);
                path.lineTo(right, cy + half * 0.95f);
                path.close();
                canvas.drawPath(path, paint);
                break;
            }
            case NEXT: {
                float barW = half * 0.34f;
                float full = half * 1.92f;
                float left = cx - full * 0.5f;
                float right = cx + full * 0.5f;
                float tipX = right - barW - half * 0.22f;
                paint.setStyle(Paint.Style.FILL);
                rect.set(right - barW, cy - half * 0.95f, right, cy + half * 0.95f);
                canvas.drawRoundRect(rect, barW * 0.4f, barW * 0.4f, paint);
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(dp(1.4f));
                path.reset();
                path.moveTo(tipX, cy);
                path.lineTo(left, cy - half * 0.95f);
                path.lineTo(left, cy + half * 0.95f);
                path.close();
                canvas.drawPath(path, paint);
                break;
            }
            case PLAY:
            default: {
                float ox = half * 0.14f;
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(dp(1.6f));
                path.reset();
                path.moveTo(cx - half * 0.62f + ox, cy - half * 0.98f);
                path.lineTo(cx - half * 0.62f + ox, cy + half * 0.98f);
                path.lineTo(cx + half * 1.04f + ox, cy);
                path.close();
                canvas.drawPath(path, paint);
                break;
            }
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }
}
