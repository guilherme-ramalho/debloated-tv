package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;

import java.util.Locale;

/**
 * Corkboard (his pick #5, 26 Nov): the apps as pinned instant photos, eight to a board, the focused one straightened
 * and lifted; a tear-off calendar with the date and time; your shows on sticky notes (Right from the last column).
 * Handwriting is the TV's own casual font (no font added to Home); the cork is one small repeating texture.
 */
final class CorkboardScene extends HomeScene implements SceneHost.Backdrop {
    private static final int PER_PAGE = 8, COLUMNS = 4;
    private static final float[] TILT = {-6, 4, -3, 7, 5, -5, 3, -7};
    private static final int[] PINS = {0xFFE23D3D, 0xFF2F7DE1, 0xFFF2C230, 0xFF36B37E};
    private static final int[] NOTES = {0xFFFFE36E, 0xFFFFB3C7, 0xFFA7E3FF};
    private static final float[] NOTE_TILT = {-4, 3, -2};

    private final Paint paper, shadow, photo, pin, pinShine, caption, logoText, calHead, calHeadText, calDay, calWeek, calTime,
            noteTitle, noteMeta, focusRing, pageText, calWeather;
    private final Matrix matrix = new Matrix();
    private final Paint tape = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    CorkboardScene(Context context, Host host) {
        super(context, host);
        Typeface hand = family("casual", Typeface.BOLD);
        Typeface bold = face(context, R.string.font_medium, Typeface.BOLD);
        paper = new Paint(Paint.ANTI_ALIAS_FLAG);
        paper.setColor(0xFFFBF9F4);
        shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setColor(0xFFFBF9F4);
        photo = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        pin = new Paint(Paint.ANTI_ALIAS_FLAG);
        pinShine = new Paint(Paint.ANTI_ALIAS_FLAG);
        pinShine.setColor(0x66FFFFFF);
        caption = text(0xFF2B2B2B, 1, hand);
        caption.setTextAlign(Paint.Align.CENTER);
        logoText = text(Color.WHITE, 1, bold);
        logoText.setTextAlign(Paint.Align.CENTER);
        calHead = new Paint();
        calHead.setColor(0xFFD7342A);
        calHeadText = text(Color.WHITE, 1, bold);
        calHeadText.setTextAlign(Paint.Align.CENTER);
        calHeadText.setLetterSpacing(0.2f);
        calDay = text(0xFF1E1E1E, 1, bold);
        calDay.setTextAlign(Paint.Align.CENTER);
        calWeek = text(0xFF555555, 1, face(context, R.string.font_medium, Typeface.NORMAL));
        calWeek.setTextAlign(Paint.Align.CENTER);
        calWeek.setLetterSpacing(0.3f);
        calTime = text(0xFF1E1E1E, 1, hand);
        calTime.setTextAlign(Paint.Align.CENTER);
        noteTitle = text(0xFF2A2A2A, 1, hand);
        noteMeta = text(0xFF2A2A2A, 1, family("casual", Typeface.NORMAL));
        focusRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        focusRing.setStyle(Paint.Style.STROKE);
        focusRing.setColor(0xFF2B2B2B);
        pageText = text(0xCCFFF3E0, 1, hand);
        calWeather = text(0xFF444444, 1, face(context, R.string.font_medium, Typeface.NORMAL));
        calWeather.setTextAlign(Paint.Align.CENTER);
        pageText.setTextAlign(Paint.Align.CENTER);
    }

    @Override protected int columns() { return COLUMNS; }

    @Override protected int showsKey() { return KeyEvent.KEYCODE_DPAD_RIGHT; }

    @Override protected boolean showsVertical() { return true; }

    /** The cork: one 77-pixel tile of pores repeated, light and shade over it, and a wooden frame. */
    @Override public Drawable backdrop() {
        return new Drawable() {
            private final Paint cork = new Paint(Paint.FILTER_BITMAP_FLAG);
            private final Paint light = new Paint(), shade = new Paint(), frame = new Paint(), inner = new Paint(), edge = new Paint();
            @Override protected void onBoundsChange(Rect b) {
                float k = b.width() / 1280f;
                int tile = Math.max(8, Math.round(77 * k));
                Bitmap t = Bitmap.createBitmap(tile, tile, Bitmap.Config.RGB_565);
                Canvas c = new Canvas(t);
                c.drawColor(0xFFB58652);
                Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                dot.setColor(0x5946280F);
                for (float y = 0; y < tile; y += 7 * k) for (float x = 0; x < tile; x += 7 * k) c.drawCircle(x, y, 1.3f * k, dot);
                dot.setColor(0x40FFE6BE);
                for (float y = 5 * k; y < tile; y += 11 * k) for (float x = 3 * k; x < tile; x += 11 * k) c.drawCircle(x, y, 1.1f * k, dot);
                cork.setShader(new BitmapShader(t, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
                light.setShader(new RadialGradient(b.width() * 0.3f, b.height() * 0.2f, b.width() * 0.6f, 0x40FFDCAA, 0, Shader.TileMode.CLAMP));
                shade.setShader(new RadialGradient(b.width() * 0.8f, b.height() * 0.9f, b.width() * 0.6f, 0x593C1E0A, 0, Shader.TileMode.CLAMP));
                frame.setStyle(Paint.Style.STROKE);
                frame.setStrokeWidth(28 * k);
                frame.setColor(0xFF6B4422);
                inner.setStyle(Paint.Style.STROKE);
                inner.setStrokeWidth(4 * k);
                inner.setColor(0xFF4E2F15);
                edge.setStyle(Paint.Style.STROKE);
                edge.setStrokeWidth(40 * k);
                edge.setColor(0x33000000);
            }
            @Override public void draw(Canvas canvas) {
                Rect b = getBounds();
                float k = b.width() / 1280f;
                canvas.drawRect(b, cork);
                canvas.drawRect(b, light);
                canvas.drawRect(b, shade);
                canvas.drawRect(b.left + 38 * k, b.top + 38 * k, b.right - 38 * k, b.bottom - 38 * k, edge);
                canvas.drawRect(b, frame);
                canvas.drawRect(b.left + 16 * k, b.top + 16 * k, b.right - 16 * k, b.bottom - 16 * k, inner);
            }
            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) { }
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float u = u();
        int page = focus / PER_PAGE, first = page * PER_PAGE, last = Math.min(apps.size(), first + PER_PAGE);
        // The focused photo last, so it lies on top of its neighbours.
        for (int i = first; i < last; i++) if (i != focus) drawPhoto(canvas, u, i, i - first, emphasis(i));
        if (focus >= first && focus < last) drawPhoto(canvas, u, focus, focus - first, emphasis(focus));
        int pages = (apps.size() + PER_PAGE - 1) / PER_PAGE;
        if (pages > 1) {
            pageText.setTextSize(22 * u);
            canvas.drawText((page + 1) + " / " + pages, 480 * u, 700 * u, pageText);
        }
        drawCalendar(canvas, u);
        drawNotes(canvas, u);
    }

    /** 1 for the focused photo, 0 for the rest, in between while the focus moves. */
    private float emphasis(int i) {
        if (showsFocused) return 0f;
        if (i == focus) return progress;
        if (i == previous && previous != focus) return 1f - progress;
        return 0f;
    }

    private void drawPhoto(Canvas canvas, float u, int index, int slot, float e) {
        App app = apps.get(index);
        int col = slot % COLUMNS, row = slot / COLUMNS;
        float x = (60 + col * 225 + (row == 1 ? 40 : 0)) * u, y = (60 + row * 300 + (col % 2 == 1 ? 26 : 0)) * u;
        float w = 176 * u, h = 188 * u;
        float tilt = TILT[slot % TILT.length] * (1 - e), scale = 1 + 0.16f * e;
        canvas.save();
        canvas.translate(x + w / 2, y + h / 2);
        canvas.rotate(tilt);
        canvas.scale(scale, scale);
        canvas.translate(-w / 2, -h / 2);
        // A soft shadow under the paper: a few offset translucent copies, deeper on the lifted photo.
        float lift = (8 + 18 * e) * u;
        for (int s = 3; s >= 1; s--) {
            shadow.setColor(Math.round(28 + 10 * e) << 24);
            float o = lift * s / 3f;
            canvas.drawRect(-o * 0.3f, o * 0.6f, w + o * 0.3f, h + o, shadow);
        }
        canvas.drawRect(0, 0, w, h, paper);
        // The picture: the app's colour with its icon or banner.
        rect.set(10 * u, 10 * u, w - 10 * u, 142 * u);
        photo.setShader(null);
        photo.setColor(app.entry == null ? 0xFF3B4252 : app.color);
        canvas.drawRect(rect, photo);
        if (app.planet != null) {
            // The app's own icon filling the whole photo, one colour edge to edge (his feedback, 29 Nov: banners
            // showed their coloured side bars). Cropped to the photo's shape from the middle.
            float scaleB = Math.max(rect.width(), rect.height()) / app.planet.getWidth();
            BitmapShader shader = new BitmapShader(app.planet, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            matrix.setScale(scaleB, scaleB);
            matrix.postTranslate(rect.centerX() - app.planet.getWidth() * scaleB / 2, rect.centerY() - app.planet.getHeight() * scaleB / 2);
            shader.setLocalMatrix(matrix);
            photo.setShader(shader);
            canvas.drawRect(rect, photo);
            photo.setShader(null);
        } else if (app.entry == null) {
            photo.setColor(Color.WHITE);
            float g = 18 * u;
            for (int r = -1; r <= 1; r++) for (int c = -1; c <= 1; c++) canvas.drawCircle(rect.centerX() + c * g, rect.centerY() + r * g, 4 * u, photo);
        } else {
            logoText.setTextSize(22 * u);
            canvas.drawText(fit(app.label, logoText, rect.width() - 8 * u), rect.centerX(), rect.centerY() + 8 * u, logoText);
        }
        caption.setTextSize(24 * u);
        canvas.drawText(fit(app.label.toLowerCase(Locale.getDefault()), caption, w - 16 * u), w / 2, 142 * u + 32 * u, caption);
        // The pin, over the top edge.
        float px = w / 2, py = 0;
        pin.setColor(PINS[slot % PINS.length]);
        canvas.drawCircle(px + 1.5f * u, py + 3 * u, 8 * u, shadow);
        canvas.drawCircle(px, py, 8 * u, pin);
        canvas.drawCircle(px - 2.5f * u, py - 2.5f * u, 2.5f * u, pinShine);
        canvas.restore();
    }

    /** A tear-off calendar: the month in red, the day big, the weekday and the time in handwriting. */
    private void drawCalendar(Canvas canvas, float u) {
        canvas.save();
        float x = 1000 * u, y = 46 * u, w = 200 * u, h = (weather == null ? 222 : 248) * u;
        canvas.rotate(2, x + w / 2, y + h / 2);
        shadow.setColor(0x40000000);
        canvas.drawRect(x - 2 * u, y + 8 * u, x + w + 2 * u, y + h + 10 * u, shadow);
        paper.setColor(Color.WHITE);
        canvas.drawRect(x, y, x + w, y + h, paper);
        paper.setColor(0xFFFBF9F4);
        canvas.drawRect(x, y, x + w, y + 38 * u, calHead);
        String[] parts = date.split(" ", 2);
        String day = parts.length > 0 ? parts[0] : "", month = parts.length > 1 ? parts[1] : "";
        calHeadText.setTextSize(18 * u);
        canvas.drawText(fit(month.toUpperCase(Locale.getDefault()), calHeadText, w - 16 * u), x + w / 2, y + 26 * u, calHeadText);
        calDay.setTextSize(96 * u);
        canvas.drawText(day, x + w / 2, y + 38 * u + 86 * u, calDay);
        calWeek.setTextSize(14 * u);
        canvas.drawText(fit(weekday.toUpperCase(Locale.getDefault()), calWeek, w - 12 * u), x + w / 2, y + 38 * u + 112 * u, calWeek);
        calTime.setTextSize(36 * u);
        float timeY = y + 222 * u - 18 * u;
        canvas.drawText(time + (amPm.isEmpty() ? "" : " " + amPm.toLowerCase(Locale.getDefault())), x + w / 2, timeY, calTime);
        if (weather != null) {
            calWeather.setTextSize(13 * u);
            String saved = weather;
            weather = fit(saved, calWeather, w - 40 * u);
            drawWeather(canvas, x + w / 2, timeY + 26 * u, calWeather);
            weather = saved;
        }
        canvas.restore();
    }

    /** Your shows on sticky notes down the right side, each with its poster taped on. */
    private void drawNotes(Canvas canvas, float u) {
        float[] top = {316, 432, 548};
        float[] left = {955, 972, 950};
        for (int i = 0; i < shows.size() && i < 3; i++) {
            KeepWatching.Entry show = shows.get(i);
            float x = left[i] * u, y = top[i] * u, w = 255 * u, h = 104 * u;
            canvas.save();
            boolean f = showsFocused && i == showFocus;
            canvas.rotate(f ? 0 : NOTE_TILT[i], x + w / 2, y + h / 2);
            if (f) canvas.scale(1.08f, 1.08f, x + w / 2, y + h / 2);
            shadow.setColor(0x4D000000);
            canvas.drawRect(x + 2 * u, y + 8 * u, x + w + 2 * u, y + h + 8 * u, shadow);
            paper.setColor(NOTES[i]);
            canvas.drawRect(x, y, x + w, y + h, paper);
            paper.setColor(0xFFFBF9F4);
            float pw = 92 * u, ph = 52 * u, px = x + 12 * u, py = y + 14 * u;
            drawPoster(canvas, show, px, py, pw, ph, 3 * u);
            tape.setColor(0x8CFFFFFF);
            canvas.save();
            canvas.rotate(-8, px + 12 * u, py);
            canvas.drawRect(px - 2 * u, py - 6 * u, px + 30 * u, py + 6 * u, tape);
            canvas.restore();
            float tx = px + pw + 12 * u, tw = x + w - tx - 10 * u;
            noteTitle.setTextSize(24 * u);
            canvas.drawText(fit(show.title, noteTitle, tw), tx, y + 38 * u, noteTitle);
            noteMeta.setTextSize(18 * u);
            String detail = detail(show);
            canvas.drawText(fit(detail.isEmpty() ? appName(show) : detail, noteMeta, tw), tx, y + 66 * u, noteMeta);
            canvas.drawText(fit(appName(show), noteMeta, tw), tx, y + 90 * u, noteMeta);
            if (f) {
                focusRing.setStrokeWidth(3 * u);
                canvas.drawRect(x - 5 * u, y - 5 * u, x + w + 5 * u, y + h + 5 * u, focusRing);
            }
            canvas.restore();
        }
    }
}
