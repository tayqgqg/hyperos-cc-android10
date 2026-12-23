package id.hyperoscc.probe;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import java.util.List;

/**
 * v0.39.22: long press for tiles, cards and sliders.
 * The plugin's own GestureDetector calls View.hasOnLongClickListeners(), which Android 10 does not have. We fire slightly earlier than it,
 * cancel the touch for the plugin views (which also cancels that detector) and call performLongClick() or open Settings ourselves.
 */
final class LongPress implements Runnable {
    interface Owner {
        boolean editing();
        /** v0.39.79: show the large connectivity panel; false = not available, do the normal long press. */
        boolean expandConnect();
        /** v0.39.86: large brightness / volume / focus panel; false = not available. */
        boolean expandControl(int kind);
        /** Sends ACTION_CANCEL to the panel's children. */
        void cancelTouch(MotionEvent cancel);
        /** Close the panel without animation, something else is now in front. */
        void closeForActivity(String why);
        /** 0 brightness, 1 volume, -1 unknown. */
        int sliderKind(View sliderView);
        /** v0.39.60: grow the media card into the large player. */
        void expandMedia(View card);
        /** v0.39.66: long press on empty space = the plugin's edit mode. */
        void enterEdit();
    }

    private final Context sysui;
    private final Handler h;
    private final Contract.Sink out;
    private final Owner owner;
    private final View root;
    private final int slop;
    private float downX, downY;
    private View target;
    private boolean consuming;
    private boolean emptyDown; // nothing long-pressable under the finger
    private boolean mediaDown; // v0.39.30: the touch started on the media card
    private boolean focusDown; // v0.59.16: the touch started on the Fokus capsule and is still a tap

    LongPress(Context sysui, Handler h, Contract.Sink out, Owner owner, View root) {
        this.sysui = sysui; this.h = h; this.out = out; this.owner = owner; this.root = root;
        this.slop = ViewConfiguration.get(sysui).getScaledTouchSlop();
    }

    /** True if the event belongs to a gesture we already took over and must not reach the plugin. */
    boolean onTouch(MotionEvent e) {
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            consuming = false;
            h.removeCallbacks(this);
            downX = e.getRawX(); downY = e.getRawY();
            target = find(root, (int) downX, (int) downY);
            mediaDown = target != null && target.getClass().getSimpleName().equals("MediaPlayerPanel");
            focusDown = false;
            for (View v = target; v != null && !focusDown; v = v.getParent() instanceof View ? (View) v.getParent() : null) focusDown = PhotoStyle.over(v) != null;
            emptyDown = target == null || target.getClass().getSimpleName().contains("RecyclerView");
            if (target != null || emptyDown) h.postDelayed(this, Math.max(200, ViewConfiguration.getLongPressTimeout() - 60));
            return false;
        }
        if (consuming) return true;
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL || act == MotionEvent.ACTION_POINTER_DOWN
                || (act == MotionEvent.ACTION_MOVE && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > slop)) {
            h.removeCallbacks(this);
            if (act != MotionEvent.ACTION_UP) focusDown = false;
        }
        // v0.59.16: a tap on the Fokus capsule opens the same panel as a long press
        if (act == MotionEvent.ACTION_UP && focusDown) {
            focusDown = false;
            if (!owner.editing() && owner.expandControl(ExpandedControl.FOCUS)) {
                MotionEvent c = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
                owner.cancelTouch(c);
                c.recycle();
                return true;
            }
        }
        if (act == MotionEvent.ACTION_MOVE && mediaDown && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > slop) mediaDown = false;
        if (act == MotionEvent.ACTION_CANCEL || act == MotionEvent.ACTION_POINTER_DOWN) mediaDown = false;
        if (act == MotionEvent.ACTION_UP && mediaDown) {
            // v0.39.30: a short tap on the media card. The plugin opened the stock music app for it and never called our adapter:
            // handle it ourselves (button under the finger, or open the playing app) and cancel the touch for the plugin.
            mediaDown = false;
            View t = target;
            if (t != null && t.isAttachedToWindow() && Media.instance != null) {
                if (!Media.tap(t, e.getRawX(), e.getRawY())) owner.expandMedia(t);
                MotionEvent c = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
                owner.cancelTouch(c);
                c.recycle();
                return true;
            }
        }
        return false;
    }

    void stop() { h.removeCallbacks(this); }

    @Override public void run() {
        View v = target;
        if (emptyDown) {
            consuming = true;
            MotionEvent c = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
            owner.cancelTouch(c);
            c.recycle();
            owner.enterEdit();
            return;
        }
        if (v == null || !v.isAttachedToWindow()) return;
        try {
            if (inEditMode(v) || owner.editing()) return; // long press drags the tile there
            consuming = true;
            MotionEvent c = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0, 0, 0);
            owner.cancelTouch(c);
            c.recycle();
            v.performHapticFeedback(0 /* LONG_PRESS */);
            String name = v.getClass().getSimpleName();
            if (name.equals("ToggleSliderView")) {
                int kind = owner.sliderKind(v);
                if (kind < 0 || !owner.expandControl(kind)) openSlider(kind);
                return;
            }
            if (name.equals("MediaPlayerPanel")) { if (Media.instance != null) owner.expandMedia(v); return; }
            String spec = specOf(v);
            if (spec != null) {
                if (GroupCard.HOST.equals(spec) && owner.expandConnect()) return;
                if ("quietmode".equals(spec) && owner.expandControl(ExpandedControl.FOCUS)) return;
                longClickTile(spec); return;
            }
            String before = topActivity();
            boolean handled = v.performLongClick();
            out.line("LONGPRESS " + name + " \"" + v.getContentDescription() + "\" handled=" + handled);
            h.postDelayed(new CloseIfLaunched(before), 700);
        } catch (Throwable t) { out.line("LONGPRESS FAILED: " + Stage4.chain(t)); }
    }

    /** Tile and card views keep the last QSTile.State in a field "state"; its spec names the tile. */
    /** v0.59.12: "state" field per view class. Looking it up threw several NoSuchFieldExceptions for every view, many times a second. */
    private static final java.util.HashMap<Class<?>, java.lang.reflect.Field> STATE = new java.util.HashMap<Class<?>, java.lang.reflect.Field>();

    static String specOf(View v) {
        Class<?> type = v.getClass();
        if (!STATE.containsKey(type)) {
            java.lang.reflect.Field found = null;
            for (Class<?> c = type; c != null && c != View.class && found == null; c = c.getSuperclass()) {
                try { found = c.getDeclaredField("state"); found.setAccessible(true); }
                catch (NoSuchFieldException ignored) { }
                catch (Throwable t) { break; }
            }
            STATE.put(type, found);
        }
        java.lang.reflect.Field f = STATE.get(type);
        if (f == null) return null;
        try {
            Object state = f.get(v);
            Object spec = state == null ? null : state.getClass().getField("spec").get(state);
            return spec == null ? null : spec.toString();
        } catch (Throwable t) { return null; }
    }

    /**
     * The plugin's own long click throws LinkageError on this device (v0.39.22 log), so ask SystemUI's tile instead.
     */
    void longClickTile(String spec) throws Exception {
        Object tile = Tiles.map(Tiles.realHost(sysui)).get(spec);
        if (tile == null) tile = Cards.REAL.get(spec);
        if (tile == null) { out.line("LONGPRESS no SystemUI tile for " + spec); return; }
        String before = topActivity();
        Tiles.method(tile.getClass(), "longClick").invoke(tile);
        out.line("LONGPRESS tile " + spec);
        h.postDelayed(new OpenIfNothing(tile, before), 700);
    }

    /** longClick() only dismisses the stock shade: if no activity appeared, start the tile's own long click intent. */
    private final class OpenIfNothing implements Runnable {
        private final Object tile;
        private final String before;
        OpenIfNothing(Object tile, String before) { this.tile = tile; this.before = before; }
        @Override public void run() {
            try {
                String now = topActivity();
                if (now != null && !now.equals(before)) { owner.closeForActivity("long press opened " + now); return; }
                Intent i = (Intent) Tiles.method(tile.getClass(), "getLongClickIntent").invoke(tile);
                if (i == null) { out.line("LONGPRESS tile has no settings page"); return; }
                sysui.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                owner.closeForActivity("long press intent " + i.getAction());
            } catch (Throwable t) { out.line("LONGPRESS intent FAILED: " + Stage4.chain(t)); }
        }
    }

    /** The tile opens Settings behind our status bar window: close the panel when the top activity changed. */
    private final class CloseIfLaunched implements Runnable {
        private final String before;
        CloseIfLaunched(String before) { this.before = before; }
        @Override public void run() {
            String now = topActivity();
            out.line("LONGPRESS top " + before + " -> " + now);
            if (now != null && !now.equals(before)) owner.closeForActivity("long press opened " + now);
        }
    }

    private String topActivity() {
        try {
            Object am = sysui.getSystemService(Context.ACTIVITY_SERVICE);
            List<?> tasks = (List<?>) am.getClass().getMethod("getRunningTasks", int.class).invoke(am, 1);
            if (tasks == null || tasks.isEmpty()) return null;
            Object info = tasks.get(0);
            return String.valueOf(info.getClass().getField("topActivity").get(info));
        } catch (Throwable t) { return null; }
    }

    private void openSlider(int kind) {
        String[] actions = kind == 1
                ? new String[] { "android.settings.panel.action.VOLUME", "android.settings.SOUND_SETTINGS" }
                : kind == 0 ? new String[] { "android.settings.DISPLAY_SETTINGS" } : new String[0];
        for (String a : actions) {
            try {
                sysui.startActivity(new Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                out.line("LONGPRESS slider " + kind + " -> " + a);
                owner.closeForActivity("slider long press");
                return;
            } catch (Throwable t) { out.line("LONGPRESS " + a + " FAILED: " + t); }
        }
    }

    /** v0.39.76: the first visible view in EDIT mode. Wide tiles and recycled views may not carry the mode themselves. */
    static View findEditing(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (inEditMode(v)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View r = findEditing(g.getChildAt(i)); if (r != null) return r; }
        }
        return null;
    }

    /** "mode" field per view class (null = none). Cached: the edit check runs every frame. */
    private static final java.util.HashMap<Class<?>, java.lang.reflect.Field> MODE = new java.util.HashMap<Class<?>, java.lang.reflect.Field>();

    static boolean inEditMode(View v) {
        Class<?> type = v.getClass();
        if (!MODE.containsKey(type)) {
            java.lang.reflect.Field found = null;
            for (Class<?> c = type; c != null && c != View.class && found == null; c = c.getSuperclass()) {
                try { found = c.getDeclaredField("mode"); found.setAccessible(true); }
                catch (NoSuchFieldException ignored) { }
                catch (Throwable t) { break; }
            }
            MODE.put(type, found);
        }
        java.lang.reflect.Field f = MODE.get(type);
        try { return f != null && "EDIT".equals(String.valueOf(f.get(v))); }
        catch (Throwable t) { return false; }
    }

    /** Deepest visible view under the finger that can be long pressed; the front-most child wins. */
    private static View find(View v, int x, int y) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() == 0f) return null;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        if (x < at[0] || y < at[1] || x >= at[0] + v.getWidth() || y >= at[1] + v.getHeight()) return null;
        if (v.getClass().getSimpleName().equals("ToggleSliderView")) return v;
        if (v.getClass().getSimpleName().equals("MediaPlayerPanel")) return v; // v0.39.28: long press on the media card
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View r = find(g.getChildAt(i), x, y);
                if (r != null) return r;
            }
        }
        return v.isLongClickable() ? v : null;
    }
}
