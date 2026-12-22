package id.hyperoscc.probe;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** v0.53.0: system_server, log only. Finds which class draws MIUI's power menu; changes nothing. */
final class PowerSpy {
    private static int count;

    static void hook(ClassLoader cl) {
        all(cl, "com.android.server.policy.PhoneWindowManager", "showGlobalActions");
        all(cl, "com.android.server.policy.PhoneWindowManager", "showGlobalActionsInternal");
        all(cl, "com.android.server.policy.PhoneWindowManager", "powerLongPress");
        all(cl, "android.app.Dialog", "show");
        all(cl, "android.view.WindowManagerImpl", "addView");
    }

    private static void all(ClassLoader cl, String type, final String method) {
        try {
            int n = XposedBridge.hookAllMethods(Class.forName(type, false, cl), method, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (count >= 150) return;
                        count++;
                        StringBuilder s = new StringBuilder("HyperCC: spy ").append(method)
                            .append(" this=").append(param.thisObject.getClass().getName());
                        if (param.args != null && param.args.length > 0 && param.args[0] != null)
                            s.append(" arg0=").append(param.args[0].getClass().getName());
                        StackTraceElement[] stack = new Throwable().getStackTrace();
                        for (int i = 1; i < stack.length && i < 16; i++) s.append("\n    at ").append(stack[i]);
                        XposedBridge.log(s.toString());
                    } catch (Throwable ignored) { }
                }
            }).size();
            XposedBridge.log("HyperCC: spy hook " + type + "." + method + " = " + n);
        } catch (Throwable t) { XposedBridge.log("HyperCC: spy skipped " + type + ": " + t); }
    }
}
