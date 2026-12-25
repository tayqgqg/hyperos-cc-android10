package id.hyperoscc.probe;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Play the notification sound each time silent mode is switched off while the panel is open.
 * It follows the notification volume. Off: marker files/hypercc_nobellsound.
 * v0.59.32: the ringer mode is read while the panel is up. The ringer broadcast used before is replaced by a newer one
 * while it waits to be delivered, so quick taps on the bell lost some of the changes.
 */
final class BellSound {
    private final Context context;
    private final Contract.Sink out;
    private final AudioManager audio;
    private int openNo = -1, mode;
    private long readAt;
    private Ringtone tone;

    BellSound(Context context, Contract.Sink out) {
        this.context = context;
        this.out = out;
        this.audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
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
            openNo = open;
            mode = now;
            if (unmuted) play();
        } catch (Throwable e) { out.line("BELL FAILED: " + e); }
    }

    private void play() {
        if (new java.io.File(context.getFilesDir(), "hypercc_nobellsound").exists()) return;
        if (tone != null) tone.stop();
        tone = RingtoneManager.getRingtone(context, Settings.System.DEFAULT_NOTIFICATION_URI);
        if (tone == null) { out.line("BELL no notification sound set"); return; }
        tone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
        tone.play();
    }
}
