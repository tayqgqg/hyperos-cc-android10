package id.hyperoscc.probe;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Stage 3 (read-only): with the bridge in place, use reflection on the real plugin classes to recover the exact
 * host contract. Nothing is instantiated or executed. Never throws.
 */
final class Contract {
    interface Sink { void line(String s); }

    private static final int MAX_IMPL_METHODS = 60;

    private final Sink out;
    Contract(Sink out) { this.out = out; }

    void run(ClassLoader plugin, ClassLoader bridge, List<String> names, String[] hostIfaces, String entry) {
        try {
            out.line("##### STAGE 3: contract recovery (reflection only) #####");
            dumpEntry(plugin, entry);
            List<Class<?>> loaded = loadAll(plugin, names);
            out.line("classes loaded for scan: " + loaded.size());
            for (String in : hostIfaces) scanIface(in, bridge, loaded);
            for (Class<?> c : loaded) {
                String n = c.getName();
                if (n.contains("ExpandState") || n.contains("ExpandChanged")) out.line("NAMEHIT " + n + (c.isEnum() ? " [enum]" : "") + (c.isInterface() ? " [interface]" : ""));
            }
        } catch (Throwable t) {
            out.line("contract scan crashed: " + brief(t));
        }
    }

    private void dumpEntry(ClassLoader plugin, String entry) {
        try {
            Class<?> c = plugin.loadClass(entry);
            StringBuilder chain = new StringBuilder();
            for (Class<?> s = c; s != null; s = s.getSuperclass()) chain.append(s.getName()).append(" < ");
            out.line("ENTRY chain: " + chain);
            for (Constructor<?> k : c.getDeclaredConstructors())
                out.line("ENTRY ctor: " + Modifier.toString(k.getModifiers()) + " " + Arrays.toString(k.getParameterTypes()));
            for (Method m : sorted(c.getDeclaredMethods())) out.line("ENTRY method: " + sig(m));
            Class<?> sup = c.getSuperclass();
            if (sup != null && !"java.lang.Object".equals(sup.getName())) {
                out.line("SUPER " + sup.getName() + " abstract=" + Modifier.isAbstract(sup.getModifiers()));
                for (Constructor<?> k : sup.getDeclaredConstructors())
                    out.line("SUPER ctor: " + Modifier.toString(k.getModifiers()) + " " + Arrays.toString(k.getParameterTypes()));
                for (Method m : sorted(sup.getDeclaredMethods())) out.line("SUPER method: " + sig(m));
            }
        } catch (Throwable t) { out.line("entry dump failed: " + brief(t)); }
    }

    private List<Class<?>> loadAll(ClassLoader plugin, List<String> names) {
        List<Class<?>> r = new ArrayList<Class<?>>();
        for (String n : names) {
            try { r.add(Class.forName(n, false, plugin)); } catch (Throwable ignored) {}
        }
        return r;
    }

    private void scanIface(String name, ClassLoader bridge, List<Class<?>> loaded) {
        Class<?> iface;
        try { iface = Class.forName(name, false, bridge); } catch (Throwable t) { out.line("IFACE " + name + " not loadable"); return; }
        String shortName = name.substring(name.lastIndexOf('.') + 1);
        List<Class<?>> impls = new ArrayList<Class<?>>();
        for (Class<?> c : loaded) {
            if (c != iface && iface.isAssignableFrom(c)) impls.add(c);
        }
        out.line("IFACE " + shortName + ": declared=" + iface.getDeclaredMethods().length + " implementers=" + impls.size()
            + (impls.size() > 6 ? " (first 6 shown)" : ""));
        for (int i = 0; i < impls.size() && i < 6; i++) {
            Class<?> impl = impls.get(i);
            out.line("  IMPL " + impl.getName() + (Modifier.isAbstract(impl.getModifiers()) ? " [abstract]" : "")
                + (impl.isEnum() ? " [enum]" : "") + (impl.isInterface() ? " [interface]" : ""));
            if (impl.isInterface() || Modifier.isAbstract(impl.getModifiers())) continue;
            checkImpl(iface, impl);
            if (shortName.equals("ControlCenterContent") || shortName.equals("ControlCenterPlugin")) { listImplSigs(iface, impl); listBridges(impl); listPublic(iface, impl); }
        }
        // Nested marker types (e.g. ExpandState): is anything in the plugin an implementer, and what shape is it?
        for (Class<?> n : iface.getDeclaredClasses()) {
            int cnt = 0; String first = "";
            for (Class<?> c : loaded) if (n.isAssignableFrom(c) && c != n) { cnt++; if (first.length() == 0) first = c.getName() + (c.isEnum() ? " [enum]" : ""); }
            out.line("  NESTED " + n.getSimpleName() + ": implementers=" + cnt + (cnt > 0 ? " e.g. " + first : ""));
        }
    }

    /** Every abstract method our stub declares must be implemented with a compatible signature; otherwise AbstractMethodError at run time. */
    private void checkImpl(Class<?> iface, Class<?> impl) {
        int ok = 0, missing = 0, retDiff = 0;
        for (Method im : iface.getMethods()) {
            if (!Modifier.isAbstract(im.getModifiers())) continue;
            Method found = null;
            try { found = impl.getMethod(im.getName(), im.getParameterTypes()); } catch (Throwable ignored) {}
            if (found == null || Modifier.isAbstract(found.getModifiers())) {
                missing++; out.line("    MISSING in impl: " + sig(im));
            } else if (!found.getReturnType().equals(im.getReturnType())
                       && !im.getReturnType().isAssignableFrom(found.getReturnType())) {
                retDiff++; out.line("    RETURN differs: stub " + sig(im) + "  impl returns " + found.getReturnType().getName());
            } else ok++;
        }
        out.line("    contract check: ok=" + ok + " missing=" + missing + " returnDiff=" + retDiff);
    }

    /** Exact signatures the implementer has for each method the stub declares (reveals real return types, e.g. getExpandState). */
    private void listImplSigs(Class<?> iface, Class<?> impl) {
        for (Method im : iface.getMethods()) {
            if (!Modifier.isAbstract(im.getModifiers())) continue;
            try { out.line("    impl sig: " + sig(impl.getMethod(im.getName(), im.getParameterTypes()))); } catch (Throwable ignored) {}
        }
    }

    /** Compiler-generated bridge methods prove the erased signature of the interface the class was compiled against. */
    private void listBridges(Class<?> impl) {
        int n = 0;
        for (Method m : sorted(impl.getDeclaredMethods())) if (m.isBridge()) { out.line("    BRIDGE " + sig(m)); n++; }
        out.line("    bridge methods: " + n);
    }

    /** Public, non-synthetic methods of the implementer that the stub does not declare: candidates the stub still lacks. */
    private void listPublic(Class<?> iface, Class<?> impl) {
        Set<String> known = new HashSet<String>();
        for (Method m : iface.getMethods()) known.add(m.getName() + Arrays.toString(m.getParameterTypes()));
        Set<String> skip = new HashSet<String>(Arrays.asList("equals", "hashCode", "toString", "getClass", "notify", "notifyAll", "wait"));
        TreeSet<String> extra = new TreeSet<String>();
        for (Method m : impl.getDeclaredMethods()) {
            if (!Modifier.isPublic(m.getModifiers()) || m.isSynthetic() || m.isBridge() || skip.contains(m.getName())) continue;
            if (!known.contains(m.getName() + Arrays.toString(m.getParameterTypes()))) extra.add(sig(m));
        }
        out.line("    public methods not in stub: " + extra.size());
        int n = 0;
        for (String s : extra) { if (n++ >= MAX_IMPL_METHODS) { out.line("    ..."); break; } out.line("    + " + s); }
    }

    private static List<Method> sorted(Method[] ms) {
        List<Method> l = new ArrayList<Method>(Arrays.asList(ms));
        Collections.sort(l, new java.util.Comparator<Method>() {
            @Override public int compare(Method a, Method b) { return sig(a).compareTo(sig(b)); }
        });
        return l;
    }

    static String sig(Method m) {
        StringBuilder sb = new StringBuilder();
        sb.append(Modifier.toString(m.getModifiers())).append(' ').append(m.getReturnType().getName()).append(' ').append(m.getName()).append('(');
        Class<?>[] p = m.getParameterTypes();
        for (int i = 0; i < p.length; i++) { if (i > 0) sb.append(", "); sb.append(p[i].getName()); }
        return sb.append(')').toString();
    }

    private static String brief(Throwable t) {
        String m = t.getMessage();
        if (m != null) { int i = m.indexOf('\n'); if (i >= 0) m = m.substring(0, i); if (m.length() > 160) m = m.substring(0, 160); }
        return t.getClass().getName() + ": " + m;
    }
}
