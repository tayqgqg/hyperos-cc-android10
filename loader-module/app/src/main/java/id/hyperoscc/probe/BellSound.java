package id.hyperoscc.probe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/**
 * v0.59.30: play the notification sound when silent mode is switched off while the panel is open.
 * It follows the notification volume. Off: marker files/hypercc_nobellsound.
 */
final class BellSound extends BroadcastReceiver {
    private static boolean installed;

    private final Live live;
    private final Context context;
    private final Contract.Sink out;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int mode;
    private Ringtone tone;

    private BellSound(Context context, Live live, Contract.Sink out, int mode) {
        this.context = context;
        this.live = live;
        this.out = out;
        this.mode = mode;
    }

    static void install(Context c, Live live, Contract.Sink out) {
        if (installed) return;
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            c.registerReceiver(new BellSound(c, live, out, am.getRingerMode()),
                new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION), null, new Handler(Looper.getMainLooper()));
            installed = true;
        } catch (Throwable t) { out.line("BELL receiver FAILED: " + t); }
    }

    @Override public void onReceive(Context c, Intent i) {
        int now = i.getIntExtra(AudioManager.EXTRA_RINGER_MODE, mode);
        // v0.59.31: with "vibrate in silent mode" on, MIUI's silent mode reports VIBRATE, not SILENT
        boolean unmuted = mode != AudioManager.RINGER_MODE_NORMAL && now == AudioManager.RINGER_MODE_NORMAL;
        out.line("BELL ringer " + mode + " -> " + now + " panel=" + live.panelShown());
        mode = now;
        if (!unmuted || !live.panelShown()) return;
        // a short wait: Do Not Disturb may still be switching off and would swallow the sound
        main.postDelayed(new Runnable() {
            @Override public void run() { play(); }
        }, 250);
    }

    private void play() {
        try {
            if (new java.io.File(context.getFilesDir(), "hypercc_nobellsound").exists()) return;
            if (tone != null) tone.stop();
            tone = RingtoneManager.getRingtone(context, Settings.System.DEFAULT_NOTIFICATION_URI);
            if (tone == null) { out.line("BELL no notification sound set"); return; }
            tone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
            tone.play();
        } catch (Throwable t) { out.line("BELL play FAILED: " + t); }
    }
}
