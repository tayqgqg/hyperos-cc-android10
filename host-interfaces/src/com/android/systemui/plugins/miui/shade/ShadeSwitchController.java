package com.android.systemui.plugins.miui.shade;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface ShadeSwitchController {
    default void addOnShadeSwitchChangedListener(com.android.systemui.plugins.miui.shade.ShadeSwitchController.OnShadeSwitchChangedListener p0) {}
    default float getSwitchProgress() { return 0f; }
    default boolean getSwitching() { return false; }
    default void removeOnShadeSwitchChangedListener(com.android.systemui.plugins.miui.shade.ShadeSwitchController.OnShadeSwitchChangedListener p0) {}
    interface OnShadeSwitchChangedListener {
    }
}
