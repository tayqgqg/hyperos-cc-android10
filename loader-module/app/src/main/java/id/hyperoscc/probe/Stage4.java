package id.hyperoscc.probe;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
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

    /** Application wrapper around a PluginContext: instanceof Application, but classes and resources come from the plugin. */
    static final class PluginApp extends android.app.Application {
        void attach(Context base) { attachBaseContext(base); }
        @Override public Context getApplicationContext() { return this; }
    }

    /** Context that resolves classes and resources from the plugin APK, like AOSP's PluginContextWrapper. */
    static final class PluginContext extends ContextWrapper {
        private final ClassLoader cl; private final Resources res; private final AssetManager am; private Resources.Theme theme;
        PluginContext(Context base, ClassLoader cl, Resources res, AssetManager am) { super(base); this.cl = cl; this.res = res; this.am = am; }
        @Override public ClassLoader getClassLoader() { return cl; }
        @Override public Resources getResources() { return res; }
        @Override public AssetManager getAssets() { return am; }
        /** Plugin code often goes through applicationContext / createConfigurationContext; without these it would read SystemUI's resources (ids do not match). */
        private PluginApp app;
        /** Must be a real android.app.Application (bundled OneTrack casts it) whose resources are the plugin's. */
        @Override public synchronized Context getApplicationContext() {
            if (app == null) {
                try { PluginApp a = new PluginApp(); a.attach(this); app = a; }
                catch (Throwable t) { return getBaseContext().getApplicationContext(); }
            }
            return app;
        }
        @Override public Context createConfigurationContext(Configuration overrideConfiguration) {
            Resources r = new Resources(am, res.getDisplayMetrics(), new Configuration(res.getConfiguration()));
            try { r.updateConfiguration(overrideConfiguration, r.getDisplayMetrics()); } catch (Throwable ignored) {}
            return new PluginContext(getBaseContext(), cl, r, am);
        }
        @Override public Context createDisplayContext(android.view.Display display) {
            return new PluginContext(getBaseContext().createDisplayContext(display), cl, res, am);
        }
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
                int dimenCount = 0;
                while (dimenCount < 20000) {
                    try { res.getResourceName(0x7f070000 | dimenCount); dimenCount++; } catch (Resources.NotFoundException e) { break; }
                }
                out.line("RES dimen entries in plugin resources: " + dimenCount);
                int probeId = 0x7f070b3d;
                String inPlugin, inSysui;
                try { inPlugin = res.getResourceName(probeId); } catch (Throwable t) { inPlugin = "NOT FOUND"; }
                try { inSysui = sysui.getResources().getResourceName(probeId); } catch (Throwable t) { inSysui = "NOT FOUND"; }
                out.line("RES id 0x" + Integer.toHexString(probeId) + ": plugin=" + inPlugin + " sysui=" + inSysui);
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
            // From here on every line is flushed to disk at once (the process may die at any moment), and an uncaught exception is recorded before SystemUI goes down.
            final Contract.Sink bout = new Contract.Sink() {
                @Override public void line(String s) { out.line(s); flush.run(); }
            };
            final Thread.UncaughtExceptionHandler prevHandler = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                @Override public void uncaughtException(Thread t, Throwable e) {
                    try { bout.line("UNCAUGHT on thread \"" + t.getName() + "\": " + chain(e)); } catch (Throwable ignored) {}
                    if (prevHandler != null) prevHandler.uncaughtException(t, e);
                }
            });
            bout.line("part B: onCreate on main thread (sentinel set)");
            flush.run();

            installDeathHooks(bout);
            final java.util.concurrent.atomic.AtomicBoolean stopSampler = new java.util.concurrent.atomic.AtomicBoolean(false);
            startSampler(new File(filesDir, "hypercc_mainstack.txt"), stopSampler);
            // ---- B: onCreate -> getControlCenterContent -> onDestroy ----
            final PluginContext pctx = new PluginContext(sysui, plugin, res, am);
            final CountDownLatch done = new CountDownLatch(1);
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    try {
                        Method onCreate = findMethod(inst.getClass(), "onCreate", Context.class, Context.class);
                        bout.line("B calling onCreate");
                        onCreate.invoke(inst, pctx, sysui);
                        bout.line("B onCreate returned");
                        Method gcc = inst.getClass().getMethod("getControlCenterContent");
                        Object content = gcc.invoke(inst);
                        bout.line("B getControlCenterContent -> " + (content == null ? "null" : content.getClass().getName()));
                        if (content != null) {
                            try { Object v = content.getClass().getMethod("getContentView").invoke(content); bout.line("B getContentView -> " + (v == null ? "null" : v.getClass().getName())); }
                            catch (Throwable t) { bout.line("B getContentView FAILED: " + chain(t)); }
                            try { Object st = content.getClass().getMethod("getExpandState").invoke(content); bout.line("B getExpandState -> " + (st == null ? "null" : st.getClass().getName() + " = " + st)); }
                            catch (Throwable t) { bout.line("B getExpandState FAILED: " + chain(t)); }
                        }
                    } catch (Throwable t) {
                        bout.line("B FAILED: " + chain(t));
                    }
                    dumpDeps(plugin, bout);
                    try { findMethod(inst.getClass(), "onDestroy").invoke(inst); bout.line("B onDestroy returned"); }
                    catch (Throwable t) { bout.line("B onDestroy FAILED: " + chain(t)); }
                    dumpDeps(plugin, bout);
                    done.countDown();
                }
            });
            boolean finished = false;
            try { finished = done.await(25, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            bout.line(finished ? "part B finished" : "part B TIMED OUT (main thread still busy)");
            stopSampler.set(true);
            Thread.setDefaultUncaughtExceptionHandler(prevHandler);
            if (finished) inflight.delete();
        } catch (Throwable t) {
            out.line("stage 4 crashed: " + chain(t));
        } finally {
            flush.run();
        }
    }

    /** Logs who asks the process to die (exit / killProcess) with a stack, before it happens. */
    private static void installDeathHooks(final Contract.Sink bout) {
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    StringBuilder sb = new StringBuilder("DEATH CALL args=" + java.util.Arrays.toString(param.args) + " on " + Thread.currentThread().getName());
                    StackTraceElement[] st = new Throwable().getStackTrace();
                    for (int i = 0; i < st.length && i < 25; i++) sb.append("\n        at ").append(st[i]);
                    bout.line(sb.toString());
                } catch (Throwable ignored) {}
            }
        };
        try { XposedHelpers.findAndHookMethod("java.lang.Runtime", null, "exit", int.class, h); bout.line("hook Runtime.exit ok"); }
        catch (Throwable t) { bout.line("hook Runtime.exit failed: " + t); }
        try { XposedHelpers.findAndHookMethod("java.lang.Runtime", null, "halt", int.class, h); bout.line("hook Runtime.halt ok"); }
        catch (Throwable t) { bout.line("hook Runtime.halt failed: " + t); }
        try { XposedHelpers.findAndHookMethod("android.os.Process", null, "killProcess", int.class, h); bout.line("hook Process.killProcess ok"); }
        catch (Throwable t) { bout.line("hook Process.killProcess failed: " + t); }
    }

    /** Samples the main thread's stack every 40 ms and keeps the last 6 distinct ones on disk; after a native crash the file shows where the main thread was. */
    private static void startSampler(final File file, final java.util.concurrent.atomic.AtomicBoolean stop) {
        Thread th = new Thread(new Runnable() {
            @Override public void run() {
                java.util.LinkedList<String> keep = new java.util.LinkedList<String>();
                String last = "";
                Thread main = Looper.getMainLooper().getThread();
                while (!stop.get()) {
                    try {
                        StackTraceElement[] st = main.getStackTrace();
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < st.length && i < 30; i++) sb.append("   at ").append(st[i]).append('\n');
                        String cur = sb.toString();
                        if (!cur.equals(last)) {
                            last = cur;
                            keep.addLast("--- t=" + System.currentTimeMillis() + " state=" + main.getState() + "\n" + cur);
                            while (keep.size() > 6) keep.removeFirst();
                            StringBuilder all = new StringBuilder();
                            for (String k : keep) all.append(k);
                            FileWriter w = new FileWriter(file); w.write(all.toString()); w.close();
                        }
                        Thread.sleep(40);
                    } catch (Throwable ignored) {}
                }
            }
        }, "hypercc-sampler");
        th.setDaemon(true);
        th.start();
    }

    /** Reads the decisions recorded by our PluginDependency override (DEP / CALL lines) through the plugin's own loader. */
    private static void dumpDeps(ClassLoader plugin, Contract.Sink bout) {
        try {
            Class<?> c = plugin.loadClass("com.android.systemui.plugins.PluginDependency");
            String s = (String) c.getMethod("dumpLog").invoke(null);
            if (s == null || s.length() == 0) { bout.line("deps: (none requested)"); return; }
            for (String l : s.split("\n")) if (l.length() > 0) bout.line("deps: " + l);
        } catch (Throwable t) { bout.line("deps: log unavailable: " + t); }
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
            for (int i = 0; i < st.length && i < (depth == 0 ? 18 : 6); i++) sb.append("\n        at ").append(st[i]);
            t = t.getCause(); depth++;
        }
        return sb.toString();
    }
}
