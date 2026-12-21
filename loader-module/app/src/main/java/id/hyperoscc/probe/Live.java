package id.hyperoscc.probe;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * v0.39 "live" mode (marker file hypercc_live): the plugin content is NOT destroyed after the probe. It is added to a real window on demand:
 * - a swipe down on the right half of the status bar (a thin transparent trigger window) opens it,
 * - the file hypercc_open (touch it as root) opens it too, hypercc_hide closes it (safety hatch),
 * - back key, or the plugin reporting COLLAPSED, closes it.
 * Everything runs on the main thread, every call is wrapped so a failure is logged and never takes SystemUI down.
 */
final class Live {
    private final Context sysui;
    private final File filesDir;
    private final Contract.Sink out;
    private final Object content;
    private final View view;
    private final ClassLoader plugin;
    private final WindowManager wm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean shown;
    private boolean added;
    private View trigger;
    private int opens;
    private LiveRoot root;
    private int touchLogged;
    private boolean fallbackActive;
    private int fallbackSent;

    private Live(Context sysui, File filesDir, Contract.Sink out, Object content, View view, ClassLoader plugin) {
        this.sysui = sysui; this.filesDir = filesDir; this.out = out; this.content = content; this.view = view; this.plugin = plugin;
        this.wm = (WindowManager) sysui.getSystemService(Context.WINDOW_SERVICE);
    }

    /** Main thread only. Never throws. */
    static void start(Context sysui, File filesDir, Contract.Sink out, Object content, View view, ClassLoader plugin) {
        try {
            Live l = new Live(sysui, filesDir, out, content, view, plugin);
            l.init();
        } catch (Throwable t) { out.line("LIVE start FAILED: " + Stage4.chain(t)); }
    }

    private void init() {
        out.line("LIVE init: content=" + content.getClass().getName() + " view=" + view.getClass().getName());
        try { view.setBackgroundColor(0x66000000); } catch (Throwable ignored) { }
        view.setFocusableInTouchMode(true);
        view.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent e) {
                if (keyCode == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) { hide("back key"); return true; }
                return keyCode == KeyEvent.KEYCODE_BACK;
            }
        });
        listenCollapse();
        if (!new File(filesDir, "hypercc_notrigger").exists()) addTrigger();
        else out.line("LIVE trigger window disabled (hypercc_notrigger)");
        poll();
        // The process survived the first seconds: forget the crash-loop sentinel.
        h.postDelayed(new Runnable() {
            @Override public void run() { new File(filesDir, "hypercc_live_inflight").delete(); out.line("LIVE survived 20s, sentinel cleared"); }
        }, 20000);
        out.line("LIVE ready: swipe down on the right half of the status bar, or: su -c \"touch " + filesDir + "/hypercc_open\"");
    }

    // ------------------------------------------------------------------ open / close

    private void show(String why) {
        if (shown) return;
        if (keyguardBlocksOpen()) { out.line("LIVE open ignored (keyguard locked)"); return; }
        shown = true;
        opens++;
        out.line("LIVE show #" + opens + " (" + why + ")");
        try {
            if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
            if (root == null) root = new LiveRoot(sysui);
            root.removeAllViews();
            root.addView(view, new FrameLayout.LayoutParams(-1, -1));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, 2014 /* TYPE_STATUS_BAR_PANEL */,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT);
            lp.setTitle("HyperCCPanel");
            touchLogged = 0; fallbackActive = false; fallbackSent = 0;
            wm.addView(root, lp);
            added = true;
            try { view.requestFocus(); } catch (Throwable ignored) { }
        } catch (Throwable t) {
            out.line("LIVE addView FAILED: " + Stage4.chain(t));
            shown = false;
            return;
        }
        // The plugin hides its own root while attaching (v0.37 log: vis=8); show again and ask it to animate in.
        // Named inner class instead of anonymous Runnables: javac 17 (CI) crashes with an internal NPE (TransTypes.visitMethodDef) on the anonymous classes that used to be here.
        long[] delays = { 0, 60, 200, 500, 1200 };
        for (int i = 0; i < delays.length; i++) h.postDelayed(new Task(Task.FORCE_VISIBLE, opens), delays[i]);
        h.postDelayed(new Task(Task.SHOW_PANEL, opens), 80);
        for (int delay : new int[] { 150, 700, 1800 }) h.postDelayed(new Task(Task.ROUND, opens), delay);
        for (int delay : new int[] { 2000, 4000 }) h.postDelayed(new Task(Task.LISTS, opens), delay);
        long[] st = { 300, 900, 1800, 2800, 5000 };
        for (int i = 0; i < st.length; i++) h.postDelayed(new Task(Task.STATE, opens), st[i]);
        h.postDelayed(new Task(Task.FORCE_EXPAND, opens), 1600);
        h.postDelayed(new Task(Task.DUMP, opens), 3500);
        h.postDelayed(new Task(Task.REPORT, opens), 3000);
        h.postDelayed(new Task(Task.SYNC, opens), 1700);
    }

    /** Delayed work scheduled by show(); each task is ignored when the panel was closed or reopened in the meantime. */
    private final class Task implements Runnable {
        static final int FORCE_VISIBLE = 0, SHOW_PANEL = 1, REPORT = 2, STATE = 3, FORCE_EXPAND = 4, DUMP = 5, ROUND = 6, LISTS = 7, SYNC = 8;
        private final int what;
        private final int openNo;
        Task(int what, int openNo) { this.what = what; this.openNo = openNo; }
        @Override public void run() {
            if (!shown) return;
            if (what == FORCE_VISIBLE) {
                try { view.setVisibility(View.VISIBLE); view.setAlpha(1f); } catch (Throwable ignored) { }
            } else if (what == SHOW_PANEL) {
                call("showPanel", !new File(filesDir, "hypercc_noanim").exists(), true);
            } else if (openNo != opens) {
                return;
            } else if (what == LISTS) {
                try { logLists(view); } catch (Throwable t) { out.line("LIVE list FAILED: " + t); }
            } else if (what == ROUND) {
                try { out.line("LIVE round sliders: " + roundSliders(view)); }
                catch (Throwable t) { out.line("LIVE round sliders FAILED: " + t); }
            } else if (what == SYNC) {
                // v0.39.12: wire the two sliders once, then keep them in step with the system every second while the panel is open.
                try { if (!slidersWired) wireSliders(); else syncSliders(); }
                catch (Throwable t) { out.line("SLIDERS sync FAILED: " + Stage4.chain(t)); }
                h.postDelayed(new Task(SYNC, openNo), 1000);
            } else if (what == STATE) {
                logState("t+");
            } else if (what == FORCE_EXPAND) {
                // v0.39.5: the plugin stays in EXPANDING and ignores touches; ask once more without animation.
                String st = state();
                if ("EXPANDING".equals(st) && !new File(filesDir, "hypercc_noforce").exists()) {
                    out.line("LIVE state still EXPANDING -> showPanel(false,true)");
                    call("showPanel", false, true);
                }
            } else if (what == DUMP) {
                dumpWhy();
            } else {
                report();
            }
        }
    }

    /**
     * True while the keyguard is locked, unless the hypercc_open marker forces it.
     * Reflection on purpose: host-shims defines a top-level android.app.KeyguardManager$KeyguardLockedStateListener, and merely naming the
     * type KeyguardManager in source made javac 17 (CI) crash with an internal NPE in TransTypes (v0.39 build failure). Do not name it here.
     */
    private boolean keyguardBlocksOpen() {
        boolean locked = false;
        try {
            Object km = sysui.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null) locked = Boolean.TRUE.equals(km.getClass().getMethod("isKeyguardLocked").invoke(km));
        } catch (Throwable ignored) { }
        return locked && !new File(filesDir, "hypercc_open").exists();
    }

    private void hide(String why) {
        if (!shown) return;
        out.line("LIVE hide (" + why + ")");
        shown = false;
        call("hidePanel", true, true);
        h.postDelayed(new Runnable() { @Override public void run() { if (!shown) removeNow(); } }, 450);
    }

    private void removeNow() {
        if (!added) return;
        try { wm.removeViewImmediate(root != null ? root : view); } catch (Throwable t) { out.line("LIVE remove FAILED: " + Stage4.chain(t)); }
        added = false;
    }

    private void call(String name, boolean a, boolean b) {
        try { content.getClass().getMethod(name, boolean.class, boolean.class).invoke(content, a, b); }
        catch (Throwable t) { out.line("LIVE " + name + " FAILED: " + Stage4.chain(t)); }
    }

    // ------------------------------------------------------------------ plugin -> us: collapsed

    private void listenCollapse() {
        try {
            final Class<?> li = plugin.loadClass("com.android.systemui.plugins.miui.controlcenter.ControlCenterContent$OnExpandChangedListener");
            Object proxy = Proxy.newProxyInstance(li.getClassLoader(), new Class<?>[] { li }, new InvocationHandler() {
                @Override public Object invoke(Object self, Method m, Object[] args) {
                    if (m.getDeclaringClass() == Object.class) {
                        String n = m.getName();
                        if (n.equals("hashCode")) return System.identityHashCode(self);
                        if (n.equals("equals")) return self == args[0];
                        return "LiveExpandListener";
                    }
                    try {
                        if (m.getName().equals("onExpandStateChanged") && args != null && args.length == 1 && String.valueOf(args[0]).equals("COLLAPSED") && shown) {
                            h.post(new Runnable() { @Override public void run() { if (shown) { shown = false; removeNow(); out.line("LIVE closed by plugin (COLLAPSED)"); } } });
                        }
                    } catch (Throwable ignored) { }
                    return null;
                }
            });
            content.getClass().getMethod("addOnExpandStateChangedListener", li).invoke(content, proxy);
            out.line("LIVE expand listener registered");
        } catch (Throwable t) { out.line("LIVE expand listener not registered: " + Stage4.chain(t)); }
    }

    // ------------------------------------------------------------------ trigger window

    private void addTrigger() {
        try {
            int sbh = 0;
            try {
                int id = sysui.getResources().getIdentifier("status_bar_height", "dimen", "android");
                if (id > 0) sbh = sysui.getResources().getDimensionPixelSize(id);
            } catch (Throwable ignored) { }
            if (sbh <= 0) sbh = (int) (24 * sysui.getResources().getDisplayMetrics().density);
            int sw = sysui.getResources().getDisplayMetrics().widthPixels;
            final int slop = ViewConfiguration.get(sysui).getScaledTouchSlop();
            trigger = new View(sysui);
            trigger.setOnTouchListener(new View.OnTouchListener() {
                float downX, downY; boolean fired;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    try {
                        switch (e.getActionMasked()) {
                            case MotionEvent.ACTION_DOWN: downX = e.getRawX(); downY = e.getRawY(); fired = false; return true;
                            case MotionEvent.ACTION_MOVE:
                                if (!fired) {
                                    float dy = e.getRawY() - downY, dx = Math.abs(e.getRawX() - downX);
                                    if (dy > slop * 2 && dy > dx) { fired = true; show("swipe"); }
                                }
                                return true;
                            default: return true;
                        }
                    } catch (Throwable t) { out.line("LIVE trigger touch FAILED: " + Stage4.chain(t)); return false; }
                }
            });
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(sw / 2, sbh, 2014 /* TYPE_STATUS_BAR_PANEL */,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSPARENT);
            lp.gravity = Gravity.TOP | Gravity.RIGHT;
            lp.setTitle("HyperCCTrigger");
            wm.addView(trigger, lp);
            out.line("LIVE trigger window added: " + (sw / 2) + "x" + sbh + " top-right");
        } catch (Throwable t) { out.line("LIVE trigger FAILED: " + Stage4.chain(t)); }
    }

    // ------------------------------------------------------------------ marker-file control

    private void poll() {
        h.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    File hide = new File(filesDir, "hypercc_hide"), open = new File(filesDir, "hypercc_open");
                    if (hide.exists()) { hide.delete(); open.delete(); if (shown) hide("hypercc_hide file"); else removeNow(); }
                    else if (open.exists()) { if (!shown) show("hypercc_open file"); open.delete(); }
                } catch (Throwable ignored) { }
                poll();
            }
        }, 1500);
    }


    // ------------------------------------------------------------------ v0.39.5: why is the panel not touchable?

    private String state() {
        try { Object st = content.getClass().getMethod("getExpandState").invoke(content); return String.valueOf(st); }
        catch (Throwable t) { return "ERR " + t; }
    }

    private void logState(String tag) {
        StringBuilder b = new StringBuilder("LIVE state ").append(tag).append(": ").append(state());
        try {
            Object ec = content.getClass().getMethod("getExpandController").invoke(content);
            if (ec != null) {
                b.append(" ctl=").append(ec.getClass().getSimpleName());
                String[] ms = { "getExpandHeight", "getExpandThresh", "getVisible", "getAppearance", "getBlurRatio" };
                for (int i = 0; i < ms.length; i++) {
                    try { b.append(' ').append(ms[i].substring(3)).append('=').append(ec.getClass().getMethod(ms[i]).invoke(ec)); } catch (Throwable ignored) { }
                }
            }
        } catch (Throwable ignored) { }
        b.append(" touches=").append(touchLogged).append(" fallbackSent=").append(fallbackSent);
        out.line(b.toString());
    }

    private void dumpWhy() {
        try {
            logState("dump");
            dumpObject("content", content);
            try {
                Object ec = content.getClass().getMethod("getExpandController").invoke(content);
                dumpObject("expandController", ec);
                if (ec != null) {
                    java.util.TreeSet<String> ms = new java.util.TreeSet<String>();
                    for (java.lang.reflect.Method m : ec.getClass().getDeclaredMethods()) ms.add(m.getName() + m.getParameterTypes().length);
                    out.line("LIVE methods expandController: " + ms);
                    for (Class<?> k = ec.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                        try { java.lang.reflect.Field f = k.getDeclaredField("expansionAnimator"); f.setAccessible(true); dumpObject("expansionAnimator", f.get(ec)); break; }
                        catch (NoSuchFieldException ignored) { }
                    }
                }
            } catch (Throwable ignored) { }
            dumpTree(view, 0, new int[] { 40 });
        } catch (Throwable t) { out.line("LIVE dump FAILED: " + Stage4.chain(t)); }
    }

    private void dumpObject(String tag, Object o) {
        if (o == null) { out.line("LIVE obj " + tag + " = null"); return; }
        StringBuilder b = new StringBuilder("LIVE obj ").append(tag).append(' ').append(o.getClass().getName()).append(':');
        int n = 0;
        for (Class<?> c = o.getClass(); c != null && c != Object.class && n < 60; c = c.getSuperclass()) {
            java.lang.reflect.Field[] fs = c.getDeclaredFields();
            for (int i = 0; i < fs.length && n < 60; i++) {
                java.lang.reflect.Field f = fs[i];
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    String sv = String.valueOf(v);
                    if (sv.length() > 48) sv = sv.substring(0, 48);
                    b.append(' ').append(f.getName()).append('=').append(sv.replace('\n', ' '));
                } catch (Throwable ignored) { }
                n++;
            }
        }
        out.line(b.toString());
    }

    private void dumpTree(View v, int depth, int[] budget) {
        if (budget[0] <= 0 || depth > 3) return;
        budget[0]--;
        StringBuilder ind = new StringBuilder();
        for (int i = 0; i < depth; i++) ind.append("  ");
        out.line("LIVE tree " + ind + v.getClass().getSimpleName() + " " + v.getWidth() + "x" + v.getHeight() + " vis=" + v.getVisibility()
            + " a=" + v.getAlpha() + " en=" + v.isEnabled() + " clk=" + v.isClickable() + " tY=" + v.getTranslationY());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount() && i < 8; i++) dumpTree(g.getChildAt(i), depth + 1, budget);
        }
    }

    /** Window root: logs how the plugin view reacts to touches and, if it ignores them, hands them to handleExternalTouchEvent. */
    private final class LiveRoot extends FrameLayout {
        LiveRoot(Context c) { super(c); }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            boolean r = false;
            int act = e.getActionMasked();
            try { r = super.dispatchTouchEvent(e); } catch (Throwable t) { out.line("LIVE touch dispatch FAILED: " + Stage4.chain(t)); }
            try {
                if (act == MotionEvent.ACTION_DOWN) fallbackActive = false;
                if (touchLogged < 14) {
                    touchLogged++;
                    out.line("LIVE touch act=" + act + " x=" + (int) e.getRawX() + " y=" + (int) e.getRawY() + " handled=" + r + " state=" + state());
                }
                if (!r && !new File(filesDir, "hypercc_nofallback").exists()) {
                    if (act == MotionEvent.ACTION_DOWN) fallbackActive = true;
                    if (fallbackActive) {
                        boolean fr = Boolean.TRUE.equals(content.getClass().getMethod("handleExternalTouchEvent", MotionEvent.class).invoke(content, e));
                        fallbackSent++;
                        if (fallbackSent <= 6) out.line("LIVE touch fallback handleExternalTouchEvent act=" + act + " -> " + fr);
                        if (fr) r = true;
                    }
                }
            } catch (Throwable t) { out.line("LIVE touch fallback FAILED: " + Stage4.chain(t)); }
            return r;
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) hide("back key");
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
    }

    // ------------------------------------------------------------------ diagnostics for the next iteration

    private void report() {
        try {
            out.line("LIVE report: view " + view.getWidth() + "x" + view.getHeight() + " vis=" + view.getVisibility() + " attached=" + view.isAttachedToWindow() + " shown=" + view.isShown());
            reportSeekBars(view, 0, new int[] { 6 });
            try { out.line("LIVE report: getExpandState=" + content.getClass().getMethod("getExpandState").invoke(content)); } catch (Throwable ignored) { }
            String d = (String) plugin.loadClass("com.android.systemui.plugins.PluginDependency").getMethod("dumpLog").invoke(null);
            if (d != null) for (String l : d.split("\n")) if (l.length() > 0) out.line("LIVE deps: " + l);
        } catch (Throwable t) { out.line("LIVE report FAILED: " + Stage4.chain(t)); }
    }

    private void reportSeekBars(View v, int depth, int[] budget) {
        if (budget[0] <= 0 || depth > 12) return;
        try {
            if (v instanceof android.widget.ProgressBar) {
                android.widget.ProgressBar pb = (android.widget.ProgressBar) v;
                out.line("LIVE slider " + v.getClass().getSimpleName() + " progress=" + pb.getProgress() + "/" + pb.getMax() + " " + v.getWidth() + "x" + v.getHeight() + " vis=" + v.getVisibility());
                budget[0]--;
            }
        } catch (Throwable ignored) { }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) reportSeekBars(g.getChildAt(i), depth + 1, budget);
        }
    }

    /** v0.39.10: items stayed 0x0 with real tiles; log each RecyclerView's layout state, then ask for a new layout pass. */
    private void logLists(View v) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        if (v.getClass().getSimpleName().contains("RecyclerView") && v.getWidth() > 0) {
            String items = "?";
            try {
                Object a = v.getClass().getMethod("getAdapter").invoke(v);
                if (a != null) items = String.valueOf(a.getClass().getMethod("getItemCount").invoke(a));
            } catch (Throwable t) { items = t.toString(); }
            out.line("LIVE list " + v.getClass().getSimpleName() + " items=" + items + " children=" + g.getChildCount()
                + " layoutRequested=" + v.isLayoutRequested() + " inLayout=" + v.isInLayout());
            v.requestLayout();
        }
        for (int i = 0; i < g.getChildCount(); i++) logLists(g.getChildAt(i));
    }

    // ------------------------------------------------------------------ v0.39.12: brightness and volume sliders

    private final java.util.ArrayList<android.widget.ProgressBar> sliderBars = new java.util.ArrayList<android.widget.ProgressBar>();
    private boolean slidersWired;
    private int wireTries;
    private int applyLogged;
    private volatile boolean dragging;

    private static android.widget.ProgressBar findBar(View v) {
        if (v instanceof android.widget.ProgressBar) return (android.widget.ProgressBar) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.widget.ProgressBar r = findBar(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void collectSliders(View v, java.util.List<android.widget.ProgressBar> into) {
        if (v.getClass().getSimpleName().equals("ToggleSliderView")) {
            android.widget.ProgressBar pb = findBar(v);
            if (pb != null) into.add(pb);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectSliders(g.getChildAt(i), into);
        }
    }

    /** Order in the tree is brightness first, volume second (v0.39.11 log: progress=0/100 then 1000/15000; sun icon left, speaker right). */
    private void wireSliders() {
        wireTries++;
        java.util.ArrayList<android.widget.ProgressBar> bars = new java.util.ArrayList<android.widget.ProgressBar>();
        collectSliders(view, bars);
        if (bars.size() < 2) {
            if (wireTries <= 3) out.line("SLIDERS found " + bars.size() + " (try " + wireTries + ")");
            return;
        }
        sliderBars.clear();
        sliderBars.add(bars.get(0));
        sliderBars.add(bars.get(1));
        for (int i = 0; i < 2; i++) {
            android.widget.ProgressBar pb = sliderBars.get(i);
            out.line("SLIDERS bar " + i + " " + pb.getClass().getName() + " progress=" + pb.getProgress() + "/" + pb.getMax());
            if (!(pb instanceof android.widget.SeekBar)) { out.line("SLIDERS bar " + i + " is not a SeekBar, only synced"); continue; }
            android.widget.SeekBar sb = (android.widget.SeekBar) pb;
            android.widget.SeekBar.OnSeekBarChangeListener orig = null;
            try {
                java.lang.reflect.Field f = android.widget.SeekBar.class.getDeclaredField("mOnSeekBarChangeListener");
                f.setAccessible(true);
                orig = (android.widget.SeekBar.OnSeekBarChangeListener) f.get(sb);
            } catch (Throwable t) { out.line("SLIDERS bar " + i + " original listener not readable: " + t); }
            out.line("SLIDERS bar " + i + " original listener=" + (orig == null ? "none" : orig.getClass().getName()));
            sb.setOnSeekBarChangeListener(new BarListener(i, orig));
        }
        slidersWired = true;
        syncSliders();
    }

    /** Calls the plugin's own listener first (it animates and notifies its controller), then pushes the value to the system. */
    private final class BarListener implements android.widget.SeekBar.OnSeekBarChangeListener {
        private final int kind;
        private final android.widget.SeekBar.OnSeekBarChangeListener orig;
        BarListener(int kind, android.widget.SeekBar.OnSeekBarChangeListener orig) { this.kind = kind; this.orig = orig; }
        @Override public void onProgressChanged(android.widget.SeekBar s, int p, boolean fromUser) {
            if (orig != null) { try { orig.onProgressChanged(s, p, fromUser); } catch (Throwable t) { out.line("SLIDERS plugin listener FAILED: " + t); } }
            if (fromUser) applySlider(kind, p, s.getMax());
        }
        @Override public void onStartTrackingTouch(android.widget.SeekBar s) {
            dragging = true;
            if (orig != null) { try { orig.onStartTrackingTouch(s); } catch (Throwable ignored) { } }
        }
        @Override public void onStopTrackingTouch(android.widget.SeekBar s) {
            dragging = false;
            if (orig != null) { try { orig.onStopTrackingTouch(s); } catch (Throwable ignored) { } }
        }
    }

    private void applySlider(int kind, int p, int max) {
        if (max <= 0) return;
        try {
            if (kind == 0) {
                int v = Math.max(1, Math.min(255, Math.round(p * 255f / max)));
                android.provider.Settings.System.putInt(sysui.getContentResolver(), android.provider.Settings.System.SCREEN_BRIGHTNESS, v);
                if (applyLogged++ < 6) out.line("SLIDERS brightness -> " + v + "/255");
            } else {
                android.media.AudioManager am = (android.media.AudioManager) sysui.getSystemService(Context.AUDIO_SERVICE);
                int sm = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                int v = Math.max(0, Math.min(sm, Math.round(p * (float) sm / max)));
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0);
                if (applyLogged++ < 6) out.line("SLIDERS media volume -> " + v + "/" + sm);
            }
        } catch (Throwable t) { if (applyLogged++ < 6) out.line("SLIDERS apply FAILED kind=" + kind + ": " + Stage4.chain(t)); }
    }

    private void syncSliders() {
        if (sliderBars.size() < 2 || dragging) return;
        try {
            android.widget.ProgressBar b = sliderBars.get(0);
            int cur = android.provider.Settings.System.getInt(sysui.getContentResolver(), android.provider.Settings.System.SCREEN_BRIGHTNESS, 128);
            int p = Math.round(cur * (float) b.getMax() / 255f);
            if (!b.isPressed() && b.getProgress() != p) b.setProgress(p);
            android.widget.ProgressBar vb = sliderBars.get(1);
            android.media.AudioManager am = (android.media.AudioManager) sysui.getSystemService(Context.AUDIO_SERVICE);
            int sm = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            if (sm > 0) {
                int vp = Math.round(am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * (float) vb.getMax() / sm);
                if (!vb.isPressed() && vb.getProgress() != vp) vb.setProgress(vp);
            }
        } catch (Throwable t) { if (applyLogged++ < 6) out.line("SLIDERS sync FAILED: " + Stage4.chain(t)); }
    }

    private static final class RoundOutline extends android.view.ViewOutlineProvider {
        private final float radius;
        RoundOutline(float radius) { this.radius = radius; }
        @Override public void getOutline(View x, android.graphics.Outline o) {
            o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), radius);
        }
    }

    /** v0.39.7: the slider backgrounds draw square corners on Android 10; clip them like the media card. */
    private static int roundSliders(View v) {
        if (v.getClass().getSimpleName().equals("ToggleSliderView")) {
            final float radius = 20f * v.getResources().getDisplayMetrics().density;
            v.setOutlineProvider(new RoundOutline(radius));
            v.setClipToOutline(true);
            v.invalidateOutline();
            return 1;
        }
        int n = 0;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) n += roundSliders(g.getChildAt(i));
        }
        return n;
    }
}
