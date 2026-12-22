package id.hyperoscc.probe;

import android.app.UiModeManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;

/** v0.39.86: large brightness, volume and focus panels (long press), after the reference video. */
final class ExpandedControl extends FrameLayout implements View.OnClickListener, Runnable {
    static final int BRIGHTNESS = 0, VOLUME = 1, FOCUS = 2;

    interface Listener {
        /** Current / new brightness position, 0..1, on the same curve as the system slider. */
        float brightness();
        void setBrightness(float value);
        void openSettings(String action);
        void closed();
    }

    /** A round or pill button; "on" is re-read a few times per second. */
    private abstract class Button {
        TextView view;
        abstract boolean on();
        abstract void press();
        void update() {
            boolean on = false;
            try { on = on(); } catch (Throwable ignored) { }
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(on ? 0xFFFFFFFF : 0x33FFFFFF);
            bg.setCornerRadius(40 * d);
            view.setBackground(bg);
            view.setTextColor(on ? 0xFF1C1C1E : 0xFFFFFFFF);
        }
    }

    /** Vertical slider filled from the bottom. */
    private final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final int icon;
        private final int stream; // -1 = brightness
        private float value;
        private boolean held;

        Bar(int icon, int stream) { super(sysui); this.icon = icon; this.stream = stream; sync(); }

        void sync() {
            if (held) return;
            try {
                float v = stream < 0 ? listener.brightness() : audio.getStreamVolume(stream) / (float) Math.max(1, audio.getStreamMaxVolume(stream));
                if (v != value) { value = v; invalidate(); }
            } catch (Throwable ignored) { }
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = w / 2f;
            clip.reset();
            clip.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            paint.setColor(0x44FFFFFF); c.drawRect(0, 0, w, h, paint);
            paint.setColor(0xFFFFFFFF); c.drawRect(0, h * (1f - value), w, h, paint);
            c.restore();
            if (icon != NONE) drawIcon(c, paint, icon, w / 2f, h - 30 * d, 11 * d, 0xFF2B7BFF);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int act = e.getActionMasked();
            held = act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL;
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
                value = Math.max(0f, Math.min(1f, 1f - e.getY() / Math.max(1, getHeight())));
                invalidate();
                if (stream < 0) listener.setBrightness(value); else setVolume(stream, value);
            }
            return true;
        }
    }

    private final Context sysui;
    private final Contract.Sink out;
    private final Listener listener;
    private final Handler work;
    private final AudioManager audio;
    private final float d;
    private final ArrayList<Button> buttons = new ArrayList<Button>();
    private final ArrayList<Bar> bars = new ArrayList<Bar>();
    private final ArrayList<Object> tiles = new ArrayList<Object>();

    ExpandedControl(Context sysui, Contract.Sink out, Listener listener, Handler work, int kind) {
        super(sysui);
        this.sysui = sysui; this.out = out; this.listener = listener; this.work = work;
        audio = (AudioManager) sysui.getSystemService(Context.AUDIO_SERVICE);
        d = sysui.getResources().getDisplayMetrics().density;
        setBackgroundColor(0xEE101012);
        setOnClickListener(this);
        LinearLayout column = new LinearLayout(sysui);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(column, new LayoutParams(Math.round(sysui.getResources().getDisplayMetrics().widthPixels * 0.82f), -2, Gravity.CENTER));
        if (kind == BRIGHTNESS) brightnessPanel(column);
        else if (kind == VOLUME) volumePanel(column);
        else focusPanel(column);
        for (Button b : buttons) b.update();
        setAlpha(0f); column.setScaleX(0.85f); column.setScaleY(0.85f);
        animate().alpha(1f).setDuration(200).start();
        column.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
    }

    private void brightnessPanel(LinearLayout column) {
        View sun = new View(sysui) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) { drawIcon(c, paint, SUN, getWidth() / 2f, getHeight() / 2f, 16 * d, 0xFFFFFFFF); }
        };
        LinearLayout.LayoutParams top = new LinearLayout.LayoutParams(dp(48), dp(48));
        top.bottomMargin = dp(20);
        column.addView(sun, top);
        Bar bar = new Bar(NONE, -1);
        bars.add(bar);
        column.addView(bar, new LinearLayout.LayoutParams(dp(120), dp(320)));
        LinearLayout row = row(column, 36);
        round(row, AUTO, "Kecerahan", new Button() {
            boolean on() { return Settings.System.getInt(sysui.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1; }
            void press() { Settings.System.putInt(sysui.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, on() ? 0 : 1); }
        });
        // v0.39.87: prefer SystemUI's own dark mode tile; UiModeManager only when there is none
        Button dark = tileButton("night");
        if (dark != null) round(row, DARK, "Mode Gelap", dark);
        else round(row, DARK, "Mode Gelap", new Button() {
            private final UiModeManager ui = (UiModeManager) sysui.getSystemService(Context.UI_MODE_SERVICE);
            boolean on() { return ui.getNightMode() == UiModeManager.MODE_NIGHT_YES; }
            void press() { ui.setNightMode(on() ? UiModeManager.MODE_NIGHT_NO : UiModeManager.MODE_NIGHT_YES); }
        });
        Button reading = tileButton("papermode");
        if (reading != null) round(row, BOOK, "Mode Baca", reading);
    }

    private void volumePanel(LinearLayout column) {
        LinearLayout row = row(column, 0);
        int[] icons = { SPEAKER, BELL, CLOCK, NOTIFY };
        int[] streams = { AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION };
        for (int i = 0; i < 4; i++) {
            Bar bar = new Bar(icons[i], streams[i]);
            bars.add(bar);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(58), dp(220));
            lp.setMargins(dp(6), 0, dp(6), 0);
            row.addView(bar, lp);
        }
        Button mute = tileButton("mute"), dnd = tileButton("quietmode");
        if (mute != null) timerRow(column, BELL, mute, false);
        if (dnd != null) timerRow(column, MOON, dnd, true);
    }

    /** Round icon button plus "slide to set a timer". */
    private void timerRow(LinearLayout column, int icon, Button b, boolean zen) {
        LinearLayout row = row(column, 12);
        row.addView(toggle(icon, b, false), new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        lp.leftMargin = dp(12);
        row.addView(new TimerBar(b, zen), lp);
    }

    private final class Toggle extends TextView {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int icon;
        private final boolean pill;
        Toggle(int icon, Button button, boolean pill) { super(sysui); this.icon = icon; this.pill = pill; }
        @Override protected void onDraw(Canvas c) {
            int color = getCurrentTextColor();
            float x = pill ? 30 * d : getWidth() / 2f, y = getHeight() / 2f;
            if (pill) { paint.setStyle(Paint.Style.FILL); paint.setColor(color == 0xFFFFFFFF ? 0x33FFFFFF : 0x22000000); c.drawCircle(x, y, 21 * d, paint); }
            drawIcon(c, paint, icon, x, y, 11 * d, color);
            super.onDraw(c);
        }
        @Override public void setBackground(android.graphics.drawable.Drawable bg) { super.setBackground(bg); invalidate(); }
    }

    /** Drag to the right: 15 minute steps up to 3 hours; release starts it. */
    private final class TimerBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Button button;
        private final boolean zen;
        private float downX;
        private int minutes;

        TimerBar(Button button, boolean zen) { super(sysui); this.button = button; this.zen = zen; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            paint.setColor(0x33FFFFFF); c.drawRoundRect(0, 0, w, h, r, r, paint);
            if (minutes > 0) { paint.setColor(0x88FFFFFF); c.drawRoundRect(0, 0, Math.max(h, w * minutes / 180f), h, r, r, paint); }
            paint.setColor(0xFFFFFFFF); paint.setTextAlign(Paint.Align.CENTER); paint.setTextSize(13 * d);
            String text = minutes == 0 ? "Geser untuk setel timer" : (minutes >= 60 ? minutes / 60 + " jam " : "") + (minutes % 60 > 0 ? minutes % 60 + " menit" : "");
            c.drawText(text.trim(), w / 2f, h / 2f + 5 * d, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) { downX = e.getX(); minutes = 0; }
            else if (act == MotionEvent.ACTION_MOVE) minutes = Math.round(Math.max(0f, Math.min(1f, (e.getX() - downX) / Math.max(1f, getWidth() * 0.8f))) * 12) * 15;
            else {
                if (act == MotionEvent.ACTION_UP && minutes > 0) {
                    try {
                        if (zen) zen(1, minutes);
                        else { if (!button.on()) button.press(); muteFor(sysui, out, minutes * 60000L); }
                        out.line("CONTROL timer " + (zen ? "dnd " : "mute ") + minutes + " min");
                    } catch (Throwable t) { out.line("CONTROL timer FAILED: " + Stage4.chain(t)); }
                }
                minutes = 0;
            }
            invalidate();
            return true;
        }
    }

    /** SystemUI's own timed DND: the system service ends it, even after a SystemUI restart. mode 1 = priority, 3 = alarms only. */
    private void zen(int mode, int minutes) throws Exception {
        Object user = android.os.UserHandle.class.getMethod("myUserId").invoke(null);
        Object condition = Class.forName("android.service.notification.ZenModeConfig")
                .getMethod("toTimeCondition", Context.class, int.class, int.class).invoke(null, sysui, minutes, user);
        Object id = condition.getClass().getField("id").get(condition);
        android.app.NotificationManager nm = (android.app.NotificationManager) sysui.getSystemService(Context.NOTIFICATION_SERVICE);
        android.app.NotificationManager.class.getMethod("setZenMode", int.class, android.net.Uri.class, String.class).invoke(nm, mode, id, "HyperCC");
    }

    private static int zenMode(Context c) { return Settings.Global.getInt(c.getContentResolver(), "zen_mode", 0); }

    private static final Handler MAIN = new Handler(android.os.Looper.getMainLooper());
    private static Runnable muteEnd;

    private static void muteFor(Context sysui, Contract.Sink out, long millis) throws java.io.IOException {
        java.io.FileWriter w = new java.io.FileWriter(new java.io.File(sysui.getFilesDir(), "hypercc_mute_until"));
        try { w.write(String.valueOf(System.currentTimeMillis() + millis)); } finally { w.close(); }
        resume(sysui, out);
    }

    /** Arms (or finishes) the silent-mode timer from its file; also called on every panel show, so a SystemUI restart does not lose it. */
    static void resume(final Context sysui, final Contract.Sink out) {
        try {
            final java.io.File f = new java.io.File(sysui.getFilesDir(), "hypercc_mute_until");
            if (!f.exists()) return;
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.FileReader(f));
            long until;
            try { until = Long.parseLong(in.readLine().trim()); } finally { in.close(); }
            if (muteEnd != null) MAIN.removeCallbacks(muteEnd);
            muteEnd = new Runnable() {
                @Override public void run() {
                    try {
                        Object tile = GroupCard.tile(sysui, "mute");
                        if (tile != null && Integer.valueOf(2).equals(GroupCard.value(Tiles.method(tile.getClass(), "getState").invoke(tile), "state")))
                            Tiles.method(tile.getClass(), "click").invoke(tile);
                        f.delete();
                        out.line("CONTROL mute timer ended");
                    } catch (Throwable t) { out.line("CONTROL mute timer FAILED: " + Stage4.chain(t)); }
                }
            };
            // Handler delays stop while the phone sleeps: a late end is corrected at the next panel show
            MAIN.postDelayed(muteEnd, Math.max(0, until - System.currentTimeMillis()));
        } catch (Throwable t) { out.line("CONTROL mute timer FAILED: " + Stage4.chain(t)); }
    }

    static final int NONE = -1, SUN = 0, SPEAKER = 1, BELL = 2, CLOCK = 3, NOTIFY = 4, MOON = 5, AUTO = 6, DARK = 7, BOOK = 8, BED = 9, BELL_OFF = 10, PLUS = 11;

    private static void drawIcon(Canvas c, Paint p, int icon, float x, float y, float s, int color) {
        p.setColor(color); p.setStyle(Paint.Style.FILL); p.setStrokeWidth(s * 0.22f); p.setStrokeCap(Paint.Cap.ROUND);
        Path path = new Path();
        if (icon == SUN) {
            c.drawCircle(x, y, s * 0.45f, p);
            for (int i = 0; i < 8; i++) {
                float cos = (float) Math.cos(i * Math.PI / 4), sin = (float) Math.sin(i * Math.PI / 4);
                c.drawLine(x + cos * s * 0.72f, y + sin * s * 0.72f, x + cos * s, y + sin * s, p);
            }
        } else if (icon == SPEAKER) {
            path.moveTo(x - s, y - s * 0.4f); path.lineTo(x - s * 0.45f, y - s * 0.4f); path.lineTo(x + s * 0.15f, y - s);
            path.lineTo(x + s * 0.15f, y + s); path.lineTo(x - s * 0.45f, y + s * 0.4f); path.lineTo(x - s, y + s * 0.4f); path.close();
            c.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
            c.drawArc(new RectF(x - s * 0.1f, y - s * 0.65f, x + s, y + s * 0.65f), -50, 100, false, p);
        } else if (icon == BELL || icon == BELL_OFF) {
            path.moveTo(x - s * 0.9f, y + s * 0.55f); path.lineTo(x - s * 0.6f, y + s * 0.2f); path.lineTo(x - s * 0.6f, y - s * 0.2f);
            path.cubicTo(x - s * 0.6f, y - s, x + s * 0.6f, y - s, x + s * 0.6f, y - s * 0.2f);
            path.lineTo(x + s * 0.6f, y + s * 0.2f); path.lineTo(x + s * 0.9f, y + s * 0.55f); path.close();
            c.drawPath(path, p);
            c.drawCircle(x, y + s * 0.8f, s * 0.22f, p);
            if (icon == BELL_OFF) c.drawLine(x - s * 0.9f, y - s * 0.9f, x + s * 0.9f, y + s * 0.9f, p);
        } else if (icon == CLOCK) {
            p.setStyle(Paint.Style.STROKE);
            c.drawCircle(x, y + s * 0.1f, s * 0.75f, p);
            c.drawLine(x, y + s * 0.1f, x, y - s * 0.3f, p); c.drawLine(x, y + s * 0.1f, x + s * 0.3f, y + s * 0.3f, p);
            c.drawLine(x - s, y - s * 0.55f, x - s * 0.6f, y - s * 0.9f, p); c.drawLine(x + s, y - s * 0.55f, x + s * 0.6f, y - s * 0.9f, p);
        } else if (icon == NOTIFY) {
            c.drawRoundRect(x - s * 0.85f, y - s * 0.6f, x + s * 0.6f, y + s * 0.85f, s * 0.35f, s * 0.35f, p);
            c.drawCircle(x + s * 0.7f, y - s * 0.7f, s * 0.3f, p);
        } else if (icon == AUTO) {
            for (int i = 0; i < 8; i++) {
                float cos = (float) Math.cos(i * Math.PI / 4), sin = (float) Math.sin(i * Math.PI / 4);
                c.drawLine(x + cos * s * 0.85f, y + sin * s * 0.85f, x + cos * s * 1.15f, y + sin * s * 1.15f, p);
            }
            p.setStyle(Paint.Style.STROKE); c.drawCircle(x, y, s * 0.6f, p);
            p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(s * 0.85f); p.setFakeBoldText(true);
            c.drawText("A", x, y + s * 0.3f, p);
        } else if (icon == DARK) {
            p.setStyle(Paint.Style.STROKE); c.drawCircle(x, y, s * 0.95f, p);
            p.setStyle(Paint.Style.FILL); c.drawArc(new RectF(x - s * 0.55f, y - s * 0.55f, x + s * 0.55f, y + s * 0.55f), -90, 180, true, p);
        } else if (icon == BOOK) {
            c.drawRoundRect(x - s, y - s * 0.75f, x - s * 0.08f, y + s * 0.75f, s * 0.2f, s * 0.2f, p);
            c.drawRoundRect(x + s * 0.08f, y - s * 0.75f, x + s, y + s * 0.75f, s * 0.2f, s * 0.2f, p);
        } else if (icon == BED) {
            c.drawLine(x - s, y - s * 0.7f, x - s, y + s * 0.7f, p);
            c.drawRect(x - s, y + s * 0.05f, x + s, y + s * 0.4f, p);
            c.drawLine(x + s, y + s * 0.2f, x + s, y + s * 0.7f, p);
            c.drawCircle(x - s * 0.55f, y - s * 0.25f, s * 0.22f, p);
            c.drawRoundRect(x - s * 0.2f, y - s * 0.4f, x + s, y + s * 0.1f, s * 0.2f, s * 0.2f, p);
        } else if (icon == PLUS) {
            c.drawLine(x - s * 0.8f, y, x + s * 0.8f, y, p); c.drawLine(x, y - s * 0.8f, x, y + s * 0.8f, p);
        } else {
            path.addCircle(x, y, s * 0.9f, Path.Direction.CW);
            Path cut = new Path();
            cut.addCircle(x + s * 0.55f, y - s * 0.4f, s * 0.75f, Path.Direction.CW);
            path.op(cut, Path.Op.DIFFERENCE);
            c.drawPath(path, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setFakeBoldText(false);
    }

    private void focusPanel(LinearLayout column) {
        Button dnd = tileButton("quietmode"), mute = tileButton("mute");
        if (dnd != null) pill(column, MOON, "Jangan Ganggu", dnd);
        pill(column, BED, "Tidur (sampai 07.00)", new Button() {
            boolean on() { return zenMode(sysui) == 3; }
            void press() {
                try {
                    if (on()) {
                        android.app.NotificationManager nm = (android.app.NotificationManager) sysui.getSystemService(Context.NOTIFICATION_SERVICE);
                        android.app.NotificationManager.class.getMethod("setZenMode", int.class, android.net.Uri.class, String.class).invoke(nm, 0, null, "HyperCC");
                        return;
                    }
                    java.util.Calendar now = java.util.Calendar.getInstance();
                    int minutes = 7 * 60 - (now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE));
                    zen(3, minutes > 0 ? minutes : minutes + 24 * 60);
                } catch (Exception e) { out.line("CONTROL sleep FAILED: " + Stage4.chain(e)); }
            }
        });
        if (mute != null) pill(column, BELL_OFF, "Senyap", mute);
        pill(column, PLUS, "Pengaturan Fokus", new Button() {
            boolean on() { return false; }
            void press() { listener.openSettings("android.settings.ZEN_MODE_SETTINGS"); }
        });
    }

    /** Drives the real SystemUI tile; null when this phone has no such tile. */
    private Button tileButton(String spec) {
        try {
            Object found = Tiles.map(Tiles.realHost(sysui)).get(spec);
            if (found == null) found = Cards.REAL.get(spec);
            if (found == null) {
                found = Tiles.create(Tiles.realHost(sysui), spec);
                if (found != null) Cards.REAL.put(spec, found);
            }
            if (found == null) { out.line("CONTROL tile not found: " + spec); return null; }
            final Object tile = found;
            tiles.add(tile);
            try { Tiles.method(tile.getClass(), "setListening", Object.class, boolean.class).invoke(tile, this, true); } catch (Throwable ignored) { }
            try { Tiles.method(tile.getClass(), "refreshState").invoke(tile); } catch (Throwable ignored) { }
            return new Button() {
                boolean on() {
                    try { return Integer.valueOf(2).equals(GroupCard.value(Tiles.method(tile.getClass(), "getState").invoke(tile), "state")); }
                    catch (Exception e) { return false; }
                }
                void press() {
                    try { Tiles.method(tile.getClass(), "click").invoke(tile); }
                    catch (Exception e) { out.line("CONTROL click FAILED: " + Stage4.chain(e)); }
                }
            };
        } catch (Throwable t) { out.line("CONTROL " + spec + " FAILED: " + Stage4.chain(t)); return null; }
    }

    private LinearLayout row(LinearLayout column, int top) {
        LinearLayout row = new LinearLayout(sysui);
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        column.addView(row, lp);
        return row;
    }

    private Toggle toggle(int icon, Button b, boolean pill) {
        Toggle t = new Toggle(icon, b, pill);
        t.setOnClickListener(this);
        b.view = t;
        buttons.add(b);
        return t;
    }

    private void round(LinearLayout row, int icon, String caption, Button b) {
        LinearLayout cell = new LinearLayout(sysui);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.addView(toggle(icon, b, false), new LinearLayout.LayoutParams(dp(60), dp(60)));
        TextView text = new TextView(sysui);
        text.setText(caption); text.setTextSize(11); text.setTextColor(0xFFFFFFFF); text.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(-2, -2);
        below.topMargin = dp(8);
        cell.addView(text, below);
        row.addView(cell, new LinearLayout.LayoutParams(dp(92), -2));
    }

    private void pill(LinearLayout column, int icon, String text, Button b) {
        Toggle t = toggle(icon, b, true);
        t.setText(text); t.setTextSize(14);
        t.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        t.setPadding(dp(62), 0, dp(12), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(56));
        lp.topMargin = dp(10);
        column.addView(t, lp);
    }

    private int dp(int v) { return Math.round(v * d); }

    private void setVolume(final int stream, final float value) {
        work.post(new Runnable() {
            @Override public void run() {
                try { audio.setStreamVolume(stream, Math.round(value * audio.getStreamMaxVolume(stream)), 0); }
                catch (Throwable t) { out.line("CONTROL volume " + stream + " FAILED: " + t); }
            }
        });
    }

    @Override public void onClick(View v) {
        if (v == this) { listener.closed(); return; }
        for (Button b : buttons) {
            if (b.view != v) continue;
            try { b.press(); b.update(); } catch (Throwable t) { out.line("CONTROL press FAILED: " + Stage4.chain(t)); }
            return;
        }
    }

    @Override public void run() {
        for (Button b : buttons) b.update();
        for (Bar b : bars) b.sync();
        postDelayed(this, 400);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(this); }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(this);
        for (Object tile : tiles) {
            try { Tiles.method(tile.getClass(), "setListening", Object.class, boolean.class).invoke(tile, this, false); } catch (Throwable ignored) { }
        }
        super.onDetachedFromWindow();
    }
}
