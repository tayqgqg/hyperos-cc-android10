package id.hyperoscc.probe;

import android.view.View;
import android.view.ViewGroup;

/** v0.45.0: iOS-style wiggle of the small controls while the panel is in edit mode. */
final class Jiggle implements Runnable {
    private static final Jiggle ONE = new Jiggle();
    private ViewGroup list;
    private float degrees;

    private Jiggle() { }

    /** list = the tile list while editing, otherwise null. */
    static void update(View target) {
        float d = target instanceof ViewGroup ? Gallery.jiggle() * 1.1f : 0f;
        if (d > 0f) {
            boolean idle = ONE.list == null;
            ONE.list = (ViewGroup) target;
            ONE.degrees = d;
            if (idle) target.postOnAnimation(ONE);
        } else if (ONE.list != null) {
            ViewGroup old = ONE.list;
            ONE.list = null;
            old.removeCallbacks(ONE);
            for (int i = 0; i < old.getChildCount(); i++) old.getChildAt(i).setRotation(0f);
        }
    }

    @Override public void run() {
        if (list == null) return;
        if (!list.isAttachedToWindow()) { update(null); return; }
        double phase = android.os.SystemClock.uptimeMillis() / 45.0;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            // large cards stay still: they look broken when rotated, and our connectivity card sits on top of one
            boolean small = child.getWidth() < list.getWidth() * 0.35f;
            child.setRotation(small ? degrees * (float) Math.sin(phase + i * 1.7) : 0f);
        }
        list.postOnAnimation(this);
    }
}
