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
 * no-op proxy here). Put a simple header in it: time, date and an iOS 27 style battery icon (iOS 16 style with files/hypercc_battery16). Disable with files/hypercc_noheader.
 */
final class Header {
    private static final String TAG = "hypercc_header";
    private static BatteryIcon battery;
    private static LinearLayout rowRef;
    private static FrameLayout boxRef;
    private static StatusIcon sigIcon, wifiIcon;
    private static Context ctxRef;
    private static long statusAt, followLogAt, createdAt;
    private static int settledTop;
    private static boolean closing;
    private static int followLogged, visLogged, lastAnchorTop = Integer.MIN_VALUE;
    private static boolean receiverSet;
    private static int logged;

    private Header() { }

    /** Main thread. True when the header is in place (added now or earlier). */
    private static View stripRef;

    static void visible(boolean on) {
        int v = on ? View.VISIBLE : View.GONE;
        if (boxRef != null) boxRef.setVisibility(v);
        if (stripRef != null) stripRef.setVisibility(v);
    }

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
                stripRef = strip;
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
        time.setTypeface(Fonts.or(Typeface.DEFAULT_BOLD));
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
        LinearLayout icons = new LinearLayout(sysui);
        icons.setOrientation(LinearLayout.HORIZONTAL);
        icons.setGravity(Gravity.CENTER_VERTICAL);
        sigIcon = new StatusIcon(sysui, false);
        wifiIcon = new StatusIcon(sysui, true);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gap.rightMargin = Math.round(7 * d);
        icons.addView(sigIcon, gap);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gap2.rightMargin = Math.round(7 * d);
        icons.addView(wifiIcon, gap2);
        icons.addView(battery, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(icons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rowRef = row;
        boxRef = box;
        visLogged = 0;
        ctxRef = sysui;
        statusAt = 0;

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

    /** Called by Live when a panel is shown: restart the header's own open animation and forget the old content height. */
    static void setClosing(boolean c) { closing = c; }

    static void restart() {
        closing = false;
        createdAt = System.currentTimeMillis();
        settledTop = 0;
        lastAnchorTop = Integer.MIN_VALUE;
        followLogged = 0;
    }

    /**
     * v0.39.37: per-frame header (called every 16 ms from BlurSync).
     * - position: the clock/date row ends 8 dp above the brightness slider, so it follows the plugin's content (v0.39.35);
     * - open animation: fade in and slide down 16 dp over 250 ms from the moment the panel is shown;
     * - close: since v0.39.39 Live plays the open in reverse on the whole window root (header included) and freezes the header (setClosing).
     * The v0.39.36 log showed the container's own alpha was always 1.0 (nothing to fix there), so only our row is animated.
     */
    static void frame(Contract.Sink out, View anchor, float fade) {
        LinearLayout row = rowRef;
        FrameLayout box = boxRef;
        if (row == null || box == null || !row.isAttachedToWindow() || box.getHeight() <= 0 || closing) return;
        float d = row.getResources().getDisplayMetrics().density;
        float t = Math.max(0f, Math.min(1f, (System.currentTimeMillis() - createdAt) / 250f));
        float ease = t * (2f - t);
        float open = ease;
        float close = fade;
        if (anchor != null && anchor.isAttachedToWindow()) {
            int[] a = new int[2], b = new int[2];
            anchor.getLocationOnScreen(a);
            box.getLocationOnScreen(b);
            int anchorTop = a[1] - b[1];
            if (anchorTop > settledTop) settledTop = anchorTop;
            int want = Math.max(Math.round(26 * d), box.getHeight() - anchorTop + Math.round(4 * d));
            if (anchorTop != lastAnchorTop && followLogged < 12) {
                followLogged++;
                out.line("HEADER follow anchorTop=" + anchorTop + " settled=" + settledTop + " paddingBottom " + row.getPaddingBottom() + " -> " + want);
            }
            lastAnchorTop = anchorTop;
            if (row.getPaddingBottom() != want) row.setPadding(row.getPaddingLeft(), 0, row.getPaddingRight(), want);
        }
        row.setVisibility(Gallery.topMode() == 1 ? View.VISIBLE : View.INVISIBLE); // mode 0 uses statusRow()
        row.setAlpha(Math.min(open, close));
        row.setTranslationY(-(1f - open) * 16f * d + (Gallery.topMode() == 0 ? 6f * d - row.getTop() : 0f));
        long now = System.currentTimeMillis();
        if (now - statusAt > 2000) { statusAt = now; refreshStatus(); }
    }

    /** v0.57.0: iOS style status row: signal and Wi-Fi on the left; alarm, percentage and battery on the right. */
    static View statusRow(Context c) {
        float d = c.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        boolean air = android.provider.Settings.Global.getInt(c.getContentResolver(), android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
        if (air) row.addView(label(c, "\u2708"));
        ctxRef = c;
        sigIcon = new StatusIcon(c, false);
        wifiIcon = new StatusIcon(c, true);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.rightMargin = Math.round(7 * d);
        row.addView(sigIcon, gap);
        row.addView(wifiIcon, new LinearLayout.LayoutParams(-2, -2));
        refreshStatus();
        row.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        android.app.AlarmManager alarms = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null && alarms.getNextAlarmClock() != null) row.addView(label(c, "\u23F0\uFE0E  "));
        Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        final int level = i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        row.addView(label(c, level + "%  "));
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        View pill = new View(c) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                float u = getResources().getDisplayMetrics().density;
                paint.setColor(0x66FFFFFF);
                canvas.drawRoundRect(0, 0, 23 * u, 12 * u, 3.5f * u, 3.5f * u, paint);
                canvas.drawRoundRect(24.5f * u, 4 * u, 26 * u, 8 * u, u, u, paint);
                paint.setColor(0xFFFFFFFF);
                canvas.drawRoundRect(1.5f * u, 1.5f * u, (1.5f + 20f * level / 100f) * u, 10.5f * u, 2.5f * u, 2.5f * u, paint);
            }
        };
        row.addView(pill, new LinearLayout.LayoutParams(Math.round(26 * d), Math.round(12 * d)));
        return row;
    }

    private static TextView label(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        t.setTypeface(Fonts.or(Typeface.create("sans-serif-medium", Typeface.NORMAL)));
        t.setIncludeFontPadding(false);
        return t;
    }

    private static void refreshStatus() {
        Context c = ctxRef;
        if (c == null) return;
        int sig = -1, wifi = -1;
        try {
            boolean air = android.provider.Settings.Global.getInt(c.getContentResolver(), android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
            if (!air) {
                android.telephony.TelephonyManager tm = (android.telephony.TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
                android.telephony.SignalStrength ss = tm == null ? null : tm.getSignalStrength();
                if (ss != null) sig = ss.getLevel();
            }
        } catch (Throwable ignored) { }
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wm.isWifiEnabled()) {
                android.net.wifi.WifiInfo wi = wm.getConnectionInfo();
                if (wi != null && wi.getNetworkId() != -1 && wi.getRssi() > -127) wifi = Math.max(1, Math.min(3, 1 + android.net.wifi.WifiManager.calculateSignalLevel(wi.getRssi(), 3)));
            }
        } catch (Throwable ignored) { }
        if (sigIcon != null) sigIcon.set(sig);
        if (wifiIcon != null) wifiIcon.set(wifi);
    }

    /** iOS-like status glyphs: four rising bars (cellular) or three arcs and a dot (Wi-Fi). level -1 hides the icon. */
    static final class StatusIcon extends View {
        private final float d;
        private final boolean wifi;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();
        private int level = -1;

        StatusIcon(Context c, boolean wifi) {
            super(c);
            this.wifi = wifi;
            d = c.getResources().getDisplayMetrics().density;
            setVisibility(View.GONE);
        }

        void set(int level) {
            if (level == this.level) return;
            this.level = level;
            setVisibility(level < 0 ? View.GONE : View.VISIBLE);
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.round((wifi ? 18 : 17) * d), Math.round(13 * d));
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            if (level < 0) return;
            if (!wifi) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                float bw = 3 * d, gap = 1.6f * d, bottom = getHeight();
                for (int i = 0; i < 4; i++) {
                    float hgt = (4 + i * 3) * d;
                    paint.setColor(i < level ? 0xFFFFFFFF : 0x59FFFFFF);
                    r.set(i * (bw + gap), bottom - hgt, i * (bw + gap) + bw, bottom);
                    cv.drawRoundRect(r, 1 * d, 1 * d, paint);
                }
            } else {
                float cx = getWidth() / 2f, cy = getHeight() + 0.5f * d;
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(2.1f * d);
                float[] rad = { 5f * d, 8.6f * d, 12f * d };
                for (int i = 0; i < 3; i++) {
                    paint.setColor(i < level ? 0xFFFFFFFF : 0x59FFFFFF);
                    r.set(cx - rad[i], cy - rad[i], cx + rad[i], cy + rad[i]);
                    cv.drawArc(r, -135, 90, false, paint);
                }
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                cv.drawCircle(cx, getHeight() - 1.4f * d, 1.7f * d, paint);
            }
        }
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
        private boolean old16;

        BatteryIcon(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            // v0.39.40: iOS 27 style by default; files/hypercc_battery16 brings back the iOS 16 look.
            try { old16 = new java.io.File("/data/user_de/0/com.android.systemui/files", "hypercc_battery16").exists(); } catch (Throwable ignored) { }
        }

        void set(int level, boolean charging) {
            level = Math.max(0, Math.min(100, level));
            if (level == this.level && charging == this.charging) return;
            this.level = level;
            this.charging = charging;
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.round((old16 ? 41 : 42) * d), Math.round(15 * d));
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            if (old16) { drawIos16(cv); return; }
            drawIos27(cv);
        }

        /**
         * v0.39.40: iOS 27 style, as far as it can be told from text reports (no reference image was available):
         * one solid capsule, the level fills it edge to edge (no gap between the outline and the fill, unlike iOS 16),
         * the percentage sits inside in a heavier weight, and the bolt is drawn inside the body while charging.
         */
        private void drawIos27(android.graphics.Canvas cv) {
            float bodyL = 0, bodyW = 33 * d, bodyH = 14f * d, top = (getHeight() - bodyH) / 2f;
            float bodyR = bodyL + bodyW, rad = bodyH / 2.6f;

            // the whole capsule, dim: the part that is not filled
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(0x47FFFFFF);
            r.set(bodyL, top, bodyR, top + bodyH);
            cv.drawRoundRect(r, rad, rad, paint);

            // small nub, attached to the capsule
            paint.setColor(0x59FFFFFF);
            r.set(bodyR + 1.2f * d, top + bodyH / 2f - 2.2f * d, bodyR + 3f * d, top + bodyH / 2f + 2.2f * d);
            cv.drawRoundRect(r, 0.9f * d, 0.9f * d, paint);

            // fill: edge to edge, clipped to the level
            float fillRight = bodyL + bodyW * level / 100f;
            int fillColor = charging ? 0xFF34C759 : (level <= 20 ? 0xFFFF3B30 : 0xFFFFFFFF);
            cv.save();
            cv.clipRect(bodyL, 0, fillRight, getHeight());
            paint.setColor(fillColor);
            r.set(bodyL, top, bodyR, top + bodyH);
            cv.drawRoundRect(r, rad, rad, paint);
            cv.restore();

            // percentage (and bolt) inside: dark over the fill, white over the empty part
            String t = String.valueOf(level);
            paint.setTypeface(Fonts.or(Typeface.create("sans-serif-medium", Typeface.BOLD)));
            paint.setTextSize(10.5f * d);
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            float boltSpace = charging ? 4.5f * d : 0f;
            float ty = top + bodyH / 2f - (paint.descent() + paint.ascent()) / 2f;
            float tx = bodyL + bodyW / 2f + boltSpace / 2f;
            for (int pass = 0; pass < 2; pass++) {
                cv.save();
                if (pass == 0) cv.clipRect(bodyL, 0, fillRight, getHeight()); else cv.clipRect(fillRight, 0, bodyR, getHeight());
                int ink = pass == 0 ? 0xFF1C1C1E : 0xFFFFFFFF;
                paint.setColor(ink);
                cv.drawText(t, tx, ty, paint);
                if (charging) {
                    float cx = tx - paint.measureText(t) / 2f - 3.4f * d, cy = top + bodyH / 2f;
                    bolt.reset();
                    bolt.moveTo(cx + 1.5f * d, cy - 4.6f * d);
                    bolt.lineTo(cx - 2.4f * d, cy + 0.9f * d);
                    bolt.lineTo(cx - 0.2f * d, cy + 0.9f * d);
                    bolt.lineTo(cx - 1.5f * d, cy + 4.6f * d);
                    bolt.lineTo(cx + 2.4f * d, cy - 1.0f * d);
                    bolt.lineTo(cx + 0.2f * d, cy - 1.0f * d);
                    bolt.close();
                    cv.drawPath(bolt, paint);
                }
                cv.restore();
            }
        }

        private void drawIos16(android.graphics.Canvas cv) {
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
            paint.setTypeface(Fonts.or(Typeface.create("sans-serif-medium", Typeface.BOLD)));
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
