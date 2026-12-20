package com.xiaomi.mimotion;

/** Load-time placeholder (absent on MIUI 12.0.3): motion-refresh feature reported as disabled. */
public class MimotionUtils {
    public static boolean isEnabled() { return false; }
    public static void setEnable(boolean enable) {}
    public static boolean setPreferredRefreshRate(Object window, int rate) { return false; }
}
