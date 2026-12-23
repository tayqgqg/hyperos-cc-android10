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

    /**
     * Host objects the plugin must not talk to. v0.39 log: the plugin registered its VolumeDialogController$Callbacks with the real
     * VolumeDialogControllerImpl; the host then called callback methods the plugin's callback does not implement (AbstractMethodError,
     * onVolumeChanged(int,boolean) / onShowRequested(int,boolean,int)) on SystemUI's main thread and SystemUI died.
     */
    private static final java.util.Set<String> ISOLATED = new java.util.HashSet<String>(java.util.Arrays.asList(
        "com.android.systemui.plugins.VolumeDialogController"));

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
        if (o != null && ISOLATED.contains(cls.getName())) {
            how += "; ISOLATED, using no-op proxy instead";
            o = proxy(cls);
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
        if (c.getName().endsWith(".qs.MiuiQSHost")) {
            try { return qsHostBridge(c); } catch (Throwable t) { log("QSHOST bridge construction failed, using no-op proxy: " + root(t)); }
        }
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
                if (c.getSimpleName().equals("ControlCenterHeader") && m.getName().equals("setLayoutParams") && args != null && args.length == 1) {
                    // v0.31: the plugin hands the host a Consumer<FrameLayout.LayoutParams>; the real host calls it with the header's layout params,
                    // whose height becomes the first list Space (HeaderSpaceController.updateHeight). Without it the plugin keeps its (-1,-1) default.
                    headerConsumer = args[0];
                    log("HEADER consumer captured: " + (args[0] == null ? "null" : args[0].getClass().getName()));
                    // v0.33: v0.32 showed the grid layout manager caches item tops computed while the Space was still MATCH_PARENT (2047), and no
                    // relayout strategy refreshed them. Apply the header height right now, before the first layout pass can fill that cache.
                    if (args[0] != null) log("HEADER early apply: " + applyHeader(HEADER_PX));
                }
                if (firstTime(key)) log("CALL " + c.getSimpleName() + "." + m.getName() + " (" + m.getParameterTypes().length + " args) -> " + m.getReturnType().getSimpleName() + " default");
                return defaultFor(m.getReturnType(), key);
            }
        });
    }


    // ---------------------------------------------------------------- v0.39: MiuiQSHost -> SystemUI's own QSTileHost

    private static Object realQsHost;
    private static boolean qsHostSearched;

    private static final String QSTILEHOST = "com.android.systemui.qs.QSTileHost";

    /** Looks for a non-null field typed QSTileHost on o, then (depth > 0) inside o's non-primitive field values. */
    private static Object scanForHost(Object o, int depth, java.util.Set<Object> seen) {
        if (o == null || !seen.add(o)) return null;
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                if (f.getType().isPrimitive() || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v == null) continue;
                    if (f.getType().getName().equals(QSTILEHOST)) { log("QSHOST found QSTileHost via " + o.getClass().getName() + "." + f.getName()); return v; }
                    if (depth > 0 && v.getClass().getName().startsWith("com.android.systemui.")) {
                        Object r = scanForHost(v, depth - 1, seen);
                        if (r != null) return r;
                    }
                } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    private static Object invokeAny(Object target, String name, Class<?> argType, Object arg) throws Exception {
        for (Class<?> k = target.getClass(); k != null; k = k.getSuperclass()) {
            try {
                Method m = argType == null ? k.getDeclaredMethod(name) : k.getDeclaredMethod(name, argType);
                m.setAccessible(true);
                return argType == null ? m.invoke(target) : m.invoke(target, arg);
            } catch (NoSuchMethodException ignored) { }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name);
    }

    private static Object hostFromTuner(ClassLoader host) throws Exception {
        Object tuner = Class.forName("com.android.systemui.Dependency", true, host).getMethod("get", Class.class)
                .invoke(null, Class.forName("com.android.systemui.tuner.TunerService", false, host));
        for (Class<?> k = tuner.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                f.setAccessible(true);
                Object map = f.get(tuner);
                if (!(map instanceof java.util.Map)) continue;
                for (Object set : ((java.util.Map<?, ?>) map).values()) {
                    if (!(set instanceof java.util.Collection)) continue;
                    for (Object o : ((java.util.Collection<?>) set).toArray()) {
                        for (Class<?> c = o == null ? null : o.getClass(); c != null; c = c.getSuperclass()) {
                            if (c.getName().equals(QSTILEHOST)) return o;
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Finds SystemUI's own QSTileHost. v0.39 log: Application.getComponent(Class) is not a public method on this host, so use declared
     * methods up the hierarchy, then Dependency.get, then the SystemUI service array. Null when not (yet) available.
     */
    private static synchronized Object findQsHost() {
        if (realQsHost != null) return realQsHost;
        StringBuilder why = new StringBuilder();
        try {
            ClassLoader host = PluginDependency.class.getClassLoader().getParent();
            Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            Class<?> sb = Class.forName("com.android.systemui.statusbar.phone.StatusBar", false, host);
            java.util.Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
            java.util.List<Object> roots = new java.util.ArrayList<Object>();
            try { Object r = invokeAny(app, "getComponent", Class.class, sb); if (r != null) roots.add(r); else why.append(" getComponent=null;"); }
            catch (Throwable t) { why.append(" getComponent:").append(root(t)).append(';'); }
            try { Object r = Class.forName("com.android.systemui.Dependency", true, host).getMethod("get", Class.class).invoke(null, sb); if (r != null) roots.add(r); }
            catch (Throwable t) { why.append(" Dependency(StatusBar):").append(root(t)).append(';'); }
            try {
                Object svc = invokeAny(app, "getServices", null, null);
                if (svc instanceof Object[]) for (Object x : (Object[]) svc) if (x != null && sb.isInstance(x)) roots.add(x);
            } catch (Throwable t) { why.append(" getServices:").append(root(t)).append(';'); }
            // v0.39.7: QSTileHost registers itself as a Tunable ("sysui_qs_tiles"), so TunerService holds a reference.
            try {
                Object t = hostFromTuner(host);
                if (t != null) { realQsHost = t; log("QSHOST QSTileHost via TunerService = " + t.getClass().getName()); return t; }
                why.append(" tuner:not-found;");
            } catch (Throwable t) { why.append(" tuner:").append(root(t)).append(';'); }
            for (Object r : roots) {
                Object v = scanForHost(r, 2, seen);
                if (v != null) { realQsHost = v; log("QSHOST QSTileHost = " + v.getClass().getName()); return v; }
            }
            if (!qsHostSearched) log("QSHOST no QSTileHost found; roots=" + roots.size() + why);
        } catch (Throwable t) { if (!qsHostSearched) log("QSHOST lookup failed: " + root(t)); }
        qsHostSearched = true;
        return null;
    }

    private static final java.util.Map<Object, Object> QS_CB = new java.util.IdentityHashMap<Object, Object>();

    private static Method findByNameAndArgs(Class<?> c, String name, Object[] args) {
        int n = args == null ? 0 : args.length;
        for (Method m : c.getMethods()) {
            if (!m.getName().equals(name) || m.getParameterTypes().length != n) continue;
            Class<?>[] p = m.getParameterTypes();
            boolean ok = true;
            for (int i = 0; i < n && ok; i++) {
                if (args[i] == null) ok = !p[i].isPrimitive();
                else if (p[i].isPrimitive()) ok = true;
                else ok = p[i].isInstance(args[i]);
            }
            if (ok) return m;
        }
        return null;
    }

    /** QSHost.Callback (host class) that forwards onTilesChanged() to the plugin's MiuiQSHost.Callback of the same method name. */
    private static Object callbackAdapter(final Object pluginCb, Class<?> hostCbIface) {
        return Proxy.newProxyInstance(hostCbIface.getClassLoader(), new Class<?>[] { hostCbIface }, new InvocationHandler() {
            @Override public Object invoke(Object self, Method m, Object[] args) {
                if (m.getDeclaringClass() == Object.class) {
                    String n = m.getName();
                    if (n.equals("hashCode")) return System.identityHashCode(self);
                    if (n.equals("equals")) return self == args[0];
                    return "QSHostCallbackAdapter";
                }
                try {
                    Method t = findByNameAndArgs(pluginCb.getClass(), m.getName(), args);
                    if (t != null) { t.setAccessible(true); t.invoke(pluginCb, args); }
                    else if (firstTime("qscb." + m.getName())) log("QSHOST callback: plugin callback has no " + m.getName());
                } catch (Throwable x) { log("QSHOST callback " + m.getName() + " FAILED: " + root(x)); }
                return null;
            }
        });
    }

    // ---------------------------------------------------------------- v0.39.8: tile wrappers
    /** Set by Probe: the plugin-side loader, where QSTile is the module's override (has isConnected etc.). */
    public static volatile ClassLoader tileLoader;
    private static final java.util.Map<Object, Object> TILE_WRAP = new java.util.IdentityHashMap<Object, Object>();
    private static final java.util.Map<Object, Object> TILE_REAL = new java.util.IdentityHashMap<Object, Object>();

    private static Object wrapTiles(Object r, Object realHost) {
        if (r == null || tileLoader == null) return r;
        try {
            Class<?> hostTile = Class.forName("com.android.systemui.plugins.qs.QSTile", false, realHost.getClass().getClassLoader());
            if (hostTile.isInstance(r)) return wrapTile(r);
            if (r instanceof java.util.Collection) {
                java.util.ArrayList<Object> out = new java.util.ArrayList<Object>();
                for (Object o : (java.util.Collection<?>) r) out.add(hostTile.isInstance(o) ? wrapTile(o) : o);
                return out;
            }
        } catch (Throwable t) { log("QSTILE wrap FAILED: " + root(t)); }
        return r;
    }

    private static synchronized Object wrapTile(final Object real) throws Exception {
        Object w = TILE_WRAP.get(real);
        if (w != null) return w;
        Class<?> iface = Class.forName("com.android.systemui.plugins.qs.QSTile", false, tileLoader);
        w = Proxy.newProxyInstance(tileLoader, new Class<?>[] { iface }, new InvocationHandler() {
            @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
                String n = m.getName();
                if (m.getDeclaringClass() == Object.class) {
                    if (n.equals("hashCode")) return System.identityHashCode(self);
                    if (n.equals("equals")) return self == args[0];
                    return "QSTileWrapper(" + real + ")";
                }
                if (n.equals("getState")) {
                    Method g = real.getClass().getMethod("getState");
                    g.setAccessible(true);
                    return pluginState(g.invoke(real));
                }
                if (n.equals("addCallback") || n.equals("removeCallback")) {
                    tileCallback(real, args[0], n.equals("addCallback"));
                    return null;
                }
                Method t = findByNameAndArgs(real.getClass(), n, args);
                if (t != null) {
                    t.setAccessible(true);
                    try { return t.invoke(real, args); }
                    catch (java.lang.reflect.InvocationTargetException x) { throw x.getCause(); }
                }
                if (firstTime("qstile." + n)) log("QSTILE " + n + " missing on " + real.getClass().getName() + " -> default");
                if (n.equals("isConnected")) return Boolean.TRUE;
                return defaultFor(m.getReturnType(), "qstile." + n);
            }
        });
        TILE_WRAP.put(real, w);
        TILE_REAL.put(w, real);
        return w;
    }

    private static final java.util.Map<Object, Object> TILE_CB = new java.util.IdentityHashMap<Object, Object>();

    private static synchronized void tileCallback(Object real, final Object pluginCb, boolean add) throws Exception {
        if (pluginCb == null) return;
        Class<?> hostCb = Class.forName("com.android.systemui.plugins.qs.QSTile$Callback", false, real.getClass().getClassLoader());
        Object ad = TILE_CB.get(pluginCb);
        if (ad == null) {
            if (!add) return;
            ad = Proxy.newProxyInstance(hostCb.getClassLoader(), new Class<?>[] { hostCb }, new InvocationHandler() {
                @Override public Object invoke(Object self, Method m, Object[] args) {
                    if (m.getDeclaringClass() == Object.class) {
                        String n = m.getName();
                        if (n.equals("hashCode")) return System.identityHashCode(self);
                        if (n.equals("equals")) return self == args[0];
                        return "QSTileCallbackAdapter";
                    }
                    if (m.getName().equals("onStateChanged")) {
                        try {
                            Class<?> state = Class.forName("com.android.systemui.plugins.qs.QSTile$State", false, tileLoader);
                            Class<?> cb = Class.forName("com.android.systemui.plugins.qs.QSTile$Callback", false, tileLoader);
                            cb.getMethod("onStateChanged", state).invoke(pluginCb, pluginState(args[0]));
                        } catch (Throwable t) { if (firstTime("qstile.cb")) log("QSTILE onStateChanged FAILED: " + root(t)); }
                    }
                    return defaultFor(m.getReturnType(), "qstile.cb." + m.getName());
                }
            });
            TILE_CB.put(pluginCb, ad);
        }
        Method m = real.getClass().getMethod(add ? "addCallback" : "removeCallback", hostCb);
        m.setAccessible(true);
        m.invoke(real, ad);
    }

    /** Copies a host QSTile.State into the plugin-side class, field by field; fields the host lacks stay at their default. */
    private static Object pluginState(Object host) throws Exception {
        if (host == null) return null;
        // nearest host class we have a plugin-side version of (tile-specific subclasses fall back to their parent)
        String name = "State";
        search:
        for (Class<?> k = host.getClass(); k != null; k = k.getSuperclass()) {
            for (String n : new String[] { "RestrictState", "TrafficState", "BooleanState" }) {
                if (k.getName().equals("com.android.systemui.plugins.qs.QSTile$" + n)) { name = n; break search; }
            }
        }
        Class<?> target = Class.forName("com.android.systemui.plugins.qs.QSTile$" + name, true, tileLoader);
        Object out = target.newInstance();
        for (Class<?> k = target; k != Object.class; k = k.getSuperclass()) {
            for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                for (Class<?> h = host.getClass(); h != null && h != Object.class; h = h.getSuperclass()) {
                    try {
                        java.lang.reflect.Field src = h.getDeclaredField(f.getName());
                        src.setAccessible(true);
                        f.setAccessible(true);
                        f.set(out, src.get(host));
                        break;
                    } catch (NoSuchFieldException next) { // look in the superclass
                    } catch (IllegalArgumentException type) {
                        if (firstTime("state." + f.getName())) log("QSTILE state field type differs: " + f.getName());
                        break;
                    }
                }
            }
        }
        return out;
    }

    private static synchronized Object[] unwrapTiles(Object[] args) {
        if (args == null) return null;
        Object[] out = args.clone();
        for (int i = 0; i < out.length; i++) { Object real = TILE_REAL.get(out[i]); if (real != null) out[i] = real; }
        return out;
    }

    /** The last argument of changeTiles is the new list of specs; Cards applies it when the panel is loaded. */
    private static void saveEditedTiles(Object[] args) {
        if (args == null || args.length == 0 || !(args[args.length - 1] instanceof java.util.Collection)) return;
        try {
            StringBuilder sb = new StringBuilder();
            for (Object s : (java.util.Collection<?>) args[args.length - 1]) sb.append(s).append('\n');
            java.io.FileOutputStream f = new java.io.FileOutputStream("/data/user_de/0/com.android.systemui/files/hypercc_tiles");
            try { f.write(sb.toString().getBytes("UTF-8")); } finally { f.close(); }
            log("QSHOST edited tile list saved: " + args[args.length - 1]);
        } catch (Throwable t) { log("QSHOST saving tile list FAILED: " + root(t)); }
    }

    private static Object qsHostBridge(final Class<?> c) {
        ClassLoader cl = c.getClassLoader();
        if (cl == null) cl = PluginDependency.class.getClassLoader();
        log("QSHOST bridge installed (delegates to SystemUI's QSTileHost when it can be found)");
        return Proxy.newProxyInstance(cl, new Class<?>[] { c }, new InvocationHandler() {
            @Override public Object invoke(Object self, Method m, Object[] args) {
                if (m.getDeclaringClass() == Object.class) {
                    String n = m.getName();
                    if (n.equals("hashCode")) return System.identityHashCode(self);
                    if (n.equals("equals")) return self == args[0];
                    return "QSHostBridge";
                }
                String name = m.getName();
                Object real = findQsHost();
                // v0.39.85: keep the edit before anything else, so a failing or missing host changeTiles cannot lose it
                if (name.equals("changeTiles")) saveEditedTiles(args);
                try {
                    if (real != null) {
                        if ((name.equals("addCallback") || name.equals("removeCallback")) && args != null && args.length == 1 && args[0] != null) {
                            Class<?> hostCb = Class.forName("com.android.systemui.qs.QSHost$Callback", false, real.getClass().getClassLoader());
                            Object ad;
                            synchronized (QS_CB) {
                                ad = QS_CB.get(args[0]);
                                if (name.equals("addCallback")) { if (ad == null) { ad = callbackAdapter(args[0], hostCb); QS_CB.put(args[0], ad); } }
                                else QS_CB.remove(args[0]);
                            }
                            if (ad != null) {
                                real.getClass().getMethod(name, hostCb).invoke(real, ad);
                                if (firstTime("qs." + name)) log("QSHOST " + name + " -> real QSTileHost");
                                return null;
                            }
                        } else {
                            Method t = findByNameAndArgs(real.getClass(), name, args);
                            if (t != null) {
                                t.setAccessible(true);
                                Object raw = t.invoke(real, unwrapTiles(args));
                                Object r = wrapTiles(raw, real);
                                // v0.39.67: the edit mode's TileQueryHelper calls createTile; our wrapper is a different QSTile class than
                                // this interface returns (ClassCastException on PluginBg). Return "no tile" so the query can finish.
                                if (name.equals("createTile") && r != null && !m.getReturnType().isInstance(r)) {
                                    try { Method d = raw.getClass().getMethod("destroy"); d.setAccessible(true); d.invoke(raw); }
                                    catch (Throwable x) { log("QSHOST createTile destroy FAILED: " + root(x)); }
                                    if (firstTime("qs.createTile.type")) log("QSHOST createTile -> null (QSTile type differs)");
                                    return null;
                                }
                                if (firstTime("qs." + name)) log("QSHOST " + name + " -> real QSTileHost: " + (r instanceof java.util.Collection ? "Collection size " + ((java.util.Collection<?>) r).size() : String.valueOf(r)));
                                return r;
                            }
                        }
                    }
                } catch (Throwable t) { log("QSHOST " + name + " delegate FAILED: " + root(t)); }
                if (name.equals("getQsFactories")) return new java.util.ArrayList<Object>();
                if (name.equals("getTiles")) return new java.util.ArrayList<Object>();
                if (firstTime("qs.fallback." + name)) log("QSHOST " + name + " -> default (no real host)");
                return defaultFor(m.getReturnType(), "qs." + name);
            }
        });
    }

    private static final int HEADER_PX = 150; // v0.39.75: no clock/battery header, only room for the edit check button
    private static volatile Object headerConsumer;

    /** Feeds the captured header consumer a FrameLayout.LayoutParams(MATCH_PARENT, heightPx). Returns a status string for the log. */
    @SuppressWarnings("unchecked")
    public static String applyHeader(int heightPx) {
        if (android.content.res.Resources.getSystem().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
                && new java.io.File("/data/user_de/0/com.android.systemui/files/hypercc_header").exists()) heightPx = 302;
        Object c = headerConsumer;
        if (c == null) return "no header consumer captured";
        try {
            ((java.util.function.Consumer<android.widget.FrameLayout.LayoutParams>) c).accept(new android.widget.FrameLayout.LayoutParams(-1, heightPx));
            return "applied header height " + heightPx;
        } catch (Throwable t) { return "applyHeader FAILED: " + root(t); }
    }

    private static final java.util.Map<String, Object> VIEWS = new java.util.HashMap<String, Object>();

    /** v0.20 log: MiuiQSHost.getTiles() -> null made QSListController throw; getSecondaryContainerParent() -> null made SecondaryContainerController throw. */
    private static synchronized Object defaultFor(Class<?> t, String key) {
        if (!t.isPrimitive()) {
            if (t == java.util.ArrayList.class || t == java.util.List.class || t == java.util.Collection.class || t == Iterable.class) return new java.util.ArrayList<Object>();
            if (t == java.util.Set.class || t == java.util.HashSet.class) return new java.util.HashSet<Object>();
            if (t == java.util.Map.class || t == java.util.HashMap.class) return new java.util.HashMap<Object, Object>();
            if (t == java.util.Optional.class) return java.util.Optional.empty();
            if (android.view.View.class.isAssignableFrom(t) && !java.lang.reflect.Modifier.isAbstract(t.getModifiers())) {
                Object v = VIEWS.get(key);
                if (v == null) {
                    try {
                        Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
                        v = t.getConstructor(android.content.Context.class).newInstance(app);
                        VIEWS.put(key, v);
                        log("CALL " + key + " -> new " + t.getSimpleName() + " (cached)");
                    } catch (Throwable x) { log("CALL " + key + " -> cannot create " + t.getSimpleName() + ": " + x); }
                }
                return v;
            }
            return null;
        }
        return defaultFor(t);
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
