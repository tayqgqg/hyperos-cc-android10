package com.android.systemui.plugins.qs;

/**
 * v0.39.8: plugin-side view of QSTile. MIUI 12's interface lacks members the plugin calls (isConnected, ...), so the plugin
 * loader sees this one and PluginDependency wraps each real tile in a proxy. The nested types still come from the host.
 */
public interface QSTile {
    void addCallback(Callback c);
    void click();
    void destroy();
    Object getDetailAdapter();
    State getState();
    CharSequence getTileLabel();
    String getTileSpec();
    boolean isAvailable();
    boolean isConnected();
    void longClick();
    void refreshState();
    void removeCallback(Callback c);
    void removeCallbacks();
    void removeCallbacksByType(int type);
    void secondaryClick();
    void setDetailListening(boolean show);
    void setListening(Object client, boolean listening);
    void setTileSpec(String spec);
    void userSwitch(int user);

    interface Callback { }
    class State { }
}
