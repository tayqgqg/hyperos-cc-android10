package id.hyperoscc.probe;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import de.robv.android.xposed.XposedBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** v0.59.25: Product Sans Bold as the default font of the panel. Off: marker files/hypercc_nofont. */
final class Fonts {
    private static Typeface face;
    private static boolean tried;

    /** The bundled font, or null when it is switched off or cannot be loaded. */
    static synchronized Typeface get() {
        if (tried) return face;
        try {
            Context app = (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            if (app == null) return null; // too early, try again later
            Context c = app.createDeviceProtectedStorageContext();
            tried = true;
            if (new File(c.getFilesDir(), "hypercc_nofont").exists()) return null;
            File file = new File(c.getCodeCacheDir(), "hypercc_font.ttf");
            try (InputStream in = Fonts.class.getClassLoader().getResourceAsStream("assets/hypercc_font.ttf");
                 FileOutputStream os = new FileOutputStream(file)) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) os.write(buf, 0, n);
            }
            face = Typeface.createFromFile(file);
            XposedBridge.log("HyperCC: font loaded");
        } catch (Throwable t) { XposedBridge.log("HyperCC: font failed: " + t); }
        return face;
    }

    static Typeface or(Typeface fallback) {
        Typeface f = get();
        return f != null ? f : fallback;
    }

    /** Every TextView under v. Views that already have the font are left alone. */
    static void apply(View v) {
        Typeface f = get();
        if (f == null) return;
        if (v instanceof TextView && ((TextView) v).getTypeface() != f) ((TextView) v).setTypeface(f);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) apply(g.getChildAt(i));
        }
    }
}
