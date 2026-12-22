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
        boolean round;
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
        private final String label;
        private final int stream; // -1 = brightness
        private float value;
        private boolean held;

        Bar(String label, int stream) { super(sysui); this.label = label; this.stream = stream; sync(); }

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
            paint.setColor(0xFF2B7BFF); paint.setTextAlign(Paint.Align.CENTER); paint.setTextSize(11 * d);
            c.drawText(label, w / 2f, h - 22 * d, paint);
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
        Bar bar = new Bar("\u2600", -1);
        bars.add(bar);
        column.addView(bar, new LinearLayout.LayoutParams(dp(120), dp(320)));
        LinearLayout row = row(column, 36);
        round(row, "Otomatis", new Button() {
            boolean on() { return Settings.System.getInt(sysui.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1; }
            void press() { Settings.System.putInt(sysui.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, on() ? 0 : 1); }
        });
        // v0.39.87: prefer SystemUI's own dark mode tile; UiModeManager only when there is none
        Button dark = tileButton("night");
        if (dark != null) round(row, "Gelap", dark);
        else round(row, "Gelap", new Button() {
            private final UiModeManager ui = (UiModeManager) sysui.getSystemService(Context.UI_MODE_SERVICE);
            boolean on() { return ui.getNightMode() == UiModeManager.MODE_NIGHT_YES; }
            void press() { ui.setNightMode(on() ? UiModeManager.MODE_NIGHT_NO : UiModeManager.MODE_NIGHT_YES); }
        });
        Button reading = tileButton("papermode");
        if (reading != null) round(row, "Baca", reading);
    }

    private void volumePanel(LinearLayout column) {
        LinearLayout row = row(column, 0);
        String[] labels = { "Media", "Dering", "Alarm", "Notif" };
        int[] streams = { AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION };
        for (int i = 0; i < 4; i++) {
            Bar bar = new Bar(labels[i], streams[i]);
            bars.add(bar);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(58), dp(220));
            lp.setMargins(dp(6), 0, dp(6), 0);
            row.addView(bar, lp);
        }
        Button mute = tileButton("mute"), dnd = tileButton("quietmode");
        if (mute != null) pill(column, "Senyap", mute);
        if (dnd != null) pill(column, "Jangan Ganggu", dnd);
    }

    private void focusPanel(LinearLayout column) {
        Button dnd = tileButton("quietmode"), mute = tileButton("mute");
        if (dnd != null) pill(column, "\u263e   Jangan Ganggu", dnd);
        if (mute != null) pill(column, "Senyap", mute);
        pill(column, "+   Pengaturan Fokus", new Button() {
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

    private void add(LinearLayout parent, String text, Button b, LinearLayout.LayoutParams lp) {
        b.view = new TextView(sysui);
        b.view.setText(text);
        b.view.setTextSize(b.round ? 11 : 14);
        b.view.setGravity(Gravity.CENTER);
        b.view.setOnClickListener(this);
        buttons.add(b);
        parent.addView(b.view, lp);
    }

    private void round(LinearLayout row, String text, Button b) {
        b.round = true;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(68), dp(68));
        lp.setMargins(dp(10), 0, dp(10), 0);
        add(row, text, b, lp);
    }

    private void pill(LinearLayout column, String text, Button b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(56));
        lp.topMargin = dp(12);
        add(column, text, b, lp);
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
