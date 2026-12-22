package id.hyperoscc.probe;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.util.HashMap;
import java.util.Map;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import de.robv.android.xposed.XposedBridge;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** v0.42.0: "Cari Kontrol" sheet for the edit mode: search, sections of round controls, Kustomisasi rows. */
final class Gallery {
    private Gallery() { }

    private static final String[] SECTIONS = { "Layar & Kecerahan", "Suara & Fokus", "Alat", "Konektivitas", "Aplikasi" };
    private static final String[][] KNOWN = {
        { "autobrightness", "papermode", "night", "reduce_brightness", "dark" },
        { "mute", "vibrate", "quietmode", "dnd" },
        { "flashlight", "screenshot", "screenrecord", "screenlock", "caffeine", "batterysaver", "batterysaver_ultra", "rotation", "scanner" },
        { "wifi", "cell", "bt", "airplane", "hotspot", "gps", "location", "nfc", "cast", "sync", "vpn" } };
    private static View sheet;
    private static final Map<String, Object> temp = new HashMap<String, Object>();

    /** The running tile for this spec, or a temporary one that is destroyed when the sheet closes. */
    private static Object tile(Context c, String spec) {
        try {
            Object host = Tiles.realHost(c);
            Object t = Tiles.map(host).get(spec);
            if (t != null) return t;
            if (!temp.containsKey(spec)) {
                t = Tiles.create(host, spec);
                temp.put(spec, t);
                if (t != null) Tiles.method(t.getClass(), "refreshState").invoke(t);
            }
            return temp.get(spec);
        } catch (Throwable e) { return null; }
    }

    private static Object state(Context c, String spec, String field) {
        try {
            Object t = tile(c, spec);
            return t == null ? null : GroupCard.value(Tiles.method(t.getClass(), "getState").invoke(t), field);
        } catch (Throwable e) { return null; }
    }

    private static Drawable icon(Context c, String spec) {
        try {
            Object icon = state(c, spec, "icon"), supplier = state(c, spec, "iconSupplier");
            if (supplier instanceof java.util.function.Supplier) icon = ((java.util.function.Supplier<?>) supplier).get();
            Drawable d = icon == null ? null : (Drawable) Tiles.method(icon.getClass(), "getDrawable", Context.class).invoke(icon, c);
            if (d == null && spec.startsWith("custom(")) {
                ComponentName n = ComponentName.unflattenFromString(spec.substring(7, spec.length() - 1));
                d = c.getPackageManager().getServiceInfo(n, 0).loadIcon(c.getPackageManager());
            }
            if (d == null) return null;
            if (d.getConstantState() != null) d = d.getConstantState().newDrawable().mutate();
            d.setTint(0xFFFFFFFF);
            return d;
        } catch (Throwable e) { return null; }
    }

    static boolean open() { return sheet != null; }

    static void show(final Live live) {
        final Context c = live.context();
        final LinearLayout outer = column(c);
        outer.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), 0);
        outer.setBackground(round(c, 0xF5121214, 30));

        View handle = new View(c);
        handle.setBackground(round(c, 0x88FFFFFF, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(c, 40), dp(c, 5));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        outer.addView(handle, hp);

        LinearLayout top = new LinearLayout(c);
        top.setPadding(0, dp(c, 12), 0, dp(c, 6));
        final EditText search = new EditText(c);
        search.setHint("\u2315  Cari Kontrol");
        search.setSingleLine(true);
        search.setTextColor(0xFFFFFFFF);
        search.setHintTextColor(0x99FFFFFF);
        search.setTextSize(15);
        search.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        search.setBackground(round(c, 0x33FFFFFF, 14));
        top.addView(search, new LinearLayout.LayoutParams(0, dp(c, 42), 1f));
        TextView x = text(c, "\u2715", 16, 0xFFFFFFFF);
        x.setGravity(Gravity.CENTER);
        x.setBackground(round(c, 0x33FFFFFF, 21));
        x.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(dp(c, 42), dp(c, 42));
        xp.leftMargin = dp(c, 10);
        top.addView(x, xp);
        outer.addView(top);

        final LinearLayout box = column(c);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(box);
        outer.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) { }
            @Override public void afterTextChanged(Editable s) { fill(live, box, s.toString().trim().toLowerCase()); }
        });
        fill(live, box, "");
        // tile states arrive asynchronously: draw once more when the icons are ready
        box.postDelayed(new Runnable() {
            @Override public void run() { fill(live, box, search.getText().toString().trim().toLowerCase()); }
        }, 700);

        int h = (int) (c.getResources().getDisplayMetrics().heightPixels * 0.92f);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, h, 2014,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM;
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(outer, lp);
        sheet = outer;
    }

    static void close() {
        if (sheet == null) return;
        try { ((WindowManager) sheet.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(sheet); }
        catch (Throwable ignored) { }
        sheet = null;
        for (Object t : temp.values()) {
            if (t == null) continue;
            try { Tiles.method(t.getClass(), "destroy").invoke(t); }
            catch (Throwable ignored) { }
        }
        temp.clear();
    }

    private static void fill(final Live live, final LinearLayout box, final String query) {
        final Context c = box.getContext();
        box.removeAllViews();
        if (query.length() == 0) {
            box.addView(heading(c, "Kustomisasi"));
            TextView row = text(c, "Pulau musik                                Sesuaikan  \u203a", 15, 0xFFFFFFFF);
            row.setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16));
            row.setBackground(round(c, 0x26FFFFFF, 18));
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { close(); PillSheet.start(live); }
            });
            box.addView(row);
        }
        final List<String> active = active(c);
        List<String> all = available(c, active);
        for (int s = 0; s < SECTIONS.length; s++) {
            LinearLayout line = null;
            int n = 0;
            for (final String spec : all) {
                if (section(spec) != s) continue;
                String label = label(c, spec);
                if (!label.toLowerCase().contains(query)) continue;
                if (n == 0) box.addView(heading(c, SECTIONS[s]));
                if (n % 4 == 0) { line = new LinearLayout(c); box.addView(line); }
                n++;
                final boolean on = active.contains(spec);
                LinearLayout cell = column(c);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(0, dp(c, 8), 0, dp(c, 8));
                FrameLayout dot = new FrameLayout(c);
                dot.setBackground(round(c, on ? 0xFF0A84FF : 0x40FFFFFF, 30));
                Drawable d = icon(c, spec);
                if (d != null) {
                    ImageView image = new ImageView(c);
                    image.setImageDrawable(d);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    dot.addView(image, new FrameLayout.LayoutParams(dp(c, 28), dp(c, 28), Gravity.CENTER));
                } else {
                    TextView letter = text(c, label.substring(0, 1).toUpperCase(), 20, 0xFFFFFFFF);
                    letter.setGravity(Gravity.CENTER);
                    dot.addView(letter, new FrameLayout.LayoutParams(-1, -1));
                }
                cell.addView(dot, new LinearLayout.LayoutParams(dp(c, 60), dp(c, 60)));
                TextView name = text(c, label, 11, 0xFFFFFFFF);
                name.setGravity(Gravity.CENTER);
                name.setMaxLines(2);
                name.setPadding(0, dp(c, 6), 0, 0);
                cell.addView(name, new LinearLayout.LayoutParams(-1, -2));
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        toggle(c, spec);
                        fill(live, box, query);
                    }
                });
                line.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
            }
            while (line != null && line.getChildCount() < 4) line.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        box.addView(new View(c), new LinearLayout.LayoutParams(-1, dp(c, 40)));
    }

    private static List<String> active(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), "sysui_qs_tiles");
        List<String> out = new ArrayList<String>();
        if (s != null) for (String p : s.split(",")) if (p.length() > 0) out.add(p);
        return out;
    }

    private static List<String> available(Context c, List<String> active) {
        List<String> out = new ArrayList<String>(active);
        for (String res : new String[] { "miui_quick_settings_tiles_stock", "quick_settings_tiles_stock" }) {
            int id = c.getResources().getIdentifier(res, "string", "com.android.systemui");
            if (id != 0) for (String p : c.getString(id).split(",")) if (p.length() > 0 && !out.contains(p)) out.add(p);
        }
        return out;
    }

    private static void toggle(Context c, String spec) {
        List<String> before = active(c);
        List<String> after = new ArrayList<String>(before);
        if (!after.remove(spec)) after.add(spec);
        if (after.isEmpty()) return;
        try {
            Object host = Tiles.realHost(c);
            Tiles.method(host.getClass(), "changeTiles", List.class, List.class).invoke(host, before, after);
            StringBuilder sb = new StringBuilder();
            for (String s : after) sb.append(s).append('\n');
            FileOutputStream f = new FileOutputStream("/data/user_de/0/com.android.systemui/files/hypercc_tiles");
            try { f.write(sb.toString().getBytes("UTF-8")); } finally { f.close(); }
        } catch (Throwable t) { XposedBridge.log("HyperCC: gallery toggle " + spec + " failed: " + t); }
    }

    private static int section(String spec) {
        for (int s = 0; s < KNOWN.length; s++) if (Arrays.asList(KNOWN[s]).contains(spec)) return s;
        return SECTIONS.length - 1;
    }

    private static String label(Context c, String spec) {
        if (spec.startsWith("custom(")) {
            try {
                ComponentName n = ComponentName.unflattenFromString(spec.substring(7, spec.length() - 1));
                return String.valueOf(c.getPackageManager().getServiceInfo(n, 0).loadLabel(c.getPackageManager()));
            } catch (Throwable ignored) { return "Aplikasi"; }
        }
        Object real = state(c, spec, "label");
        if (real != null && real.toString().length() > 0) return real.toString();
        String[][] names = { { "cell", "Data seluler" }, { "bt", "Bluetooth" }, { "wifi", "Wi-Fi" }, { "airplane", "Mode pesawat" },
            { "flashlight", "Senter" }, { "autobrightness", "Kecerahan otomatis" }, { "papermode", "Mode baca" },
            { "night", "Mode gelap" }, { "quietmode", "Jangan ganggu" }, { "vibrate", "Getar" }, { "mute", "Senyap" },
            { "rotation", "Rotasi" }, { "batterysaver", "Penghemat baterai" }, { "screenlock", "Kunci layar" } };
        for (String[] n : names) if (n[0].equals(spec)) return n[1];
        return spec.length() == 0 ? "?" : Character.toUpperCase(spec.charAt(0)) + spec.substring(1).replace('_', ' ');
    }

    private static TextView heading(Context c, String s) {
        TextView t = text(c, s, 18, 0xFFFFFFFF);
        t.setPadding(dp(c, 4), dp(c, 18), 0, dp(c, 8));
        return t;
    }

    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private static GradientDrawable round(Context c, int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    private static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
}
