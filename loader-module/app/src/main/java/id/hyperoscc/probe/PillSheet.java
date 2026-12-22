package id.hyperoscc.probe;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import com.example.musicisland.IslandController;

/** "Pulau musik": a chip in the panel's edit mode opens a bottom sheet that tunes the pill live. */
final class PillSheet {
    private static final int MIN_W = 90, MAX_W = 300, DEF_W = 130;
    private static View chip, sheet;
    private static int y, w, oldY, oldW;

    /** live = the panel while it is in edit mode, otherwise null. */
    static void chip(final Live live) {
        if (live == null || sheet != null || !IslandController.ready()) {
            if (chip != null) { remove(chip); chip = null; }
            return;
        }
        if (chip != null) return;
        final Context c = live.context();
        TextView t = button(c, "\u266a  Pulau musik", false);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                live.closeForPill();
                remove(chip);
                chip = null;
                open(c);
            }
        });
        add(c, t, -2, dp(c, 24));
        chip = t;
    }

    private static void open(final Context c) {
        y = oldY = IslandController.offsetDp();
        w = oldW = IslandController.widthDp();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 18));
        box.setBackground(round(c, 0xF21C1C1E, 26));
        box.addView(text(c, "Pulau musik", 18, 0xFFFFFFFF));
        box.addView(text(c, "Putar musik, lalu sesuaikan pil. Pratinjau berubah langsung.", 12, 0xFF9A9A9F));

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView info = text(c, "", 13, 0xFFFFFFFF);
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView play = button(c, "Putar / jeda", false);
        play.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { IslandController.playPause(); }
        });
        row.addView(play);
        box.addView(row, margin(c));

        TextView drag = text(c, "Tekan lama di sini, lalu seret ke atas atau bawah untuk memindahkan pil", 13, 0xFFBBBBC0);
        drag.setGravity(Gravity.CENTER);
        drag.setPadding(dp(c, 12), dp(c, 18), dp(c, 12), dp(c, 18));
        drag.setBackground(round(c, 0xFF2C2C2E, 16));
        box.addView(drag, margin(c));

        box.addView(text(c, "Lebar", 13, 0xFFFFFFFF), margin(c));
        final SeekBar bar = new SeekBar(c);
        bar.setMax(MAX_W - MIN_W);
        box.addView(bar, margin(c));

        final Runnable apply = new Runnable() {
            @Override public void run() {
                info.setText("Posisi " + y + " dp \u00b7 Lebar " + w + " dp");
                IslandController.tune(y, w);
            }
        };
        bar.setProgress(w - MIN_W);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) { w = MIN_W + p; apply.run(); }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        drag.setOnTouchListener(new View.OnTouchListener() {
            private final Handler h = new Handler();
            private boolean armed;
            private float rawY, downY;
            private int startY;
            private final Runnable arm = new Runnable() {
                @Override public void run() { armed = true; startY = y; downY = rawY; }
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                rawY = e.getRawY();
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) h.postDelayed(arm, 350);
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { h.removeCallbacks(arm); armed = false; }
                else if (a == MotionEvent.ACTION_MOVE && armed) {
                    int d = Math.round((rawY - downY) / c.getResources().getDisplayMetrics().density);
                    y = Math.max(-60, Math.min(200, startY + d));
                    apply.run();
                }
                return true;
            }
        });

        LinearLayout buttons = new LinearLayout(c);
        buttons.setGravity(Gravity.END);
        TextView reset = button(c, "Atur ulang", false), cancel = button(c, "Batal", false), ok = button(c, "Simpan", true);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { y = 0; w = DEF_W; bar.setProgress(w - MIN_W); apply.run(); }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { IslandController.tune(oldY, oldW); close(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { IslandController.save(); close(); }
        });
        for (TextView b : new TextView[] { reset, cancel, ok }) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.leftMargin = dp(c, 8);
            buttons.addView(b, p);
        }
        box.addView(buttons, margin(c));

        add(c, box, -1, 0);
        sheet = box;
        IslandController.preview(true);
        apply.run();
    }

    private static void close() {
        remove(sheet);
        sheet = null;
        IslandController.preview(false);
    }

    private static void add(Context c, View v, int width, int bottom) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(width, -2, 2014,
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
        TextView t = text(c, s, 14, primary ? 0xFF000000 : 0xFFFFFFFF);
        t.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        t.setBackground(round(c, primary ? 0xFFFFFFFF : 0xFF3A3A3C, 18));
        return t;
    }

    private static LinearLayout.LayoutParams margin(Context c) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(c, 12);
        return p;
    }
}
