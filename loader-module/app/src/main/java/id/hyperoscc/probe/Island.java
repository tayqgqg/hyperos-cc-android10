package id.hyperoscc.probe;

import android.os.Handler;
import android.os.Looper;
import com.example.musicisland.IslandController;
import com.example.musicisland.MainHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.io.File;

/** Starts the music pill and hides it while the control center panel is open. Off: marker hypercc_nopill. */
final class Island {
    /** Set by Live. */
    static volatile Live panel;

    static void start(XC_LoadPackage.LoadPackageParam lp) {
        try {
            if (new File("/data/user_de/0/com.android.systemui/files/hypercc_nopill").exists()) {
                XposedBridge.log("HyperCC: pill off (hypercc_nopill)");
                return;
            }
            new MainHook().handleLoadPackage(lp);
            watchPanel();
            XposedBridge.log("HyperCC: pill loaded");
        } catch (Throwable t) {
            XposedBridge.log("HyperCC: pill failed: " + t);
        }
    }

    private static void watchPanel() {
        final Handler h = new Handler(Looper.getMainLooper());
        h.post(new Runnable() {
            private boolean last;
            @Override public void run() {
                Live l = panel;
                boolean now = l != null && l.panelShown();
                if (now != last) {
                    last = now;
                    IslandController.setPanelOpen(now);
                }
                try {
                    Jiggle.update(l != null && l.editingNow() ? l.editList() : null);
                } catch (Throwable t) { XposedBridge.log("HyperCC: jiggle: " + t); }
                try {
                    PillSheet.chip(l != null && l.editingNow() ? l : null);
                } catch (Throwable t) { XposedBridge.log("HyperCC: pill chip: " + t); }
                h.postDelayed(this, 250);
            }
        });
    }
}
