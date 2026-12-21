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
 * v0.39.23: SystemUI's tile list has no wifi, cell or bt (v0.39.22 log), because MIUI 12 draws them outside that list. Create them in the
 * real QSTileHost just long enough for the bridge to wrap them, then hand the wrapped tiles to the plugin: wifi and cell as "cards"
 * (QSController.host, getQsFactories), bt in the grid (QSListController.host, getTiles).
 */
final class Cards {
    private static final String[] EXTRA = { "bt", "wifi", "cell" };

    private final android.content.Context sysui;
    private final Contract.Sink out;
    private final ClassLoader plugin;

    Cards(android.content.Context sysui, Contract.Sink out, ClassLoader plugin) { this.sysui = sysui; this.out = out; this.plugin = plugin; }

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
            for (String s : EXTRA) for (Object t : all.toArray()) if (s.equals(spec(t))) result.add(t);
        } finally {
            for (String s : added) { Object tile = map.remove(s); REAL.put(s, tile); }
        }
        out.line("CARDS created " + added + ", wrapped " + result.size());
        return result;
    }

    /** Real SystemUI tiles that are not in the host's map, for long press. */
    static final Map<String, Object> REAL = new java.util.HashMap<String, Object>();

    /** Main thread. Returns true when there is nothing more to try. */
    boolean fix(Object content, Object view) {
        try {
            Object cards = search(new Object[] { content, view }, ".panel.main.qs.QSCardsController");
            if (cards == null) { out.line("CARDS controller not found"); return false; }
            Object lazy = get(cards, "qsController");
            Object qs = call(lazy, "get");
            Collection<?> specs = (Collection<?>) call(qs, "getCardStyleTileSpecs");
            Field hostField = field(qs.getClass(), "host");
            Object host = hostField.get(qs);
            Collection<?> records = (Collection<?>) get(cards, "cardRecords");
            out.line("CARDS wanted=" + specs + " built=" + records.size());
            ArrayList<Object> extra = extras(host);
            if (extra.isEmpty()) return false;
            Class<?> factoryType = plugin.loadClass("com.android.systemui.plugins.qs.QSFactory");
            Object factory = Proxy.newProxyInstance(factoryType.getClassLoader(), new Class<?>[] { factoryType }, new Factory(extra));
            Class<?> hostType = hostField.getType();
            hostField.set(qs, Proxy.newProxyInstance(hostType.getClassLoader(), new Class<?>[] { hostType }, new Host(host, factory, null)));
            call(cards, "createCardTiles");
            call(cards, "distributeTiles");
            call(cards, "onStart"); // startListening on the new records
            records = (Collection<?>) get(cards, "cardRecords");
            out.line("CARDS rebuilt: " + records.size() + " of " + specs.size());
            addToGrid(content, view, extra);
            return true;
        } catch (Throwable t) { out.line("CARDS FAILED: " + Stage4.chain(t)); return true; }
    }

    /** The grid has its own reference to the host. It skips the specs that are shown as cards. */
    private void addToGrid(Object content, Object view, ArrayList<Object> extra) {
        try {
            Object list = search(new Object[] { content, view }, ".panel.main.qs.QSListController");
            if (list == null) { out.line("CARDS list controller not found"); return; }
            Field hostField = field(list.getClass(), "host");
            Object host = hostField.get(list);
            Class<?> hostType = hostField.getType();
            hostField.set(list, Proxy.newProxyInstance(hostType.getClassLoader(), new Class<?>[] { hostType }, new Host(host, null, extra)));
            for (Method m : list.getClass().getDeclaredMethods()) {
                if (!m.getName().equals("distributeTiles")) continue;
                Class<?>[] p = m.getParameterTypes();
                Object[] args = new Object[p.length];
                for (int i = 0; i < p.length; i++) if (p[i] == boolean.class) args[i] = false;
                m.setAccessible(true);
                m.invoke(list, args);
                out.line("CARDS grid redistributed");
                return;
            }
            out.line("CARDS distributeTiles not found");
        } catch (Throwable t) { out.line("CARDS grid FAILED: " + Stage4.chain(t)); }
    }

    private static final class Host implements InvocationHandler {
        private final Object real, factory;
        private final ArrayList<Object> extra;
        Host(Object real, Object factory, ArrayList<Object> extra) { this.real = real; this.factory = factory; this.extra = extra; }
        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, args);
            Object r;
            try { m.setAccessible(true); r = m.invoke(real, args); }
            catch (InvocationTargetException e) { throw e.getCause(); }
            ArrayList<Object> list = new ArrayList<Object>();
            if (factory != null && m.getName().equals("getQsFactories")) {
                if (r instanceof Collection) list.addAll((Collection<?>) r);
                list.add(factory); // last: a real factory wins
                return list;
            }
            if (extra != null && m.getName().equals("getTiles")) {
                list.addAll(extra);
                list.addAll((Collection<?>) r);
                return list;
            }
            return r;
        }
    }

    private final class Factory implements InvocationHandler {
        private final ArrayList<Object> tiles;
        Factory(ArrayList<Object> tiles) { this.tiles = tiles; }
        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, args);
            if (m.getName().equals("createTile") && args != null && args.length == 1) {
                for (Object t : tiles) if (args[0].equals(spec(t))) return t;
                out.line("CARDS no tile for " + args[0]);
            }
            return null;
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
    private Object search(Object[] start, String classSuffix) {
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
