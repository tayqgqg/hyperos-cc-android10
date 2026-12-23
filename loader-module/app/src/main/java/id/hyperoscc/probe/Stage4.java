package id.hyperoscc.probe;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Build;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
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

    private static android.os.Handler io;
    private static final java.util.concurrent.atomic.AtomicBoolean flushPending = new java.util.concurrent.atomic.AtomicBoolean();

    private static synchronized android.os.Handler io() {
        if (io == null) {
            android.os.HandlerThread t = new android.os.HandlerThread("hypercc-log", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            t.start();
            io = new android.os.Handler(t.getLooper());
        }
        return io;
    }

    private static void flushLater(final Runnable flush) {
        if (!flushPending.compareAndSet(false, true)) return;
        io().postDelayed(new Runnable() { @Override public void run() { flushPending.set(false); flush.run(); } }, 1500);
    }

    private final Contract.Sink out;
    private final Runnable flush;

    Stage4(Contract.Sink out, Runnable flush) { this.out = out; this.flush = flush; }

    /**
     * Pins the AssetManager's "sdk version" qualifier. The platform sets it to 29, so plugin entries that exist only in a
     * values-vNN variant resolve by name (getResourceName ignores configuration) but fail in getValue with NotFoundException.
     */
    static final class ResSdk {
        static volatile int sdk = 0; // 0 = leave what the platform set
        private static Method m; private static boolean searched;
        static synchronized Method find(Contract.Sink out) {
            if (searched) return m;
            searched = true;
            for (Method k : AssetManager.class.getDeclaredMethods()) {
                Class<?>[] p = k.getParameterTypes();
                if (k.getName().equals("setConfiguration") && p.length == 18 && p[2] == String.class && p[17] == int.class) { k.setAccessible(true); m = k; }
            }
            if (out != null) {
                if (m != null) out.line("RES AssetManager.setConfiguration found (18 args)");
                else {
                    out.line("RES AssetManager.setConfiguration NOT found; declared variants:");
                    for (Method k : AssetManager.class.getDeclaredMethods()) if (k.getName().toLowerCase().contains("configuration")) out.line("      " + k);
                }
            }
            return m;
        }
        static void apply(AssetManager am, Configuration c, DisplayMetrics dm) { applyWith(am, c, dm, sdk); }
        static boolean applyWith(AssetManager am, Configuration c, DisplayMetrics dm, int s) {
            if (s <= 0) return false;
            Method set = find(null);
            if (set == null) return false;
            try {
                int kh = c.keyboardHidden;
                if (kh == Configuration.KEYBOARDHIDDEN_NO && c.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_YES) kh = 3; // KEYBOARDHIDDEN_SOFT (hidden constant)
                int w, h;
                if (dm.widthPixels >= dm.heightPixels) { w = dm.widthPixels; h = dm.heightPixels; } else { w = dm.heightPixels; h = dm.widthPixels; }
                String tag = c.getLocales().isEmpty() ? "" : c.getLocales().get(0).toLanguageTag();
                int x = tag.indexOf("-x-"); if (x >= 0) tag = tag.substring(0, x);
                set.invoke(am, c.mcc, c.mnc, tag, c.orientation, c.touchscreen, c.densityDpi, c.keyboard, kh, c.navigation, w, h,
                        c.smallestScreenWidthDp, c.screenWidthDp, c.screenHeightDp, c.screenLayout, c.uiMode, c.colorMode, s);
                return true;
            } catch (Throwable t) { return false; }
        }
    }

    /** Resources over the plugin APK that keep the pinned sdk qualifier after every configuration update. */
    static final class PluginResources extends Resources {
        private final AssetManager pam;
        PluginResources(AssetManager am, DisplayMetrics dm, Configuration cfg) {
            super(am, dm, cfg);
            pam = am;
            ResSdk.apply(am, getConfiguration(), getDisplayMetrics());
        }
        @Override public void updateConfiguration(Configuration config, DisplayMetrics metrics) {
            super.updateConfiguration(config, metrics);
            if (pam != null) ResSdk.apply(pam, getConfiguration(), getDisplayMetrics());
        }
    }

    /**
     * LayoutInflater caches view constructors by class name in a process-wide map. LayoutInflater.verifyClassLoader accepts a constructor whose class came from an
     * ANCESTOR loader, so SystemUI's own miuix.recyclerview.widget.RecyclerView would be handed to the plugin, whose binding code expects the plugin's copy
     * (child-first): "X cannot be cast to X". Drop cached constructors whose class differs from what the plugin loader resolves.
     */
    static int purgeInflaterCache(ClassLoader cl) {
        try {
            java.lang.reflect.Field f = LayoutInflater.class.getDeclaredField("sConstructorMap");
            f.setAccessible(true);
            java.util.HashMap<?, ?> m = (java.util.HashMap<?, ?>) f.get(null);
            int n = 0;
            synchronized (m) {
                java.util.Iterator<? extends java.util.Map.Entry<?, ?>> it = m.entrySet().iterator();
                while (it.hasNext()) {
                    java.util.Map.Entry<?, ?> e = it.next();
                    String nm = String.valueOf(e.getKey());
                    if (nm.indexOf('.') < 0) continue;
                    Class<?> decl = ((Constructor<?>) e.getValue()).getDeclaringClass();
                    Class<?> mine;
                    try { mine = Class.forName(nm, false, cl); } catch (Throwable t) { continue; }
                    if (mine != decl) { it.remove(); n++; }
                }
            }
            return n;
        } catch (Throwable t) { return -1; }
    }

    static String tryValue(Resources r, int id) {
        try { TypedValue tv = new TypedValue(); r.getValue(id, tv, true); return "OK type=0x" + Integer.toHexString(tv.type) + " data=0x" + Integer.toHexString(tv.data); }
        catch (Throwable t) { return "FAIL " + t.getClass().getSimpleName(); }
    }

    /** Entries that have a name vs entries whose value resolves under the current configuration. */
    static String census(Resources r, int type, int max) {
        int named = 0, ok = 0;
        TypedValue tv = new TypedValue();
        for (int e = 0; e < max; e++) {
            int id = 0x7f000000 | (type << 16) | e;
            try { r.getResourceName(id); named++; } catch (Throwable ex) { continue; }
            try { r.getValue(id, tv, true); ok++; } catch (Throwable ex) { }
        }
        return named + " named, " + ok + " resolve";
    }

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
            Resources r = new PluginResources(am, res.getDisplayMetrics(), new Configuration(res.getConfiguration()));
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
                purgeInflaterCache(cl);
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
                res = new PluginResources(am, base.getDisplayMetrics(), new Configuration(base.getConfiguration()));
                out.line("RES base config: " + base.getConfiguration() + " sdk=" + Build.VERSION.SDK_INT);
                int found = 0;
                for (int type = 1; type <= 40 && found < 14; type++) {
                    int id = 0x7f000000 | (type << 16);
                    try { String nm = res.getResourceName(id); out.line("RES type " + type + " first=" + nm + " (0x" + Integer.toHexString(id) + ")"); found++; }
                    catch (Resources.NotFoundException ignored) {}
                }
                out.line("RES probe types found=" + found);
                int probeId = 0x7f070b3d;
                String inPlugin, inSysui;
                try { inPlugin = res.getResourceName(probeId); } catch (Throwable t) { inPlugin = "NOT FOUND"; }
                try { inSysui = sysui.getResources().getResourceName(probeId); } catch (Throwable t) { inSysui = "NOT FOUND"; }
                out.line("RES id 0x" + Integer.toHexString(probeId) + ": plugin=" + inPlugin + " sysui=" + inSysui);
                // getResourceName ignores configuration; getValue does not. Test which sdk qualifier makes the probe id resolve.
                ResSdk.find(out);
                int mySdk = Build.VERSION.SDK_INT;
                String baseRes = tryValue(res, probeId);
                out.line("RES getValue probe @sdk" + mySdk + " (platform): " + baseRes);
                out.line("RES census @sdk" + mySdk + " dimen: " + census(res, 7, 0x2000) + " | drawable: " + census(res, 8, 0x2000) + " | layout: " + census(res, 13, 0x2000));
                int firstOk = 0; boolean ok34 = false;
                for (int sv = 30; sv <= 35; sv++) {
                    if (!ResSdk.applyWith(am, res.getConfiguration(), res.getDisplayMetrics(), sv)) break;
                    String r = tryValue(res, probeId);
                    out.line("RES getValue probe @sdk" + sv + ": " + r);
                    if (r.startsWith("OK")) { if (firstOk == 0) firstOk = sv; if (sv == 34) ok34 = true; }
                }
                ResSdk.applyWith(am, res.getConfiguration(), res.getDisplayMetrics(), mySdk);
                if (firstOk == 0 && !baseRes.startsWith("OK")) {
                    // Not an sdk qualifier: try other hard filters at sdk 34.
                    Configuration v = new Configuration(res.getConfiguration()); v.smallestScreenWidthDp = 720; v.screenWidthDp = 1024; v.screenHeightDp = 720;
                    ResSdk.applyWith(am, v, res.getDisplayMetrics(), 34); out.line("RES variant tablet @sdk34: " + tryValue(res, probeId));
                    v = new Configuration(res.getConfiguration()); v.orientation = Configuration.ORIENTATION_LANDSCAPE;
                    ResSdk.applyWith(am, v, res.getDisplayMetrics(), 34); out.line("RES variant landscape @sdk34: " + tryValue(res, probeId));
                    v = new Configuration(res.getConfiguration()); v.uiMode = (v.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
                    ResSdk.applyWith(am, v, res.getDisplayMetrics(), 34); out.line("RES variant night @sdk34: " + tryValue(res, probeId));
                    ResSdk.applyWith(am, res.getConfiguration(), res.getDisplayMetrics(), mySdk);
                }
                int chosen = 0;
                File ov = new File(filesDir, "hypercc_ressdk");
                if (ov.exists()) { try { chosen = Integer.parseInt(readSmall(ov).trim()); out.line("RES sdk override from file: " + chosen); } catch (Throwable t) { out.line("RES bad override file"); } }
                else if (!baseRes.startsWith("OK")) chosen = ok34 ? 34 : firstOk;
                if (chosen > 0) {
                    ResSdk.sdk = chosen;
                    ResSdk.apply(am, res.getConfiguration(), res.getDisplayMetrics());
                    out.line("RES pinned sdk=" + chosen + " probe now: " + tryValue(res, probeId));
                    out.line("RES census @sdk" + chosen + " dimen: " + census(res, 7, 0x2000) + " | drawable: " + census(res, 8, 0x2000) + " | layout: " + census(res, 13, 0x2000));
                } else out.line("RES sdk not pinned");
            } catch (Throwable t) { out.line("RES FAILED: " + chain(t)); flush.run(); return; }

            // ---- A2: instantiate ----
            Class<?> c;
            final Object inst;
            try {
                c = plugin.loadClass(entry);
                inst = c.getConstructor().newInstance();
                out.line("INSTANCE ok: " + inst.getClass().getName());
            } catch (Throwable t) { out.line("INSTANCE FAILED: " + chain(t)); flush.run(); return; }

            try { DexRefs.fields(pluginPath, "Lcom/android/systemui/plugins/miui/controlcenter/ControlCenterContent$", 40, out); } catch (Throwable ignored) {}
            try { DexRefs.fields(pluginPath, "Lcom/android/systemui/plugins/qs/QSTile$", 60, out); } catch (Throwable ignored) {}
            try { DexRefs.methods(pluginPath, "Lcom/android/systemui/plugins/", plugin, out); } catch (Throwable ignored) {}
            if (!wantCreate) { out.line("part B skipped (marker hypercc_oncreate / hypercc_live not present)"); return; }
            final boolean live = new File(filesDir, "hypercc_live").exists();
            if (live) {
                File ls = new File(filesDir, "hypercc_live_inflight");
                // v0.58.0: one interrupted start (reboot, restart) no longer blocks; three unfinished in a row do, for 10 minutes.
                final int unfinished = strikes(ls);
                if (unfinished >= 3) {
                    out.line("LIVE skipped: " + unfinished + " starts in a row did not survive 20 s. Tries again 10 minutes after the last one.");
                    return;
                }
                try { FileWriter lw = new FileWriter(ls); lw.write("v" + Probe.VERSION + " " + System.currentTimeMillis() + " " + (unfinished + 1)); lw.close(); } catch (Throwable t) { out.line("LIVE cannot write sentinel, skipping: " + t); return; }
                out.line("LIVE mode requested (hypercc_live present)");
            }
            File inflight = new File(filesDir, "hypercc_inflight");
            if (!live && inflight.exists()) { // in live mode the strike counter above is the guard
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
                @Override public void line(String s) {
                    out.line(s);
                    // v0.59.10: rewriting the whole log (hundreds of KB, twice) on the main thread for every line stalled frames.
                    // Crash lines are still written at once; the rest goes to disk in the background, batched.
                    if (s.startsWith("UNCAUGHT") || s.startsWith("DEATH") || s.startsWith("MAINGUARD")) flush.run();
                    else flushLater(flush);
                }
            };
            final Thread.UncaughtExceptionHandler prevHandler = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                @Override public void uncaughtException(Thread t, Throwable e) {
                    try { bout.line("UNCAUGHT on thread \"" + t.getName() + "\": " + chain(e)); } catch (Throwable ignored) {}
                    if (swallowable(t, e)) { try { bout.line("GUARD swallowed uncaught exception on plugin thread \"" + t.getName() + "\" (SystemUI kept alive)"); } catch (Throwable ignored) {} return; }
                    if (prevHandler != null) prevHandler.uncaughtException(t, e);
                }
            });
            // One shot: without this, a crash after part B (v0.21: leaked frame callbacks) restarted SystemUI over and over while the marker stayed.
            if (!live && !new File(filesDir, "hypercc_repeat").exists()) {
                boolean d1 = new File(filesDir, "hypercc_oncreate").delete(), d2 = new File("/sdcard/Download/hypercc_oncreate").delete();
                bout.line("part B marker removed (one shot; create hypercc_repeat to keep running): " + d1 + "/" + d2);
            }
            bout.line("part B: onCreate on main thread (sentinel set)");
            flush.run();

            installDeathHooks(bout);
            if (!new File(filesDir, "hypercc_noguard").exists()) installGuards(plugin, bout);
            try { PluginPatches.iosGate(plugin, live ? !new File(filesDir, "hypercc_ios").exists() : new File(filesDir, "hypercc_noios").exists(), bout); } catch (Throwable t) { bout.line("PATCH iosGate failed: " + t); }
            if (!new File(filesDir, "hypercc_nomainguard").exists()) installMainGuard(bout);
            final java.util.concurrent.atomic.AtomicBoolean stopSampler = new java.util.concurrent.atomic.AtomicBoolean(false);
            startSampler(new File(filesDir, "hypercc_mainstack.txt"), stopSampler);
            // ---- B: onCreate -> getControlCenterContent -> onDestroy ----
            final PluginContext pctx = new PluginContext(sysui, plugin, res, am);
            final CountDownLatch done = new CountDownLatch(1);
            final boolean[] created = { false };
            final boolean noSwap = new File(filesDir, "hypercc_noswap").exists();
            final Resources pluginRes = res;
            final Object[] contentRef = { null };
            final boolean[] liveStarted = { false };
            final java.util.concurrent.atomic.AtomicBoolean tailRan = new java.util.concurrent.atomic.AtomicBoolean(false);
            // Runs once, after the (possibly delayed) render: expand state, deps, onDestroy, release the waiting thread.
            final Runnable tail = new Runnable() {
                @Override public void run() {
                    if (!tailRan.compareAndSet(false, true)) return;
                    if (contentRef[0] != null) {
                        try { Object st = contentRef[0].getClass().getMethod("getExpandState").invoke(contentRef[0]); bout.line("B getExpandState -> " + (st == null ? "null" : st.getClass().getName() + " = " + st)); }
                        catch (Throwable t) { bout.line("B getExpandState FAILED: " + chain(t)); }
                    }
                    dumpDeps(plugin, bout);
                    if (created[0]) {
                        try { findMethod(inst.getClass(), "onDestroy").invoke(inst); bout.line("B onDestroy returned"); }
                        catch (Throwable t) { bout.line("B onDestroy FAILED: " + chain(t)); }
                    } else bout.line("B onDestroy skipped (onCreate did not finish)");
                    dumpDeps(plugin, bout);
                    done.countDown();
                }
            };
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    boolean deferred = false;
                    try {
                        Method onCreate = findMethod(inst.getClass(), "onCreate", Context.class, Context.class);
                        bout.line("B calling onCreate, arg order " + (noSwap ? "(plugin, sysui)" : "(sysui, plugin) like AOSP Plugin.onCreate"));
                        if (noSwap) onCreate.invoke(inst, pctx, sysui); else onCreate.invoke(inst, sysui, pctx);
                        created[0] = true;
                        bout.line("B onCreate returned");
                        bout.line("B inflater cache purged: " + purgeInflaterCache(plugin) + " entries");
                        Method gcc = inst.getClass().getMethod("getControlCenterContent");
                        Object content = gcc.invoke(inst);
                        contentRef[0] = content;
                        bout.line("B header: " + applyHeaderHeight(plugin, 150));
                        bout.line("B getControlCenterContent -> " + (content == null ? "null" : content.getClass().getName()));
                        if (content != null) {
                            try {
                                Object v = content.getClass().getMethod("getContentView").invoke(content);
                                bout.line("B getContentView -> " + (v == null ? "null" : v.getClass().getName()));
                                if (live && v instanceof android.view.View) {
                                    deferred = true;
                                    bout.line("B live: keeping the plugin alive (no render, no onDestroy)");
                                    try { layoutAt((android.view.View) v, sysui.getResources().getDisplayMetrics().widthPixels, sysui.getResources().getDisplayMetrics().heightPixels); } catch (Throwable ignored) { }
                                    Live.start(sysui, filesDir, bout, content, (android.view.View) v, plugin);
                                    liveStarted[0] = true;
                                    done.countDown();
                                } else if (v instanceof android.view.View && !new File(filesDir, "hypercc_norender").exists()) {
                                    deferred = true; // describeAndRender always calls tail exactly once, now or after the animation delay
                                    describeAndRender((android.view.View) v, content, sysui, filesDir, bout, tail);
                                }
                            }
                            catch (Throwable t) { bout.line("B getContentView FAILED: " + chain(t)); }
                        }
                    } catch (Throwable t) {
                        bout.line("B FAILED: " + chain(t));
                        diagNotFound(t, bout, pluginRes, sysui, pctx);
                        PluginPatches.diagFailure(t, plugin, bout);
                    }
                    if (!deferred) tail.run();
                }
            });
            boolean finished = false;
            try { finished = done.await(25, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            bout.line(finished ? "part B finished" : "part B TIMED OUT (main thread still busy)");
            stopSampler.set(true);
            if (!liveStarted[0]) Thread.setDefaultUncaughtExceptionHandler(prevHandler); // live mode keeps the guard handler for good
            if (finished) inflight.delete();
            if (live && !liveStarted[0]) { new File(filesDir, "hypercc_live_inflight").delete(); bout.line("LIVE did not start; sentinel removed"); }
        } catch (Throwable t) {
            out.line("stage 4 crashed: " + chain(t));
        } finally {
            flush.run();
        }
    }

    /**
     * Lays the plugin's root view out at screen size (not attached to any window), lists its tree and draws it to hypercc_render.png.
     * v0.25: after showPanel the main thread is released for RENDER_DELAY_MS so the panel's own animators (SpreadRowsAnimator) can run
     * (v0.24: every item still had alpha 0 because the probe drew in the same main-thread message that started them), then
     * hypercc_render2.png is drawn as is and hypercc_render3.png after forcing alpha/translation/scale of every visible view to rest values.
     * Always calls {@code after} exactly once.
     */
    static final long RENDER_DELAY_MS = 1800;

    private static void describeAndRender(final android.view.View v, Object content, final Context sysui, final File filesDir, final Contract.Sink bout, final Runnable after) {
        boolean scheduled = false;
        try {
            DisplayMetrics dm = sysui.getResources().getDisplayMetrics();
            final int w = dm.widthPixels, h = dm.heightPixels;
            bout.line("B view: " + v.getClass().getName() + " visibility=" + v.getVisibility() + " alpha=" + v.getAlpha() + " attached=" + v.isAttachedToWindow() + " screen=" + w + "x" + h);
            layoutAt(v, w, h);
            bout.line("B view measured " + v.getMeasuredWidth() + "x" + v.getMeasuredHeight());
            int[] budget = { 70 };
            tree(v, 0, 5, budget, bout);
            long pct = drawTo(v, w, h, new File(filesDir, "hypercc_render.png"), bout);
            if (pct < 1 && content != null) {
                try {
                    content.getClass().getMethod("showPanel", boolean.class, boolean.class).invoke(content, Boolean.FALSE, Boolean.FALSE);
                    bout.line("B showPanel(false,false) returned");
                    bout.line("B header again: " + applyHeaderHeight(content.getClass().getClassLoader(), 150));
                } catch (Throwable t) { bout.line("B showPanel FAILED (rendering anyway): " + chain(t)); }
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override public void run() {
                        try { renderAfterPanel(v, w, h, filesDir, bout); }
                        catch (Throwable t) { bout.line("B render2 FAILED: " + chain(t)); }
                        if (new File(filesDir, "hypercc_window").exists()) showOverlay(v, sysui, bout, after);
                        else after.run();
                    }
                }, RENDER_DELAY_MS);
                scheduled = true;
            }
        } catch (Throwable t) { bout.line("B render FAILED: " + chain(t)); }
        if (!scheduled) after.run();
    }

    private static void layoutAt(android.view.View v, int w, int h) {
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
    }

    private static void renderAfterPanel(android.view.View v, int w, int h, File filesDir, Contract.Sink bout) throws Throwable {
        bout.line("B render2 after " + RENDER_DELAY_MS + "ms of main-thread idle");
        layoutAt(v, w, h);
        tree(v, 0, 6, new int[] { 60 }, bout);
        drawTo(v, w, h, new File(filesDir, "hypercc_render2.png"), bout);
        int[] n = { 0, 0 };
        forceRest(v, n);
        bout.line("B forced rest state: alpha reset on " + n[0] + " views, translation/scale reset on " + n[1] + " views");
        layoutAt(v, w, h);
        tree(v, 0, 6, new int[] { 60 }, bout);
        drawTo(v, w, h, new File(filesDir, "hypercc_render3.png"), bout);
        // v0.27 log: all three renders were empty because the recycler lays its items out BELOW the screen (first Space is 2047 px high, the
        // first real item starts at y=2064) and every ancestor clips its children. Draw the whole content height with clipping off.
        try {
            int[] ext = { h };
            maxBottom(v, 0, 0, ext);
            int th = Math.min(Math.max(h, ext[0]), 4096);
            unclip(v);
            bout.line("B render4: content bottom=" + ext[0] + " bitmap height=" + th);
            drawTo(v, w, th, new File(filesDir, "hypercc_render4.png"), bout);
        } catch (Throwable t) { bout.line("B render4 FAILED: " + chain(t)); }
        // v0.32: v0.31 log: the header consumer worked (Space is now 825x302) but IosLayout did not re-position the other items (still y=2064..).
        // Force a real RecyclerView layout pass with several strategies, log the item tops after each, and render once they moved.
        try {
            android.view.View rv5 = findByName(v, "MainPanelRecyclerView", 0);
            if (rv5 instanceof android.view.ViewGroup) {
                android.view.ViewGroup g5 = (android.view.ViewGroup) rv5;
                scrollInfo(g5, "initial", bout);
                try {
                    Object lm0 = g5.getClass().getMethod("getLayoutManager").invoke(g5);
                    dumpFields(lm0, bout);
                    bout.line("B rv padding l/t/r/b=" + g5.getPaddingLeft() + "/" + g5.getPaddingTop() + "/" + g5.getPaddingRight() + "/" + g5.getPaddingBottom()
                        + " itemDecorations=" + g5.getClass().getMethod("getItemDecorationCount").invoke(g5) + " clipToPadding=" + g5.getClipToPadding());
                } catch (Throwable t) { bout.line("B lm dump FAILED: " + chain(t)); }
                String[] steps = { "forceLayout", "lm.requestLayout", "adapter.notifyDataSetChanged", "detach/attach", "adapter.notifyItemChanged(0)" };
                for (int k = 0; k < steps.length; k++) {
                    if (g5.getChildCount() > 1 && g5.getChildAt(1).getTop() < h) break;
                    try {
                        Object lm = g5.getClass().getMethod("getLayoutManager").invoke(g5);
                        Object ad = g5.getClass().getMethod("getAdapter").invoke(g5);
                        switch (k) {
                            case 0: g5.forceLayout(); break;
                            case 1: if (lm != null) lm.getClass().getMethod("requestLayout").invoke(lm); g5.requestLayout(); break;
                            case 2: if (ad != null) ad.getClass().getMethod("notifyDataSetChanged").invoke(ad); break;
                            case 3: g5.getClass().getMethod("setLayoutManager", Class.forName("androidx.recyclerview.widget.RecyclerView$LayoutManager", false, g5.getClass().getClassLoader())).invoke(g5, lm); break;
                            default: if (ad != null) ad.getClass().getMethod("notifyItemChanged", int.class).invoke(ad, 0); break;
                        }
                    } catch (Throwable t) { bout.line("B relayout step " + steps[k] + " FAILED: " + chain(t)); }
                    layoutAt(v, w, h);
                    scrollInfo(g5, "after " + steps[k], bout);
                }
                for (int i = 0; i < g5.getChildCount() && i < 12; i++) bout.line("B item5 " + itemInk(g5.getChildAt(i)));
                drawTo(v, w, h, new File(filesDir, "hypercc_render5.png"), bout);
                int[] n5 = { 0, 0 };
                forceRest(v, n5);
                layoutAt(v, w, h);
                bout.line("B render6: forced rest again: alpha reset on " + n5[0] + " views");
                drawTo(v, w, h, new File(filesDir, "hypercc_render6.png"), bout);
            }
        } catch (Throwable t) { bout.line("B render5/6 FAILED: " + chain(t)); }
        try {
            android.view.View rv = findByName(v, "MainPanelRecyclerView", 0);
            if (rv instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) rv;
                for (int i = 0; i < g.getChildCount() && i < 12; i++) bout.line("B item " + itemInk(g.getChildAt(i)));
            } else bout.line("B item: MainPanelRecyclerView not found");
        } catch (Throwable t) { bout.line("B item FAILED: " + chain(t)); }
    }


    /** Logs the recycler's layout manager and adapter class so the source of the 2047px spacer can be traced. */
    private static void androidx_dump(android.view.ViewGroup rv, Contract.Sink bout) {
        try {
            Object lm = rv.getClass().getMethod("getLayoutManager").invoke(rv);
            Object ad = rv.getClass().getMethod("getAdapter").invoke(rv);
            bout.line("B rv layoutManager=" + (lm == null ? "null" : lm.getClass().getName()) + " adapter=" + (ad == null ? "null" : ad.getClass().getName()));
            if (ad != null) bout.line("B rv itemCount=" + ad.getClass().getMethod("getItemCount").invoke(ad));
            if (lm != null) for (String m : new String[] { "getStackFromEnd", "getReverseLayout", "getOrientation" }) {
                try { bout.line("B rv lm." + m + "=" + lm.getClass().getMethod(m).invoke(lm)); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) { bout.line("B rv dump FAILED: " + chain(t)); }
    }



    /** v0.34: dumps int/boolean/float/String/int[] fields of the layout manager's class chain (down to, excluding, GridLayoutManager) to see its cached state. */
    private static void dumpFields(Object o, Contract.Sink bout) {
        if (o == null) { bout.line("B lm fields: null"); return; }
        for (Class<?> k = o.getClass(); k != null && !k.getName().startsWith("androidx.") && k != Object.class; k = k.getSuperclass()) {
            StringBuilder sb = new StringBuilder("B lm." + k.getSimpleName() + ":");
            for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                try {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> t = f.getType();
                    f.setAccessible(true);
                    Object val = f.get(o);
                    if (t == int.class || t == boolean.class || t == float.class || t == long.class) sb.append(' ').append(f.getName()).append('=').append(val);
                    else if (t == int[].class && val != null) {
                        int[] a = (int[]) val; sb.append(' ').append(f.getName()).append("=[");
                        for (int i = 0; i < a.length && i < 12; i++) sb.append(a[i]).append(i + 1 < a.length && i < 11 ? "," : "");
                        sb.append(a.length > 12 ? ",...(" + a.length + ")]" : "]");
                    }
                } catch (Throwable ignored) {}
            }
            bout.line(sb.toString());
        }
    }

    /**
     * v0.34 (only when hypercc_window exists): adds the plugin's content view to a real window so it goes through the normal attach/measure/layout
     * path (every earlier render laid the detached view out by hand). Visible for OVERLAY_MS; log the layout 3 s after adding. Always removes the view.
     */
    static final long OVERLAY_MS = 40000;

    private static void showOverlay(final android.view.View v, Context sysui, final Contract.Sink bout, final Runnable after) {
        final android.view.WindowManager wm;
        try {
            wm = (android.view.WindowManager) sysui.getSystemService(Context.WINDOW_SERVICE);
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(-1, -1, new File(sysui.getFilesDir(), "hypercc_apptype").exists() ? 2038 /* TYPE_APPLICATION_OVERLAY */ : 2014 /* TYPE_STATUS_BAR_PANEL */,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, android.graphics.PixelFormat.TRANSLUCENT);
            lp.setTitle("HyperCCProbe");
            try { v.setBackgroundColor(0x66000000); } catch (Throwable ignored) { }
            bout.line("B overlay t=" + System.currentTimeMillis() + " parent=" + v.getParent() + ", adding view to window");
            wm.addView(v, lp);
            bout.line("B overlay added attached=" + v.isAttachedToWindow());
        } catch (Throwable t) {
            bout.line("B overlay FAILED: " + chain(t));
            after.run();
            return;
        }
        final Handler hh = new Handler(Looper.getMainLooper());
        // v0.37 log: the content root is vis=8 (GONE) once attached (windowVisibility=8, mHasSurface=false, NO_SURFACE), although it was vis=0 before addView.
        // Something in the plugin hides it on attach; keep forcing it visible during the first seconds.
        for (long d : new long[] { 50, 400, 1000, 2000, 2800 }) {
            hh.postDelayed(new Runnable() {
                @Override public void run() {
                    try {
                        int was = v.getVisibility();
                        if (was != android.view.View.VISIBLE || v.getAlpha() < 1f) bout.line("B overlay force visible: root vis=" + was + " alpha=" + v.getAlpha() + " -> VISIBLE/1");
                        v.setVisibility(android.view.View.VISIBLE);
                        v.setAlpha(1f);
                    } catch (Throwable t) { bout.line("B overlay force visible FAILED: " + chain(t)); }
                }
            }, d);
        }
        hh.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    bout.line("B overlay +3s t=" + System.currentTimeMillis() + " " + v.getWidth() + "x" + v.getHeight() + " attached=" + v.isAttachedToWindow() + " alpha=" + v.getAlpha());
                    try {
                        int[] loc = new int[2]; v.getLocationOnScreen(loc);
                        bout.line("B overlay diag: isShown=" + v.isShown() + " windowVisibility=" + v.getWindowVisibility() + " hw=" + v.isHardwareAccelerated() + " loc=" + loc[0] + "," + loc[1] + " lp=" + v.getLayoutParams());
                        Object vr = v.getClass().getMethod("getViewRootImpl").invoke(v);
                        bout.line("B overlay diag: viewRoot=" + vr);
                        if (vr != null) for (String fn : new String[] { "mSurface", "mAdded", "mFirst", "mWillDrawSoon", "mWindowAttributesChanged", "mAppVisible", "mStopped", "mReportNextDraw" }) {
                            try { java.lang.reflect.Field f = vr.getClass().getDeclaredField(fn); f.setAccessible(true); Object fv = f.get(vr); bout.line("B overlay diag: " + fn + "=" + fv); } catch (Throwable ignored) { }
                        }
                    } catch (Throwable t) { bout.line("B overlay diag FAILED: " + chain(t)); }
                    new Thread(new Runnable() { @Override public void run() {
                        try {
                            Process p = Runtime.getRuntime().exec(new String[] { "dumpsys", "window", "windows" });
                            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
                            String ln; int left = 0, seen = 0;
                            while ((ln = br.readLine()) != null) {
                                if (ln.contains("HyperCCProbe")) { left = 22; seen++; }
                                if (left-- > 0) bout.line("B overlay dumpsys: " + ln.trim());
                            }
                            bout.line("B overlay dumpsys: HyperCCProbe mentioned " + seen + " time(s)");
                        } catch (Throwable t) { bout.line("B overlay dumpsys FAILED: " + t); }
                    } }, "hypercc-dumpsys").start();
                    tree(v, 0, 6, new int[] { 60 }, bout);
                    android.view.View rv = findByName(v, "MainPanelRecyclerView", 0);
                    if (rv instanceof android.view.ViewGroup) {
                        android.view.ViewGroup g = (android.view.ViewGroup) rv;
                        scrollInfo(g, "overlay", bout);
                        try { bout.line("B overlay layoutManager fields:"); dumpFields(g.getClass().getMethod("getLayoutManager").invoke(g), bout); } catch (Throwable t) { bout.line("B overlay lm dump FAILED: " + chain(t)); }
                        for (int i = 0; i < g.getChildCount() && i < 12; i++) bout.line("B overlayitem " + itemInk(g.getChildAt(i)));
                    }
                } catch (Throwable t) { bout.line("B overlay log FAILED: " + chain(t)); }
            }
        }, 3000);
        hh.postDelayed(new Runnable() {
            @Override public void run() {
                try { wm.removeViewImmediate(v); bout.line("B overlay removed"); } catch (Throwable t) { bout.line("B overlay remove FAILED: " + chain(t)); }
                after.run();
            }
        }, OVERLAY_MS);
    }

    private static void scrollInfo(android.view.ViewGroup rv, String tag, Contract.Sink bout) {
        try {
            StringBuilder sb = new StringBuilder("B scroll[" + tag + "] scrollY=" + rv.getScrollY() + " h=" + rv.getHeight());
            for (String m : new String[] { "computeVerticalScrollOffset", "computeVerticalScrollRange", "computeVerticalScrollExtent" }) {
                try { java.lang.reflect.Method mm = rv.getClass().getMethod(m); sb.append(' ').append(m.replace("computeVerticalScroll", "")).append('=').append(mm.invoke(rv)); } catch (Throwable ignored) {}
            }
            sb.append(" firstChildTop=").append(rv.getChildCount() > 0 ? rv.getChildAt(0).getTop() : -1);
            sb.append(" tops=");
            for (int i = 0; i < rv.getChildCount(); i++) sb.append(rv.getChildAt(i).getTop()).append(',');
            bout.line(sb.toString());
        } catch (Throwable t) { bout.line("B scrollInfo FAILED: " + chain(t)); }
    }

    private static void maxBottom(android.view.View v, int offX, int offY, int[] ext) {
        if (v.getVisibility() != android.view.View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0) return;
        ext[0] = Math.max(ext[0], offY + v.getHeight());
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View c = g.getChildAt(i);
                maxBottom(c, offX + c.getLeft(), offY + c.getTop() - v.getScrollY(), ext);
            }
        }
    }

    private static void unclip(android.view.View v) {
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            g.setClipChildren(false); g.setClipToPadding(false);
            for (int i = 0; i < g.getChildCount(); i++) unclip(g.getChildAt(i));
        }
    }

    private static android.view.View findByName(android.view.View v, String simpleName, int depth) {
        if (v.getClass().getSimpleName().equals(simpleName)) return v;
        if (depth > 8 || !(v instanceof android.view.ViewGroup)) return null;
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) { android.view.View r = findByName(g.getChildAt(i), simpleName, depth + 1); if (r != null) return r; }
        return null;
    }

    /** Draws one child on a transparent bitmap of its own size and reports how many pixels were painted. */
    private static String itemInk(android.view.View c) {
        String head = c.getClass().getSimpleName() + " @" + c.getLeft() + "," + c.getTop() + " " + c.getWidth() + "x" + c.getHeight() + " vis=" + c.getVisibility() + " a=" + c.getAlpha();
        if (c.getWidth() <= 0 || c.getHeight() <= 0 || c.getHeight() > 4096) return head + " ink=n/a";
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(c.getWidth(), c.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        c.draw(new android.graphics.Canvas(b));
        int[] px = new int[c.getWidth() * c.getHeight()];
        b.getPixels(px, 0, c.getWidth(), 0, 0, c.getWidth(), c.getHeight());
        int n = 0;
        for (int p : px) if ((p >>> 24) != 0) n++;
        return head + " ink=" + (100L * n / px.length) + "%";
    }

    /** Puts every visible view at rest (alpha 1, no translation, scale 1) so a panel whose enter animation never ran can still be drawn. */
    private static void forceRest(android.view.View v, int[] n) {
        try {
            if (v.getVisibility() == android.view.View.VISIBLE) {
                if (v.getAlpha() < 1f) { v.setAlpha(1f); n[0]++; }
                if (v.getTranslationX() != 0f || v.getTranslationY() != 0f || v.getScaleX() != 1f || v.getScaleY() != 1f) {
                    v.setTranslationX(0f); v.setTranslationY(0f); v.setScaleX(1f); v.setScaleY(1f); n[1]++;
                }
            }
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) forceRest(g.getChildAt(i), n);
            }
        } catch (Throwable ignored) {}
    }

    private static long drawTo(android.view.View v, int w, int h, File png, Contract.Sink bout) throws Throwable {
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        cv.drawColor(0xFF303030);
        v.draw(cv);
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int diff = 0;
        for (int p : px) if (p != 0xFF303030) diff++;
        long pct = 100L * diff / px.length;
        bout.line("B render " + png.getName() + ": " + pct + "% of pixels differ from the background");
        java.io.FileOutputStream fo = new java.io.FileOutputStream(png);
        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
        return pct;
    }

    private static void tree(android.view.View v, int depth, int maxDepth, int[] budget, Contract.Sink bout) {
        if (budget[0]-- <= 0) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append("  ");
        sb.append(v.getClass().getSimpleName()).append(" vis=").append(v.getVisibility()).append(" ").append(v.getWidth()).append("x").append(v.getHeight());
        if (v.getAlpha() != 1f) sb.append(" a=").append(v.getAlpha());
        sb.append(" @").append(v.getLeft()).append(',').append(v.getTop());
        if (v.getTranslationX() != 0f || v.getTranslationY() != 0f) sb.append(" t=").append(v.getTranslationX()).append(',').append(v.getTranslationY());
        if (v.getScaleX() != 1f || v.getScaleY() != 1f) sb.append(" s=").append(v.getScaleX()).append(',').append(v.getScaleY());
        if (v instanceof android.view.ViewGroup) sb.append(" children=").append(((android.view.ViewGroup) v).getChildCount());
        bout.line("B tree " + sb);
        if (depth >= maxDepth || !(v instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        for (int i = 0; i < g.getChildCount() && i < 8; i++) tree(g.getChildAt(i), depth + 1, maxDepth, budget, bout);
    }

    /** After a Resources$NotFoundException: which resource set can read that id right now? */
    private static void diagNotFound(Throwable t, Contract.Sink bout, Resources pluginRes, Context sysui, Context pctx) {
        try {
            String msg = null;
            for (Throwable c = t; c != null; c = c.getCause()) {
                if (c instanceof InvocationTargetException) continue;
                if (c instanceof Resources.NotFoundException) { msg = c.getMessage(); break; }
            }
            if (msg == null) return;
            java.util.regex.Matcher mm = java.util.regex.Pattern.compile("#0x([0-9a-fA-F]+)").matcher(msg);
            if (!mm.find()) return;
            int id = (int) Long.parseLong(mm.group(1), 16);
            bout.line("B diag id=0x" + Integer.toHexString(id) + " pinned sdk=" + ResSdk.sdk);
            bout.line("B diag plugin res: name=" + safeName(pluginRes, id) + " value=" + tryValue(pluginRes, id));
            bout.line("B diag pctx.getResources(): " + pctx.getResources().getClass().getName() + " value=" + tryValue(pctx.getResources(), id));
            bout.line("B diag pctx.getApplicationContext().getResources(): value=" + tryValue(pctx.getApplicationContext().getResources(), id));
            bout.line("B diag sysui res: name=" + safeName(sysui.getResources(), id) + " value=" + tryValue(sysui.getResources(), id));
        } catch (Throwable x) { bout.line("B diag failed: " + x); }
    }

    private static String safeName(Resources r, int id) { try { return r.getResourceName(id); } catch (Throwable t) { return "NOT FOUND"; } }

    /** Plugin code that hits API-29 gaps on a background thread would kill SystemUI; skip those exceptions so the probe can go on and report. */
    static boolean swallowable(Thread t, Throwable e) {
        try {
            if (t == Looper.getMainLooper().getThread()) return false;
            String n = t.getName();
            if (n == null || n.equals("ConnectivityThread")) return false; // shared system thread: guarded per method instead
            for (Throwable c = e; c != null; c = c.getCause())
                for (StackTraceElement f : c.getStackTrace()) if (f.getClassName().startsWith("miui.systemui.")) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private static void guard(ClassLoader plugin, final Contract.Sink bout, final String cls, String method, Object... paramTypes) {
        try {
            Object[] a = new Object[paramTypes.length + 1];
            System.arraycopy(paramTypes, 0, a, 0, paramTypes.length);
            final String label = cls + "#" + method;
            a[paramTypes.length] = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.hasThrowable()) {
                            bout.line("GUARD swallowed in " + label + ": " + chain(param.getThrowable()));
                            param.setResult(null);
                        }
                    } catch (Throwable ignored) {}
                }
            };
            XposedHelpers.findAndHookMethod(cls, plugin, method, a);
            bout.line("guard ok: " + label);
        } catch (Throwable t) { bout.line("guard failed: " + cls + "#" + method + ": " + t); }
    }

    /** True if the throwable (or a cause) passed through plugin / miuix / MIUI-volume / MiPlay code. */
    private static boolean pluginFault(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause())
            for (StackTraceElement f : c.getStackTrace()) {
                String n = f.getClassName();
                if (n.startsWith("miui.systemui.") || n.startsWith("miuix.") || n.startsWith("miui.miuixbasewidget.") || n.startsWith("com.android.systemui.miui.")
                        || n.startsWith("com.android.systemui.MiPlay")) return true;
            }
        return false;
    }

    /**
     * Catch-all for the main thread: runs a nested Looper.loop() inside one message and swallows exceptions that came out of plugin code, so one
     * failing animation/idle callback does not take SystemUI down and the rest of the report (and render2/render3) can still be written.
     * Anything not from plugin code, or more than 300 of them, is rethrown. Disable with the file hypercc_nomainguard.
     */
    private static void installMainGuard(final Contract.Sink bout) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                bout.line("MAINGUARD nested main loop entered");
                int swallowed = 0;
                while (true) {
                    try { Looper.loop(); return; }
                    catch (Throwable t) {
                        boolean plugin = pluginFault(t);
                        if (!plugin || ++swallowed > 300) {
                            bout.line("MAINGUARD rethrow (" + (plugin ? "limit reached" : "not from plugin code") + "): " + chain(t));
                            if (t instanceof RuntimeException) throw (RuntimeException) t;
                            if (t instanceof Error) throw (Error) t;
                            throw new RuntimeException(t);
                        }
                        if (swallowed <= 25) bout.line("MAINGUARD swallowed #" + swallowed + ": " + chain(t));
                    }
                }
            }
        });
    }

    /** Idle handler queueIdle(): swallow the exception and return false (remove the handler). */
    private static void guardIdle(ClassLoader plugin, final Contract.Sink bout, final String cls) {
        try {
            XposedHelpers.findAndHookMethod(cls, plugin, "queueIdle", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.hasThrowable()) {
                            bout.line("GUARD idle swallowed in " + cls + "#queueIdle: " + chain(param.getThrowable()));
                            param.setResult(Boolean.FALSE);
                        }
                    } catch (Throwable ignored) {}
                }
            });
            bout.line("guard ok: " + cls + "#queueIdle");
        } catch (Throwable t) { bout.line("guard failed: " + cls + "#queueIdle: " + t); }
    }

    private static void installGuards(ClassLoader plugin, Contract.Sink bout) {
        // v0.16 log: Network.getNetId() does not exist on Android 10 (ConnectivityThread); unregisterReceiver of an unregistered receiver (PluginBg).
        guard(plugin, bout, "miui.systemui.controlcenter.policy.SecurityController$networkCallback$1", "onAvailable", "android.net.Network");
        // v0.39.3 log: the same callback also uses Network.getNetId() in onLost (ConnectivityThread, not covered by the onAvailable guard) and killed SystemUI.
        guard(plugin, bout, "miui.systemui.controlcenter.policy.SecurityController$networkCallback$1", "onLost", "android.net.Network");
        guard(plugin, bout, "miui.systemui.controlcenter.policy.SecurityController$networkCallback$1", "onCapabilitiesChanged", "android.net.Network", "android.net.NetworkCapabilities");
        guard(plugin, bout, "miui.systemui.controlcenter.policy.SecurityController$networkCallback$1", "onLinkPropertiesChanged", "android.net.Network", "android.net.LinkProperties");
        guard(plugin, bout, "miui.systemui.controlcenter.policy.SecurityController$networkCallback$1", "onLosing", "android.net.Network", int.class);
        guard(plugin, bout, "miui.systemui.broadcast.UserBroadcastDispatcher$RegisterReceiverRunnable", "run");
        // v0.25 log: secondary panels (media, volume) initialise from a MessageQueue idle handler on the main thread; an exception there kills SystemUI.
        guardIdle(plugin, bout, "miui.systemui.controlcenter.panel.secondary.volume.a");
        guardIdle(plugin, bout, "miui.systemui.controlcenter.panel.secondary.media.a");
        // v0.18 log: UserTrackerImpl.setUserIdInternal calls Context.createContextAsUser (API 30) -> NoSuchMethodError in the Dagger graph of the main panel.
        PluginPatches.install(plugin, bout);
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

    /** v0.31: plays the host's role for ControlCenterHeader.setLayoutParams(Consumer): passes the header height to the plugin (see PluginDependency.applyHeader). */
    private static String applyHeaderHeight(ClassLoader plugin, int px) {
        try {
            Class<?> c = plugin.loadClass("com.android.systemui.plugins.PluginDependency");
            return String.valueOf(c.getMethod("applyHeader", int.class).invoke(null, px));
        } catch (Throwable t) { return "FAILED: " + chain(t); }
    }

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
            if (m != null) { int i = m.indexOf('\n'); if (i >= 0) m = m.substring(0, i); if (m.length() > 700) m = m.substring(0, 700); }
            sb.append(depth == 0 ? "" : "\n      caused by ").append(t.getClass().getName()).append(": ").append(m);
            StackTraceElement[] st = t.getStackTrace();
            for (int i = 0; i < st.length && i < (depth == 0 ? 18 : 6); i++) sb.append("\n        at ").append(st[i]);
            t = t.getCause(); depth++;
        }
        return sb.toString();
    }
    /** Unfinished live starts recorded in the sentinel; 0 when missing, from another version or older than 10 minutes. */
    private static int strikes(File sentinel) {
        if (!sentinel.exists() || System.currentTimeMillis() - sentinel.lastModified() > 600000L) return 0;
        try {
            String[] part = readSmall(sentinel).trim().split(" ");
            if (!part[0].equals("v" + Probe.VERSION)) return 0;
            return part.length > 2 ? Integer.parseInt(part[2]) : 1;
        } catch (Throwable t) { return 1; }
    }

}
