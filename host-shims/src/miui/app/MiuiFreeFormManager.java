package miui.app;

/** Load-time placeholder (absent on MIUI 12.0.3): freeform windows reported as unsupported (version 0). */
public class MiuiFreeFormManager {
    public static int getMiuiFreeformVersion() { return 0; }
    public static void registerFreeformCallback(IFreeformCallback callback) {}
    public static void unregisterFreeformCallback(IFreeformCallback callback) {}

    public static class MiuiFreeFormStackInfo {
        public int displayId;
        public boolean inPinMode;
        public String packageName;
        public int stackId;
        public int userId;
        public boolean isInFreeFormMode() { return false; }
        public boolean isInMiniFreeFormMode() { return false; }
    }
}
