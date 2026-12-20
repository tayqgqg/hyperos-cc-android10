package com.android.systemui.plugins.miui.qs;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface MiuiQSHost {
    default void addCallback(com.android.systemui.plugins.miui.qs.MiuiQSHost.Callback p0) {}
    default void changeTiles(java.util.List p0, java.util.List p1) {}
    default com.android.systemui.plugins.qs.QSTile createTile(java.lang.String p0) { return null; }
    default java.util.ArrayList getQsFactories() { return null; }
    default java.util.Collection getTiles() { return null; }
    default int indexOf(java.lang.String p0) { return 0; }
    // v0.39: the real QSTileHost has these; the plugin's MiuiQSHostCompat looks up getQsStockTiles by reflection.
    default java.lang.String getQsStockTiles() { return null; }
    default java.lang.String getQsDefaultTiles() { return null; }
    default void removeCallback(com.android.systemui.plugins.miui.qs.MiuiQSHost.Callback p0) {}
    interface Callback {
    }
}
