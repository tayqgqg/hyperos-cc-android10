package de.robv.android.xposed;
public final class XposedHelpers {
    public static XC_MethodHook.Unhook findAndHookMethod(String className, ClassLoader cl, String method, Object... parameterTypesAndCallback) { return null; }
    public static XC_MethodHook.Unhook findAndHookMethod(Class<?> clazz, String method, Object... parameterTypesAndCallback) { return null; }
    public static Class<?> findClass(String name, ClassLoader cl) { return null; }
    public static Class<?> findClassIfExists(String name, ClassLoader cl) { return null; }
    public static Object callMethod(Object obj, String method, Object... args) { return null; }
    public static Object callStaticMethod(Class<?> clazz, String method, Object... args) { return null; }
    public static Object getObjectField(Object obj, String field) { return null; }
}
