package id.hyperoscc.probe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.PowerManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.io.File;

/** v0.52.0: slide-to-confirm power menu (files/hypercc_powermenu, off by default). */
final class PowerMenu extends View {
    private static final String MARKER = "/data/user_de/0/com.android.systemui/files/hypercc_powermenu";
    private static final String[] TEXT = { "Geser untuk mematikan", "Geser untuk mulai ulang", "Geser ke Recovery", "Geser ke Fastboot", "Geser untuk restart SystemUI" };
    private static final int[] TINT = { 0xFFFF3B30, 0xFF1C1C1E, 0xFF0A84FF, 0xFFFF9F0A, 0xFF1C1C1E };
    private static PowerMenu shown;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private int active = -1;
    private float drag;

    private PowerMenu(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
    }

    static boolean enabled() { return new File(MARKER).exists(); }

    /** SystemUI's own power menu entry point; if MIUI does not use it, the broadcast in listen() still opens ours. */
    static void hook(ClassLoader cl) {
        try {
            int n = XposedBridge.hookAllMethods(cl.loadClass("com.android.systemui.globalactions.GlobalActionsComponent"),
                "handleShowGlobalActionsMenu", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!enabled()) return;
                        try {
                            Object context = null;
                            for (Class<?> c = param.thisObject.getClass(); c != null && context == null; c = c.getSuperclass()) {
                                try { java.lang.reflect.Field f = c.getDeclaredField("mContext"); f.setAccessible(true); context = f.get(param.thisObject); }
                                catch (NoSuchFieldException ignored) { }
                            }
                            show((Context) context);
                            param.setResult(null);
                        } catch (Throwable t) { XposedBridge.log("HyperCC: power menu failed: " + t); }
                    }
                }).size();
            XposedBridge.log("HyperCC: power hook methods=" + n);
        } catch (Throwable t) { XposedBridge.log("HyperCC: power hook skipped: " + t); }
    }

    static void listen(Context c) {
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(final Context context, Intent intent) {
                String reason = intent.getStringExtra("reason");
                XposedBridge.log("HyperCC: close system dialogs reason=" + reason);
                if ("globalactions".equals(reason) && enabled()) {
                    try { show(context); }
                    catch (Throwable t) { XposedBridge.log("HyperCC: power menu failed: " + t); }
                }
            }
        }, new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
    }

    static void show(Context c) {
        if (shown != null) return;
        PowerMenu menu = new PowerMenu(c);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, 2020,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(menu, lp);
        shown = menu;
    }

    private void close() {
        try { ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this); }
        catch (Throwable ignored) { }
        shown = null;
    }

    private RectF pill(int i) {
        float left = getWidth() / 2f - 135 * d, top = getHeight() * 0.2f + i * 82 * d + (i == 4 ? 40 * d : 0);
        return new RectF(left, top, left + 270 * d, top + 60 * d);
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xE6101012);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(14 * d);
        for (int i = 0; i < TEXT.length; i++) {
            RectF r = pill(i);
            float x = r.left + 30 * d + (i == active ? drag : 0), y = r.centerY();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x40FFFFFF);
            canvas.drawRoundRect(r, 30 * d, 30 * d, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawText(TEXT[i], r.centerX() + 24 * d, y + 5 * d, paint);
            canvas.drawCircle(x, y, 26 * d, paint);
            glyph(canvas, i, x, y);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x99FFFFFF);
        canvas.drawText("Ketuk di luar tombol untuk batal", getWidth() / 2f, getHeight() - 40 * d, paint);
    }

    private void glyph(Canvas canvas, int i, float x, float y) {
        float r = 10 * d;
        paint.setColor(TINT[i]);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (i == 0) {
            canvas.drawArc(x - r, y - r, x + r, y + r, -55, 290, false, paint);
            canvas.drawLine(x, y - 12 * d, x, y - 2 * d, paint);
        } else if (i == 2) {
            canvas.drawCircle(x - 4 * d, y - 4 * d, 5 * d, paint);
            canvas.drawLine(x, y, x + 9 * d, y + 9 * d, paint);
        } else if (i == 3) {
            Path bolt = new Path();
            bolt.moveTo(x + 2 * d, y - r); bolt.lineTo(x - 6 * d, y + 2 * d); bolt.lineTo(x, y + 2 * d);
            bolt.lineTo(x - 2 * d, y + r); bolt.lineTo(x + 6 * d, y - 2 * d); bolt.lineTo(x, y - 2 * d);
            bolt.close();
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(bolt, paint);
        } else {
            canvas.drawArc(x - r, y - r, x + r, y + r, -30, 300, false, paint);
            if (i == 4) canvas.drawCircle(x, y, 2 * d, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float max = 210 * d;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                active = -1;
                drag = 0;
                boolean inside = false;
                for (int i = 0; i < TEXT.length; i++) {
                    RectF r = pill(i);
                    if (!r.contains(e.getX(), e.getY())) continue;
                    inside = true;
                    if (e.getX() <= r.left + 70 * d) { active = i; downX = e.getX(); }
                }
                if (!inside) close();
                break;
            case MotionEvent.ACTION_MOVE:
                if (active >= 0) drag = Math.max(0, Math.min(max, e.getX() - downX));
                break;
            case MotionEvent.ACTION_UP:
                if (active >= 0 && drag > max * 0.85f) { int chosen = active; close(); run(chosen); }
                active = -1;
                break;
            case MotionEvent.ACTION_CANCEL:
                active = -1;
                break;
        }
        invalidate();
        return true;
    }

    private float downX;

    /** SystemUI's own permission first; root (su) when the system refuses. */
    private void run(int i) {
        if (i == 4) { android.os.Process.killProcess(android.os.Process.myPid()); return; }
        PowerManager power = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
        try {
            if (i == 0) Tiles.method(PowerManager.class, "shutdown", boolean.class, String.class, boolean.class).invoke(power, false, null, false);
            else power.reboot(i == 2 ? "recovery" : i == 3 ? "bootloader" : null);
        } catch (Throwable t) {
            XposedBridge.log("HyperCC: power action refused, trying su: " + t);
            String command = i == 0 ? "reboot -p" : i == 2 ? "reboot recovery" : i == 3 ? "reboot bootloader" : "reboot";
            try { Runtime.getRuntime().exec(new String[] { "su", "-c", command }); }
            catch (Exception su) { XposedBridge.log("HyperCC: su failed: " + su); }
        }
    }
}
