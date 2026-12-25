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
import android.widget.LinearLayout;
import android.widget.TextView;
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
    boolean panelShown() { return shown; }
    boolean editingNow() { return shown && editingThisFrame(); }

    private long editingAt = -1;
    private boolean editingCached;

    /** v0.59.12: the edit check walks the whole view tree; once per frame is enough for drawing. */
    private boolean editingThisFrame() {
        long frame = android.view.animation.AnimationUtils.currentAnimationTimeMillis();
        if (frame != editingAt) { editingAt = frame; editingCached = editing(); }
        return editingCached;
    }

    /** True while the open or close animation is running; background rescans wait for it. */
    /** v0.59.20: the media popup hides the panel; overlays must stay on their tiles meanwhile. */
    boolean covered() { return root != null && root.expanded != null; }

    boolean moving() { return cascade && (shownP != progress || shownV != 0f) || closeAnimating; }

    /** v0.59.2: no clock header in landscape, the screen is only about 1080 px tall and the grid was cut off. */
    private boolean headerOn() {
        return flag("header") && sysui.getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    /** The plugin keeps its view between openings, so hand it the header height for the current orientation each time. */
    private void headerHeight() {
        try {
            plugin.loadClass("com.android.systemui.plugins.PluginDependency").getMethod("applyHeader", int.class).invoke(null, 150);
        } catch (Throwable t) { out.line("HEADER height FAILED: " + Stage4.chain(t)); }
    }
    View editList() { return firstByName(view, "MainPanelRecyclerView"); }
    android.content.Context context() { return sysui; }
    void closeForPill() { hide("pill settings"); }
    private boolean added;
    private View trigger;
    // v0.59.22: the launcher's pull down on the home screen feeds the same listener as the trigger window
    View.OnTouchListener pull;
    // v0.59.23: sideways swipe between the shade and the panel
    private PageSwipe page;
    private boolean sideOpen;
    private float pageT = 1f;
    // v0.59.34: opening from the shade, the panel needs a moment to appear while the finger is already well on its way
    private boolean pageRamp;
    private long pageSince;

    boolean pageOpen() {
        sideOpen = true;
        try { show("sideways swipe"); } finally { sideOpen = false; }
        if (shown) { pageHold(); pageRamp = true; pageSince = 0; }
        return shown;
    }

    boolean pageCanLeave() {
        return shown && progress >= 0.99f && !closeAnimating && !closeDragging && !openDragging
            && root != null && root.connect == null && root.expanded == null && !editing();
    }

    void pageHold() { fingerDown = true; }

    /** t = how much of the panel is showing. The backdrop stays put; only the contents slide and fade (HyperOS). */
    void pageFrame(float t) {
        pageT = t;
        pageLook();
    }

    /** pageT, eased in over the first moments after the panel's first frame. */
    private float pageShown() {
        if (!pageRamp) return pageT;
        if (pageSince == 0) return 0f;
        float k = (android.os.SystemClock.uptimeMillis() - pageSince) / 180f;
        if (k >= 1f) { pageRamp = false; return pageT; }
        return pageT * Math.max(0f, k);
    }

    private void pageLook() {
        if (root == null) return;
        float v = pageShown();
        view.setTransitionAlpha(PageSwipe.fade(v));
        android.graphics.drawable.Drawable dim = view.getBackground();
        if (dim != null) dim.setAlpha(v >= 1f ? 255 : 0); // below 1, dispatchDraw draws it
        android.graphics.drawable.Drawable bg = root.getBackground();
        // v0.59.36: the blur stays strong through the middle of the swipe instead of thinning out evenly
        if (bg != null) bg.setAlpha(Math.round(2.55f * Gallery.blur() * (1f - (1f - v) * (1f - v))));
        // these two sit beside the plugin view, so fade them with it
        if (root.rail != null) root.rail.setTransitionAlpha(PageSwipe.fade(v));
        if (statusView != null) statusView.setTransitionAlpha(PageSwipe.fade(v));
        root.pageV = v;
        root.pageX = (1f - pageT) * sysui.getResources().getDisplayMetrics().widthPixels * PageSwipe.TRAVEL;
        root.shade(v);
        root.invalidate();
    }

    /** The panel stayed: back to the normal open and close style. */
    void pageStay() {
        pageRamp = false;
        pageFrame(1f);
        fingerDown = false;
        openStyle = Gallery.openStyle();
        cascade = !flag("noanimopen");
        shownP = 1f; shownV = 0f;
    }

    /** The shade is back: our window goes away at once, it is already off screen. */
    void pageClose() {
        fingerDown = false;
        if (!shown) return;
        shown = false;
        call("hidePanel", false, true);
        removeNow();
    }

    boolean homeDrag;
    private int opens;
    private LiveRoot root;
    private int touchLogged;
    private boolean fallbackActive;
    private int fallbackSent;

    private Live(Context sysui, File filesDir, Contract.Sink out, Object content, View view, ClassLoader plugin) {
        Island.panel = this; this.sysui = sysui; this.filesDir = filesDir; this.out = out; this.content = content; this.view = view; this.plugin = plugin;
        this.wm = (WindowManager) sysui.getSystemService(Context.WINDOW_SERVICE);
    }

    /** True when the marker file files/hypercc_<name> exists (see README, "Penanda"). */
    private boolean flag(String name) {
        // v0.59.12: asked several times per frame; look at the file system at most once a second per marker
        long now = android.os.SystemClock.uptimeMillis();
        long[] c = flags.get(name);
        if (c == null) flags.put(name, c = new long[] { -1000, 0 });
        if (now - c[0] >= 1000) { c[0] = now; c[1] = new File(filesDir, "hypercc_" + name).exists() ? 1 : 0; }
        return c[1] == 1;
    }

    private final java.util.HashMap<String, long[]> flags = new java.util.HashMap<String, long[]>();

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
                if (keyCode == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) { if (root != null && root.connect != null) root.closeConnect(); else hide("back key"); return true; }
                return keyCode == KeyEvent.KEYCODE_BACK;
            }
        });
        listenCollapse();
        listenScreenOff();
        try { Thread mw = new Thread(new MainWatch(), "hypercc-mainwatch"); mw.setDaemon(true); mw.start(); } catch (Throwable t) { out.line("LIVE mainwatch not started: " + t); }
        if (!flag("notrigger")) addTrigger();
        else out.line("LIVE trigger window disabled (hypercc_notrigger)");
        poll();
        // The process survived the first seconds: forget the crash-loop sentinel.
        h.postDelayed(new Runnable() {
            @Override public void run() { new File(filesDir, "hypercc_live_inflight").delete(); out.line("LIVE survived 20s, sentinel cleared"); }
        }, 20000);
        out.line("LIVE ready: swipe down on the right half of the status bar, or: su -c \"touch " + filesDir + "/hypercc_open\"");
    }

    // ------------------------------------------------------------------ open / close

    /** v0.59.22: one event of a pull that started on the home screen; main thread. */
    void homePull(MotionEvent e) {
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) homeDrag = true;
        if (pull != null) pull.onTouch(trigger, e);
        if (act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL) return;
        homeDrag = false;
        if (root == null || !(root.getLayoutParams() instanceof WindowManager.LayoutParams)) return;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) root.getLayoutParams();
        lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { wm.updateViewLayout(root, lp); } catch (Throwable ignored) { }
    }

    private void show(String why) { show(why, false); }

    /** drag = the panel follows the finger of the trigger swipe (v0.39.31): no plugin animation, our window root fades and slides instead. */
    private void show(String why, boolean drag) {
        Credit.install(this, view);
        if (shown) return;
        removeNow(); // the previous close may still be waiting to remove the window
        if (keyguardBlocksOpen()) { out.line("LIVE open ignored (keyguard locked)"); return; }
        shown = true;
        opens++;
        out.line("LIVE show #" + opens + " (" + why + ")");
        try {
            if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
            if (root == null) root = new LiveRoot(sysui);
            root.dropExpanded();
            root.removeAllViews();
            cancelProgressAnim();
            dragOpen = drag;
            pdActive = false;
            openPdTried = false; openWait = null;
            closeMode = false;
            closeAnimating = false;
            cancelProgressAnim();
            cascade = !sideOpen && !flag("noanimopen");
            openStyle = sideOpen ? OpenAnim.NONE : Gallery.openStyle();
            out.line("OPEN animation " + OpenAnim.NAMES[openStyle]);
            clearMoved();
            shownP = 0f; shownV = 0f;
            root.setAlpha(1f); root.setTranslationY(0f); root.setLayerType(View.LAYER_TYPE_NONE, null);
            if (!cascade) view.setTransitionAlpha(1f);
            else view.setTransitionAlpha(0f);
            setProgress(drag ? 0f : 1f);
            root.addView(view, new FrameLayout.LayoutParams(-1, -1));
            root.addRail();
            PhotoStyle.start(Live.this, root, view, out);
            statusView = Gallery.topMode() == 0 && headerOn() ? Header.statusRow(sysui) : null;
            headerHeight();
            if (statusView != null) root.addView(statusView, statusParams());
            Fonts.apply(root);
            applyBackdrop(); // before addView, so the panel is not in the picture
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, 2014 /* TYPE_STATUS_BAR_PANEL */,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT);
            lp.setTitle("HyperCCPanel");
            FullScreen.apply(sysui, wm, lp); // v0.59.21
            if (homeDrag) lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            // v0.56.0: let the backdrop reach behind the status bar on notched screens; the padding keeps the contents where they were.
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            android.view.DisplayCutout cutout = wm.getDefaultDisplay().getCutout();
            root.setPadding(0, cutout == null ? 0 : cutout.getSafeInsetTop(), 0, 0);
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
        // v0.59.13: these dumps run on the main thread and their times match slow frames in gfxinfo; only with files/hypercc_diag
        boolean diag = flag("diag");
        if (diag && opens <= 2) h.postDelayed(new TreeDump(opens), 1500);
        long[] delays = { 0, 60, 200, 500, 1200 };
        for (int i = 0; i < delays.length; i++) h.postDelayed(new Task(Task.FORCE_VISIBLE, opens), delays[i]);
        h.postDelayed(new Task(Task.SHOW_PANEL, opens), drag ? 0 : 80);
        h.post(new BlurSync(opens));
        for (int delay : new int[] { 150, 700, 1800 }) h.postDelayed(new Task(Task.ROUND, opens), delay);
        if (opens <= 2) for (int delay : new int[] { 2000, 4000 }) h.postDelayed(new Task(Task.LISTS, opens), delay);
        long[] st = { 300, 900, 1800, 2800, 5000 };
        if (diag) for (int i = 0; i < st.length; i++) h.postDelayed(new Task(Task.STATE, opens), st[i]);
        if (openStyle != OpenAnim.PLUGIN) h.postDelayed(new Task(Task.FORCE_EXPAND, opens), 150); // without its animation the plugin must be EXPANDED early
        h.postDelayed(new Task(Task.FORCE_EXPAND, opens), 1600);
        if (diag && opens <= 2) h.postDelayed(new Task(Task.DUMP, opens), 3500);
        if (diag) h.postDelayed(new Task(Task.REPORT, opens), 3000);
        h.postDelayed(new Task(Task.SYNC, opens), 250);
        fingerDown = drag; // the finger is still on the trigger window: the watchdog must not close the panel
        userTouched = false;
        h.postDelayed(new Watch(opens), 500);
        Header.restart();
        h.postDelayed(new FixHeader(opens), 80);
        if (!cardsDone) h.postDelayed(new FixCards(), 600);
        if (!mediaDone) h.postDelayed(new FixMedia(), 1200);
    }

    // v0.39.27: media card follows the active media session. Disable with files/hypercc_nomedia.
    private boolean mediaDone;
    private int mediaTries;
    private Media media;

    private final class FixMedia implements Runnable {
        @Override public void run() {
            if (mediaDone || !shown || flag("nomedia")) return;
            try {
                if (media == null) media = new Media(sysui, out, plugin, content, view, new Runnable() { @Override public void run() { if (root != null) root.closeForActivity("media card opened an app"); else hide("media card opened an app"); } });
                mediaDone = media.attach();
            } catch (Throwable t) { out.line("MEDIA FAILED: " + Stage4.chain(t)); }
            if (!mediaDone && ++mediaTries < 4) h.postDelayed(new FixMedia(), 1500);
        }
    }

    // v0.39.22: WiFi / mobile data / Bluetooth cards. Disable with files/hypercc_nocards.
    private boolean cardsDone;
    private int cardTries;

    private final class FixCards implements Runnable {
        @Override public void run() {
            if (cardsDone || !shown || flag("nocards")) return;
            cardsDone = new Cards(sysui, out, plugin).fix(content, view) || ++cardTries >= 3;
        }
    }

    // v0.39.20: the panel sometimes stays on screen after closing and ignores touches. Only the plugin's COLLAPSED callback removed our
    // window. Now also check the state every 500 ms: if it is not EXPANDED for 2 s with no finger on the screen, remove the window.
    // v0.39.21 (v0.39.20 log): closing during the opening animation left the state EXPANDING, FORCE_EXPAND reopened it, and the panel ended
    // up EXPANDED with ExpandHeight 0. So no forced reopen after a touch, and height 0 also counts as stuck.
    private boolean fingerDown, userTouched;

    private float expandHeight() {
        try {
            Object ec = content.getClass().getMethod("getExpandController").invoke(content);
            return ((Number) ec.getClass().getMethod("getExpandHeight").invoke(ec)).floatValue();
        } catch (Throwable t) { return -1f; } // unknown: do not treat as collapsed
    }

    private final class Watch implements Runnable {
        private final int openNo;
        private String last = "";
        private int bad, flat, changes;
        Watch(int openNo) { this.openNo = openNo; }
        @Override public void run() {
            if (!shown || openNo != opens) return;
            String st = state();
            if (!st.equals(last)) {
                last = st;
                if (changes++ < 12) logState("watch");
            }
            bad = "EXPANDED".equals(st) || fingerDown ? 0 : bad + 1;
            flat = expandHeight() != 0f || fingerDown ? 0 : flat + 1;
            if (bad >= 10 || flat >= 3) { // 2.5 s not expanded (opening takes about 1.5 s), or 0.75 s at height 0
                logState("watch stuck");
                hide("watchdog, state " + st);
                return;
            }
            h.postDelayed(this, 250);
        }
    }

    /** Delayed work scheduled by show(); each task is ignored when the panel was closed or reopened in the meantime. */
    /** v0.39.68: log what is on screen 1.5 s after opening, to explain a blank panel. */
    private final class TreeDump implements Runnable {
        private final int openNo;
        TreeDump(int openNo) { this.openNo = openNo; }
        @Override public void run() {
            if (!shown || openNo != opens) return;
            try { dumpShown(view, 0, new int[] { 60 }); } catch (Throwable t) { out.line("TREE FAILED: " + t); }
        }
    }

    private void dumpShown(View v, int depth, int[] left) {
        if (left[0]-- <= 0) return;
        out.line("TREE " + depth + " " + v.getClass().getSimpleName() + " vis=" + v.getVisibility() + " a=" + v.getAlpha()
                + " ta=" + v.getTransitionAlpha() + " " + v.getWidth() + "x" + v.getHeight() + " y=" + v.getTranslationY());
        if (depth < 4 && v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dumpShown(g.getChildAt(i), depth + 1, left);
        }
    }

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
                // v0.39.47: a finger-driven open needs the panel EXPANDED at once, then the drag lowers it through the plugin
                // v0.59.7: never let the plugin animate. Its own spread (about 1 s) covered every style in "Animasi buka", so they all looked alike.
                long t0 = android.os.SystemClock.uptimeMillis();
                call("showPanel", openStyle == OpenAnim.PLUGIN || flag("pluginanim"), true); // only "Bawaan" lets the plugin animate
                slow("showPanel", t0);
            } else if (openNo != opens) {
                return;
            } else if (what == LISTS) {
                try { logLists(view); } catch (Throwable t) { out.line("LIVE list FAILED: " + t); }
            } else if (what == ROUND) {
                try { out.line("LIVE round sliders: " + roundSliders(view)); }
                catch (Throwable t) { out.line("LIVE round sliders FAILED: " + t); }
            } else if (what == SYNC) {
                // v0.39.14: every 100 ms look for user changes of the two bars; every 10th tick copy the system value into them.
                try {
                    if (slidersWired && slidersStale()) { out.line("SLIDERS bars replaced by the plugin, wiring again"); slidersWired = false; }
                    if (!slidersWired) { if (syncTick++ % 2 == 0) wireSliders(); }
                    else {
                        pollUser();
                        if (++syncTick % 10 == 0) syncSliders();
                    }
                } catch (Throwable t) { out.line("SLIDERS sync FAILED: " + Stage4.chain(t)); }
                h.postDelayed(new Task(SYNC, openNo), 100);
            } else if (what == STATE) {
                logState("t+");
            } else if (what == FORCE_EXPAND) {
                // v0.39.5: the plugin stays in EXPANDING and ignores touches; ask once more without animation.
                String st = state();
                if ("EXPANDING".equals(st) && !userTouched && !openDragging && !pdActive && !flag("noforce")) {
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
    boolean keyguardBlocksOpen() {
        boolean locked = false;
        try {
            Object km = sysui.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null) locked = Boolean.TRUE.equals(km.getClass().getMethod("isKeyguardLocked").invoke(km));
        } catch (Throwable ignored) { }
        return locked && !flag("open");
    }

    private void hide(String why) {
        if (!shown) return;
        out.line("LIVE hide (" + why + ")");
        if (!why.startsWith("watchdog") && closeAnimEnabled()) { closeAnimated(why); return; }
        shown = false;
        call("hidePanel", true, true);
        h.postDelayed(new Runnable() { @Override public void run() { if (!shown) removeNow(); } }, 450);
    }

    private boolean rootAttached() {
        try { return root != null && root.isAttachedToWindow(); } catch (Throwable t) { return false; }
    }

    private void removeNow() {
        if (page != null) page.reset();
        pageT = 1f;
        pageRamp = false;
        if (root != null) {
            root.pageV = 1f;
            root.pageX = 0f;
            view.setTransitionAlpha(1f); // a swipe to the shade ends with the panel faded out
            android.graphics.drawable.Drawable dim = view.getBackground();
            if (dim != null) dim.setAlpha(255);
            root.dropExpanded();
        }
        if (!added && !rootAttached()) return; // v0.39.55: `added` can disagree with the window manager; trust the view
        clearMoved(); // the plugin view is reused at the next open
        try { wm.removeViewImmediate(root != null ? root : view); } catch (Throwable t) { out.line("LIVE remove FAILED: " + Stage4.chain(t)); }
        added = false;
        if (rowsKept) { // back to the plugin's own state, so the next open animates the rows again
            rowsKept = false;
            try { setRowsVisible(false); } catch (Throwable t) { out.line("PLUGINDRAG rows restore FAILED: " + Stage4.chain(t)); }
        }
        if (root != null) root.setBackground(null);
    }

    private View statusView;
    private View topItem;
    private float scrollFade = 1f;

    /** v0.59.0: the header belongs to the top of the list: remember the highest item and fade the header once the list is scrolled. */
    private View scrollList;

    private void trackScroll() {
        topItem = null;
        scrollFade = 1f;
        if (sliderBars.isEmpty()) return;
        Object list = sliderBars.get(0).getParent();
        // v0.59.12: climbing to the list threw an exception per ancestor on every frame; remember which one it was
        if (scrollList != null && scrollList.isAttachedToWindow()) list = scrollList;
        while (list instanceof View) {
            try {
                list.getClass().getMethod("getAdapter");
                int offset = (Integer) list.getClass().getMethod("computeVerticalScrollOffset").invoke(list);
                scrollList = (View) list;
                float d = sysui.getResources().getDisplayMetrics().density;
                scrollFade = Math.max(0f, 1f - offset / (24f * d));
                ViewGroup items = (ViewGroup) list;
                for (int i = 0; i < items.getChildCount(); i++) {
                    View c = items.getChildAt(i);
                    if (c.getVisibility() == View.VISIBLE && c.getHeight() > 0 && (topItem == null || c.getTop() < topItem.getTop())) topItem = c;
                }
                return;
            } catch (Exception notTheList) { list = ((View) list).getParent(); }
        }
    }

    private FrameLayout.LayoutParams statusParams() {
        android.util.DisplayMetrics m = sysui.getResources().getDisplayMetrics();
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, Math.round(18 * m.density), android.view.Gravity.TOP);
        p.topMargin = Math.round(28 * m.density); // below the notch padding, just above the first cards
        p.leftMargin = p.rightMargin = Math.round(m.widthPixels * 0.14f);
        return p;
    }

    // v0.59.24: a screenshot taken while the shade is open has the notification cards in it. Keep one from just before it opened.
    private android.graphics.Bitmap clean;
    private int cleanRot;

    void keepClean() {
        if (flag("noblur")) return;
        try {
            clean = grab();
            cleanRot = wm.getDefaultDisplay().getRotation();
        } catch (Throwable t) { clean = null; out.line("BLUR clean shot FAILED: " + Stage4.chain(t)); }
    }

    private android.graphics.Bitmap grab() throws Exception {
        android.view.Display d = wm.getDefaultDisplay();
        int rot = d.getRotation();
        android.graphics.Point size = new android.graphics.Point();
        d.getRealSize(size);
        int w = size.x / 8, hh = size.y / 8;
        boolean side = rot == android.view.Surface.ROTATION_90 || rot == android.view.Surface.ROTATION_270;
        return (android.graphics.Bitmap) Class.forName("android.view.SurfaceControl")
                .getMethod("screenshot", android.graphics.Rect.class, int.class, int.class, int.class)
                .invoke(null, new android.graphics.Rect(), side ? hh : w, side ? w : hh, 0); // natural (portrait) orientation
    }

    // v0.39.18: Android 10 has no window blur. Take one screenshot as the panel opens, blur a small copy and put it behind the plugin view
    // (which already dims by 40%). The picture does not move while the panel is open. Disable with files/hypercc_noblur.
    private void applyBackdrop() {
        root.setBackground(null);
        if (flag("noblur")) return;
        try {
            long t0 = System.currentTimeMillis();
            android.view.Display d = wm.getDefaultDisplay();
            int rot = d.getRotation();
            android.graphics.Point size = new android.graphics.Point();
            d.getRealSize(size);
            int w = size.x / 8, hh = size.y / 8;
            android.graphics.Bitmap shot = sideOpen ? (rot == cleanRot ? clean : null) : grab();
            if (!sideOpen && shot != null) { clean = shot; cleanRot = rot; } // reused when swiping back from the shade
            int radius = 4;
            // v0.59.36: no clean picture: blur the screen as it is, harder, so the notification cards melt into it
            if (shot == null && sideOpen) {
                out.line("BLUR no clean screenshot, blurring the current screen");
                shot = grab();
                radius = 9;
            }
            if (shot == null) {
                out.line("BLUR no screenshot, plain dim");
                android.graphics.drawable.ColorDrawable dim = new android.graphics.drawable.ColorDrawable(0xB0101014);
                dim.setAlpha(0);
                root.setBackground(dim);
                return;
            }
            android.graphics.Bitmap soft = shot.copy(android.graphics.Bitmap.Config.ARGB_8888, true); // the shot is a hardware bitmap
            int[] px = new int[w * hh], tmp = new int[w * hh];
            if (rot != android.view.Surface.ROTATION_0) { // turn the shot to match the screen, as Android 10's own screenshot does
                android.graphics.Matrix turn = new android.graphics.Matrix();
                turn.postRotate(rot == android.view.Surface.ROTATION_90 ? 270 : rot == android.view.Surface.ROTATION_180 ? 180 : 90);
                soft = android.graphics.Bitmap.createBitmap(soft, 0, 0, soft.getWidth(), soft.getHeight(), turn, true);
            }
            soft = android.graphics.Bitmap.createScaledBitmap(soft, w, hh, true); // in case the shot came back in another size
            soft.getPixels(px, 0, w, 0, 0, w, hh);
            for (int pass = 0; pass < 3; pass++) {
                boxBlur(px, tmp, w, hh, 1, w, radius);  // rows
                boxBlur(tmp, px, hh, w, w, 1, radius);  // columns
            }
            soft.setPixels(px, 0, w, 0, 0, w, hh);
            android.graphics.drawable.BitmapDrawable bg = new android.graphics.drawable.BitmapDrawable(sysui.getResources(), soft);
            root.setBackground(bg);
            bg.setAlpha(0); // BlurSync raises it with the plugin's blur ratio
            if (opens <= 3) out.line("BLUR backdrop " + w + "x" + hh + " in " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Throwable t) { out.line("BLUR FAILED: " + Stage4.chain(t)); }
    }

    /** One box blur pass over lines of length len: step is the distance inside a line, stride between lines. Edges repeat. */
    private static void boxBlur(int[] in, int[] outPx, int len, int lines, int step, int stride, int r) {
        int n = 2 * r + 1;
        for (int l = 0; l < lines; l++) {
            int base = l * stride, red = 0, green = 0, blue = 0;
            for (int i = -r; i <= r; i++) {
                int c = in[base + Math.max(0, Math.min(len - 1, i)) * step];
                red += (c >> 16) & 255; green += (c >> 8) & 255; blue += c & 255;
            }
            for (int i = 0; i < len; i++) {
                outPx[base + i * step] = 0xFF000000 | (red / n) << 16 | (green / n) << 8 | (blue / n);
                int add = in[base + Math.min(len - 1, i + r + 1) * step], sub = in[base + Math.max(0, i - r) * step];
                red += ((add >> 16) & 255) - ((sub >> 16) & 255);
                green += ((add >> 8) & 255) - ((sub >> 8) & 255);
                blue += (add & 255) - (sub & 255);
            }
        }
    }

    private void call(String name, boolean a, boolean b) {
        try { content.getClass().getMethod(name, boolean.class, boolean.class).invoke(content, a, b); }
        catch (Throwable t) { out.line("LIVE " + name + " FAILED: " + Stage4.chain(t)); }
    }

    // v0.39.19: our window is a status bar panel, which stays above the lockscreen. Close it as soon as the screen turns off.
    private void listenScreenOff() {
        try {
            sysui.registerReceiver(new ScreenOff(), new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF), null, h);
        } catch (Throwable t) { out.line("LIVE screen-off receiver not registered: " + Stage4.chain(t)); }
    }

    private final class ScreenOff extends android.content.BroadcastReceiver {
        @Override public void onReceive(Context c, android.content.Intent i) {
            if (!shown) return;
            out.line("LIVE hide (screen off)");
            shown = false;
            call("hidePanel", false, true); // no animation: nothing is visible
            removeNow();
        }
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
                            h.post(new Runnable() { @Override public void run() {
                                if (!shown) return;
                                if (closeDragging) { out.line("LIVE closed by plugin (COLLAPSED) during our close drag, ignored"); return; }
                                if (closeAnimating) { out.line("LIVE closed by plugin (COLLAPSED), our close animation finishes first"); return; } // v0.39.39: this used to cut the fade
                                if (closeAnimEnabled() && progress >= 0.5f) { closeAnimated("plugin COLLAPSED"); return; }
                                shown = false; removeNow(); out.line("LIVE closed by plugin (COLLAPSED)");
                            } });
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
            trigger.setOnTouchListener(pull = new View.OnTouchListener() {
                float downX, downY; boolean fired;
                android.view.VelocityTracker vt;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    try {
                        int act = e.getActionMasked();
                        if (act == MotionEvent.ACTION_DOWN) {
                            downX = e.getRawX(); downY = e.getRawY(); fired = false; openDragging = false;
                            if (vt != null) vt.recycle();
                            vt = android.view.VelocityTracker.obtain();
                            vt.addMovement(e);
                            return true;
                        }
                        if (vt != null) vt.addMovement(e);
                        if (act == MotionEvent.ACTION_MOVE) {
                            if (!fired) {
                                float dy = e.getRawY() - downY, dx = Math.abs(e.getRawX() - downX);
                                if (dy > slop * 2 && dy > dx) {
                                    fired = true;
                                    boolean noDrag = flag("nodrag");
                                    show("swipe", !noDrag);
                                    openDragging = shown && !noDrag;
                                }
                            }
                            if (fired && openDragging && shown) {
                                setProgress((e.getRawY() - downY - slop * 2) / dragH());
                                // v0.39.53: pulling past the full panel stretches the tile rows (plugin height above ExpandThresh)
                                pdOver = Math.max(0f, Math.min(350f, (e.getRawY() - downY - slop * 2 - dragH()) * 0.6f));
                                pluginOpenDragTo(progress);
                            }
                            return true;
                        }
                        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                            float vy = 0f;
                            if (vt != null) { vt.computeCurrentVelocity(1000); vy = vt.getYVelocity(); vt.recycle(); vt = null; }
                            if (fired && openDragging) { openDragging = false; finishOpenDrag(vy, act == MotionEvent.ACTION_CANCEL); }
                        }
                        return true;
                    } catch (Throwable t) { out.line("LIVE trigger touch FAILED: " + Stage4.chain(t)); return false; }
                }
            });
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(sw / 2, sbh, 2014 /* TYPE_STATUS_BAR_PANEL */,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSPARENT);
            lp.gravity = Gravity.TOP | Gravity.RIGHT;
            lp.setTitle("HyperCCTrigger");
            wm.addView(trigger, lp);
            HomeSwipe.install(this, sysui, h, out);
            if (page == null) { page = new PageSwipe(this, sysui, out); page.install(); }
            out.line("LIVE trigger window added: " + (sw / 2) + "x" + sbh + " top-right");
        } catch (Throwable t) { out.line("LIVE trigger FAILED: " + Stage4.chain(t)); }
    }

    // ------------------------------------------------------------------ v0.39.31: drag that follows the finger
    // Opening: the plugin's showPanel() runs without its own drag, and our window root fades and slides with the finger.
    // Closing (v0.39.46): the same fade, plus the plugin's own onExpandChange / onExpandFinish (see pluginDragStart below); earlier versions
    // did not use them because the plugin once stayed in EXPANDING.
    // Disable with files/hypercc_nodrag (then the old animated open and the plugin's own close gesture are used).

    private boolean dragOpen, openDragging;
    private float progress = 1f;
    private boolean closeMode;
    private android.animation.ValueAnimator progressAnim;

    private float dragH() { return 0.30f * sysui.getResources().getDisplayMetrics().heightPixels; }

    private void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        if (root == null) return;
        if (cascade) { startCascade(); return; }
        root.setAlpha(progress);
        // v0.39.43: fading a big window with many children makes Android draw it into an offscreen buffer on every frame; keep one hardware layer while it is partly faded
        int want = progress < 0.999f ? View.LAYER_TYPE_HARDWARE : View.LAYER_TYPE_NONE;
        if (root.getLayerType() != want) root.setLayerType(want, null);
        root.setTranslationY(-(1f - progress) * 0.12f * sysui.getResources().getDisplayMetrics().heightPixels); // v0.39.39: close = open in reverse, same 12% slide
    }

    // v0.59.4: zoom open/close (reference video): blur first, then the whole grid grows from one point while it fades in.
    // shownP follows progress on a critically damped spring, so speed stays continuous when the finger lets go.
    // Items are moved with setAnimationMatrix / setTransitionAlpha, which the plugin's own animators do not touch.
    // Disable with files/hypercc_nocascade.
    private boolean cascade, cascadeRunning;
    private float shownP, shownV;
    private int openStyle; // OpenAnim style, read at each open
    private final float[] pose = new float[6];
    /** Every view we have moved. The list recycles tiles, so clearing only the current children left some shrunk and shifted. */
    private final java.util.WeakHashMap<View, Boolean> moved = new java.util.WeakHashMap<View, Boolean>();

    private void clearMoved() {
        for (View v : new java.util.ArrayList<View>(moved.keySet())) { v.setAnimationMatrix(null); v.setTransitionAlpha(1f); v.forceHasOverlappingRendering(true); }
        view.forceHasOverlappingRendering(true);
        moved.clear();
    }
    private long cascadeAt;
    private final android.graphics.Matrix cascadeMatrix = new android.graphics.Matrix();
    private final Runnable cascadeFrame = new Runnable() {
        @Override public void run() {
            cascadeRunning = false;
            if (root == null || !cascade) return;
            long now = android.view.animation.AnimationUtils.currentAnimationTimeMillis(); // vsync time: even steps
            float dt = Math.max(1f, Math.min(34f, now - cascadeAt)) / 1000f;
            cascadeAt = now;
            // under the finger: follow closely; released: the style's own spring; closing: no bounce
            boolean held = fingerDown && (openDragging || closeDragging), closing = progress < shownP && (closeAnimating || closeDragging);
            float w = held ? 32f : closing ? 26f : OpenAnim.SPEED[openStyle];
            float z = held || closing ? 1f : OpenAnim.DAMP[openStyle];
            for (float left = dt; left > 0f; left -= 0.004f) {
                float step = Math.min(left, 0.004f);
                shownV += (w * w * (progress - shownP) - 2f * z * w * shownV) * step;
                shownP += shownV * step;
            }
            if (openStyle == OpenAnim.NONE) { shownP = progress; shownV = 0f; }
            if (Math.abs(progress - shownP) < 0.003f && Math.abs(shownV) < 0.05f) { shownP = progress; shownV = 0f; }
            shownP = Math.max(0f, shownP); // above 1 is the bounce
            applyCascade(shownP);
            if (shownP != progress || shownV != 0f || (shownP < 1f && added)) startCascadeFrame();
        }
    };

    private void startCascade() { if (!cascadeRunning) { cascadeAt = android.view.animation.AnimationUtils.currentAnimationTimeMillis(); startCascadeFrame(); } }

    private void startCascadeFrame() { cascadeRunning = true; root.postOnAnimation(cascadeFrame); }

    private static float unit(float v) { return Math.max(0f, Math.min(1f, v)); }

    private static float backdropStage(float p) { return unit(p / 0.35f); }

    private void applyCascade(float p) {
        // v0.59.12: without this every faded tile, and the whole panel, is first drawn into its own offscreen buffer
        view.forceHasOverlappingRendering(p >= 1f);
        view.setTransitionAlpha(backdropStage(p));
        android.graphics.drawable.Drawable bg = root.getBackground();
        if (bg != null && p < 1f) bg.setAlpha(Math.round(backdropStage(p) * 255f));
        if (p == 1f && shownV == 0f) clearMoved();
        else cascadeItems(view, 0f, 0f, p);
    }

    /** x, y: where v sits inside the plugin view, from layout positions only. */
    private void cascadeItems(View v, float x, float y, float p) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        boolean list = v.getClass().getSimpleName().contains("RecyclerView");
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            float cx = x + c.getLeft() - g.getScrollX(), cy = y + c.getTop() - g.getScrollY();
            if (list || "hypercc_header".equals(c.getTag())) cascadeItem(c, cx, cy, p);
            else cascadeItems(c, cx, cy, p);
        }
    }

    private void cascadeItem(View c, float x, float y, float p) {
        android.util.DisplayMetrics dm = sysui.getResources().getDisplayMetrics();
        OpenAnim.item(openStyle, p, x, y, c.getWidth(), c.getHeight(), dm.widthPixels, dm.heightPixels, dm.density, pose);
        cascadeMatrix.reset();
        cascadeMatrix.postScale(pose[0], pose[0], pose[1], pose[2]);
        cascadeMatrix.postTranslate(pose[3], pose[4]);
        float alpha = pose[5];
        // the connectivity card is drawn over its host tile from the list overlay: move the card, keep the host hidden
        View over = root != null && c == root.cardHost ? root.card : PhotoStyle.over(c); // the Fokus capsule works the same way
        if (over != null) {
            over.setAnimationMatrix(cascadeMatrix);
            over.setTransitionAlpha(alpha);
            over.forceHasOverlappingRendering(false);
            moved.put(over, Boolean.TRUE);
            return;
        }
        c.setAnimationMatrix(cascadeMatrix);
        c.setTransitionAlpha(alpha);
        c.forceHasOverlappingRendering(false);
        moved.put(c, Boolean.TRUE);
    }

    /** v0.59.9: spring from the current progress to "to", starting with the finger's speed (vy in px/s, down = positive). */
    private android.animation.TimeInterpolator release(float to, float vy, final float seconds, final float w) {
        float distance = to - progress;
        final float v0 = Math.abs(distance) < 0.01f ? 0f : vy / Math.max(1f, dragH()) / distance;
        return new android.animation.TimeInterpolator() {
            @Override public float getInterpolation(float f) { return OpenAnim.settle(f, seconds, w, v0); }
        };
    }

    private void cancelProgressAnim() {
        if (progressAnim != null) { progressAnim.cancel(); progressAnim = null; }
    }

    private void animateProgress(float to, long ms, final Runnable end) {
        // release of a finger drag: the animation continues the finger's motion, so it starts fast and settles (decelerate), no slow start
        animateProgress(to, ms, new android.view.animation.DecelerateInterpolator(1.5f), end);
    }

    private void animateProgress(float to, long ms, android.animation.TimeInterpolator ip, final Runnable end) {
        cancelProgressAnim();
        if (cascade && openStyle == OpenAnim.NONE) ms = 0;
        final android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(progress, to);
        a.setDuration(ms);
        a.setInterpolator(ip);
        a.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator va) { setProgress((Float) va.getAnimatedValue()); }
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) { if (!cancelled && end != null) end.run(); }
        });
        progressAnim = a;
        a.start();
    }

    private void finishOpenDrag(float vy, boolean cancelled) {
        fingerDown = false;
        if (!shown) return;
        boolean open = !cancelled && (progress >= 0.4f || vy > 1200f) && vy > -800f;
        out.line("DRAG open released progress=" + progress + " vy=" + (int) vy + " -> " + (open ? "open" : "cancel"));
        pdOver = 0f;
        // v0.39.53: a flick releases before the rows had a chance to stretch, so push them past full once and let the plugin spring back
        final float kick = open ? Math.min(260f, Math.max(0f, vy) * 0.05f) : 0f;
        if (open) {
            animateProgress(1f, 420, release(1f, vy, 0.42f, 18f), null);
            if (kick > 20f && (pdActive || pluginOpenEnabled())) h.postDelayed(new Bounce(opens, kick, vy), pdActive ? 0 : 60);
            else if (pluginDragEnd(false, vy)) h.postDelayed(new Recover(opens), 800);
            return;
        }
        pluginDragEnd(true, vy);
        animateProgress(0f, 240, release(0f, vy, 0.24f, 26f), new Runnable() { @Override public void run() { if (shown) hide("drag cancelled"); } });
    }

    // v0.39.47: opening is plugin-driven too. showPanel(false,true) expands at once; as soon as the plugin reports EXPANDED at full height
    // the same calls as the proven close drag lower it to the finger's progress. A swipe released before that keeps the fade-only open.
    // Disable with files/hypercc_nopluginopen.
    private boolean openPdTried;

    private boolean pluginOpenEnabled() {
        return !pdBroken && !cascade && flag("plugindrag") && !flag("noplugindrag") && !flag("nopluginopen");
    }

    private boolean layoutFinished() {
        try {
            Object ec = content.getClass().getMethod("getExpandController").invoke(content);
            java.lang.reflect.Field f = ec.getClass().getDeclaredField("windowLayoutFinished");
            f.setAccessible(true);
            return f.getBoolean(ec);
        } catch (Throwable t) { return true; } // unknown: try, the height check still protects
    }

    /** Field of the plugin's expand controller, or null when it cannot be read. */
    private Object expandField(String name) {
        try {
            Object ec = content.getClass().getMethod("getExpandController").invoke(content);
            java.lang.reflect.Field f = ec.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(ec);
        } catch (Throwable t) { return null; }
    }

    private String openGate() {
        return "pendingState=" + expandField("pendingState") + " windowLayoutFinished=" + expandField("windowLayoutFinished") + " dragState=" + expandField("dragState");
    }

    private String openWait; // last logged reason for waiting

    private void pluginOpenDragTo(float p) {
        if (!openPdTried) {
            if (!pluginOpenEnabled() || !"EXPANDED".equals(state()) || expandHeight() <= 0f) return; // not ready yet, try on the next move
            // v0.39.48: onExpandChange is ignored until the plugin saw the first global layout of this window
            // v0.39.49: it is also ignored while pendingState != 0
            Object pending = expandField("pendingState");
            if (!layoutFinished() || (pending instanceof Number && ((Number) pending).intValue() != 0)) {
                String why = openGate();
                if (!why.equals(openWait)) { openWait = why; out.line("PLUGINOPEN wait " + why); }
                return;
            }
            openPdTried = true;
            out.line("PLUGINOPEN ready at progress=" + p + " " + openGate());
            pluginDragStart();
        }
        pluginDragTo(p);
    }

    // ------------------------------------------------------------------ v0.39.46: close drag driven by the plugin's own onExpandChange / onExpandFinish
    // Read from MIUISystemUIPlugin.apk 17.1.5 (MainPanelTouchController.handleMotionEvent -> ControlCenterExpandController, see docs/PLUGIN_EXPAND.md):
    //   while the finger moves the plugin calls onExpandChange(dy, 0f, false) with the finger delta since the last event: expandHeight += dy,
    //   progress = clamp(expandHeight, 0, ExpandThresh) / ExpandThresh, the tile rows follow (SpreadRowsAnimator) and the blur ratio follows.
    //   Appearance = expandHeight >= ExpandThresh (any upward pixel makes it false). On release the plugin calls onExpandFinish(velocityY): the rows
    //   animate to the end value, then handleAnimFinish() reports COLLAPSED / EXPANDED once tracking is false and the animators are done.
    // Our drag maps its own progress (1 open .. 0 closed) to plugin height progress * ExpandThresh, so tiles, blur and our fade move together.
    // Opening still uses showPanel(); only closing is plugin-driven. If the plugin ignores a change the drag falls back to our fade only.
    // Disable with files/hypercc_noplugindrag.

    private Object pdCtl;
    private Method pdChange, pdFinish;
    private boolean pdActive, pdBroken;
    private float pdH, pdThresh;
    private int pdLogged, pdFails;

    private static float ecFloat(Object ec, String getter) {
        try { return ((Number) ec.getClass().getMethod(getter).invoke(ec)).floatValue(); } catch (Throwable t) { return -1f; }
    }

    private void pluginDragStart() {
        pdActive = false;
        // v0.39.50: opt-in. v0.39.51 keeps the tile rows visible (keepRows), not yet tested on a device.
        if (pdBroken || cascade || !flag("plugindrag") || flag("noplugindrag")) return;
        try {
            Object ec = content.getClass().getMethod("getExpandController").invoke(content);
            if (ec == null) return;
            pdCtl = ec;
            pdChange = ec.getClass().getMethod("onExpandChange", float.class, float.class, boolean.class);
            pdFinish = ec.getClass().getMethod("onExpandFinish", float.class);
            pdThresh = ecFloat(ec, "getExpandThresh");
            pdH = ecFloat(ec, "getExpandHeight");
            pdLogged = 0;
            if (pdThresh <= 0f || pdH < 0f) { out.line("PLUGINDRAG not started: thresh=" + pdThresh + " height=" + pdH); return; }
            pdActive = true;
            out.line("PLUGINDRAG start thresh=" + pdThresh + " height=" + pdH + " appearance=" + appearance() + " state=" + state());
        } catch (Throwable t) { pdBroken = true; pdActive = false; out.line("PLUGINDRAG start FAILED, off for this session: " + Stage4.chain(t)); }
    }

    // v0.39.51: below ExpandThresh the plugin calls changeItemVisible(false), which hides every tile row. Show them again at once
    // (no animation) so they stay on screen while SpreadRowsAnimator moves them with expandHeight.
    private boolean rowsKept;

    private void setRowsVisible(boolean visible) throws Exception {
        Method m = pdCtl.getClass().getDeclaredMethod("changeItemVisible", boolean.class, boolean.class, boolean.class);
        m.setAccessible(true);
        m.invoke(pdCtl, visible, false, false);
    }

    private void keepRows(boolean belowThresh) {
        if (!belowThresh) { rowsKept = false; return; } // the plugin shows the rows itself above the threshold
        if (rowsKept) return;
        try { setRowsVisible(true); rowsKept = true; out.line("PLUGINDRAG rows kept visible"); }
        catch (Throwable t) { out.line("PLUGINDRAG rows FAILED: " + Stage4.chain(t)); }
    }

    /** p = our progress 0..1. Sends the difference to the plugin's expandHeight. */
    private void pluginDragTo(float p) {
        if (!pdActive) return;
        try {
            float target = Math.max(0f, Math.min(1f, p)) * pdThresh + (openDragging && p >= 0.999f ? pdOver : 0f);
            float d = target - pdH;
            if (Math.abs(d) < 0.5f) return;
            pdChange.invoke(pdCtl, d, 0f, false);
            float eh = ecFloat(pdCtl, "getExpandHeight");
            if (pdLogged++ < 8) out.line("PLUGINDRAG move progress=" + p + " delta=" + d + " -> height=" + eh + " appearance=" + appearance() + " blur=" + blurRatio());
            if (Math.abs(eh - target) > 2f) { // the plugin ignored it (pendingState != 0 or window layout not finished)
                out.line("PLUGINDRAG height did not follow (wanted " + target + ", got " + eh + "), plugin drag off for this drag, " + openGate());
                pdActive = false;
                if (!openDragging && ++pdFails >= 2) { pdBroken = true; out.line("PLUGINDRAG off for this session (2 drags in a row)"); }
                try { pdFinish.invoke(pdCtl, 0f); } catch (Throwable ignored) { } // reset dragState / tracking
                return;
            }
            pdH = target;
            keepRows(target < pdThresh);
        } catch (Throwable t) { pdActive = false; pdBroken = true; out.line("PLUGINDRAG move FAILED, off for this session: " + Stage4.chain(t)); }
    }

    /** Release: make Appearance match our decision, then let the plugin finish (rows animate to the end). True when the plugin was driven. */
    private boolean pluginDragEnd(boolean close, float vy) {
        if (!pdActive) return false;
        pdActive = false;
        try {
            // v0.39.52: use the plugin's real height. Summed float deltas can end at 199.99998, which counts as below the threshold
            // and made onExpandFinish collapse a panel we meant to keep open. Aim 1px past the threshold.
            float real = ecFloat(pdCtl, "getExpandHeight");
            if (real >= 0f) pdH = real;
            float target = pdH;
            if (close && pdH >= pdThresh) target = pdThresh - 1f;
            else if (!close && pdH < pdThresh + 1f) target = pdThresh + 1f;
            if (Math.abs(target - pdH) > 0.01f) { pdChange.invoke(pdCtl, target - pdH, 0f, false); pdH = target; }
            keepRows(pdH < pdThresh);
            pdFinish.invoke(pdCtl, vy);
            pdFails = 0;
            out.line("PLUGINDRAG end " + (close ? "close" : "stay") + " vy=" + (int) vy + " -> height=" + ecFloat(pdCtl, "getExpandHeight") + " appearance=" + appearance() + " state=" + state());
            return true;
        } catch (Throwable t) { pdBroken = true; out.line("PLUGINDRAG end FAILED, off for this session: " + Stage4.chain(t)); return false; }
    }

    private float pdOver;

    /** Stretch the rows to ExpandThresh + kick, then release shortly after so the plugin's release ease brings them back. */
    private final class Bounce implements Runnable {
        private final int openNo; private final float kick, vy;
        Bounce(int openNo, float kick, float vy) { this.openNo = openNo; this.kick = kick; this.vy = vy; }
        private boolean stale() { return !shown || openNo != opens || closeAnimating || closeDragging || fingerDown; }
        @Override public void run() {
            if (stale()) return; // a later close drag ends the plugin drag itself
            if (!pdActive) { // flick was faster than the window layout: start now if the plugin is ready
                if (!"EXPANDED".equals(state()) || !layoutFinished()) return;
                pluginDragStart();
                if (!pdActive) return;
            }
            try {
                float target = pdThresh + kick;
                pdChange.invoke(pdCtl, target - ecFloat(pdCtl, "getExpandHeight"), 0f, false);
                pdH = target; rowsKept = false;
                out.line("PLUGINDRAG bounce kick=" + (int) kick);
            } catch (Throwable t) { out.line("PLUGINDRAG bounce FAILED: " + Stage4.chain(t)); }
            h.postDelayed(new Runnable() { @Override public void run() {
                if (!stale() && pluginDragEnd(false, vy)) h.postDelayed(new Recover(opens), 800);
            } }, 110);
        }
    }

    /** After a plugin-driven stay: if the plugin did not reach EXPANDED by itself, ask once without animation (same as FORCE_EXPAND). */
    private final class Recover implements Runnable {
        private final int openNo;
        Recover(int openNo) { this.openNo = openNo; }
        @Override public void run() {
            if (!shown || openNo != opens || closeAnimating || closeDragging || fingerDown) return;
            String st = state();
            if ("EXPANDED".equals(st)) { out.line("PLUGINDRAG stay ok: EXPANDED height=" + expandHeight()); return; }
            out.line("PLUGINDRAG recover: state " + st + " after stay -> showPanel(false,true)");
            call("showPanel", false, true);
        }
    }

    private void finishCloseDrag(float vy, boolean cancelled) {
        fingerDown = false;
        if (!shown) return;
        // v0.39.39: mirror of finishOpenDrag (open commits at progress >= 0.4, close at <= 0.6)
        boolean close = !cancelled && (progress <= 0.6f || vy < -1000f) && vy < 800f;
        out.line("DRAG close released progress=" + progress + " vy=" + (int) vy + " -> " + (close ? "close" : "stay"));
        boolean viaPlugin = pluginDragEnd(close, vy);
        if (close) closeTo(320, release(0f, vy, 0.32f, 22f), "drag released");
        else {
            Header.setClosing(false); animateProgress(1f, 360, release(1f, vy, 0.36f, 20f), null);
            if (viaPlugin) h.postDelayed(new Recover(opens), 800);
        }
    }

    /** v0.39.39: the open in reverse. Alpha 1 -> 0 and slide up 12% of the screen (the open slides down the same way), then the window goes away. */
    private boolean closeAnimating, closeDragging;
    /** True only while a close that the plugin started (Appearance=false) is animating: only then may Appearance=true mean "the plugin reopened". */
    private boolean closeViaPlugin;

    private void closeAnimated(String why) {
        if (closeAnimating) return;
        // longer than the open's 160 ms release, because the open also has the plugin's tile animation on top; ~280 ms from fully open
        closeTo(340, release(0f, 0f, 0.34f, 20f), why);
    }

    private void closeTo(long ms, android.animation.TimeInterpolator ip, String why) {
        if (closeAnimating) return;
        closeAnimating = true;
        closeViaPlugin = why != null && why.startsWith("plugin Appearance");
        closeMode = true;
        Header.setClosing(true);
        if (cascade && openStyle != OpenAnim.NONE) ms = Math.max(ms, 260L); // let the items finish leaving before the window is removed
        final int no = opens;
        out.line("CLOSE reverse-open started (" + why + "), progress " + progress + " -> 0 in " + ms + " ms");
        final Runnable finish = new Runnable() {
            private long waitFrom;
            @Override public void run() {
                if (!closeAnimating) return; // the close was cancelled while waiting
                long now = android.os.SystemClock.uptimeMillis();
                if (waitFrom == 0) waitFrom = now;
                if (cascade && no == opens && root != null && shownP > 0.03f && now - waitFrom < 400) { root.postOnAnimation(this); return; }
                closeAnimating = false;
                closeViaPlugin = false;
                closeMode = false;
                if (no != opens) return;
                if (shown) { shown = false; call("hidePanel", false, true); }
                removeNow();
                Header.setClosing(false);
                out.line("CLOSE done");
                h.postDelayed(new Runnable() { @Override public void run() {
                    if (!shown) out.line("CLOSE verify: window attached=" + rootAttached() + " added=" + added);
                } }, 700);
            }
        };
        animateProgress(0f, ms, ip, finish);
    }

    private boolean closeAnimEnabled() {
        return added && root != null && progress > 0.02f && !flag("noclosefade");
    }

    private static boolean viewAt(View v, int x, int y, String name) {
        if (v.getVisibility() != View.VISIBLE) return false;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        if (x < at[0] || y < at[1] || x >= at[0] + v.getWidth() || y >= at[1] + v.getHeight()) return false;
        if (v.getClass().getSimpleName().equals(name)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (viewAt(g.getChildAt(i), x, y, name)) return true;
        }
        return false;
    }

    private static View firstByName(View v, String name) {
        if (v.getClass().getSimpleName().equals(name)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View r = firstByName(g.getChildAt(i), name); if (r != null) return r; }
        }
        return null;
    }

    /** A swipe up may close the panel unless it starts on a slider, the panel is in edit mode, or the tile list can still scroll down. */
    private int closeLogged;

    /** View.computeVerticalScroll*() are protected; read them by reflection. On failure return 0 (list counts as not scrolling). */
    private static int scrollMetric(View v, String name) {
        try {
            java.lang.reflect.Method m = View.class.getDeclaredMethod(name);
            m.setAccessible(true);
            return (Integer) m.invoke(v);
        } catch (Throwable t) { return 0; }
    }

    private boolean listCanScroll() {
        View rv = firstByName(view, "MainPanelRecyclerView");
        return rv != null && rv.canScrollVertically(1);
    }

    private boolean editing() {
        return LongPress.findEditing(view) != null;
    }

    /** The footer's "Edit" text, in the languages this phone is likely to use. */
    private static View editButton(View v) {
        if (v instanceof TextView) {
            String s = String.valueOf(((TextView) v).getText()).trim();
            if (s.equalsIgnoreCase("Edit") || s.equalsIgnoreCase("Ubah") || s.equalsIgnoreCase("Edit kontrol")) return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View r = editButton(g.getChildAt(i)); if (r != null) return r; }
        }
        return null;
    }

    private boolean canCloseFrom(int x, int y) {
        // v0.39.39: our close drag is the default (the mirror of the open drag). files/hypercc_noclosedrag brings back the plugin's own close gesture.
        if (flag("noclosedrag") || flag("nodrag")) return false;
        String no = null;
        if (viewAt(view, x, y, "ToggleSliderView")) no = "slider";
        if (no == null && editing()) no = "tiles in edit mode";
        View edit = firstByName(view, "CustomizePanel");
        if (no == null && edit != null && edit.getVisibility() == View.VISIBLE && edit.getWidth() > 0 && edit.getAlpha() > 0.1f) no = "edit mode";
        View rv = firstByName(view, "MainPanelRecyclerView");
        if (no == null && rv != null) {
            // v0.39.39: canScrollVertically(1) alone was too strict (v0.39.39 first log: no close drag ever started). Block only when the list really scrolls.
            int range = scrollMetric(rv, "computeVerticalScrollRange"), extent = scrollMetric(rv, "computeVerticalScrollExtent"), off = scrollMetric(rv, "computeVerticalScrollOffset");
            float dp = sysui.getResources().getDisplayMetrics().density;
            if (range - extent > 80 * dp && range - extent - off > 80 * dp) no = "list scrolls range=" + range + " extent=" + extent + " off=" + off;
        }
        if (closeLogged++ < 12) out.line("DRAG close check x=" + x + " y=" + y + " -> " + (no == null ? "armed" : "not armed: " + no));
        return no == null;
    }

    // ------------------------------------------------------------------ v0.39.32: backdrop follows the plugin's blur ratio

    private java.lang.reflect.Method blurRatioMethod;

    /** The plugin cannot draw its own blur on Android 10 (BackgroundBlurDrawable) but it still computes the ratio: 0 closed .. 1 open, 0 while a slider is held. */
    private java.lang.reflect.Method controllerMethod;

    /** Asked twice per frame by BlurSync: look the method up once. */
    private Object expandController() throws Exception {
        if (controllerMethod == null || !controllerMethod.getDeclaringClass().isInstance(content)) controllerMethod = content.getClass().getMethod("getExpandController");
        return controllerMethod.invoke(content);
    }

    private float blurRatio() {
        try {
            Object ec = expandController();
            if (ec == null) return -1f;
            if (blurRatioMethod == null || !blurRatioMethod.getDeclaringClass().isInstance(ec)) blurRatioMethod = ec.getClass().getMethod("getBlurRatio");
            return ((Number) blurRatioMethod.invoke(ec)).floatValue();
        } catch (Throwable t) { return -1f; }
    }

    private java.lang.reflect.Method appearanceMethod;

    /** 1 while the plugin wants the panel shown, 0 once it starts closing (log: Appearance=false, ExpandHeight=0), -1 unknown. */
    private int appearance() {
        try {
            Object ec = expandController();
            if (ec == null) return -1;
            if (appearanceMethod == null || !appearanceMethod.getDeclaringClass().isInstance(ec)) appearanceMethod = ec.getClass().getMethod("getAppearance");
            return Boolean.TRUE.equals(appearanceMethod.invoke(ec)) ? 1 : 0;
        } catch (Throwable t) { return -1; }
    }

    private BellSound bell;

    private final class BlurSync implements Runnable {
        private final int openNo;
        private int last = -1;
        private boolean seenAppearance;
        BlurSync(int openNo) { this.openNo = openNo; }
        @Override public void run() {
            if (!added || openNo != opens || root == null) return;
            if (bell == null) bell = new BellSound(sysui, out);
            bell.tick(openNo);
            if (pageRamp && pageSince == 0) pageSince = android.os.SystemClock.uptimeMillis();
            boolean paging = pageRamp || pageT < 1f; // the swipe sets the backdrop, not the plugin's blur ratio
            if (paging) { pageLook(); last = -1; }
            if (!paging) try {
                android.graphics.drawable.Drawable d = root.getBackground();
                float r = blurRatio();
                if (r >= 0f && root != null) root.shade((cascade && shownP < 1f ? backdropStage(shownP) : r) * pageT);
                if (d != null && r >= 0f) {
                    if (cascade && shownP < 1f) r = backdropStage(shownP);
                    int a = Math.round(Math.max(0f, Math.min(1f, r)) * 2.55f * Gallery.blur() * pageT);
                    if (a != last) { last = a; d.setAlpha(a); }
                }
            } catch (Throwable ignored) { }
            try {
                // v0.39.39: when the plugin starts closing (tap on empty area, ...) our window plays the open in reverse instead of cutting at once.
                int ap = appearance();
                if (ap == 1) {
                    seenAppearance = true;
                    if (closeAnimating && closeViaPlugin) { cancelProgressAnim(); closeAnimating = false; closeMode = false; Header.setClosing(false); animateProgress(1f, 120, null); }
                } else if (ap == 0 && seenAppearance && !closeAnimating && progress >= 0.99f && !openDragging && !closeDragging && !fingerDown && closeAnimEnabled()) { // v0.39.44: not while the finger is down (a slow swipe made the plugin collapse first)
                    // v0.59.7: a tap on empty space makes the plugin collapse with its own animation. Put it straight back and close in our style.
                    if (cascade && openStyle != OpenAnim.PLUGIN && !flag("pluginanim")) { call("showPanel", false, true); closeAnimated("collapse, own style"); }
                    else closeAnimated("plugin Appearance=false");
                }
            } catch (Throwable ignored) { }
            try {
                Header.visible(headerOn());
                trackScroll();
                if (statusView != null) statusView.setAlpha(scrollFade);
                if (headerOn()) {
                    Header.frame(out, topItem, scrollFade);
                }
            } catch (Throwable ignored) { }
            if (added && root != null) root.postOnAnimation(this); // one update per display frame; a close may have removed the window just above
        }
    }

    // ------------------------------------------------------------------ v0.39.31: header (clock, date, battery)

    private final class FixHeader implements Runnable {
        private final int openNo;
        private int tries;
        FixHeader(int openNo) { this.openNo = openNo; }
        @Override public void run() {
            if (!shown || openNo != opens || !headerOn()) return; // v0.39.75: off unless files/hypercc_header
            boolean ok = false;
            try { ok = Header.fix(sysui, out, view); } catch (Throwable t) { out.line("HEADER FAILED: " + Stage4.chain(t)); }
            if (!ok && ++tries < 6) h.postDelayed(this, 500);
        }
    }

    // v0.39.55: the home screen stayed dimmed (the plugin view has a 40% black background) when our panel window outlived a close.
    // Every 1.5 s: if the panel is not supposed to be open but its window is still attached, remove it after two checks in a row.
    // The log line REAPER tells whether this was the cause. Disable with files/hypercc_noreaper.
    private int stuckChecks;

    private void reapStuckWindow() {
        try {
            boolean stuck = !shown && !closeAnimating && !closeDragging && !fingerDown && (added || rootAttached());
            if (!stuck || flag("noreaper")) { stuckChecks = 0; return; }
            if (++stuckChecks < 2) return;
            stuckChecks = 0;
            out.line("REAPER removed a stuck panel window (added=" + added + " attached=" + rootAttached() + ")");
            removeNow();
        } catch (Throwable t) { out.line("REAPER FAILED: " + Stage4.chain(t)); }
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
                reapStuckWindow();
                poll();
            }
        }, 1500);
    }


    // ------------------------------------------------------------------ v0.39.5: why is the panel not touchable?

    private String state() {
        try { Object st = content.getClass().getMethod("getExpandState").invoke(content); return String.valueOf(st); }
        catch (Throwable t) { return "ERR " + t; }
    }

    /** v0.59.13: name the main-thread steps that take longer than one 60 Hz frame, to find the stall while the panel opens. */
    private void slow(String what, long since) {
        long ms = android.os.SystemClock.uptimeMillis() - since;
        if (ms >= 16) out.line("SLOW " + what + " " + ms + " ms, open " + opens);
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
    final class LiveRoot extends FrameLayout implements LongPress.Owner {
        private final LongPress longPress;
        private final int slop;
        private float cdx, cdy;
        private boolean cArmed, cTaking;
        private int cMoves;

        private float cTrig() { return Math.max(10f, slop * 0.7f); }
        private android.view.VelocityTracker cvt;

        LiveRoot(Context c) {
            super(c);
            longPress = new LongPress(c, h, out, this, this);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
            // v0.59.25: tiles and popups are added and rebound later; give each new text the font
            getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                @Override public void onGlobalLayout() { Fonts.apply(LiveRoot.this); }
            });
        }

        /** v0.59.21: the explicit full screen size has to follow a rotation. */
        @Override protected void onConfigurationChanged(android.content.res.Configuration config) {
            super.onConfigurationChanged(config);
            if (!(getLayoutParams() instanceof WindowManager.LayoutParams)) return;
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) getLayoutParams();
            FullScreen.apply(getContext(), wm, lp);
            try { wm.updateViewLayout(this, lp); } catch (Throwable ignored) { }
        }

        /** v0.39.75: check button, top right, only in edit mode. */
        private TextView done;

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (done == null) {
                float d = getResources().getDisplayMetrics().density;
                done = new TextView(getContext());
                done.setText("\u2713");
                done.setTextSize(18); done.setTextColor(0xFFFFFFFF); done.setGravity(Gravity.CENTER);
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setColor(0x55FFFFFF); bg.setCornerRadius(16 * d);
                done.setBackground(bg);
                done.setVisibility(View.GONE);
                done.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { finishEdit(); } });
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(56 * d), Math.round(32 * d), Gravity.TOP | Gravity.END);
                lp.topMargin = Math.round(16 * d); lp.rightMargin = Math.round(20 * d);
                done.setLayoutParams(lp);
            }
            // v0.39.76: the window root is emptied on every show (removeAllViews), so add the button again each time
            if (done.getParent() != this) addView(done);
            ExpandedControl.resume(sysui, out);
            removeCallbacks(doneSync);
            post(doneSync);
            removeCallbacks(cardSync);
            post(cardSync);
            overlayUntil = android.os.SystemClock.uptimeMillis() + 2000;
            getViewTreeObserver().addOnPreDrawListener(earlyOverlays);
        }

        @Override protected void onMeasure(int w, int h) {
            long t0 = android.os.SystemClock.uptimeMillis();
            super.onMeasure(w, h);
            slow("measure", t0);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            long t0 = android.os.SystemClock.uptimeMillis();
            super.onLayout(changed, l, t, r, b);
            slow("layout", t0);
        }

        private final Runnable doneSync = new DoneSync();
        private boolean wasEditing;

        /** v0.39.85 diagnostics: what the plugin's tile list holds when edit mode starts and ends, and what is on disk. */
        private void editReport(String when) {
            try {
                java.io.File f = new java.io.File(sysui.getFilesDir(), "hypercc_tiles");
                out.line("EDITSAVE " + when + ": file " + (f.exists() ? f.length() + " bytes, saved " + new java.util.Date(f.lastModified()) : "missing"));
                Object list = new Cards(sysui, out, plugin).search(new Object[] { content, view }, ".panel.main.qs.QSListController");
                if (list == null) { out.line("EDITSAVE list controller not found"); return; }
                if (when.equals("enter")) PluginPatches.dumpMembers(list.getClass(), out, "EDITSAVE class");
                for (java.lang.reflect.Field x : list.getClass().getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(x.getModifiers())) continue;
                    x.setAccessible(true);
                    Object v = x.get(list);
                    if (!(v instanceof java.util.Collection) && !(v instanceof java.util.Map)) continue;
                    Object[] items = v instanceof java.util.Map ? ((java.util.Map<?, ?>) v).keySet().toArray() : ((java.util.Collection<?>) v).toArray();
                    StringBuilder sb = new StringBuilder();
                    for (Object o : items) sb.append(' ').append(o);
                    out.line("EDITSAVE " + when + " " + x.getName() + " size=" + items.length + ":" + (sb.length() > 1500 ? sb.substring(0, 1500) : sb.toString()));
                    if (when.equals("enter") && items.length > 0 && items[0] != null) PluginPatches.dumpMembers(items[0].getClass(), out, "EDITSAVE item");
                }
            } catch (Throwable t) { out.line("EDITSAVE " + when + " FAILED: " + Stage4.chain(t)); }
        }

        private final class DoneSync implements Runnable {
            @Override public void run() {
                boolean show = editing();
                if (show != wasEditing) { wasEditing = show; editReport(show ? "enter" : "exit"); }
                if (show && done.getVisibility() != View.VISIBLE) done.bringToFront();
                done.setVisibility(show ? View.VISIBLE : View.GONE);
                postDelayed(this, 150);
            }
        }

        /** Puts the plugin's main panel back to NORMAL mode through MainPanelModeController.changeMode (names from the v0.39.77 log). */
        private void finishEdit() {
            try {
                Object controller = new Cards(sysui, out, plugin).search(new Object[] { content, view }, ".panel.main.MainPanelModeController");
                if (controller == null) { out.line("EDIT done: mode controller not found"); return; }
                for (java.lang.reflect.Method m : controller.getClass().getDeclaredMethods()) {
                    if (!m.getName().equals("changeMode$default")) continue;
                    // static: (controller, mode, level, flag, mask, null); mask 6 = use the plugin's defaults for level and flag
                    Class<?>[] p = m.getParameterTypes();
                    Object normal = null;
                    for (Object c : p[1].getEnumConstants()) if ("NORMAL".equals(((Enum<?>) c).name())) normal = c;
                    m.setAccessible(true);
                    m.invoke(null, controller, normal, 0, false, 6, null);
                    java.lang.reflect.Method mode = controller.getClass().getDeclaredMethod("getMode");
                    mode.setAccessible(true);
                    out.line("EDIT done: changeMode(NORMAL), mode=" + mode.invoke(controller));
                    return;
                }
                out.line("EDIT done: changeMode$default not found");
            } catch (Throwable t) { out.line("EDIT done FAILED: " + Stage4.chain(t)); }
        }


        /** v0.39.31: swipe up closes the panel and follows the finger. True = the touch belongs to us. */
        private boolean closeDrag(MotionEvent e) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                cTaking = false;
                cdx = e.getRawX(); cdy = e.getRawY();
                // v0.39.67: while the list can still scroll, an upward swipe scrolls it (to reach "Edit"); the bottom strip still closes
                cArmed = canCloseFrom((int) cdx, (int) cdy) && (cdy >= getHeight() * 0.86f || !listCanScroll());
                if (cvt != null) cvt.recycle();
                cvt = android.view.VelocityTracker.obtain();
                cvt.addMovement(e);
                return false;
            }
            if (cvt != null) cvt.addMovement(e);
            if (act == MotionEvent.ACTION_MOVE && cArmed && !cTaking) {
                float dy = e.getRawY() - cdy, dx = e.getRawX() - cdx;
                if (dy < -cTrig() && -dy > Math.abs(dx) * 1.2f) { // v0.39.44: was slop*2; the plugin starts its own close at about 1 slop and raced us
                    cTaking = true;
                    longPress.stop();
                    cancelProgressAnim();
                    MotionEvent c = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
                    cancelTouch(c);
                    c.recycle();
                    fingerDown = true;
                    closeMode = true;
                    Header.setClosing(true);
                    cMoves = 0;
                    closeAnimating = false; // cancelProgressAnim() above stopped a close animation that the plugin's own gesture may have started
                    closeDragging = true;
                    out.line("DRAG close started");
                    pluginDragStart();
                }
            }
            if (!cTaking) return false;
            if (act == MotionEvent.ACTION_MOVE) {
                setProgress(1f + (e.getRawY() - cdy + cTrig()) / dragH());
                pluginDragTo(progress);
                if (cMoves++ < 12) out.line("DRAG close move t=" + (e.getEventTime() - e.getDownTime()) + "ms y=" + (int) e.getRawY() + " progress=" + progress);
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                float vy = 0f;
                if (cvt != null) { cvt.computeCurrentVelocity(1000); vy = cvt.getYVelocity(); cvt.recycle(); cvt = null; }
                cTaking = false;
                closeDragging = false;
                finishCloseDrag(vy, act == MotionEvent.ACTION_CANCEL);
            }
            return true;
        }

        float pageV = 1f, pageX;

        private boolean sideTaking;

        /** v0.59.23: swipe right leaves for the notification shade. */
        private boolean sideDrag(MotionEvent e) {
            boolean take = page.panelTouch(this, e);
            if (take && !sideTaking) {
                longPress.stop();
                cArmed = false;
                MotionEvent c = MotionEvent.obtain(e);
                c.setAction(MotionEvent.ACTION_CANCEL);
                cancelTouch(c);
                c.recycle();
            }
            sideTaking = take && e.getActionMasked() != MotionEvent.ACTION_UP && e.getActionMasked() != MotionEvent.ACTION_CANCEL;
            return take;
        }

        @Override public void cancelTouch(MotionEvent cancel) {
            try { super.dispatchTouchEvent(cancel); } catch (Throwable t) { out.line("LIVE cancel FAILED: " + Stage4.chain(t)); }
        }

        @Override public void closeForActivity(String why) {
            if (!shown) return;
            out.line("LIVE hide (" + why + ")");
            if (closeAnimEnabled()) { closeTo(180, new android.view.animation.AccelerateDecelerateInterpolator(), why); return; }
            shown = false;
            call("hidePanel", false, true);
            removeNow();
        }

        @Override public boolean editing() { return Live.this.editing(); }

        @Override public void enterEdit() {
            try {
                if (editing()) return;
                // v0.39.68: opt-in only, v0.39.67 could leave the panel blank after this
                if (!flag("editpress")) { out.line("EDIT long press off (files/hypercc_editpress turns it on)"); return; }
                View b = editButton(view);
                while (b != null && !b.hasOnClickListeners()) b = b.getParent() instanceof View && b.getParent() != view ? (View) b.getParent() : null;
                if (b == null) { out.line("EDIT button not found"); return; }
                performHapticFeedback(0);
                out.line("EDIT click " + b.getClass().getSimpleName() + " -> " + b.performClick());
                h.postDelayed(new Runnable() { @Override public void run() {
                    View p = firstByName(view, "CustomizePanel");
                    out.line("EDIT after: tilesInEditMode=" + editing() + " customizePanel=" + (p == null ? "none" : p.getVisibility() + " " + p.getWidth() + "x" + p.getHeight()));
                } }, 900);
            } catch (Throwable t) { out.line("EDIT FAILED: " + Stage4.chain(t)); }
        }

        @Override public int sliderKind(View v) { return sliderBars.indexOf(findBar(v)); }

        private ExpandedMedia expanded;

        @Override public void expandMedia(View card) { openPlayer(false, card); }

        private void openPlayer(boolean dragged, View card) {
            if (expanded != null || Media.instance == null) return;
            try {
                expanded = new ExpandedMedia(getContext(), Media.instance, view, dragged, card, new Runnable() {
                    @Override public void run() { expanded = null; }
                }, new Runnable() {
                    @Override public void run() { hide("closed from the player page"); }
                });
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
                int top = getPaddingTop();
                lp.topMargin = -top;
                expanded.setPadding(0, top, 0, 0);
                setClipToPadding(false);
                addView(expanded, lp);
                if (rail != null) rail.bringToFront();
                out.line("MEDIA expanded");
            } catch (Throwable t) { expanded = null; out.line("MEDIA expand FAILED: " + Stage4.chain(t)); }
        }

        // v0.39.63: side icons (heart = panel, note = player) and a page drag that starts on the media card
        private LinearLayout rail;
        private boolean pArmed, pTaking;
        private float px, py;
        private android.view.VelocityTracker pvt;

        private final android.graphics.Paint scrim = new android.graphics.Paint();
        private int scrimAlpha;
        private View slid;

        void strip(View v) { slid = v; invalidate(); }

        /** v0.57.0: the plugin's 40 % dim starts below the padding, so paint the same dim over the notch strip. */
        void shade(float ratio) {
            int a = Math.round(102 * Math.max(0f, Math.min(1f, ratio)));
            if (a != scrimAlpha) { scrimAlpha = a; invalidate(); }
        }

        @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
            int a = scrimAlpha;
            float bottom = getPaddingTop();
            if (slid != null) {
                bottom = Math.max(0f, bottom + Math.min(0f, slid.getTranslationY()));
                a = slid.getVisibility() != View.VISIBLE ? 0 : (int) (a * slid.getAlpha());
            }
            scrim.setColor(a << 24);
            canvas.drawRect(0, 0, getWidth(), bottom, scrim);
            // v0.59.34: while swiping between pages the dim is drawn here, so it follows the finger while the plugin view fades
            android.graphics.drawable.Drawable pageDim = pageV < 1f ? view.getBackground() : null;
            if (pageDim != null) {
                pageDim.setAlpha(Math.round(255f * pageV));
                int at = canvas.save();
                canvas.translate(view.getX(), view.getY()); // the plugin view sits below the notch padding
                pageDim.draw(canvas);
                canvas.restoreToCount(at);
                pageDim.setAlpha(0);
            }
            int saved = canvas.save();
            canvas.translate(pageX, 0f); // contents only, the backdrop stays
            super.dispatchDraw(canvas);
            canvas.restoreToCount(saved);
        }

        void addRail() {
            rail = new LinearLayout(getContext());
            rail.setOrientation(LinearLayout.VERTICAL);
            float d = getResources().getDisplayMetrics().density;
            for (int i = 0; i < 2; i++) {
                final boolean music = i == 1;
                TextView t = new TextView(getContext());
                t.setText(music ? "\u266B" : "\u2665");
                t.setTextSize(18); t.setTextColor(0xFFFFFFFF); t.setGravity(Gravity.CENTER);
                t.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                    if (music) openPlayer(false, null); else if (expanded != null) expanded.close();
                } });
                rail.addView(t, new LinearLayout.LayoutParams(Math.round(36 * d), Math.round(40 * d)));
            }
            addView(rail, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
            post(new RailSync(rail));
        }

        private final class RailSync implements Runnable {
            private final LinearLayout mine;
            RailSync(LinearLayout mine) { this.mine = mine; }
            @Override public void run() {
                if (mine != rail || !mine.isAttachedToWindow()) return;
                float page = expanded == null ? 0f : expanded.position();
                float in = cascade ? unit((shownP - 0.6f) / 0.4f) : unit(progress); // appear with the items, not before them
                mine.setAlpha(in);
                mine.setVisibility(Media.instance == null || (expanded != null && expanded.popup()) || in <= 0f || editing() ? View.INVISIBLE : View.VISIBLE);
                mine.getChildAt(0).setAlpha(1f - 0.65f * Math.min(1f, page));
                mine.getChildAt(1).setAlpha(0.35f + 0.65f * Math.min(1f, page));
                mine.postOnAnimation(this);
            }
        }

        /** Upward drag on the panel: the player page follows the finger. True = the touch belongs to us. */
        private boolean pageDrag(MotionEvent e) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                px = e.getRawX(); py = e.getRawY(); pTaking = false;
                // anywhere on the panel except sliders, edit mode, a scrolling list; the bottom strip stays the close gesture
                pArmed = expanded == null && Media.instance != null && py < getHeight() * 0.86f && canCloseFrom((int) px, (int) py)
                    && (!listCanScroll() || viewAt(view, (int) px, (int) py, "MediaPlayerPanel"));
                if (pvt != null) pvt.recycle();
                pvt = android.view.VelocityTracker.obtain();
            }
            if (!pArmed && !pTaking) return false;
            if (pvt != null) pvt.addMovement(e);
            float dy = e.getRawY() - py;
            if (!pTaking && act == MotionEvent.ACTION_MOVE && dy < -cTrig() && -dy > Math.abs(e.getRawX() - px) * 1.2f) {
                longPress.stop();
                MotionEvent c = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
                cancelTouch(c);
                c.recycle();
                openPlayer(true, null);
                pTaking = expanded != null;
                pArmed = false;
            }
            if (!pTaking) return false;
            if (expanded != null) {
                if (act == MotionEvent.ACTION_MOVE) expanded.drag(-dy / expanded.travel());
                else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    pvt.computeCurrentVelocity(1000);
                    expanded.release(pvt.getYVelocity());
                }
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) pTaking = false;
            return true;
        }

        private FrameLayout connect; // the large connectivity or control panel
        private GroupCard card;
        private View cardHost;
        private ViewGroup cardParent; // whose overlay holds the card: the host itself, or its parent for a plain View
        private float gx, gy;
        private boolean gArmed;
        private final Runnable cardSync = new CardSync();

        private View best;
        private long bestArea;
        private String seen = "", lastSeen = "";

        /**
         * v0.39.81: the plugin can keep the old 2x1 view next to the new 2x2 one, so take the largest view on screen,
         * not the first. A view matches by its tile spec, or (for item views without a "state" field) by the tile's label.
         */
        private View findHost(View root) {
            best = null; bestArea = 0; seen = "";
            scanHost(root, hostLabel());
            if (!seen.equals(lastSeen)) { lastSeen = seen; out.line("GROUP candidates:" + seen); }
            return best;
        }

        private String hostLabel() {
            try {
                Object tile = GroupCard.tile(sysui, GroupCard.HOST);
                Object l = tile == null ? null : GroupCard.value(Tiles.method(tile.getClass(), "getState").invoke(tile), "label");
                if (l != null) return l.toString();
            } catch (Throwable ignored) { }
            return null;
        }

        private boolean isHost(View v, String label) {
            return GroupCard.HOST.equals(LongPress.specOf(v))
                || (v.getClass().getSimpleName().equals("CCNewTileCardView") && label != null && label.equals(firstLabel(v, 0)))
                || (v instanceof ViewGroup && v.getClass().getSimpleName().endsWith("ItemView") && hasText((ViewGroup) v, label));
        }

        /** True while the view, or something it sits in, is hidden or faded out. */
        private boolean faded(View v) {
            while (v != null) {
                if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f) return true;
                if (v == view || !(v.getParent() instanceof View)) return false;
                v = (View) v.getParent();
            }
            return false;
        }

        private void scanHost(View v, String label) {
            if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f) return;
            if (isHost(v, label)) {
                android.graphics.Rect r = new android.graphics.Rect();
                long area = v.getGlobalVisibleRect(r) ? (long) r.width() * r.height() : 0;
                seen += " " + v.getClass().getSimpleName() + " " + v.getWidth() + "x" + v.getHeight() + (area > 0 ? "" : " (hidden)");
                if (area > bestArea) { bestArea = area; best = v; }
                return;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) scanHost(g.getChildAt(i), label);
            }
        }

        private boolean hasText(ViewGroup g, String label) {
            if (label == null) return false;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c instanceof android.widget.TextView && label.contentEquals(((android.widget.TextView) c).getText())) return true;
                if (c instanceof ViewGroup && hasText((ViewGroup) c, label)) return true;
            }
            return false;
        }

        private final android.view.ViewTreeObserver.OnPreDrawListener cardFrame = new CardFrame();
        private android.view.ViewTreeObserver watched;

        /** Every frame, so the card follows the plugin view while it is dragged or animated. */
        private final class CardFrame implements android.view.ViewTreeObserver.OnPreDrawListener {
            @Override public boolean onPreDraw() {
                try { placeCard(); } catch (Throwable t) { out.line("GROUP place FAILED: " + Stage4.chain(t)); unwatchCard(); }
                return true;
            }
        }

        private void watchCard() {
            if (watched != null && watched.isAlive()) return;
            watched = getViewTreeObserver();
            watched.addOnPreDrawListener(cardFrame);
        }

        private void unwatchCard() {
            if (watched != null && watched.isAlive()) watched.removeOnPreDrawListener(cardFrame);
            watched = null;
        }

        private void placeCard() {
            if (cardHost == null || cardParent == null || card == null) return;
            boolean edit = editingThisFrame();
            int w = cardHost.getWidth(), h = cardHost.getHeight(), left = cardHost.getLeft(), top = cardHost.getTop();
            if (card.getWidth() != w || card.getHeight() != h) card.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            card.layout(left, top, left + w, top + h);
            card.setTranslationX(cardHost.getTranslationX());
            card.setTranslationY(cardHost.getTranslationY());
            // in edit mode the plugin view stays visible (remove badge, resize handle), the card is smaller and solid
            card.setSolid(edit);
            card.setScaleX(cardHost.getScaleX());
            card.setScaleY(cardHost.getScaleY());
            card.setAlpha(cardHost.getAlpha());
            card.setVisibility(cardHost.isShown() ? View.VISIBLE : View.INVISIBLE);
            cardHost.setTransitionAlpha(0f);
        }

        /**
         * v0.59.8: both overlays were attached by timers (up to 120 ms late), so a fast swipe showed the plugin's plain
         * "Airplane mode" and DND tiles for a moment. Attach them before the frame that would show those is drawn.
         */
        private long overlayUntil;
        private final android.view.ViewTreeObserver.OnPreDrawListener earlyOverlays = new EarlyOverlays();

        private final class EarlyOverlays implements android.view.ViewTreeObserver.OnPreDrawListener {
            @Override public boolean onPreDraw() {
                if (android.os.SystemClock.uptimeMillis() > overlayUntil) return true;
                long t0 = android.os.SystemClock.uptimeMillis();
                try {
                    boolean added = false;
                    if (cardHost == null) { syncCard(); added = cardHost != null; }
                    added |= PhotoStyle.early();
                    if (added && cascade && shownP < 0.999f) applyCascade(shownP); // the new overlay starts in step with the rest
                } catch (Throwable t) { out.line("GROUP early FAILED: " + Stage4.chain(t)); overlayUntil = 0; }
                slow("overlays", t0);
                return true;
            }
        }

        private final class CardSync implements Runnable {
            @Override public void run() {
                try { if (cardHost == null || !cardHost.isAttachedToWindow() || !moving() && !covered()) syncCard(); }
                catch (Throwable t) { out.line("GROUP FAILED: " + Stage4.chain(t)); return; }
                postDelayed(this, 120);
            }
        }

        private void syncCard() throws Exception {
                    View host = flag("nogroup") ? null : findHost(view);
                    // v0.59.29: a slider drag fades the tiles out. Letting go of the card then showed the plain
                    // "Airplane mode" tile while they faded back in, so keep the card on its faded host.
                    if (host != cardHost && cardHost != null && !flag("nogroup") && cardHost.isAttachedToWindow()
                            && cardHost.getParent() == cardParent && faded(cardHost) && isHost(cardHost, hostLabel())) host = cardHost;
                    if (host != cardHost) {
                        if (cardParent != null) cardParent.getOverlay().remove(card);
                        if (cardHost != null) cardHost.setTransitionAlpha(1f);
                        cardHost = host;
                        cardParent = host != null && host.getParent() instanceof ViewGroup ? (ViewGroup) host.getParent() : null;
                        if (cardParent != null) {
                            if (card == null) card = new GroupCard(sysui, out);
                            cardParent.getOverlay().add(card);
                            out.line("GROUP card on " + cardHost.getClass().getSimpleName() + " " + cardHost.getWidth() + "x" + cardHost.getHeight());
                        }
                    }
                    if (cardParent != null) {
                        watchCard();
                        placeCard();
                        card.invalidate();
                    }
        }

        private final Runnable cardDrag = new CardDrag();

        /**
         * v0.39.83: the plugin's 2x2 view (CCNewTileCardView) does not get dragged by itself in edit mode, so after a
         * still long press ask the list's own ItemTouchHelper to start the drag. The log tells whether drag is allowed.
         */
        private final class CardDrag implements Runnable {
            @Override public void run() {
                try {
                    if (!gArmed || !editing() || cardHost == null || !(cardHost.getParent() instanceof ViewGroup)) return;
                    ViewGroup list = (ViewGroup) cardHost.getParent();
                    Object adapter = list.getClass().getMethod("getAdapter").invoke(list);
                    Object holder = null;
                    for (java.lang.reflect.Method m : list.getClass().getMethods())
                        if (m.getName().equals("getChildViewHolder") && m.getParameterTypes().length == 1) holder = m.invoke(list, cardHost);
                    java.lang.reflect.Field f = adapter.getClass().getDeclaredField("itemTouchHelper");
                    f.setAccessible(true);
                    Object helper = f.get(adapter);
                    java.lang.reflect.Method start = null;
                    for (Class<?> c = helper.getClass(); c != null && start == null; c = c.getSuperclass())
                        for (java.lang.reflect.Method m : c.getDeclaredMethods())
                            if (m.getName().equals("startDrag") && m.getParameterTypes().length == 1) start = m;
                    out.line("GROUP drag start holder=" + (holder == null ? null : holder.getClass().getName()) + " startDrag=" + (start != null));
                    if (holder == null || start == null) return;
                    logDragFlags(helper, list, holder);
                    gArmed = false; // no tap on release
                    list.requestDisallowInterceptTouchEvent(false);
                    start.setAccessible(true);
                    start.invoke(helper, holder);
                    cardHost.performHapticFeedback(0 /* LONG_PRESS */);
                } catch (Throwable t) { out.line("GROUP drag FAILED: " + Stage4.chain(t)); }
            }

            private void logDragFlags(Object helper, ViewGroup list, Object holder) {
                try {
                    for (Class<?> c = helper.getClass(); c != null; c = c.getSuperclass()) {
                        for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                            if (!f.getName().equals("mCallback")) continue;
                            f.setAccessible(true);
                            Object callback = f.get(helper);
                            for (java.lang.reflect.Method m : callback.getClass().getDeclaredMethods())
                                if (m.getName().equals("getMovementFlags")) {
                                    m.setAccessible(true);
                                    out.line("GROUP drag flags=0x" + Integer.toHexString((Integer) m.invoke(callback, list, holder)));
                                }
                            return;
                        }
                    }
                } catch (Throwable t) { out.line("GROUP drag flags unknown: " + Stage4.chain(t)); }
            }
        }

        /** A tap on the card: a circle toggles its tile, the rest opens the large panel (in edit mode: the chooser). */
        private boolean cardTap(MotionEvent e) {
            int act = e.getActionMasked();
            if (cardHost == null || !cardHost.isShown()) return false;
            int[] at = new int[2];
            cardHost.getLocationOnScreen(at);
            float x = e.getRawX() - at[0], y = e.getRawY() - at[1];
            if (act == MotionEvent.ACTION_DOWN) {
                gx = e.getRawX(); gy = e.getRawY();
                float m = editing() ? 0.2f : 0f;
                gArmed = x >= cardHost.getWidth() * m && x < cardHost.getWidth() * (1 - m) && y >= cardHost.getHeight() * m && y < cardHost.getHeight() * (1 - m);
                removeCallbacks(cardDrag);
                if (gArmed && editing() && cardHost.getClass().getSimpleName().equals("CCNewTileCardView")) postDelayed(cardDrag, 300);
                return false;
            }
            if (act == MotionEvent.ACTION_MOVE && Math.hypot(e.getRawX() - gx, e.getRawY() - gy) > slop) { gArmed = false; removeCallbacks(cardDrag); }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL || act == MotionEvent.ACTION_POINTER_DOWN) removeCallbacks(cardDrag);
            if (act != MotionEvent.ACTION_UP || !gArmed || e.getEventTime() - e.getDownTime() > 350) return false;
            gArmed = false;
            longPress.stop();
            MotionEvent c = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
            cancelTouch(c);
            c.recycle();
            fingerDown = false;
            int i = editing() ? -1 : card.hit(x, y);
            if (i >= 0) card.click(i); else expandConnect();
            return true;
        }

        @Override public boolean expandControl(int kind) {
            if (flag("nocontrol")) return false;
            try {
                closeConnect();
                connect = new ExpandedControl(sysui, out, new ControlListener(), workHandler(), kind);
                addView(connect, new FrameLayout.LayoutParams(-1, -1));
                out.line("CONTROL opened " + kind);
                return true;
            } catch (Throwable t) { out.line("CONTROL FAILED: " + Stage4.chain(t)); return false; }
        }

        private final class ControlListener implements ExpandedControl.Listener {
            @Override public float brightness() {
                brightnessRange();
                int cur = android.provider.Settings.System.getInt(sysui.getContentResolver(), android.provider.Settings.System.SCREEN_BRIGHTNESS, brMin);
                return linearToGamma(cur, brMin, brMax) / (float) GAMMA_MAX;
            }
            @Override public void setBrightness(float value) { applySlider(0, Math.round(value * GAMMA_MAX), GAMMA_MAX); }
            @Override public void openSettings(String action) {
                try {
                    sysui.startActivity(new android.content.Intent(action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    closeForActivity("focus settings");
                } catch (Throwable t) { out.line("CONTROL settings FAILED: " + Stage4.chain(t)); }
            }
            @Override public void closed() { closeConnect(); }
        }

        @Override public boolean expandConnect() {
            if (flag("noconnect")) return false;
            try {
                closeConnect();
                ExpandedConnect panel = new ExpandedConnect(sysui, out, new ConnectListener(), editing());
                if (panel.empty()) return false;
                connect = panel;
                addView(panel, new FrameLayout.LayoutParams(-1, -1));
                out.line("CONNECT opened");
                return true;
            } catch (Throwable t) { out.line("CONNECT FAILED: " + Stage4.chain(t)); return false; }
        }

        void closeConnect() { closeConnect(false); }

        /** now = false: the panel fades and shrinks away before it is removed. */
        private void closeConnect(boolean now) {
            if (connect == null) return;
            final FrameLayout old = connect;
            connect = null;
            if (now || !old.isAttachedToWindow()) removeView(old);
            else {
                View column = old.getChildCount() > 0 ? old.getChildAt(0) : null;
                if (column != null) column.animate().scaleX(0.88f).scaleY(0.88f).setDuration(170)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
                old.animate().alpha(0f).setDuration(170).withEndAction(new Runnable() { @Override public void run() { removeView(old); } });
            }
            if (card != null) card.reload();
        }

        private final class ConnectListener implements ExpandedConnect.Listener {
            @Override public void openSettings(String spec) {
                closeConnect();
                try { longPress.longClickTile(spec); } catch (Exception e) { out.line("CONNECT settings FAILED: " + Stage4.chain(e)); }
            }
            @Override public void closed() { closeConnect(); }
        }

        /** Remove the large player at once (the panel window is going away). */
        void dropExpanded() { closeConnect(true); if (expanded != null) expanded.remove(); }

        @Override protected void onDetachedFromWindow() {
            longPress.stop();
            removeCallbacks(doneSync);
            removeCallbacks(cardSync);
            getViewTreeObserver().removeOnPreDrawListener(earlyOverlays);
            unwatchCard();
            if (cardHost != null) { cardHost.setTransitionAlpha(1f); if (cardParent != null) cardParent.getOverlay().remove(card); cardHost = null; cardParent = null; }
            super.onDetachedFromWindow();
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            boolean r = false;
            int act = e.getActionMasked();
            if (connect != null) { // the connectivity panel owns every touch
                fingerDown = act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL;
                try { super.dispatchTouchEvent(e); } catch (Throwable t) { out.line("CONNECT touch FAILED: " + Stage4.chain(t)); }
                return true;
            }
            try { if (cardTap(e)) return true; } catch (Throwable t) { out.line("GROUP touch FAILED: " + Stage4.chain(t)); }
            try { if (pageDrag(e)) return true; } catch (Throwable t) { pTaking = false; out.line("PAGE drag FAILED: " + Stage4.chain(t)); }
            if (expanded != null) { // the large player owns every touch: no close drag, long press or plugin fallback
                fingerDown = act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL;
                try { super.dispatchTouchEvent(e); } catch (Throwable t) { out.line("MEDIA expanded touch FAILED: " + Stage4.chain(t)); }
                return true;
            }
            try { noteSliderTouch(e); } catch (Throwable ignored) { }
            if (act == MotionEvent.ACTION_DOWN) { fingerDown = true; userTouched = true; }
            else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) fingerDown = false;
            try { if (page != null && expanded == null && sideDrag(e)) return true; } catch (Throwable t) { out.line("PAGE touch FAILED: " + Stage4.chain(t)); }
            try { if (closeDrag(e)) return true; } catch (Throwable t) { cTaking = false; out.line("DRAG close FAILED: " + Stage4.chain(t)); }
            try { if (longPress.onTouch(e)) return true; } catch (Throwable t) { out.line("LONGPRESS touch FAILED: " + Stage4.chain(t)); }
            try { r = super.dispatchTouchEvent(e); } catch (Throwable t) { out.line("LIVE touch dispatch FAILED: " + Stage4.chain(t)); }
            try {
                if (act == MotionEvent.ACTION_DOWN) fallbackActive = false;
                if (touchLogged < 14) {
                    touchLogged++;
                    out.line("LIVE touch act=" + act + " x=" + (int) e.getRawX() + " y=" + (int) e.getRawY() + " handled=" + r + " state=" + state());
                }
                if (!r && !flag("nofallback")) {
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
                if (e.getAction() == KeyEvent.ACTION_UP) { if (connect != null) closeConnect(); else if (expanded != null) expanded.close(); else hide("back key"); }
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
            logListItems(g);
            v.requestLayout();
        }
        for (int i = 0; i < g.getChildCount(); i++) logLists(g.getChildAt(i));
    }

    /** v0.39.59: which controllers/tiles does the panel really show? One line per child: class, size, visibility, first text or description. */
    private int listItemsLogged;
    private void logListItems(ViewGroup list) {
        if (listItemsLogged >= 3) return; // only the first three lists/opens, the log stays small
        listItemsLogged++;
        int n = Math.min(list.getChildCount(), 40);
        for (int i = 0; i < n; i++) {
            View c = list.getChildAt(i);
            String label = firstLabel(c, 0);
            out.line("LIVE item " + i + " " + c.getClass().getName() + " " + c.getWidth() + "x" + c.getHeight()
                + " vis=" + c.getVisibility() + (label.length() > 0 ? " label=\"" + label + "\"" : ""));
        }
    }

    private static String firstLabel(View v, int depth) {
        if (depth > 6) return "";
        if (v instanceof android.widget.TextView) {
            CharSequence t = ((android.widget.TextView) v).getText();
            if (t != null && t.length() > 0) return t.toString().replace('\n', ' ');
        }
        CharSequence d = v.getContentDescription();
        if (d != null && d.length() > 0) return d.toString().replace('\n', ' ');
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                String r = firstLabel(g.getChildAt(i), depth + 1);
                if (r.length() > 0) return r;
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ v0.39.12: brightness and volume sliders

    private final java.util.ArrayList<android.widget.ProgressBar> sliderBars = new java.util.ArrayList<android.widget.ProgressBar>();
    private boolean slidersWired;
    private int wireTries;
    private int applyLogged;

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

    /** v0.39.57: the plugin may inflate new slider views on a later open; the bars we wired are then detached or no longer the ones in the tree. */
    private int staleTick;
    private boolean slidersStale() {
        if (sliderBars.size() < 2) return true;
        for (int i = 0; i < 2; i++) if (!sliderBars.get(i).isAttachedToWindow()) return true;
        if (++staleTick % 5 != 0) return false;
        java.util.ArrayList<android.widget.ProgressBar> now = new java.util.ArrayList<android.widget.ProgressBar>();
        collectSliders(view, now);
        return now.size() >= 2 && (now.get(0) != sliderBars.get(0) || now.get(1) != sliderBars.get(1));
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
            seen[i] = pb.getProgress();
            out.line("SLIDERS bar " + i + " " + pb.getClass().getName() + " progress=" + pb.getProgress() + "/" + pb.getMax() + " (watched, listener untouched)");
        }
        for (int i = 0; i < 2; i++) {
            android.widget.ProgressBar pb = sliderBars.get(i);
            boolean inner = clipChild(pb, "toggle_slider_inner") != null;
            boolean fill = clipChild(pb, "progress") != null;
            out.line("SLIDERS clip bar " + i + " inner=" + inner + " fill=" + fill);
            showTrack(pb);
            updateFill(pb);
        }
        slidersWired = true;
        syncSliders();
    }

    // v0.39.16: toggle_slider_item_view.xml sets android:clipToOutline="true" on toggle_slider_inner and on the white "progress" view.
    // Android 10 does not read that attribute from XML (added in API 31), so the fill was always drawn at full height. Set it from code.
    private static View clipChild(View bar, String name) {
        if (!(bar.getParent() instanceof ViewGroup)) return null;
        ViewGroup box = (ViewGroup) bar.getParent();
        View found = null;
        if (name.equals("toggle_slider_inner")) found = box;
        else for (int i = 0; i < box.getChildCount(); i++) {
            View c = box.getChildAt(i);
            try { if (c.getId() != View.NO_ID && name.equals(c.getResources().getResourceEntryName(c.getId()))) found = c; }
            catch (android.content.res.Resources.NotFoundException ignored) { }
        }
        if (found != null && (name.equals("progress") || name.equals("toggle_slider_inner"))) found.setClipToOutline(true);
        return found;
    }

    /** Redraws the clip. An empty outline does not clip at all, so progress 0 needs empty clip bounds instead. */
    private void updateFill(android.widget.ProgressBar bar) {
        boolean sun = !sliderBars.isEmpty() && sliderBars.get(0) == bar;
        View fill = clipChild(bar, "progress");
        if (fill == null) return;
        fill.setClipBounds(bar.getProgress() <= 0 ? new android.graphics.Rect() : null);
        fill.invalidateOutline();
        // v0.58.0: coloured like the reference (orange sun, blue speaker); readable on both the track and the white fill.
        View icon = clipChild(bar, "icon");
        if (icon instanceof android.widget.ImageView) ((android.widget.ImageView) icon).setColorFilter(sun ? 0xFFFF9F0A : 0xFF2B7BFF);
    }

    /** progress_bg is 40% black, made to sit on the blurred backdrop that Android 10 lacks: invisible over dark content. */
    private static void showTrack(android.widget.ProgressBar bar) {
        View track = clipChild(bar, "progress_bg");
        if (track != null && track.getBackground() instanceof android.graphics.drawable.GradientDrawable) {
            // Recolour in place: the fill's outline reads the corner radius from this drawable.
            ((android.graphics.drawable.GradientDrawable) track.getBackground().mutate()).setColor(0x40FFFFFF);
        }
    }

    // v0.39.14: v0.39.12/13 replaced the SeekBar's OnSeekBarChangeListener. VerticalSeekBar$1 (the listener it installs itself) forwards to
    // whatever listener was set last, i.e. to our wrapper, which called VerticalSeekBar$1 again: endless recursion, StackOverflowError on every
    // change and a 3 s main-thread stall (MAINWATCH in the v0.39.13 log). The plugin's listener is no longer touched at all: we only compare
    // getProgress() with the last value we saw; a difference that we did not cause ourselves is a user change.
    private final int[] seen = { -1, -1 };
    /** v0.59.3: last time a finger that went down on a slider was moving or lifted. */
    private boolean sliderFinger;
    private long sliderTouchMs;

    private void noteSliderTouch(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) sliderFinger = viewAt(view, (int) e.getRawX(), (int) e.getRawY(), "ToggleSliderView");
        if (sliderFinger) sliderTouchMs = android.os.SystemClock.uptimeMillis();
    }
    private final int[] rawLogged = new int[2]; // v0.39.59: log the first 40 raw changes per bar to see whether the jumps come from the bar or from our writes
    private int syncTick;

    private void pollUser() {
        if (sliderBars.size() < 2) return;
        for (int i = 0; i < 2; i++) {
            android.widget.ProgressBar pb = sliderBars.get(i);
            int p = pb.getProgress();
            if (p != seen[i]) {
                if (rawLogged[i]++ < 40) out.line("SLIDERS raw bar " + i + " " + seen[i] + " -> " + p + "/" + pb.getMax() + " pressed=" + pb.isPressed()
                    + " t=" + (System.currentTimeMillis() % 100000));
                seen[i] = p;
                updateFill(pb);
                // v0.39.x applied every change, but the plugin also resets its bars by itself when the panel opens (log: 2000 -> 1000
                // pressed=false, then media volume -> 1). Only a change made by a finger goes to the system; otherwise restore the bar.
                if (pb.isPressed() || android.os.SystemClock.uptimeMillis() - sliderTouchMs < 800) applySlider(i, p, pb.getMax());
                else { lastUserMs = 0; syncSliders(); }
            }
        }
    }

    // v0.39.12b: the first build wrote Settings/AudioManager from the main thread on every onProgressChanged and SystemUI hit an ANR
    // ("System UI isn't responding") after a few drags. Writes now go through one worker thread, coalesced (latest value wins, 80 ms).
    private android.os.Handler workH;
    private final int[] pend = { -1, -1 };
    private final int[] lastWritten = { -1, -1 };
    private boolean flushPosted;
    private int musicMax = -1;
    private volatile long lastUserMs;
    private final int[] writeLogged = new int[2];

    private android.os.Handler workHandler() {
        if (workH == null) {
            android.os.HandlerThread ht = new android.os.HandlerThread("hypercc-slider");
            ht.start();
            workH = new android.os.Handler(ht.getLooper());
        }
        return workH;
    }

    private int musicMax() {
        if (musicMax <= 0) {
            try {
                android.media.AudioManager am = (android.media.AudioManager) sysui.getSystemService(Context.AUDIO_SERVICE);
                musicMax = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            } catch (Throwable t) { musicMax = 15; }
        }
        return musicMax;
    }

    // v0.39.33: the panel slider was full while the system slider was half. Two causes: (1) the code assumed Settings.System.SCREEN_BRIGHTNESS
    // is 0..255, but MIUI uses a wider range (PowerManager's min/max setting); (2) the system slider (SystemUI BrightnessController) is not linear,
    // it maps through BrightnessUtils' gamma curve (0..1024). Both are copied here so the panel and the system show the same position.
    private int brMin = -1, brMax = -1;
    private int brLogged;

    private void brightnessRange() {
        if (brMax > 0) return;
        int mn = 1, mx = 255;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) sysui.getSystemService(Context.POWER_SERVICE);
            Object a = android.os.PowerManager.class.getMethod("getMinimumScreenBrightnessSetting").invoke(pm);
            Object b = android.os.PowerManager.class.getMethod("getMaximumScreenBrightnessSetting").invoke(pm);
            int a1 = ((Integer) a).intValue(), b1 = ((Integer) b).intValue();
            if (b1 > a1 && a1 >= 0) { mn = a1; mx = b1; }
            out.line("SLIDERS brightness range from PowerManager " + mn + ".." + mx);
        } catch (Throwable t) {
            out.line("SLIDERS brightness range FAILED, assuming 1..255: " + Stage4.chain(t));
        }
        brMin = mn;
        brMax = mx;
    }

    private static final int GAMMA_MAX = 1024;
    private static final float G_R = 0.5f, G_A = 0.17883277f, G_B = 0.28466892f, G_C = 0.55991073f;

    /** Same as com.android.settingslib.display.BrightnessUtils.convertLinearToGamma. Returns 0..1024. */
    private static int linearToGamma(int val, int min, int max) {
        float n = (max > min ? (val - min) / (float) (max - min) : 0f);
        n = Math.max(0f, Math.min(1f, n)) * 12f;
        float ret = n <= 1f ? (float) Math.sqrt(n) * G_R : G_A * (float) Math.log(n - G_B) + G_C;
        return Math.max(0, Math.min(GAMMA_MAX, Math.round(ret * GAMMA_MAX)));
    }

    /** Same as BrightnessUtils.convertGammaToLinear. val is 0..1024. */
    private static int gammaToLinear(int val, int min, int max) {
        float n = Math.max(0f, Math.min(1f, val / (float) GAMMA_MAX));
        float ret = n <= G_R ? (n / G_R) * (n / G_R) : (float) Math.exp((n - G_C) / G_A) + G_B;
        ret = Math.max(0f, Math.min(12f, ret));
        return Math.round(min + (max - min) * (ret / 12f));
    }

    /** Main thread: only computes the target value and schedules the write. */
    private void applySlider(int kind, int p, int max) {
        if (max <= 0) return;
        brightnessRange();
        int v = kind == 0 ? Math.max(brMin, Math.min(brMax, gammaToLinear(Math.round(p * (float) GAMMA_MAX / max), brMin, brMax)))
                          : Math.max(0, Math.min(musicMax(), Math.round(p * (float) musicMax() / max)));
        lastUserMs = System.currentTimeMillis();
        synchronized (pend) {
            pend[kind] = v;
            if (flushPosted) return;
            flushPosted = true;
        }
        workHandler().postDelayed(new Flush(), 80);
    }

    /** Worker thread: writes the latest pending brightness / media volume. */
    private final class Flush implements Runnable {
        @Override public void run() {
            int b, m;
            synchronized (pend) { b = pend[0]; m = pend[1]; pend[0] = -1; pend[1] = -1; flushPosted = false; }
            if (b >= 0 && b != lastWritten[0]) {
                try {
                    android.provider.Settings.System.putInt(sysui.getContentResolver(), android.provider.Settings.System.SCREEN_BRIGHTNESS, b);
                    lastWritten[0] = b;
                    if (writeLogged[0]++ < 12) out.line("SLIDERS brightness -> " + b + "/" + brMax + " (worker)");
                } catch (Throwable t) { if (writeLogged[0]++ < 12) out.line("SLIDERS brightness FAILED: " + Stage4.chain(t)); }
            }
            if (m >= 0 && m != lastWritten[1]) {
                try {
                    android.media.AudioManager am = (android.media.AudioManager) sysui.getSystemService(Context.AUDIO_SERVICE);
                    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, m, 0);
                    lastWritten[1] = m;
                    if (writeLogged[1]++ < 12) out.line("SLIDERS media volume -> " + m + "/" + musicMax() + " (worker)");
                } catch (Throwable t) { if (writeLogged[1]++ < 12) out.line("SLIDERS volume FAILED: " + Stage4.chain(t)); }
            }
        }
    }

    // v0.39.12b: if SystemUI's main thread stalls for more than 2.5 s, log its stack (max 6 dumps) so an ANR explains itself.
    private volatile long mainAck = System.currentTimeMillis();

    private final class Ack implements Runnable {
        @Override public void run() { mainAck = System.currentTimeMillis(); }
    }

    private final class MainWatch implements Runnable {
        @Override public void run() {
            Ack ack = new Ack();
            int dumps = 0;
            long lastDump = 0;
            while (dumps < 6) {
                h.post(ack);
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                long now = System.currentTimeMillis();
                long late = now - mainAck;
                if (late > 2500 && now - lastDump > 2500) {
                    dumps++;
                    lastDump = now;
                    out.line("MAINWATCH main thread stuck for " + late + " ms (shown=" + shown + ")");
                    StackTraceElement[] st = Looper.getMainLooper().getThread().getStackTrace();
                    for (int i = 0; i < st.length && i < 24; i++) out.line("  main stack: " + st[i]);
                }
            }
        }
    }

    private void syncSliders() {
        if (sliderBars.size() < 2 || System.currentTimeMillis() - lastUserMs < 1500) return;
        try {
            android.widget.ProgressBar b = sliderBars.get(0);
            updateFill(b);
            updateFill(sliderBars.get(1));
            brightnessRange();
            int cur = android.provider.Settings.System.getInt(sysui.getContentResolver(), android.provider.Settings.System.SCREEN_BRIGHTNESS, brMin);
            if (cur > brMax) {
                // The reported range was too small: widen it to the next 2^n-1 so the slider cannot pin at full.
                int w = brMax;
                while (w < cur) w = w * 2 + 1;
                out.line("SLIDERS brightness value " + cur + " above max " + brMax + ", widening to " + w);
                brMax = w;
            }
            int gamma = linearToGamma(cur, brMin, brMax);
            int p = Math.round(gamma * (float) b.getMax() / GAMMA_MAX);
            if (brLogged < 6 && (b.getProgress() != p)) {
                brLogged++;
                out.line("SLIDERS brightness sync setting=" + cur + " range=" + brMin + ".." + brMax + " gamma=" + gamma + "/1024 -> bar " + p + "/" + b.getMax() + " (was " + b.getProgress() + ")");
            }
            if (!b.isPressed() && b.getProgress() != p) { b.setProgress(p); seen[0] = b.getProgress(); updateFill(b); }
            android.widget.ProgressBar vb = sliderBars.get(1);
            android.media.AudioManager am = (android.media.AudioManager) sysui.getSystemService(Context.AUDIO_SERVICE);
            int sm = musicMax();
            if (sm > 0) {
                int vp = Math.round(am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * (float) vb.getMax() / sm);
                if (!vb.isPressed() && vb.getProgress() != vp) { vb.setProgress(vp); seen[1] = vb.getProgress(); updateFill(vb); }
            }
        } catch (Throwable t) { if (applyLogged++ < 6) out.line("SLIDERS sync FAILED: " + Stage4.chain(t)); }
    }

    private static final class RoundOutline extends android.view.ViewOutlineProvider {
        private final float radius;
        RoundOutline(float radius) { this.radius = radius; }
        @Override public void getOutline(View x, android.graphics.Outline o) {
            // v0.39.95: radius < 0 = capsule, fully round ends like the reference
            o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), radius < 0 ? Math.min(x.getWidth(), x.getHeight()) / 2f : radius);
        }
    }

    /** v0.39.7: the slider backgrounds draw square corners on Android 10; clip them like the media card. */
    private static int roundSliders(View v) {
        // sliders and the wide DND card
        if (v.getClass().getSimpleName().equals("ToggleSliderView") || v.getClass().getSimpleName().equals("QSCardItemView")) {
            final float radius = -1f;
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
