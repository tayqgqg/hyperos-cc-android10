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
 * v0.39.22: WiFi, mobile data and Bluetooth are not in the tile grid. The plugin shows them as "cards", which it creates through
 * MiuiQSHost.getQsFactories() (read from the APK; the grid uses getTiles()). If cards are missing, give QSController a host whose
 * extra factory returns the real tile from getTiles(), then let QSCardsController build the cards again.
 */
final class Cards {
    private final Contract.Sink out;
    private final ClassLoader plugin;

    Cards(Contract.Sink out, ClassLoader plugin) { this.out = out; this.plugin = plugin; }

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
            Collection<?> tiles = (Collection<?>) call(host, "getTiles");
            StringBuilder all = new StringBuilder();
            for (Object t : tiles) all.append(spec(t)).append(' ');
            Collection<?> records = (Collection<?>) get(cards, "cardRecords");
            out.line("CARDS wanted=" + specs + " built=" + records.size() + " hostTiles=[" + all + "]");
            try { out.line("CARDS available=" + call(cards, "available")); } catch (Throwable t) { out.line("CARDS available FAILED: " + t); }
            if (records.size() >= specs.size()) return true;
            Class<?> factoryType = plugin.loadClass("com.android.systemui.plugins.qs.QSFactory");
            Object factory = Proxy.newProxyInstance(factoryType.getClassLoader(), new Class<?>[] { factoryType }, new Factory(host));
            Class<?> hostType = hostField.getType();
            hostField.set(qs, Proxy.newProxyInstance(hostType.getClassLoader(), new Class<?>[] { hostType }, new Host(host, factory)));
            call(cards, "createCardTiles");
            call(cards, "distributeTiles");
            call(cards, "onStart"); // startListening on the new records
            records = (Collection<?>) get(cards, "cardRecords");
            out.line("CARDS rebuilt: " + records.size() + " of " + specs.size());
            return true;
        } catch (Throwable t) { out.line("CARDS FAILED: " + Stage4.chain(t)); return true; }
    }

    private static final class Host implements InvocationHandler {
        private final Object real, factory;
        Host(Object real, Object factory) { this.real = real; this.factory = factory; }
        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, args);
            Object r;
            try { m.setAccessible(true); r = m.invoke(real, args); }
            catch (InvocationTargetException e) { throw e.getCause(); }
            if (!m.getName().equals("getQsFactories")) return r;
            ArrayList<Object> list = new ArrayList<Object>();
            if (r instanceof Collection) list.addAll((Collection<?>) r);
            list.add(factory); // last: a real factory wins
            return list;
        }
    }

    private final class Factory implements InvocationHandler {
        private final Object host;
        Factory(Object host) { this.host = host; }
        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, args);
            if (m.getName().equals("createTile") && args != null && args.length == 1) {
                for (Object t : (Collection<?>) call(host, "getTiles")) if (args[0].equals(spec(t))) return t;
                out.line("CARDS no host tile for " + args[0]);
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
