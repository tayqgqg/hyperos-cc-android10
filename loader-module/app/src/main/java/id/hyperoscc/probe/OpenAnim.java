package id.hyperoscc.probe;

/** v0.59.6: the selectable opening/closing animations of the panel, same names as the long-press ones. Plain maths, no Android classes. */
final class OpenAnim {
    private OpenAnim() { }

    static final int ZOOM = 0, IOS = 1, OXYGEN = 2, ONEUI = 3, HYPEROS = 4, PIXEL = 5, NONE = 6;
    static final String[] NAMES = { "Bawaan", "iOS", "OxygenOS", "One UI", "HyperOS", "Pixel", "Tanpa animasi" };

    /** Spring speed while opening by itself: bigger = shorter. */
    static final float[] SPEED = { 15f, 13f, 20f, 13f, 15f, 21f, 0f };

    /**
     * How one item looks at progress p (0 closed .. 1 open).
     * x, y, w, h = its place inside the panel; sw, sh = screen; d = density.
     * out = scale, pivotX, pivotY (item coordinates), moveX, moveY, alpha.
     */
    static void item(int style, float p, float x, float y, float w, float h, float sw, float sh, float d, float[] out) {
        float cx = x + w / 2f, cy = y + h / 2f;
        float scale = 1f, px = w / 2f, py = h / 2f, mx = 0f, my = 0f, alpha;
        if (style == IOS) { // grows out of the top right corner, where the finger pulls from, and settles with a small bounce
            float q = unit((p - 0.15f) / 0.85f), e = back(q, 1.2f);
            scale = 0.60f + 0.40f * e;
            px = sw * 0.88f - x;
            py = sh * 0.04f - y;
            alpha = unit(q * 1.7f);
        } else if (style == OXYGEN) { // one quick slide down
            float q = unit((p - 0.1f) / 0.9f), rest = cube(1f - q);
            my = -90f * d * rest;
            alpha = unit(q * 2f);
        } else if (style == ONEUI) { // rows rise from below one after another
            float q = stagger(p, cy / sh), e = back(q, 1.0f);
            my = 110f * d * (1f - e);
            scale = 0.94f + 0.06f * e;
            alpha = unit(q * 1.6f);
        } else if (style == HYPEROS) { // rows start squeezed towards the top and spread out to their places
            float q = unit((p - 0.1f) / 0.9f), e = back(q, 0.9f), rest = 1f - e;
            scale = 0.90f + 0.10f * e;
            mx = -(cx - sw / 2f) * 0.12f * rest;
            my = -(cy - sh * 0.22f) * 0.34f * rest;
            alpha = unit(q * 1.6f);
        } else if (style == PIXEL) { // short fade with a slight pop, top rows first
            float q = stagger(p, cy / sh), rest = cube(1f - q);
            scale = 1f - 0.12f * rest;
            my = -18f * d * rest;
            alpha = unit(q * 1.3f);
        } else if (style == NONE) {
            alpha = unit(p);
        } else { // ZOOM: everything grows together like one sheet
            float q = unit((p - 0.2f) / 0.8f); // the backdrop is mostly there before the items show
            scale = 0.76f + 0.24f * q;
            px = sw / 2f - x;
            py = sh * 0.22f - y;
            alpha = unit(q * 1.5f);
        }
        out[0] = scale; out[1] = px; out[2] = py; out[3] = mx; out[4] = my; out[5] = alpha;
    }

    private static float unit(float v) { return Math.max(0f, Math.min(1f, v)); }

    private static float cube(float v) { return v * v * v; }

    /** Ease out that passes the target a little and comes back; 0 -> 0 and 1 -> 1. */
    private static float back(float q, float amount) {
        float t = q - 1f;
        return 1f + t * t * ((amount + 1f) * t + amount);
    }

    /** Later start for items lower on the screen; all of them reach 1 when p does. */
    private static float stagger(float p, float height) {
        float start = 0.1f + 0.4f * unit(height);
        return unit((p - start) / (1f - start));
    }
}
