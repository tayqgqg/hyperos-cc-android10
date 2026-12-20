package id.hyperoscc.probe;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Stage 4: first execution. Part A (always): build plugin Resources and instantiate the entry class (constructor only).
 * Part B (only if marker file exists): PluginBase.onCreate(pluginCtx, sysuiCtx) on the main thread, getControlCenterContent(), onDestroy().
 * Nothing is attached to any window. Never throws. A sentinel file prevents a crash loop if part B kills SystemUI.
 */
final class Stage4 {
    static final String PLUGIN_PKG = "miui.systemui.plugin";

    private final Contract.Sink out;
    private final Runnable flush;

    Stage4(Contract.Sink out, Runnable flush) { this.out = out; this.flush = flush; }

    /** Context that resolves classes and resources from the plugin APK, like AOSP's PluginContextWrapper. */
    static final class PluginContext extends ContextWrapper {
        private final ClassLoader cl; private final Resources res; private final AssetManager am; private Resources.Theme theme;
        PluginContext(Context base, ClassLoader cl, Resources res, AssetManager am) { super(base); this.cl = cl; this.res = res; this.am = am; }
        @Override public ClassLoader getClassLoader() { return cl; }
        @Override public Resources getResources() { return res; }
        @Override public AssetManager getAssets() { return am; }
        @Override public synchronized Resources.Theme getTheme() {
            if (theme == null) { theme = res.newTheme(); try { theme.applyStyle(android.R.style.Theme_DeviceDefault, true); } catch (Throwable ignored) {} }
            return theme;
        }
        @Override public Object getSystemService(String name) {
            if (Context.LAYOUT_INFLATER_SERVICE.equals(name)) {
                LayoutInflater li = (LayoutInflater) getBaseContext().getSystemService(name);
                return li.cloneInContext(this);
            }
            return getBaseContext().getSystemService(name);
        }
    }

    void run(final Context sysui, ClassLoader plugin, String pluginPath, String entry, boolean wantCreate, File filesDir) {
        try {
            out.line("##### STAGE 4: first execution #####");
            // ---- A1: resources ----
            AssetManager am; Resources res;
            try {
                Constructor<AssetManager> k = AssetManager.class.getDeclaredConstructor();
                k.setAccessible(true);
                am = k.newInstance();
                Method add = AssetManager.class.getDeclaredMethod("addAssetPath", String.class);
                add.setAccessible(true);
                Object cookie = add.invoke(am, pluginPath);
                out.line("RES addAssetPath cookie=" + cookie);
                Resources base = sysui.getResources();
                res = new Resources(am, base.getDisplayMetrics(), new Configuration(base.getConfiguration()));
                int found = 0;
                for (int type = 1; type <= 40 && found < 14; type++) {
                    int id = 0x7f000000 | (type << 16);
                    try { String nm = res.getResourceName(id); out.line("RES type " + type + " first=" + nm + " (0x" + Integer.toHexString(id) + ")"); found++; }
                    catch (Resources.NotFoundException ignored) {}
                }
                out.line("RES probe types found=" + found);
            } catch (Throwable t) { out.line("RES FAILED: " + chain(t)); flush.run(); return; }

            // ---- A2: instantiate ----
            Class<?> c;
            final Object inst;
            try {
                c = plugin.loadClass(entry);
                inst = c.getConstructor().newInstance();
                out.line("INSTANCE ok: " + inst.getClass().getName());
            } catch (Throwable t) { out.line("INSTANCE FAILED: " + chain(t)); flush.run(); return; }

            if (!wantCreate) { out.line("part B skipped (marker hypercc_oncreate not present)"); return; }
            File inflight = new File(filesDir, "hypercc_inflight");
            if (inflight.exists()) {
                String content = readSmall(inflight);
                long age = (System.currentTimeMillis() - inflight.lastModified()) / 1000;
                boolean sameVersion = content.startsWith("v" + Probe.VERSION + " ");
                out.line("sentinel found: \"" + content.trim() + "\" age=" + age + "s");
                if (sameVersion) {
                    out.line("part B skipped: previous v" + Probe.VERSION + " attempt did not finish (delete " + inflight + " to retry)");
                    return;
                }
                // Left by an older probe version: that attempt tells nothing about this build, so run again.
                if (!inflight.delete()) { out.line("cannot delete stale sentinel, skipping part B"); return; }
                out.line("stale sentinel from another version cleared; running part B");
            }
            try {
                FileWriter fw = new FileWriter(inflight);
                fw.write("v" + Probe.VERSION + " " + System.currentTimeMillis());
                fw.close();
            } catch (Throwable t) { out.line("cannot create sentinel, skipping part B: " + chain(t)); return; }
            out.line("part B: onCreate on main thread (sentinel set)");
            flush.run();

            // ---- B: onCreate -> getControlCenterContent -> onDestroy ----
            final PluginContext pctx = new PluginContext(sysui, plugin, res, am);
            final CountDownLatch done = new CountDownLatch(1);
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    try {
                        Method onCreate = findMethod(inst.getClass(), "onCreate", Context.class, Context.class);
                        onCreate.invoke(inst, pctx, sysui);
                        out.line("B onCreate returned");
                        Method gcc = inst.getClass().getMethod("getControlCenterContent");
                        Object content = gcc.invoke(inst);
                        out.line("B getControlCenterContent -> " + (content == null ? "null" : content.getClass().getName()));
                        if (content != null) {
                            try { Object v = content.getClass().getMethod("getContentView").invoke(content); out.line("B getContentView -> " + (v == null ? "null" : v.getClass().getName())); }
                            catch (Throwable t) { out.line("B getContentView FAILED: " + chain(t)); }
                            try { Object st = content.getClass().getMethod("getExpandState").invoke(content); out.line("B getExpandState -> " + (st == null ? "null" : st.getClass().getName() + " = " + st)); }
                            catch (Throwable t) { out.line("B getExpandState FAILED: " + chain(t)); }
                        }
                    } catch (Throwable t) {
                        out.line("B FAILED: " + chain(t));
                    }
                    try { findMethod(inst.getClass(), "onDestroy").invoke(inst); out.line("B onDestroy returned"); }
                    catch (Throwable t) { out.line("B onDestroy FAILED: " + chain(t)); }
                    done.countDown();
                }
            });
            boolean finished = false;
            try { finished = done.await(25, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            out.line(finished ? "part B finished" : "part B TIMED OUT (main thread still busy)");
            if (finished) inflight.delete();
        } catch (Throwable t) {
            out.line("stage 4 crashed: " + chain(t));
        } finally {
            flush.run();
        }
    }

    private static String readSmall(File f) {
        try {
            FileReader r = new FileReader(f); char[] buf = new char[128]; int n = r.read(buf); r.close();
            return n <= 0 ? "" : new String(buf, 0, n);
        } catch (Throwable t) { return ""; }
    }

    private static Method findMethod(Class<?> c, String name, Class<?>... params) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Method m = k.getDeclaredMethod(name, params); m.setAccessible(true); return m; } catch (NoSuchMethodException ignored) {}
        }
        throw new NoSuchMethodException(name);
    }

    /** Exception chain (unwrapping reflection), top frames only, so the report stays small. */
    static String chain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        while (t != null && depth < 5) {
            if (t instanceof InvocationTargetException && t.getCause() != null) { t = t.getCause(); continue; }
            String m = t.getMessage();
            if (m != null) { int i = m.indexOf('\n'); if (i >= 0) m = m.substring(0, i); if (m.length() > 200) m = m.substring(0, 200); }
            sb.append(depth == 0 ? "" : "\n      caused by ").append(t.getClass().getName()).append(": ").append(m);
            StackTraceElement[] st = t.getStackTrace();
            for (int i = 0; i < st.length && i < 6; i++) sb.append("\n        at ").append(st[i]);
            t = t.getCause(); depth++;
        }
        return sb.toString();
    }
}
