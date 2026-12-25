package id.hyperoscc.probe;

import android.content.Context;
import android.os.Handler;
import android.view.MotionEvent;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * MiuiHome forwards a pull down on the home screen to SystemUI (ISystemUiProxy.onStatusBarMotionEvent).
 * Gestures that start on the right half drive our panel; the left half stays with the notification shade.
 */
final class HomeSwipe extends XC_MethodHook implements Runnable {
    private static boolean installed;
    private static volatile boolean ours;

    private final Live live;
    private final Context context;
    private final Handler main;
    private final MotionEvent event;

    private HomeSwipe(Live live, Context context, Handler main, MotionEvent event) {
        this.live = live;
        this.context = context;
        this.main = main;
        this.event = event;
    }

    static void install(Live live, Context context, Handler main, Contract.Sink out) {
        if (installed) return;
        String service = "com.android.systemui.recents.OverviewProxyService";
        int n = 0;
        for (int i = 1; i <= 8; i++) {
            try {
                Class<?> c = context.getClassLoader().loadClass(service + "$" + i);
                n += XposedBridge.hookAllMethods(c, "onStatusBarMotionEvent", new HomeSwipe(live, context, main, null)).size();
            } catch (Throwable ignored) { }
        }
        installed = n > 0;
        out.line("HOME SWIPE hooked " + n + " method(s)");
    }

    @Override protected void beforeHookedMethod(MethodHookParam param) {
        try {
            MotionEvent e = (MotionEvent) param.args[0];
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN)
                ours = e.getRawX() > context.getResources().getDisplayMetrics().widthPixels / 2f;
            // v0.59.36: a left-half pull opens the shade without touching the status bar window, so take the
            // backdrop picture here. Posted first, so it runs before the launcher's event opens the shade.
            if (act == MotionEvent.ACTION_DOWN && !ours) main.post(new Clean(live));
            if (!ours) return;
            main.post(new HomeSwipe(live, context, main, MotionEvent.obtain(e)));
            param.setResult(null);
        } catch (Throwable t) { XposedBridge.log("HyperCC: home swipe failed: " + t); }
    }

    private static final class Clean implements Runnable {
        private final Live live;
        Clean(Live live) { this.live = live; }
        @Override public void run() {
            try { if (!live.panelShown() && !live.keyguardBlocksOpen()) live.keepClean(); }
            catch (Throwable t) { XposedBridge.log("HyperCC: clean shot failed: " + t); }
        }
    }

    @Override public void run() {
        try { live.homePull(event); }
        catch (Throwable t) { XposedBridge.log("HyperCC: home pull failed: " + t); }
        finally { event.recycle(); }
    }
}
