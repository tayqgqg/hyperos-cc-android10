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
 * no-op proxy here). Put a simple header in it: time, date and an iOS 16 style battery icon. Disable with files/hypercc_noheader.
 */
final class Header {
    private static final String TAG = "hypercc_header";
    private static BatteryIcon battery;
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

        battery = new BatteryIcon(sysui);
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
        BatteryIcon b = battery;
        if (b == null || i == null) return;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level < 0 || scale <= 0) return;
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        b.set(Math.round(level * 100f / scale), charging);
    }

    /**
     * v0.39.34: iOS 16 battery: rounded body with a nub, level fill, and the percentage number inside (dark on the fill, white on the empty part).
     * Green fill with a bolt while charging, red at 20% or less, white otherwise.
     */
    static final class BatteryIcon extends View {
        private final float d;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path bolt = new android.graphics.Path();
        private final android.graphics.RectF r = new android.graphics.RectF();
        private int level = 100;
        private boolean charging;

        BatteryIcon(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
        }

        void set(int level, boolean charging) {
            level = Math.max(0, Math.min(100, level));
            if (level == this.level && charging == this.charging) return;
            this.level = level;
            this.charging = charging;
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.round(41 * d), Math.round(15 * d));
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            float boltW = 10 * d, bodyL = boltW, bodyW = 27 * d, bodyH = 13.5f * d, top = (getHeight() - bodyH) / 2f;
            float bodyR = bodyL + bodyW, rad = 4.2f * d;

            // empty track
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(0x59FFFFFF);
            r.set(bodyL, top, bodyR, top + bodyH);
            cv.drawRoundRect(r, rad, rad, paint);

            // nub
            paint.setColor(0x66FFFFFF);
            r.set(bodyR + 1.5f * d, top + bodyH / 2f - 2.5f * d, bodyR + 3.2f * d, top + bodyH / 2f + 2.5f * d);
            cv.drawRoundRect(r, 1 * d, 1 * d, paint);

            // fill, clipped to the level
            float inset = 1.2f * d;
            float fillRight = bodyL + inset + (bodyW - 2 * inset) * level / 100f;
            int fillColor = charging ? 0xFF34C759 : (level <= 20 ? 0xFFFF3B30 : 0xFFFFFFFF);
            cv.save();
            cv.clipRect(bodyL, 0, fillRight, getHeight());
            paint.setColor(fillColor);
            r.set(bodyL + inset, top + inset, bodyR - inset, top + bodyH - inset);
            cv.drawRoundRect(r, rad - inset, rad - inset, paint);
            cv.restore();

            // number: dark where the fill is, white elsewhere
            String t = String.valueOf(level);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            paint.setTextSize(10.5f * d);
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            float ty = top + bodyH / 2f - (paint.descent() + paint.ascent()) / 2f;
            float tx = bodyL + bodyW / 2f;
            cv.save();
            cv.clipRect(bodyL, 0, fillRight, getHeight());
            paint.setColor(0xFF1C1C1E);
            cv.drawText(t, tx, ty, paint);
            cv.restore();
            cv.save();
            cv.clipRect(fillRight, 0, bodyR, getHeight());
            paint.setColor(0xFFFFFFFF);
            cv.drawText(t, tx, ty, paint);
            cv.restore();

            // bolt left of the body while charging
            if (charging) {
                float cx = boltW / 2f - 0.5f * d, cy = getHeight() / 2f;
                bolt.reset();
                bolt.moveTo(cx + 1.6f * d, cy - 5.5f * d);
                bolt.lineTo(cx - 2.8f * d, cy + 1.0f * d);
                bolt.lineTo(cx - 0.2f * d, cy + 1.0f * d);
                bolt.lineTo(cx - 1.6f * d, cy + 5.5f * d);
                bolt.lineTo(cx + 2.8f * d, cy - 1.2f * d);
                bolt.lineTo(cx + 0.2f * d, cy - 1.2f * d);
                bolt.close();
                paint.setColor(0xFFFFFFFF);
                cv.drawPath(bolt, paint);
            }
        }
    }
}
