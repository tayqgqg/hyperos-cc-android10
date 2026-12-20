package com.android.systemui.plugins.miui.controlcenter;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface ControlCenterContent {
    // INFERRED from ControlCenterWindowViewController: its non-final public methods (Kotlin classes are final
    // by default, so 'open' members are overrides of this contract). Verify each against bytecode before use.
    default void addOnExpandStateChangedListener(OnExpandChangedListener l) {}
    default void removeOnExpandStateChangedListener(OnExpandChangedListener l) {}
    default void destroy() {}
    default boolean getAllowInterceptSwitchEvent() { return false; }
    default ExpandState getExpandState() { return null; }
    default boolean getSwitchable() { return false; }
    default boolean handleExpandTouchEvent(android.view.MotionEvent e) { return false; }
    default boolean handleExternalTouchEvent(android.view.MotionEvent e) { return false; }
    default boolean handleKeyEvent(android.view.KeyEvent e) { return false; }
    default void hidePanel(boolean animate, boolean fromUser) {}
    default void showPanel(boolean animate, boolean fromUser) {}
    // CONFIRMED by compiler bridge methods in ControlCenterWindowViewController (probe v0.5): the interface declares these two.
    default android.view.View getContentView() { return null; }
    default com.android.systemui.plugins.miui.shade.PanelExpandController getExpandController() { return null; }
    // getPanelBorder(): impl returns android.util.Pair; no bridge seen, so not confirmed as part of the interface (TODO)

    // v0.21: the plugin reads static fields of this type (NoSuchFieldError ExpandState.COLLAPSED), so it is an enum on the host.
    // COLLAPSED is confirmed by the v0.20 log; DEXREF (v0.21 report) confirms exactly these three.
    enum ExpandState { COLLAPSED, EXPANDED, EXPANDING }
    interface OnExpandChangedListener {
        default void onBlurRatioChanged(float p0) {}
        default void onExpandProgressChanged(float p0) {}
        default void onExpandStateChanged(com.android.systemui.plugins.miui.controlcenter.ControlCenterContent.ExpandState p0) {}
        default void onExpansionChanged(float p0) {}
        default void onFooterClipChanged(boolean p0) {}
        default void onHeaderClipChanged(boolean p0) {}
    }
}
