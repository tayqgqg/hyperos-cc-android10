package id.hyperoscc.probe;

import android.content.Context;
import android.os.UserHandle;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Replacements for plugin methods that call framework API newer than Android 10. A call to a missing method cannot be hooked
 * (the call site fails to resolve with NoSuchMethodError), so the CALLER is replaced instead. Nothing here throws.
 *
 * v0.19: com.android.systemui.settings.UserTrackerImpl (AOSP code bundled in the plugin) calls Context.createContextAsUser(UserHandle,int)
 * (API 30) in setUserIdInternal, and Context.registerReceiverForAllUsers (API 31) in initialize. Both are replaced by a version that
 * uses the context it was given and registers nothing (the probe only ever runs for the current user).
 */
final class PluginPatches {
    static final String USER_TRACKER = "com.android.systemui.settings.UserTrackerImpl";

    private PluginPatches() {}

    /** UserHandle.of / UserHandle(int) are hidden: reflection, constructor as fallback. */
    private static UserHandle userHandle(int id) throws Throwable {
        try { return (UserHandle) UserHandle.class.getMethod("of", int.class).invoke(null, id); }
        catch (Throwable t) { return UserHandle.class.getConstructor(int.class).newInstance(id); }
    }

    /** Current user id (UserHandle.myUserId is hidden): uid / 100000. */
    private static int myUser() { return android.os.Process.myUid() / 100000; }

    static void install(ClassLoader plugin, final Contract.Sink out) {
        try { patchUserTracker(plugin, out); }
        catch (Throwable t) { out.line("PATCH UserTrackerImpl failed: " + t); }
        try { patchWindowUtils(plugin, out); }
        catch (Throwable t) { out.line("PATCH WindowUtils failed: " + t); }
        boolean provOk = false;
        try { provOk = patchAnimationProvider(plugin, out); }
        catch (Throwable t) { out.line("PATCH AnimationProvider failed: " + t); }
        if (!provOk) {
            try { patchFrameProvider(plugin, out); }
            catch (Throwable t) { out.line("PATCH FrameCallbackProvider failed: " + t); }
        }
        try { guardControllerTree(plugin, out); }
        catch (Throwable t) { out.line("PATCH controller tree guard failed: " + t); }
        try { patchKeyguardListener(plugin, out); }
        catch (Throwable t) { out.line("PATCH keyguard listener failed: " + t); }
        try { patchTileViews(plugin, out); }
        catch (Throwable t) { out.line("PATCH tile views failed: " + t); }
        try { patchBlur(plugin, out); }
        catch (Throwable t) { out.line("PATCH BlurController failed: " + t); }
    }

    // ---------------------------------------------------------------- blur (BackgroundBlurDrawable is Android 12, missing on Android 10)

    private static int blurSwallowed;

    /**
     * v0.39.5 log: the panel stays at expansion ~0.09 / ExpandState.EXPANDING, items at alpha 0, and touches do nothing. Cause:
     * the expand animation (miuix/Folme) calls BlurController$animListener$1.onUpdate -> BlurController.setBlurRatio, which names
     * com.android.internal.graphics.drawable.BackgroundBlurDrawable (not on Android 10). NoClassDefFoundError inside the animation
     * update aborts the animation frame, so expansion never reaches 1. Every BlurController method now swallows linkage errors
     * (the blur itself is simply not drawn), so the animation can finish.
     */
    private static void patchBlur(final ClassLoader plugin, final Contract.Sink out) throws Throwable {
        Class<?> c = plugin.loadClass("miui.systemui.controlcenter.windowview.BlurController");
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (!param.hasThrowable()) return;
                    Throwable t = param.getThrowable();
                    boolean linkage = false;
                    for (Throwable x = t; x != null; x = x.getCause()) if (x instanceof LinkageError) linkage = true;
                    if (!linkage) return;
                    synchronized (REPORTED) { blurSwallowed++; if (blurSwallowed <= 4) out.line("BLURGUARD swallowed #" + blurSwallowed + " in " + param.method + ": " + t); }
                    Object r = null;
                    if (param.method instanceof Method) {
                        Class<?> rt = ((Method) param.method).getReturnType();
                        if (rt == boolean.class) r = Boolean.FALSE;
                        else if (rt == int.class) r = Integer.valueOf(0);
                        else if (rt == float.class) r = Float.valueOf(0f);
                        else if (rt == long.class) r = Long.valueOf(0L);
                        else if (rt == double.class) r = Double.valueOf(0d);
                        else if (rt == short.class) r = Short.valueOf((short) 0);
                        else if (rt == byte.class) r = Byte.valueOf((byte) 0);
                        else if (rt == char.class) r = Character.valueOf((char) 0);
                    }
                    param.setResult(r);
                } catch (Throwable ignored) {}
            }
        };
        java.util.TreeSet<String> names = new java.util.TreeSet<String>();
        for (Method m : c.getDeclaredMethods()) names.add(m.getName());
        StringBuilder sb = new StringBuilder("PATCH hooked BlurController:");
        int total = 0;
        for (String n : names) { int k = hookAll(plugin, c, n, h, out); total += k; if (k > 0) sb.append(' ').append(n).append(" x").append(k); }
        out.line(sb.toString() + " (total " + total + ")");
    }

    // ---------------------------------------------------------------- miuix animation frame provider

    /**
     * v0.39. v0.38 log: the sliders were empty because miuix AnimationHandler.getProvider() picks FrameCallbackProvider33, whose interface
     * Choreographer$VsyncCallback (API 33) does not exist on Android 10: NoClassDefFoundError inside SeekBar.setProgressDrawable, which aborts
     * the drawable setup. Instead of skipping frames (v0.27) or shimming the class (v0.25, NoSuchMethodError on postVsyncCallback) hand the
     * handler a FrameCallbackProvider16 (plain Choreographer.FrameCallback), so animations really tick. Done for both bundled copies of the handler.
     */
    private static boolean patchAnimationProvider(ClassLoader plugin, final Contract.Sink out) {
        String[] handlers = {
            "miuix.animation.physics.AnimationHandler",
            "miuix.overscroller.internal.dynamicanimation.animation.AnimationHandler"
        };
        boolean any = false;
        for (final String hn : handlers) {
            try {
                final Class<?> hc = plugin.loadClass(hn);
                final Class<?> p16 = plugin.loadClass(hn + "$FrameCallbackProvider16");
                final Class<?> disp = plugin.loadClass(hn + "$AnimationCallbackDispatcher");
                final Field fProv = hc.getDeclaredField("mProvider"); fProv.setAccessible(true);
                final Field fDisp = hc.getDeclaredField("mCallbackDispatcher"); fDisp.setAccessible(true);
                final Constructor<?> k = p16.getDeclaredConstructor(disp); k.setAccessible(true);
                XC_MethodHook h = new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Object self = param.thisObject;
                            Object cur = fProv.get(self);
                            boolean recreate = param.method.getName().equals("recreateProvider");
                            if (cur == null || (recreate && !p16.isInstance(cur))) {
                                cur = k.newInstance(fDisp.get(self));
                                fProv.set(self, cur);
                                if (providerLogs++ < 4) out.line("PATCH " + hn.substring(hn.lastIndexOf('.') + 1) + " provider -> FrameCallbackProvider16 (" + param.method.getName() + ")");
                            }
                            param.setResult(recreate ? null : cur);
                        } catch (Throwable t) { if (providerLogs++ < 8) out.line("PATCH provider hook FAILED: " + t); }
                    }
                };
                int n = hookAll(plugin, hc, "getProvider", h, out) + hookAll(plugin, hc, "recreateProvider", h, out);
                out.line("PATCH " + hn + ": provider hooks x" + n);
                if (n > 0) any = true;
            } catch (Throwable t) { out.line("PATCH provider for " + hn + " not applied: " + t); }
        }
        return any;
    }

    private static int providerLogs = 0;

    private static int frameSkips = 0;

    /**
     * v0.25/v0.26 logs: miuix AnimationHandler$FrameCallbackProvider33.postFrameCallback calls Choreographer.postVsyncCallback (API 33) on the main
     * thread, which killed SystemUI. Skip the call (animations simply do not tick); the main panel is drawn with forced rest state anyway.
     */
    private static void patchFrameProvider(ClassLoader plugin, final Contract.Sink out) throws Throwable {
        final String cn = "miuix.animation.physics.AnimationHandler$FrameCallbackProvider33";
        try { dumpMembers(plugin.loadClass("miuix.animation.physics.AnimationHandler"), out, "PATCH members"); } catch (Throwable t) { out.line("PATCH AnimationHandler dump: " + t); }
        Class<?> c = plugin.loadClass(cn);
        dumpMembers(c, out, "PATCH members");
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (frameSkips++ < 3) out.line("PATCH FrameCallbackProvider33.postFrameCallback skipped (API 33 postVsyncCallback)");
                param.setResult(null);
            }
        };
        int n = 0;
        try { n = hookAll(plugin, c, "postFrameCallback", h, out); }
        catch (Throwable t) {
            try { XposedHelpers.findAndHookMethod(cn, plugin, "postFrameCallback", h); n = 1; }
            catch (Throwable t2) { out.line("PATCH FrameCallbackProvider33 hook failed: " + t + " / " + t2); }
        }
        out.line("PATCH hooked FrameCallbackProvider33.postFrameCallback x" + n);
    }

    // ---------------------------------------------------------------- iOS-mode gate (v0.35)

    private static int gateLogs = 0;

    /**
     * v0.34 log: MainPanelRecyclerView lays its items out with com.kashi.ios.IosLayout (modded plugin), which is always installed by MainPanelAdapter.
     * IosLayout.onLayoutChildren runs its own page layout when IosLayout.on() is true (on() = Ios.active()), otherwise it calls the stock
     * NewGridLayoutManager. In the v0.34 run NewGridLayoutManager stayed at mAvail=0/mItemTops=[] (never ran), and the items sit at
     * y = recycler height + 17 (2064 detached, 2174 in a 2157px window): the iOS "second page" while the first page (the tile grid) is empty.
     * Always logs what the gate returns (first 6 calls). With disable=true (marker hypercc_noios) both Ios.active() and IosLayout.on() return false.
     */
    static void iosGate(ClassLoader plugin, final boolean disable, final Contract.Sink out) {
        final Class<?> ios;
        try { ios = plugin.loadClass("com.kashi.ios.Ios"); }
        catch (Throwable t) { out.line("IOS gate: Ios class not loadable: " + t); return; }
        try {
            Class<?> sig = plugin.loadClass("com.kashi.ios.IosSig");
            Field f = sig.getDeclaredField("sOk");
            f.setAccessible(true);
            out.line("IOS gate: IosSig.sOk (before first call)=" + f.get(null));
        } catch (Throwable t) { out.line("IOS gate: IosSig.sOk unreadable: " + t); }
        final Class<?> sigCls;
        Class<?> sc = null;
        try { sc = plugin.loadClass("com.kashi.ios.IosSig"); } catch (Throwable ignored) {}
        sigCls = sc;
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try {
                    String who = param.method.getDeclaringClass().getSimpleName() + "." + param.method.getName();
                    Object orig = param.getResult();
                    if (gateLogs++ < 6) {
                        String sok = "?";
                        try { Field f = sigCls.getDeclaredField("sOk"); f.setAccessible(true); sok = String.valueOf(f.get(null)); } catch (Throwable ignored) {}
                        out.line("IOS gate: " + who + "() original=" + orig + " IosSig.sOk=" + sok + (disable ? " -> forced false" : " (not forced)"));
                    }
                    if (disable) param.setResult(Boolean.FALSE);
                } catch (Throwable ignored) {}
            }
        };
        int n = 0;
        try { n += hookAll(plugin, ios, "active", h, out); } catch (Throwable t) { out.line("IOS gate: hook Ios.active failed: " + t); }
        try { n += hookAll(plugin, plugin.loadClass("com.kashi.ios.IosLayout"), "on", h, out); } catch (Throwable t) { out.line("IOS gate: hook IosLayout.on failed: " + t); }
        out.line("IOS gate: hooked " + n + " method(s), disable=" + disable);
    }

    // ---------------------------------------------------------------- KeyguardManager.addKeyguardLockedStateListener (API 33)

    /**
     * v0.39.46 log: onCreate of the two entry controllers stops at this call, so the rest of ViewController.init never ran.
     * End onCreate normally and ask for the two availability updates the class declares (assumed to be what onCreate would do next).
     */
    private static void patchKeyguardListener(final ClassLoader plugin, final Contract.Sink out) {
        String[] classes = {
            "miui.systemui.controlcenter.panel.main.devicecenter.entry.DeviceCenterEntryController",
            "miui.systemui.controlcenter.panel.main.devicecontrol.DeviceControlsEntryController"
        };
        for (final String cn : classes) {
            try {
                XposedHelpers.findAndHookMethod(cn, plugin, "onCreate", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Throwable t = param.getThrowable();
                            if (!(t instanceof NoSuchMethodError) || !String.valueOf(t.getMessage()).contains("addKeyguardLockedStateListener")) return;
                            param.setResult(null);
                            String done = "";
                            for (String n : new String[] { "updateAvailableOfSettings", "updateAvailableInKeyguard" }) {
                                try { Method m = param.thisObject.getClass().getDeclaredMethod(n); m.setAccessible(true); m.invoke(param.thisObject); done += " " + n; }
                                catch (Throwable x) { out.line("KGFIX " + n + " failed: " + x); }
                            }
                            out.line("KGFIX " + param.thisObject.getClass().getSimpleName() + ".onCreate continued, ran:" + done);
                        } catch (Throwable ignored) {}
                    }
                });
                out.line("PATCH hooked onCreate of " + cn.substring(cn.lastIndexOf('.') + 1));
            } catch (Throwable t) { out.line("PATCH keyguard listener " + cn + " not applied: " + t); }
        }
    }

    // ---------------------------------------------------------------- controller tree

    private static final java.util.Set<String> REPORTED = new java.util.HashSet<String>();

    /**
     * ControlCenterViewController.dispatchCreate runs onCreate of every child controller. One child that hits a missing API
     * (v0.19 log: DeviceCenterEntryController -> KeyguardManager.addKeyguardLockedStateListener, API 33) aborted the whole inflate.
     * Swallow it per controller instead, and report each failing class once (with its members), so one run lists all of them.
     */
    private static void guardControllerTree(final ClassLoader plugin, final Contract.Sink out) throws Throwable {
        Class<?> c = plugin.loadClass("miui.systemui.controlcenter.utils.ControlCenterViewController");
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (!param.hasThrowable()) return;
                    Throwable t = param.getThrowable();
                    String who = param.thisObject == null ? "?" : param.thisObject.getClass().getName();
                    out.line("GUARD controller swallowed in " + who + ".dispatch*: " + Stage4.chain(t));
                    boolean first;
                    synchronized (REPORTED) { first = REPORTED.add(who); }
                    if (first) { dumpMembers(param.thisObject.getClass(), out, "B diag class"); }
                    param.setResult(null);
                } catch (Throwable ignored) {}
            }
        };
        java.util.TreeSet<String> names = new java.util.TreeSet<String>();
        for (Method m : c.getDeclaredMethods()) if (m.getName().startsWith("dispatch")) names.add(m.getName());
        StringBuilder sb = new StringBuilder("PATCH hooked ControlCenterViewController:");
        for (String n : names) sb.append(' ').append(n).append(" x").append(hookAll(plugin, c, n, h, out));
        out.line(sb.toString());
    }

    // ---------------------------------------------------------------- miuix WindowUtils (WindowManager.getMaximumWindowMetrics is API 30)

    /** miuix.core.util.WindowUtils calls getMaximumWindowMetrics; on failure return the display size instead (Point/Rect results). */
    private static void patchWindowUtils(final ClassLoader plugin, final Contract.Sink out) throws Throwable {
        Class<?> c = plugin.loadClass("miuix.core.util.WindowUtils");
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (!param.hasThrowable()) return;
                    Throwable t = param.getThrowable();
                    if (!(t instanceof LinkageError)) return;
                    Method mm = (Method) param.method;
                    Class<?> rt = mm.getReturnType();
                    android.util.DisplayMetrics dm = ((Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null)).getResources().getDisplayMetrics();
                    int w = dm.widthPixels, hh = dm.heightPixels;
                    if (mm.getName().endsWith("Dp")) { w = Math.round(w / dm.density); hh = Math.round(hh / dm.density); }
                    if (rt == void.class) {
                        // v0.25 log: getScreenSize(WindowManager, Context, Point) returns void and fills the Point it was given.
                        int filled = 0;
                        if (param.args != null) for (Object o : param.args) {
                            if (o instanceof android.graphics.Point) { ((android.graphics.Point) o).set(w, hh); filled++; }
                            else if (o instanceof android.graphics.Rect) { ((android.graphics.Rect) o).set(0, 0, w, hh); filled++; }
                        }
                        out.line("PATCH WindowUtils " + mm.getName() + " (void) filled " + filled + " out-param(s) with " + w + "x" + hh);
                        if (filled > 0) param.setResult(null);
                        return;
                    }
                    Object r = null;
                    if (rt == android.graphics.Point.class) r = new android.graphics.Point(w, hh);
                    else if (rt == android.graphics.Rect.class) r = new android.graphics.Rect(0, 0, w, hh);
                    else { out.line("PATCH WindowUtils " + mm + " failed, return type " + rt.getName() + " not handled: " + t); return; }
                    out.line("PATCH WindowUtils " + mm.getName() + " -> " + w + "x" + hh);
                    param.setResult(r);
                } catch (Throwable ignored) {}
            }
        };
        Method[] ms = null;
        try { ms = c.getDeclaredMethods(); }
        catch (Throwable t) { out.line("PATCH WindowUtils getDeclaredMethods failed (" + t + "), hooking known names by signature"); }
        StringBuilder sb = new StringBuilder("PATCH hooked WindowUtils:");
        if (ms != null) {
            java.util.TreeSet<String> names = new java.util.TreeSet<String>();
            for (Method m : ms) {
                Class<?> rt = m.getReturnType();
                boolean outParam = false;
                for (Class<?> pt : m.getParameterTypes()) if (pt == android.graphics.Point.class || pt == android.graphics.Rect.class) outParam = true;
                if (rt == android.graphics.Point.class || rt == android.graphics.Rect.class || (rt == void.class && outParam)) names.add(m.getName());
            }
            for (String n : names) sb.append(' ').append(n).append(" x").append(hookAll(plugin, c, n, h, out));
        } else {
            // v0.24 log: getDeclaredMethods threw NoClassDefFoundError(WindowMetrics), so nothing was hooked. Look the methods up by exact signature instead.
            String[] names = { "getScreenSize", "getWindowSize", "getRealSize", "getDisplaySize", "getAppSize", "getMaxScreenSize" };
            Class<?>[][] sigs = { { Context.class }, {}, { Context.class, boolean.class }, { Context.class, int.class }, { android.view.View.class } };
            for (String n : names) {
                int cnt = 0;
                for (Class<?>[] sg : sigs) {
                    try {
                        Object[] a = new Object[sg.length + 1];
                        System.arraycopy(sg, 0, a, 0, sg.length);
                        a[sg.length] = h;
                        XposedHelpers.findAndHookMethod(c.getName(), plugin, n, a);
                        cnt++;
                    } catch (Throwable ignored) {}
                }
                sb.append(' ').append(n).append(" x").append(cnt);
            }
        }
        out.line(sb.toString());
    }

    // ---------------------------------------------------------------- UserTrackerImpl

    private static void patchUserTracker(final ClassLoader plugin, final Contract.Sink out) throws Throwable {
        Class<?> c = plugin.loadClass(USER_TRACKER);
        dumpMembers(c, out, "PATCH members");
        XC_MethodHook initHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try { applyUser(plugin, param.thisObject, param.args, true, out); } catch (Throwable t) { out.line("PATCH initialize failed: " + Stage4.chain(t)); }
                param.setResult(null); // skip the original in every case: it would throw NoSuchMethodError
            }
        };
        XC_MethodHook setHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                Object r = null;
                try { r = applyUser(plugin, param.thisObject, param.args, false, out); } catch (Throwable t) { out.line("PATCH setUserIdInternal failed: " + Stage4.chain(t)); }
                param.setResult(r);
            }
        };
        out.line("PATCH hooked UserTrackerImpl.initialize x" + hookAll(plugin, c, "initialize", initHook, out)
                + ", setUserIdInternal x" + hookAll(plugin, c, "setUserIdInternal", setHook, out));
    }

    /** Fills the tracker the way setUserIdInternal does, minus the missing API. Returns Pair(context, profiles) for the original's return type. */
    private static Object applyUser(ClassLoader plugin, Object self, Object[] args, boolean init, Contract.Sink out) throws Throwable {
        int user = (args != null && args.length > 0 && args[0] instanceof Integer) ? ((Integer) args[0]).intValue() : myUser();
        Context base = (Context) findFieldValue(self, Context.class);
        Object um = findFieldValueByTypeName(self, "android.os.UserManager");
        UserHandle handle = userHandle(user);
        Context ctx = base;
        if (base != null && user != myUser()) {
            try {
                Method m = Context.class.getMethod("createPackageContextAsUser", String.class, int.class, UserHandle.class);
                ctx = (Context) m.invoke(base, base.getPackageName(), 0, handle);
            } catch (Throwable t) { out.line("PATCH createPackageContextAsUser failed, using base context: " + t); }
        }
        List<Object> profiles = new ArrayList<Object>();
        try {
            Method gp = Class.forName("android.os.UserManager").getMethod("getProfiles", int.class);
            Object r = um == null ? null : gp.invoke(um, user);
            if (r instanceof List) profiles.addAll((List<?>) r);
        } catch (Throwable t) { out.line("PATCH getProfiles failed: " + t); }

        boolean a = setProp(self, "userId", Integer.valueOf(user), out);
        boolean b = setProp(self, "userHandle", handle, out);
        boolean d = setProp(self, "userContext", ctx, out);
        boolean e = setProp(self, "userProfiles", profiles, out);
        if (init) setProp(self, "initialized", Boolean.TRUE, null);
        out.line("PATCH " + (init ? "initialize" : "setUserIdInternal") + "(" + user + "): set userId=" + a + " userHandle=" + b + " userContext=" + d + " userProfiles=" + e
                + " base=" + (base == null ? "NULL" : base.getClass().getSimpleName()) + " profiles=" + profiles.size());
        if (init) verify(self, out);
        try {
            Class<?> pair = Class.forName("kotlin.Pair", true, plugin);
            Constructor<?> k = pair.getConstructor(Object.class, Object.class);
            return k.newInstance(ctx, profiles);
        } catch (Throwable t) { return null; }
    }

    /** Read the tracker back through its own getters, so the next report says whether the field guess was right. */
    private static void verify(Object self, Contract.Sink out) {
        String[] g = { "getUserId", "getUserHandle", "getUserContext", "getUserProfiles" };
        StringBuilder sb = new StringBuilder("PATCH verify:");
        for (String n : g) {
            try {
                Method m = self.getClass().getMethod(n);
                Object v = m.invoke(self);
                sb.append(' ').append(n).append('=').append(v == null ? "null" : (v instanceof List ? "List(" + ((List<?>) v).size() + ")" : v instanceof Context ? v.getClass().getSimpleName() : String.valueOf(v)));
            } catch (Throwable t) { sb.append(' ').append(n).append("=ERR:").append(t.getClass().getSimpleName()); }
        }
        out.line(sb.toString());
    }

    // ---------------------------------------------------------------- helpers

    /** Hooks every non-bridge declared method with this name (any parameter list). Returns how many were hooked. */
    /**
     * v0.39.11: QSTileItemView.updateAccessibilityClickOperation loads an androidx class whose static init needs
     * AccessibilityAction.ACTION_PRESS_AND_HOLD (Android 11). The error escaped onBindViewHolder during layout, so the whole
     * panel list stayed 0x0. Skip that method, and keep any other per-tile error from aborting the list's layout.
     */
    private static void patchTileViews(final ClassLoader plugin, final Contract.Sink out) throws Throwable {
        Class<?> view = plugin.loadClass("miui.systemui.controlcenter.qs.tileview.QSTileItemView");
        int skipped = hookAll(plugin, view, "updateAccessibilityClickOperation", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { param.setResult(null); }
        }, out);
        final int[] reported = { 0 };
        XC_MethodHook guard = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!param.hasThrowable()) return;
                if (reported[0]++ < 6) out.line("TILEGUARD swallowed in " + param.method + ": " + Stage4.chain(param.getThrowable()));
                param.setResult(null);
            }
        };
        Class<?> record = plugin.loadClass("miui.systemui.controlcenter.panel.main.qs.QSRecord");
        int guarded = hookAll(plugin, record, "onBindViewHolder", guard, out) + hookAll(plugin, view, "onStateUpdated", guard, out);
        out.line("PATCH tile views: skipped a11y methods=" + skipped + " guarded=" + guarded);
        // v0.39.87: the plugin's own brightness page throws "Cannot round NaN value" from a layout pass on this device. Escaping from
        // performTraversals leaves the main queue blocked (ANR), so stop it here, before it gets that far. Our ExpandedControl replaces it.
        try {
            Class<?> animator = plugin.loadClass("miui.systemui.controlcenter.panel.secondary.brightness.BrightnessPanelAnimator");
            out.line("PATCH brightness page guarded=" + hookAll(plugin, animator, "frameCallback", guard, out));
        } catch (Throwable t) { out.line("PATCH brightness page guard FAILED: " + Stage4.chain(t)); }
    }

    static int hookAll(ClassLoader cl, Class<?> c, String name, XC_MethodHook h, Contract.Sink out) {
        int n = 0;
        for (Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.isBridge() || Modifier.isAbstract(m.getModifiers())) continue;
            try {
                Class<?>[] p = m.getParameterTypes();
                Object[] a = new Object[p.length + 1];
                System.arraycopy(p, 0, a, 0, p.length);
                a[p.length] = h;
                XposedHelpers.findAndHookMethod(c.getName(), cl, name, a);
                n++;
            } catch (Throwable t) { out.line("PATCH hook failed " + c.getSimpleName() + "#" + name + ": " + t); }
        }
        return n;
    }

    /** Sets a Kotlin property: the plain backing field, or the value held by a "name$delegate" object. */
    static boolean setProp(Object o, String name, Object v, Contract.Sink log) {
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                f.set(o, v);
                return true;
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) { if (log != null) log.line("PATCH setProp " + name + " field failed: " + t); }
            try {
                Field f = k.getDeclaredField(name + "$delegate");
                f.setAccessible(true);
                Object d = f.get(o);
                if (d != null && setDelegateValue(d, v, log)) return true;
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) { if (log != null) log.line("PATCH setProp " + name + " delegate failed: " + t); }
        }
        return false;
    }

    private static boolean setDelegateValue(Object d, Object v, Contract.Sink log) throws Throwable {
        Field best = null;
        for (Class<?> k = d.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (f.getName().equals("value") || f.getName().equals("_value")) { best = f; break; }
                if (best == null && !f.getType().isPrimitive() && f.getType().isAssignableFrom(v == null ? Object.class : v.getClass())
                        && !f.getName().toLowerCase().contains("lock") && !f.getName().toLowerCase().contains("mutex")) best = f;
            }
            if (best != null) break;
        }
        if (best == null) return false;
        best.setAccessible(true);
        best.set(d, v);
        return true;
    }

    private static Object findFieldValue(Object o, Class<?> type) throws Throwable {
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass())
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !type.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                Object v = f.get(o);
                if (v != null) return v;
            }
        return null;
    }

    private static Object findFieldValueByTypeName(Object o, String typeName) throws Throwable {
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass())
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !f.getType().getName().equals(typeName)) continue;
                f.setAccessible(true);
                Object v = f.get(o);
                if (v != null) return v;
            }
        return null;
    }

    /** Compact member list (name:type) so the next report shows the exact shape of a class we need to patch. */
    static void dumpMembers(Class<?> c, Contract.Sink out, String tag) {
        try {
            StringBuilder f = new StringBuilder();
            for (Field x : c.getDeclaredFields()) f.append(' ').append(x.getName()).append(':').append(x.getType().getSimpleName());
            out.line(tag + " " + c.getName() + " fields:" + f);
            StringBuilder m = new StringBuilder();
            int n = 0;
            for (Method x : c.getDeclaredMethods()) {
                if (n++ >= 60) { m.append(" ..."); break; }
                m.append(' ').append(x.getName()).append('(');
                Class<?>[] p = x.getParameterTypes();
                for (int i = 0; i < p.length; i++) m.append(i > 0 ? "," : "").append(p[i].getSimpleName());
                m.append("):").append(x.getReturnType().getSimpleName());
            }
            out.line(tag + " " + c.getName() + " methods:" + m);
        } catch (Throwable t) { out.line(tag + " dump failed: " + t); }
    }

    /**
     * After a failure inside plugin code: dump the members of the first plugin class on the stack (and the class named in a
     * NoSuchMethodError), so the next patch can be written without another round trip.
     */
    static void diagFailure(Throwable t, ClassLoader plugin, Contract.Sink out) {
        try {
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();
            for (Throwable c = t; c != null && seen.size() < 3; c = c.getCause()) {
                if (c instanceof java.lang.reflect.InvocationTargetException) continue;
                for (StackTraceElement e : c.getStackTrace()) {
                    String n = e.getClassName();
                    if ((n.startsWith("com.android.systemui.") || n.startsWith("miui.systemui.")) && !n.contains("_Factory") && !n.contains("Dagger")) { seen.add(n); break; }
                }
            }
            for (String n : seen) {
                int d = n.indexOf('$'); if (d > 0) n = n.substring(0, d);
                try { dumpMembers(plugin.loadClass(n), out, "B diag class"); } catch (Throwable x) { out.line("B diag class " + n + " not loadable: " + x); }
            }
        } catch (Throwable x) { out.line("B diagFailure failed: " + x); }
    }
}
