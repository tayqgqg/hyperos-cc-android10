package id.hyperoscc.probe;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * v0.39.28: tiles did not dim when switched off, for every tile.
 *
 * v0.39.27 log: the tiles the panel gets from the bridge are java.lang.reflect.Proxy objects, and every getState() (and every
 * state pushed to a callback) is a fresh copy whose spec is null. The plugin's QSTileItemIconView throws "spec must not be
 * null" on it, so the view never applies the new on/off look. Setting spec on SystemUI's own State, as v0.39.26 did, cannot work.
 *
 * Fix: hand the panel a thin proxy around each tile. It sets spec (the tile's own spec string) on every State that passes
 * through it: results of tile methods (getState) and arguments of the callbacks the plugin registers (onStateChanged).
 * Nothing in the bridge is touched. Disable with files/hypercc_notilefix (checked by Cards).
 */
final class TileFix {
    private TileFix() { }

    private static final Map<Object, Object> TILES = new IdentityHashMap<Object, Object>();
    private static final Map<Object, Object> CALLBACKS = new IdentityHashMap<Object, Object>();
    private static final Map<Class<?>, Field> SPEC = new HashMap<Class<?>, Field>();
    private static int fixedLogged;

    /** The tile to hand to the plugin: a proxy that fills in State.spec. Same input gives the same proxy. */
    static Object wrap(Object tile, Contract.Sink out) {
        if (tile == null) return null;
        if (Proxy.isProxyClass(tile.getClass()) && Proxy.getInvocationHandler(tile) instanceof TileHandler) return tile;
        synchronized (TILES) {
            Object w = TILES.get(tile);
            if (w != null) return w;
            Class<?>[] ifs = tile.getClass().getInterfaces();
            if (ifs.length == 0) return tile;
            try {
                w = Proxy.newProxyInstance(tile.getClass().getClassLoader(), ifs, new TileHandler(tile, out));
            } catch (Throwable t) { out.line("TILEFIX wrap FAILED: " + Stage4.chain(t)); return tile; }
            TILES.put(tile, w);
            return w;
        }
    }

    /** The bridge only knows its own tiles: swap our proxies back before an argument goes to it. */
    static Object[] unwrap(Object[] args) {
        if (args == null) return null;
        Object[] r = args;
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a != null && Proxy.isProxyClass(a.getClass())) {
                InvocationHandler h = Proxy.getInvocationHandler(a);
                if (h instanceof TileHandler) { if (r == args) r = args.clone(); r[i] = ((TileHandler) h).tile; }
            }
        }
        return r;
    }

    private static Field specField(Class<?> c) {
        synchronized (SPEC) {
            if (SPEC.containsKey(c)) return SPEC.get(c);
            Field found = null;
            for (Class<?> k = c; k != null && k != Object.class && found == null; k = k.getSuperclass()) {
                try {
                    Field f = k.getDeclaredField("spec");
                    if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) { f.setAccessible(true); found = f; }
                } catch (Throwable ignored) { }
            }
            SPEC.put(c, found);
            return found;
        }
    }

    /** Sets spec on a QSTile.State when it has that field and it is null. */
    static void fixState(Object o, String spec, Contract.Sink out) {
        if (o == null || spec == null) return;
        try {
            Field f = specField(o.getClass());
            if (f != null && f.get(o) == null) {
                f.set(o, spec);
                if (fixedLogged++ < 6) out.line("TILEFIX spec set on " + o.getClass().getSimpleName() + " of " + spec);
            }
        } catch (Throwable ignored) { }
    }

    private static Object invokeOn(Object target, Method m, Object[] args) throws Throwable {
        try { m.setAccessible(true); return m.invoke(target, args); }
        catch (InvocationTargetException e) { throw e.getCause(); }
    }

    private static Object objectMethod(Object self, Object orig, Method m, Object[] args) {
        String n = m.getName();
        if (n.equals("hashCode")) return orig.hashCode();
        if (n.equals("equals")) return args[0] == self || args[0] == orig || orig.equals(args[0]);
        return orig.toString();
    }

    private static final class TileHandler implements InvocationHandler {
        final Object tile;
        private final Contract.Sink out;
        private String spec;

        TileHandler(Object tile, Contract.Sink out) { this.tile = tile; this.out = out; }

        private String spec() {
            if (spec == null) {
                try { Object s = Tiles.method(tile.getClass(), "getTileSpec").invoke(tile); if (s != null) spec = s.toString(); }
                catch (Throwable ignored) { }
            }
            return spec;
        }

        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, tile, m, args);
            String n = m.getName();
            Object[] a = args;
            if (args != null && args.length == 1 && args[0] != null && (n.equals("addCallback") || n.equals("removeCallback"))) {
                a = new Object[] { n.equals("addCallback") ? wrapCallback(args[0]) : callbackFor(args[0]) };
            }
            Object r = invokeOn(tile, m, a);
            if (r != null && !(r instanceof String) && !(r instanceof Number) && !(r instanceof Boolean)) fixState(r, spec(), out);
            return r;
        }

        private Object callbackFor(Object cb) {
            synchronized (CALLBACKS) { Object w = CALLBACKS.get(cb); return w != null ? w : cb; }
        }

        private Object wrapCallback(Object cb) {
            synchronized (CALLBACKS) {
                Object w = CALLBACKS.get(cb);
                if (w != null) return w;
                Class<?>[] ifs = cb.getClass().getInterfaces();
                if (ifs.length == 0) return cb;
                try { w = Proxy.newProxyInstance(cb.getClass().getClassLoader(), ifs, new CallbackHandler(cb, this)); }
                catch (Throwable t) { out.line("TILEFIX callback wrap FAILED: " + Stage4.chain(t)); return cb; }
                CALLBACKS.put(cb, w);
                return w;
            }
        }
    }

    private static final class CallbackHandler implements InvocationHandler {
        private final Object cb;
        private final TileHandler owner;

        CallbackHandler(Object cb, TileHandler owner) { this.cb = cb; this.owner = owner; }

        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, cb, m, args);
            if (args != null) {
                String spec = owner.spec();
                for (Object a : args) if (a != null && !(a instanceof String) && !(a instanceof Number) && !(a instanceof Boolean)) fixState(a, spec, owner.out);
            }
            return invokeOn(cb, m, args);
        }
    }
}
