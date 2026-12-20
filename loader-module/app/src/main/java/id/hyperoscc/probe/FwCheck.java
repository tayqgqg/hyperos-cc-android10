package id.hyperoscc.probe;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Verifies, by reflection on the device's own framework, every class/field/method the plugin references (FwRefs). Read-only. Never throws. */
final class FwCheck {
    private final Contract.Sink out;
    private final String tag;
    FwCheck(Contract.Sink out) { this(out, "FWM"); }
    FwCheck(Contract.Sink out, String tag) { this.out = out; this.tag = tag; }

    void run(ClassLoader host) { run(host, null); }

    /** @param only if non-null, check just these class names (dotted). */
    void run(ClassLoader host, java.util.Set<String> only) {
        int total = 0, bad = 0, classesMissing = 0;
        String cur = null; Class<?> c = null; boolean curMissing = false;
        for (String row : FwRefs.ROWS) {
            try {
                String[] p = row.split("\\|", 4);
                if (!p[0].equals(cur)) {
                    cur = p[0]; curMissing = false;
                    String name = cur.substring(1, cur.length() - 1).replace('/', '.');
                    if (only != null && !only.contains(name)) { c = null; curMissing = true; continue; }
                    try { c = Class.forName(name, false, host); } catch (Throwable t) { c = null; curMissing = true; classesMissing++; }
                }
                if (curMissing) continue;
                total++;
                String problem = "F".equals(p[1]) ? checkField(c, p[2]) : checkMethod(c, p[2], p[3], host);
                if (problem != null) { bad++; out.line(tag + " " + c.getName() + " " + p[1] + " " + p[2] + " " + p[3] + "  -> " + problem); }
            } catch (Throwable t) { bad++; out.line(tag + " check error: " + t); }
        }
        out.line(tag + " members checked on present classes: " + total + ", problems: " + bad + " (classes missing and skipped: " + classesMissing + ")");
    }

    private static String checkField(Class<?> c, String name) {
        return hasField(c, name) ? null : "MISSING field";
    }

    private static boolean hasField(Class<?> c, String n) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { k.getDeclaredField(n); return true; } catch (NoSuchFieldException ignored) {}
            for (Class<?> i : k.getInterfaces()) if (hasField(i, n)) return true;
        }
        return false;
    }

    private static String checkMethod(Class<?> c, String name, String desc, ClassLoader cl) {
        int close = desc.indexOf(')');
        List<Class<?>> params = new ArrayList<Class<?>>();
        try {
            parse(desc.substring(1, close), params, cl);
        } catch (Throwable t) { return "param type missing: " + t.getMessage(); }
        Class<?>[] ps = params.toArray(new Class<?>[0]);
        if ("<init>".equals(name)) {
            try { Constructor<?> k = c.getDeclaredConstructor(ps); return null; } catch (NoSuchMethodException e) { return "MISSING constructor"; }
        }
        Class<?> ret = null;
        try { List<Class<?>> r = new ArrayList<Class<?>>(); parse(desc.substring(close + 1), r, cl); ret = r.get(0); } catch (Throwable ignored) {}
        Method m = find(c, name, ps);
        if (m == null) return "MISSING method";
        if (ret != null && !ret.equals(m.getReturnType())) return "RETURN differs: device has " + m.getReturnType().getName();
        return null;
    }

    private static Method find(Class<?> c, String n, Class<?>[] ps) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try { return k.getDeclaredMethod(n, ps); } catch (NoSuchMethodException ignored) {}
            for (Class<?> i : k.getInterfaces()) { Method m = find(i, n, ps); if (m != null) return m; }
        }
        return null;
    }

    /** Parses a run of JVM type descriptors ("ILjava/lang/String;[J") into classes. */
    static void parse(String s, List<Class<?>> into, ClassLoader cl) throws ClassNotFoundException {
        int i = 0;
        while (i < s.length()) {
            int dims = 0;
            while (s.charAt(i) == '[') { dims++; i++; }
            char ch = s.charAt(i);
            Class<?> t;
            if (ch == 'L') {
                int e = s.indexOf(';', i);
                t = Class.forName(s.substring(i + 1, e).replace('/', '.'), false, cl);
                i = e + 1;
            } else {
                switch (ch) {
                    case 'I': t = int.class; break; case 'J': t = long.class; break; case 'Z': t = boolean.class; break;
                    case 'F': t = float.class; break; case 'D': t = double.class; break; case 'B': t = byte.class; break;
                    case 'C': t = char.class; break; case 'S': t = short.class; break; case 'V': t = void.class; break;
                    default: throw new ClassNotFoundException("bad descriptor char " + ch);
                }
                i++;
            }
            for (int d = 0; d < dims; d++) t = Array.newInstance(t, 0).getClass();
            into.add(t);
        }
    }
}
