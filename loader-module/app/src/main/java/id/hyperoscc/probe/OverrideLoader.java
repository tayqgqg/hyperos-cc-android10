package id.hyperoscc.probe;

import dalvik.system.PathClassLoader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Child-first for a fixed set of class names: those come from the module APK even when the framework has a class of the
 * same name (used for framework classes that exist on MIUI 12 but lack members the plugin needs). Everything else goes to {@code next}.
 * Holder's parent is the host loader so shim code can still reach the real framework class and android.* classes.
 */
final class OverrideLoader extends ClassLoader {
    static final String[] NAMES = { "miui.util.HapticFeedbackUtil", "miui.util.TypefaceUtils", "com.android.systemui.plugins.PluginDependency",
        "com.android.systemui.plugins.qs.QSTile",
        "com.android.systemui.plugins.miui.qs.MiuiQSTile",
        "com.android.systemui.plugins.qs.QSTile$Callback", "com.android.systemui.plugins.qs.QSTile$State",
        "com.android.systemui.plugins.qs.QSTile$BooleanState",
        "com.android.systemui.plugins.qs.QSTile$RestrictState", "com.android.systemui.plugins.qs.QSTile$TrafficState" };

    private static final class Holder extends PathClassLoader {
        OverrideLoader owner;
        Holder(String path, ClassLoader parent) { super(path, parent); }
        @Override protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            if (owner != null && owner.names.contains(n)) return owner.loadClass(n, resolve);
            return super.loadClass(n, resolve);
        }
        Class<?> own(String n) throws ClassNotFoundException { return findClass(n); }
    }

    private final ClassLoader next;
    private final Holder holder;
    private final Set<String> names = new HashSet<String>();
    private final Map<String, Class<?>> cache = new HashMap<String, Class<?>>();

    OverrideLoader(String moduleApk, ClassLoader host, ClassLoader next) {
        super(next);
        this.next = next;
        this.holder = new Holder(moduleApk, host);
        for (String n : NAMES) names.add(n);
        holder.owner = this;
    }

    Set<String> names() { return names; }

    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (names.contains(name)) {
            synchronized (cache) {
                Class<?> c = cache.get(name);
                if (c == null) { c = holder.own(name); cache.put(name, c); }
                return c;
            }
        }
        return next.loadClass(name);
    }
}
