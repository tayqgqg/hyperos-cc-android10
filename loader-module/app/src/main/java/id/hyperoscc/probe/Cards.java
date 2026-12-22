package id.hyperoscc.probe;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedList;
import java.util.Map;

/**
 * v0.39.25: the APK is a modified plugin whose ModsCenter.FreeLayout draws a tile as a card when its saved size is 2 wide or more, which
 * is what happens to wifi and cell. So set each extra tile to 1x1 first, and add it only if FreeLayout then reports 1x1.
 *
 * v0.39.24: add wifi, cell and bt, which SystemUI's tile list does not have, to the grid as ordinary tiles. They are created in the real
 * QSTileHost just long enough for the bridge to wrap them. Do not build the plugin's "cards": QSCardItemView calls into XdCaffeineTile,
 * which fails to link on Android 10, and the whole list then stays empty (v0.39.23 log).
 */
final class Cards {
    private static final String[] EXTRA = { "wifi", "cell", "bt" };

    private final android.content.Context sysui;
    private final Contract.Sink out;
    private final ClassLoader plugin;
    static volatile Contract.Sink sink;

    Cards(android.content.Context sysui, Contract.Sink out, ClassLoader plugin) { this.sysui = sysui; this.out = out; this.plugin = plugin; sink = out; }

    /** Wrapped (plugin-side) versions of the EXTRA tiles. The real host's map is restored before returning. */
    private ArrayList<Object> extras(Object bridge) throws Exception {
        Object real = Tiles.realHost(sysui);
        Map<String, Object> map = Tiles.map(real);
        ArrayList<String> added = new ArrayList<String>();
        ArrayList<Object> result = new ArrayList<Object>();
        try {
            for (String s : EXTRA) {
                if (map.containsKey(s)) continue;
                try {
                    Object tile = Tiles.create(real, s);
                    if (tile == null) { out.line("CARDS SystemUI cannot create " + s); continue; }
                    map.put(s, tile);
                    added.add(s);
                } catch (Throwable t) { out.line("CARDS create " + s + " FAILED: " + Stage4.chain(t)); }
            }
            Collection<?> all = (Collection<?>) call(bridge, "getTiles");
            // v0.39.71: wide tiles keep their saved size (MiuiQSTile override). files/hypercc_small forces 1x1 again if the list is empty.
            if (new java.io.File(sysui.getFilesDir(), "hypercc_small").exists()) for (Object t : all.toArray()) makeSmall(spec(t));
            // v0.39.80: the connectivity card sits on the airplane tile, saved as 2x2 once (later resizing is the user's)
            java.io.File grouped = new java.io.File(sysui.getFilesDir(), "hypercc_group_init");
            if (!grouped.exists() && !new java.io.File(sysui.getFilesDir(), "hypercc_nogroup").exists()) try {
                Class<?> free = plugin.loadClass("miui.systemui.controlcenter.ModsCenter.FreeLayout");
                Tiles.method(free, "putTileSize", String.class, int[].class).invoke(null, GroupCard.HOST, new int[] { 2, 2 });
                out.line("GROUP host size = " + java.util.Arrays.toString((int[]) Tiles.method(free, "tileSizeOf", String.class).invoke(null, GroupCard.HOST)));
                grouped.createNewFile();
            } catch (Throwable t) { out.line("GROUP host size FAILED: " + Stage4.chain(t)); }
            for (String s : EXTRA) for (Object t : all.toArray()) if (s.equals(spec(t)) && makeSmall(s)) result.add(t);
        } finally {
            for (String s : added) { Object tile = map.remove(s); REAL.put(s, tile); }
        }
        out.line("CARDS created " + added + ", wrapped " + result.size());
        return result;
    }

    private boolean makeSmall(String spec) {
        try {
            Class<?> free;
            try { free = plugin.loadClass("miui.systemui.controlcenter.ModsCenter.FreeLayout"); }
            catch (ClassNotFoundException e) { return true; } // unmodified plugin: no resizable tiles
            int[] old = (int[]) Tiles.method(free, "tileSizeOf", String.class).invoke(null, spec);
            out.line("CARDS saved size " + spec + " = " + java.util.Arrays.toString(old));
            Tiles.method(free, "putTileSize", String.class, int[].class).invoke(null, spec, new int[] { 1, 1 });
            int[] size = (int[]) Tiles.method(free, "tileSizeOf", String.class).invoke(null, spec);
            out.line("CARDS size " + spec + " = " + java.util.Arrays.toString(size));
            return size != null && size.length == 2 && size[0] == 1 && size[1] == 1;
        } catch (Throwable t) { out.line("CARDS size " + spec + " FAILED: " + Stage4.chain(t)); return false; }
    }

    /** Real SystemUI tiles that are not in the host's map, for long press. */
    static final Map<String, Object> REAL = new java.util.HashMap<String, Object>();


    /** Main thread. Returns true when there is nothing more to try. */
    boolean fix(Object content, Object view) {
        try {
            Object list = search(new Object[] { content, view }, ".panel.main.qs.QSListController");
            if (list == null) { out.line("CARDS list controller not found"); return false; }
            Field hostField = field(list.getClass(), "host");
            Object host = hostField.get(list);
            ArrayList<Object> extra = extras(host);
            if (extra.isEmpty()) return false;
            Class<?> hostType = hostField.getType();
            hostField.set(list, Proxy.newProxyInstance(hostType.getClassLoader(), new Class<?>[] { hostType }, new Host(sysui, host, extra)));
            for (Method m : list.getClass().getDeclaredMethods()) {
                if (!m.getName().equals("distributeTiles")) continue;
                Class<?>[] p = m.getParameterTypes();
                Object[] args = new Object[p.length];
                for (int i = 0; i < p.length; i++) if (p[i] == boolean.class) args[i] = false;
                m.setAccessible(true);
                m.invoke(list, args);
                out.line("CARDS grid redistributed");
                return true;
            }
            out.line("CARDS distributeTiles not found");
        } catch (Throwable t) { out.line("CARDS FAILED: " + Stage4.chain(t)); }
        return true;
    }

    /** The list controller's host, with the extra tiles in front. */
    private static final class Host implements InvocationHandler {
        private final Object real;
        private final ArrayList<Object> extra;
        Host(android.content.Context sysui, Object real, ArrayList<Object> extra) { this.sysui = sysui; this.real = real; this.extra = extra; }
        private final android.content.Context sysui;
        /** v0.39.73: added tiles the host no longer has after a restart. null = creation failed, not retried. */
        private final Map<String, Object> created = new java.util.HashMap<String, Object>();
        private final java.io.File filesDir = new java.io.File("/data/user_de/0/com.android.systemui/files");
        private final Contract.Sink out = Cards.sink;
        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, args);
            Object r;
            try { m.setAccessible(true); r = m.invoke(real, TileFix.unwrap(args)); }
            catch (InvocationTargetException e) { throw e.getCause(); }
            if (!m.getName().equals("getTiles")) return r;
            // v0.39.28: every tile goes to the plugin inside a proxy that fills in State.spec (see TileFix)
            boolean fix = !new java.io.File(filesDir, "hypercc_notilefix").exists();
            ArrayList<Object> list = new ArrayList<Object>();
            for (Object t : extra) list.add(fix ? TileFix.wrap(t, out) : t);
            for (Object t : ((Collection<?>) r).toArray()) list.add(fix ? TileFix.wrap(t, out) : t);
            return edited(list, fix);
        }

        /** v0.39.72: order and removals from the last edit (files/hypercc_tiles). Without the file, or if nothing matches, everything. */
        private synchronized ArrayList<Object> edited(ArrayList<Object> all, boolean fix) {
            java.io.File f = new java.io.File(filesDir, "hypercc_tiles");
            if (!f.exists()) return all;
            try {
                java.util.LinkedHashMap<String, Object> bySpec = new java.util.LinkedHashMap<String, Object>();
                for (Object t : all) bySpec.put(spec(t), t);
                ArrayList<Object> result = new ArrayList<Object>();
                java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                try {
                    for (String s = in.readLine(); s != null; s = in.readLine()) {
                        Object t = bySpec.remove(s);
                        if (t == null && s.length() > 0) t = added(s, fix);
                        if (t != null && !result.contains(t)) result.add(t);
                    }
                } finally { in.close(); }
                out.line("CARDS edited list: showing " + result.size() + " of " + all.size() + ", saved " + new java.util.Date(f.lastModified()));
                return result.isEmpty() ? all : result;
            } catch (Throwable t) { out.line("CARDS edited list FAILED: " + Stage4.chain(t)); return all; }
        }

        /** A tile that is in the saved list but not in the host's: create the real SystemUI tile again. */
        private Object added(String s, boolean fix) {
            if (created.containsKey(s)) return created.get(s);
            Object result = null;
            try {
                Object host = Tiles.realHost(sysui);
                Object tile = Tiles.create(host, s);
                if (tile == null) out.line("CARDS SystemUI cannot create added tile " + s);
                else {
                    try { Tiles.method(tile.getClass(), "setTileSpec", String.class).invoke(tile, s); }
                    catch (Throwable t) { out.line("CARDS setTileSpec " + s + " FAILED: " + Stage4.chain(t)); }
                    REAL.put(s, tile); // long press looks here
                    // v0.39.74: the plugin needs its own QSTile type. Like extras(): lend the tile to the host map and take the bridge's wrapper.
                    Map<String, Object> map = Tiles.map(host);
                    if (map.containsKey(s)) return null;
                    map.put(s, tile);
                    try {
                        for (Object w : ((Collection<?>) call(real, "getTiles")).toArray()) if (s.equals(spec(w))) result = fix ? TileFix.wrap(w, out) : w;
                    } finally { map.remove(s); }
                    out.line(result == null ? "CARDS could not wrap added tile " + s : "CARDS restored added tile " + s);
                }
            } catch (Throwable t) { out.line("CARDS create added tile " + s + " FAILED: " + Stage4.chain(t)); }
            created.put(s, result);
            return result;
        }
    }

    private static Object objectMethod(Object self, Method m, Object[] args) {
        if (m.getName().equals("hashCode")) return System.identityHashCode(self);
        if (m.getName().equals("equals")) return self == args[0];
        return "HyperCC proxy";
    }

    private static String spec(Object tile) throws Exception { return String.valueOf(call(tile, "getTileSpec")); }

    private static Object call(Object o, String name) throws Exception {
        Method m = null;
        for (Class<?> c = o.getClass(); c != null && m == null; c = c.getSuperclass()) {
            try { m = c.getDeclaredMethod(name); } catch (NoSuchMethodException ignored) { }
        }
        if (m == null) m = o.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(o);
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        for (; c != null; c = c.getSuperclass()) {
            try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object get(Object o, String name) throws Exception { return field(o.getClass(), name).get(o); }

    /** Breadth-first search through the plugin's own objects (the dagger graph hangs off them). */
    Object search(Object[] start, String classSuffix) {
        Map<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
        LinkedList<Object> queue = new LinkedList<Object>();
        for (Object o : start) add(o, seen, queue);
        while (!queue.isEmpty() && seen.size() < 60000) {
            Object o = queue.removeFirst();
            Class<?> k = o.getClass();
            if (k.getName().endsWith(classSuffix)) return o;
            try {
                if (o instanceof Object[]) { for (Object x : (Object[]) o) add(x, seen, queue); continue; }
                if (o instanceof Collection) { for (Object x : ((Collection<?>) o).toArray()) add(x, seen, queue); continue; }
                if (o instanceof Map) { for (Object x : ((Map<?, ?>) o).values().toArray()) add(x, seen, queue); continue; }
                if (o instanceof android.view.ViewGroup) {
                    android.view.ViewGroup g = (android.view.ViewGroup) o;
                    for (int i = 0; i < g.getChildCount(); i++) add(g.getChildAt(i), seen, queue);
                }
            } catch (Throwable ignored) { }
            for (Class<?> c = k; c != null && c.getClassLoader() == plugin; c = c.getSuperclass()) {
                try {
                    for (Field f : c.getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                        f.setAccessible(true);
                        add(f.get(o), seen, queue);
                    }
                } catch (Throwable ignored) { }
            }
        }
        out.line("CARDS searched " + seen.size() + " objects");
        return null;
    }

    private static void add(Object o, Map<Object, Boolean> seen, LinkedList<Object> queue) {
        if (o != null && seen.put(o, Boolean.TRUE) == null) queue.add(o);
    }
}
