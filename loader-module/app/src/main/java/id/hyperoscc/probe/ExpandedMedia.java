package id.hyperoscc.probe;

import android.animation.*;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** v0.39.60: the media card grows into a large player (cover, position, buttons, volume). Plain views, no plugin classes. */
final class ExpandedMedia extends FrameLayout {
    private final Media media;
    private final View panel;
    private final Runnable onGone, onDismiss;
    private final float d;
    private final LinearLayout box;
    private final ImageView cover;
    private final TextView title, artist, at, left;
    private final SeekBar seek, volume;
    private final Glyph play;
    private final AudioManager audio;
    private ValueAnimator anim;
    private boolean seeking, sliding, closing, gone;
    private float p;
    private String coverKey;
    // v0.59.17: tap or hold = popup that grows out of the card; null = the swipe-up page
    private final View from;
    private final boolean land;
    private LinearLayout headRow, keyRow;
    private final float[] src = new float[4]; // card rect relative to the box: x, y, width, height
    private final Rect clip = new Rect();
    private float radius;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (anim == null || !anim.isRunning()) refresh(); // binder calls stay out of the animation frames
            postDelayed(this, 500);
        }
    };

    ExpandedMedia(Context c, Media m, View panel, final boolean dragged, View from, Runnable onGone, Runnable onDismiss) {
        super(c);
        this.from = from;
        this.media = m; this.panel = panel; this.onGone = onGone; this.onDismiss = onDismiss;
        d = c.getResources().getDisplayMetrics().density;
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { if (popup()) close(); else dismiss(); } });

        int sw = c.getResources().getDisplayMetrics().widthPixels, sh = c.getResources().getDisplayMetrics().heightPixels;
        land = sw > sh; // landscape: cover on the left, controls on the right
        int side = land ? Math.min(Math.round(sw * 0.30f), sh - dp(96))
                : Math.min(Math.round(sw * (from == null ? 0.71f : 0.80f)) - dp(32), sh - dp(370));
        int colW = land ? Math.min(dp(320), sw - side - dp(96)) : 0;
        box = new LinearLayout(c);
        box.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        box.setGravity(land ? Gravity.CENTER_VERTICAL : Gravity.TOP);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackground(round(0xD91C1C1E, 32));
        box.setClickable(true); // taps inside do not close

        cover = new ImageView(c);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(round(0x22FFFFFF, 20));
        cover.setClipToOutline(true);
        cover.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { media.launchPlayer(); } });
        box.addView(cover, side, side);
        LinearLayout col = box;
        if (land) {
            col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(colW, -2);
            cp.leftMargin = dp(16);
            box.addView(col, cp);
        }

        LinearLayout head = row();
        headRow = head;
        LinearLayout names = new LinearLayout(c);
        names.setOrientation(LinearLayout.VERTICAL);
        title = text(16, 0xFFFFFFFF);
        artist = text(14, 0x99FFFFFF);
        names.addView(title); names.addView(artist);
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        TextView more = text(22, 0xFFFFFFFF);
        more.setText("⋯");
        more.setPadding(dp(12), 0, 0, 0);
        more.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { media.openOutput(); } });
        head.addView(more);
        col.addView(head, space(14));

        seek = bar(1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { }
            @Override public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                MediaController mc = media.session();
                long len = duration(mc);
                if (len > 0) mc.getTransportControls().seekTo(len * s.getProgress() / 1000);
            }
        });
        col.addView(seek, space(8));
        LinearLayout times = row();
        at = text(11, 0x88FFFFFF); left = text(11, 0x88FFFFFF);
        left.setGravity(Gravity.END);
        times.addView(at, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(times, space(0));

        LinearLayout keys = row();
        keyRow = keys;
        play = new Glyph(c, 0);
        for (final Glyph g : new Glyph[] { new Glyph(c, -1), play, new Glyph(c, 1) }) {
            g.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (g.kind == 0) media.toggle(); else media.step(g.kind > 0);
                postDelayed(new Runnable() { @Override public void run() { refresh(); } }, 150);
            } });
            keys.addView(g, new LinearLayout.LayoutParams(0, dp(56), 1));
        }
        col.addView(keys, space(8));

        volume = bar(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); }
            @Override public void onStartTrackingTouch(SeekBar s) { sliding = true; }
            @Override public void onStopTrackingTouch(SeekBar s) { sliding = false; }
        });
        LinearLayout vol = row();
        vol.addView(new Glyph(c, 2), dp(18), dp(28));
        vol.addView(volume, new LinearLayout.LayoutParams(0, -2, 1));
        vol.addView(new Glyph(c, 3), dp(18), dp(28));
        col.addView(vol, space(8));

        TextView output = text(13, 0xDDFFFFFF);
        String name = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name");
        output.setText("\u25CE  " + (name == null ? android.os.Build.MODEL : name));
        output.setPadding(dp(16), dp(8), dp(16), dp(8));
        output.setBackground(round(0x26FFFFFF, 20));
        output.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { media.openOutput(); } });
        LinearLayout.LayoutParams pill = new LinearLayout.LayoutParams(-2, -2);
        pill.gravity = Gravity.CENTER_HORIZONTAL; pill.topMargin = dp(12);
        col.addView(output, pill);

        addView(box, new LayoutParams(land ? side + colW + dp(48) : side + dp(32), -2, Gravity.CENTER));
        box.setAlpha(0f);
        refresh();
        postDelayed(tick, 500);
        box.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                box.getViewTreeObserver().removeOnPreDrawListener(this);
                measureSource();
                frame(0f);
                if (!dragged) postOnAnimation(new Runnable() { @Override public void run() { animateTo(1f, 480, null); } });
                else frame(p);
                return true;
            }
        });
    }

    /** Tap on empty space or swipe up: the whole control center closes, without going back to the panel first. */
    private void dismiss() {
        if (closing) return;
        closing = true;
        if (anim != null) { anim.removeAllListeners(); anim.cancel(); }
        panel.setVisibility(View.INVISIBLE); // v0.39.65: the close animation brought the shifted panel back over the player
        // v0.39.91: finish well before the window is removed (about 280 ms), it used to vanish while still visible
        animate().alpha(0f).translationY(-0.12f * getHeight()).setDuration(150);
        onDismiss.run();
    }

    void close() {
        if (closing) return;
        closing = true;
        animateTo(0f, 420, new Runnable() { @Override public void run() { remove(); } });
    }

    void remove() {
        if (gone) return;
        gone = closing = true;
        removeCallbacks(tick);
        if (anim != null) { anim.removeAllListeners(); anim.cancel(); } // cancel() would otherwise run the close end action
        panel.setAlpha(1f); panel.setTranslationY(0f); panel.setVisibility(View.VISIBLE);
        panel.setLayerType(View.LAYER_TYPE_NONE, null);
        panel.setScaleX(1f); panel.setScaleY(1f);
        if (from != null) from.setAlpha(1f);
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        onGone.run();
    }

    /** Finger on the page: 0 = panel, 1 = player. */
    void drag(float v) {
        if (gone) return;
        if (anim != null) { anim.removeAllListeners(); anim.cancel(); } // cancel() would otherwise run the close end action
        closing = false;
        panel.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        frame(Math.max(0f, Math.min(1f, v)));
    }

    /** Finger lifted. velocity is in pixels per second, positive = downwards. A flick wins over the position. */
    void release(float velocity) {
        boolean open = Math.abs(velocity) > 600 * d ? velocity < 0 : p > 0.5f;
        if (open) animateTo(1f, 360, null); else close();
    }

    /** How far the finger travels for a whole page: the player follows it one to one. */
    float travel() { return Math.max(1, panel.getHeight()) * 0.55f; }

    float position() { return p; }
    boolean popup() { return from != null; }

    private void measureSource() {
        if (from == null || !from.isAttachedToWindow()) return;
        int[] a = new int[2], b = new int[2];
        from.getLocationOnScreen(a); box.getLocationOnScreen(b);
        src[0] = a[0] - b[0]; src[1] = a[1] - b[1]; src[2] = from.getWidth(); src[3] = from.getHeight();
        box.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(clip, radius); }
        });
        box.setClipToOutline(true);
    }

    private static float mix(float a, float b, float v) { return a + (b - a) * v; }

    private final float[] pose = new float[6];

    /** The card's rectangle grows into the popup; cover, title and buttons travel from their places on the card. */
    private void morph(float v, float c) {
        float w = box.getWidth(), h = box.getHeight();
        // v0.59.19: every style moves the popup with the same maths as the panel; only "Bawaan" grows out of the card
        int style = Gallery.openStyle();
        if (style != OpenAnim.PLUGIN) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            OpenAnim.item(style, v, box.getLeft(), box.getTop(), w, h, dm.widthPixels, dm.heightPixels, d, pose);
            box.setPivotX(pose[1]); box.setPivotY(pose[2]);
            box.setScaleX(pose[0]); box.setScaleY(pose[0]);
            box.setTranslationX(pose[3]); box.setTranslationY(pose[4]);
            box.setAlpha(pose[5]);
            clip.set(0, 0, Math.round(w), Math.round(h));
            radius = 32 * d;
            box.invalidateOutline();
        } else if (src[2] <= 0 || land) { // landscape, or the card is unknown: grow from the middle
            box.setScaleX(0.85f + 0.15f * v); box.setScaleY(0.85f + 0.15f * v);
            box.setAlpha(Math.min(1f, c * 2f));
        } else {
            box.setTranslationX(src[0] * (1f - v)); box.setTranslationY(src[1] * (1f - v));
            clip.set(0, 0, Math.round(mix(src[2], w, v)), Math.round(mix(src[3], h, v)));
            radius = mix(24 * d, 32 * d, c);
            box.invalidateOutline();
            float over = 1f + Math.max(0f, v - 1f) * 0.6f; // the clip cannot exceed the box, so the bounce is a scale
            box.setPivotX(w / 2f); box.setPivotY(h / 2f);
            box.setScaleX(over); box.setScaleY(over);
            box.setAlpha(Math.min(1f, c / 0.15f));
            float pad = box.getPaddingLeft(), side = Math.max(1, cover.getWidth());
            float small = mix(src[2] * 0.30f / side, 1f, v), k = mix(src[2] / Math.max(1f, w), 1f, v);
            cover.setPivotX(0); cover.setPivotY(0);
            cover.setScaleX(small); cover.setScaleY(small);
            cover.setTranslationX((src[2] * 0.09f - pad) * (1f - v)); cover.setTranslationY((src[2] * 0.09f - pad) * (1f - v));
            for (int i = 1; i < box.getChildCount(); i++) {
                View child = box.getChildAt(i);
                if (child == headRow || child == keyRow) {
                    float y = src[3] * (child == headRow ? 0.48f : 0.68f);
                    child.setPivotX(0); child.setPivotY(0);
                    child.setScaleX(k); child.setScaleY(k);
                    child.setTranslationX((pad * k - pad) * (1f - c)); child.setTranslationY((y - child.getTop()) * (1f - v));
                } else {
                    child.setTranslationY(-0.12f * h * (1f - v));
                    child.setAlpha(Math.max(0f, (c - 0.45f) / 0.55f));
                }
            }
        }
        // v0.59.20: hide the card only when the popup grows out of it, and cross-fade so there is never an empty hole
        if (from != null) from.setAlpha(style == OpenAnim.PLUGIN ? Math.max(0f, 1f - c / 0.15f) : 1f);
        // v0.59.20: no scaling here, a shrunk panel showed the edges of its dim as a frame above the card
        panel.setAlpha(Math.max(0f, 1f - c * 1.4f));
    }

    private float startX, startY, startP;
    private boolean paging;
    private VelocityTracker tracker;

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        float x = e.getRawX(), y = e.getRawY();
        if (act == MotionEvent.ACTION_DOWN) {
            startX = x; startY = y; startP = p; paging = false;
            if (tracker != null) tracker.recycle();
            tracker = VelocityTracker.obtain();
        }
        if (tracker != null) { // screen coordinates, the view itself does not move but its children do
            MotionEvent copy = MotionEvent.obtain(e); copy.setLocation(x, y); tracker.addMovement(copy); copy.recycle();
        }
        float dy = y - startY;
        if (!paging && act == MotionEvent.ACTION_MOVE && !seeking && !sliding
                && dy > ViewConfiguration.get(getContext()).getScaledTouchSlop() && dy > Math.abs(x - startX) * 1.2f) {
            paging = true;
            MotionEvent cancel = MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel); cancel.recycle();
        }
        if (!paging && act == MotionEvent.ACTION_UP && !seeking && !sliding
                && -dy > 60 * d && -dy > Math.abs(x - startX) * 1.2f) {
            MotionEvent cancel = MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel); cancel.recycle();
            dismiss();
            return true;
        }
        if (!paging) { super.dispatchTouchEvent(e); return true; }
        if (act == MotionEvent.ACTION_MOVE) drag(startP - dy / travel());
        else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            tracker.computeCurrentVelocity(1000);
            paging = false;
            release(tracker.getYVelocity());
        }
        return true;
    }

    private void animateTo(float to, final long ms, final Runnable end) {
        if (gone) return;
        if (anim != null) { anim.removeAllListeners(); anim.cancel(); } // cancel() would otherwise run the close end action
        boolean opening = to > 0.5f;
        long time = ms;
        TimeInterpolator curve = spring(ms / 1000f, opening);
        // v0.59.18: the popup follows the "Animasi buka" setting; "Bawaan" keeps the curve above
        int style = popup() ? Gallery.openStyle() : OpenAnim.PLUGIN;
        if (style == OpenAnim.NONE) time = 0;
        else if (style != OpenAnim.PLUGIN) {
            time = new int[] { 0, 480, 340, 460, 560, 280 }[style];
            if (!opening) time = 300; // the panel closes with one quick spring, without bounce, in every style
            curve = styled(time / 1000f, opening ? OpenAnim.SPEED[style] : 26f, opening ? OpenAnim.DAMP[style] : 1f);
        }
        anim = ValueAnimator.ofFloat(p, to);
        anim.setDuration(time);
        anim.setInterpolator(curve);
        panel.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { frame((Float) a.getAnimatedValue()); }
        });
        if (end != null) anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { end.run(); }
        });
        anim.start();
    }

    /** Damped spring with the speed and bounce of a panel opening style. */
    private static TimeInterpolator styled(final float seconds, final float w, final float z) {
        return new TimeInterpolator() {
            @Override public float getInterpolation(float f) {
                if (f >= 1f) return 1f;
                double t = f * seconds;
                if (z >= 1f) return (float) (1 - (1 + w * t) * Math.exp(-w * t));
                double wd = w * Math.sqrt(1 - z * z);
                return (float) (1 - Math.exp(-z * w * t) * (Math.cos(wd * t) + z * w / wd * Math.sin(wd * t)));
            }
        };
    }

    /** Spring curve: opening has a very small overshoot, closing has none. */
    private static TimeInterpolator spring(final float seconds, final boolean bouncy) {
        return new TimeInterpolator() {
            @Override public float getInterpolation(float f) {
                if (f >= 1f) return 1f;
                double t = f * seconds;
                if (!bouncy) return (float) (1 - (1 + 22 * t) * Math.exp(-22 * t));
                double w = 18, z = 0.82, wd = w * Math.sqrt(1 - z * z);
                return (float) (1 - Math.exp(-z * w * t) * (Math.cos(wd * t) + z * w / wd * Math.sin(wd * t)));
            }
        };
    }

    /** As in the reference: a vertical page change. The panel leaves upwards while the player rises from below. */
    private void frame(float v) {
        p = v;
        float c = Math.max(0f, Math.min(1f, v)), h = Math.max(1, panel.getHeight()), rest = -0.06f * h;
        if (popup()) morph(v, c);
        else {
        box.setTranslationY(rest + (1f - v) * 0.55f * h);
        box.setScaleX(0.88f + 0.12f * v); box.setScaleY(0.88f + 0.12f * v);
        box.setAlpha(Math.max(0f, Math.min(1f, (c - 0.15f) / 0.55f)));
        panel.setTranslationY(-0.45f * h * v);
        panel.setAlpha(Math.max(0f, 1f - c * 1.6f));
        }
        // v0.39.91: alpha alone did not keep it hidden, the shifted grid showed up over the player during the close swipe
        panel.setVisibility(c > 0.995f ? View.INVISIBLE : View.VISIBLE);
        shade = c;
        shadeBackground();
        if (getParent() instanceof Live.LiveRoot) ((Live.LiveRoot) getParent()).strip(panel);
    }

    private void refresh() {
        if (p > 0.995f) panel.setVisibility(View.INVISIBLE);
        MediaController mc = media.session();
        MediaMetadata m = mc == null ? null : mc.getMetadata();
        CharSequence t = m == null ? null : m.getText(MediaMetadata.METADATA_KEY_TITLE);
        CharSequence a = m == null ? null : m.getText(MediaMetadata.METADATA_KEY_ARTIST);
        title.setText(t == null ? "Tidak ada riwayat pemutaran" : t);
        artist.setText(a == null ? "" : a);
        Bitmap art = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null && m != null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        String key = title.getText() + "|" + (art != null);
        if (!key.equals(coverKey)) { coverKey = key; cover.setImageBitmap(art); ambient(art); }
        play.playing = media.isPlaying();
        play.invalidate();
        long len = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION), pos = 0;
        PlaybackState s = mc == null ? null : mc.getPlaybackState();
        if (s != null) {
            pos = s.getPosition();
            if (s.getState() == PlaybackState.STATE_PLAYING)
                pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        }
        pos = Math.max(0, len > 0 ? Math.min(pos, len) : pos);
        seek.setEnabled(len > 0 && s != null && (s.getActions() & PlaybackState.ACTION_SEEK_TO) != 0);
        if (!seeking) seek.setProgress(len > 0 ? (int) (pos * 1000 / len) : 0);
        at.setText(len > 0 ? clock(pos) : "--:--");
        left.setText(len > 0 ? "-" + clock(len - pos) : "--:--");
        if (!sliding) volume.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
    }

    private static long duration(MediaController mc) {
        MediaMetadata m = mc == null ? null : mc.getMetadata();
        return m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }
    private static String clock(long ms) { long s = ms / 1000; return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60; }
    private int dp(int v) { return Math.round(v * d); }
    private android.graphics.drawable.BitmapDrawable ambient;
    private float shade; // 0 panel .. 1 player

    /** v0.39.93: the blur around the card takes the cover's colours: the cover shrunk to a few pixels and stretched smoothly. */
    private void ambient(Bitmap art) {
        ambient = null;
        try {
            if (art != null) {
                Bitmap soft = art.copy(Bitmap.Config.ARGB_8888, false); // some players hand out hardware bitmaps
                Bitmap tiny = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(soft, 32, 32, true), 4, 6, true);
                ambient = new android.graphics.drawable.BitmapDrawable(getResources(), Bitmap.createScaledBitmap(tiny, 32, 64, true));
                // v0.39.94: a bit more colour and less darkening (picked from the comparison: "Sedikit")
                ColorMatrix tone = new ColorMatrix(), dim = new ColorMatrix();
                tone.setSaturation(1.2f);
                dim.setScale(0.87f, 0.87f, 0.87f, 1f);
                tone.postConcat(dim);
                ambient.setColorFilter(new ColorMatrixColorFilter(tone));
            }
        } catch (Throwable ignored) { } // keep the plain dim
        shadeBackground();
    }

    private void shadeBackground() {
        if (ambient == null) { setBackgroundColor(Math.round(0x33 * shade) << 24); return; }
        ambient.setAlpha(Math.round(0xE6 * shade));
        if (getBackground() != ambient) setBackground(ambient);
    }

    private GradientDrawable round(int color, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(r * d); return g; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(getContext()); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private LinearLayout.LayoutParams space(int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(top); return l; }
    private TextView text(int sp, int color) {
        TextView t = new TextView(getContext());
        t.setTextSize(sp); t.setTextColor(color); t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    private SeekBar bar(int max) {
        SeekBar s = new SeekBar(getContext());
        s.setMax(max);
        android.graphics.drawable.LayerDrawable bars = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {
            round(0x44FFFFFF, 3), new android.graphics.drawable.ClipDrawable(round(0xFFFFFFFF, 3), Gravity.LEFT, 1) });
        bars.setId(0, android.R.id.background); bars.setId(1, android.R.id.progress);
        for (int i = 0; i < 2; i++) { bars.setLayerHeight(i, dp(5)); bars.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL); }
        s.setProgressDrawable(bars);
        s.setThumb(null);
        s.setPadding(dp(8), dp(8), dp(8), dp(8));
        return s;
    }

    /** Previous (-1), play/pause (0), next (1), drawn so no icon resources are needed. */
    private static final class Glyph extends View {
        final int kind;
        boolean playing;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Glyph(Context c, int kind) { super(c); this.kind = kind; paint.setColor(0xFFFFFFFF); }
        @Override protected void onDraw(Canvas c) {
            float u = getHeight() / 5f;
            c.translate(getWidth() / 2f, getHeight() / 2f);
            if (kind >= 2) { // speaker: 2 muted, 3 loud
                float a = getWidth() / 6f;
                c.drawRect(-2 * a, -a * 0.7f, -a, a * 0.7f, paint);
                Path cone = new Path();
                cone.moveTo(-a, -a * 0.7f); cone.lineTo(a * 0.4f, -a * 1.8f); cone.lineTo(a * 0.4f, a * 1.8f); cone.lineTo(-a, a * 0.7f); cone.close();
                c.drawPath(cone, paint);
                paint.setStrokeWidth(a * 0.45f);
                if (kind == 2) { c.drawLine(a, -a * 0.8f, 2.4f * a, a * 0.8f, paint); c.drawLine(a, a * 0.8f, 2.4f * a, -a * 0.8f, paint); }
                else { c.drawLine(1.2f * a, -a, 1.2f * a, a, paint); c.drawLine(2.2f * a, -1.6f * a, 2.2f * a, 1.6f * a, paint); }
            } else if (kind == 0 && playing) {
                c.drawRect(-u, -u, -u * 0.3f, u, paint);
                c.drawRect(u * 0.3f, -u, u, u, paint);
            } else if (kind == 0) tri(c, -u * 0.7f, u * 1.7f, u * 1.1f);
            else { c.scale(kind, 1); tri(c, -u * 1.3f, u * 1.3f, u * 0.8f); tri(c, 0, u * 1.3f, u * 0.8f); }
        }
        private void tri(Canvas c, float x, float w, float h) {
            Path p = new Path();
            p.moveTo(x, -h); p.lineTo(x + w, 0); p.lineTo(x, h); p.close();
            c.drawPath(p, paint);
        }
    }
}
