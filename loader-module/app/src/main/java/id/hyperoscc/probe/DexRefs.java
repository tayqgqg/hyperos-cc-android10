package id.hyperoscc.probe;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Enumeration;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads field references (field_ids) straight from the plugin's dex files, so enum constants and static fields the plugin expects
 * from the host contract (e.g. ControlCenterContent$ExpandState.COLLAPSED) are listed without decompiling. Never throws.
 */
final class DexRefs {
    private DexRefs() {}

    static void fields(String apk, String classPrefix, int max, Contract.Sink out) {
        TreeSet<String> found = new TreeSet<String>();
        try {
            ZipFile z = new ZipFile(apk);
            try {
                Enumeration<? extends ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    String n = e.getName();
                    if (n.indexOf('/') >= 0 || !n.startsWith("classes") || !n.endsWith(".dex")) continue;
                    InputStream in = z.getInputStream(e);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream(Math.max(1024, (int) e.getSize()));
                    byte[] buf = new byte[65536]; int r;
                    while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                    in.close();
                    scan(ByteBuffer.wrap(bo.toByteArray()).order(ByteOrder.LITTLE_ENDIAN), classPrefix, found);
                }
            } finally { z.close(); }
        } catch (Throwable t) { out.line("DEXREF failed: " + t); return; }
        int n = 0;
        for (String s : found) { if (n++ >= max) { out.line("DEXREF ... (" + found.size() + " total)"); break; } out.line("DEXREF field " + s); }
        if (found.isEmpty()) out.line("DEXREF no fields found for prefix " + classPrefix);
    }


    /** Lists every method the plugin references on classes under prefix and checks each against the stub class (by reflection): MISSING, wrong static-ness, wrong return type. */
    static void methods(String apk, String classPrefix, ClassLoader loader, Contract.Sink out) {
        TreeSet<String> refs = new TreeSet<String>();
        try {
            ZipFile z = new ZipFile(apk);
            try {
                Enumeration<? extends ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    String n = e.getName();
                    if (n.indexOf('/') >= 0 || !n.startsWith("classes") || !n.endsWith(".dex")) continue;
                    InputStream in = z.getInputStream(e);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream(Math.max(1024, (int) e.getSize()));
                    byte[] buf = new byte[65536]; int r;
                    while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                    in.close();
                    ByteBuffer b = ByteBuffer.wrap(bo.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
                    int strOff = b.getInt(0x3C), typeOff = b.getInt(0x44), protoOff = b.getInt(0x4C), mSize = b.getInt(0x58), mOff = b.getInt(0x5C);
                    for (int i = 0; i < mSize; i++) {
                        int p = mOff + 8 * i;
                        int cls = b.getShort(p) & 0xFFFF, proto = b.getShort(p + 2) & 0xFFFF, name = b.getInt(p + 4);
                        String c = typeDesc(b, strOff, typeOff, cls);
                        if (c == null || !c.startsWith(classPrefix)) continue;
                        int pp = protoOff + 12 * proto;
                        String ret = typeDesc(b, strOff, typeOff, b.getInt(pp + 4));
                        int plist = b.getInt(pp + 8);
                        StringBuilder sb = new StringBuilder("(");
                        if (plist != 0) { int cnt = b.getInt(plist); for (int k = 0; k < cnt; k++) sb.append(typeDesc(b, strOff, typeOff, b.getShort(plist + 4 + 2 * k) & 0xFFFF)); }
                        sb.append(")").append(ret);
                        refs.add(c + "#" + str(b, strOff, name) + sb);
                    }
                }
            } finally { z.close(); }
        } catch (Throwable t) { out.line("STUBCHK failed: " + t); return; }
        int bad = 0;
        for (String ref : refs) {
            try {
                int h = ref.indexOf('#'), par = ref.indexOf('(');
                String cd = ref.substring(0, h), mn = ref.substring(h + 1, par), sig = ref.substring(par);
                Class<?> k = Class.forName(cd.substring(1, cd.length() - 1).replace('/', '.'), false, loader);
                boolean found = false; String why = "MISSING";
                for (Class<?> cc = k; cc != null && !found; cc = cc.getSuperclass()) {
                    java.util.ArrayList<Class<?>> todo = new java.util.ArrayList<Class<?>>();
                    todo.add(cc);
                    for (int q = 0; q < todo.size() && !found; q++) {
                        Class<?> t = todo.get(q);
                        for (java.lang.reflect.Method m : t.getDeclaredMethods()) {
                            if (!m.getName().equals(mn) || !sigOf(m).equals(sig)) continue;
                            boolean st = java.lang.reflect.Modifier.isStatic(m.getModifiers());
                            boolean wantStatic = mn.endsWith("$default");
                            if (st != wantStatic) { why = "static=" + st + " expected " + wantStatic; continue; }
                            found = true; break;
                        }
                        for (Class<?> i2 : t.getInterfaces()) todo.add(i2);
                    }
                }
                if (!found) { bad++; out.line("STUBCHK " + why + " " + ref); }
            } catch (Throwable t) { bad++; out.line("STUBCHK ERROR " + ref + " -> " + t); }
        }
        out.line("STUBCHK checked " + refs.size() + " method refs, problems: " + bad);
    }

    private static String sigOf(java.lang.reflect.Method m) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : m.getParameterTypes()) sb.append(desc(p));
        return sb.append(")").append(desc(m.getReturnType())).toString();
    }

    private static String desc(Class<?> c) {
        if (c.isArray()) return "[" + desc(c.getComponentType());
        if (c == int.class) return "I"; if (c == boolean.class) return "Z"; if (c == long.class) return "J"; if (c == float.class) return "F";
        if (c == double.class) return "D"; if (c == byte.class) return "B"; if (c == char.class) return "C"; if (c == short.class) return "S"; if (c == void.class) return "V";
        return "L" + c.getName().replace('.', '/') + ";";
    }

    private static void scan(ByteBuffer b, String prefix, TreeSet<String> sink) {
        int strOff = b.getInt(0x3C), typeOff = b.getInt(0x44), fieldSize = b.getInt(0x50), fieldOff = b.getInt(0x54);
        for (int i = 0; i < fieldSize; i++) {
            int p = fieldOff + 8 * i;
            int cls = b.getShort(p) & 0xFFFF, type = b.getShort(p + 2) & 0xFFFF, name = b.getInt(p + 4);
            String c = typeDesc(b, strOff, typeOff, cls);
            if (c == null || !c.startsWith(prefix)) continue;
            sink.add(c + "." + str(b, strOff, name) + " : " + typeDesc(b, strOff, typeOff, type));
        }
    }

    private static String typeDesc(ByteBuffer b, int strOff, int typeOff, int idx) { return str(b, strOff, b.getInt(typeOff + 4 * idx)); }

    private static String str(ByteBuffer b, int strOff, int idx) {
        int p = b.getInt(strOff + 4 * idx);
        while ((b.get(p) & 0x80) != 0) p++; // skip uleb128 utf16 length
        p++;
        int q = p;
        while (b.get(q) != 0) q++;
        byte[] a = new byte[q - p];
        for (int i = 0; i < a.length; i++) a[i] = b.get(p + i);
        try { return new String(a, "UTF-8"); } catch (Throwable t) { return "?"; }
    }
}
