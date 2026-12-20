package com.android.systemui.plugins.miui.controlcenter;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface BrightnessControllerBase {
    default void addToggleSlider(com.android.systemui.plugins.miui.controlcenter.ToggleSliderBase p0) {}
    default android.view.View getBrightnessMirrorBlurProvider() { return null; }
    default void registerCallbacks() {}
    default void removeToggleSlider(com.android.systemui.plugins.miui.controlcenter.ToggleSliderBase p0) {}
    default void unregisterCallbacks() {}
}
