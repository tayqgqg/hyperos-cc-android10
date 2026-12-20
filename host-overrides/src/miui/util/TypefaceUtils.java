package miui.util;

import android.content.Context;

/**
 * Override: the plugin only references getContext() (the real class on MIUI 12.0.3 lacks it).
 * ASSUMPTION (untested): static. Returns SystemUI's Application via ActivityThread.currentApplication().
 */
public class TypefaceUtils {
    public static Context getContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            return (Context) at.getMethod("currentApplication").invoke(null);
        } catch (Throwable t) { return null; }
    }
}
