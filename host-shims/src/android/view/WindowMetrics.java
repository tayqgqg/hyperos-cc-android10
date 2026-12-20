package android.view;

/** Load-time placeholder for the API 30 class. Lets reflection on plugin classes whose signatures mention it (miuix WindowUtils) succeed. */
public class WindowMetrics {
    private final android.graphics.Rect bounds;
    public WindowMetrics(android.graphics.Rect bounds, android.view.WindowInsets insets) { this.bounds = bounds; }
    public android.graphics.Rect getBounds() { return bounds; }
    public android.view.WindowInsets getWindowInsets() { return null; }
}
