package id.hyperoscc.probe;

import android.content.Context;
import android.graphics.Point;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;

/** MIUI full screen gestures with the indicator shown: MATCH_PARENT stops above the gesture bar, so ask for the real display size. */
final class FullScreen {
    static void apply(Context c, WindowManager wm, WindowManager.LayoutParams lp) {
        boolean gestures = false;
        try { gestures = Settings.Global.getInt(c.getContentResolver(), "force_fsg_nav_bar", 0) != 0; } catch (Throwable ignored) { }
        if (!gestures) return; // with buttons the panel stays above them
        Point size = new Point();
        wm.getDefaultDisplay().getRealSize(size);
        lp.width = size.x;
        lp.height = size.y;
        lp.gravity = Gravity.TOP | Gravity.LEFT;
    }
}
