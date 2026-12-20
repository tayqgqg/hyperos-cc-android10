package com.android.systemui.plugins.miui.shade;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface PanelExpandController {
    void addCallback(com.android.systemui.plugins.miui.shade.PanelExpandController.Callback p0);
    boolean getAppearance();
    float getBlurRatio();
    float getExpandHeight();
    float getExpandThresh();
    boolean getVisible();
    void removeCallback(com.android.systemui.plugins.miui.shade.PanelExpandController.Callback p0);
    interface Callback {
        void onAppearanceChanged(boolean p0, boolean p1);
        void onBlurRatioChanged(float p0);
        void onExpandHeightChanged(float p0, float p1, boolean p2, boolean p3);
        void onExpansionChanged(float p0);
        void onStretchHeightChanged(float p0);
        void onVisibleChanged(boolean p0);
    }
}
