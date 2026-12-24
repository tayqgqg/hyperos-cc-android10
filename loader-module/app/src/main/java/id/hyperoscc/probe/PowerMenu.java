package id.hyperoscc.probe;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.view.Display;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.app.AlarmManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import de.robv.android.xposed.XposedBridge;
import java.io.File;

/** v0.55.0: blurred, animated slide-to-confirm power menu (files/hypercc_powermenu, off by default). */
final class PowerMenu extends View {
    private static final String MARKER = "/data/user_de/0/com.android.systemui/files/hypercc_powermenu";
    private static final String[] TEXT = { "Geser untuk mematikan", "Geser untuk memulai ulang", "Geser ke Recovery", "Geser ke Fastboot", "Geser untuk memulai ulang SystemUI" };
    private static final int[] TINT = { 0xFFFF3B30, 0xFF8E8E93, 0xFF5E5CE6, 0xFFFF9F0A, 0xFF8E8E93 };
    private static final float[] ROW = { 0.274f, 0.405f, 0.534f, 0.661f, 0.829f };
    /** One timeline: blur, knobs slide in, stretch into sliders, labels. Closing plays it backwards. */
    private static final float END = 950;
    private static PowerMenu shown;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint back = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap blurred;
    private String alarm;
    private long opened, closing;
    private float closeFrom, drag, downX;
    private int active = -1;

    private PowerMenu(Context c) {
        super(c);
        paint.setTypeface(Fonts.or(Typeface.create("sans-serif-medium", Typeface.NORMAL)));
        opened = SystemClock.uptimeMillis();
    }

    static boolean enabled() { return new File(MARKER).exists(); }

    /** Answers PowerHook in system_server. RESULT_OK means our menu is up; anything else keeps MIUI's. */
    static void listen(Context c) {
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                // A late delivery is ignored: system_server has already opened MIUI's menu.
                if (!enabled() || SystemClock.uptimeMillis() - intent.getLongExtra("at", 0) > 1200) return;
                try {
                    show(context);
                    if (isOrderedBroadcast()) setResultCode(Activity.RESULT_OK);
                } catch (Throwable t) { XposedBridge.log("HyperCC: power menu failed: " + t); }
            }
        }, new IntentFilter(PowerHook.ACTION), "android.permission.STATUS_BAR_SERVICE", null);
    }

    static void show(Context c) {
        if (shown != null) return;
        PowerMenu menu = new PowerMenu(c);
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        menu.blurred = snapshot(wm.getDefaultDisplay());
        menu.alarm = nextAlarm(c);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, 2020,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        // Cover the status bar on phones with a notch or punch hole.
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        FullScreen.apply(c, wm, lp);
        wm.addView(menu, lp);
        shown = menu;
    }

    /** A tiny screenshot, box-blurred; stretched back to full size it looks like a heavy blur. */
    private static Bitmap snapshot(Display display) {
        try {
            int rotation = display.getRotation();
            boolean side = rotation == android.view.Surface.ROTATION_90 || rotation == android.view.Surface.ROTATION_270;
            android.graphics.Point size = new android.graphics.Point();
            display.getRealSize(size);
            Bitmap shot = (Bitmap) Class.forName("android.view.SurfaceControl")
                .getMethod("screenshot", Rect.class, int.class, int.class, int.class)
                .invoke(null, new Rect(), (side ? size.y : size.x) / 14, (side ? size.x : size.y) / 14, 0);
            Bitmap soft = shot.copy(Bitmap.Config.ARGB_8888, true);
            if (rotation != android.view.Surface.ROTATION_0) {
                android.graphics.Matrix turn = new android.graphics.Matrix();
                turn.postRotate(rotation == android.view.Surface.ROTATION_90 ? 270 : rotation == android.view.Surface.ROTATION_180 ? 180 : 90);
                soft = Bitmap.createBitmap(soft, 0, 0, soft.getWidth(), soft.getHeight(), turn, true);
            }
            int w = soft.getWidth(), h = soft.getHeight();
            int[] a = new int[w * h], b = new int[w * h];
            soft.getPixels(a, 0, w, 0, 0, w, h);
            for (int pass = 0; pass < 3; pass++) { blur(a, b, w, h, 1, w); blur(b, a, h, w, w, 1); }
            soft.setPixels(a, 0, w, 0, 0, w, h);
            return soft;
        } catch (Throwable t) {
            XposedBridge.log("HyperCC: power blur unavailable: " + t);
            return null;
        }
    }

    private static void blur(int[] in, int[] out, int length, int lines, int step, int lineStep) {
        for (int line = 0; line < lines; line++) {
            for (int i = 0; i < length; i++) {
                int r = 0, g = 0, b = 0;
                for (int k = -2; k <= 2; k++) {
                    int p = in[line * lineStep + Math.max(0, Math.min(length - 1, i + k)) * step];
                    r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255;
                }
                out[line * lineStep + i * step] = 0xFF000000 | (r / 5) << 16 | (g / 5) << 8 | b / 5;
            }
        }
    }

    private static String nextAlarm(Context c) {
        try {
            AlarmManager.AlarmClockInfo next = ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).getNextAlarmClock();
            if (next == null) return null;
            long at = next.getTriggerTime();
            String day = android.text.format.DateUtils.isToday(at) ? "Hari ini"
                : android.text.format.DateUtils.isToday(at - 86400000L) ? "Besok"
                : new java.text.SimpleDateFormat("EEE", new java.util.Locale("id")).format(new java.util.Date(at));
            return "Alarm berikutnya: " + day + " " + android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date(at));
        } catch (Throwable t) { return null; }
    }

    private float time() {
        long now = SystemClock.uptimeMillis();
        return closing == 0 ? Math.min(END, now - opened) : Math.max(0, closeFrom - (now - closing));
    }

    private void dismiss() {
        if (closing != 0) return;
        closeFrom = time();
        closing = SystemClock.uptimeMillis();
        active = -1;
        invalidate();
    }

    private void close() {
        try { ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this); }
        catch (Throwable ignored) { }
        shown = null;
    }

    private static float part(float t, float from, float length) {
        return Math.max(0, Math.min(1, (t - from) / length));
    }

    private static float ease(float x) { return 1 - (1 - x) * (1 - x) * (1 - x); }

    private static float mix(float a, float b, float f) { return a + (b - a) * f; }

    private boolean wide() { return getWidth() > getHeight(); }

    /** Every size is a share of this. v0.59.14: in landscape it follows the height; the screen width made the rows overlap. */
    private float unit() { return wide() ? 0.85f * getHeight() : getWidth(); }

    private RectF pill(int i, float t) {
        float w = getWidth(), u = unit(), x0 = (w - u) / 2, h = 0.176f * u;
        float y = (wide() ? 0.13f + 0.175f * i : ROW[i]) * getHeight();
        float slide = ease(part(t, 60, 220)), stretch = ease(part(t, 350, 450));
        float circle = mix(w + h / 2, x0 + 0.855f * u, slide);
        return new RectF(mix(circle - h / 2, x0 + 0.15f * u, stretch), y - h / 2,
            mix(circle + h / 2, x0 + 0.854f * u, stretch), y + h / 2);
    }

    private float range() { return (0.854f - 0.15f - 0.176f) * unit(); }

    @Override protected void onDraw(Canvas canvas) {
        float t = time(), w = getWidth(), u = unit(), fade = part(t, 0, 260);
        if (blurred != null) {
            back.setAlpha((int) (255 * fade));
            canvas.drawBitmap(blurred, null, new Rect(0, 0, getWidth(), getHeight()), back);
        }
        canvas.drawColor((int) ((blurred != null ? 0x66 : 0xE6) * fade) << 24);
        float stretch = part(t, 350, 450), words = part(t, 750, 200);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < TEXT.length; i++) {
            RectF r = pill(i, t);
            float h = r.height(), y = r.centerY(), moved = i == active ? drag : 0;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((int) (0x66 * Math.min(1, stretch * 4)) << 24 | 0xFFFFFF);
            canvas.drawRoundRect(r, h / 2, h / 2, paint);

            float left = r.left + h, right = r.right - 0.03f * u;
            float alpha = words * (i == active ? Math.max(0, 1 - 2 * drag / range()) : 1);
            if (alpha > 0) {
                paint.setColor((int) (255 * alpha) << 24 | 0xFFFFFF);
                paint.setTextSize(0.042f * u);
                float wide = paint.measureText(TEXT[i]);
                if (wide > right - left) paint.setTextSize(0.042f * u * (right - left) / wide);
                canvas.drawText(TEXT[i], (left + right) / 2, y + paint.getTextSize() * 0.35f, paint);
            }

            float x = r.left + h / 2 + moved;
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(x, y, 0.077f * u, paint);
            glyph(canvas, i, x, y, u * 0.0033f);
        }
        if (words > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((int) (0xCC * words) << 24 | 0xFFFFFF);
            paint.setTextSize(0.031f * u);
            canvas.drawText(alarm != null ? alarm : "Ketuk di luar tombol untuk batal", w / 2, (wide() ? 0.965f : 0.949f) * getHeight(), paint);
        }
        if (closing != 0 && t <= 0) post(new Runnable() { @Override public void run() { close(); } });
        else if (closing != 0 || t < END) postInvalidateOnAnimation();
    }

    /** Drawn on a grid where the knob has a radius of about 23 units. */
    private void glyph(Canvas canvas, int i, float x, float y, float u) {
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(u, u);
        paint.setColor(TINT[i]);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.6f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (i == 0) {
            canvas.drawArc(-9, -8, 9, 10, -55, 290, false, paint);
            canvas.drawLine(0, -11, 0, -1, paint);
        } else if (i == 2) {
            paint.setStyle(Paint.Style.FILL);
            Path head = new Path(), mouth = new Path();
            head.addCircle(4, -4, 6.5f, Path.Direction.CW);
            mouth.moveTo(4, -4); mouth.lineTo(7, -13); mouth.lineTo(13, -7); mouth.close();
            head.op(mouth, Path.Op.DIFFERENCE);
            canvas.drawPath(head, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4.2f);
            canvas.drawLine(-8, 8, 2, -2, paint);
        } else if (i == 3) {
            paint.setStyle(Paint.Style.FILL);
            Path bolt = new Path();
            bolt.moveTo(2, -11); bolt.lineTo(-7, 2); bolt.lineTo(-1, 2);
            bolt.lineTo(-2, 11); bolt.lineTo(7, -2); bolt.lineTo(1, -2);
            bolt.close();
            canvas.drawPath(bolt, paint);
        } else {
            canvas.drawArc(-9, -9, 9, 9, -55, 300, false, paint);
            paint.setStyle(Paint.Style.FILL);
            Path tip = new Path();
            tip.moveTo(0, -13.5f); tip.lineTo(7, -9); tip.lineTo(0, -4.5f); tip.close();
            canvas.drawPath(tip, paint);
            if (i == 4) canvas.drawRoundRect(-3.5f, -3.5f, 3.5f, 3.5f, 1.2f, 1.2f, paint);
        }
        canvas.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (closing != 0) return true;
        float t = time(), max = range();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                active = -1;
                drag = 0;
                boolean inside = false;
                for (int i = 0; i < TEXT.length; i++) {
                    RectF r = pill(i, t);
                    if (!r.contains(e.getX(), e.getY())) continue;
                    inside = true;
                    if (t >= 800 && e.getX() <= r.left + r.height() * 1.2f) { active = i; downX = e.getX(); }
                }
                if (!inside) dismiss();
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
