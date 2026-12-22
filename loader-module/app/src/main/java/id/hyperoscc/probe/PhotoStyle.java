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
import android.widget.ImageView;

/** v0.58.0: the "Fokus" pill over the plugin's DND card and a red icon for rotation lock, as in the reference photo. */
final class PhotoStyle extends View implements Runnable, ViewTreeObserver.OnPreDrawListener {
    private static PhotoStyle current;

    private final View root, plugin;
    private final Contract.Sink out;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private View host;
    private ViewGroup parent;
    private ViewTreeObserver observer;

    private PhotoStyle(View root, View plugin, Contract.Sink out) {
        super(root.getContext());
        this.root = root; this.plugin = plugin; this.out = out;
    }

    static void start(View root, View plugin, Contract.Sink out) {
        if (current != null) current.stop();
        current = new PhotoStyle(root, plugin, out);
        root.postDelayed(current, 100);
    }

    private void stop() {
        root.removeCallbacks(this);
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        attach(null);
    }

    @Override public void run() {
        if (!root.isAttachedToWindow()) return;
        try {
            attach(find(plugin));
            if (observer == null || !observer.isAlive()) {
                observer = root.getViewTreeObserver();
                observer.addOnPreDrawListener(this);
            }
            invalidate();
        } catch (Throwable t) { out.line("STYLE FAILED: " + Stage4.chain(t)); return; }
        root.postDelayed(this, 150);
    }

    private void attach(View found) {
        if (found == host) return;
        if (parent != null) parent.getOverlay().remove(this);
        if (host != null) host.setTransitionAlpha(1f);
        host = found;
        parent = found != null && found.getParent() instanceof ViewGroup ? (ViewGroup) found.getParent() : null;
        if (parent != null) parent.getOverlay().add(this);
    }

    /** Returns the DND card; tints the rotation tile on the way. */
    private View find(View v) {
        if (v.getVisibility() != VISIBLE) return null;
        String kind = v.getClass().getSimpleName();
        if (kind.equals("QSCardItemView")) return v.getWidth() > v.getHeight() ? v : null;
        if (kind.equals("QSTileItemView")) {
            if ("rotation".equals(LongPress.specOf(v))) tint(v, Settings.System.getInt(getContext().getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 1) == 0);
            return null;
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

    private void tint(View v, boolean locked) {
        if (v instanceof ImageView) {
            if (locked) ((ImageView) v).setColorFilter(0xFFFF3B30); else ((ImageView) v).clearColorFilter();
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            // the first image is the circle behind the glyph; leave it alone
            for (int i = g.getChildCount() > 1 ? 1 : 0; i < g.getChildCount(); i++) tint(g.getChildAt(i), locked);
        }
    }

    /** Every frame, so the pill follows the card while it is animated. */
    @Override public boolean onPreDraw() {
        if (host == null || parent == null) return true;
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
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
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
