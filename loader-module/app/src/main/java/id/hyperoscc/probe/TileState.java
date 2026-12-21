package id.hyperoscc.probe;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * v0.39.26: tiles did not dim when switched off (bluetooth stayed bright), for every tile.
 *
 * v0.39.25 log: each state change threw "NullPointerException: spec must not be null" inside
 * QSTileItemIconView.updateIconInternal, called from QSTileItemView.onStateUpdated. TILEGUARD swallowed it, but the view
 * never got to apply the new on/off look. The plugin reads QSTile.State.spec, and a State that SystemUI built has no spec.
 *
 * Fix: while the panel is open, look at the State objects of every tile (the host's own map plus the extra wifi, cell and
 * bt tiles). When spec is null, set it to the tile's spec. When that happened right after the tile's state changed, ask
 * the tile to refresh once so the plugin redraws with a good State. Nothing here throws.
 */
final class TileState {
    private final Context sysui;
    private final Contract.Sink out;
    private Map<String, Object> hostMap;
    private boolean hostFailed;
    private final Map<Object, Integer> lastState = new IdentityHashMap<Object, Integer>();
    private final Map<Class<?>, Field[]> stateFields = new HashMap<Class<?>, Field[]>();
    private final Map<Class<?>, Field[]> specFields = new HashMap<Class<?>, Field[]>();
    private int logged;
    private boolean diagDone;
    private int fixedTotal;

    TileState(Context sysui, Contract.Sink out) { this.sysui = sysui; this.out = out; }

    /** Main thread, called about every 100 ms while the panel is shown. */
    void tick() {
        Map<String, Object> all = new LinkedHashMap<String, Object>();
        try {
            if (hostMap == null && !hostFailed) hostMap = Tiles.map(Tiles.realHost(sysui));
        } catch (Throwable t) {
            hostFailed = true;
            out.line("TILESTATE host map FAILED: " + Stage4.chain(t));
        }
        try {
            if (hostMap != null) all.putAll(hostMap);
            all.putAll(Cards.REAL);
            // v0.39.26b: the v0.39.26 log showed no State with a spec field on SystemUI's own tiles, so also go through the
            // plugin-side tiles the bridge hands to the panel: those are the ones whose State the plugin reads.
            Object bridge = Cards.BRIDGE;
            if (bridge != null) {
                java.util.Collection<?> wrapped = (java.util.Collection<?>) Tiles.method(bridge.getClass(), "getTiles").invoke(bridge);
                for (Object t : wrapped.toArray()) {
                    String sp = String.valueOf(Tiles.method(t.getClass(), "getTileSpec").invoke(t));
                    all.put(sp + "#plugin", t);
                }
            }
        } catch (Throwable t) { if (logged++ < 12) out.line("TILESTATE collect FAILED: " + Stage4.chain(t)); return; }
        if (!diagDone && !all.isEmpty()) { diagDone = true; diag(all); }
        for (Map.Entry<String, Object> e : all.entrySet()) {
            try { fixTile(e.getKey(), e.getValue()); }
            catch (Throwable t) { if (logged++ < 12) out.line("TILESTATE " + e.getKey() + " FAILED: " + Stage4.chain(t)); }
        }
    }

    /** One-time description of the first few tiles, so the next log shows what the plugin really reads. */
    private void diag(Map<String, Object> all) {
        int n = 0;
        for (Map.Entry<String, Object> e : all.entrySet()) {
            if (n >= 40) break;
            Object tile = e.getValue();
            if (tile == null) continue;
            try {
                StringBuilder b = new StringBuilder("TILESTATE diag ").append(e.getKey()).append(" tile=").append(tile.getClass().getName());
                Object s1 = null, s2 = null;
                try { s1 = Tiles.method(tile.getClass(), "getState").invoke(tile); s2 = Tiles.method(tile.getClass(), "getState").invoke(tile); } catch (Throwable t) { b.append(" getState FAILED ").append(t.getClass().getSimpleName()); }
                if (s1 != null) {
                    Field sf = specField(s1.getClass());
                    b.append(" state=").append(s1.getClass().getName()).append(" sameInstance=").append(s1 == s2);
                    b.append(" specField=").append(sf != null);
                    if (sf != null) b.append(" spec=").append(sf.get(s1));
                }
                b.append(" stateFields=").append(fieldsOf(tile.getClass()).length);
                out.line(b.toString());
            } catch (Throwable t) { out.line("TILESTATE diag " + e.getKey() + " FAILED: " + Stage4.chain(t)); }
            n++;
        }
    }

    private void fixTile(String key, Object tile) throws Exception {
        if (tile == null || key == null) return;
        String spec = key.endsWith("#plugin") ? key.substring(0, key.length() - 7) : key;
        boolean fixed = false;
        int stateNow = Integer.MIN_VALUE;
        for (Object st : states(tile)) {
            Field sf = specField(st.getClass());
            if (sf == null) {
                if (logged++ < 12) out.line("TILESTATE " + spec + " state " + st.getClass().getName() + " has no spec field");
                continue;
            }
            if (sf.get(st) == null) {
                sf.set(st, spec);
                fixed = true;
                fixedTotal++;
                if (logged++ < 12) out.line("TILESTATE " + spec + " spec was null in " + st.getClass().getName() + ", set");
            }
            Field nf = intField(st.getClass(), "state");
            if (nf != null && stateNow == Integer.MIN_VALUE) stateNow = nf.getInt(st);
        }
        Integer before = lastState.get(tile);
        lastState.put(tile, stateNow);
        // The NPE happens in the update that follows a change, so a spec fixed after a change needs one more update.
        if (fixed && (before == null || before != stateNow)) refresh(spec, tile);
    }

    private void refresh(String spec, Object tile) {
        try {
            Method m = Tiles.method(tile.getClass(), "refreshState");
            m.invoke(tile);
            if (logged++ < 12) out.line("TILESTATE " + spec + " refreshed (total fixed " + fixedTotal + ")");
        } catch (Throwable t) {
            if (logged++ < 12) out.line("TILESTATE " + spec + " refresh FAILED: " + Stage4.chain(t));
        }
    }

    /** The State objects held by a tile: getState() plus any field (mState, mTmpState) that holds one. */
    private java.util.ArrayList<Object> states(Object tile) throws Exception {
        java.util.ArrayList<Object> result = new java.util.ArrayList<Object>();
        try {
            Object s = Tiles.method(tile.getClass(), "getState").invoke(tile);
            if (s != null && specField(s.getClass()) != null) result.add(s);
        } catch (Throwable ignored) { }
        for (Field f : fieldsOf(tile.getClass())) {
            Object v = f.get(tile);
            if (v == null || containsSame(result, v)) continue;
            if (specField(v.getClass()) != null) result.add(v);
        }
        return result;
    }

    private static boolean containsSame(java.util.ArrayList<Object> list, Object o) {
        for (Object x : list) if (x == o) return true;
        return false;
    }

    private Field[] fieldsOf(Class<?> c) {
        Field[] cached = stateFields.get(c);
        if (cached != null) return cached;
        java.util.ArrayList<Field> list = new java.util.ArrayList<Field>();
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                String n = f.getType().getSimpleName();
                if (!n.endsWith("State") && !n.equals("Object")) continue; // State, BooleanState, ...
                try { f.setAccessible(true); list.add(f); } catch (Throwable ignored) { }
            }
        }
        Field[] arr = list.toArray(new Field[0]);
        stateFields.put(c, arr);
        return arr;
    }

    private Field specField(Class<?> c) {
        Field[] cached = specFields.get(c);
        if (cached != null) return cached.length == 0 ? null : cached[0];
        Field found = null;
        for (Class<?> k = c; k != null && k != Object.class && found == null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField("spec");
                if (f.getType() == String.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) { f.setAccessible(true); found = f; }
            } catch (NoSuchFieldException ignored) { } catch (Throwable ignored) { }
        }
        specFields.put(c, found == null ? new Field[0] : new Field[] { found });
        return found;
    }

    private static Field intField(Class<?> c, String name) {
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                if (f.getType() == int.class) { f.setAccessible(true); return f; }
            } catch (Throwable ignored) { }
        }
        return null;
    }
}
