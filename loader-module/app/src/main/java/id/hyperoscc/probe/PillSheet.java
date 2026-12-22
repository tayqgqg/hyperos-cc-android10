package id.hyperoscc.probe;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import com.example.musicisland.IslandController;
import java.util.HashMap;
import java.util.Map;

/**
 * "Pulau musik": a chip in the panel's edit mode opens a bottom sheet with all pill settings. Changes apply at once;
 * Batal restores what was there when the sheet opened. Keys are the ones in com.example.musicisland.Cfg.
 */
final class PillSheet {
    private static final String[] ANIM = { "iOS", "OxygenOS", "One UI", "HyperOS", "Pixel", "Tanpa animasi" };
    private static final int[] BG = { 0x000000, 0x1C1C1E, 0x0B1F3A, 0x2A0F2E, 0x0F2A1C, 0xFFFFFF };
    private static final int[] FG = { 0xFFFFFF, 0x000000, 0xD0D0D5, 0xFFE9B0, 0xBFE3FF, 0xFFC7D9 };
    private static final int[] ACCENT = { 0x1ED760, 0x0A84FF, 0xFF453A, 0xFF9F0A, 0xBF5AF2, 0xFFFFFF };

    private static View chip, sheet;
    private static Map<String, ?> before;

    /** live = the panel while it is in edit mode, otherwise null. */
    static void chip(final Live live) {
        if (live == null || sheet != null || Gallery.open()) {
            if (chip != null) { remove(chip); chip = null; }
            return;
        }
        if (chip != null) return;
        final Context c = live.context();
        TextView t = button(c, "+  Tambah Kontrol", false);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                live.closeForPill();
                remove(chip);
                chip = null;
                Gallery.show(live);
            }
        });
        add(c, t, -2, -2, dp(c, 24));
        chip = t;
    }

    static void start(Live live) {
        if (sheet != null || !IslandController.ready()) return;
        before = new HashMap<String, Object>(IslandController.store().getAll());
        IslandController.preview(true);
        open(live.context());
    }

    private static SharedPreferences sp() { return IslandController.store(); }

    private static void open(final Context c) {
        LinearLayout outer = new LinearLayout(c);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(c, 20), dp(c, 16), dp(c, 20), dp(c, 14));
        outer.setBackground(round(c, 0xF81C1C1E, 26));
        outer.addView(text(c, "Pulau musik", 18, 0xFFFFFFFF));

        ScrollView scroll = new ScrollView(c);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box);
        outer.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        section(c, box, "Posisi & ukuran");
        dragArea(c, box);
        slider(c, box, "Geser vertikal", "offset_dp", -60, 200, 0, " dp", 0);
        slider(c, box, "Skala keseluruhan", "size_pct", 70, 150, 100, " %", 0);
        section(c, box, "Pil kecil");
        slider(c, box, "Lebar pil", "pill_w_dp", 80, 300, 130, " dp", 0);
        slider(c, box, "Tinggi pil", "pill_h_dp", 24, 64, 34, " dp", 0);
        section(c, box, "Kartu (saat dibuka)");
        int maxCard = Math.round(c.getResources().getDisplayMetrics().widthPixels / c.getResources().getDisplayMetrics().density) - 16;
        slider(c, box, "Lebar kartu", "card_w_dp", 240, maxCard, 330, " dp", 1);
        slider(c, box, "Tinggi kartu", "card_h_dp", 120, 260, 165, " dp", 1);
        section(c, box, "Warna");
        colors(c, box, "Latar pil", "bg_rgb", BG);
        toggle(c, box, "Gradien warna dari sampul album", "gradient", true);
        slider(c, box, "Opasitas latar", "bg_alpha", 30, 100, 100, " %", 0);
        colors(c, box, "Teks & ikon", "text_rgb", FG);
        colors(c, box, "Equalizer", "accent_rgb", ACCENT);
        section(c, box, "Animasi");
        final TextView anim = button(c, "Gaya: " + ANIM[sp().getInt("anim_style", 0) % ANIM.length], false);
        anim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int n = (sp().getInt("anim_style", 0) + 1) % ANIM.length;
                sp().edit().putInt("anim_style", n).apply();
                anim.setText("Gaya: " + ANIM[n]);
                IslandController.refresh(false);
                IslandController.demoAnimation();
            }
        });
        box.addView(anim, margin(c));
        slider(c, box, "Kecepatan animasi", "anim_speed", 50, 200, 100, " %", 2);
        section(c, box, "Notifikasi");
        toggle(c, box, "Tampilkan notifikasi sebagai pil", "notif_pill", true);
        slider(c, box, "Lama pil notifikasi", "notif_sec", 2, 15, 5, " dtk", 0);
        toggle(c, box, "Perluas notifikasi (geser bawah / tahan)", "notif_expand", true);
        section(c, box, "Perilaku");
        toggle(c, box, "Sembunyikan saat aplikasi pemutar terbuka", "hide_in_app", true);
        slider(c, box, "Tetap tampil setelah pause", "pause_sec", 0, 30, 5, " dtk", 0);
        slider(c, box, "Auto-kecil setelah dibuka", "collapse_sec", 2, 30, 6, " dtk", 0);
        toggle(c, box, "Tap di luar pil untuk mengecilkan", "outside_collapse", true);
        toggle(c, box, "Sembunyikan saat landscape", "hide_landscape", true);
        toggle(c, box, "Beri jalan untuk heads-up", "avoid_hun", true);

        LinearLayout tests = new LinearLayout(c);
        action(c, tests, "Putar / jeda", false, new Runnable() { @Override public void run() { IslandController.playPause(); } });
        action(c, tests, "Coba animasi", false, new Runnable() { @Override public void run() { IslandController.demoAnimation(); } });
        action(c, tests, "Coba notifikasi", false, new Runnable() { @Override public void run() { IslandController.demoNotification(); } });
        outer.addView(tests, margin(c));

        LinearLayout buttons = new LinearLayout(c);
        buttons.setGravity(Gravity.END);
        action(c, buttons, "Atur ulang", false, new Runnable() { @Override public void run() {
            sp().edit().clear().apply();
            remove(sheet);
            IslandController.refresh(false);
            open(c);
        } });
        action(c, buttons, "Batal", false, new Runnable() { @Override public void run() { restore(); close(); } });
        action(c, buttons, "Simpan", true, new Runnable() { @Override public void run() { close(); } });
        outer.addView(buttons, margin(c));

        add(c, outer, -1, Math.round(c.getResources().getDisplayMetrics().heightPixels * 0.62f), 0);
        sheet = outer;
    }

    private static void restore() {
        SharedPreferences.Editor e = sp().edit().clear();
        for (Map.Entry<String, ?> en : before.entrySet()) {
            if (en.getValue() instanceof Integer) e.putInt(en.getKey(), (Integer) en.getValue());
            else if (en.getValue() instanceof Boolean) e.putBoolean(en.getKey(), (Boolean) en.getValue());
        }
        e.apply();
    }

    private static void close() {
        remove(sheet);
        sheet = null;
        IslandController.preview(false);
    }

    private static void section(Context c, LinearLayout box, String s) {
        TextView t = text(c, s, 14, 0xFF0A84FF);
        t.setPadding(0, dp(c, 18), 0, 0);
        box.addView(t);
    }

    /** kind: 0 = plain, 1 = open the card as preview, 2 = play the animation. */
    private static void slider(Context c, LinearLayout box, final String label, final String key, final int min, int max,
                               int def, final String unit, final int kind) {
        int cur = Math.max(min, Math.min(max, sp().getInt(key, def)));
        final TextView tv = text(c, label + ": " + cur + unit, 13, 0xFFFFFFFF);
        box.addView(tv, margin(c));
        SeekBar bar = new SeekBar(c);
        bar.setMax(max - min);
        bar.setProgress(cur - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { tv.setText(label + ": " + (min + p) + unit); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                sp().edit().putInt(key, min + s.getProgress()).apply();
                IslandController.refresh(kind == 1);
                if (kind == 2) IslandController.demoAnimation();
            }
        });
        box.addView(bar, margin(c));
    }

    private static void toggle(Context c, LinearLayout box, String label, final String key, boolean def) {
        Switch s = new Switch(c);
        s.setText(label);
        s.setTextColor(0xFFFFFFFF);
        s.setTextSize(13);
        s.setChecked(sp().getBoolean(key, def));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton v, boolean on) {
                sp().edit().putBoolean(key, on).apply();
                IslandController.refresh(false);
            }
        });
        box.addView(s, margin(c));
    }

    private static void colors(final Context c, LinearLayout box, String label, final String key, int[] choices) {
        box.addView(text(c, label, 13, 0xFFFFFFFF), margin(c));
        LinearLayout row = new LinearLayout(c);
        for (final int rgb : choices) {
            View sw = new View(c);
            GradientDrawable g = round(c, 0xFF000000 | rgb, 16);
            g.setStroke(dp(c, 1), 0x66FFFFFF);
            sw.setBackground(g);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sp().edit().putInt(key, rgb).apply();
                    IslandController.refresh(false);
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(c, 32), dp(c, 32));
            p.rightMargin = dp(c, 12);
            row.addView(sw, p);
        }
        box.addView(row, margin(c));
    }

    private static void dragArea(final Context c, LinearLayout box) {
        final TextView drag = text(c, "Tekan lama di sini, lalu seret untuk memindahkan pil", 13, 0xFFBBBBC0);
        drag.setGravity(Gravity.CENTER);
        drag.setPadding(dp(c, 12), dp(c, 18), dp(c, 12), dp(c, 18));
        drag.setBackground(round(c, 0xFF2C2C2E, 16));
        drag.setOnTouchListener(new View.OnTouchListener() {
            private final Handler h = new Handler();
            private boolean armed;
            private float rawY, downY;
            private int start, now;
            private final Runnable arm = new Runnable() {
                @Override public void run() {
                    armed = true;
                    start = now = sp().getInt("offset_dp", 0);
                    downY = rawY;
                    drag.getParent().requestDisallowInterceptTouchEvent(true);
                    drag.setText("Seret ke atas atau bawah");
                }
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                rawY = e.getRawY();
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) h.postDelayed(arm, 350);
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    h.removeCallbacks(arm);
                    if (armed) {
                        sp().edit().putInt("offset_dp", now).apply();
                        drag.setText("Posisi " + now + " dp");
                    }
                    armed = false;
                } else if (a == MotionEvent.ACTION_MOVE && armed) {
                    int d = Math.round((rawY - downY) / c.getResources().getDisplayMetrics().density);
                    now = Math.max(-60, Math.min(200, start + d));
                    IslandController.move(now);
                }
                return true;
            }
        });
        box.addView(drag, margin(c));
    }

    private static void action(Context c, LinearLayout row, String label, boolean primary, final Runnable r) {
        TextView b = button(c, label, primary);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { r.run(); }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin = dp(c, 8);
        row.addView(b, p);
    }

    private static void add(Context c, View v, int width, int height, int bottom) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(width, height, 2014,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = bottom;
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(v, lp);
    }

    private static void remove(View v) {
        try { ((WindowManager) v.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(v); }
        catch (Throwable ignored) { }
    }

    private static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    private static GradientDrawable round(Context c, int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    private static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private static TextView button(Context c, String s, boolean primary) {
        TextView t = text(c, s, 13, primary ? 0xFF000000 : 0xFFFFFFFF);
        t.setPadding(dp(c, 14), dp(c, 9), dp(c, 14), dp(c, 9));
        t.setBackground(round(c, primary ? 0xFFFFFFFF : 0xFF3A3A3C, 18));
        return t;
    }

    private static LinearLayout.LayoutParams margin(Context c) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(c, 10);
        return p;
    }
}
