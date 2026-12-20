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
