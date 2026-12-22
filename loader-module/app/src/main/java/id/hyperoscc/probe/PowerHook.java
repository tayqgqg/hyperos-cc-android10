package id.hyperoscc.probe;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * system_server: asks SystemUI to show the slide menu instead of MiuiGlobalActions.
 * Fails open: switch off, SystemUI silent or any error means MIUI's own menu.
 */
final class PowerHook {
    static final String ACTION = "id.hyperoscc.SHOW_POWER_MENU";
    private static boolean passThrough;

    static void hook(ClassLoader cl) {
        try {
            int n = XposedBridge.hookAllMethods(
                Class.forName("com.android.server.policy.PhoneWindowManager", false, cl),
                "showGlobalActionsInternal", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (passThrough) return;
                        try {
                            ask(context(param.thisObject), (Method) param.method, param.thisObject, param.args);
                            param.setResult(null);
                        } catch (Throwable t) { XposedBridge.log("HyperCC: power ask failed: " + t); }
                    }
                }).size();
            XposedBridge.log("HyperCC: system power hook methods=" + n);
        } catch (Throwable t) { XposedBridge.log("HyperCC: system power hook skipped: " + t); }
    }

    private static Context context(Object policy) throws Exception {
        for (Class<?> c = policy.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("mContext");
                f.setAccessible(true);
                return (Context) f.get(policy);
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException("mContext");
    }

    private static void ask(Context context, final Method original, final Object policy, final Object[] args) {
        final Handler handler = new Handler();
        final boolean[] done = new boolean[1];
        final Runnable miui = new Runnable() {
            @Override public void run() {
                if (done[0]) return;
                done[0] = true;
                passThrough = true;
                try {
                    original.setAccessible(true);
                    original.invoke(policy, args);
                } catch (Throwable t) { XposedBridge.log("HyperCC: MIUI menu fallback failed: " + t); }
                finally { passThrough = false; }
            }
        };
        Intent intent = new Intent(ACTION).setPackage("com.android.systemui")
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra("at", SystemClock.uptimeMillis());
        context.sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (getResultCode() == Activity.RESULT_OK) done[0] = true;
                else miui.run();
            }
        }, handler, Activity.RESULT_CANCELED, null, null);
        handler.postDelayed(miui, 1500);
    }
}
