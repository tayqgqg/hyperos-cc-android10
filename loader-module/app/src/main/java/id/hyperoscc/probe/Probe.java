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
    static final String MODULE_PKG = "id.hyperoscc.probe";
    static final String[] PLUGIN_PATHS = {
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
    static final String ENTRY = "miui.systemui.controlcenter.MiuiControlCenter";
    static final String CC_PREFIX = "miui.systemui.controlcenter.";
    static final Pattern CLS = Pattern.compile("L([A-Za-z0-9_/$]+);|([A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_$]+)+)");

    private final StringBuilder out = new StringBuilder();

    static void run(Context ctx, ClassLoader host) { new Probe().go(ctx, host); }

    private void line(String s) {
        out.append(s).append('\n');
        Log.i(TAG, s);
        try { XposedBridge.log("HyperCC| " + s); } catch (Throwable ignored) {}
    }

    private void go(Context ctx, ClassLoader host) {
        try {
            line("=== HyperCC probe stage 4 (v0.5) ===");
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
            line("##### PASS 1: plugin -> SystemUI only #####");
            hostIfaces("pass1", host);
            pass(new PathClassLoader(path, null, host), names, 12);

            // ---- pass 2: with generated host interfaces ----
            line("##### PASS 2: plugin -> bridge(module APK) -> SystemUI #####");
            ClassLoader bridge;
            try {
                String moduleApk = ctx.getPackageManager().getApplicationInfo(MODULE_PKG, 0).sourceDir;
                line("module apk: " + moduleApk);
                bridge = new PathClassLoader(moduleApk, host);
            } catch (Throwable t) { line("cannot build bridge loader: " + brief(t)); return; }
            hostIfaces("pass2", bridge);
            PathClassLoader pcl2 = new PathClassLoader(path, null, bridge);
            pass(pcl2, names, 25);
            try {
                Class<?> c = pcl2.loadClass(ENTRY);
                line("ENTRY loaded: " + c.getName() + " super=" + c.getSuperclass().getName());
                StringBuilder sb = new StringBuilder();
                for (Class<?> i : c.getInterfaces()) sb.append(i.getName()).append(' ');
                line("ENTRY interfaces: " + sb);
                line("ENTRY declared methods: " + c.getDeclaredMethods().length);
            } catch (Throwable t) { line("ENTRY FAILED: " + brief(t)); }
            new Contract(new Contract.Sink() {
                @Override public void line(String s) { Probe.this.line(s); }
            }).run(pcl2, bridge, names, HOST_IFACES, ENTRY);
            final Context fctx = ctx;
            boolean wantCreate = new File(ctx.getFilesDir(), "hypercc_oncreate").exists() || new File("/sdcard/Download/hypercc_oncreate").exists();
            line("part B marker present=" + wantCreate);
            new Stage4(new Contract.Sink() {
                @Override public void line(String s) { Probe.this.line(s); }
            }, new Runnable() { @Override public void run() { write(fctx); } }).run(ctx, pcl2, path, ENTRY, wantCreate, ctx.getFilesDir());
        } catch (Throwable t) {
            line("probe crashed: " + Log.getStackTraceString(t));
        } finally {
            line("=== end ===");
            write(ctx);
        }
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

    private void write(Context ctx) {
        String[] targets = { new File(ctx.getFilesDir(), "hypercc_probe.txt").getPath() };
        for (String t : targets) {
            try { FileWriter w = new FileWriter(t); w.write(out.toString()); w.close(); line("report written: " + t); }
            catch (Throwable e) { Log.w(TAG, "cannot write " + t + ": " + e); }
        }
    }
}
