package com.android.systemui.plugins.miui.settings;

// GENERATED from plugin dex method references (MIUISystemUIPlugin 17.1.5.51.0). Callable surface only;
// interfaces the plugin *implements* (marked IMPLEMENTED) need their abstract methods completed from the implementer classes.

public interface IUserTracker {
    void addCallback(com.android.systemui.plugins.miui.settings.IUserTracker.Callback p0, java.util.concurrent.Executor p1);
    int getUserId();
    void removeCallback(com.android.systemui.plugins.miui.settings.IUserTracker.Callback p0);
    interface Callback {
    }
}
