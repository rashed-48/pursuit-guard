package org.pursuit.guard;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PersistableBundle;
import android.os.SystemClock;

/** Repeating location reports. setAndAllowWhileIdle fires even in Doze (at most every ~9 min, fine for 10-15 min tracking). */
public class TrackAlarmReceiver extends BroadcastReceiver {

    static void start(Context c, String to, int sub, int count, int intervalMin, boolean immediate) {
        start(c, to, sub, count, intervalMin, immediate, false);
    }

    /**
     * to == null and tgOnly == false: SMS to all trusted numbers + Telegram.
     * tgOnly: Telegram only (the command came from Telegram).
     * immediate = first report now, otherwise after one interval.
     */
    static void start(Context c, String to, int sub, int count, int intervalMin, boolean immediate, boolean tgOnly) {
        Prefs.get(c).edit().putBoolean("tracking", true).apply();
        schedule(c, to, sub, count, intervalMin, immediate ? 0 : intervalMin * 60_000L, tgOnly);
    }

    static void schedule(Context c, String to, int sub, int left, int intervalMin, long delayMs, boolean tgOnly) {
        if (delayMs <= 0) {
            fire(c, to, sub, left, intervalMin, tgOnly);
            return;
        }
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs, pending(c, to, sub, left, intervalMin, tgOnly));
    }

    static void stop(Context c) {
        Prefs.get(c).edit().putBoolean("tracking", false).apply();
        c.getSystemService(AlarmManager.class).cancel(pending(c, null, -1, 0, 0, false));
    }

    private static PendingIntent pending(Context c, String to, int sub, int left, int interval, boolean tgOnly) {
        Intent i = new Intent(c, TrackAlarmReceiver.class)
                .putExtra("to", to).putExtra("sub", sub).putExtra("left", left)
                .putExtra("interval", interval).putExtra("tg_only", tgOnly);
        return PendingIntent.getBroadcast(c, 7, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void fire(Context c, String to, int sub, int left, int interval, boolean tgOnly) {
        PersistableBundle b = Jobs.task("track");
        b.putString("to", to);
        b.putInt("sub", sub);
        b.putInt("left", left);
        b.putInt("interval", interval);
        b.putBoolean("tg_only", tgOnly);
        Jobs.run(c, b, 0);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        try {
            if (!Prefs.get(c).getBoolean("tracking", false)) return;
            fire(c, i.getStringExtra("to"), i.getIntExtra("sub", -1), i.getIntExtra("left", 0),
                    i.getIntExtra("interval", 15), i.getBooleanExtra("tg_only", false));
        } catch (Throwable t) {
            Prefs.log(c, "Tracking alarm failed: " + t);
        }
    }
}
