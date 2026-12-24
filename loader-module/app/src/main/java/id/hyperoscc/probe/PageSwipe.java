package id.hyperoscc.probe;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * v0.59.23: sideways swipe between the notification shade and our panel.
 * t = how much of the panel is on screen: 0 = shade only, 1 = panel only. Both pages follow the finger.
 * A swipe that starts on a notification row is left alone, so it can still be dismissed.
 */
final class PageSwipe extends XC_MethodHook {
    private final Live live;
    private final Context context;
    private final Contract.Sink out;
    private final float slop;

    private View window, shade;
    private float oldX;
    private boolean armed, active, fromShade;
    private float downX, downY, startX, t = 1f;
    private VelocityTracker vt;
    private android.animation.ValueAnimator anim;

    PageSwipe(Live live, Context context, Contract.Sink out) {
        this.live = live;
        this.context = context;
        this.out = out;
        this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void install() {
        try {
            Class<?> c = context.getClassLoader().loadClass("com.android.systemui.statusbar.phone.StatusBarWindowView");
            out.line("PAGE hooked " + XposedBridge.hookAllMethods(c, "dispatchTouchEvent", this).size() + " method(s)");
        } catch (Throwable e) { out.line("PAGE hook FAILED: " + e); }
    }

    // ------------------------------------------------------------ swipe in the shade, towards the left

    @Override protected void beforeHookedMethod(MethodHookParam param) {
        try {
            MotionEvent e = (MotionEvent) param.args[0];
            int act = e.getActionMasked();
            if (active && fromShade) {
                if (act == MotionEvent.ACTION_DOWN) { if (anim == null) finish(t >= 0.5f); }
                else follow(e);
                param.setResult(Boolean.TRUE);
                return;
            }
            if (act == MotionEvent.ACTION_DOWN) {
                armed = false;
                if (live.panelShown() || live.keyguardBlocksOpen()) return;
                window = (View) param.thisObject;
                shade = find(window, "NotificationPanelView");
                if (shade != null && Boolean.TRUE.equals(call(shade, "isFullyCollapsed"))) live.keepClean();
                downX = e.getRawX(); downY = e.getRawY();
                armed = shade != null && expanded(shade) && !busy(shade, (int) downX, (int) downY);
                if (armed) track(e);
                return;
            }
            if (!armed) return;
            vt.addMovement(e);
            if (act != MotionEvent.ACTION_MOVE || e.getPointerCount() > 1) { armed = false; return; }
            float dx = e.getRawX() - downX, dy = Math.abs(e.getRawY() - downY);
            if (dy > slop && dy > Math.abs(dx)) { armed = false; return; }
            if (dx > -slop * 1.5f || -dx < dy * 1.5f) return;
            armed = false;
            oldX = shade.getTranslationX();
            if (!live.pageOpen()) return;
            fromShade = true; active = true; startX = e.getRawX();
            apply(0f);
            e.setAction(MotionEvent.ACTION_CANCEL); // the shade lets go of this gesture
        } catch (Throwable x) { XposedBridge.log("HyperCC: page swipe failed: " + x); }
    }

    // ------------------------------------------------------------ swipe in the panel, towards the right

    /** True = the touch belongs to the page swipe. */
    boolean panelTouch(View root, MotionEvent e) {
        int act = e.getActionMasked();
        if (active) {
            if (!fromShade) {
                if (act == MotionEvent.ACTION_DOWN) { if (anim == null) finish(t >= 0.5f); }
                else follow(e);
            }
            return true;
        }
        if (act == MotionEvent.ACTION_DOWN) {
            armed = live.pageCanLeave();
            downX = e.getRawX(); downY = e.getRawY();
            if (armed) track(e);
            return false;
        }
        if (!armed) return false;
        vt.addMovement(e);
        if (act != MotionEvent.ACTION_MOVE || e.getPointerCount() > 1) { armed = false; return false; }
        float dx = e.getRawX() - downX, dy = Math.abs(e.getRawY() - downY);
        if (dy > slop && dy > Math.abs(dx)) { armed = false; return false; }
        if (dx < slop * 1.5f || dx < dy * 1.5f) return false;
        armed = false;
        window = statusWindow();
        shade = window == null ? null : find(window, "NotificationPanelView");
        if (shade != null) {
            oldX = shade.getTranslationX();
            shade.setTransitionAlpha(0f); // no one-frame flash before the first apply()
            if (!expandShade()) { shade.setTransitionAlpha(1f); shade = null; }
        }
        out.line("PAGE leave panel, shade " + (shade != null ? "found" : "NOT found"));
        fromShade = false; active = true; startX = e.getRawX();
        live.pageHold();
        apply(1f);
        return true;
    }

    // ------------------------------------------------------------ shared

    private void track(MotionEvent e) {
        if (vt != null) vt.recycle();
        vt = VelocityTracker.obtain();
        vt.addMovement(e);
    }

    private float width() { return context.getResources().getDisplayMetrics().widthPixels; }

    private void follow(MotionEvent e) {
        if (anim != null) return;
        int act = e.getActionMasked();
        vt.addMovement(e);
        if (act == MotionEvent.ACTION_MOVE) {
            float moved = (e.getRawX() - startX) / width();
            apply(fromShade ? -moved : 1f - moved);
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            vt.computeCurrentVelocity(1000);
            float vx = vt.getXVelocity();
            boolean toPanel;
            if (act == MotionEvent.ACTION_CANCEL) toPanel = !fromShade;
            else if (Math.abs(vx) > 600f) toPanel = vx < 0f;
            else toPanel = fromShade ? t >= 0.4f : t > 0.6f;
            settle(toPanel, vx);
        }
    }

    private void apply(float value) {
        t = Math.max(0f, Math.min(1f, value));
        float w = width();
        live.pageFrame(t, (1f - t) * w);
        if (shade != null) {
            shade.setTranslationX(oldX - t * w);
            shade.setTransitionAlpha(1f - 0.6f * t);
        }
    }

    private void settle(final boolean toPanel, float vx) {
        final float from = t, to = toPanel ? 1f : 0f;
        float left = Math.abs(to - from);
        if (left < 0.001f) { finish(toPanel); return; }
        final float seconds = 0.20f + 0.14f * left;
        final float speed = Math.max(0f, (toPanel ? -vx : vx) / width() / left);
        anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(Math.round(seconds * 1000));
        anim.setInterpolator(new android.animation.TimeInterpolator() {
            @Override public float getInterpolation(float f) { return OpenAnim.settle(f, seconds, 22f, speed); }
        });
        anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                apply(from + (to - from) * (Float) a.getAnimatedValue());
            }
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { if (anim == a) finish(toPanel); }
        });
        anim.start();
    }

    private void finish(boolean toPanel) {
        View gone = shade;
        boolean had = gone != null;
        anim = null; active = false; shade = null;
        out.line("PAGE done -> " + (toPanel ? "panel" : "shade"));
        if (toPanel) {
            if (had) call(gone, "instantCollapse"); // hidden under our panel
            restore(gone);
            live.pageStay();
        } else {
            restore(gone);
            live.pageClose();
            // v0.59.25: instantExpand can leave the shade blurred but without cards. Coming from the panel,
            // close it and open it again the normal way.
            if (!fromShade) {
                if (had) { dump(gone); call(gone, "instantCollapse"); }
                statusBarService("expandNotificationsPanel");
            } else if (!had || !expanded(gone)) statusBarService("expandNotificationsPanel");
            verifyShade(had ? gone : null);
        }
    }

    /** v0.59.24: shortly after returning, make sure the notifications are really on screen. */
    private void verifyShade(final View known) {
        final View host = window != null ? window : statusWindow();
        if (host == null) return;
        host.postDelayed(new Runnable() {
            @Override public void run() {
                if (active || live.panelShown()) return;
                View v = known != null ? known : find(host, "NotificationPanelView");
                if (v == null) return;
                out.line("PAGE shade check: expanded=" + expanded(v) + " tx=" + v.getTranslationX() + " alpha=" + v.getAlpha()
                    + " transition=" + v.getTransitionAlpha() + " vis=" + v.getVisibility());
                restore(v);
                if (v.getVisibility() != View.VISIBLE || !expanded(v)) statusBarService("expandNotificationsPanel");
            }
        }, 600);
    }

    /** v0.59.25: what the shade holds right after the swipe, to find out why it can be empty. */
    private void dump(View v) {
        try {
            out.line("PAGE dump shade expanded=" + expanded(v) + " height=" + call(v, "getExpandedHeight") + " " + state(v));
            if (!(v instanceof ViewGroup)) return;
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                out.line("PAGE dump  " + c.getClass().getSimpleName() + " " + state(c));
                if (c instanceof ViewGroup) for (int j = 0; j < ((ViewGroup) c).getChildCount(); j++) {
                    View d = ((ViewGroup) c).getChildAt(j);
                    out.line("PAGE dump    " + d.getClass().getSimpleName() + " " + state(d));
                }
            }
        } catch (Throwable e) { out.line("PAGE dump FAILED: " + e); }
    }

    private static String state(View v) {
        return "vis=" + v.getVisibility() + " a=" + v.getAlpha() + " ta=" + v.getTransitionAlpha() + " tx=" + v.getTranslationX()
            + " y=" + v.getY() + " h=" + v.getHeight();
    }

    private void restore(View v) {
        if (v == null) return;
        v.setTranslationX(oldX);
        v.setTransitionAlpha(1f);
    }

    /** The panel window is being removed for another reason (screen off, back key). */
    void reset() {
        if (!active) return;
        android.animation.ValueAnimator a = anim;
        anim = null; active = false;
        if (a != null) a.cancel();
        restore(shade);
        shade = null;
        t = 1f;
    }

    // ------------------------------------------------------------ SystemUI internals

    private boolean expandShade() {
        try {
            java.lang.reflect.Field f = window.getClass().getDeclaredField("mService");
            f.setAccessible(true);
            Object bar = f.get(window);
            for (Class<?> c = bar.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    java.lang.reflect.Method m = c.getDeclaredMethod("instantExpandNotificationsPanel");
                    m.setAccessible(true);
                    m.invoke(bar);
                    return true;
                } catch (NoSuchMethodException next) { }
            }
            out.line("PAGE instantExpandNotificationsPanel not found");
        } catch (Throwable e) { out.line("PAGE expand FAILED: " + e); }
        return false;
    }

    private void statusBarService(String name) {
        try {
            Object s = context.getSystemService("statusbar");
            s.getClass().getMethod(name).invoke(s);
        } catch (Throwable e) { out.line("PAGE " + name + " FAILED: " + e); }
    }

    private static Object call(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(o);
            } catch (NoSuchMethodException next) {
            } catch (Throwable e) { return null; }
        }
        return null;
    }

    private static boolean expanded(View shade) { return Boolean.TRUE.equals(call(shade, "isFullyExpanded")); }

    private View statusWindow() {
        try {
            Class<?> g = Class.forName("android.view.WindowManagerGlobal");
            Object global = g.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field f = g.getDeclaredField("mViews");
            f.setAccessible(true);
            for (Object v : (java.util.List<?>) f.get(global))
                if (isA(v, "StatusBarWindowView")) return (View) v;
        } catch (Throwable e) { out.line("PAGE status window FAILED: " + e); }
        return null;
    }

    private static boolean isA(Object o, String part) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
            if (c.getSimpleName().contains(part)) return true;
        return false;
    }

    private static View find(View v, String name) {
        if (isA(v, name)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = find(g.getChildAt(i), name);
                if (r != null) return r;
            }
        }
        return null;
    }

    /** True when (x, y) is on something that uses sideways swipes itself. */
    private static boolean busy(View v, int x, int y) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() == 0f) return false;
        if (isA(v, "NotificationRow") || isA(v, "SeekBar") || isA(v, "ToggleSlider") || isA(v, "PagedTileLayout") || isA(v, "MediaHeader")) {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            Object actual = call(v, "getActualHeight");
            int h = actual instanceof Integer ? (Integer) actual : v.getHeight();
            if (x >= at[0] && x < at[0] + v.getWidth() && y >= at[1] && y < at[1] + h) return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (busy(g.getChildAt(i), x, y)) return true;
        }
        return false;
    }
}
