package id.hyperoscc.probe;

import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/** v0.47.0: selectable opening animation of the long-press panels, same names as the music pill. */
final class PopAnim {
    private PopAnim() { }

    static final String[] NAMES = { "Bawaan", "iOS", "OxygenOS", "One UI", "HyperOS", "Pixel", "Tanpa animasi" };

    static void play(View column, int style) {
        float[] from = { 0.85f, 0.6f, 0.9f, 0.7f, 0.5f, 0.92f, 1f };
        int[] ms = { 420, 420, 260, 340, 460, 200, 0 };
        if (style < 0 || style >= ms.length) style = 0;
        column.setScaleX(from[style]);
        column.setScaleY(from[style]);
        android.animation.TimeInterpolator curve = style == 1 ? new OvershootInterpolator(1.4f)
            : style == 2 ? new PathInterpolator(0.2f, 0f, 0f, 1f)
            : style == 3 ? new PathInterpolator(0.22f, 1.25f, 0.36f, 1f)
            : style == 4 ? new OvershootInterpolator(2.2f)
            : style == 5 ? new DecelerateInterpolator(2f) : new LinearInterpolator();
        if (style == 0) curve = spring();
        column.animate().scaleX(1f).scaleY(1f).setInterpolator(curve).setDuration(ms[style]).start();
    }

    /** Critically damped spring: fast start, long soft landing, no bounce. */
    static android.animation.TimeInterpolator spring() {
        return new android.animation.TimeInterpolator() {
            @Override public float getInterpolation(float f) {
                if (f >= 1f) return 1f;
                return (float) ((1 - (1 + 8 * f) * Math.exp(-8 * f)) / (1 - 9 * Math.exp(-8)));
            }
        };
    }
}
