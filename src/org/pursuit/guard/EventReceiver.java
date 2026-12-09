package org.pursuit.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Boot (including before first unlock) and SIM/carrier changes: re-check SIMs a little later, once the SIM has loaded. */
public class EventReceiver extends BroadcastReceiver {

    static final long BOOT_GRACE_MS = 2 * 60_000L;

    @Override
    public void onReceive(Context c, Intent i) {
        try {
            handle(c, i);
        } catch (Throwable t) {
            Prefs.log(c, "Event handling failed: " + t);
        }
    }

    private void handle(Context c, Intent i) {
        if (!Prefs.armed(c)) return;
        GuardService.ensure(c);
        String a = String.valueOf(i.getAction());
        if (a.equals(Intent.ACTION_LOCKED_BOOT_COMPLETED)) {
            boolean orderly = Prefs.get(c).getBoolean("shutdown_seen", false);
            Prefs.get(c).edit().putBoolean("shutdown_seen", false).commit();
            if (!orderly) {
                // Forced restart (side + volume down) cuts power without a SHUTDOWN broadcast. If nobody unlocks
                // the phone within 2 minutes, it's probably not the owner.
                Prefs.log(c, "Booted without a normal shutdown (forced restart?)");
                Jobs.run(c, Jobs.task("boot_check"), BOOT_GRACE_MS);
            }
        }
        if (a.endsWith("BOOT_COMPLETED") || a.endsWith("MY_PACKAGE_REPLACED")) {
            Jobs.schedulePeriodic(c);
            Prefs.log(c, "Started: " + a.substring(a.lastIndexOf('.') + 1));
        }
        Jobs.run(c, Jobs.task("check_sim"), 20_000);
    }
}
