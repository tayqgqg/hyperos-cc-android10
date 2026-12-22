package id.hyperoscc.probe;

import android.content.Context;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Stage 1: read-only. Runs the probe once, in the main SystemUI process, in a background thread. */
public class HookEntry implements IXposedHookLoadPackage {
    private static volatile boolean started;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lp) {
        if ("android".equals(lp.packageName) && "android".equals(lp.processName)) {
            PowerSpy.hook(lp.classLoader);
            return;
        }
        if (!"com.android.systemui".equals(lp.packageName)) return;
        XposedBridge.log("HyperCC: handleLoadPackage proc=" + lp.processName + " first=" + lp.isFirstApplication);
        if (!"com.android.systemui".equals(lp.processName)) return;
        Island.start(lp);
        VolumeBar.hook(lp.classLoader);
        PowerMenu.hook(lp.classLoader);
        try {
            XposedHelpers.findAndHookMethod("com.android.systemui.SystemUIApplication", lp.classLoader, "onCreate",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        XposedBridge.log("HyperCC: SystemUIApplication.onCreate fired");
                        if (started) return;
                        started = true;
                        final Context ctx = (Context) param.thisObject;
                        final ClassLoader host = lp.classLoader;
                        try { PowerMenu.listen(ctx); }
                        catch (Throwable t) { XposedBridge.log("HyperCC: power listener failed: " + t); }
                        Thread t = new Thread(new Runnable() {
                            @Override public void run() {
                                try { Thread.sleep(10000); } catch (InterruptedException ignored) {}
                                Probe.run(ctx, host);
                            }
                        }, "hypercc-probe");
                        t.setDaemon(true);
                        t.start();
                    }
                });
            XposedBridge.log("HyperCC: hook on SystemUIApplication.onCreate installed");
        } catch (Throwable t) {
            XposedBridge.log("HyperCC: hook failed: " + t);
        }
    }
}
