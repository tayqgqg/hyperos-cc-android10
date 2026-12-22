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
    private final View card, panel;
    private final Runnable onGone;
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
    private final Rect from = new Rect(); // the small card on screen, taken before the panel is scaled
    private final Rect clip = new Rect();
    private String coverKey;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (anim == null || !anim.isRunning()) refresh(); // binder calls stay out of the animation frames
            postDelayed(this, 500);
        }
    };

    ExpandedMedia(Context c, Media m, View card, View panel, Runnable onGone) {
        super(c);
        this.media = m; this.card = card; this.panel = panel; this.onGone = onGone;
        d = c.getResources().getDisplayMetrics().density;
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { close(); } });

        int sw = c.getResources().getDisplayMetrics().widthPixels, sh = c.getResources().getDisplayMetrics().heightPixels;
        int side = Math.min(sw - dp(88), sh - dp(330));
        box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        box.setBackground(round(0xD9303034, 32));
        box.setClickable(true); // taps inside do not close
        box.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(clip, 32 * d); }
        });
        box.setClipToOutline(true);
        int[] xy = new int[2];
        card.getLocationOnScreen(xy);
        from.set(xy[0], xy[1], xy[0] + card.getWidth(), xy[1] + card.getHeight());

        cover = new ImageView(c);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(round(0x22FFFFFF, 20));
        cover.setClipToOutline(true);
        cover.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { media.launchPlayer(); } });
        box.addView(cover, side, side);

        LinearLayout head = row();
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
        box.addView(head, space(14));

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
        box.addView(seek, space(8));
        LinearLayout times = row();
        at = text(11, 0x88FFFFFF); left = text(11, 0x88FFFFFF);
        left.setGravity(Gravity.END);
        times.addView(at, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(times, space(0));

        LinearLayout keys = row();
        play = new Glyph(c, 0);
        for (final Glyph g : new Glyph[] { new Glyph(c, -1), play, new Glyph(c, 1) }) {
            g.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (g.kind == 0) media.toggle(); else media.step(g.kind > 0);
                postDelayed(new Runnable() { @Override public void run() { refresh(); } }, 150);
            } });
            keys.addView(g, new LinearLayout.LayoutParams(0, dp(56), 1));
        }
        box.addView(keys, space(8));

        volume = bar(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); }
            @Override public void onStartTrackingTouch(SeekBar s) { sliding = true; }
            @Override public void onStopTrackingTouch(SeekBar s) { sliding = false; }
        });
        box.addView(volume, space(8));

        addView(box, new LayoutParams(side + dp(40), -2, Gravity.CENTER));
        box.setAlpha(0f);
        refresh();
        postDelayed(tick, 500);
        box.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                box.getViewTreeObserver().removeOnPreDrawListener(this);
                frame(0f);
                postOnAnimation(new Runnable() { @Override public void run() { animateTo(1f, 460, null); } });
                return true;
            }
        });
    }

    void close() {
        if (closing) return;
        closing = true;
        animateTo(0f, 360, new Runnable() { @Override public void run() { remove(); } });
    }

    void remove() {
        if (gone) return;
        gone = closing = true;
        removeCallbacks(tick);
        if (anim != null) anim.cancel();
        panel.setAlpha(1f); panel.setScaleX(1f); panel.setScaleY(1f);
        panel.setLayerType(View.LAYER_TYPE_NONE, null);
        card.setAlpha(1f);
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        onGone.run();
    }

    private void animateTo(float to, final long ms, final Runnable end) {
        if (gone) return;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(p, to);
        anim.setDuration(ms);
        anim.setInterpolator(spring(ms / 1000f, to > 0.5f));
        panel.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { frame((Float) a.getAnimatedValue()); }
        });
        if (end != null) anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { end.run(); }
        });
        anim.start();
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

    /** 0 = the small card, 1 = the large player. The container grows (nothing is stretched), the cover scales evenly, controls follow. */
    private void frame(float v) {
        p = v;
        if (box.getWidth() == 0) return;
        int[] me = new int[2];
        getLocationOnScreen(me);
        float k = 1f - v;
        box.setTranslationX((from.left - me[0] - box.getLeft()) * k);
        box.setTranslationY((from.top - me[1] - box.getTop()) * k);
        clip.set(0, 0, Math.round(from.width() * k + box.getWidth() * v), Math.round(from.height() * k + box.getHeight() * v));
        box.invalidateOutline();
        box.setAlpha(Math.max(0f, Math.min(1f, v * 8f)));
        float scale = from.width() * k / Math.max(1, cover.getWidth()) + v;
        cover.setPivotX(0); cover.setPivotY(0);
        cover.setScaleX(scale); cover.setScaleY(scale);
        cover.setTranslationX(-box.getPaddingLeft() * k);
        cover.setTranslationY(-box.getPaddingTop() * k);
        for (int i = 1; i < box.getChildCount(); i++) { // one after another
            float in = Math.max(0f, Math.min(1f, (v - 0.35f - 0.07f * i) / 0.3f));
            box.getChildAt(i).setAlpha(in);
            box.getChildAt(i).setTranslationY((1f - in) * dp(18));
        }
        float c = Math.max(0f, Math.min(1f, v));
        card.setAlpha(0f);
        panel.setAlpha(1f - c);
        panel.setScaleX(1f - 0.07f * c); panel.setScaleY(1f - 0.07f * c);
        setBackgroundColor(Math.round(0x66 * c) << 24);
    }

    private void refresh() {
        MediaController mc = media.session();
        MediaMetadata m = mc == null ? null : mc.getMetadata();
        CharSequence t = m == null ? null : m.getText(MediaMetadata.METADATA_KEY_TITLE);
        CharSequence a = m == null ? null : m.getText(MediaMetadata.METADATA_KEY_ARTIST);
        title.setText(t == null ? "Tidak ada riwayat pemutaran" : t);
        artist.setText(a == null ? "" : a);
        Bitmap art = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null && m != null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        String key = title.getText() + "|" + (art != null);
        if (!key.equals(coverKey)) { coverKey = key; cover.setImageBitmap(art); }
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
        s.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        s.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x66FFFFFF));
        s.setThumbTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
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
            if (kind == 0 && playing) {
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
