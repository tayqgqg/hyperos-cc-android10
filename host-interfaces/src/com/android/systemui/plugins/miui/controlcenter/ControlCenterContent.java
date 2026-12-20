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
    // CONFIRMED by compiler bridge methods in ControlCenterWindowViewController (probe v0.5): the interface declares these two.
    android.view.View getContentView();
    com.android.systemui.plugins.miui.shade.PanelExpandController getExpandController();
    // getPanelBorder(): impl returns android.util.Pair; no bridge seen, so not confirmed as part of the interface (TODO)

    // v0.21: the plugin reads static fields of this type (NoSuchFieldError ExpandState.COLLAPSED), so it is an enum on the host.
    // COLLAPSED is confirmed by the v0.20 log; the other names are guesses until the DEXREF lines of the v0.21 report list the real ones.
    enum ExpandState { COLLAPSED, EXPANDED, EXPANDING, COLLAPSING }
    interface OnExpandChangedListener {
        void onBlurRatioChanged(float p0);
        void onExpandProgressChanged(float p0);
        void onExpandStateChanged(com.android.systemui.plugins.miui.controlcenter.ControlCenterContent.ExpandState p0);
        void onExpansionChanged(float p0);
        void onFooterClipChanged(boolean p0);
        void onHeaderClipChanged(boolean p0);
    }
}
