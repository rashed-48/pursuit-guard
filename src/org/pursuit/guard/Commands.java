package org.pursuit.guard;

import android.content.Context;
import android.location.LocationManager;
import android.os.PersistableBundle;

import java.util.Locale;

/** One place for every remote command, whether it arrived by SMS ("<code> LOCATE") or Telegram ("/locate"). */
final class Commands {
    private Commands() {}

    static final String HELP = "Commands: LOCATE, LOCK, RING, TRACK [minutes], STOP, LOST, FOUND, REPORT, STATUS. "
            + "By SMS: '<code> LOCATE'. In Telegram: /locate";

    /**
     * @param from sender's number for SMS; null for Telegram (results then go to Telegram only)
     * @return a short reply for the sender, or null when the result itself is the reply (e.g. a location)
     */
    static String exec(Context c, String cmd, String arg, String from, int sub) {
        cmd = cmd.toUpperCase(Locale.US);
        boolean tg = from == null;
        Prefs.log(c, "Command " + cmd + (tg ? " via Telegram" : " from " + from));
        Evidence.add(c, "Command " + cmd, tg ? "sent via Telegram" : "sent by SMS from " + from);

        switch (cmd) {
            case "LOCATE": {
                Prefs.markSuspicious(c);
                locationOnNow(c);
                locate(c, from, sub, tg);
                return tg ? "Getting location (up to ~40 s)..." : null;
            }
            case "RING":
                Prefs.markSuspicious(c);
                Jobs.run(c, Jobs.task("ring"), 0);
                return "Ringing for 60 seconds.";
            case "TRACK": {
                Prefs.markSuspicious(c);
                int min = 10;
                if (arg != null) {
                    try { min = Integer.parseInt(arg.trim()); } catch (NumberFormatException ignored) {}
                }
                min = Math.max(5, Math.min(60, min));
                locationOnNow(c);
                TrackAlarmReceiver.start(c, from, sub, 12, min, true, tg);
                return "Tracking every " + min + " min (12 reports).";
            }
            case "LOCK":
                Prefs.markSuspicious(c);
                return LostMode.lockScreen(c, "LOCK command")
                        ? "Screen locked. Only your PIN/fingerprint opens it now."
                        : "Couldn't lock: on the phone, open Pursuit Guard and tap Fix. You can also lock it at android.com/lock";
            case "STOP":
                TrackAlarmReceiver.stop(c);
                return "Tracking stopped.";
            case "LOST":
                LostMode.enter(c, from, sub);
                LostMode.lockScreen(c, "lost mode");     // a thief using it unlocked is back to the PIN
                locationOnNow(c);
                locate(c, from, sub, tg);
                TrackAlarmReceiver.start(c, from, sub, 8, 15, false, tg);
                return tg ? "LOST MODE TURNED ON: alarm ringing, lost screen + face photos active." : null;
            case "FOUND":
                LostMode.exit(c);
                return "Lost mode turned off. Battery saver restored, tracking stopped.";
            case "REPORT":
                Jobs.run(c, Jobs.task("report"), 0);
                return "Building the evidence pack (PDF). It will arrive on Telegram"
                        + (Telegram.configured(c) ? "." : " once Telegram is linked.");
            case "STATUS":
                return status(c);
            case "HELP":
            case "START":
                return HELP;
        }
        return tg ? "Unknown command. " + HELP : null;
    }

    /**
     * A location request from the owner always switches location on straight away, whatever the "keep location"
     * setting (needs Extra protection). The fix then has the most time to arrive, and the background location
     * refresh starts collecting too. Off the caller's thread: switching on waits up to ~3 s.
     */
    private static void locationOnNow(final Context c) {
        new Thread(new Runnable() {
            @Override public void run() {
                LocationManager lm = c.getSystemService(LocationManager.class);
                if (lm == null || lm.isLocationEnabled()) return;
                if (!LostMode.canWriteSecure(c)) {
                    Prefs.log(c, "Location is turned off and Extra protection isn't set up - using last known location");
                    return;
                }
                Prefs.log(c, "Location request: turning location on");
                Reporter.ensureLocationOn(c);
                LocationWarning.update(c);
            }
        }, "location-on").start();
    }

    private static void locate(Context c, String from, int sub, boolean tg) {
        PersistableBundle b = Jobs.task("locate");
        b.putString("to", from);
        b.putInt("sub", sub);
        b.putBoolean("tg_only", tg);
        Jobs.run(c, b, 0);
    }

    static String status(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        return (LostMode.isLost(c) ? "LOST MODE IS TURNED ON" : "Normal mode")
                + ", battery " + Reporter.battery(c) + "%"
                + ", location " + (lm != null && lm.isLocationEnabled() ? "turned on" : "turned off")
                + ", SIM: " + SimWatcher.describe(c)
                + ", SMS waiting: " + SmsQueue.pending(c);
    }
}
