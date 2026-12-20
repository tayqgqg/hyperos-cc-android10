package com.android.systemui.plugins.miui.settings;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface SuperSaveModeController {
    void addCallback(com.android.systemui.plugins.miui.settings.SuperSaveModeController.SuperSaveModeChangeListener p0);
    boolean isActive();
    void removeCallback(com.android.systemui.plugins.miui.settings.SuperSaveModeController.SuperSaveModeChangeListener p0);
    interface SuperSaveModeChangeListener {
    }
}
