package org.pursuit.guard;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;

/** Loud alarm on the ALARM stream at max volume (plays even in silent mode). */
final class Ringer {
    private Ringer() {}

    static void ring(Context c, int seconds) {
        AudioManager am = c.getSystemService(AudioManager.class);
        int old = am.getStreamVolume(AudioManager.STREAM_ALARM);
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
        } catch (Exception ignored) {}

        MediaPlayer mp = null;
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mp.setDataSource(c, uri);
            mp.setLooping(true);
            mp.prepare();
            mp.start();
            Thread.sleep(seconds * 1000L);
        } catch (Exception e) {
            // Ringtone file not readable (e.g. before first unlock): fall back to a generated siren tone.
            beep(seconds);
        } finally {
            if (mp != null) {
                try { mp.stop(); } catch (Exception ignored) {}
                mp.release();
            }
            try { am.setStreamVolume(AudioManager.STREAM_ALARM, old, 0); } catch (Exception ignored) {}
        }
    }

    static void beep(int seconds) {
        ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME);
        try {
            long end = System.currentTimeMillis() + seconds * 1000L;
            while (System.currentTimeMillis() < end) {
                tg.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 1000);
                Thread.sleep(1100);
            }
        } catch (InterruptedException ignored) {
        } finally {
            tg.release();
        }
    }
}
