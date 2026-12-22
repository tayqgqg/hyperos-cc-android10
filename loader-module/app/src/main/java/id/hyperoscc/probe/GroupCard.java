package id.hyperoscc.probe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;

/**
 * v0.39.80: connectivity card. It is drawn in the overlay of the "airplane" tile (saved as 2x2), so the plugin moves,
 * removes and animates it like any other item. Contents: files/hypercc_group, one tile spec per line, the first four are shown.
 */
final class GroupCard extends View {
    static final String HOST = "airplane";
    private static final String FILE = "hypercc_group";

    private final Context sysui;
    private final Contract.Sink out;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<String> specs = new ArrayList<String>();

    GroupCard(Context sysui, Contract.Sink out) {
        super(sysui);
        this.sysui = sysui; this.out = out;
        reload();
    }

    private boolean solid;
    void setSolid(boolean value) { if (solid != value) { solid = value; invalidate(); } }

    void reload() { specs.clear(); specs.addAll(load(sysui)); invalidate(); }

    static ArrayList<String> load(Context sysui) {
        ArrayList<String> list = new ArrayList<String>();
        try {
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.FileReader(new File(sysui.getFilesDir(), FILE)));
            try { for (String s = in.readLine(); s != null; s = in.readLine()) if (s.length() > 0) list.add(s); }
            finally { in.close(); }
        } catch (java.io.IOException none) {
            for (String s : new String[] { "airplane", "wifi", "cell", "bt" }) list.add(s);
        }
        return list;
    }

    static void save(Context sysui, ArrayList<String> list) throws java.io.IOException {
        java.io.FileWriter w = new java.io.FileWriter(new File(sysui.getFilesDir(), FILE));
        try { for (String s : list) w.write(s + "\n"); } finally { w.close(); }
    }

    static Object tile(Context sysui, String spec) throws Exception {
        Object tile = Tiles.map(Tiles.realHost(sysui)).get(spec);
        return tile != null ? tile : Cards.REAL.get(spec);
    }

    static Object value(Object o, String name) throws IllegalAccessException {
        try { Field f = o.getClass().getField(name); return f.get(o); }
        catch (NoSuchFieldException e) { return null; }
    }

    private static final String SHARE = "custom(com.miui.mishare.connectivity/.tile.MiShareTileService)";

    /** True when the card is wider than tall enough for one row only. */
    private boolean oneRow() { return getHeight() < getWidth() * 0.7f; }

    /** What is drawn, in circle order: airplane, Wi-Fi and data large, then up to four small ones. */
    private ArrayList<String> shownSpecs() {
        if (oneRow()) return new ArrayList<String>(specs.subList(0, Math.min(4, specs.size())));
        ArrayList<String> list = new ArrayList<String>();
        for (String s : new String[] { "airplane", "wifi", "cell" }) if (specs.contains(s)) list.add(s);
        for (String s : specs) if (!list.contains(s)) list.add(s);
        for (String s : new String[] { "hotspot", SHARE }) if (!list.contains(s)) list.add(s);
        return new ArrayList<String>(list.subList(0, Math.min(7, list.size())));
    }

    /** Index of the circle under the point (card coordinates), or -1. */
    int hit(float x, float y) {
        for (int i = 0; i < shownSpecs().size(); i++) {
            float[] c = circle(i);
            if (Math.hypot(x - c[0], y - c[1]) <= c[2] * 1.15f) return i;
        }
        return -1;
    }

    private float[] circle(int i) {
        float w = getWidth(), h = getHeight();
        if (oneRow()) return new float[] { w * (0.125f + 0.25f * i), h * 0.5f, Math.min(w * 0.1f, h * 0.36f) };
        if (i < 3) return new float[] { w * (i % 2 == 0 ? 0.29f : 0.71f), h * (i < 2 ? 0.29f : 0.71f), Math.min(w, h) * 0.18f };
        int k = i - 3;
        return new float[] { w * (k % 2 == 0 ? 0.615f : 0.805f), h * (k < 2 ? 0.615f : 0.805f), Math.min(w, h) * 0.082f };
    }

    private Object tileOrCreate(String spec) throws Exception {
        Object tile = tile(sysui, spec);
        if (tile != null || Cards.REAL.containsKey(spec)) return tile;
        try {
            tile = Tiles.create(Tiles.realHost(sysui), spec);
            if (tile != null) Tiles.method(tile.getClass(), "setListening", Object.class, boolean.class).invoke(tile, this, true);
        } catch (Throwable t) { out.line("GROUP create " + spec + " FAILED: " + Stage4.chain(t)); }
        Cards.REAL.put(spec, tile); // also remembers a failure
        return tile;
    }

    void click(int i) {
        String spec = shownSpecs().get(i);
        try {
            Object tile = tileOrCreate(spec);
            if (tile == null) return;
            Tiles.method(tile.getClass(), "click").invoke(tile);
            out.line("GROUP click " + spec);
        } catch (Throwable t) { out.line("GROUP click " + spec + " FAILED: " + Stage4.chain(t)); }
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), r = Math.min(w, h) * (w > 300 && h > 300 ? 0.155f : 0.3f);
        paint.setColor(solid ? 0xFF48484A : 0x59000000); // translucent dark, like the media card
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        ArrayList<String> shown = shownSpecs();
        int places = oneRow() ? shown.size() : 7;
        for (int i = 0; i < places; i++) {
            float[] c = circle(i);
            String spec = i < shown.size() ? shown.get(i) : null;
            boolean on = false, small = !oneRow() && i >= 3;
            Drawable d = null;
            try {
                Object tile = spec == null ? null : tileOrCreate(spec);
                if (tile != null) {
                    Object state = Tiles.method(tile.getClass(), "getState").invoke(tile);
                    on = Integer.valueOf(2).equals(value(state, "state"));
                    String glyph = SHARE.equals(spec) ? "share" : spec;
                    if (IosIcon.has(glyph)) d = IosIcon.any(glyph);
                    else {
                        Object icon = value(state, "icon"), supplier = value(state, "iconSupplier");
                        if (supplier instanceof java.util.function.Supplier) icon = ((java.util.function.Supplier<?>) supplier).get();
                        if (icon != null) d = (Drawable) Tiles.method(icon.getClass(), "getDrawable", Context.class).invoke(icon, sysui);
                        if (d != null && d.getConstantState() != null) d = d.getConstantState().newDrawable().mutate();
                    }
                }
            } catch (Throwable ignored) { }
            paint.setColor(!on ? 0x26FFFFFF : "cell".equals(spec) ? 0xFF34C759 : 0xFF2B7BFF);
            canvas.drawCircle(c[0], c[1], c[2], paint);
            if (d == null) continue;
            int half = Math.round(c[2] * 0.55f);
            d.setBounds(Math.round(c[0]) - half, Math.round(c[1]) - half, Math.round(c[0]) + half, Math.round(c[1]) + half);
            d.setTint(0xFFFFFFFF);
            canvas.save();
            if ("airplane".equals(spec)) canvas.rotate(90, c[0], c[1]);
            d.draw(canvas);
            canvas.restore();
            if (small && !on && ("bt".equals(spec) || "hotspot".equals(spec))) {
                paint.setColor(0xFFFFFFFF);
                paint.setStrokeWidth(c[2] * 0.14f);
                canvas.drawLine(c[0] - half, c[1] - half, c[0] + half, c[1] + half, paint);
            }
        }
        if (!solid) return;
        float d = getResources().getDisplayMetrics().density, bx = w - 14.5f * d, by = 14.5f * d;
        paint.setColor(0xFFFF3B30);
        canvas.drawCircle(bx, by, 9.5f * d, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(bx - 5 * d, by - d, bx + 5 * d, by + d, d, d, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3 * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawArc(w - 36 * d, h - 36 * d, w - 6 * d, h - 6 * d, 15, 60, false, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
