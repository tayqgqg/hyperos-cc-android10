package miui.util;

import android.content.Context;
import android.net.Uri;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Override (NOT a placeholder): the real class exists on MIUI 12.0.3 but lacks members the HyperOS plugin calls.
 * Only the plugin's loader sees this class (id.hyperoscc.probe.OverrideLoader, child-first). Every method delegates by
 * reflection to the device's real miui.util.HapticFeedbackUtil when it has a matching method, otherwise returns false.
 * Not covered: the 5 overloads taking android.os.VibrationAttributes (class absent on Android 10, cannot be declared here).
 */
public class HapticFeedbackUtil {
    private static final Class<?> REAL = findReal();
    private final Object real;

    private static Class<?> findReal() {
        String n = "miui.util.HapticFeedbackUtil";
        ClassLoader own = HapticFeedbackUtil.class.getClassLoader();
        ClassLoader[] tries = { own == null ? null : own.getParent(), Object.class.getClassLoader() };
        for (ClassLoader cl : tries) {
            try { return Class.forName(n, true, cl); } catch (Throwable ignored) {}
        }
        return null;
    }

    public HapticFeedbackUtil(Context context, boolean flag) {
        Object r = null;
        if (REAL != null) {
            try {
                Constructor<?> k = REAL.getDeclaredConstructor(Context.class, boolean.class);
                k.setAccessible(true);
                r = k.newInstance(context, flag);
            } catch (Throwable ignored) {}
        }
        real = r;
    }

    private Object call(String name, Class<?>[] sig, Object... args) {
        if (real == null) return null;
        try {
            Method m = REAL.getDeclaredMethod(name, sig);
            m.setAccessible(true);
            return m.invoke(real, args);
        } catch (Throwable t) { return null; }
    }

    private boolean z(String name, Class<?>[] sig, Object... args) {
        Object r = call(name, sig, args);
        return r instanceof Boolean && ((Boolean) r).booleanValue();
    }

    public boolean isSupportExtHapticFeedback(int a) { return z("isSupportExtHapticFeedback", new Class<?>[]{int.class}, a); }
    public boolean isSupportLinearMotorVibrate() { return z("isSupportLinearMotorVibrate", new Class<?>[]{}); }
    public boolean isSupportLinearMotorVibrate(int a) { return z("isSupportLinearMotorVibrate", new Class<?>[]{int.class}, a); }

    public boolean performExtHapticFeedback(int a) { return z("performExtHapticFeedback", new Class<?>[]{int.class}, a); }
    public boolean performExtHapticFeedback(int a, double b, String c) { return z("performExtHapticFeedback", new Class<?>[]{int.class, double.class, String.class}, a, b, c); }
    public boolean performExtHapticFeedback(int a, int b) { return z("performExtHapticFeedback", new Class<?>[]{int.class, int.class}, a, b); }
    public boolean performExtHapticFeedback(int a, int b, boolean c) { return z("performExtHapticFeedback", new Class<?>[]{int.class, int.class, boolean.class}, a, b, c); }
    public boolean performExtHapticFeedback(int a, boolean b) { return z("performExtHapticFeedback", new Class<?>[]{int.class, boolean.class}, a, b); }
    public boolean performExtHapticFeedback(Uri a) { return z("performExtHapticFeedback", new Class<?>[]{Uri.class}, a); }
    public boolean performExtHapticFeedback(Uri a, boolean b) { return z("performExtHapticFeedback", new Class<?>[]{Uri.class, boolean.class}, a, b); }

    public boolean performHapticFeedback(int a, double b, String c) { return z("performHapticFeedback", new Class<?>[]{int.class, double.class, String.class}, a, b, c); }
    public boolean performHapticFeedback(int a, boolean b) { return z("performHapticFeedback", new Class<?>[]{int.class, boolean.class}, a, b); }
    public boolean performHapticFeedback(int a, boolean b, int c) { return z("performHapticFeedback", new Class<?>[]{int.class, boolean.class, int.class}, a, b, c); }
    public boolean performHapticFeedback(String a, boolean b) { return z("performHapticFeedback", new Class<?>[]{String.class, boolean.class}, a, b); }

    public void release() { call("release", new Class<?>[]{}); }
    public void stop() { call("stop", new Class<?>[]{}); }
}
