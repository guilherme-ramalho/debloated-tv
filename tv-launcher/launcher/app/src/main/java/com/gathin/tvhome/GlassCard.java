package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * The glass behind a Keep watching card or pill on Home (his 25 Nov reference: translucent cards over the wallpaper,
 * a thin light rim). Tinted: a translucent dark fill, nothing else. Frosted (keep_watching_frost): the part of the
 * wallpaper behind the card, taken from one small pre-blurred copy made when the wallpaper changed
 * ({@link Frost}), so there is no live blur and no per-frame work: the card draws once and the GPU keeps it.
 */
final class GlassCard extends Drawable {
    /** Where the frosted copy comes from; returns null while there is none (no picture wallpaper). */
    interface Source { Bitmap frost(); }

    private final View host;
    private final Source source;
    private final float density;
    private final float radius;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frostPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private final int[] location = new int[2];
    private Bitmap shaderBitmap;
    private boolean focused;

    GlassCard(View host, Source source, float radiusDp) {
        this.host = host;
        this.source = source;
        density = host.getResources().getDisplayMetrics().density;
        radius = radiusDp * density;
        fill.setColor(0x66121620);
        rim.setStyle(Paint.Style.STROKE);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(5 * density);
        ring.setColor(0x24FFFFFF);
        highlight.setStyle(Paint.Style.STROKE);
        highlight.setStrokeWidth(density);
        highlight.setColor(0x38FFFFFF);
        // The frosted part follows the card's place on screen: redraw when the row lays it out somewhere else.
        host.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (l != ol || t != ot || r != or || b != ob) invalidateSelf();
        });
    }

    void setFocused(boolean value) {
        if (focused == value) return;
        focused = value;
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        sheen.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom, 0x1FFFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        rect.set(b);
        rect.inset(density / 2, density / 2);
        Bitmap frost = source == null ? null : source.frost();
        if (frost != null && !frost.isRecycled() && placeFrost(frost)) {
            canvas.drawRoundRect(rect, radius, radius, frostPaint);
            canvas.drawRoundRect(rect, radius, radius, sheen);
        } else {
            canvas.drawRoundRect(rect, radius, radius, fill);
        }
        // A faint light line along the top edge: the glass catching the light.
        canvas.drawLine(rect.left + radius, rect.top + density, rect.right - radius, rect.top + density, highlight);
        if (focused) {
            float o = 3.5f * density;
            canvas.drawRoundRect(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o, radius + o, radius + o, ring);
            rim.setStrokeWidth(1.5f * density);
            rim.setColor(0xE6FFFFFF);
        } else {
            rim.setStrokeWidth(density);
            rim.setColor(frost != null ? 0x4DFFFFFF : 0x33FFFFFF);
        }
        canvas.drawRoundRect(rect, radius, radius, rim);
    }

    /** Points the frosted copy at the part of the screen behind the card; false when the card is not laid out. */
    private boolean placeFrost(Bitmap frost) {
        View root = host.getRootView();
        if (root == null || root.getWidth() == 0 || host.getWidth() == 0) return false;
        if (frost != shaderBitmap) {
            frostPaint.setShader(new BitmapShader(frost, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            shaderBitmap = frost;
        }
        // The card's place on screen without its focus zoom: the zoom scales the card's own drawing, frost included.
        host.getLocationInWindow(location);
        float x = location[0] - (host.getScaleX() - 1f) * host.getPivotX();
        float y = location[1] - (host.getScaleY() - 1f) * host.getPivotY();
        matrix.setScale(root.getWidth() / (float) frost.getWidth(), root.getHeight() / (float) frost.getHeight());
        matrix.postTranslate(-x, -y);
        frostPaint.getShader().setLocalMatrix(matrix);
        return true;
    }

    @Override public void setAlpha(int alpha) { }

    @Override public void setColorFilter(ColorFilter colorFilter) { }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /**
     * The wallpaper made small and soft for frosted glass: 160×90 pixels with three box passes, stretched back over
     * the screen by the card's filtered shader. About 56 KB, made once per wallpaper on the thread that decoded it.
     */
    static final class Frost {
        static final int W = 160, H = 90;

        private Frost() { }

        static Bitmap from(Bitmap wallpaper) {
            if (wallpaper == null || wallpaper.getConfig() == Bitmap.Config.HARDWARE) return null;
            try {
                Bitmap half = Bitmap.createScaledBitmap(wallpaper, W * 2, H * 2, true);
                Bitmap small = Bitmap.createScaledBitmap(half, W, H, true);
                if (half != wallpaper) half.recycle();
                int[] px = new int[W * H];
                small.getPixels(px, 0, W, 0, 0, W, H);
                for (int pass = 0; pass < 3; pass++) {
                    px = boxBlur(px, W, H, 3, true);
                    px = boxBlur(px, W, H, 3, false);
                }
                Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                out.setPixels(px, 0, W, 0, 0, W, H);
                if (small != wallpaper) small.recycle();
                return out;
            } catch (OutOfMemoryError e) {
                return null;
            }
        }

        /** One box blur pass along rows (horizontal) or columns, edges clamped; opaque output. */
        static int[] boxBlur(int[] src, int w, int h, int radius, boolean horizontal) {
            int[] dst = new int[src.length];
            int lines = horizontal ? h : w, length = horizontal ? w : h, span = 2 * radius + 1;
            for (int line = 0; line < lines; line++) {
                for (int i = 0; i < length; i++) {
                    int r = 0, g = 0, b = 0;
                    for (int k = -radius; k <= radius; k++) {
                        int j = Math.max(0, Math.min(length - 1, i + k));
                        int p = horizontal ? src[line * w + j] : src[j * w + line];
                        r += (p >> 16) & 0xFF;
                        g += (p >> 8) & 0xFF;
                        b += p & 0xFF;
                    }
                    dst[horizontal ? line * w + i : i * w + line] = 0xFF000000 | (r / span) << 16 | (g / span) << 8 | (b / span);
                }
            }
            return dst;
        }
    }
}
