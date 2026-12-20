package com.android.systemui.plugins.miui.shade;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface ShadeHeaderController {
    default float getCombinedHeaderHeight() { return 0f; }
    default void registerHeader(com.android.systemui.plugins.miui.shade.ShadeHeader p0) {}
    default void transitionTo(int p0, boolean p1) {}
    // Kotlin default-argument bridge: the plugin calls it with invokestatic, so it must be static here (mask bit1 = use default for 'animate').
    static void transitionTo$default(com.android.systemui.plugins.miui.shade.ShadeHeaderController p0, int p1, boolean p2, int p3, java.lang.Object p4) {
        if ((p3 & 2) != 0) p2 = false;
        p0.transitionTo(p1, p2);
    }
    default void unregisterHeader(com.android.systemui.plugins.miui.shade.ShadeHeader p0) {}
}
