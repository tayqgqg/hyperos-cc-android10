package id.hyperoscc.probe;

/** v0.59.6: the selectable opening/closing animations of the panel, same names as the long-press ones. Plain maths, no Android classes. */
final class OpenAnim {
    private OpenAnim() { }

    static final int PLUGIN = 0, IOS = 1, OXYGEN = 2, ONEUI = 3, HYPEROS = 4, PIXEL = 5, NONE = 6;
    static final String[] NAMES = { "Bawaan", "iOS", "OxygenOS", "One UI", "HyperOS", "Pixel", "Tanpa animasi" };

    /** v0.59.9: one damped spring per style. SPEED = angular frequency (bigger = shorter), DAMP = damping ratio (below 1 = soft bounce). */
    static final float[] SPEED = { 15f, 17f, 22f, 15f, 16f, 24f, 0f };
    static final float[] DAMP = { 1f, 0.80f, 0.92f, 0.86f, 0.74f, 1f, 1f };

    /**
     * How one item looks at spring position p (0 closed .. 1 open, a little above 1 while bouncing).
     * x, y, w, h = its place inside the panel; sw, sh = screen; d = density.
     * out = scale, pivotX, pivotY (item coordinates), moveX, moveY, alpha.
     * Position and size are linear in the spring, so the bounce comes from the physics and not from a second easing curve.
     */
    static void item(int style, float p, float x, float y, float w, float h, float sw, float sh, float d, float[] out) {
        float cx = x + w / 2f, cy = y + h / 2f;
        float scale = 1f, px = w / 2f, py = h / 2f, mx = 0f, my = 0f, alpha;
        if (style == IOS) { // grows out of the top right corner, where the finger pulls from
            float q = after(p, 0.08f);
            scale = 0.60f + 0.40f * q;
            px = sw * 0.88f - x;
            py = sh * 0.04f - y;
            alpha = fade(q * 1.7f);
        } else if (style == OXYGEN) { // one quick slide down, rows slightly in parallel
            float q = after(p, 0.04f + 0.10f * unit(cy / sh));
            my = -90f * d * (1f - q);
            alpha = fade(q * 2f);
        } else if (style == ONEUI) { // rows rise from below one after another
            float q = after(p, 0.05f + 0.35f * unit(cy / sh));
            my = 110f * d * (1f - q);
            scale = 0.94f + 0.06f * q;
            alpha = fade(q * 1.6f);
        } else if (style == HYPEROS) { // rows start squeezed towards the top and spread out to their places
            float q = after(p, 0.03f + 0.14f * unit(cy / sh)), rest = 1f - q;
            scale = 1f - 0.10f * rest;
            mx = -(cx - sw / 2f) * 0.12f * rest;
            my = -(cy - sh * 0.22f) * 0.34f * rest;
            alpha = fade(q * 1.6f);
        } else if (style == PIXEL) { // short fade with a slight pop, top rows first
            float q = after(p, 0.04f + 0.25f * unit(cy / sh)), rest = 1f - q;
            scale = 1f - 0.12f * rest;
            my = -18f * d * rest;
            alpha = fade(q * 1.3f);
        } else if (style == NONE) {
            alpha = unit(p);
        } else { // PLUGIN ("Bawaan"): the plugin animates the items itself, we only fade them in with the finger
            alpha = unit((p - 0.2f) / 0.8f * 1.5f);
        }
        out[0] = scale; out[1] = px; out[2] = py; out[3] = mx; out[4] = my; out[5] = alpha;
    }

    /**
     * Release curve: critically damped spring that starts with the finger's speed.
     * f = 0..1 of the duration, seconds = duration, v0 = start speed in "remaining distances per second".
     */
    static float settle(float f, float seconds, float w, float v0) {
        if (f >= 1f) return 1f;
        v0 = Math.max(0f, Math.min(w, v0)); // up to w the curve never passes the target
        return raw(f * seconds, w, v0) / raw(seconds, w, v0);
    }

    private static float raw(float t, float w, float v0) { return (float) (1 - (1 + (w - v0) * t) * Math.exp(-w * t)); }

    private static float unit(float v) { return Math.max(0f, Math.min(1f, v)); }

    /** Smoothstep: alpha without a visible start or stop. */
    private static float fade(float v) { float u = unit(v); return u * u * (3f - 2f * u); }

    /** 0 until the spring reaches start, then 0..1 (and above 1 while it bounces). */
    private static float after(float p, float start) { return Math.max(0f, (p - start) / (1f - start)); }
}
