package id.hyperoscc.probe;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import java.util.Arrays;

/** v0.47.0: simple iOS-style glyphs on a 24x24 grid, for the views this module draws itself. */
final class IosIcon extends Drawable {
    private static final String[] KNOWN = { "wifi", "cell", "bt", "airplane", "flashlight", "quietmode", "dnd", "mute", "screenlock", "location", "gps", "batterysaver" };
    private final String spec;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private IosIcon(String spec) { this.spec = spec; paint.setColor(0xFFFFFFFF); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND); }

    /** null when the setting is off or there is no glyph for this tile. */
    static Drawable of(String spec) {
        return Gallery.iosIcons() && Arrays.asList(KNOWN).contains(spec) ? new IosIcon(spec) : null;
    }

    static boolean has(String spec) { return Arrays.asList(KNOWN).contains(spec) || "hotspot".equals(spec) || "share".equals(spec); }

    static Drawable any(String spec) { return new IosIcon(spec); }

    private static Path poly(float... p) {
        Path path = new Path();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        return path;
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        c.save();
        c.translate(b.left, b.top);
        c.scale(b.width() / 24f, b.height() / 24f);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(2.2f);
        if (spec.equals("cell")) {
            for (int i = 0; i < 4; i++) c.drawRoundRect(2.5f + 5 * i, 15 - 3.5f * i, 6 + 5 * i, 20, 1, 1, paint);
        } else if (spec.equals("wifi")) {
            c.drawCircle(12, 18.5f, 2, paint);
            paint.setStyle(Paint.Style.STROKE);
            for (float r = 6; r <= 14; r += 4) c.drawArc(12 - r, 18.5f - r, 12 + r, 18.5f + r, 225, 90, false, paint);
        } else if (spec.equals("bt")) {
            paint.setStyle(Paint.Style.STROKE);
            c.drawPath(poly(6.5f, 7, 17, 17, 12, 22, 12, 2, 17, 7, 6.5f, 17), paint);
        } else if (spec.equals("airplane")) {
            c.drawPath(poly(12, 2, 14, 4, 14, 9, 22, 14, 22, 16, 14, 13.5f, 14, 18, 17, 20.5f, 17, 22, 12, 20.5f,
                7, 22, 7, 20.5f, 10, 18, 10, 13.5f, 2, 16, 2, 14, 10, 9, 10, 4), paint);
        } else if (spec.equals("hotspot")) {
            paint.setStyle(Paint.Style.STROKE);
            c.rotate(-45, 12, 12);
            c.drawRoundRect(1.5f, 8, 13.5f, 16, 4, 4, paint);
            c.drawRoundRect(10.5f, 8, 22.5f, 16, 4, 4, paint);
        } else if (spec.equals("share")) {
            c.drawPath(poly(12, 12, 18, 21, 6, 21), paint);
            paint.setStyle(Paint.Style.STROKE);
            for (float r = 4.5f; r <= 11; r += 3.2f) c.drawArc(12 - r, 12 - r, 12 + r, 12 + r, 130, 280, false, paint);
        } else if (spec.equals("flashlight")) {
            c.drawRoundRect(7, 2, 17, 5, 1, 1, paint);
            c.drawPath(poly(7, 6, 17, 6, 14.5f, 10, 14.5f, 22, 9.5f, 22, 9.5f, 10), paint);
        } else if (spec.equals("quietmode") || spec.equals("dnd")) {
            Path moon = new Path(), bite = new Path();
            moon.addCircle(12, 12, 10, Path.Direction.CW);
            bite.addCircle(17.5f, 7.5f, 8.5f, Path.Direction.CW);
            moon.op(bite, Path.Op.DIFFERENCE);
            c.drawPath(moon, paint);
        } else if (spec.equals("mute")) {
            Path bell = poly(4, 18, 6.5f, 15, 6.5f, 10);
            bell.cubicTo(6.5f, 2, 17.5f, 2, 17.5f, 10);
            bell.lineTo(17.5f, 15);
            bell.lineTo(20, 18);
            bell.close();
            c.drawPath(bell, paint);
            c.drawCircle(12, 20.5f, 2, paint);
        } else if (spec.equals("screenlock")) {
            c.drawRoundRect(5, 10.5f, 19, 21, 2.5f, 2.5f, paint);
            paint.setStyle(Paint.Style.STROKE);
            c.drawArc(8, 3, 16, 11, 180, 180, false, paint);
            c.drawLine(8, 7, 8, 11, paint);
            c.drawLine(16, 7, 16, 11, paint);
        } else if (spec.equals("batterysaver")) {
            c.drawRoundRect(4.5f, 9, 10, 15, 1, 1, paint);
            c.drawRoundRect(21, 10, 23, 14, 1, 1, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.6f);
            c.drawRoundRect(2, 7, 19.5f, 17, 3, 3, paint);
        } else {
            c.drawPath(poly(21, 3, 12.5f, 21, 11, 13, 3, 11.5f), paint);
        }
        c.restore();
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
