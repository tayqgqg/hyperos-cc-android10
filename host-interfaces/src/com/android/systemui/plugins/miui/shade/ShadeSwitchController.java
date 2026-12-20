package com.android.systemui.plugins.miui.shade;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface ShadeSwitchController {
    void addOnShadeSwitchChangedListener(com.android.systemui.plugins.miui.shade.ShadeSwitchController.OnShadeSwitchChangedListener p0);
    float getSwitchProgress();
    boolean getSwitching();
    void removeOnShadeSwitchChangedListener(com.android.systemui.plugins.miui.shade.ShadeSwitchController.OnShadeSwitchChangedListener p0);
    interface OnShadeSwitchChangedListener {
    }
}
