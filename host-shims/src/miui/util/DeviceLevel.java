package miui.util;

/**
 * Load-time placeholder for a newer MIUI framework class (absent on MIUI 12.0.3). Real class wins where present.
 * Members taken from the plugin's own references (tools/fwrefs.py). Values are conservative defaults:
 * not a "lite" device and not a "middle" device.
 */
public class DeviceLevel {
    public static boolean IS_MIUI_LITE_VERSION = false;
    public static boolean IS_MIUI_MIDDLE_VERSION = false;

    public DeviceLevel() {}

    public static int getMiuiLiteVersion() { return 0; }
}
