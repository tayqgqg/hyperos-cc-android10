package id.hyperoscc.probe;

import dalvik.system.PathClassLoader;

/**
 * Plugin class loader that prefers the plugin's own copy of a class over the host's. The plugin bundles libraries
 * (miuix, androidx, ...) that SystemUI of MIUI 12 also ships in an older version; parent-first loading picked the old
 * host copy (NoSuchMethodError miuix.core.util.SystemProperties.getInt). Classes the plugin does not define,
 * and platform / host-contract packages, still come from the parent.
 */
final class ChildFirstLoader extends PathClassLoader {
    private static final String[] PARENT_FIRST = {
        "java.", "javax.", "android.", "dalvik.", "libcore.", "sun.", "org.w3c.", "org.xml.", "org.json.", "org.apache.http.",
        "com.android.systemui.plugins."
    };

    ChildFirstLoader(String dexPath, ClassLoader parent) { super(dexPath, null, parent); }

    private static boolean parentFirst(String name) {
        for (String p : PARENT_FIRST) if (name.startsWith(p)) return true;
        return false;
    }

    @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        Class<?> c = findLoadedClass(name);
        if (c == null && !parentFirst(name)) {
            try { c = findClass(name); } catch (ClassNotFoundException ignored) {}
        }
        if (c == null) return super.loadClass(name, resolve);
        if (resolve) resolveClass(c);
        return c;
    }
}
