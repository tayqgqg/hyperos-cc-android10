package com.android.systemui.plugins;

import android.util.Log;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.Set;

/**
 * Override of SystemUI's PluginDependency (same signature: get(Plugin, Class)). The real one only serves plugins registered with
 * SystemUI's own PluginManager ("does not depend on interface ..."); our manually created plugin instance is not.
 * Lookup order: SystemUI's Dependency.get(cls); else, for an interface, a no-op proxy that records every call (so onCreate can go on
 * and the report lists which methods of which host interface the plugin really needs); else IllegalStateException.
 * Every decision is appended to LOG; Stage4 reads it with dumpLog().
 */
public class PluginDependency {
    private static final String TAG = "HyperCC";
    private static final StringBuilder LOG = new StringBuilder();
    private static final Set<String> SEEN = new HashSet<String>();

    public static synchronized String dumpLog() {
        String s = LOG.toString();
        LOG.setLength(0);
        return s;
    }

    private static synchronized void log(String s) {
        Log.i(TAG, s);
        if (LOG.length() < 30000) LOG.append(s).append('\n');
    }

    private static synchronized boolean firstTime(String key) { return SEEN.add(key); }

    private static String root(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    @SuppressWarnings("unchecked")
    public static <T> T get(Plugin p, Class<T> cls) {
        ClassLoader host = PluginDependency.class.getClassLoader().getParent();
        Object o = null;
        String how;
        try {
            Class<?> d = Class.forName("com.android.systemui.Dependency", true, host);
            o = d.getMethod("get", Class.class).invoke(null, cls);
            how = o == null ? "Dependency.get returned null" : "Dependency.get -> " + o.getClass().getName();
        } catch (Throwable t) {
            how = "Dependency.get failed (" + root(t) + ")";
        }
        if (o == null) {
            if (cls.isInterface()) { o = proxy(cls); how += "; using no-op proxy"; }
            else {
                log("DEP " + cls.getName() + " <- " + how + "; not an interface, throwing");
                throw new IllegalStateException("HyperCC: no provider for " + cls.getName() + " (" + how + ")");
            }
        }
        log("DEP " + cls.getName() + " <- " + how);
        return (T) o;
    }

    private static Object proxy(final Class<?> c) {
        ClassLoader cl = c.getClassLoader();
        if (cl == null) cl = PluginDependency.class.getClassLoader();
        return Proxy.newProxyInstance(cl, new Class<?>[] { c }, new InvocationHandler() {
            @Override public Object invoke(Object self, Method m, Object[] args) {
                if (m.getDeclaringClass() == Object.class) {
                    String n = m.getName();
                    if (n.equals("hashCode")) return System.identityHashCode(self);
                    if (n.equals("equals")) return self == args[0];
                    return "NoopProxy(" + c.getName() + ")";
                }
                String key = c.getName() + "." + m.getName() + m.getParameterTypes().length;
                if (firstTime(key)) log("CALL " + c.getSimpleName() + "." + m.getName() + " (" + m.getParameterTypes().length + " args) -> " + m.getReturnType().getSimpleName() + " default");
                return defaultFor(m.getReturnType());
            }
        });
    }

    private static Object defaultFor(Class<?> t) {
        if (!t.isPrimitive() || t == void.class) return null;
        if (t == boolean.class) return Boolean.FALSE;
        if (t == int.class) return Integer.valueOf(0);
        if (t == long.class) return Long.valueOf(0L);
        if (t == float.class) return Float.valueOf(0f);
        if (t == double.class) return Double.valueOf(0d);
        if (t == short.class) return Short.valueOf((short) 0);
        if (t == byte.class) return Byte.valueOf((byte) 0);
        return Character.valueOf('\0');
    }
}
