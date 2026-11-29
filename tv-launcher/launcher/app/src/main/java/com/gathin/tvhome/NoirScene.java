package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;

import java.util.Locale;

/**
 * Noir (his pick #11A, 26 Nov: film-noir vibes, case files): a dark office with light through the blinds; the focused
 * app is today's case in big type; your shows are open cases clipped at the top right (Up reaches them); the apps are
 * file folders along the bottom, the chosen one lifted with a red OPEN stamp. Typewriter text is the TV's own
 * monospace serif (no font added). The blinds and rain are painted once into a half-size picture.
 */
final class NoirScene extends HomeScene implements SceneHost.Backdrop {
    private static final int VISIBLE = 8;

    private final Paint titleShadow, cardApp;
    private final Paint type, kicker, title, quote, card, cardText, cardMeta, clip, tab, tabText, folder, folderText, stamp, focusRing, hint, shadow;
    private final RectF rect = new RectF();
    private final Matrix shadeMatrix = new Matrix();
    private LinearGradient folderShade;
    private float folderShadeHeight;

    NoirScene(Context context, Host host) {
        super(context, host);
        Typeface typewriter = family("serif-monospace", Typeface.NORMAL);
        type = text(0xD9E9E4D8, 1, typewriter);
        type.setLetterSpacing(0.08f);
        kicker = text(0xB3E9E4D8, 1, typewriter);
        kicker.setLetterSpacing(0.3f);
        title = text(0xFFF3EEE2, 1, family("serif", Typeface.BOLD));
        titleShadow = text(0x99000000, 1, family("serif", Typeface.BOLD));
        quote = text(0xD9E9E4D8, 1, family("serif", Typeface.BOLD_ITALIC));
        card = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardText = text(0xFF1D1A16, 1, typewriter);
        cardMeta = text(0xFF1D1A16, 1, typewriter);
        cardApp = text(0xB31D1A16, 1, typewriter);
        clip = new Paint(Paint.ANTI_ALIAS_FLAG);
        clip.setStyle(Paint.Style.STROKE);
        clip.setColor(0xFF8A8A8A);
        tab = new Paint(Paint.ANTI_ALIAS_FLAG);
        tab.setColor(0xFFB9A57E);
        tabText = text(0xFF2A2116, 1, typewriter);
        folder = new Paint(Paint.ANTI_ALIAS_FLAG);
        folderText = text(0xFF241C12, 1, typewriter);
        stamp = text(0xE6B3202A, 1, typewriter);
        stamp.setLetterSpacing(0.1f);
        focusRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        focusRing.setStyle(Paint.Style.STROKE);
        hint = text(0x99E9E4D8, 1, typewriter);
        hint.setLetterSpacing(0.12f);
        hint.setTextAlign(Paint.Align.RIGHT);
        shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setColor(0x80000000);
    }

    @Override protected int showsKey() { return KeyEvent.KEYCODE_DPAD_UP; }

    @Override protected boolean showsVertical() { return true; }

    /** The office in the dark, the blinds' light and the rain, painted once at half size and stretched. */
    @Override public Drawable backdrop() {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            private Bitmap picture;
            @Override protected void onBoundsChange(Rect b) {
                int w = Math.max(2, b.width() / 2), h = Math.max(2, b.height() / 2);
                if (picture != null) picture.recycle();
                picture = paint(w, h);
            }
            @Override public void draw(Canvas canvas) {
                if (picture != null) canvas.drawBitmap(picture, null, getBounds(), paint);
            }
            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) { }
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }

    private static Bitmap paint(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = w / 1280f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // The room: a warm dark glow where the lamp is.
        RadialGradient room = new RadialGradient(0.32f * w, 0.30f * h, 700 * k, new int[]{0xFF2A2723, 0xFF121110, 0xFF070707},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(1f, 500f / 700f, 0.32f * w, 0.30f * h);
        room.setLocalMatrix(m);
        p.setShader(room);
        c.drawRect(0, 0, w, h, p);
        // Light through the blinds: tilted bands, faded out towards the edges.
        int layer = c.saveLayer(0, 0, w, h, null);
        p.setShader(null);
        p.setColor(0x1CFFECC8);
        c.save();
        c.rotate(-18, w * 0.35f, h * 0.4f);
        for (float y = -h; y < h * 2; y += 44 * k) c.drawRect(-w, y, w * 2, y + 26 * k, p);
        c.restore();
        Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
        RadialGradient fade = new RadialGradient(0.45f * w, 0.40f * h, 0.5f * w, new int[]{0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP);
        mask.setShader(fade);
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        c.drawRect(0, 0, w, h, mask);
        c.restoreToCount(layer);
        // Rain on the window: fine slanted lines.
        p.setStrokeWidth(Math.max(1f, k));
        p.setColor(0x14DCE6F0);
        for (float x = -h; x < w; x += 23 * k) c.drawLine(x, 0, x + h * 0.27f, h, p);
        p.setColor(0x0FDCE6F0);
        for (float x = -h; x < w; x += 38 * k) c.drawLine(x, 0, x + h * 0.18f, h, p);
        // The edges in shadow.
        p.setShader(new RadialGradient(w / 2f, h / 2f, Math.max(w, h) * 0.62f, new int[]{0x00000000, 0x00000000, 0xBF000000},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        return b;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float u = u(), w = getWidth(), h = getHeight();
        Locale locale = Locale.getDefault();
        App app = focus < apps.size() ? apps.get(focus) : null;
        String name = app == null ? "" : app.label;

        type.setTextSize(18 * u);
        String head = (time + (amPm.isEmpty() ? "" : " " + amPm) + " · " + weekday).toUpperCase(locale);
        canvas.drawText(head, 64 * u, 64 * u, type);
        if (weather != null) {
            // The weather after the time, in the same typewriter: "17:41 · DOMINGO   ☁ 12°C".
            drawWeather(canvas, 64 * u + type.measureText(head) + 24 * u, 64 * u, type);
        }

        kicker.setTextSize(16 * u);
        canvas.drawText(getContext().getString(R.string.noir_case, String.format(locale, "%02d", focus + 1)), 64 * u, 126 * u, kicker);
        // THE <APP> / AFFAIR, as big as fits.
        String[] lines = getContext().getString(R.string.noir_title, name.toUpperCase(locale)).split("\n");
        float size = 92 * u, maxW = 760 * u;
        title.setTextSize(size);
        for (String line : lines) {
            float m = title.measureText(line);
            if (m > maxW) size = Math.min(size, 92 * u * maxW / m);
        }
        title.setTextSize(size);
        titleShadow.setTextSize(size);
        float y = 126 * u + 16 * u + size * 0.9f;
        // A sharp offset shadow: a blurred one had to be blurred again for every new title (jank on the TCL).
        for (String line : lines) {
            canvas.drawText(line, 64 * u + 3 * u, y + 5 * u, titleShadow);
            canvas.drawText(line, 64 * u, y, title);
            y += size * 0.95f;
        }
        quote.setTextSize(22 * u);
        // The quote on up to two lines, broken at a space.
        String q = getContext().getString(R.string.noir_quote, name);
        int cut = quote.breakText(q, true, maxW, null);
        if (cut < q.length()) {
            int space = q.lastIndexOf(' ', cut);
            if (space > 0) cut = space;
            canvas.drawText(q.substring(0, cut), 64 * u, y + 8 * u, quote);
            canvas.drawText(fit(q.substring(cut).trim(), quote, maxW), 64 * u, y + 8 * u + 30 * u, quote);
        } else {
            canvas.drawText(q, 64 * u, y + 8 * u, quote);
        }

        drawCases(canvas, u, w);
        drawFolders(canvas, u, w, h);
        hint.setTextSize(13 * u);
        canvas.drawText("◀ ▶   ▲   OK", w - 56 * u, 452 * u, hint);
    }

    /** Your shows, as open cases clipped to the wall. */
    private void drawCases(Canvas canvas, float u, float w) {
        if (shows.isEmpty()) return;
        float left = w - 56 * u - 300 * u, top = 64 * u;
        kicker.setTextSize(14 * u);
        canvas.drawText(getContext().getString(R.string.noir_open_cases), left, top + 12 * u, kicker);
        float[] tilt = {-2f, 1.5f, -1f};
        int[] paper = {0xFFE8E1CF, 0xFFDDD5C1, 0xFFE8E1CF};
        float y = top + 30 * u;
        for (int i = 0; i < shows.size(); i++) {
            KeepWatching.Entry show = shows.get(i);
            float ch = 66 * u;
            canvas.save();
            boolean f = showsFocused && i == showFocus;
            canvas.rotate(f ? 0 : tilt[i], left + 150 * u, y + ch / 2);
            if (f) canvas.scale(1.06f, 1.06f, left + 150 * u, y + ch / 2);
            canvas.drawRect(left + 4 * u, y + 10 * u, left + 304 * u, y + ch + 10 * u, shadow);
            card.setColor(paper[i]);
            canvas.drawRect(left, y, left + 300 * u, y + ch, card);
            if (i == 0) {
                clip.setStrokeWidth(2 * u);
                canvas.drawRoundRect(left + 270 * u, y - 10 * u, left + 282 * u, y + 24 * u, 6 * u, 6 * u, clip);
            }
            // The app at the right of the title, smaller (his ask, 29 Nov); the title keeps at least 60% of the line.
            cardText.setTextSize(18 * u);
            cardApp.setTextSize(11 * u);
            float line = 268 * u;
            String app = appName(show).toUpperCase(Locale.getDefault());
            String appShown = fit(app, cardApp, line * 0.4f);
            float appW = cardApp.measureText(appShown);
            canvas.drawText(fit(show.title.toUpperCase(Locale.getDefault()), cardText, line - appW - 10 * u), left + 16 * u, y + 28 * u, cardText);
            canvas.drawText(appShown, left + 16 * u + line - appW, y + 28 * u, cardApp);
            cardMeta.setTextSize(13 * u);
            int left_ = KeepWatching.minutesLeft(show);
            String episode = KeepWatching.episodeLine(show);
            StringBuilder meta = new StringBuilder();
            if (!episode.isEmpty()) meta.append(episode);
            if (left_ > 0) meta.append(meta.length() > 0 ? " · " : "").append(getContext().getString(R.string.noir_to_solve, left_));
            canvas.drawText(fit(meta.toString(), cardMeta, 268 * u), left + 16 * u, y + 50 * u, cardMeta);
            if (f) {
                focusRing.setColor(0xFFE9E4D8);
                focusRing.setStrokeWidth(2 * u);
                canvas.drawRect(left - 5 * u, y - 5 * u, left + 305 * u, y + ch + 5 * u, focusRing);
            }
            canvas.restore();
            y += ch + 14 * u;
        }
    }

    /** The apps as file folders along the bottom; at most eight at a time, the window following the focus. */
    private void drawFolders(Canvas canvas, float u, float w, float h) {
        int n = apps.size();
        if (n == 0) return;
        int count = Math.min(VISIBLE, n);
        int start = Math.max(0, Math.min(n - count, focus - count / 2));
        float gap = 10 * u, left = 40 * u, width = (w - 80 * u - gap * (count - 1)) / count;
        float bodyH = 150 * u, tabH = 26 * u, base = h + 6 * u;
        for (int k = 0; k < count; k++) {
            int i = start + k;
            float e = emphasis(i);
            float x = left + k * (width + gap);
            float top = base - bodyH - 50 * u - 46 * u * e;
            // The tab with the case number.
            tab.setColor(blend(0xFF7E715A, 0xFFC4B08A, 0.6f + 0.4f * e));
            rect.set(x, top, x + width * 0.64f, top + tabH + 6 * u);
            canvas.drawRoundRect(rect, 6 * u, 6 * u, tab);
            tabText.setTextSize(11 * u);
            canvas.drawText(getContext().getString(R.string.noir_file, String.format(Locale.getDefault(), "%02d", i + 1)), x + 10 * u, top + 17 * u, tabText);
            // The folder itself: its colour, then one shading made once and moved to the folder (no new shader a frame).
            canvas.drawRect(x, top + tabH, x + width, top + tabH + bodyH + 60 * u, shadow);
            rect.set(x, top + tabH, x + width, top + tabH + bodyH + 60 * u);
            folder.setShader(null);
            folder.setColor(blend(0xFF8A7F68, 0xFFD2C098, 0.55f + 0.45f * e));
            canvas.drawRoundRect(rect, 6 * u, 6 * u, folder);
            if (folderShade == null || folderShadeHeight != bodyH) {
                folderShade = new LinearGradient(0, 0, 0, bodyH, 0x00000000, 0x38000000, Shader.TileMode.CLAMP);
                folderShadeHeight = bodyH;
            }
            shadeMatrix.setTranslate(0, top + tabH);
            folderShade.setLocalMatrix(shadeMatrix);
            folder.setShader(folderShade);
            canvas.drawRoundRect(rect, 6 * u, 6 * u, folder);
            folder.setShader(null);
            folderText.setTextSize(15 * u);
            canvas.drawText(fit(apps.get(i).label.toUpperCase(Locale.getDefault()), folderText, width - 24 * u), x + 12 * u, top + tabH + 30 * u, folderText);
            if (e > 0.5f) {
                // The red OPEN stamp.
                canvas.save();
                stamp.setTextSize(20 * u);
                String word = getContext().getString(R.string.noir_stamp);
                float sw = stamp.measureText(word), sx = x + width - sw - 22 * u, sy = top + tabH + 92 * u;
                canvas.rotate(-12, sx + sw / 2, sy - 8 * u);
                stamp.setAlpha(Math.round(230 * (e - 0.5f) * 2));
                canvas.drawText(word, sx, sy, stamp);
                focusRing.setColor(stamp.getColor());
                focusRing.setStrokeWidth(3 * u);
                canvas.drawRect(sx - 10 * u, sy - 24 * u, sx + sw + 10 * u, sy + 8 * u, focusRing);
                canvas.restore();
            }
        }
    }

    private float emphasis(int i) {
        if (showsFocused) return 0f;
        if (i == focus) return progress;
        if (i == previous && previous != focus) return 1f - progress;
        return 0f;
    }

    private static int blend(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }
}
