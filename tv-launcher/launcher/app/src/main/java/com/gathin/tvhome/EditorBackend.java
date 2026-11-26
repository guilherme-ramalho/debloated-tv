package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.BitmapFactory;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.util.AtomicFile;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Answers the phone editor's requests (docs/launcher-editor-contract.md): snapshot, applyLayout, uninstall and
 * sleepTimer (SleepTimer). A layout is written the same way a theme push is: dock_apps, hidden_apps and columns in config.json,
 * wallpaper.jpg next to it, and the grid order in order.txt. Home then rebuilds (EditorHome) and reads it all back
 * through Config, so nothing here keeps running after the session.
 */
final class EditorBackend implements EditorServer.Backend {
    static final String STATE_FILE = "phone_editor.json";

    private final Context ctx;

    EditorBackend(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    @Override
    public String handle(String request) {
        String id = null;
        try {
            JSONObject message = new JSONObject(request);
            String type = message.optString("type");
            if ("ping".equals(type)) return new JSONObject().put("type", "pong").toString();
            if (!"request".equals(type)) return error(null, "Unsupported message");
            id = message.getString("id");
            JSONObject payload = message.optJSONObject("payload");
            if (payload == null) payload = new JSONObject();
            Object result;
            switch (message.optString("operation")) {
                case "snapshot": result = snapshot(); break;
                case "applyLayout": result = applyLayout(payload); break;
                case "uninstall": result = uninstall(payload); break;
                case "sleepTimer": result = sleepTimer(payload); break;
                case "homeSettings": result = homeSettings(payload); break;
                case "keepWatching": result = KeepWatching.toPhone(ctx, System.currentTimeMillis()); break;
                case "resumeWatching": result = resumeWatching(payload); break;
                case "hideWatching": result = hideWatching(payload); break;
                case "inputs": result = InputList.toPhone(ctx, Config.load(ctx)); break;
                case "openInput": result = openInput(payload); break;
                default: return error(id, "Unsupported request");
            }
            return new JSONObject().put("type", "response").put("id", id).put("ok", true).put("result", result).toString();
        } catch (IllegalArgumentException e) {
            return error(id, e.getMessage());
        } catch (JSONException e) {
            return error(id, "The TV could not read that request");
        } catch (IOException e) {
            return error(id, "The TV could not save the change: " + e.getMessage());
        } catch (RuntimeException e) {
            return error(id, "The TV could not complete that request");
        }
    }

    private static String error(String id, String message) {
        try {
            JSONObject o = new JSONObject().put("type", "response").put("ok", false).put("error", message);
            if (id != null) o.put("id", id);
            else o.put("type", "error").put("message", message);
            return o.toString();
        } catch (JSONException e) {
            return "{\"type\":\"error\",\"message\":\"TV editor error\"}";
        }
    }

    // ---- snapshot ------------------------------------------------------------------------------------

    private static final class App {
        final String pkg, label, component;
        final boolean system;

        App(String pkg, String label, String component, boolean system) {
            this.pkg = pkg;
            this.label = label;
            this.component = component;
            this.system = system;
        }
    }

    /** Installed TV apps by package, sorted by label, without this launcher. */
    private Map<String, App> apps() {
        PackageManager pm = ctx.getPackageManager();
        List<ResolveInfo> list = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0);
        List<App> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName()) || !EditorLayout.validPackage(pkg) || !seen.add(pkg)) continue;
            ApplicationInfo ai = ri.activityInfo.applicationInfo;
            boolean system = ai != null && (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            String label = String.valueOf(ri.loadLabel(pm));
            found.add(new App(pkg, label, new ComponentName(pkg, ri.activityInfo.name).flattenToShortString(), system));
        }
        Collections.sort(found, (a, b) -> a.label.toLowerCase(Locale.ROOT).compareTo(b.label.toLowerCase(Locale.ROOT)));
        Map<String, App> out = new LinkedHashMap<>();
        for (App a : found) out.put(a.pkg, a);
        return out;
    }

    private static String launchUrl(String pkg) {
        return "intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LEANBACK_LAUNCHER;package="
                + pkg + ";end";
    }

    private File themeDir() throws IOException {
        File dir = Config.dir(ctx);
        if (dir == null) throw new IOException("TV storage is unavailable");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("TV storage is unavailable");
        return dir;
    }

    private static String stamp(File f) {
        return f != null && f.isFile() ? f.length() + "@" + f.lastModified() : "absent";
    }

    /** The wallpaper last chosen on the phone ("" when none); EditorBackground draws the presets from it. */
    static String savedWallpaper(Context ctx) {
        return readJson(new File(ctx.getFilesDir(), STATE_FILE)).optString("wallpaper", "");
    }

    private String wallpaperId(File wallpaper) {
        String id = savedWallpaper(ctx);
        if (!wallpaper.isFile()) return EditorLayout.preset(id) ? id : EditorLayout.QUIET_NIGHT;
        if (EditorLayout.photo(id)) return id;
        // A wallpaper pushed by a theme: give it a photo ID so the phone can keep it.
        id = "photo-" + UUID.randomUUID();
        saveState(id);
        return id;
    }

    private String revision(Map<String, App> apps) throws IOException {
        File dir = themeDir();
        return EditorLayout.revision(stamp(new File(dir, Config.FILE_NAME)), stamp(new File(dir, Config.WALLPAPER_NAME)),
                stamp(Order.file(ctx)), stamp(new File(ctx.getFilesDir(), STATE_FILE)), String.join(",", apps.keySet()));
    }

    JSONObject snapshot() throws IOException, JSONException {
        Config cfg = Config.load(ctx);
        Map<String, App> apps = apps();
        List<String> byLabel = new ArrayList<>(apps.keySet());
        List<String> hidden = new ArrayList<>();
        for (String p : cfg.hiddenApps) if (EditorLayout.validPackage(p) && !hidden.contains(p)) hidden.add(p);
        List<String> saved = new ArrayList<>();
        Order order = Order.load(Order.file(ctx));
        if (order != null && order.dock.equals(Order.dockKey(cfg.dockApps))) {
            for (String key : order.keys) {
                ComponentName cn = ComponentName.unflattenFromString(key);
                if (cn != null && !saved.contains(cn.getPackageName())) saved.add(cn.getPackageName());
            }
        }
        List<String> reported = EditorLayout.reportedOrder(cfg.dockApps, saved, byLabel, hidden);
        File wallpaper = new File(themeDir(), Config.WALLPAPER_NAME);
        String wallpaperId = wallpaperId(wallpaper);

        JSONObject layout = new JSONObject()
                .put("dockCount", Math.max(1, Math.min(7, cfg.columns)))
                .put("order", new JSONArray(reported))
                .put("hidden", new JSONArray(hidden.subList(0, Math.min(hidden.size(), EditorLayout.MAX_APPS))))
                .put("wallpaper", wallpaperId);
        JSONArray appList = new JSONArray();
        for (App a : apps.values()) {
            appList.put(new JSONObject().put("id", a.pkg).put("name", trim(a.label, 120)).put("launchURL", launchUrl(a.pkg))
                    .put("installed", true).put("system", a.system));
        }
        PackageManager pm = ctx.getPackageManager();
        for (String p : hidden) {   // hidden apps without a TV tile (Live TV) still need a name on the phone
            if (apps.containsKey(p) || appList.length() >= EditorLayout.MAX_APPS) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                appList.put(new JSONObject().put("id", p).put("name", trim(String.valueOf(pm.getApplicationLabel(ai)), 120))
                        .put("launchURL", launchUrl(p)).put("installed", true)
                        .put("system", (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0));
            } catch (PackageManager.NameNotFoundException ignored) {
                // not installed or not visible to this app: the phone keeps it as a hidden ID only
            }
        }
        JSONObject snap = new JSONObject().put("revision", revision(apps)).put("layout", layout)
                .put("apps", appList).put("inputs", inputs());
        long sleepAt = SleepTimer.deadline(ctx);
        if (sleepAt > 0) snap.put("sleepDeadline", sleepAt / 1000.0);
        snap.put("home", homeState(cfg));
        if (EditorLayout.photo(wallpaperId) && wallpaper.isFile() && wallpaper.length() <= EditorLayout.MAX_JPEG) {
            snap.put("wallpaperJPEG", Base64.encodeToString(new AtomicFile(wallpaper).readFully(), Base64.NO_WRAP));
        }
        return snap;
    }

    private JSONArray inputs() {
        JSONArray out = new JSONArray();
        try {
            TvInputManager tim = (TvInputManager) ctx.getSystemService(Context.TV_INPUT_SERVICE);
            if (tim == null) return out;
            for (TvInputInfo info : tim.getTvInputList()) {
                if (out.length() >= 40) break;
                if (!info.isPassthroughInput() || info.isHidden(ctx)) continue;
                CharSequence custom = info.loadCustomLabel(ctx);
                String name = String.valueOf(custom != null && custom.length() > 0 ? custom : info.loadLabel(ctx));
                String url = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.getId()))
                        .toUri(Intent.URI_INTENT_SCHEME);
                if (info.getId().length() > 512 || url.length() > 2048) continue;
                out.put(new JSONObject().put("id", info.getId()).put("name", trim(name, 120)).put("launchURL", url));
            }
        } catch (RuntimeException | JSONException ignored) {
            // Inputs are optional; the layout still works without them.
        }
        return out;
    }

    // ---- sleepTimer ----------------------------------------------------------------------------------

    /** minutes 1–240 sets a TV-owned timer, 0 cancels it; the snapshot carries the confirmed deadline. */
    private JSONObject sleepTimer(JSONObject payload) throws IOException, JSONException {
        if (!payload.has("minutes")) throw new IllegalArgumentException("Choose between 1 and 240 minutes.");
        SleepTimer.set(ctx, payload.getInt("minutes"));
        return snapshot();
    }

    // ---- homeSettings --------------------------------------------------------------------------------

    /** This build's versionCode, or 0 if the package manager won't say. */
    @SuppressWarnings("deprecation")
    private long versionCode() {
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return android.os.Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    /** What this Home build can change from the phone, and the current values. Older builds send no "home". */
    private JSONObject homeState(Config cfg) throws IOException, JSONException {
        JSONObject w = cfg.weather;
        boolean on = w != null && w.optBoolean("enabled", false);
        JSONObject home = new JSONObject()
                .put("features", new JSONArray().put("weather").put("sleepTimer").put("looks").put("keepWatching").put("keepWatchingRow").put("inputs").put("keepWatchingFrost").put("motion"))
                .put("looks", new JSONArray(HomeLooks.NAMES))
                .put("look", HomeLooks.current(readJson(new File(themeDir(), Config.FILE_NAME))))
                .put("keepWatchingRow", readJson(new File(themeDir(), Config.FILE_NAME)).optBoolean("keep_watching_row", false))
                .put("keepWatchingFrost", readJson(new File(themeDir(), Config.FILE_NAME)).optBoolean("keep_watching_frost", false))
                .put("motion", readJson(new File(themeDir(), Config.FILE_NAME)).optBoolean("home_motion", true))
                .put("weather", on)
                .put("weatherAuto", on && w.optBoolean("auto", false))
                .put("locationAllowed", TvLocation.permitted(ctx));
        long version = versionCode();
        if (version > 0) home.put("version", version);   // the phone offers an update only when it carries a newer build
        String place = on && w.optBoolean("auto", false) ? TvLocation.keptPlace(ctx) : on ? w.optString("city", "") : "";
        if (!place.isEmpty()) home.put("weatherPlace", trim(place, 60));
        return home;
    }

    /**
     * weather: true turns the clock-side weather on with the TV's own location; false turns it off.
     * look: cinema, calm, glass or gallery (HomeLooks). keepWatchingRow: Keep watching above the dock (Home 17).
     * keepWatchingFrost: its cards as frosted glass instead of tinted (Home 19). motion: the stars and comet of the
     * looks with a sky (Home 19, home_motion). look also takes orbit, bigtype, corkboard and noir (Home 19). Any of them.
     */
    private JSONObject homeSettings(JSONObject payload) throws IOException, JSONException {
        if (!payload.has("weather") && !payload.has("look") && !payload.has("keepWatchingRow")
                && !payload.has("keepWatchingFrost") && !payload.has("motion")) throw new IllegalArgumentException("Nothing to change");
        File configFile = new File(themeDir(), Config.FILE_NAME);
        JSONObject config = readJson(configFile);
        if (payload.has("look")) HomeLooks.apply(config, payload.getString("look"));
        if (payload.has("keepWatchingRow")) config.put("keep_watching_row", payload.getBoolean("keepWatchingRow"));
        if (payload.has("keepWatchingFrost")) config.put("keep_watching_frost", payload.getBoolean("keepWatchingFrost"));
        if (payload.has("motion")) config.put("home_motion", payload.getBoolean("motion"));
        if (payload.has("weather")) {
            boolean on = payload.getBoolean("weather");
            config.put("weather", on ? new JSONObject().put("enabled", true).put("auto", true) : new JSONObject().put("enabled", false));
        }
        writeAtomic(configFile, config.toString(2).getBytes(StandardCharsets.UTF_8));
        EditorHome.rebuild();
        return snapshot();
    }

    // ---- inputs (InputList, Home 17) ---------------------------------------------------------------------

    /** Switches to one of the inputs the phone was given, through Home (its own vendor routes apply). */
    private JSONObject openInput(JSONObject payload) throws JSONException {
        String id = payload.optString("id");
        boolean listed = false;
        JSONArray inputs = InputList.toPhone(ctx, Config.load(ctx)).getJSONArray("inputs");
        for (int i = 0; i < inputs.length(); i++) if (inputs.getJSONObject(i).getString("id").equals(id)) listed = true;
        if (!listed) throw new IllegalArgumentException("That input isn't on this TV");
        ctx.startActivity(new Intent(InputList.ACTION_OPEN).setClass(ctx, MainActivity.class)
                .putExtra(InputList.EXTRA_ID, id).putExtra(InputList.EXTRA_TOKEN, InputList.TOKEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        return new JSONObject().put("status", "opened");
    }

    // ---- keep watching (KeepWatching) ------------------------------------------------------------------

    private KeepWatching.Entry watching(JSONObject payload) {
        long id;
        try { id = Long.parseLong(payload.optString("id")); } catch (NumberFormatException e) { throw new IllegalArgumentException("Unknown show"); }
        if (!KeepWatching.permitted(ctx)) throw new IllegalArgumentException("Home can't read Continue watching yet");
        KeepWatching.Entry e = KeepWatching.find(ctx, id);
        if (e == null) throw new IllegalArgumentException("That show is no longer in Continue watching");
        return e;
    }

    /** Opens the show in its own app, at the app's own link (only links into the app that listed it). */
    private JSONObject resumeWatching(JSONObject payload) throws JSONException {
        KeepWatching.Entry e = watching(payload);
        try {
            ctx.startActivity(KeepWatching.resumeIntent(e));
        } catch (java.net.URISyntaxException | android.content.ActivityNotFoundException ex) {
            throw new IllegalArgumentException("The app couldn't open that show");
        }
        return new JSONObject().put("status", "opened");
    }

    /** Leaves the show out of Keep watching until it's watched again; returns the new list. */
    private JSONObject hideWatching(JSONObject payload) throws JSONException {
        KeepWatching.hide(ctx, watching(payload), System.currentTimeMillis());
        return KeepWatching.toPhone(ctx, System.currentTimeMillis());
    }

    // ---- applyLayout ---------------------------------------------------------------------------------

    JSONObject applyLayout(JSONObject payload) throws IOException, JSONException {
        Map<String, App> apps = apps();
        if (!revision(apps).equals(payload.optString("expectedRevision"))) {
            throw new IllegalArgumentException("The TV layout changed since the phone last loaded it. Refresh and try again.");
        }
        JSONObject l = payload.getJSONObject("layout");
        EditorLayout.Layout layout = new EditorLayout.Layout(l.getInt("dockCount"), strings(l.optJSONArray("order")),
                strings(l.optJSONArray("hidden")), l.getString("wallpaper"));
        EditorLayout.validate(layout);
        byte[] jpeg = null;
        if (payload.has("wallpaperJPEG") && !payload.isNull("wallpaperJPEG")) {
            try {
                jpeg = Base64.decode(payload.getString("wallpaperJPEG"), Base64.DEFAULT);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("The wallpaper image is damaged");
            }
            checkJpeg(jpeg);
        }
        File dir = themeDir();
        File wallpaperFile = new File(dir, Config.WALLPAPER_NAME);
        String currentId = wallpaperId(wallpaperFile);
        if (EditorLayout.photo(layout.wallpaper) && jpeg == null
                && !(layout.wallpaper.equals(currentId) && wallpaperFile.isFile())) {
            throw new IllegalArgumentException("Include the photo to use it as the TV wallpaper");
        }

        List<String> byLabel = new ArrayList<>(apps.keySet());
        List<String> dock = EditorLayout.dock(layout, new HashSet<>(byLabel));
        List<String> grid = EditorLayout.gridOrder(layout, byLabel);

        // Wallpaper first: a failure here leaves the old layout untouched. The presets are drawn as a gradient behind
        // Home (EditorBackground), with no picture to decode or keep in memory; only a photo is stored as a file.
        if (EditorLayout.preset(layout.wallpaper)) {
            if (wallpaperFile.isFile() && !wallpaperFile.delete()) throw new IOException("could not remove the wallpaper");
        } else if (jpeg != null) {
            writeAtomic(wallpaperFile, jpeg);
        }
        File configFile = new File(dir, Config.FILE_NAME);
        JSONObject config = readJson(configFile);
        config.put("dock_apps", new JSONArray(dock));
        config.put("hidden_apps", new JSONArray(layout.hidden));
        config.put("columns", layout.dockCount);
        if (EditorLayout.photo(layout.wallpaper)) config.put("wallpaper", true);
        for (Map.Entry<String, Object> e : EditorLayout.wallpaperShows().entrySet()) config.put(e.getKey(), e.getValue());
        config.remove("phone_editor_glow_off");   // 1.0's marker for the glow, now always off with a phone wallpaper
        config.remove("wallpaper_rotation_minutes");   // a single chosen picture, not a rotating collection
        writeAtomic(configFile, config.toString(2).getBytes(StandardCharsets.UTF_8));
        List<String> keys = new ArrayList<>();
        for (String p : grid) {
            App a = apps.get(p);
            if (a != null) keys.add(a.component);
        }
        if (!Order.save(Order.file(ctx), new Order(Order.dockKey(dock), keys))) {
            throw new IOException("could not save the app order");
        }
        saveState(layout.wallpaper);

        SharedPreferences choices = ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
        choices.edit().remove(Config.WALLPAPER_CHOICE_KEY).remove("columns")
                .putLong(Config.SETTINGS_REVISION_KEY, choices.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).commit();
        EditorHome.rebuild();
        return snapshot();
    }

    private static void checkJpeg(byte[] jpeg) {
        if (jpeg.length == 0 || jpeg.length > EditorLayout.MAX_JPEG) throw new IllegalArgumentException("Wallpaper exceeds 1 MB");
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0 || !"image/jpeg".equals(o.outMimeType)
                || o.outWidth > 8192 || o.outHeight > 8192) {
            throw new IllegalArgumentException("The wallpaper must be a JPEG image");
        }
    }

    // ---- uninstall -----------------------------------------------------------------------------------

    JSONObject uninstall(JSONObject payload) throws JSONException {
        String pkg = payload.optString("package");
        if (!EditorLayout.validPackage(pkg) || pkg.equals(ctx.getPackageName())) {
            throw new IllegalArgumentException("This app can't be uninstalled from the phone");
        }
        ApplicationInfo ai;
        try {
            ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalArgumentException("That app is no longer installed. Refresh the app list.");
        }
        if ((ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) {
            throw new IllegalArgumentException("System apps can only be hidden");
        }
        Intent intent = new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(intent);
        return new JSONObject().put("status", "confirmationRequired");
    }

    // ---- files ---------------------------------------------------------------------------------------

    private void saveState(String wallpaperId) {
        try {
            writeAtomic(new File(ctx.getFilesDir(), STATE_FILE),
                    new JSONObject().put("wallpaper", wallpaperId).toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | JSONException ignored) {
            // Only the wallpaper's name on the phone depends on this file.
        }
    }

    static JSONObject readJson(File f) {
        if (!f.isFile()) return new JSONObject();
        try {
            return new JSONObject(new String(new AtomicFile(f).readFully(), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            return new JSONObject();
        }
    }

    private static void writeAtomic(File f, byte[] data) throws IOException {
        AtomicFile af = new AtomicFile(f);
        FileOutputStream out = af.startWrite();
        try {
            out.write(data);
            af.finishWrite(out);
        } catch (IOException e) {
            af.failWrite(out);
            throw e;
        }
    }

    private static List<String> strings(JSONArray a) throws JSONException {
        List<String> out = new ArrayList<>();
        if (a == null) return out;
        if (a.length() > EditorLayout.MAX_APPS) throw new IllegalArgumentException("Too many apps in the layout");
        for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        return out;
    }

    private static String trim(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
