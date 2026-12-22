package id.hyperoscc.probe;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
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
import android.widget.SeekBar;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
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
            Drawable own = IosIcon.of(spec);
            if (own != null) return own;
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
            box.addView(custom(live, c));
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
        apply(c, before, after);
    }

    private static final String DIR = "/data/user_de/0/com.android.systemui/files/";
    private static final String BACKUP = "/sdcard/Download/hypercc_layout.txt";
    private static int blur = -1;
    private static int topMode = -1;
    private static int jiggle = -1;

    static int blur() {
        if (blur < 0) {
            try { blur = Math.max(0, Math.min(100, Integer.parseInt(read(DIR + "hypercc_blur").trim()))); }
            catch (Exception e) { blur = 100; }
        }
        return blur;
    }

    /** 0 = status bar line, 1 = above the controls, 2 = hidden. */
    static int topMode() {
        if (topMode < 0) topMode = !new File(DIR + "hypercc_header").exists() ? 2 : new File(DIR + "hypercc_header_status").exists() ? 0 : 1;
        return topMode;
    }

    private static void marker(String name, boolean on) throws Exception {
        File f = new File(DIR + name);
        if (on) f.createNewFile(); else f.delete();
    }

    /** iOS-style switch: green track when on, white knob. */
    private static final class Toggle extends View {
        boolean on;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Toggle(Context c, boolean on) { super(c); this.on = on; }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            paint.setColor(on ? 0xFF34C759 : 0x55FFFFFF);
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(on ? w - r : r, r, r * 0.85f, paint);
        }
    }

    private static void toggleRow(Context c, LinearLayout group, String label, boolean on, final Pick pick) {
        final Toggle toggle = new Toggle(c, on);
        LinearLayout line = new LinearLayout(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        line.addView(text(c, label, 15, 0xFFFFFFFF), new LinearLayout.LayoutParams(0, -2, 1f));
        line.addView(toggle, new LinearLayout.LayoutParams(dp(c, 50), dp(c, 30)));
        line.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { pick.pick(toggle.on ? 0 : 1); }
                catch (Exception e) { XposedBridge.log("HyperCC: switch failed: " + e); return; }
                toggle.on = !toggle.on;
                toggle.invalidate();
            }
        });
        group.addView(line);
    }

    private interface Pick { void pick(int index) throws Exception; }

    /** A row that unfolds its options underneath, the chosen one marked with a blue check. */
    private static void choice(final Context c, LinearLayout group, String label, final String[] names, int current, final Pick pick) {
        final TextView shown = value(c, names[current] + "  \u2304");
        final LinearLayout options = column(c);
        options.setVisibility(View.GONE);
        final TextView[] ticks = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            LinearLayout line = new LinearLayout(c);
            line.setPadding(dp(c, 16), dp(c, 13), dp(c, 16), dp(c, 13));
            ticks[i] = text(c, i == current ? "\u2713" : "", 15, 0xFF0A84FF);
            line.addView(ticks[i], new LinearLayout.LayoutParams(dp(c, 28), -2));
            line.addView(text(c, names[i], 15, 0xFFFFFFFF));
            line.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { pick.pick(index); }
                    catch (Exception e) { XposedBridge.log("HyperCC: setting failed: " + e); return; }
                    for (int k = 0; k < ticks.length; k++) ticks[k].setText(k == index ? "\u2713" : "");
                    shown.setText(names[index] + "  \u2304");
                }
            });
            options.addView(line);
        }
        group.addView(row(c, label, shown, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { options.setVisibility(options.getVisibility() == View.GONE ? View.VISIBLE : View.GONE); }
        }));
        group.addView(options);
    }

    static int jiggle() {
        if (jiggle < 0) {
            try { jiggle = Math.max(0, Math.min(2, Integer.parseInt(read(DIR + "hypercc_jiggle").trim()))); }
            catch (Exception e) { jiggle = 0; }
        }
        return jiggle;
    }

    private static Boolean ios;
    private static int press = -1;

    static boolean iosIcons() {
        if (ios == null) ios = new File(DIR + "hypercc_iosicons").exists();
        return ios;
    }

    static int press() {
        if (press < 0) {
            try { press = Math.max(0, Integer.parseInt(read(DIR + "hypercc_press").trim()) % PopAnim.NAMES.length); }
            catch (Exception e) { press = 0; }
        }
        return press;
    }

    private static boolean apply(Context c, List<String> before, List<String> after) {
        try {
            Object host = Tiles.realHost(c);
            Tiles.method(host.getClass(), "changeTiles", List.class, List.class).invoke(host, before, after);
            StringBuilder sb = new StringBuilder();
            for (String s : after) sb.append(s).append('\n');
            write(DIR + "hypercc_tiles", sb.toString());
            return true;
        } catch (Throwable t) { XposedBridge.log("HyperCC: gallery apply failed: " + t); return false; }
    }

    private static String read(String path) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"));
        try {
            StringBuilder sb = new StringBuilder();
            for (String l = r.readLine(); l != null; l = r.readLine()) sb.append(l).append('\n');
            return sb.toString();
        } finally { r.close(); }
    }

    private static void write(String path, String value) throws Exception {
        FileOutputStream f = new FileOutputStream(path);
        try { f.write(value.getBytes("UTF-8")); } finally { f.close(); }
    }

    private static View custom(final Live live, final Context c) {
        LinearLayout group = column(c);
        group.setBackground(round(c, 0x26FFFFFF, 18));

        choice(c, group, "Header", new String[] { "Baris bilah status", "Di atas kontrol", "Disembunyikan" }, topMode(), new Pick() {
            @Override public void pick(int i) throws Exception {
                File shown = new File(DIR + "hypercc_header"), status = new File(DIR + "hypercc_header_status");
                if (i == 2) shown.delete(); else shown.createNewFile();
                if (i == 0) status.createNewFile(); else status.delete();
                topMode = i;
            }
        });

        toggleRow(c, group, "Animasi pembukaan bawaan", new File(DIR + "hypercc_nocascade").exists(), new Pick() {
            @Override public void pick(int on) throws Exception { marker("hypercc_nocascade", on == 1); }
        });

        choice(c, group, "Animasi goyang", new String[] { "Mati", "Sedang", "Penuh" }, jiggle(), new Pick() {
            @Override public void pick(int i) throws Exception { jiggle = i; write(DIR + "hypercc_jiggle", String.valueOf(i)); }
        });

        toggleRow(c, group, "Ikon iOS", iosIcons(), new Pick() {
            @Override public void pick(int on) throws Exception { marker("hypercc_iosicons", on == 1); ios = on == 1; }
        });

        toggleRow(c, group, "Panel volume iOS", new File(DIR + "hypercc_iosvolume").exists(), new Pick() {
            @Override public void pick(int on) throws Exception { marker("hypercc_iosvolume", on == 1); }
        });

        toggleRow(c, group, "Menu daya diperluas", PowerMenu.enabled(), new Pick() {
            @Override public void pick(int on) throws Exception { marker("hypercc_powermenu", on == 1); }
        });

        group.addView(row(c, "Coba menu daya", value(c, "\u203a"), 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { close(); PowerMenu.show(c); }
        }));

        choice(c, group, "Animasi tahan tile", PopAnim.NAMES, press(), new Pick() {
            @Override public void pick(int i) throws Exception { press = i; write(DIR + "hypercc_press", String.valueOf(i)); }
        });

        final TextView percent = value(c, blur() + "%");
        group.addView(row(c, "Buram latar belakang", percent, 0xFFFFFFFF, null));
        SeekBar bar = new SeekBar(c);
        bar.setMax(100);
        bar.setProgress(blur());
        bar.setPadding(dp(c, 24), 0, dp(c, 24), dp(c, 14));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { blur = p; percent.setText(p + "%"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                try { write(DIR + "hypercc_blur", String.valueOf(blur)); }
                catch (Exception e) { XposedBridge.log("HyperCC: blur setting failed: " + e); }
            }
        });
        group.addView(bar);

        group.addView(row(c, "Pulau musik", value(c, "Sesuaikan  \u203a"), 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { close(); PillSheet.start(live); }
        }));

        final TextView exported = value(c, "\u203a");
        group.addView(row(c, "Ekspor tata letak", exported, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    StringBuilder sb = new StringBuilder();
                    for (String s : active(c)) sb.append(s).append('\n');
                    write(BACKUP, sb.toString());
                    exported.setText("Tersimpan di Download");
                } catch (Exception e) { exported.setText("Gagal"); XposedBridge.log("HyperCC: export failed: " + e); }
            }
        }));

        final TextView imported = value(c, "\u203a");
        group.addView(row(c, "Impor tata letak", imported, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    List<String> list = new ArrayList<String>();
                    for (String s : read(BACKUP).split("\n")) if (s.trim().length() > 0) list.add(s.trim());
                    imported.setText(!list.isEmpty() && apply(c, active(c), list) ? "Diterapkan" : "Gagal");
                } catch (Exception e) { imported.setText("File tidak ada"); }
            }
        }));

        final TextView reset = value(c, "\u203a");
        group.addView(row(c, "Atur ulang tata letak", reset, 0xFFFF453A, new View.OnClickListener() {
            private boolean armed;
            @Override public void onClick(View v) {
                if (!armed) { armed = true; reset.setText("Ketuk lagi"); return; }
                armed = false;
                List<String> list = new ArrayList<String>();
                for (String res : new String[] { "miui_quick_settings_tiles", "quick_settings_tiles" }) {
                    int id = c.getResources().getIdentifier(res, "string", "com.android.systemui");
                    if (id != 0 && list.isEmpty()) for (String s : c.getString(id).split(",")) if (s.length() > 0) list.add(s);
                }
                reset.setText(!list.isEmpty() && apply(c, active(c), list) ? "Selesai" : "Gagal");
            }
        }));
        return group;
    }

    private static TextView value(Context c, String s) { return text(c, s, 14, 0xAAFFFFFF); }

    private static View row(Context c, String label, TextView value, int color, View.OnClickListener click) {
        LinearLayout line = new LinearLayout(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16));
        line.addView(text(c, label, 15, color), new LinearLayout.LayoutParams(0, -2, 1f));
        line.addView(value);
        if (click != null) line.setOnClickListener(click);
        return line;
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
