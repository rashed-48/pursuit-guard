package org.pursuit.guard;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.os.PersistableBundle;
import android.os.UserHandle;

/** Wrong PIN alerts. Being an active device admin also means the app can't be uninstalled while the phone is locked. */
public class AdminReceiver extends DeviceAdminReceiver {

    static final int THRESHOLD = 3;
    static final int PHOTO_FROM = 2;
    static final int MAX_PHOTOS = 3;

    @Override
    public void onPasswordFailed(Context c, Intent intent, UserHandle user) {
        try {
            passwordFailed(c);
        } catch (Throwable t) {
            Prefs.log(c, "Wrong-PIN handling failed: " + t);
        }
    }

    private void passwordFailed(Context c) {
        if (!Prefs.armed(c)) return;
        int fails;
        try {
            fails = c.getSystemService(DevicePolicyManager.class).getCurrentFailedPasswordAttempts();
        } catch (Exception e) {
            fails = Prefs.get(c).getInt("fails", 0) + 1;
        }
        Prefs.get(c).edit().putInt("fails", fails).apply();

        // Photo from the 2nd wrong attempt on, at most 3 per streak. In lost mode: from the 1st, up to 6.
        boolean lost = LostMode.isLost(c);
        int photos = Prefs.get(c).getInt("photos", 0);
        if (fails >= (lost ? 1 : PHOTO_FROM) && photos < (lost ? 6 : MAX_PHOTOS)) {
            Prefs.get(c).edit().putInt("photos", photos + 1).apply();
            Intruder.trigger(c);
        }

        if (fails == THRESHOLD || (fails > THRESHOLD && fails % 5 == 0)) {
            Prefs.log(c, fails + " wrong unlock attempts");
            Prefs.markSuspicious(c);
            PersistableBundle b = Jobs.task("alert");
            b.putString("reason", fails + " WRONG UNLOCK attempts");
            Jobs.run(c, b, 0);
        }
    }

    @Override
    public void onPasswordSucceeded(Context c, Intent intent, UserHandle user) {
        Prefs.get(c).edit().putInt("fails", 0).putInt("photos", 0).apply();
    }

    @Override
    public CharSequence onDisableRequested(Context c, Intent intent) {
        return "This turns off wrong-PIN alerts and allows Pursuit Guard to be uninstalled.";
    }
}
