package id.hyperoscc.probe;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.SoundPool;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Play the notification sound each time silent mode is switched off while the panel is open.
 * It follows the notification volume. Off: marker files/hypercc_nobellsound.
 * v0.59.32: the ringer mode is read while the panel is up. The ringer broadcast used before is replaced by a newer one
 * while it waits to be delivered, so quick taps on the bell lost some of the changes.
 * v0.59.33: the sound is loaded ahead into a SoundPool, so it starts at once and can restart on every tap.
 */
final class BellSound {
    private final Context context;
    private final Contract.Sink out;
    private final AudioManager audio;
    private int openNo = -1, mode;
    private long readAt;
    private Ringtone tone; // only when the SoundPool cannot take the file
    private final SoundPool pool;
    private Uri loaded;
    private int sample, stream;
    private boolean ready, wanted;

    BellSound(Context context, Contract.Sink out) {
        this.context = context;
        this.out = out;
        this.audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        this.pool = new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(attributes()).build();
        pool.setOnLoadCompleteListener(new SoundPool.OnLoadCompleteListener() {
            @Override public void onLoadComplete(SoundPool p, int id, int status) {
                if (id != sample) return;
                ready = status == 0;
                if (!ready) { BellSound.this.out.line("BELL load status " + status); sample = 0; }
                if (wanted) { wanted = false; play(); }
            }
        });
    }

    private static AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build();
    }

    /** Load the default notification sound, again when the person picked another one. */
    private void load() {
        Uri uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION);
        if (uri == null ? loaded == null : uri.equals(loaded)) return;
        if (sample != 0) pool.unload(sample);
        sample = 0; ready = false; wanted = false; loaded = uri;
        if (uri == null) return;
        try {
            android.content.res.AssetFileDescriptor file = context.getContentResolver().openAssetFileDescriptor(uri, "r");
            try {
                long length = file.getLength() < 0 ? file.getParcelFileDescriptor().getStatSize() : file.getLength();
                sample = pool.load(file.getFileDescriptor(), file.getStartOffset(), length, 1);
            } finally { file.close(); }
        } catch (Exception e) { out.line("BELL load FAILED: " + e); }
    }

    /** Main thread, every frame while the panel window is up. open = which opening of the panel this is. */
    void tick(int open) {
        long t = SystemClock.uptimeMillis();
        if (open == openNo && t - readAt < 60) return;
        readAt = t;
        try {
            int now = audio.getRingerMode();
            // a change made while the panel was closed stays quiet; MIUI's silent mode can report VIBRATE
            boolean unmuted = open == openNo && mode != AudioManager.RINGER_MODE_NORMAL && now == AudioManager.RINGER_MODE_NORMAL;
            if (open == openNo && now != mode) out.line("BELL ringer " + mode + " -> " + now);
            if (open != openNo) load();
            openNo = open;
            mode = now;
            if (unmuted) play();
        } catch (Throwable e) { out.line("BELL FAILED: " + e); }
    }

    private void play() {
        if (new java.io.File(context.getFilesDir(), "hypercc_nobellsound").exists()) return;
        if (ready) {
            if (stream != 0) pool.stop(stream);
            stream = pool.play(sample, 1f, 1f, 1, 0, 1f);
            out.line("BELL play pool stream=" + stream);
            if (stream != 0) return;
        } else if (sample != 0) { wanted = true; return; } // still loading
        if (tone != null) tone.stop();
        tone = RingtoneManager.getRingtone(context, Settings.System.DEFAULT_NOTIFICATION_URI);
        if (tone == null) { out.line("BELL no notification sound set"); return; }
        tone.setAudioAttributes(attributes());
        tone.play();
        out.line("BELL play ringtone");
    }
}
