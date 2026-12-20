package com.android.systemui.plugins.miui.qs;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface MiuiQSHost {
    void addCallback(com.android.systemui.plugins.miui.qs.MiuiQSHost.Callback p0);
    void changeTiles(java.util.List p0, java.util.List p1);
    com.android.systemui.plugins.qs.QSTile createTile(java.lang.String p0);
    java.util.ArrayList getQsFactories();
    java.util.Collection getTiles();
    int indexOf(java.lang.String p0);
    void removeCallback(com.android.systemui.plugins.miui.qs.MiuiQSHost.Callback p0);
    interface Callback {
    }
}
