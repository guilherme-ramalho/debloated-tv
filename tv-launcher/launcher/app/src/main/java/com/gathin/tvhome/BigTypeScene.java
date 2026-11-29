package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.KeyEvent;

import java.util.Locale;

/**
 * Big type (his pick #4, 26 Nov): the app names as a page of large serif type over your wallpaper, the focused one huge
 * and in italics; Up and Down turn the page. A serif clock at the top right, your shows as footnotes at the bottom
 * right (Right reaches them), stars and a comet in the sky ({@link StarLayer}). The serif is the TV's own (no font
 * added to Home).
 */
final class BigTypeScene extends HomeScene implements SceneHost.Sky {
    /** Size and opacity by distance from the focused name, as in the mock-up (1280-wide pixels). */
    private static final float[] SIZE = {150, 52, 40, 32, 26}, ALPHA = {1f, 0.6f, 0.35f, 0.18f, 0f};
    /** Where each distance's name is centred, from the focused one's centre. */
    private static final float[] OFFSET = {0, 111, 159, 197, 228};

    private final Paint name, nameItalic, clock, datePaint, kicker, footTitle, footMeta, footMark, rule, focusRing, hint;
    private final Paint shade = new Paint();
    private final Paint weatherPaint;

    BigTypeScene(Context context, Host host) {
        super(context, host);
        Typeface serif = family("serif", Typeface.NORMAL);
        Typeface serifItalic = family("serif", Typeface.ITALIC);
        Typeface sans = face(context, R.string.font_medium, Typeface.NORMAL);
        name = text(Color.WHITE, 1, serif);
        nameItalic = text(Color.WHITE, 1, serifItalic);
        clock = text(Color.WHITE, 1, serif);
        clock.setTextAlign(Paint.Align.RIGHT);
        datePaint = text(0xCCFFFFFF, 1, sans);
        datePaint.setTextAlign(Paint.Align.RIGHT);
        datePaint.setLetterSpacing(0.28f);
        kicker = text(0xB3FFFFFF, 1, sans);
        kicker.setLetterSpacing(0.28f);
        footTitle = text(Color.WHITE, 1, serif);
        footMeta = text(0xB3FFFFFF, 1, sans);
        footMark = text(Color.WHITE, 1, serifItalic);
        rule = new Paint();
        rule.setColor(0x59FFFFFF);
        focusRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        focusRing.setStyle(Paint.Style.STROKE);
        focusRing.setColor(0xD9FFFFFF);
        weatherPaint = text(0xCCFFFFFF, 1, sans);
        weatherPaint.setTextAlign(Paint.Align.RIGHT);
        hint = text(0x99FFFFFF, 1, sans);
        hint.setLetterSpacing(0.08f);
    }

    @Override protected boolean vertical() { return true; }

    @Override protected int showsKey() { return KeyEvent.KEYCODE_DPAD_RIGHT; }

    @Override protected boolean showsVertical() { return true; }

    /** 45 stars over the right part of the sky, where the type doesn't reach. */
    @Override public float[] sky() { return new float[]{45, 0.3f, 0f, 0.36f}; }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // The wallpaper darkened on the left, where the type is: one gradient, made when the size is known.
        shade.setShader(new LinearGradient(0, 0, w, 0, new int[]{0xE004060E, 0x9E04060E, 0x2604060E},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float u = u(), w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, shade);

        // The page of names: the focused one in the middle of the screen, the others smaller and fainter around it.
        float cy = h / 2, x = 72 * u, maxW = 760 * u;
        // While the page turns, a name crossfades between the table's sizes instead of growing through every size
        // in between: each new size made the TV rasterise the letters again (10% janky frames on the TCL).
        for (int i = 0; i < apps.size(); i++) {
            float d = i - pos, a = Math.abs(d);
            if (a >= SIZE.length - 1) continue;
            float offset = Math.signum(d) * lerp(OFFSET, a) * u;
            int step = (int) Math.floor(a);
            float f = a - step;
            String label = apps.get(i).label;
            drawName(canvas, label, step, (1 - f) * ALPHA[step], x, cy + offset, maxW, u, a < 0.5f);
            if (f > 0.01f) drawName(canvas, label, step + 1, f * ALPHA[step + 1], x, cy + offset, maxW, u, a < 0.5f);
        }

        // The clock and the date, top right.
        clock.setTextSize(88 * u);
        canvas.drawText(time + (amPm.isEmpty() ? "" : " " + amPm.toLowerCase(Locale.getDefault())), w - 64 * u, 56 * u + 76 * u, clock);
        datePaint.setTextSize(13 * u);
        canvas.drawText((weekday + " " + date).toUpperCase(Locale.getDefault()), w - 64 * u, 56 * u + 76 * u + 34 * u, datePaint);
        weatherPaint.setTextSize(14 * u);
        drawWeather(canvas, w - 64 * u, 56 * u + 76 * u + 60 * u, weatherPaint);

        drawFootnotes(canvas, u, w, h);
        hint.setTextSize(13 * u);
        canvas.drawText("▲ ▼   ▶   OK", 72 * u, h - 34 * u, hint);
    }

    /** Keep watching as footnotes: ¹ a small poster, the title, then what's left and the app. */
    private void drawFootnotes(Canvas canvas, float u, float w, float h) {
        if (shows.isEmpty()) return;
        float right = w - 64 * u, left = right - 360 * u;
        float rowH = 62 * u;
        float top = h - 56 * u - 30 * u - shows.size() * rowH;
        canvas.drawRect(left, top, right, top + Math.max(1, u), rule);
        kicker.setTextSize(11 * u);
        canvas.drawText(getContext().getString(R.string.watch_title).toUpperCase(Locale.getDefault()), left, top + 26 * u, kicker);
        String[] marks = {"¹", "²", "³"};
        float posterW = 80 * u, posterH = 45 * u;
        for (int i = 0; i < shows.size(); i++) {
            KeepWatching.Entry show = shows.get(i);
            float y = top + 40 * u + i * rowH;
            footMark.setTextSize(22 * u);
            canvas.drawText(marks[i], left, y + 22 * u, footMark);
            drawPoster(canvas, show, left + 18 * u, y, posterW, posterH, 6 * u);
            float tx = left + 18 * u + posterW + 12 * u, tw = right - tx;
            footTitle.setTextSize(22 * u);
            canvas.drawText(fit(show.title, footTitle, tw), tx, y + 20 * u, footTitle);
            footMeta.setTextSize(12 * u);
            String detail = detail(show);
            String meta = detail.isEmpty() ? appName(show) : detail + " · " + appName(show);
            canvas.drawText(fit(meta, footMeta, tw), tx, y + 40 * u, footMeta);
            if (showsFocused && i == showFocus) {
                focusRing.setStrokeWidth(1.5f * u);
                canvas.drawRoundRect(left - 10 * u, y - 6 * u, right + 10 * u, y + posterH + 6 * u, 10 * u, 10 * u, focusRing);
            }
        }
    }

    /** One name at one of the table's fixed sizes (shrunk to fit the column, a fixed size per name too). */
    private void drawName(Canvas canvas, String label, int step, float alpha, float x, float centre, float maxW, float u, boolean focused) {
        if (alpha <= 0.01f) return;
        Paint p = step == 0 ? nameItalic : name;
        float size = SIZE[step] * u;
        p.setTextSize(size);
        float measured = p.measureText(label);
        if (measured > maxW) p.setTextSize(size * maxW / measured);
        p.setAlpha(Math.round(255 * alpha * (showsFocused && focused ? 0.55f : 1f)));
        Paint.FontMetrics m = p.getFontMetrics();
        canvas.drawText(label, x, centre - (m.ascent + m.descent) / 2, p);
    }

    private static float lerp(float[] table, float at) {
        int i = (int) Math.floor(at);
        if (i >= table.length - 1) return table[table.length - 1];
        float f = at - i;
        return table[i] + (table[i + 1] - table[i]) * f;
    }
}
