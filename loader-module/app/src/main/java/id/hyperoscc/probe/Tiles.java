package id.hyperoscc.probe;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Map;

/** v0.39.23: direct access to SystemUI's own QSTileHost, found the same way the bridge does it (through TunerService). */
final class Tiles {
    private Tiles() { }

    static Object realHost(Context sysui) throws Exception {
        ClassLoader cl = sysui.getClassLoader();
        Class<?> tuner = cl.loadClass("com.android.systemui.tuner.TunerService");
        Object service = cl.loadClass("com.android.systemui.Dependency").getMethod("get", Class.class).invoke(null, tuner);
        Object found = null;
        for (Class<?> c = service.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                f.setAccessible(true);
                Object map = f.get(service);
                if (!(map instanceof Map)) continue;
                for (Object set : ((Map<?, ?>) map).values()) {
                    if (!(set instanceof Collection)) continue;
                    for (Object o : ((Collection<?>) set).toArray()) {
                        String n = o.getClass().getSimpleName();
                        if (n.equals("QSControlTileHost")) return o;
                        if (n.endsWith("TileHost")) found = o;
                    }
                }
            }
        }
        if (found == null) throw new IllegalStateException("QSTileHost not found in TunerService");
        return found;
    }

    /** The host's spec -> tile map (the one that already holds "flashlight" or "airplane"). */
    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object host) throws Exception {
        for (Class<?> c = host.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                f.setAccessible(true);
                Object m = f.get(host);
                if (m instanceof Map && (((Map<?, ?>) m).containsKey("flashlight") || ((Map<?, ?>) m).containsKey("airplane")))
                    return (Map<String, Object>) m;
            }
        }
        throw new IllegalStateException("tile map not found in " + host.getClass().getName());
    }

    static Object create(Object host, String spec) throws Exception {
        Method m = method(host.getClass(), "createTile", String.class);
        Object tile = m.invoke(host, spec);
        if (tile != null) {
            try { method(tile.getClass(), "setTileSpec", String.class).invoke(tile, spec); }
            catch (NoSuchMethodException ignored) { }
        }
        return tile;
    }

    static Method method(Class<?> c, String name, Class<?>... args) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { Method m = k.getDeclaredMethod(name, args); m.setAccessible(true); return m; }
            catch (NoSuchMethodException ignored) { }
        }
        Method m = c.getMethod(name, args);
        m.setAccessible(true);
        return m;
    }
}
