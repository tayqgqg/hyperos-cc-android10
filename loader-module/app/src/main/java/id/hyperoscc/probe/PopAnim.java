package id.hyperoscc.probe;

import android.view.View;
import android.view.animation.LinearInterpolator;

/** v0.47.0: selectable opening animation of the long-press panels, same names as the music pill. */
final class PopAnim {
    private PopAnim() { }

    static final String[] NAMES = { "Bawaan", "iOS", "OxygenOS", "One UI", "HyperOS", "Pixel", "Tanpa animasi" };

    static void play(View column, int style) {
        float[] from = { 0.85f, 0.6f, 0.9f, 0.7f, 0.5f, 0.92f, 1f };
        int[] ms = { 420, 480, 340, 460, 560, 280, 0 };
        float[] speed = { 0f, 17f, 22f, 15f, 16f, 24f, 0f };
        float[] damp = { 1f, 0.80f, 0.92f, 0.86f, 0.74f, 1f, 1f };
        if (style < 0 || style >= ms.length) style = 0;
        column.setScaleX(from[style]);
        column.setScaleY(from[style]);
        android.animation.TimeInterpolator curve = style == 0 ? spring()
            : style == 6 ? new LinearInterpolator() : physics(ms[style] / 1000f, speed[style], damp[style]);
        column.animate().scaleX(1f).scaleY(1f).setInterpolator(curve).setDuration(ms[style]).start();
    }

    /** v0.59.9: damped harmonic oscillator, same constants as the panel's open spring. */
    private static android.animation.TimeInterpolator physics(final float seconds, final float w, final float z) {
        return new android.animation.TimeInterpolator() {
            @Override public float getInterpolation(float f) {
                if (f >= 1f) return 1f;
                double t = f * seconds;
                if (z >= 1f) return (float) (1 - (1 + w * t) * Math.exp(-w * t));
                double wd = w * Math.sqrt(1 - z * z);
                return (float) (1 - Math.exp(-z * w * t) * (Math.cos(wd * t) + z * w / wd * Math.sin(wd * t)));
            }
        };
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
