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
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads the unmodified HyperOS plugin into SystemUI's process and reports what fails to resolve. Never throws. */
final class Probe {
    static final String TAG = "HyperCC";
    static final String[] PLUGIN_PATHS = {
        "/system/etc/hyperos_cc/MIUISystemUIPlugin.apk",
        "/sdcard/Download/MIUISystemUIPlugin.apk",
        "/storage/emulated/0/Download/MIUISystemUIPlugin.apk",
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

    static void run(Context ctx, ClassLoader host) {
        new Probe().go(ctx, host);
    }

    private void line(String s) {
        out.append(s).append('\n');
        Log.i(TAG, s);
        try { XposedBridge.log("HyperCC| " + s); } catch (Throwable ignored) {}
    }

    private void go(Context ctx, ClassLoader host) {
        try {
            line("=== HyperCC probe stage 1 (v0.2) ===");
            line("uid=" + android.os.Process.myUid() + " pid=" + android.os.Process.myPid());
            line("device=" + Build.MODEL + " sdk=" + Build.VERSION.SDK_INT + " incremental=" + Build.VERSION.INCREMENTAL);

            int present = 0;
            line("-- host interfaces (need to exist in SystemUI) --");
            for (String n : HOST_IFACES) {
                boolean ok = exists(n, host);
                if (ok) present++;
                line((ok ? "PRESENT " : "MISSING ") + n);
            }
            line("host interfaces present: " + present + "/" + HOST_IFACES.length);

            String path = null;
            for (String p : PLUGIN_PATHS) {
                File f = new File(p);
                line("plugin candidate " + p + " exists=" + f.exists() + " readable=" + f.canRead() + " size=" + f.length());
                if (path == null && f.exists() && f.canRead()) path = p;
            }
            if (path == null) { line("NO READABLE PLUGIN APK. Install the payload module first."); return; }

            PathClassLoader pcl = new PathClassLoader(path, null, host);
            try {
                Class<?> c = pcl.loadClass(ENTRY);
                line("entry class loaded: " + c.getName() + " super=" + c.getSuperclass());
                tryReport("entry.getInterfaces", c);
            } catch (Throwable t) {
                line("entry class FAILED: " + brief(t));
            }

            List<String> names = new ArrayList<String>();
            try {
                DexFile df = new DexFile(path);
                Enumeration<String> e = df.entries();
                while (e.hasMoreElements()) {
                    String n = e.nextElement();
                    if (n.startsWith(CC_PREFIX)) names.add(n);
                }
                df.close();
            } catch (Throwable t) {
                line("dex enumeration failed: " + brief(t));
            }
            line("control-center classes found in plugin dex: " + names.size());

            int ok = 0, fail = 0;
            Map<String, Integer> reasons = new HashMap<String, Integer>();
            TreeSet<String> missing = new TreeSet<String>();
            for (String n : names) {
                try {
                    Class<?> c = pcl.loadClass(n);
                    c.getDeclaredFields();
                    c.getDeclaredMethods();
                    c.getDeclaredConstructors();
                    ok++;
                } catch (Throwable t) {
                    fail++;
                    String key = t.getClass().getSimpleName() + ": " + first(t.getMessage());
                    Integer old = reasons.get(key);
                    reasons.put(key, old == null ? 1 : old + 1);
                    collectMissing(t.getMessage(), missing);
                }
            }
            line("loaded OK: " + ok + "  failed: " + fail);
            List<Map.Entry<String, Integer>> es = new ArrayList<Map.Entry<String, Integer>>(reasons.entrySet());
            Collections.sort(es, new java.util.Comparator<Map.Entry<String, Integer>>() {
                @Override public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); }
            });
            line("-- top failure reasons --");
            for (int i = 0; i < es.size() && i < 40; i++) line(es.get(i).getValue() + "x " + es.get(i).getKey());
            line("-- distinct missing classes (" + missing.size() + ") --");
            int k = 0;
            for (String m : missing) { if (k++ >= 200) break; line("  " + m); }
        } catch (Throwable t) {
            line("probe crashed: " + Log.getStackTraceString(t));
        } finally {
            line("=== end ===");
            write(ctx);
        }
    }

    private void tryReport(String what, Class<?> c) {
        try {
            StringBuilder sb = new StringBuilder();
            for (Class<?> i : c.getInterfaces()) sb.append(i.getName()).append(' ');
            line(what + ": " + sb);
        } catch (Throwable t) {
            line(what + " FAILED: " + brief(t));
        }
    }

    private static boolean exists(String n, ClassLoader cl) {
        try { Class.forName(n, false, cl); return true; } catch (Throwable t) { return false; }
    }

    private static void collectMissing(String msg, TreeSet<String> sink) {
        if (msg == null) return;
        Matcher m = CLS.matcher(msg);
        while (m.find()) {
            String s = m.group(1) != null ? m.group(1).replace('/', '.') : m.group(2);
            if (s != null && (s.startsWith("com.android.") || s.startsWith("android.") || s.startsWith("miui.") || s.startsWith("com.miui."))) sink.add(s);
        }
    }

    private static String first(String s) {
        if (s == null) return "null";
        int i = s.indexOf('\n');
        s = i < 0 ? s : s.substring(0, i);
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static String brief(Throwable t) { return t.getClass().getName() + ": " + first(t.getMessage()); }

    private void write(Context ctx) {
        String[] targets = { new File(ctx.getFilesDir(), "hypercc_probe.txt").getPath(), "/data/local/tmp/hypercc_probe.txt" };
        for (String t : targets) {
            try { FileWriter w = new FileWriter(t); w.write(out.toString()); w.close(); line("report written: " + t); }
            catch (Throwable e) { Log.w(TAG, "cannot write " + t + ": " + e); }
        }
    }
}
