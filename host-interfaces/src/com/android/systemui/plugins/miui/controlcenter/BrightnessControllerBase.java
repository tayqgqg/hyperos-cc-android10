package com.android.systemui.plugins.miui.controlcenter;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface BrightnessControllerBase {
    void addToggleSlider(com.android.systemui.plugins.miui.controlcenter.ToggleSliderBase p0);
    android.view.View getBrightnessMirrorBlurProvider();
    void registerCallbacks();
    void removeToggleSlider(com.android.systemui.plugins.miui.controlcenter.ToggleSliderBase p0);
    void unregisterCallbacks();
}
