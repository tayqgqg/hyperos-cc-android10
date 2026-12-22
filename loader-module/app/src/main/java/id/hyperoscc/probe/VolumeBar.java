package id.hyperoscc.probe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.io.File;
import java.lang.reflect.Field;

/** v0.50.0: iOS-style volume capsule shown instead of SystemUI's dialog (files/hypercc_iosvolume, off by default). */
final class VolumeBar extends View {
    private static final String MARKER = "/data/user_de/0/com.android.systemui/files/hypercc_iosvolume";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static VolumeBar shown;

    private final AudioManager audio;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private int stream = AudioManager.STREAM_MUSIC;

    private final Runnable hide = new Runnable() {
        @Override public void run() {
            try { ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(VolumeBar.this); }
            catch (Throwable ignored) { }
            removeCallbacks(tick);
            shown = null;
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { invalidate(); postDelayed(this, 100); }
    };

    private VolumeBar(Context c) {
        super(c);
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    }

    /** If neither class exists (or showH is renamed), the system dialog simply stays. */
    static void hook(ClassLoader cl) {
        for (String name : new String[] { "com.android.systemui.miui.volume.MiuiVolumeDialogImpl", "com.android.systemui.volume.VolumeDialogImpl" }) {
            try {
                int n = XposedBridge.hookAllMethods(cl.loadClass(name), "showH", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!new File(MARKER).exists()) return;
                        try {
                            present(param.thisObject);
                            param.setResult(null);
                        } catch (Throwable t) { XposedBridge.log("HyperCC: volume bar failed: " + t); }
                    }
                }).size();
                XposedBridge.log("HyperCC: volume hook " + name + " methods=" + n);
            } catch (Throwable t) { XposedBridge.log("HyperCC: volume hook " + name + " skipped: " + t); }
        }
    }

    private static Object field(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f.get(o); }
            catch (Throwable ignored) { }
        }
        return null;
    }

    private static void present(Object dialog) {
        Context c = (Context) field(dialog, "mContext");
        VolumeBar bar = shown;
        if (bar == null) {
            bar = new VolumeBar(c);
            float d = c.getResources().getDisplayMetrics().density;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(Math.round(46 * d), Math.round(170 * d), 2020,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
            lp.x = Math.round(12 * d);
            ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(bar, lp);
            shown = bar;
            bar.post(bar.tick);
        }
        Object active = field(dialog, "mActiveStream");
        int mode = bar.audio.getMode();
        bar.stream = active instanceof Integer && (Integer) active >= 0 && (Integer) active <= 10 ? (Integer) active
            : mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC;
        bar.later(2000);
    }

    private void later(int ms) {
        MAIN.removeCallbacks(hide);
        MAIN.postDelayed(hide, ms);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float level = audio.getStreamVolume(stream) / (float) Math.max(1, audio.getStreamMaxVolume(stream));
        clip.reset();
        clip.addRoundRect(0, 0, w, h, w / 2f, w / 2f, Path.Direction.CW);
        canvas.clipPath(clip);
        paint.setColor(0xCC3A3A3C);
        canvas.drawRect(0, 0, w, h, paint);
        paint.setColor(0xFFF2F2F7);
        canvas.drawRect(0, h * (1f - level), w, h, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float level = Math.max(0f, Math.min(1f, 1f - e.getY() / getHeight()));
        try { audio.setStreamVolume(stream, Math.round(level * audio.getStreamMaxVolume(stream)), 0); }
        catch (SecurityException denied) { XposedBridge.log("HyperCC: volume change denied: " + denied); }
        invalidate();
        later(2000);
        return true;
    }
}
