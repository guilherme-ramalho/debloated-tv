package com.gathin.tvhome;

import android.content.Context;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;

import java.util.Arrays;
import java.util.Comparator;

/**
 * Orbit (his pick #1, 26 Nov): the apps are planets on a tilted orbit with their icons inside; Left and Right spin it
 * and the planet in front is the one OK opens. A big thin clock above, stars and a comet in the sky ({@link StarLayer}),
 * and the newest show you left halfway at the bottom left (Down reaches it).
 */
final class OrbitScene extends HomeScene implements SceneHost.Backdrop, SceneHost.Sky {
    private final Paint clock, datePaint, label, upNextKicker, upNextTitle, ring, planet, gloss, focusRing, glow, track, bar, hint;
    private final Matrix matrix = new Matrix();
    private final Paint weatherPaint, cardTitle;
    private final RectF oval = new RectF();
    private Integer[] order = new Integer[0];
    private static final int MAX_PLANETS = 9;

    OrbitScene(Context context, Host host) {
        super(context, host);
        Typeface thin = face(context, R.string.font_extralight, Typeface.NORMAL);
        Typeface medium = face(context, R.string.font_medium, Typeface.NORMAL);
        clock = text(Color.WHITE, 1, thin);
        clock.setTextAlign(Paint.Align.CENTER);
        clock.setLetterSpacing(-0.03f);
        datePaint = text(0xBFFFFFFF, 1, medium);
        datePaint.setTextAlign(Paint.Align.CENTER);
        datePaint.setLetterSpacing(0.32f);
        label = text(Color.WHITE, 1, Typeface.create(medium, Typeface.BOLD));
        label.setTextAlign(Paint.Align.CENTER);
        upNextKicker = text(0x99FFFFFF, 1, medium);
        upNextKicker.setLetterSpacing(0.24f);
        upNextTitle = text(Color.WHITE, 1, medium);
        weatherPaint = text(0xB3FFFFFF, 1, medium);
        cardTitle = text(Color.WHITE, 1, medium);
        hint = text(0x99FFFFFF, 1, medium);
        hint.setTextAlign(Paint.Align.RIGHT);
        hint.setLetterSpacing(0.08f);
        ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        planet = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
        focusRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        focusRing.setStyle(Paint.Style.STROKE);
        focusRing.setColor(0xD9FFFFFF);
        glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setStyle(Paint.Style.STROKE);
        track = new Paint(Paint.ANTI_ALIAS_FLAG);
        track.setColor(0x40FFFFFF);
        bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        bar.setColor(Color.WHITE);
    }

    @Override protected boolean loops() { return true; }

    @Override protected int showsKey() { return KeyEvent.KEYCODE_DPAD_DOWN; }

    /** Deep blue night, lighter where the orbit is: one gradient, drawn once. */
    @Override public Drawable backdrop() {
        return new Drawable() {
            private final Paint p = new Paint();
            @Override protected void onBoundsChange(android.graphics.Rect b) {
                float cx = b.width() / 2f, cy = b.height() * 0.62f, r = b.width() * 900f / 1280f;
                RadialGradient g = new RadialGradient(cx, cy, r, new int[]{0xFF1B2453, 0xFF0B1026, 0xFF04050B},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
                Matrix m = new Matrix();
                m.setScale(1f, 500f / 900f, cx, cy);   // an ellipse wider than tall, as the mock-up's
                g.setLocalMatrix(m);
                p.setShader(g);
            }
            @Override public void draw(Canvas canvas) { canvas.drawRect(getBounds(), p); }
            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
        };
    }

    /** 60 stars across the top 46% of the screen. */
    @Override public float[] sky() { return new float[]{60, 0f, 0f, 0.46f}; }

    @Override
    protected void onDraw(Canvas canvas) {
        float u = u();
        float w = getWidth();
        // The clock, centred above the orbit.
        clock.setTextSize(150 * u);
        canvas.drawText(time, w / 2, 70 * u + 128 * u, clock);
        datePaint.setTextSize(14 * u);
        String day = (weekday + " · " + date).toUpperCase(java.util.Locale.getDefault());
        // The weather on the date's line (below it the far side of the orbit passes).
        weatherPaint.setTextSize(14 * u);
        float dayW = datePaint.measureText(day), wW = weatherWidth(weatherPaint), gapW = wW > 0 ? 28 * u : 0;
        float lineY = 70 * u + 128 * u + 34 * u, left = w / 2 - (dayW + gapW + wW) / 2;
        canvas.drawText(day, left + dayW / 2, lineY, datePaint);
        if (wW > 0) drawWeather(canvas, left + dayW + gapW, lineY, weatherPaint);

        // The orbit.
        float cx = 640 * u, cy = 420 * u, rx = 470 * u, ry = 150 * u;
        oval.set(cx - rx, cy - ry, cx + rx, cy + ry);
        ring.setStrokeWidth(10 * u);
        ring.setColor(0x0F7896FF);
        canvas.drawOval(oval, ring);
        ring.setStrokeWidth(Math.max(1f, u));
        ring.setColor(0x29FFFFFF);
        canvas.drawOval(oval, ring);

        int n = apps.size();
        if (n == 0) return;
        // Nine planets at most on the orbit: with more apps the rest wait behind and come round as it spins.
        int slots = Math.min(n, MAX_PLANETS);
        float step = 360f / slots;
        float[] fade = new float[n];
        float[] t = new float[n];
        float[] px = new float[n], py = new float[n];
        for (int i = 0; i < n; i++) {
            // pos counts past the ends while the orbit spins: the planet nearest pos is in front (90°).
            float d = i - pos;
            d = d - n * Math.round(d / n);
            fade[i] = n <= MAX_PLANETS ? 1f : Math.max(0f, Math.min(1f, slots / 2f + 0.5f - Math.abs(d)));
            double ang = Math.toRadians(90 + d * step);
            t[i] = (float) (Math.sin(ang) + 1) / 2;
            px[i] = cx + rx * (float) Math.cos(ang);
            py[i] = cy + ry * (float) Math.sin(ang);
        }
        if (order.length != n) {
            order = new Integer[n];
            for (int i = 0; i < n; i++) order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> t[i]));   // the far side first, the front planet last
        for (int k = 0; k < n; k++) {
            int i = order[k];
            if (fade[i] <= 0f) continue;
            drawPlanet(canvas, apps.get(i), px[i], py[i], (64 + 110 * t[i]) * u / 2, t[i], fade[i],
                    i == focus && !showsFocused && t[i] > 0.97f);
        }

        // The front planet's name.
        label.setTextSize(26 * u);
        canvas.drawText(focus < n ? apps.get(focus).label : "", w / 2, 700 * u, label);

        drawUpNext(canvas, u);
        hint.setTextSize(13 * u);
        canvas.drawText("◀ ▶   OK", w - 48 * u, getHeight() - 34 * u, hint);
    }

    /** @param depth 1 in front, 0 at the back; @param fade 1, or less while it enters or leaves the nine-planet window */
    private void drawPlanet(Canvas canvas, App app, float x, float y, float r, float depth, float fade, boolean focused) {
        int a = Math.round(255 * fade);
        if (focused) {
            // A soft glow in the app's colour, then a bright rim.
            int rgb = app.color & 0xFFFFFF;
            if (Color.luminance(app.color) < 0.04f) rgb = 0xE50914;   // a black app glows red, like Netflix
            float spread = 30 * u();
            int rings = 10;
            glow.setStrokeWidth(spread / rings + 1);
            for (int i = 0; i < rings; i++) {
                float o = spread * (i + 0.5f) / rings;
                glow.setColor(Math.round(110 * (1f - (float) i / rings)) << 24 | rgb);
                canvas.drawCircle(x, y, r + o, glow);
            }
        }
        // Far planets are darker, not see-through: depth without the orbit showing through them.
        planet.setShader(null);
        planet.setColor(app.color);
        planet.setAlpha(a);
        canvas.drawCircle(x, y, r, planet);
        if (app.planet != null) {
            BitmapShader shader = new BitmapShader(app.planet, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float scale = 2 * r / app.planet.getWidth();
            matrix.setScale(scale, scale);
            matrix.postTranslate(x - r, y - r);
            shader.setLocalMatrix(matrix);
            planet.setShader(shader);
            planet.setAlpha(a);
            canvas.drawCircle(x, y, r, planet);
            planet.setShader(null);
        } else if (app.entry == null) {
            // All apps: a three-by-three grid of dots.
            gloss.setShader(null);
            gloss.setColor(Color.WHITE);
            gloss.setAlpha(a);
            float g = r * 0.28f;
            for (int row = -1; row <= 1; row++) for (int col = -1; col <= 1; col++) canvas.drawCircle(x + col * g, y + row * g, r * 0.08f, gloss);
        } else {
            label.setTextSize(r * 0.9f);
            label.setAlpha(a);
            canvas.drawText(app.label.isEmpty() ? "" : app.label.substring(0, 1), x, y + r * 0.32f, label);
            label.setAlpha(255);
        }
        if (depth < 1f) {
            planet.setColor(0xFF04050B);
            planet.setAlpha(Math.round(a * 0.62f * (1f - depth)));
            canvas.drawCircle(x, y, r, planet);
        }
        // Light from the top left and shade at the bottom right make it a sphere.
        gloss.setShader(new RadialGradient(x - r * 0.36f, y - r * 0.44f, r * 0.9f, Math.round(0.40f * a) << 24 | 0xFFFFFF,
                0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, r, gloss);
        gloss.setShader(new RadialGradient(x + r * 0.4f, y + r * 0.6f, r * 1.2f, Math.round(0.35f * a) << 24,
                0x00000000, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, r, gloss);
        if (focused) {
            focusRing.setStrokeWidth(4 * u());
            canvas.drawCircle(x, y, r + 2 * u(), focusRing);
        }
    }

    /**
     * Keep watching as up to three small poster cards at the bottom left, all visible (his feedback, 29 Nov: one show
     * at a time hid the others). Down moves the focus onto the first card, Left and Right between them, Up back.
     */
    private void drawUpNext(Canvas canvas, float u) {
        if (shows.isEmpty()) return;
        // Low and small enough to stay clear of the planets beside the front one.
        float x0 = 48 * u, cardW = 120 * u, cardH = 68 * u, gap = 12 * u;
        float top = getHeight() - 14 * u - cardH;
        KeepWatching.Entry named = shows.get(showsFocused ? showFocus : 0);
        upNextKicker.setTextSize(11 * u);
        upNextKicker.setColor(showsFocused ? Color.WHITE : 0x99FFFFFF);
        String kicker = getContext().getString(R.string.watch_title).toUpperCase(java.util.Locale.getDefault()) + (showsFocused ? "" : "  ▼");
        canvas.drawText(kicker, x0, top - 12 * u, upNextKicker);
        // The show in focus (or the newest) by name beside the label.
        cardTitle.setTextSize(13 * u);
        float kw = upNextKicker.measureText(kicker) + 14 * u;
        canvas.drawText(fit(named.title, cardTitle, 3 * cardW + 2 * gap - kw), x0 + kw, top - 12 * u, cardTitle);
        for (int i = 0; i < shows.size(); i++) {
            KeepWatching.Entry show = shows.get(i);
            float x = x0 + i * (cardW + gap);
            boolean f = showsFocused && i == showFocus;
            canvas.save();
            if (f) canvas.scale(1.08f, 1.08f, x + cardW / 2, top + cardH / 2);
            drawPoster(canvas, show, x, top, cardW, cardH, 9 * u);
            if (f) {
                focusRing.setStrokeWidth(2 * u);
                canvas.drawRoundRect(x - 2 * u, top - 2 * u, x + cardW + 2 * u, top + cardH + 2 * u, 11 * u, 11 * u, focusRing);
            }
            canvas.restore();
        }
    }
}
