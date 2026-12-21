package id.hyperoscc.probe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * v0.39.31: the plugin leaves a 302 px empty space at the top of the panel (its header is supplied by the host: ShadeHeaderController is a
 * no-op proxy here). Put a simple header in it: time, date and battery level. Disable with files/hypercc_noheader.
 */
final class Header {
    private static final String TAG = "hypercc_header";
    private static TextView battery;
    private static boolean receiverSet;
    private static int logged;

    private Header() { }

    /** Main thread. True when the header is in place (added now or earlier). */
    static boolean fix(final Context sysui, Contract.Sink out, View root) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) root;
        FrameLayout box = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (!(c instanceof FrameLayout)) continue;
            FrameLayout f = (FrameLayout) c;
            if (TAG.equals(f.getTag())) { refresh(sysui); return true; }
            if (box == null && f.getVisibility() == View.VISIBLE && f.getHeight() >= 150 && f.getHeight() <= g.getHeight() / 3 && f.getWidth() == g.getWidth()) box = f;
        }
        if (box == null) {
            if (logged++ < 2) {
                StringBuilder b = new StringBuilder("HEADER no container in " + g.getClass().getSimpleName() + " " + g.getWidth() + "x" + g.getHeight() + ":");
                for (int i = 0; i < g.getChildCount(); i++) { View c = g.getChildAt(i); b.append(' ').append(c.getClass().getName()).append(' ').append(c.getWidth()).append('x').append(c.getHeight()); }
                out.line(b.toString());
            }
            // Fallback: our own strip over the top of the plugin view, 302 px like the space the plugin reserves.
            if (g instanceof FrameLayout && g.getWidth() > 0 && g.getTag() == null) {
                FrameLayout strip = new FrameLayout(sysui);
                strip.setTag(TAG);
                ((FrameLayout) g).addView(strip, new FrameLayout.LayoutParams(-1, 302, Gravity.TOP));
                box = strip;
                g.setTag(TAG + "_host");
                out.line("HEADER fallback strip added");
            } else return false;
        }
        float d = sysui.getResources().getDisplayMetrics().density;
        int side = Math.round(g.getWidth() * 0.133f);

        LinearLayout row = new LinearLayout(sysui);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.BOTTOM);
        row.setPadding(side, 0, side, Math.round(26 * d));

        LinearLayout left = new LinearLayout(sysui);
        left.setOrientation(LinearLayout.VERTICAL);

        TextClock time = new TextClock(sysui);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("h:mm");
        time.setTextColor(Color.WHITE);
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
        time.setTypeface(Typeface.DEFAULT_BOLD);
        time.setIncludeFontPadding(false);
        left.addView(time);

        TextClock date = new TextClock(sysui);
        date.setFormat24Hour("EEEE, d MMMM");
        date.setFormat12Hour("EEEE, d MMMM");
        date.setTextColor(0xCCFFFFFF);
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        date.setIncludeFontPadding(false);
        date.setPadding(0, Math.round(4 * d), 0, 0);
        left.addView(date);

        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        battery = new TextView(sysui);
        battery.setTextColor(Color.WHITE);
        battery.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        battery.setTypeface(Typeface.DEFAULT_BOLD);
        battery.setIncludeFontPadding(false);
        row.addView(battery, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        box.addView(row, new FrameLayout.LayoutParams(-1, -1));
        box.setTag(TAG);
        refresh(sysui);
        if (!receiverSet) {
            try {
                sysui.registerReceiver(new BroadcastReceiver() {
                    @Override public void onReceive(Context c, Intent i) { show(i); }
                }, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                receiverSet = true;
            } catch (Throwable t) { out.line("HEADER battery receiver FAILED: " + t); }
        }
        out.line("HEADER added to " + box.getWidth() + "x" + box.getHeight());
        return true;
    }

    private static void refresh(Context sysui) {
        try { show(sysui.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED))); } catch (Throwable ignored) { }
    }

    private static void show(Intent i) {
        TextView b = battery;
        if (b == null || i == null) return;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level < 0 || scale <= 0) return;
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        b.setText((charging ? "\u26A1 " : "") + Math.round(level * 100f / scale) + "%");
    }
}
