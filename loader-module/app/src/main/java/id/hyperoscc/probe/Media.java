package id.hyperoscc.probe;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * v0.39.27: the media card always said "Not playing". The plugin's MediaPlayerController gets its data from a
 * MediaPlayerAdapter that the host is supposed to supply (the plugin only ships a MiPlay one). This class is that adapter:
 * it follows the active MediaSession (YT Music, Spotify, ...) and feeds title, artist, cover and the play/pause icon into
 * the controller's MediaInfoListener. The buttons (play/pause, previous, next, tap on the card) go to the session.
 * Disable with files/hypercc_nomedia.
 *
 * v0.39.30: the plugin never called the adapter for button or card taps (no "MEDIA call" lines in the v0.39.29 log) and opened the stock
 * music app instead. Taps on the card are now caught by LongPress before the plugin sees them and handled in tap(): the button under the
 * finger is found by its icon resource, its id / content description, or its position, and the playing session is controlled directly.
 */
final class Media {
    private static final String PKG = "miui.systemui.controlcenter.media.";

    private final Context sysui;
    private final Contract.Sink out;
    private final ClassLoader plugin;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object content;
    private final View view;
    private final Runnable onLaunch;
    static volatile Media instance;
    private long lastButton;
    private int callLogged;
    private final Runnable launchApp = new Runnable() { @Override public void run() { openApp(); } };

    private Object controller;
    private Object listener;          // MediaPlayerAdapter.MediaInfoListener of the plugin's controller
    private Object adapter;           // our proxy
    private MediaSessionManager msm;
    private MediaController current;
    private boolean attached;
    private int pushLogged;
    private int cbLogged;

    Media(Context sysui, Contract.Sink out, ClassLoader plugin, Object content, View view, Runnable onLaunch) {
        this.sysui = sysui; this.out = out; this.plugin = plugin; this.content = content; this.view = view; this.onLaunch = onLaunch;
    }

    /** Main thread. Returns true when there is nothing more to try. */
    boolean attach() {
        if (attached) return true;
        try {
            controller = new Cards(sysui, out, plugin).search(new Object[] { content, view }, ".panel.main.media.MediaPlayerController");
            if (controller == null) { out.line("MEDIA controller not found"); return false; }
            listener = Tiles.method(controller.getClass(), "getMediaInfoListener").invoke(controller);
            Class<?> iface = plugin.loadClass(PKG + "MediaPlayerAdapter");
            adapter = Proxy.newProxyInstance(plugin, new Class<?>[] { iface }, new Adapter());
            wire();
            msm = (MediaSessionManager) sysui.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) { out.line("MEDIA no MediaSessionManager"); attached = true; return true; }
            msm.addOnActiveSessionsChangedListener(new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override public void onActiveSessionsChanged(List<MediaController> list) { pick(list); }
            }, (ComponentName) null, main);
            pick(msm.getActiveSessions((ComponentName) null));
            attached = true;
            instance = this;
            out.line("MEDIA attached, listener=" + listener.getClass().getName());
            main.postDelayed(new DumpTask(), 2500);
            main.postDelayed(new DumpTask(), 7000);
        } catch (Throwable t) {
            out.line("MEDIA attach FAILED: " + Stage4.chain(t));
            return false;
        }
        return true;
    }

    /** Give the controller our adapter the same way its own onCreate does (a Function1 over Optional.ifPresent). */
    private void wire() throws Exception {
        try {
            Class<?> f1 = plugin.loadClass(controller.getClass().getName() + "$onCreate$1");
            Constructor<?> c = f1.getDeclaredConstructor(controller.getClass());
            c.setAccessible(true);
            Object fn = c.newInstance(controller);
            Method inv = null;
            for (Method m : f1.getDeclaredMethods()) {
                if (m.getName().equals("invoke") && m.getParameterTypes().length == 1 && m.getParameterTypes()[0].isInstance(adapter)) { inv = m; break; }
            }
            if (inv == null) throw new NoSuchMethodException("invoke(MediaPlayerAdapter)");
            inv.setAccessible(true);
            inv.invoke(fn, adapter);
            out.line("MEDIA wired through onCreate$1");
        } catch (Throwable t) {
            out.line("MEDIA onCreate$1 route failed (" + Stage4.chain(t) + "), setting the field");
            Field f = field(controller.getClass(), "mediaPlayerAdapter");
            f.set(controller, adapter);
            call(adapter, "setMediaInfoListener", listener);
        }
    }

    private void pick(List<MediaController> list) {
        try {
            MediaController best = null;
            if (list != null) {
                for (MediaController c : list) {
                    PlaybackState ps = c.getPlaybackState();
                    if (active(ps)) { best = c; break; }
                    if (best == null && c.getMetadata() != null) best = c; // list is most recently active first
                }
            }
            if (best != null && current != null && best.getSessionToken().equals(current.getSessionToken())) { push(); return; }
            if (current != null) { try { current.unregisterCallback(cb); } catch (Throwable ignored) { } }
            current = best;
            if (current != null) current.registerCallback(cb, main);
            out.line("MEDIA session " + (current == null ? "none" : current.getPackageName()) + " of " + (list == null ? 0 : list.size()));
            push();
        } catch (Throwable t) { if (cbLogged++ < 6) out.line("MEDIA pick FAILED: " + Stage4.chain(t)); }
    }

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { push(); }
        @Override public void onPlaybackStateChanged(PlaybackState s) {
            // a session that was paused may have been replaced by one that now plays
            try { if (msm != null) { pick(msm.getActiveSessions((ComponentName) null)); return; } } catch (Throwable ignored) { }
            push();
        }
        @Override public void onSessionDestroyed() {
            try { if (msm != null) pick(msm.getActiveSessions((ComponentName) null)); } catch (Throwable ignored) { }
        }
    };

    private boolean playing() {
        if (current == null) return false;
        return active(current.getPlaybackState());
    }

    /** v0.39.31: YT Music reports BUFFERING for a moment after next/previous; the icon must stay on "pause" then. */
    private static boolean active(PlaybackState ps) {
        if (ps == null) return false;
        int st = ps.getState();
        return st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING || st == PlaybackState.STATE_CONNECTING
            || st == PlaybackState.STATE_FAST_FORWARDING || st == PlaybackState.STATE_REWINDING || st == PlaybackState.STATE_SKIPPING_TO_NEXT
            || st == PlaybackState.STATE_SKIPPING_TO_PREVIOUS || st == PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM;
    }

    private void push() {
        if (listener == null) return;
        try {
            if (current == null) { call(listener, "disableMediaController"); return; }
            MediaMetadata m = current.getMetadata();
            CharSequence title = first(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            CharSequence artist = first(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            CharSequence album = first(m, MediaMetadata.METADATA_KEY_ALBUM);
            Bitmap art = null;
            long duration = 0;
            String id = "";
            if (m != null) {
                art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                duration = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
                String mid = m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
                if (mid != null) id = mid;
            }
            Class<?> dataCls = plugin.loadClass(PKG + "MediaPlayerMetaData");
            Constructor<?> dc = dataCls.getDeclaredConstructor(CharSequence.class, CharSequence.class, CharSequence.class, Bitmap.class, long.class, String.class, String.class);
            Object data;
            try { data = dc.newInstance(artist, album, title, art, duration, id, ""); }
            catch (InvocationTargetException e) { // art may be non-null in the plugin: retry with an empty cover
                data = dc.newInstance(artist, album, title, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), duration, id, "");
            }
            call(listener, "updateMetaData", data);
            call(listener, "updateIconsInfo", icons(playing()));
            call(listener, "enableMediaController");
            if (pushLogged++ < 40) out.line("MEDIA push " + current.getPackageName() + " title=" + title + " state=" + stateOf() + " playing=" + playing() + " art=" + (art != null));
        } catch (Throwable t) { if (pushLogged++ < 8) out.line("MEDIA push FAILED: " + Stage4.chain(t)); }
    }

    private int stateOf() { PlaybackState ps = current == null ? null : current.getPlaybackState(); return ps == null ? -1 : ps.getState(); }

    private static CharSequence first(MediaMetadata m, String... keys) {
        if (m == null) return "";
        for (String k : keys) { CharSequence s = m.getText(k); if (s != null && s.length() > 0) return s; }
        return "";
    }

    /** MediaPlayerIconsInfo(playRes, prevRes, nextRes, deviceRes), ids looked up by name in the plugin's resources. */
    private Object icons(boolean playing) throws Exception {
        int play = res(playing ? new String[] { "ic_media_pause_animation", "ic_media_pause_light", "ic_media_pause_dark" } : new String[] { "ic_media_play", "ic_media_play_light", "ic_media_play_dark" });
        int prev = res(new String[] { "ic_media_prev" });
        int next = res(new String[] { "ic_media_next" });
        int dev = res(new String[] { "ic_media_device_default" });
        Class<?> c = plugin.loadClass(PKG + "MediaPlayerIconsInfo");
        Constructor<?> k = c.getDeclaredConstructor(int.class, int.class, int.class, int.class);
        return k.newInstance(play, prev, next, dev);
    }

    private int res(String[] names) {
        for (String n : names) {
            for (String pkg : new String[] { "miui.systemui.plugin", view.getContext().getPackageName() }) {
                int id = view.getResources().getIdentifier(n, "drawable", pkg);
                if (id != 0) return id;
            }
        }
        return 0;
    }

    private final class Adapter implements InvocationHandler {
        @Override public Object invoke(Object self, Method m, Object[] args) throws Throwable {
            String n = m.getName();
            if (m.getDeclaringClass() == Object.class) {
                if (n.equals("hashCode")) return System.identityHashCode(self);
                if (n.equals("equals")) return self == args[0];
                return "HyperCC media adapter";
            }
            try {
                if (!n.equals("setListening") && !n.equals("setMediaInfoListener") && callLogged++ < 40)
                    out.line("MEDIA call " + n + " session=" + (current == null ? "none" : current.getPackageName()));
                if (n.equals("setMediaInfoListener")) { if (args != null && args[0] != null) listener = args[0]; }
                else if (n.equals("setListening")) { if (args != null && Boolean.TRUE.equals(args[0])) main.post(new Runnable() { @Override public void run() { push(); } }); }
                else if (current != null) {
                    long now = SystemClock.uptimeMillis();
                    if (n.equals("onPlayerClicked")) {
                        // A tap on a button can also arrive here: wait a moment, and drop it if a button was pressed meanwhile.
                        if (now - lastButton < 800) { out.line("MEDIA card click ignored (button just pressed)"); }
                        else { main.removeCallbacks(launchApp); main.postDelayed(launchApp, 350); }
                    } else {
                        lastButton = now;
                        main.removeCallbacks(launchApp);
                        if (n.equals("onPlayClicked")) {
                            if (playing()) current.getTransportControls().pause(); else current.getTransportControls().play();
                        } else if (n.equals("onNextClicked")) skip(true);
                        else if (n.equals("onPrevClicked")) skip(false);
                        else if (n.equals("onDeviceClicked")) openOutput();
                    }
                }
            } catch (Throwable t) { out.line("MEDIA " + n + " FAILED: " + Stage4.chain(t)); }
            return null; // every method of the adapter returns void
        }
    }

    /** Next / previous: use the session's transport control when it advertises the action, otherwise a media key. */
    private void skip(boolean next) {
        PlaybackState ps = current.getPlaybackState();
        long actions = ps == null ? 0 : ps.getActions();
        long need = next ? PlaybackState.ACTION_SKIP_TO_NEXT : PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        boolean supported = (actions & need) != 0;
        out.line("MEDIA " + (next ? "next" : "prev") + " actions=0x" + Long.toHexString(actions) + " supported=" + supported);
        if (supported) {
            if (next) current.getTransportControls().skipToNext(); else current.getTransportControls().skipToPrevious();
            return;
        }
        int code = next ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        current.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        current.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    /** Tap on the card: open the app that owns the playing session (its launcher activity, not the session's own intent). */
    private void openApp() {
        try {
            if (current == null) return;
            String pkg = current.getPackageName();
            Intent i = sysui.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                sysui.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                out.line("MEDIA opened " + pkg);
            } else {
                android.app.PendingIntent pi = current.getSessionActivity();
                if (pi == null) { out.line("MEDIA no launch intent for " + pkg); return; }
                out.line("MEDIA session activity of " + pkg + " creator=" + pi.getCreatorPackage());
                pi.send();
            }
            if (onLaunch != null) onLaunch.run();
        } catch (Throwable t) { out.line("MEDIA openApp FAILED: " + Stage4.chain(t)); }
    }

    // ------------------------------------------------------------------ v0.39.30: taps on the card

    private static final int PLAY = 1, PREV = 2, NEXT = 3, DEVICE = 4;
    private int tapLogged;
    private int dumpLogged;
    private static java.lang.reflect.Field imageResField;

    private final class DumpTask implements Runnable {
        @Override public void run() {
            try {
                View p = findByName(view, "MediaPlayerPanel");
                if (p != null && dumpLogged++ < 2) dump(p, "after attach");
            } catch (Throwable t) { out.line("MEDIA dump FAILED: " + Stage4.chain(t)); }
        }
    }

    /** Called by LongPress on a short tap inside the MediaPlayerPanel. True = handled here, the plugin must not get the tap. */
    static boolean tap(View panel, float rawX, float rawY) {
        Media m = instance;
        if (m == null || m.current == null) return false;
        try { return m.handleTap(panel, rawX, rawY); }
        catch (Throwable t) { m.out.line("MEDIA tap FAILED: " + Stage4.chain(t)); return false; }
    }

    private boolean handleTap(View panel, float rx, float ry) {
        if (tapLogged < 3) dump(panel, "tap");
        List<View> leaves = new ArrayList<View>();
        collect(panel, leaves);
        float density = panel.getResources().getDisplayMetrics().density;
        int slop = Math.round(14 * density);
        int[] sets = icons4();
        View hit = null;
        int role = 0;
        double bestDist = Double.MAX_VALUE;
        for (View v : leaves) {
            int r = roleOf(v, panel, sets);
            if (r == 0 || !contains(v, rx, ry, slop)) continue;
            double d = dist(v, rx, ry);
            if (d < bestDist) { bestDist = d; hit = v; role = r; }
        }
        String how = "icon/name";
        if (role == 0) { // nothing identified by name or icon: the three buttons in the lower half, left to right
            int[] pos = byPosition(panel, leaves, rx, ry, slop);
            role = pos[0];
            how = "position(" + pos[1] + " buttons)";
        }
        if (tapLogged++ < 12) out.line("MEDIA tap x=" + (int) rx + " y=" + (int) ry + " role=" + roleName(role) + " by " + (role == 0 ? "none" : how)
            + (hit != null ? " view=" + hit.getClass().getSimpleName() + "/" + idName(hit) : "") + " session=" + current.getPackageName());
        long now = SystemClock.uptimeMillis();
        main.removeCallbacks(launchApp);
        if (role == 0) return false; // not a button: the caller expands the card
        lastButton = now;
        try { view.performHapticFeedback(0); } catch (Throwable ignored) { }
        if (role == PLAY) { if (playing()) current.getTransportControls().pause(); else current.getTransportControls().play(); }
        else if (role == NEXT) skip(true);
        else if (role == PREV) skip(false);
        else openOutput();
        return true;
    }

    private static String roleName(int r) { return r == PLAY ? "play" : r == PREV ? "prev" : r == NEXT ? "next" : r == DEVICE ? "device" : "card"; }

    /** Resource ids of the icons we hand to the plugin: [prev, next, device, play...]. */
    private int[] icons4() {
        List<Integer> l = new ArrayList<Integer>();
        l.add(res(new String[] { "ic_media_prev" }));
        l.add(res(new String[] { "ic_media_next" }));
        l.add(res(new String[] { "ic_media_device_default" }));
        for (String n : new String[] { "ic_media_pause_animation", "ic_media_pause_light", "ic_media_pause_dark", "ic_media_play", "ic_media_play_light", "ic_media_play_dark" }) l.add(res(new String[] { n }));
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    private int roleOf(View leaf, View panel, int[] ic) {
        int n = 0;
        for (View v = leaf; v != null && v != panel && n < 3; v = v.getParent() instanceof View ? (View) v.getParent() : null, n++) {
            int rid = imageRes(v);
            if (rid != 0) {
                if (rid == ic[0]) return PREV;
                if (rid == ic[1]) return NEXT;
                if (rid == ic[2]) return DEVICE;
                for (int i = 3; i < ic.length; i++) if (ic[i] != 0 && rid == ic[i]) return PLAY;
            }
            String s = idName(v) + "_" + (v.getContentDescription() == null ? "" : v.getContentDescription());
            if (hasToken(s, "prev", "previous", "last", "rewind")) return PREV;
            if (hasToken(s, "next", "forward")) return NEXT;
            if (hasToken(s, "play", "pause", "resume")) return PLAY;
            if (hasToken(s, "device", "output", "cast", "route", "miplay", "mirror")) return DEVICE;
        }
        return 0;
    }

    /** {role, candidate count}. Only when there are exactly three small icons in the lower half: prev, play, next. */
    private int[] byPosition(View panel, List<View> leaves, float rx, float ry, int slop) {
        int[] pl = new int[2];
        panel.getLocationOnScreen(pl);
        int w = panel.getWidth(), h = panel.getHeight();
        List<View> c = new ArrayList<View>();
        for (View v : leaves) {
            if (!(v instanceof ImageView)) continue;
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            int size = Math.max(v.getWidth(), v.getHeight());
            float cy = at[1] + v.getHeight() / 2f - pl[1];
            if (size > 0 && size <= w * 0.35f && cy > h * 0.45f) c.add(v);
        }
        java.util.Collections.sort(c, new java.util.Comparator<View>() {
            @Override public int compare(View a, View b) { return Float.compare(cx(a), cx(b)); }
        });
        if (c.size() != 3) return new int[] { 0, c.size() };
        for (int i = 0; i < 3; i++) if (contains(c.get(i), rx, ry, slop)) return new int[] { i == 0 ? PREV : i == 1 ? PLAY : NEXT, 3 };
        return new int[] { 0, 3 };
    }

    private static float cx(View v) { int[] a = new int[2]; v.getLocationOnScreen(a); return a[0] + v.getWidth() / 2f; }

    private static boolean contains(View v, float x, float y, int slop) {
        int[] a = new int[2];
        v.getLocationOnScreen(a);
        return x >= a[0] - slop && x < a[0] + v.getWidth() + slop && y >= a[1] - slop && y < a[1] + v.getHeight() + slop;
    }

    private static double dist(View v, float x, float y) {
        int[] a = new int[2];
        v.getLocationOnScreen(a);
        return Math.hypot(x - (a[0] + v.getWidth() / 2f), y - (a[1] + v.getHeight() / 2f));
    }

    private static void collect(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        } else if (v.getWidth() > 0 && v.getHeight() > 0) out.add(v);
    }

    private static View findByName(View v, String simpleName) {
        if (v.getClass().getSimpleName().equals(simpleName)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View r = findByName(g.getChildAt(i), simpleName); if (r != null) return r; }
        }
        return null;
    }

    /** ImageView.setImageResource() keeps the id in mResource (0 when a Drawable was set). */
    private static int imageRes(View v) {
        if (!(v instanceof ImageView)) return 0;
        try {
            if (imageResField == null) { java.lang.reflect.Field f = ImageView.class.getDeclaredField("mResource"); f.setAccessible(true); imageResField = f; }
            return imageResField.getInt(v);
        } catch (Throwable t) { return 0; }
    }

    private static String idName(View v) {
        int id = v.getId();
        if (id == View.NO_ID) return "";
        try { return v.getResources().getResourceEntryName(id); } catch (Throwable t) { return ""; }
    }

    /** Words of an id or description: "ic_media_next", "mediaNext" and "Next" all contain the token "next"; "media_player" does not contain "play". */
    private static boolean hasToken(String s, String... words) {
        if (s == null) return false;
        for (String t : s.split("(?<=[a-z0-9])(?=[A-Z])|[^A-Za-z]+")) {
            String l = t.toLowerCase(java.util.Locale.ROOT);
            for (String w : words) if (l.equals(w)) return true;
        }
        return false;
    }

    /** Log the card's views once or twice: class, id, bounds inside the card, icon resource, description. For the next round if a button is not found. */
    private void dump(View panel, String why) {
        int[] pl = new int[2];
        panel.getLocationOnScreen(pl);
        out.line("MEDIA tree (" + why + ") " + panel.getWidth() + "x" + panel.getHeight() + " at " + pl[0] + "," + pl[1]);
        dumpRec(panel, panel, pl, 0, new int[] { 60 });
    }

    private void dumpRec(View root, View v, int[] pl, int depth, int[] budget) {
        if (budget[0]-- <= 0 || depth > 8) return;
        int[] a = new int[2];
        v.getLocationOnScreen(a);
        StringBuilder sb = new StringBuilder("MEDIA tree ");
        for (int i = 0; i < depth; i++) sb.append("  ");
        sb.append(v.getClass().getSimpleName()).append(" id=").append(idName(v))
            .append(" [").append(a[0] - pl[0]).append(',').append(a[1] - pl[1]).append(' ').append(v.getWidth()).append('x').append(v.getHeight()).append(']')
            .append(v.getVisibility() == View.VISIBLE ? "" : " vis=" + v.getVisibility()).append(v.isClickable() ? " clk" : "");
        if (v.getContentDescription() != null) sb.append(" desc=").append(v.getContentDescription());
        int rid = imageRes(v);
        if (rid != 0) { String rn; try { rn = v.getResources().getResourceEntryName(rid); } catch (Throwable t) { rn = "0x" + Integer.toHexString(rid); } sb.append(" res=").append(rn); }
        if (v instanceof TextView) sb.append(" text=").append(((TextView) v).getText());
        out.line(sb.toString());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dumpRec(root, g.getChildAt(i), pl, depth + 1, budget);
        }
    }

    // v0.39.60: used by ExpandedMedia
    MediaController session() { return current; }
    boolean isPlaying() { return playing(); }
    void toggle() { if (current != null) { if (playing()) current.getTransportControls().pause(); else current.getTransportControls().play(); } }
    void step(boolean next) { if (current != null) skip(next); }
    void launchPlayer() { openApp(); }

    /** The device button and the "..." of the large player: the sound output / volume panel. */
    void openOutput() {
        String[] actions = { "android.settings.panel.action.VOLUME", "android.settings.SOUND_SETTINGS" };
        for (String a : actions) {
            try {
                sysui.startActivity(new Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                out.line("MEDIA output -> " + a);
                if (onLaunch != null) onLaunch.run();
                return;
            } catch (Throwable t) { out.line("MEDIA " + a + " FAILED: " + t); }
        }
    }

    private static Object call(Object o, String name, Object... args) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterTypes().length != args.length) continue;
                boolean ok = true;
                for (int i = 0; i < args.length; i++) if (args[i] != null && !wrap(m.getParameterTypes()[i]).isInstance(args[i])) ok = false;
                if (!ok) continue;
                m.setAccessible(true);
                try { return m.invoke(o, args); } catch (InvocationTargetException e) { throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e; }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Class<?> wrap(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == int.class) return Integer.class;
        if (c == long.class) return Long.class;
        if (c == boolean.class) return Boolean.class;
        return c;
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        for (; c != null; c = c.getSuperclass()) {
            try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }
}
