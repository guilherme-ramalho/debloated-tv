package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A whole-screen Home look (home_scene, Home 19: Orbit, Big type, Corkboard, Noir), drawn in one view instead of the
 * grid. It shows Home's apps in Home's order and, when Keep watching is on, up to three shows. Nothing moves unless a
 * key moves the focus (a 240 ms glide); the stars and comet some looks have are a separate layer ({@link StarLayer}).
 */
abstract class HomeScene extends View {
    /** What the scene asks Home to do. */
    interface Host {
        void openApp(AppAdapter.Entry app);
        void openShow(KeepWatching.Entry show);
        void openLibrary();
    }

    /** One app as a scene draws it: the tile's entry, its colour and a small square picture of its icon. */
    static final class App {
        final AppAdapter.Entry entry;   // null for "All apps"
        final String label;
        final int color;
        final Bitmap picture;
        /** Orbit's planet: the app's icon filling the whole disc (null for the other looks). */
        final Bitmap planet;

        App(AppAdapter.Entry entry, String label, int color, Bitmap picture, Bitmap planet) {
            this.entry = entry; this.label = label; this.color = color; this.picture = picture; this.planet = planet;
        }
    }

    protected final float dp;
    protected final Host host;
    protected List<App> apps = Collections.emptyList();
    protected List<KeepWatching.Entry> shows = Collections.emptyList();
    /** The focused app; [pos] glides towards it, so the drawing can sit between two apps while it moves. */
    protected int focus;
    protected float pos;
    /** The shows' panel has the focus (Down from the apps, where the look has one). */
    protected boolean showsFocused;
    protected int showFocus;
    /** The app that had the focus before the last move, and how far the move has got (0..1), for looks that grow
     *  the focused app instead of sliding a strip. */
    protected int previous;
    protected float progress = 1f;
    protected String time = "", amPm = "", weekday = "", date = "";
    /** The clock-side weather line and its icon (Home's HomeWeather), or null while the weather is off. */
    protected String weather;
    protected Drawable weatherIcon;
    /** Keep watching's posters, by show id, as they arrive. */
    protected final java.util.Map<Long, Bitmap> posters = new java.util.HashMap<>();
    private final Paint posterPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Matrix posterMatrix = new android.graphics.Matrix();
    private final Paint posterTile = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint posterTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint posterBar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator glide;

    HomeScene(Context context, Host host) {
        super(context);
        this.host = host;
        dp = context.getResources().getDisplayMetrics().density;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void setApps(List<App> list) {
        String focusedPkg = focus < apps.size() && apps.get(focus).entry != null ? apps.get(focus).entry.pkg : null;
        apps = new ArrayList<>(list);
        focus = 0;
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).entry != null && apps.get(i).entry.pkg.equals(focusedPkg)) { focus = i; break; }
        }
        pos = focus;
        announce();
        invalidate();
    }

    void setShows(List<KeepWatching.Entry> list) {
        shows = list.size() > 3 ? new ArrayList<>(list.subList(0, 3)) : new ArrayList<>(list);
        if (shows.isEmpty()) showsFocused = false;
        showFocus = Math.min(showFocus, Math.max(0, shows.size() - 1));
        invalidate();
    }

    void setWeather(String line, Drawable icon) {
        weather = line;
        weatherIcon = icon == null ? null : icon.mutate();
        invalidate();
    }

    void setPoster(long id, Bitmap poster) {
        posters.put(id, poster);
        invalidate();
    }

    /** How wide drawWeather draws at this paint's size; 0 while there is no weather. */
    protected float weatherWidth(Paint paint) {
        if (weather == null) return 0;
        float size = paint.getTextSize();
        return (weatherIcon != null ? size * 1.7f : 0) + paint.measureText(weather);
    }

    /** The weather icon then the line, starting at [x] (or ending there for right-aligned text); returns its width. */
    protected float drawWeather(Canvas canvas, float x, float baseline, Paint paint) {
        if (weather == null) return 0;
        float size = paint.getTextSize();
        float iconSize = weatherIcon != null ? size * 1.25f : 0, gap = weatherIcon != null ? size * 0.45f : 0;
        float textW = paint.measureText(weather), total = iconSize + gap + textW;
        Paint.Align align = paint.getTextAlign();
        float left = align == Paint.Align.CENTER ? x - total / 2 : align == Paint.Align.RIGHT ? x - total : x;
        if (weatherIcon != null) {
            int top = Math.round(baseline - size * 0.95f);
            weatherIcon.setBounds(Math.round(left), top, Math.round(left + iconSize), Math.round(top + iconSize));
            weatherIcon.setTint(paint.getColor());
            weatherIcon.setAlpha(paint.getAlpha());
            weatherIcon.draw(canvas);
        }
        Paint.Align saved = align;
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(weather, left + iconSize + gap, baseline, paint);
        paint.setTextAlign(saved);
        return total;
    }

    /** A show's poster cropped to [w]×[h] with rounded corners and its progress along the foot. */
    protected void drawPoster(Canvas canvas, KeepWatching.Entry show, float x, float y, float w, float h, float radius) {
        Bitmap b = posters.get(show.id);
        posterTile.setColor(0xFF2A3554);
        canvas.drawRoundRect(x, y, x + w, y + h, radius, radius, posterTile);
        if (b != null && !b.isRecycled()) {
            android.graphics.BitmapShader shader = new android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            float scale = Math.max(w / b.getWidth(), h / b.getHeight());
            posterMatrix.setScale(scale, scale);
            posterMatrix.postTranslate(x + (w - b.getWidth() * scale) / 2, y + (h - b.getHeight() * scale) / 2);
            shader.setLocalMatrix(posterMatrix);
            posterPaint.setShader(shader);
            canvas.drawRoundRect(x, y, x + w, y + h, radius, radius, posterPaint);
            posterPaint.setShader(null);
        }
        float barH = Math.max(2f, h * 0.045f);
        posterTrack.setColor(0x59FFFFFF);
        posterBar.setColor(0xFFFFFFFF);
        canvas.drawRect(x + radius * 0.6f, y + h - barH * 2.2f, x + w - radius * 0.6f, y + h - barH * 1.2f, posterTrack);
        canvas.drawRect(x + radius * 0.6f, y + h - barH * 2.2f, x + radius * 0.6f + (w - radius * 1.2f) * KeepWatching.progress(show) / 1000f,
                y + h - barH * 1.2f, posterBar);
    }

    void setClock(String time, String amPm, String weekday, String date) {
        if (time.equals(this.time) && amPm.equals(this.amPm) && date.equals(this.date)) return;
        this.time = time; this.amPm = amPm; this.weekday = weekday; this.date = date;
        invalidate();
    }

    /** True when the look lists its apps top to bottom (Up and Down move), false for side to side. */
    protected boolean vertical() { return false; }

    /** True when the look wraps around (the orbit has no ends). */
    protected boolean loops() { return false; }

    /** Where the shows' panel sits from the apps: the key that reaches it (0: the look shows none to focus). */
    protected int showsKey() { return 0; }

    /** The shows are listed top to bottom (Up and Down move between them); false: one at a time, Left and Right. */
    protected boolean showsVertical() { return false; }

    /** Apps in a grid of this many columns (Up and Down move a row); 0 for a single line. */
    protected int columns() { return 0; }

    /** From the apps, whether [code] goes to the shows (the look's key, and for a grid only from its last column). */
    protected boolean towardShows(int code) {
        if (code != showsKey()) return false;
        int c = columns();
        return c <= 0 || code != KeyEvent.KEYCODE_DPAD_RIGHT || focus % c == c - 1 || focus == apps.size() - 1;
    }

    /** Home's keys while the look is on screen. True when the scene used the key. */
    boolean dispatch(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean arrow = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        int prev = vertical() ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_LEFT;
        int next = vertical() ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        int toShows = showsKey();
        int back = toShows == KeyEvent.KEYCODE_DPAD_DOWN ? KeyEvent.KEYCODE_DPAD_UP
                : toShows == KeyEvent.KEYCODE_DPAD_UP ? KeyEvent.KEYCODE_DPAD_DOWN
                : toShows == KeyEvent.KEYCODE_DPAD_RIGHT ? KeyEvent.KEYCODE_DPAD_LEFT : 0;
        if (showsFocused) {
            int sPrev = showsVertical() ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_LEFT;
            int sNext = showsVertical() ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_RIGHT;
            if (code == sPrev || code == sNext) {
                if (down) {
                    int to = showFocus + (code == sNext ? 1 : -1);
                    if (to >= 0 && to < shows.size()) { showFocus = to; announce(); invalidate(); }
                    else if (code == back) leaveShows();
                }
                return true;
            }
            if (code == back) { if (down) leaveShows(); return true; }
            if (ok) {
                if (!down && !event.isCanceled() && showFocus < shows.size()) host.openShow(shows.get(showFocus));
                return true;
            }
            return arrow;
        }
        if (toShows != 0 && towardShows(code) && !shows.isEmpty()) {
            if (down) { showsFocused = true; showFocus = 0; announce(); invalidate(); }
            return true;
        }
        int columns = columns();
        if (columns > 0 && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (down) {
                int to = focus + (code == KeyEvent.KEYCODE_DPAD_DOWN ? columns : -columns);
                // Down from a row above a short last row lands on its last app.
                if (to >= apps.size() && focus / columns < (apps.size() - 1) / columns) to = apps.size() - 1;
                if (to >= 0 && to < apps.size()) move(to - focus);
            }
            return true;
        }
        if (code == prev || code == next) {
            if (down && !apps.isEmpty()) move(code == next ? 1 : -1);
            return true;
        }
        if (ok) {
            if (!down && !event.isCanceled() && focus < apps.size()) {
                App app = apps.get(focus);
                if (app.entry == null) host.openLibrary(); else host.openApp(app.entry);
            }
            return true;
        }
        // The other arrows have nowhere to go: keep them from waking the hidden grid behind the look.
        return arrow;
    }

    private void leaveShows() {
        showsFocused = false;
        announce();
        invalidate();
    }

    private void move(int step) {
        int n = apps.size();
        int to = focus + step;
        if (loops()) {
            to = (to % n + n) % n;
        } else if (to < 0 || to >= n) {
            return;
        }
        // The glide follows the short way round a looping look: pos keeps counting past the ends.
        float target = loops() ? pos + step : to;
        previous = focus;
        focus = to;
        announce();
        if (glide != null) glide.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            pos = target;
            progress = 1f;
            normalise();
            invalidate();
            return;
        }
        glide = ValueAnimator.ofFloat(pos, target);
        glide.setDuration(240);
        glide.setInterpolator(new DecelerateInterpolator(1.6f));
        glide.addUpdateListener(a -> { pos = (float) a.getAnimatedValue(); progress = a.getAnimatedFraction(); invalidate(); });
        glide.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) { normalise(); invalidate(); }
        });
        glide.start();
    }

    /** Brings a looping look's position back into 0..n so it never drifts far. */
    private void normalise() {
        if (!loops() || apps.isEmpty()) return;
        int n = apps.size();
        pos = ((pos % n) + n) % n;
    }

    /** What TalkBack says: the focused app or show. */
    private void announce() {
        String text;
        if (showsFocused && showFocus < shows.size()) {
            KeepWatching.Entry s = shows.get(showFocus);
            text = s.title + ", " + KeepWatchingRow.detail(getContext(), s);
        } else {
            text = focus < apps.size() ? apps.get(focus).label : "";
        }
        setContentDescription(text);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (glide != null) glide.cancel();
    }

    // ---- drawing helpers ------------------------------------------------------------------------------------

    /** The look's mock-up was drawn at 1280×720: this many pixels for one of its pixels. */
    protected float u() { return getWidth() / 1280f; }

    protected static Paint text(int color, float size, Typeface face) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setColor(color);
        p.setTextSize(size);
        if (face != null) p.setTypeface(face);
        return p;
    }

    /** Shortens [value] with an ellipsis until it fits [width]. */
    protected static String fit(String value, Paint paint, float width) {
        if (value == null) return "";
        if (paint.measureText(value) <= width) return value;
        String s = value;
        while (s.length() > 1 && paint.measureText(s + "…") > width) s = s.substring(0, s.length() - 1);
        return s.trim() + "…";
    }

    protected static Typeface face(Context ctx, int fontString, int style) {
        try {
            return Typeface.create(UiFont.get(ctx, fontString), style);
        } catch (Exception e) {
            return Typeface.defaultFromStyle(style);
        }
    }

    /** A system family (serif, casual, serif-monospace…); the default face where a TV lacks it. */
    protected static Typeface family(String name, int style) {
        return Typeface.create(name, style);
    }

    /** The minutes-left line of a show, as the row shows it. */
    protected String detail(KeepWatching.Entry show) {
        return KeepWatchingRow.detail(getContext(), show);
    }

    /** The app a show belongs to, by name. */
    protected String appName(KeepWatching.Entry show) {
        return KeepWatchingRow.appName(getContext(), show.pkg);
    }

    @Override
    protected abstract void onDraw(Canvas canvas);

    /** The banner's background: the colour most of its corners and its top middle share (a frame line loses). */
    private static int edgeColour(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] samples = {b.getPixel(Math.min(2, w - 1), Math.min(2, h - 1)), b.getPixel(Math.max(0, w - 3), Math.min(2, h - 1)),
                b.getPixel(w / 2, Math.min(2, h - 1)), b.getPixel(Math.min(2, w - 1), Math.max(0, h - 3)),
                b.getPixel(Math.max(0, w - 3), Math.max(0, h - 3))};
        int best = samples[0], bestCount = 0;
        for (int a : samples) {
            int count = 0;
            for (int c : samples) if (close(a, c)) count++;
            if (count > bestCount) { best = a; bestCount = count; }
        }
        return best;
    }

    private static boolean close(int a, int b) {
        return Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)) + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF)) < 48;
    }

    /**
     * A planet for Orbit: the app's icon filling the whole square, so a circle cut from it is the app's colour with its
     * symbol in the middle (his feedback 29 Nov: banners showed as rectangles inside the circles).
     * Adaptive icons: both layers drawn edge to edge (their safe zone, 72 of 108, fills the circle). Square icons that
     * already fill their corners: as they are. Icons with transparent edges: on their own colour, a little smaller.
     * No usable icon: the banner on its own colour, its edges faded into the disc so no rectangle shows.
     */
    static Bitmap planet(Drawable icon, Drawable banner, int sizePx) {
        if (sizePx <= 0) return null;
        try {
            Bitmap b = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            if (icon instanceof android.graphics.drawable.AdaptiveIconDrawable) {
                android.graphics.drawable.AdaptiveIconDrawable a = (android.graphics.drawable.AdaptiveIconDrawable) icon;
                int extra = Math.round(sizePx * (108f / 72f - 1f) / 2f);
                android.graphics.Rect r = new android.graphics.Rect(-extra, -extra, sizePx + extra, sizePx + extra);
                for (Drawable layer : new Drawable[]{a.getBackground(), a.getForeground()}) {
                    if (layer == null) continue;
                    Drawable d = layer.getConstantState() != null ? layer.getConstantState().newDrawable().mutate() : layer;
                    d.setBounds(r);
                    d.draw(c);
                }
                return b;
            }
            if (icon != null && icon.getIntrinsicWidth() >= 48) {
                Bitmap full = picture(icon, sizePx);
                // A square icon, or a rounded square whose edges reach the sides: the circle sits inside it, so its
                // rounded corners fall outside and it fills the disc.
                if (full != null && (opaqueCorners(full) || opaqueSides(full))) { b.recycle(); return full; }
                // A round icon with empty space around it (older apps): enlarged until its circle is the planet.
                float round = full == null ? 0f : roundShare(full);
                if (round > 0f) {
                    float grow = 1f / round, extra = sizePx * (grow - 1f) / 2f;
                    c.drawBitmap(full, null, new android.graphics.RectF(-extra, -extra, sizePx + extra, sizePx + extra),
                            new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
                    full.recycle();
                    return b;
                }
                if (full != null) {
                    // Transparent edges: the icon at 76% on a colour it stands out on (backdrop()).
                    Bitmap strip = banner != null ? picture(banner, Math.max(16, sizePx / 4)) : null;
                    int bannerColour = strip != null ? edgeColour(strip) | 0xFF000000 : 0;
                    if (strip != null) strip.recycle();
                    c.drawColor(backdrop(full, bannerColour));
                    float inset = sizePx * 0.12f;
                    c.drawBitmap(full, null, new android.graphics.RectF(inset, inset, sizePx - inset, sizePx - inset),
                            new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
                    full.recycle();
                    return b;
                }
            }
            Bitmap pic = picture(banner != null ? banner : icon, sizePx);
            if (pic == null) { b.recycle(); return null; }
            int fill = edgeColour(pic) | 0xFF000000;
            c.drawBitmap(pic, 0, 0, null);
            pic.recycle();
            // Fade the banner's edges into its colour: the logo stays sharp in the middle, no corners show.
            Paint fade = new Paint(Paint.ANTI_ALIAS_FLAG);
            fade.setShader(new android.graphics.RadialGradient(sizePx / 2f, sizePx / 2f, sizePx / 2f,
                    new int[]{fill & 0x00FFFFFF, fill & 0x00FFFFFF, fill}, new float[]{0f, 0.62f, 0.98f},
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, 0, sizePx, sizePx, fade);
            return b;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    /**
     * For a round icon (a filled disc centred in the square, transparent outside it), the disc's diameter as a share
     * of the width (0.5 to 0.98); 0 for any other shape.
     */
    static float roundShare(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), cx = w / 2, cy = h / 2;
        if (w < 16 || w != h) return 0f;
        int left = 0;
        while (left < cx && (b.getPixel(left, cy) >>> 24) < 0x80) left++;
        int top = 0;
        while (top < cy && (b.getPixel(cx, top) >>> 24) < 0x80) top++;
        if (left == 0 || left >= cx || Math.abs(left - top) > w / 25) return 0f;
        float r = cx - (left + top) / 2f;
        // A disc: solid just inside its rim on the diagonals, empty in the corners outside it.
        float in = r * 0.90f * 0.7071f, out = r * 1.12f * 0.7071f;
        int[][] inside = {{cx + (int) in, cy + (int) in}, {cx - (int) in, cy + (int) in}, {cx + (int) in, cy - (int) in}, {cx - (int) in, cy - (int) in}};
        for (int[] q : inside) if ((b.getPixel(q[0], q[1]) >>> 24) < 0xC0) return 0f;
        if (cx + out < w && (b.getPixel(cx + (int) out, cy + (int) out) >>> 24) > 0x40) return 0f;
        float share = 2 * r / w;
        return share >= 0.5f && share < 0.98f ? share : 0f;
    }

    private static boolean opaqueSides(Bitmap b) {
        int w = b.getWidth() - 1, h = b.getHeight() - 1, m = Math.max(1, w / 25);
        return (b.getPixel(w / 2, m) >>> 24) > 0xF0 && (b.getPixel(w / 2, h - m) >>> 24) > 0xF0
                && (b.getPixel(m, h / 2) >>> 24) > 0xF0 && (b.getPixel(w - m, h / 2) >>> 24) > 0xF0;
    }

    private static boolean opaqueCorners(Bitmap b) {
        int w = b.getWidth() - 1, h = b.getHeight() - 1, m = Math.max(1, w / 20);
        return (b.getPixel(m, m) >>> 24) > 0xF0 && (b.getPixel(w - m, m) >>> 24) > 0xF0
                && (b.getPixel(m, h - m) >>> 24) > 0xF0 && (b.getPixel(w - m, h - m) >>> 24) > 0xF0;
    }

    /**
     * The colour behind a logo with transparent edges, chosen to stand out against it: white behind a multicoloured
     * logo (an average of its colours is mud); behind a one-colour logo, the app's banner colour when it contrasts
     * enough, else white for a dark logo and a dark slate for a light one (a white logo on its own white vanished).
     */
    static int backdrop(Bitmap icon, int bannerColour) {
        long r = 0, g = 0, bl = 0, n = 0, rr = 0, gg = 0, bb = 0;
        int step = Math.max(1, icon.getWidth() / 16);
        for (int y = 0; y < icon.getHeight(); y += step) for (int x = 0; x < icon.getWidth(); x += step) {
            int p = icon.getPixel(x, y);
            if ((p >>> 24) < 0xC0) continue;
            int pr = (p >> 16) & 0xFF, pg = (p >> 8) & 0xFF, pb = p & 0xFF;
            r += pr; g += pg; bl += pb; rr += pr * pr; gg += pg * pg; bb += pb * pb; n++;
        }
        if (n == 0) return 0xFF3B4252;
        double spread = Math.sqrt((rr / (double) n - Math.pow(r / (double) n, 2)) + (gg / (double) n - Math.pow(g / (double) n, 2))
                + (bb / (double) n - Math.pow(bl / (double) n, 2)));
        if (spread > 90) return 0xFFF4F5F7;
        int logo = 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (bl / n);
        if (bannerColour != 0 && contrast(logo, bannerColour) >= 2.5) return bannerColour;
        return contrast(logo, 0xFFF4F5F7) >= contrast(logo, 0xFF1C2230) ? 0xFFF4F5F7 : 0xFF1C2230;
    }

    /** WCAG contrast ratio of two opaque colours (1 to 21). */
    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int c) {
        double[] v = {((c >> 16) & 0xFF) / 255.0, ((c >> 8) & 0xFF) / 255.0, (c & 0xFF) / 255.0};
        for (int i = 0; i < 3; i++) v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    /** A square picture of the app's icon (or banner) for scenes to draw, made once per app list. */
    static Bitmap picture(Drawable icon, int sizePx) {
        if (icon == null || sizePx <= 0) return null;
        try {
            Drawable d = icon.getConstantState() != null ? icon.getConstantState().newDrawable().mutate() : icon;
            Bitmap b = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            int w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
            if (w > 0 && h > 0 && Math.abs(w - h) > Math.min(w, h) / 8) {
                // A banner: its whole width across the middle of the square (a circle crops the corners), on the
                // colour of its own edge so it reads as one disc.
                Bitmap strip = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
                d.setBounds(0, 0, w, h);
                d.draw(new Canvas(strip));
                c.drawColor(edgeColour(strip) | 0xFF000000);
                float fitW = sizePx * 0.86f, scale = fitW / w;
                int dh = Math.round(h * scale);
                c.drawBitmap(strip, null, new android.graphics.Rect(Math.round((sizePx - fitW) / 2), (sizePx - dh) / 2,
                        Math.round((sizePx + fitW) / 2), (sizePx + dh) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
                strip.recycle();
            } else {
                d.setBounds(0, 0, sizePx, sizePx);
                d.draw(c);
            }
            return b;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }
}
