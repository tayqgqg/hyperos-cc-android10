package com.android.systemui.plugins.miui.shade;

// v0.22: every method is `default`. The plugin implements these callbacks without overriding every method (in the real host interface some
// have bodies), so an abstract stub caused AbstractMethodError (Callback.onStretchHeightChanged) in the v0.21 log.
// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface PanelExpandController {
    default void addCallback(com.android.systemui.plugins.miui.shade.PanelExpandController.Callback p0) {}
    default boolean getAppearance() { return false; }
    default float getBlurRatio() { return 0f; }
    default float getExpandHeight() { return 0f; }
    default float getExpandThresh() { return 0f; }
    default boolean getVisible() { return false; }
    default void removeCallback(com.android.systemui.plugins.miui.shade.PanelExpandController.Callback p0) {}
    interface Callback {
        default void onAppearanceChanged(boolean p0, boolean p1) {}
        default void onBlurRatioChanged(float p0) {}
        default void onExpandHeightChanged(float p0, float p1, boolean p2, boolean p3) {}
        default void onExpansionChanged(float p0) {}
        default void onStretchHeightChanged(float p0) {}
        default void onVisibleChanged(boolean p0) {}
    }
}
