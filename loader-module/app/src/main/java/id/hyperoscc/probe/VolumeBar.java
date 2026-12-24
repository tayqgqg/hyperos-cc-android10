package id.hyperoscc.probe;

import android.content.Context;
import android.os.SystemClock;
import android.graphics.drawable.Drawable;
import android.graphics.RectF;
import android.graphics.PorterDuff;
import android.app.NotificationManager;
import android.app.AlarmManager;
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

    private static final int[] STREAMS = { AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION };
    private static final int WHITE = 0xFFF2F2F7, DARK = 0xCC3A3A3C, BLUE = 0xFF0A84FF;
    private static final AlarmManager.OnAlarmListener[] RESTORE = new AlarmManager.OnAlarmListener[2];

    private final AudioManager audio;
    private final NotificationManager notes;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private int stream = AudioManager.STREAM_MUSIC;
    private boolean expanded;
    private float downX, downY;
    /** What the finger is on: 0-3 slider, 4 bell, 5 moon, 6 bell timer, 7 moon timer, -1 nothing. */
    private int target = -1;
    private final int[] minutes = new int[2];

    private final Runnable hide = new Runnable() {
        @Override public void run() {
            try { window().removeView(VolumeBar.this); }
            catch (Throwable ignored) { }
            removeCallbacks(tick);
            removeCallbacks(expand);
            shown = null;
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { invalidate(); postDelayed(this, 100); }
    };
    private final Runnable expand = new Runnable() {
        @Override public void run() {
            expanded = true;
            target = -1;
            window().updateViewLayout(VolumeBar.this, params());
            setAlpha(0f); setScaleX(0.9f); setScaleY(0.9f);
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(PopAnim.spring()).start();
            later(5000);
        }
    };

    private VolumeBar(Context c) {
        super(c);
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        notes = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        d = c.getResources().getDisplayMetrics().density;
    }

    private WindowManager window() { return (WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE); }

    /** Collapsed: capsule and two buttons at the right edge, a little below the middle. Expanded: the whole screen. */
    private WindowManager.LayoutParams params() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(expanded ? -1 : Math.round(46 * d), expanded ? -1 : Math.round(274 * d), 2020,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        if (expanded) FullScreen.apply(getContext(), window(), lp);
        if (!expanded) {
            lp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
            lp.x = Math.round(10 * d);
            lp.y = Math.round(10 * d);
        }
        return lp;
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
            bar.window().addView(bar, bar.params());
            shown = bar;
            bar.post(bar.tick);
        }
        Object active = field(dialog, "mActiveStream");
        int mode = bar.audio.getMode();
        bar.stream = active instanceof Integer && (Integer) active >= 0 && (Integer) active <= 10 ? (Integer) active
            : mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC;
        bar.later(bar.expanded ? 5000 : 3000);
    }

    private void later(int ms) {
        MAIN.removeCallbacks(hide);
        MAIN.postDelayed(hide, ms);
    }

    /** Every control in view coordinates, same order as target. */
    private RectF box(int i) {
        if (!expanded) {
            if (i == 0) return new RectF(0, 0, 46 * d, 170 * d);
            float top = (i == 4 ? 178 : 228) * d;
            return i == 4 || i == 5 ? new RectF(0, top, 46 * d, top + 46 * d) : new RectF();
        }
        float left = getWidth() / 2f - 140 * d, top = getHeight() / 2f - 180 * d;
        if (i < 4) return new RectF(left + (16 + 64 * i) * d, top + 16 * d, left + (72 + 64 * i) * d, top + 206 * d);
        float y = top + (i % 2 == 0 ? 222 : 284) * d;
        return i < 6 ? new RectF(left + 16 * d, y, left + 68 * d, y + 52 * d) : new RectF(left + 80 * d, y, left + 264 * d, y + 52 * d);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (expanded) {
            paint.setColor(0xF02C2C2E);
            canvas.drawRoundRect(getWidth() / 2f - 140 * d, getHeight() / 2f - 180 * d, getWidth() / 2f + 140 * d, getHeight() / 2f + 172 * d, 30 * d, 30 * d, paint);
        }
        for (int i = 0; i < (expanded ? 4 : 1); i++) slider(canvas, box(i), expanded ? STREAMS[i] : stream);
        boolean silent = audio.getRingerMode() == AudioManager.RINGER_MODE_SILENT;
        boolean dnd = notes.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
        for (int i = 4; i < 6; i++) {
            RectF r = box(i);
            paint.setColor((i == 4 ? silent : dnd) ? BLUE : DARK);
            canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, paint);
            Drawable icon = IosIcon.any(i == 4 ? "mute" : "dnd");
            int half = Math.round(11 * d);
            icon.setBounds(Math.round(r.centerX()) - half, Math.round(r.centerY()) - half, Math.round(r.centerX()) + half, Math.round(r.centerY()) + half);
            icon.draw(canvas);
        }
        if (!expanded) return;
        paint.setTextSize(14 * d);
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 2; i++) {
            RectF r = box(6 + i);
            paint.setColor(DARK);
            canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint);
            if (minutes[i] > 0) {
                paint.setColor(BLUE);
                canvas.drawRoundRect(r.left, r.top, r.left + Math.max(r.height(), r.width() * minutes[i] / 120f), r.bottom, r.height() / 2f, r.height() / 2f, paint);
            }
            paint.setColor(0xFFFFFFFF);
            canvas.drawText(minutes[i] > 0 ? minutes[i] + " menit" : "Geser untuk setel timer", r.centerX(), r.centerY() + 5 * d, paint);
        }
    }

    private void slider(Canvas canvas, RectF r, int s) {
        float level = audio.getStreamVolume(s) / (float) Math.max(1, audio.getStreamMaxVolume(s));
        Path clip = new Path();
        float round = (expanded ? 20 : 23) * d;
        clip.addRoundRect(r, round, round, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        paint.setColor(DARK);
        canvas.drawRect(r, paint);
        paint.setColor(WHITE);
        canvas.drawRect(r.left, r.bottom - r.height() * level, r.right, r.bottom, paint);
        canvas.restore();
        glyph(canvas, s, r.centerX(), r.bottom - 24 * d);
    }

    private void glyph(Canvas canvas, int s, float x, float y) {
        canvas.save();
        canvas.translate(x - 11 * d, y - 11 * d);
        canvas.scale(22 * d / 24f, 22 * d / 24f);
        paint.setColor(BLUE);
        paint.setStyle(Paint.Style.FILL);
        if (s == AudioManager.STREAM_RING) {
            Drawable bell = IosIcon.any("mute");
            bell.setColorFilter(BLUE, PorterDuff.Mode.SRC_IN);
            bell.setBounds(0, 0, 24, 24);
            bell.draw(canvas);
        } else if (s == AudioManager.STREAM_ALARM) {
            canvas.drawCircle(12, 13, 9, paint);
            canvas.drawCircle(5, 4, 3, paint);
            canvas.drawCircle(19, 4, 3, paint);
            paint.setColor(WHITE);
            canvas.drawRect(11, 8, 13, 14, paint);
            canvas.drawRect(11, 12, 16, 14, paint);
        } else if (s == AudioManager.STREAM_NOTIFICATION) {
            canvas.drawRoundRect(3, 6, 18, 21, 4, 4, paint);
            canvas.drawCircle(19, 5, 4, paint);
        } else {
            Path speaker = new Path();
            speaker.moveTo(2, 9); speaker.lineTo(7, 9); speaker.lineTo(13, 3); speaker.lineTo(13, 21); speaker.lineTo(7, 15); speaker.lineTo(2, 15);
            speaker.close();
            canvas.drawPath(speaker, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            canvas.drawArc(9, 7, 19, 17, -50, 100, false, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        canvas.restore();
    }

    /** bell = 0, moon = 1. */
    private void quiet(int which, boolean on) {
        try {
            if (which == 0) audio.setRingerMode(on ? AudioManager.RINGER_MODE_SILENT : AudioManager.RINGER_MODE_NORMAL);
            else notes.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL);
        } catch (Throwable t) { XposedBridge.log("HyperCC: quiet mode failed: " + t); }
    }

    /** Turns the mode off again after the minutes; an alarm so that it also fires while the phone sleeps. */
    private void timer(final int which, int min) {
        AlarmManager alarms = (AlarmManager) getContext().getSystemService(Context.ALARM_SERVICE);
        if (RESTORE[which] != null) alarms.cancel(RESTORE[which]);
        RESTORE[which] = null;
        if (min <= 0) return;
        quiet(which, true);
        RESTORE[which] = new AlarmManager.OnAlarmListener() {
            @Override public void onAlarm() { quiet(which, false); }
        };
        alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + min * 60000L, "hypercc_quiet" + which, RESTORE[which], MAIN);
    }

    private void drag(float x, float y) {
        RectF r = box(target);
        if (target < 4) {
            int s = expanded ? STREAMS[target] : stream;
            float level = Math.max(0f, Math.min(1f, (r.bottom - y) / r.height()));
            try { audio.setStreamVolume(s, Math.round(level * audio.getStreamMaxVolume(s)), 0); }
            catch (SecurityException denied) { XposedBridge.log("HyperCC: volume change denied: " + denied); }
        } else if (target > 5) {
            minutes[target - 6] = Math.round(Math.max(0f, Math.min(1f, (x - r.left) / r.width())) * 24) * 5;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int action = e.getActionMasked();
        MAIN.removeCallbacks(hide);
        if (action == MotionEvent.ACTION_DOWN) {
            downX = x; downY = y; target = -1;
            for (int i = 0; i < 8; i++) if (box(i).contains(x, y)) target = i;
            if (!expanded && target == 0) postDelayed(expand, 350);
            if (expanded && target == -1) hide.run();
            return true;
        }
        if (!expanded && target == 0) {
            if (downX - x > 24 * d) { removeCallbacks(expand); expand.run(); return true; }
            // wait for a clear movement, so that a long press does not change the volume
            if (action == MotionEvent.ACTION_MOVE && Math.abs(y - downY) > 8 * d) { removeCallbacks(expand); drag(x, y); }
        } else if (target >= 0 && (target < 4 || target > 5)) {
            drag(x, y);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(expand);
            if (action == MotionEvent.ACTION_UP) {
                if (target == 4) { timer(0, 0); quiet(0, audio.getRingerMode() != AudioManager.RINGER_MODE_SILENT); }
                if (target == 5) { timer(1, 0); quiet(1, notes.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL); }
                if (target > 5) timer(target - 6, minutes[target - 6]);
            }
            target = -1;
            later(expanded ? 5000 : 3000);
        }
        invalidate();
        return true;
    }
}
