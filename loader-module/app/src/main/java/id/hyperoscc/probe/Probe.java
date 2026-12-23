package id.hyperoscc.probe;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import dalvik.system.DexFile;
import dalvik.system.PathClassLoader;
import de.robv.android.xposed.XposedBridge;
import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads the unmodified HyperOS plugin into SystemUI's process and reports what fails to resolve.
 * Pass 1: plugin loader parented directly to SystemUI (baseline).
 * Pass 2: plugin loader parented to a loader that also exposes our generated host interfaces (module APK).
 * Never throws.
 */
final class Probe {
    static final String TAG = "HyperCC";
    static final String VERSION = "0.59.11";
    static final int KEEP_REPORTS = 20;
    static final String MODULE_PKG = "id.hyperoscc.probe";
    static final String[] PLUGIN_PATHS = {
        "/data/user_de/0/com.android.systemui/files/hcc/plugin.apk",
        "/system/etc/hyperos_cc/MIUISystemUIPlugin.apk",
        "/sdcard/Download/MIUISystemUIPlugin.apk",
        "/data/local/tmp/MIUISystemUIPlugin.apk"
    };
    static final String P = "com.android.systemui.plugins.miui.";
    static final String[] HOST_IFACES = {
        P + "controlcenter.ControlCenterPlugin", P + "controlcenter.ControlCenterContent",
        P + "controlcenter.ControlCenterHeader", P + "controlcenter.ControlCenterSecondary",
        P + "controlcenter.BrightnessControllerBase", P + "controlcenter.ToggleSliderBase",
        P + "dump.Dumpable", P + "dump.PluginDumpManager", P + "qs.MiuiQSHost", P + "qs.MiuiQSTile",
        P + "settings.IUserTracker", P + "settings.SuperSaveModeController",
        P + "shade.PanelExpandController", P + "shade.ShadeHeader", P + "shade.ShadeHeaderController",
        P + "shade.ShadeSwitchController", P + "statusbar.MiuiSecurityController"
    };
    /** Framework classes the plugin references but does not define (tools/fwrefs.py summary). */
    static final String[] FW_REFS = {
        "com.miui.misight.MiEvent", "com.miui.misight.MiSight", "com.xiaomi.mimotion.MimotionUtils",
        "miui.app.IFreeformCallback$Stub", "miui.app.MiuiFreeFormManager$MiuiFreeFormStackInfo", "miui.app.MiuiFreeFormManager",
        "miui.content.pm.IPreloadedAppManager$Stub", "miui.content.pm.IPreloadedAppManager",
        "miui.content.res.IconCustomizer", "miui.content.res.ThemeNativeUtils", "miui.content.res.ThemeResources", "miui.content.res.ThemeResourcesSystem",
        "miui.io.IoUtils", "miui.os.Build", "miui.security.SecurityManager", "miui.securityspace.CrossUserUtils",
        "miui.telephony.TelephonyManager", "miui.telephony.TelephonyManagerEx",
        "miui.util.DeviceLevel", "miui.util.HapticFeedbackUtil", "miui.util.HashUtils", "miui.util.NotificationFilterHelper",
        "miui.util.ReflectionUtils", "miui.util.TypefaceUtils"
    };
    static final String ENTRY = "miui.systemui.controlcenter.MiuiControlCenter";
    static final String CC_PREFIX = "miui.systemui.controlcenter.";
    static final Pattern CLS = Pattern.compile("L([A-Za-z0-9_/$]+);|([A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_$]+)+)");

    private static final String RUN_STAMP = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date());
    private final StringBuilder out = new StringBuilder();
    private volatile long lastLog = System.currentTimeMillis();
    private volatile boolean finished;
    private volatile boolean reportAnnounced;

    static void run(Context ctx, ClassLoader host) { new Probe().go(ctx, host); }

    private synchronized void line(String s) {
        lastLog = System.currentTimeMillis();
        out.append(s).append('\n');
        if (out.length() > 600000) out.delete(100000, 300000); // keep the start and the newest lines
        Log.i(TAG, s);
        try { XposedBridge.log("HyperCC| " + s); } catch (Throwable ignored) {}
    }

    /** If the probe thread goes quiet for 6 s, log where it is stuck (and what the main thread is doing), then keep watching. */
    private void startWatchdog(final Thread target, final Context ctx) {
        Thread w = new Thread(new Runnable() {
            @Override public void run() {
                int dumps = 0;
                while (!finished && dumps < 3) {
                    try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                    if (finished || System.currentTimeMillis() - lastLog < 6000) continue;
                    dumps++;
                    line("WATCHDOG: probe thread quiet for " + (System.currentTimeMillis() - lastLog) / 1000 + "s, state=" + target.getState());
                    dumpStack("probe", target);
                    dumpStack("main", android.os.Looper.getMainLooper().getThread());
                    write(ctx);
                }
            }
        }, "hypercc-watchdog");
        w.setDaemon(true);
        w.start();
    }

    private void dumpStack(String label, Thread t) {
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < st.length && i < 14; i++) line("  " + label + " stack: " + st[i]);
    }

    private void go(Context ctx, ClassLoader host) {
        startWatchdog(Thread.currentThread(), ctx);
        try {
            line("=== HyperCC probe stage 4 (v" + VERSION + ") run=" + RUN_STAMP + " ===");
            line("uid=" + android.os.Process.myUid() + " device=" + Build.MODEL + " sdk=" + Build.VERSION.SDK_INT + " inc=" + Build.VERSION.INCREMENTAL);

            String path = null;
            for (String p : PLUGIN_PATHS) {
                File f = new File(p);
                line("plugin " + p + " exists=" + f.exists() + " readable=" + f.canRead());
                if (path == null && f.exists() && f.canRead()) path = p;
            }
            if (path == null) { line("NO READABLE PLUGIN APK"); return; }

            List<String> names = new ArrayList<String>();
            try {
                DexFile df = new DexFile(path);
                Enumeration<String> e = df.entries();
                while (e.hasMoreElements()) { String n = e.nextElement(); if (n.startsWith(CC_PREFIX)) names.add(n); }
                df.close();
            } catch (Throwable t) { line("dex enumeration failed: " + brief(t)); }
            line("control-center classes in plugin: " + names.size());

            // ---- pass 1: baseline ----
            final boolean liveMode = new File(ctx.getFilesDir(), "hypercc_live").exists();
            if (!liveMode) {
                line("##### PASS 1: plugin -> SystemUI only #####");
                hostIfaces("pass1", host);
                pass(new PathClassLoader(path, null, host), names, 12);
            } else line("pass 1 skipped (live mode)");

            // ---- pass 2: with generated host interfaces ----
            line("##### PASS 2: plugin -> bridge(module APK) -> SystemUI #####");
            ClassLoader bridge;
            OverrideLoader over;
            try {
                // APK build: the module is extracted by hcc.Loader, it is not an installed package
                String moduleApk = "/data/user_de/0/com.android.systemui/files/hcc/module.apk";
                line("module apk: " + moduleApk);
                PathClassLoader moduleLoader = new PathClassLoader(moduleApk, host);
                over = new OverrideLoader(moduleApk, host, moduleLoader);
                bridge = over;
                try { over.loadClass("com.android.systemui.plugins.PluginDependency").getField("tileLoader").set(null, over); }
                catch (Throwable t) { line("tile wrapper setup failed: " + brief(t)); }
            } catch (Throwable t) { line("cannot build bridge loader: " + brief(t)); return; }
            hostIfaces("pass2", bridge);
            line("plugin loader: child-first (plugin's own bundled libraries win over SystemUI's)");
            PathClassLoader pcl2 = new ChildFirstLoader(path, bridge);
            pass(pcl2, names, 25);
            // v0.39.70: card (wide) tiles fail to link; record the types involved so the right override can be written
            dumpType("bridge", bridge, "com.android.systemui.plugins.miui.qs.MiuiQSTile");
            dumpType("plugin", pcl2, "miui.systemui.controlcenter.xd.XdCaffeineTile");
            try {
                Class<?> c = pcl2.loadClass(ENTRY);
                line("ENTRY loaded: " + c.getName() + " super=" + c.getSuperclass().getName());
                StringBuilder sb = new StringBuilder();
                for (Class<?> i : c.getInterfaces()) sb.append(i.getName()).append(' ');
                line("ENTRY interfaces: " + sb);
                line("ENTRY declared methods: " + c.getDeclaredMethods().length);
            } catch (Throwable t) { line("ENTRY FAILED: " + brief(t)); }
            // Which referenced MIUI framework classes exist on this device? (host loader = SystemUI -> boot/framework). Our shims are not visible here.
            int missingFw = 0;
            for (String n : FW_REFS) {
                boolean present = exists(n, host);
                if (!present) missingFw++;
                line("FW " + (present ? "present " : "MISSING ") + n);
            }
            line("FW missing: " + missingFw + "/" + FW_REFS.length);
            new FwCheck(new Contract.Sink() {
                @Override public void line(String s) { Probe.this.line(s); }
            }).run(host);
            // Overrides: framework classes that exist but lack members. Check the module's replacements against the plugin's references.
            new FwCheck(new Contract.Sink() {
                @Override public void line(String s) { Probe.this.line(s); }
            }, "FWO").run(over, over.names());
            final Context fctx = ctx;
            boolean wantCreate = liveMode || new File(ctx.getFilesDir(), "hypercc_oncreate").exists() || new File("/sdcard/Download/hypercc_oncreate").exists();
            if (!wantCreate) {
                new Contract(new Contract.Sink() {
                    @Override public void line(String s) { Probe.this.line(s); }
                }).run(pcl2, bridge, names, HOST_IFACES, ENTRY);
            } else {
                line("stage 3 scan skipped (part B requested; contract already recorded)");
            }
            line("part B marker present=" + wantCreate);
            new Stage4(new Contract.Sink() {
                @Override public void line(String s) { Probe.this.line(s); }
            }, new Runnable() { @Override public void run() { write(fctx); } }).run(ctx, pcl2, path, ENTRY, wantCreate, ctx.getFilesDir());
        } catch (Throwable t) {
            line("probe crashed: " + Log.getStackTraceString(t));
        } finally {
            finished = true;
            line("=== end ===");
            write(ctx);
        }
    }

    private void dumpType(String tag, ClassLoader cl, String name) {
        try {
            Class<?> c = Class.forName(name, false, cl);
            for (int depth = 0; c != null && c != Object.class && depth < 6; depth++) {
                line("TYPE " + tag + " " + c.getName() + " loader=" + loaderName(c));
                for (Class<?> i : c.getInterfaces()) {
                    line("TYPE   implements " + i.getName() + " loader=" + loaderName(i));
                    for (Class<?> j : i.getInterfaces()) line("TYPE     extends " + j.getName() + " loader=" + loaderName(j));
                }
                if (c.isInterface()) for (java.lang.reflect.Method m : c.getDeclaredMethods()) line("TYPE   " + m.toGenericString());
                c = c.getSuperclass();
            }
        } catch (Throwable t) { line("TYPE " + name + " FAILED: " + Stage4.chain(t)); }
    }

    private static String loaderName(Class<?> c) {
        ClassLoader l = c.getClassLoader();
        return l == null ? "boot" : l.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(l));
    }

    private void hostIfaces(String tag, ClassLoader cl) {
        int present = 0; StringBuilder missing = new StringBuilder();
        for (String n : HOST_IFACES) { if (exists(n, cl)) present++; else missing.append(n.substring(P.length())).append(' '); }
        line(tag + " host interfaces visible: " + present + "/" + HOST_IFACES.length + (missing.length() > 0 ? "  missing: " + missing : ""));
    }

    private void pass(ClassLoader pcl, List<String> names, int topN) {
        int ok = 0, fail = 0;
        Map<String, Integer> reasons = new HashMap<String, Integer>();
        TreeSet<String> missing = new TreeSet<String>();
        for (String n : names) {
            try {
                Class<?> c = pcl.loadClass(n);
                c.getDeclaredFields(); c.getDeclaredMethods(); c.getDeclaredConstructors();
                ok++;
            } catch (Throwable t) {
                fail++;
                String key = t.getClass().getSimpleName() + ": " + first(t.getMessage());
                Integer old = reasons.get(key);
                reasons.put(key, old == null ? 1 : old + 1);
                collectMissing(t.getMessage(), missing);
            }
        }
        line("loaded OK: " + ok + "  failed: " + fail + "  (of " + names.size() + ")");
        List<Map.Entry<String, Integer>> es = new ArrayList<Map.Entry<String, Integer>>(reasons.entrySet());
        Collections.sort(es, new Comparator<Map.Entry<String, Integer>>() {
            @Override public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); }
        });
        for (int i = 0; i < es.size() && i < topN; i++) line("  " + es.get(i).getValue() + "x " + es.get(i).getKey());
        line("  external classes still missing (" + missing.size() + "): " + missing);
    }

    private static boolean exists(String n, ClassLoader cl) {
        try { Class.forName(n, false, cl); return true; } catch (Throwable t) { return false; }
    }

    /** Only names outside the plugin itself: host/framework classes are what we can still provide. */
    private static void collectMissing(String msg, TreeSet<String> sink) {
        if (msg == null) return;
        Matcher m = CLS.matcher(msg);
        while (m.find()) {
            String s = m.group(1) != null ? m.group(1).replace('/', '.') : m.group(2);
            if (s == null || s.startsWith("miui.systemui.")) continue;
            if (s.startsWith("com.android.") || s.startsWith("android.") || s.startsWith("miui.") || s.startsWith("com.miui.")) sink.add(s);
        }
    }

    private static String first(String s) {
        if (s == null) return "null";
        int i = s.indexOf('\n');
        s = i < 0 ? s : s.substring(0, i);
        return s.length() > 160 ? s.substring(0, 160) : s;
    }

    private static String brief(Throwable t) { return t.getClass().getName() + ": " + first(t.getMessage()); }

    /** Each run gets its own file (hypercc_probe_<stamp>.txt); hypercc_probe.txt is always a copy of the latest. Keeps the newest KEEP_REPORTS. */
    private synchronized String snapshot() { return out.toString(); }

    private synchronized void write(Context ctx) {
        File dir = ctx.getFilesDir();
        // v0.25: SystemUI restarted after the part B crash and the next (skipped) run overwrote hypercc_probe.txt. A run without part B now writes hypercc_probe_noB.txt.
        final String snap = snapshot();
        boolean hasB = snap.contains("part B: onCreate on main thread");
        File[] targets = { new File(dir, "hypercc_probe_" + RUN_STAMP + ".txt"), new File(dir, hasB ? "hypercc_probe.txt" : "hypercc_probe_noB.txt") };
        for (File t : targets) {
            try { FileWriter w = new FileWriter(t); w.write(snap); w.close(); }
            catch (Throwable e) { Log.w(TAG, "cannot write " + t + ": " + e); }
        }
        if (finished) {
            try {
                File[] all = dir.listFiles(new java.io.FilenameFilter() {
                    @Override public boolean accept(File d, String n) { return n.startsWith("hypercc_probe_") && n.endsWith(".txt"); }
                });
                if (all != null && all.length > KEEP_REPORTS) {
                    java.util.Arrays.sort(all, new Comparator<File>() {
                        @Override public int compare(File a, File b) { return a.getName().compareTo(b.getName()); }
                    });
                    for (int i = 0; i < all.length - KEEP_REPORTS; i++) all[i].delete();
                }
            } catch (Throwable ignored) {}
            if (!reportAnnounced) { reportAnnounced = true; line("report written: " + targets[0] + " (latest copy: " + targets[1].getName() + ")"); }
        }
    }
}
