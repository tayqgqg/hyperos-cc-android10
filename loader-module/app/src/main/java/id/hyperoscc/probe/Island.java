package id.hyperoscc.probe;

import android.os.Handler;
import android.os.Looper;
import dalvik.system.InMemoryDexClassLoader;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * Music pill: runs the compiled MusicIsland module (assets/island.dex) inside this module.
 * Markers in SystemUI's files dir (read at SystemUI start):
 *   hypercc_nopill    = no pill at all
 *   hypercc_notifpill = also let the pill take over heads-up notifications
 */
final class Island {
    private static final String FILES = "/data/user_de/0/com.android.systemui/files/";
    private static final String PKG = "com.example.musicisland.";

    /** Set by Live, so the pill can hide while the control center panel is open. */
    static volatile Live panel;
    private static volatile Object controller;

    static void start(XC_LoadPackage.LoadPackageParam lp) {
        try {
            if (new File(FILES + "hypercc_nopill").exists()) { XposedBridge.log("HyperCC: pill off (hypercc_nopill)"); return; }
            ClassLoader own = Island.class.getClassLoader();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = own.getResourceAsStream("assets/island.dex")) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) bytes.write(buf, 0, n);
            }
            ClassLoader dex = new InMemoryDexClassLoader(ByteBuffer.wrap(bytes.toByteArray()), own);

            if (!new File(FILES + "hypercc_notifpill").exists()) {
                XposedHelpers.findAndHookMethod(PKG + "MainHook", dex, "hookHeadsUp", ClassLoader.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) { p.setResult(null); }
                });
            }
            // Remember the controller, and never attach the pill window while the panel is open.
            XposedHelpers.findAndHookMethod(PKG + "IslandController", dex, "applyVisibility", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) { controller = p.thisObject; }
            });
            XposedHelpers.findAndHookMethod(PKG + "IslandController", dex, "attach", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (panelOpen()) p.setResult(null);
                }
            });

            Object hook = dex.loadClass(PKG + "MainHook").newInstance();
            hook.getClass().getMethod("handleLoadPackage", XC_LoadPackage.LoadPackageParam.class).invoke(hook, lp);
            watchPanel();
            XposedBridge.log("HyperCC: pill loaded");
        } catch (Throwable t) {
            XposedBridge.log("HyperCC: pill failed: " + t);
        }
    }

    private static boolean panelOpen() {
        Live l = panel;
        return l != null && l.panelShown();
    }

    private static void watchPanel() {
        final Handler h = new Handler(Looper.getMainLooper());
        h.post(new Runnable() {
            private boolean last;
            @Override public void run() {
                boolean now = panelOpen();
                Object c = controller;
                if (now != last && c != null) {
                    last = now;
                    try {
                        Method m = c.getClass().getDeclaredMethod(now ? "detach" : "applyVisibility");
                        m.setAccessible(true);
                        m.invoke(c);
                    } catch (Throwable t) { XposedBridge.log("HyperCC: pill visibility: " + t); }
                }
                h.postDelayed(this, 250);
            }
        });
    }
}
