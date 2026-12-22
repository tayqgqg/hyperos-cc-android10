package com.android.systemui.plugins.miui.qs;

import android.content.Intent;
import com.android.systemui.plugins.qs.QSTile;

/**
 * v0.39.71: plugin-side view of MiuiQSTile. MIUI 12's interface names the host's QSTile$Callback, while the plugin's tiles (XdCaffeineTile)
 * see the module's override, so they failed to link and wide "card" tiles left the list empty. Members as dumped by v0.39.70.
 */
public interface MiuiQSTile {
    void addCallback(QSTile.Callback c);
    String composeChangeAnnouncement();
    Intent getLongClickIntent();
    int getMetricsCategory();
    QSTile.State getState();
    String getTileSpec();
    void handleClick();
    boolean isAvailable();
    QSTile.State newTileState();
    void refreshState(Object arg);
    void removeCallback(QSTile.Callback c);
    void setListening(boolean listening);
}
