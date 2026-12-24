package id.hyperoscc.probe;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

/** v0.58.0: the "Fokus" pill over the plugin's DND card, as in the reference photo. */
final class PhotoStyle extends View implements Runnable, ViewTreeObserver.OnPreDrawListener {
    private static PhotoStyle current;

    private final View root;
    private View plugin;
    private Contract.Sink out;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Live live;
    private String label;
    private View host;
    private View editCard; // the plugin's card while edit mode shows it
    private ViewGroup parent;
    private ViewTreeObserver observer;
    private int attachLogged, candidates;

    private PhotoStyle(View root, View plugin, Contract.Sink out) {
        super(root.getContext());
        this.root = root; this.plugin = plugin; this.out = out;
    }

    static void start(Live live, View root, View plugin, Contract.Sink out) {
        // v0.59.11: one capsule view for the whole process, so a leftover from an earlier open cannot stay on screen as a second tile
        if (current != null) current.stop();
        if (current == null || current.root != root) current = new PhotoStyle(root, plugin, out);
        current.plugin = plugin;
        current.out = out;
        current.live = live;
        root.postDelayed(current, 100);
    }

    private void stop() {
        root.removeCallbacks(this);
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        attach(null);
        observer = null;
    }

    @Override public void run() {
        if (!root.isAttachedToWindow()) return;
        try {
            // edit mode shows the plugin's own card (badge and resize handle stay usable), only its "DND" title is renamed
            if (label == null) label = dndLabel();
            candidates = 0;
            if (host == null || !host.isAttachedToWindow() || !live.moving() && !live.covered()) attach(live.editingNow() ? null : find(plugin));
            editCard = live.editingNow() ? find(plugin) : null;
            if (editCard != null) rename(editCard);
            if (observer == null || !observer.isAlive()) {
                observer = root.getViewTreeObserver();
                observer.addOnPreDrawListener(this);
            }
            invalidate();
        } catch (Throwable t) { out.line("STYLE FAILED: " + Stage4.chain(t)); return; }
        root.postDelayed(this, 150);
    }

    /** The capsule, when it stands in for this list item. */
    static View over(View item) { return current != null && current.host == item ? current : null; }

    /** Attach before the first frame shows the plugin's own DND card. True = attached just now. */
    static boolean early() {
        PhotoStyle p = current;
        if (p == null || p.host != null || p.live.editingNow()) return false;
        if (p.label == null) p.label = p.dndLabel();
        p.candidates = 0;
        p.attach(p.find(p.plugin));
        if (p.host == null) return false;
        if (p.observer == null || !p.observer.isAlive()) {
            p.observer = p.root.getViewTreeObserver();
            p.observer.addOnPreDrawListener(p);
        }
        p.onPreDraw();
        return true;
    }

    private void attach(View found) {
        if (found == host) return;
        if (parent != null) parent.getOverlay().remove(this);
        if (host != null) host.setTransitionAlpha(1f);
        host = found;
        parent = found != null && found.getParent() instanceof ViewGroup ? (ViewGroup) found.getParent() : null;
        if (parent != null) {
            parent.getOverlay().add(this);
            if (attachLogged++ < 20) out.line("STYLE capsule@" + Integer.toHexString(System.identityHashCode(this)) + " on " + Integer.toHexString(System.identityHashCode(host))
                    + " left=" + host.getLeft() + " top=" + host.getTop() + " " + host.getWidth() + "x" + host.getHeight() + " candidates=" + candidates);
        }
    }

    private String dndLabel() {
        for (String spec : new String[] { "quietmode", "dnd" }) try {
            Object tile = GroupCard.tile(getContext(), spec);
            Object l = tile == null ? null : GroupCard.value(Tiles.method(tile.getClass(), "getState").invoke(tile), "label");
            if (l != null) return l.toString();
        } catch (Throwable ignored) { }
        return null;
    }

    /** The plugin turns every tile wider than 1x1 into a QSCardItemView and recycles them, so check which tile it holds. */
    private boolean isDnd(View v) {
        String spec = LongPress.specOf(v);
        if (spec != null) return spec.equals("quietmode") || spec.equals("dnd");
        return hasText(v);
    }

    private boolean hasText(View v) {
        if (v instanceof android.widget.TextView) {
            String s = String.valueOf(((android.widget.TextView) v).getText()).trim();
            return s.equals("DND") || s.equals("Fokus") || (label != null && s.equals(label));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (hasText(g.getChildAt(i))) return true;
        }
        return false;
    }

    private void rename(View v) {
        if (v instanceof android.widget.TextView) {
            String s = String.valueOf(((android.widget.TextView) v).getText()).trim();
            if (s.equals("DND") || (label != null && s.equals(label))) ((android.widget.TextView) v).setText("Fokus");
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) rename(g.getChildAt(i));
        }
    }

    /** Returns the DND card. */
    private View find(View v) {
        if (v.getVisibility() != VISIBLE) return null;
        String kind = v.getClass().getSimpleName();
        if (kind.equals("QSCardItemView")) {
            if (v.getWidth() <= v.getHeight() || !isDnd(v)) return null;
            candidates++;
            return v;
        }
        View found = null;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = find(g.getChildAt(i));
                if (r != null) found = r;
            }
        }
        return found;
    }

    /** Every frame, so the pill follows the card while it is animated. */
    @Override public boolean onPreDraw() {
        // the plugin may rebind its title while editing
        if (editCard != null && live.editingNow() && isDnd(editCard)) rename(editCard);
        if (host == null || parent == null) return true;
        // recycled for another tile, or edit mode just started: give the view back before this frame is drawn
        if (live.editingNow()) { editCard = host; rename(editCard); attach(null); return true; }
        if (!isDnd(host)) { attach(null); return true; }
        int w = host.getWidth(), h = host.getHeight();
        if (getWidth() != w || getHeight() != h) measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        layout(host.getLeft(), host.getTop(), host.getLeft() + w, host.getTop() + h);
        setTranslationX(host.getTranslationX());
        setTranslationY(host.getTranslationY());
        setScaleX(host.getScaleX());
        setScaleY(host.getScaleY());
        setAlpha(host.getAlpha());
        setVisibility(host.isShown() ? VISIBLE : INVISIBLE);
        host.setTransitionAlpha(0f);
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (this != current || host == null) return; // nothing to stand in for: draw nothing
        float w = getWidth(), h = getHeight();
        boolean on = Settings.Global.getInt(getContext().getContentResolver(), "zen_mode", 0) != 0;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x59000000);
        canvas.drawRoundRect(0, 0, w, h, h / 2, h / 2, paint);
        float x = h / 2, y = h / 2, r = h * 0.3f;
        paint.setColor(on ? Color.WHITE : 0x33FFFFFF);
        canvas.drawCircle(x, y, r, paint);
        android.graphics.drawable.Drawable moon = IosIcon.any("dnd");
        int half = Math.round(r * 0.55f);
        moon.setBounds((int) x - half, (int) y - half, (int) x + half, (int) y + half);
        moon.setColorFilter(on ? 0xFF5E5CE6 : Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN);
        moon.draw(canvas);

        String text = on ? "Aktif" : "Fokus";
        paint.setColor(Color.WHITE);
        paint.setTypeface(Fonts.or(Typeface.create("sans-serif-medium", Typeface.BOLD)));
        paint.setTextSize(h * 0.21f);
        float left = h * 0.93f;
        canvas.drawText(text, left, y + paint.getTextSize() * 0.35f, paint);

        float cx = left + paint.measureText(text) + h * 0.09f, s = h * 0.035f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(h * 0.018f);
        paint.setColor(0x99FFFFFF);
        Path arrows = new Path();
        arrows.moveTo(cx - s, y - s * 0.6f); arrows.lineTo(cx, y - s * 1.6f); arrows.lineTo(cx + s, y - s * 0.6f);
        arrows.moveTo(cx - s, y + s * 0.6f); arrows.lineTo(cx, y + s * 1.6f); arrows.lineTo(cx + s, y + s * 0.6f);
        canvas.drawPath(arrows, paint);
    }
}
