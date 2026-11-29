import android.graphics.*;
import android.graphics.drawable.*;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/** Dev check (scripts/planet-check.sh): runs Home's own HomeScene.planet on synthetic icons of every kind, saves PNGs. */
public class IconLab {
    static Bitmap bmp(int w, int h) { return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); }
    static Paint p(int c) { Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(c); return p; }
    
    static Drawable d(Bitmap b) { BitmapDrawable d = new BitmapDrawable(b); return d; }

    public static void main(String[] a) throws Exception {
        ClassLoader cl = new dalvik.system.PathClassLoader(a[0], IconLab.class.getClassLoader());
        Class<?> scene = cl.loadClass("com.gathin.tvhome.HomeScene");
        Method planet = scene.getDeclaredMethod("planet", Drawable.class, Drawable.class, int.class);
        planet.setAccessible(true);
        String out = a[1];
        int S = 320;

        // 1 adaptive: red background layer, white letter foreground (108-unit canvas)
        Bitmap fg = bmp(432, 432); new Canvas(fg).drawRect(156, 126, 276, 306, p(Color.WHITE));
        Drawable adaptive = new AdaptiveIconDrawable(new ColorDrawable(0xFFE50914), d(fg));
        // 2 full square
        Bitmap sq = bmp(192, 192); Canvas c = new Canvas(sq); c.drawColor(0xFF1DB954); c.drawCircle(96, 96, 50, p(Color.BLACK));
        // 3 rounded square (transparent corners)
        Bitmap rs = bmp(192, 192); c = new Canvas(rs); c.drawRoundRect(0, 0, 192, 192, 44, 44, p(0xFF00A8E1)); c.drawCircle(96, 96, 40, p(Color.WHITE));
        // 4 one-colour white logo on transparent
        Bitmap wl = bmp(192, 192); c = new Canvas(wl); Path star = new Path(); star.moveTo(96, 20); star.lineTo(120, 80); star.lineTo(176, 80); star.lineTo(130, 116); star.lineTo(148, 172); star.lineTo(96, 138); star.lineTo(44, 172); star.lineTo(62, 116); star.lineTo(16, 80); star.lineTo(72, 80); star.close(); c.drawPath(star, p(Color.WHITE));
        // 5 one-colour dark logo on transparent
        Bitmap dl = bmp(192, 192); c = new Canvas(dl); c.drawRoundRect(40, 30, 150, 162, 30, 30, p(0xFF111111));
        // 6 multicolour logo on transparent
        Bitmap ml = bmp(192, 192); c = new Canvas(ml); c.drawCircle(60, 60, 40, p(0xFFEA4335)); c.drawCircle(132, 60, 40, p(0xFF34A853)); c.drawCircle(60, 132, 40, p(0xFFFBBC05)); c.drawCircle(132, 132, 40, p(0xFF4285F4));
        // 7 old round icon with transparent padding
        Bitmap ri = bmp(192, 192); c = new Canvas(ri); c.drawCircle(96, 96, 80, p(0xFFFF6600)); c.drawCircle(96, 96, 36, p(0xFFFF6600)); c.drawRect(70, 86, 122, 106, p(Color.WHITE));
        // banner: purple background with wordmark
        Bitmap bn = bmp(320, 180); c = new Canvas(bn); c.drawColor(0xFF5822B4); c.drawRect(60, 70, 260, 110, p(Color.WHITE));
        // 8 tiny icon (32 px) + banner;  9 banner only
        Bitmap tiny = bmp(32, 32); new Canvas(tiny).drawColor(0xFF5822B4);
        // 10 white logo + a banner whose colour contrasts (should use the banner's purple)
        Object[][] cases = {
            {"1-adaptive", adaptive, null}, {"2-square", d(sq), null}, {"3-rounded-square", d(rs), null},
            {"4-white-logo", d(wl), null}, {"5-dark-logo", d(dl), null}, {"6-multicolour", d(ml), null},
            {"7-round-padded", d(ri), null}, {"8-tiny-plus-banner", d(tiny), d(bn)}, {"9-banner-only", null, d(bn)},
            {"10-white-logo-banner", d(wl), d(bn)},
        };
        for (Object[] k : cases) {
            Bitmap b = (Bitmap) planet.invoke(null, k[1], k[2], S);
            // Cut the circle the way Orbit shows it, on the orbit's night blue.
            Bitmap shown = bmp(S, S); Canvas sc = new Canvas(shown); sc.drawColor(0xFF0B1026);
            if (b != null) { Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG); pp.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)); sc.drawCircle(S / 2f, S / 2f, S / 2f - 4, pp); }
            try (FileOutputStream f = new FileOutputStream(out + "/" + k[0] + ".png")) { shown.compress(Bitmap.CompressFormat.PNG, 100, f); }
            System.out.println(k[0] + (b == null ? " (null)" : ""));
        }
    }
}
