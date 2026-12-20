package com.android.systemui.plugins.miui.controlcenter;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface ControlCenterContent {
    // INFERRED from ControlCenterWindowViewController: its non-final public methods (Kotlin classes are final
    // by default, so 'open' members are overrides of this contract). Verify each against bytecode before use.
    void addOnExpandStateChangedListener(OnExpandChangedListener l);
    void removeOnExpandStateChangedListener(OnExpandChangedListener l);
    void destroy();
    boolean getAllowInterceptSwitchEvent();
    ExpandState getExpandState();
    boolean getSwitchable();
    boolean handleExpandTouchEvent(android.view.MotionEvent e);
    boolean handleExternalTouchEvent(android.view.MotionEvent e);
    boolean handleKeyEvent(android.view.KeyEvent e);
    void hidePanel(boolean animate, boolean fromUser);
    void showPanel(boolean animate, boolean fromUser);
    // getPanelBorder(): kotlin.Pair<Float,Float>  -> needs kotlin-stdlib on the host classpath (TODO)
    // getContentView(): android.view.View subtype  -> TODO confirm return type

    interface ExpandState {
    }
    interface OnExpandChangedListener {
        void onBlurRatioChanged(float p0);
        void onExpandProgressChanged(float p0);
        void onExpandStateChanged(com.android.systemui.plugins.miui.controlcenter.ControlCenterContent.ExpandState p0);
        void onExpansionChanged(float p0);
        void onFooterClipChanged(boolean p0);
        void onHeaderClipChanged(boolean p0);
    }
}
