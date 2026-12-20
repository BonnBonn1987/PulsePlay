package com.freebuff.pulseplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * The hero visualizer: a glowing core, a ring of equalizer bars, pulse ripples
 * and a circular song-progress ring. It reacts to each vibration note.
 */
public final class VibeOrbView extends View {

    public enum State { READY, PLAYING, PAUSED, FINISHED }

    private static final class Ripple {
        final long startNanos;
        final float strength;

        Ripple(long startNanos, float strength) {
            this.startNanos = startNanos;
            this.strength = strength;
        }
    }

    private static final int BAR_COUNT = 44;
    private static final float RIPPLE_SECONDS = 0.95f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics fontMetrics = new Paint.FontMetrics();
    private final RectF ringRect = new RectF();
    private final Matrix shaderMatrix = new Matrix();
    private final ArrayDeque<Ripple> ripples = new ArrayDeque<>();

    /** RGB channels of the current and target accent colors. */
    private final float[] current = new float[6];
    private final float[] target = new float[6];
    private final float density;

    private float energy = 0.08f;
    private float targetEnergy = 0.08f;
    private float time = 0f;
    private float progressShown = 0f;
    private float progressTarget = 0f;
    private boolean animating = false;
    private long lastNanos = 0L;

    private State state = State.READY;
    private String mainText = "PULSE";
    private String subText = "TAP TO PLAY";

    public VibeOrbView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
        setHapticFeedbackEnabled(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("Pulse visualizer. Tap to play or pause.");

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        subPaint.setLetterSpacing(0.16f);
        subPaint.setTextSize(sp(8.6f));

        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
        ripplePaint.setStyle(Paint.Style.STROKE);

        color1ToTarget(0xFFFFC857, 0xFFFF6B6B);
        snapColors();
    }

    public void setAccentColors(int c1, int c2, boolean snap) {
        color1ToTarget(c1, c2);
        if (snap || !animating) {
            snapColors();
        }
        invalidate();
    }

    public void setAnimating(boolean on) {
        if (animating == on) {
            if (on) {
                lastNanos = 0L;
                invalidate();
            }
            return;
        }
        animating = on;
        lastNanos = 0L;
        invalidate();
    }

    public void setProgress(float progress) {
        progressTarget = clamp01(progress);
        if (!animating) {
            progressShown = progressTarget;
        }
        invalidate();
    }

    public void setState(State newState) {
        state = newState;
        switch (newState) {
            case PLAYING:
                subText = "NOW PLAYING";
                targetEnergy = 0.08f;
                break;
            case PAUSED:
                mainText = "PAUSED";
                subText = "TAP TO RESUME";
                targetEnergy = 0.02f;
                break;
            case FINISHED:
                mainText = "NICE!";
                subText = "TAP TO REPLAY";
                targetEnergy = 0.08f;
                break;
            case READY:
            default:
                mainText = "PULSE";
                subText = "TAP TO PLAY";
                targetEnergy = 0.08f;
                break;
        }
        invalidate();
    }

    /** Sets the large text inside the orb, for example "BEAT" while audio plays. */
    public void setMainText(String text) {
        mainText = text;
        invalidate();
    }

    /** A note just started vibrating. */
    public void pulse(int amplitude, String noteName) {
        float level = clamp01(amplitude / 255f);
        energy = Math.max(energy, 0.30f + 0.70f * level);
        targetEnergy = 0.08f;
        mainText = noteName;
        subText = "NOW PLAYING";
        ripples.addLast(new Ripple(System.nanoTime(), 0.45f + 0.55f * level));
        while (ripples.size() > 5) {
            ripples.removeFirst();
        }
        invalidate();
    }

    /** A rest started: let the energy fade without starting a pulse. */
    public void rest() {
        targetEnergy = 0.08f;
        invalidate();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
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
            dt = Math.min(0.05f, (now - lastNanos) / 1e9f);
        }
        lastNanos = animating ? now : 0L;

        if (animating) {
            time += dt;
            float colorK = Math.min(1f, dt * 5f);
            for (int i = 0; i < 6; i++) {
                current[i] += (target[i] - current[i]) * colorK;
            }
            energy += (targetEnergy - energy) * Math.min(1f, dt * 7f);
            progressShown += (progressTarget - progressShown) * Math.min(1f, dt * 10f);
        }

        int c1 = Color.rgb(clampByte(current[0]), clampByte(current[1]), clampByte(current[2]));
        int c2 = Color.rgb(clampByte(current[3]), clampByte(current[4]), clampByte(current[5]));

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float outerR = Math.min(w, h) * 0.5f - dp(10f);
        float coreR = outerR * 0.46f;
        float e = clamp01(energy);

        // 1. Soft colored halo around everything.
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(
                cx, cy, outerR * 1.08f,
                new int[]{
                        withAlpha(c1, (int) (50 + 75 * e)),
                        withAlpha(c2, (int) (20 + 28 * e)),
                        0x00000000
                },
                new float[]{0.10f, 0.62f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, outerR * 1.08f, paint);

        // 2. Expanding ripple rings from recent notes.
        if (!ripples.isEmpty()) {
            Iterator<Ripple> iterator = ripples.iterator();
            while (iterator.hasNext()) {
                Ripple ripple = iterator.next();
                float age = Math.max(0f, (now - ripple.startNanos) / 1e9f);
                if (age > RIPPLE_SECONDS) {
                    iterator.remove();
                    continue;
                }
                float p = age / RIPPLE_SECONDS;
                float radius = coreR + p * (outerR * 0.88f - coreR);
                int alpha = (int) (Math.pow(1f - p, 1.6f) * 135f * ripple.strength);
                ripplePaint.setColor(withAlpha(blend(c1, c2, p), alpha));
                ripplePaint.setStrokeWidth(dp(1.4f + 1.4f * (1f - p)));
                canvas.drawCircle(cx, cy, radius, ripplePaint);
            }
        }

        // 3. Ring of equalizer bars that slowly rotates.
        float barStart = outerR * 0.65f;
        float rotation = time * 0.14f;
        barPaint.setStrokeWidth(dp(2.4f));
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < BAR_COUNT; i++) {
            float angle = rotation + (float) (i * (2.0 * Math.PI / BAR_COUNT));
            float n1 = (float) Math.sin(time * 2.3f + i * 1.93f);
            float n2 = (float) Math.sin(time * 1.27f + i * 0.77f + 1.3f);
            float noise = 0.5f + 0.5f * n1 * n2;
            float idle = 0.10f + 0.12f * noise;
            float active = e * (0.35f + 0.65f * noise);
            float len = dp(1.8f) + outerR * (idle * 0.12f + active * 0.235f);
            float cs = (float) Math.cos(angle);
            float sn = (float) Math.sin(angle);
            float x0 = cx + cs * barStart;
            float y0 = cy + sn * barStart;
            float x1 = cx + cs * (barStart + len);
            float y1 = cy + sn * (barStart + len);
            barPaint.setColor(blend(c1, c2, 0.5f + 0.5f * (float) Math.sin(angle + 0.6f)));
            barPaint.setAlpha((int) (150 + 100 * e));
            canvas.drawLine(x0, y0, x1, y1, barPaint);
        }

        // 4. Circular progress ring around the orb.
        float ringR = outerR - dp(2.5f);
        ringPaint.setStrokeWidth(dp(5f));
        ringPaint.setShader(null);
        ringPaint.setColor(0x26FFFFFF);
        canvas.drawCircle(cx, cy, ringR, ringPaint);
        if (progressShown > 0.001f) {
            SweepGradient sweep = new SweepGradient(cx, cy, new int[]{c1, c2, c1}, new float[]{0f, 0.5f, 1f});
            shaderMatrix.setRotate(-90f, cx, cy);
            sweep.setLocalMatrix(shaderMatrix);
            ringPaint.setShader(sweep);
            ringRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
            canvas.drawArc(ringRect, -90f, Math.max(0.8f, 360f * progressShown), false, ringPaint);
        }

        // 5. Glowing core that swells with each note.
        float pulseScale = 1f + e * 0.085f;
        if (state == State.PLAYING) {
            pulseScale += 0.012f * (float) Math.sin(time * 1.7f) * (1f - e);
        }
        canvas.save();
        canvas.scale(pulseScale, pulseScale, cx, cy);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(
                cx - coreR * 0.16f, cy - coreR * 0.21f, coreR * 1.65f,
                new int[]{lighten(c1, 0.55f), blend(c1, c2, 0.36f), darken(c2, 0.18f)},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, coreR, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        paint.setColor(0x3DFFFFFF);
        canvas.drawCircle(cx, cy, coreR - dp(0.8f), paint);
        canvas.restore();

        // 6. Note name and a small caption inside the core.
        int textAlpha = state == State.PAUSED ? 215 : 255;
        textPaint.setColor(withAlpha(0xFFFFFFFF, textAlpha));
        float textSize = sp(38f);
        float minTextSize = sp(15f);
        float maxTextWidth = coreR * 1.52f;
        textPaint.setTextSize(textSize);
        while (textPaint.measureText(mainText) > maxTextWidth && textSize > minTextSize) {
            textSize -= sp(1.2f);
            textPaint.setTextSize(textSize);
        }
        textPaint.getFontMetrics(fontMetrics);
        float baseline = cy - (fontMetrics.ascent + fontMetrics.descent) * 0.5f - dp(3.5f);
        canvas.drawText(mainText, cx, baseline, textPaint);

        subPaint.setColor(withAlpha(0xFFFFFFFF, 220));
        canvas.drawText(subText, cx, cy + coreR * 0.52f, subPaint);

        if (animating) {
            postInvalidateOnAnimation();
        }
    }

    private void color1ToTarget(int c1, int c2) {
        target[0] = Color.red(c1);
        target[1] = Color.green(c1);
        target[2] = Color.blue(c1);
        target[3] = Color.red(c2);
        target[4] = Color.green(c2);
        target[5] = Color.blue(c2);
    }

    private void snapColors() {
        System.arraycopy(target, 0, current, 0, 6);
    }

    private float dp(float value) {
        return value * density;
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static int clampByte(float value) {
        return Math.max(0, Math.min(255, Math.round(value)));
    }

    private static int blend(int c1, int c2, float t) {
        float k = clamp01(t);
        return Color.rgb(
                Math.round(Color.red(c1) + (Color.red(c2) - Color.red(c1)) * k),
                Math.round(Color.green(c1) + (Color.green(c2) - Color.green(c1)) * k),
                Math.round(Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * k));
    }

    private static int lighten(int color, float amount) {
        return blend(color, 0xFFFFFFFF, amount);
    }

    private static int darken(int color, float amount) {
        return blend(color, 0xFF120821, amount);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }
}
