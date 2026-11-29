package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Twinkling stars and, now and then, a comet (Orbit and Big type, home_motion). The cheapest motion that reads on a
 * TV: about 12 redraws a second of a few dozen dots, 30 while a comet crosses (2 s in every 14), and only while Home is
 * on screen. With motion off, or with the TV's animations off, the stars are drawn once and stay still.
 */
final class StarLayer extends View {
    private static final long TWINKLE_FRAME_MS = 83, COMET_FRAME_MS = 33;
    /** A comet every 9 s (his ask, 29 Nov: a bit more often), each from its own place and angle. */
    private static final long COMET_EVERY_MS = 9_000, COMET_MS = 2_000;

    private final float[] x, y, r, period, phase;
    private final float top, bottom, left;
    private final boolean motion;
    private final Paint star = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint comet = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private long cometStart = -1;
    private boolean running;

    /**
     * @param count  how many stars
     * @param left   where the starry part starts across the screen, 0..1
     * @param top    where it starts down the screen, 0..1
     * @param bottom where it ends, 0..1
     * @param motion home_motion: twinkle and comets; false draws still stars
     */
    StarLayer(Context context, int count, float left, float top, float bottom, boolean motion, long seed) {
        super(context);
        this.top = top; this.bottom = bottom; this.left = left;
        this.motion = motion && android.animation.ValueAnimator.areAnimatorsEnabled();
        dp = context.getResources().getDisplayMetrics().density;
        x = new float[count]; y = new float[count]; r = new float[count]; period = new float[count]; phase = new float[count];
        Random random = new Random(seed);
        for (int i = 0; i < count; i++) {
            x[i] = random.nextFloat();
            y[i] = random.nextFloat();
            float big = random.nextFloat();
            r[i] = big < 0.15f ? 1.5f : big < 0.5f ? 1f : 0.7f;
            period[i] = 2500 + random.nextFloat() * 4000;
            phase[i] = random.nextFloat() * 6000;
        }
        star.setColor(0xFFFFFFFF);
        halo.setColor(0xFFC8DCFF);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setWillNotDraw(false);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float w = getWidth(), h = getHeight();
        float x0 = left * w, span = (1 - left) * w, y0 = top * h, ySpan = (bottom - top) * h;
        for (int i = 0; i < x.length; i++) {
            // Brightness between 15% and 100% along a slow sine, as the mock-up's twinkle.
            float a = motion ? 0.575f + 0.425f * (float) Math.sin(2 * Math.PI * ((now + phase[i]) % period[i]) / period[i]) : 0.7f;
            float cx = x0 + x[i] * span, cy = y0 + y[i] * ySpan, radius = r[i] * dp;
            halo.setAlpha(Math.round(60 * a));
            canvas.drawCircle(cx, cy, radius * 2.6f, halo);
            star.setAlpha(Math.round(255 * a));
            canvas.drawCircle(cx, cy, radius, star);
        }
        if (motion) drawComet(canvas, now, w, h);
        if (running && motion) postInvalidateDelayed(cometStart >= 0 ? COMET_FRAME_MS : TWINKLE_FRAME_MS);
    }

    /**
     * A bright streak across the sky, 2 s in every 9. Each one starts somewhere else along the top or a side, at its own
     * angle and length, most from the right, some from the left (the comet's number seeds it, so it is the same on
     * every frame of its flight).
     */
    private void drawComet(Canvas canvas, long now, float w, float h) {
        long t = now % COMET_EVERY_MS;
        if (t >= COMET_MS) { cometStart = -1; return; }
        cometStart = now - t;
        Random r = new Random(now / COMET_EVERY_MS * 7919L);
        boolean fromRight = r.nextFloat() < 0.7f;
        float startX = (0.35f + r.nextFloat() * 0.7f) * w, startY = (-0.08f + r.nextFloat() * 0.3f) * h;
        double angle = Math.toRadians(14 + r.nextFloat() * 22);   // below the horizon, 14° to 36°
        float travel = (0.75f + r.nextFloat() * 0.5f) * w;
        float length = (150 + r.nextFloat() * 120) * w / 1280f;
        float dir = fromRight ? -1 : 1;
        if (!fromRight) startX = w - startX;
        float f = t / (float) COMET_MS;
        float sx = startX + dir * (float) Math.cos(angle) * travel * f, sy = startY + (float) Math.sin(angle) * travel * f;
        float ex = sx - dir * (float) Math.cos(angle) * length, ey = sy - (float) Math.sin(angle) * length;
        float fade = f < 0.1f ? f / 0.1f : f > 0.85f ? (1 - f) / 0.15f : 1f;
        comet.setShader(new LinearGradient(sx, sy, ex, ey, 0xFFFFFFFF, 0x0096BEFF, Shader.TileMode.CLAMP));
        comet.setStrokeWidth(2.4f * dp);
        comet.setStrokeCap(Paint.Cap.ROUND);
        comet.setAlpha(Math.round(255 * fade));
        canvas.drawLine(sx, sy, ex, ey, comet);
    }

    /** Home is on screen: start ticking (motion on). */
    void start() {
        if (running) return;
        running = true;
        invalidate();
    }

    /** Home left the screen: stop at once; nothing runs in the background. */
    void stop() {
        running = false;
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) running = false;
    }
}
