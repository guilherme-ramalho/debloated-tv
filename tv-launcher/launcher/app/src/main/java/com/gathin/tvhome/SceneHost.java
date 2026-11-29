package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Puts a whole-screen look (home_scene) over Home: its still background, the stars where the look has them, and the
 * scene itself. Everything under it but the wallpaper is hidden, so the grid and its effects draw nothing. The clock
 * turns once a minute and Keep watching is read when Home comes back, both only while Home is on screen.
 */
final class SceneHost {
    static final String ORBIT = "orbit", BIG_TYPE = "bigtype", CORKBOARD = "corkboard", NOIR = "noir";

    private final Activity activity;
    private final FrameLayout layer;
    private final HomeScene scene;
    private final StarLayer stars;
    private final boolean showShows;
    private final String clockFormat;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker;
    private final Runnable tick = this::tick;
    private boolean running;

    static boolean known(String name) {
        return ORBIT.equals(name) || BIG_TYPE.equals(name) || CORKBOARD.equals(name) || NOIR.equals(name);
    }

    /**
     * @param root      Home's root; the look goes on top of it and every other child but [keep] is hidden
     * @param keep      the wallpaper picture (Big type shows it), or null
     * @param showShows Keep watching is on (keep_watching_row): the look lists up to three shows
     */
    SceneHost(Activity activity, FrameLayout root, View keep, String name, boolean motion, boolean showShows,
              String clockFormat, HomeScene.Host host) {
        this.activity = activity;
        this.showShows = showShows && KeepWatching.permitted(activity);
        this.clockFormat = clockFormat;
        worker = this.showShows ? Executors.newSingleThreadExecutor() : null;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child != keep) child.setVisibility(View.GONE);
        }
        layer = new FrameLayout(activity);
        switch (name) {
            case BIG_TYPE: scene = new BigTypeScene(activity, host); break;
            case CORKBOARD: scene = new CorkboardScene(activity, host); break;
            case NOIR: scene = new NoirScene(activity, host); break;
            default: scene = new OrbitScene(activity, host); break;
        }
        Drawable background = scene instanceof Backdrop ? ((Backdrop) scene).backdrop() : null;
        if (background != null) layer.setBackground(background);
        float[] sky = scene instanceof Sky ? ((Sky) scene).sky() : null;
        if (sky != null) {
            stars = new StarLayer(activity, Math.round(sky[0]), sky[1], sky[2], sky[3], motion, name.hashCode());
            layer.addView(stars, match());
        } else {
            stars = null;
        }
        layer.addView(scene, match());
        root.addView(layer, match());
        scene.requestFocus();
        tick();
    }

    /** A look that paints a still background of its own (drawn once, kept by the GPU). */
    interface Backdrop { Drawable backdrop(); }

    /** A look with stars: {count, left, top, bottom} with the edges as shares of the screen. */
    interface Sky { float[] sky(); }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    boolean dispatch(KeyEvent event) {
        return scene.dispatch(event);
    }

    /** Home's apps changed (installed, hidden, reordered): the look takes the new list. */
    void setApps(List<AppAdapter.Entry> entries, AppAdapter adapter) {
        int size = Math.round(160 * activity.getResources().getDisplayMetrics().density);
        boolean planets = scene instanceof OrbitScene || scene instanceof CorkboardScene;
        android.content.pm.PackageManager pm = activity.getPackageManager();
        List<HomeScene.App> list = new ArrayList<>();
        for (AppAdapter.Entry e : entries) {
            Drawable art = e.icon != null ? e.icon : e.banner;
            Bitmap planet = null;
            if (planets) {
                // Home keeps only the banner of a TV app: Orbit asks for its own icon (once per app list).
                Drawable icon = e.icon;
                if (e.kind == AppAdapter.Entry.APP) {
                    Drawable sharp = sharpestIcon(pm, e);
                    if (sharp != null) icon = sharp;
                }
                planet = HomeScene.planet(icon, e.banner, size);
            }
            list.add(new HomeScene.App(e, e.label, adapter.ambientColor(e), planets ? null : HomeScene.picture(art, size), planet));
        }
        list.add(new HomeScene.App(null, activity.getString(R.string.app_library), 0xFF3B4252, null, null));
        scene.setApps(list);
    }

    /**
     * The app's icon at the highest density it ships (its TV activity's own icon first, then the app's), so a planet
     * 320 pixels wide isn't an enlarged 96-pixel icon. Null when the app has none of its own.
     */
    private static Drawable sharpestIcon(android.content.pm.PackageManager pm, AppAdapter.Entry e) {
        try {
            android.content.pm.ActivityInfo activity = pm.getActivityInfo(e.component, 0);
            int res = activity.getIconResource();
            android.content.res.Resources resources = pm.getResourcesForApplication(activity.applicationInfo);
            if (res != 0) {
                Drawable d = resources.getDrawableForDensity(res, android.util.DisplayMetrics.DENSITY_XXXHIGH, null);
                if (d != null) return d;
            }
            return pm.getApplicationIcon(e.pkg);
        } catch (Exception | OutOfMemoryError ignored) {
            return null;
        }
    }

    /** The weather line changed (HomeWeather), or went away. */
    void setWeather(String line, int iconRes) {
        scene.setWeather(line, iconRes == 0 ? null : activity.getDrawable(iconRes));
    }

    /** Home came to the front. */
    void start() {
        running = true;
        tick();
        if (stars != null) stars.start();
        if (showShows) {
            worker.execute(() -> {
                List<KeepWatching.Entry> list = KeepWatching.select(KeepWatching.read(activity), System.currentTimeMillis(),
                        KeepWatching.hidden(activity));
                main.post(() -> {
                    if (activity.isDestroyed()) return;
                    scene.setShows(list);
                    // Posters for the shows the look lists, through Home's small poster cache.
                    int width = Math.round(220 * activity.getResources().getDisplayMetrics().density);
                    for (int i = 0; i < Math.min(3, list.size()); i++) {
                        KeepWatching.Entry show = list.get(i);
                        KeepWatchingRow.Posters.bitmap(activity, show.posterUri, width, b -> scene.setPoster(show.id, b));
                    }
                });
            });
        } else {
            scene.setShows(Collections.emptyList());
        }
        scene.requestFocus();
    }

    /** Home left the screen: the clock and the stars stop. */
    void stop() {
        running = false;
        main.removeCallbacks(tick);
        if (stars != null) stars.stop();
    }

    void close() {
        stop();
        if (worker != null) worker.shutdownNow();
    }

    private void tick() {
        Date now = new Date();
        Locale locale = Locale.getDefault();
        boolean h24 = ClockFormat.is24(activity, clockFormat);
        scene.setClock(new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", locale).format(now),
                h24 ? "" : new SimpleDateFormat("a", locale).format(now),
                new SimpleDateFormat("EEEE", locale).format(now),
                new SimpleDateFormat("d MMMM", locale).format(now));
        main.removeCallbacks(tick);
        if (running) main.postDelayed(tick, 60_000 - System.currentTimeMillis() % 60_000 + 50);
    }
}
