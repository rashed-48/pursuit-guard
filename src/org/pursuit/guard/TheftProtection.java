package org.pursuit.guard;

import android.app.KeyguardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

/**
 * Google's built-in Theft protection (Android 10+ through Play services): "Theft detection lock" locks the screen when
 * the phone is snatched and someone runs off with it, "Offline device lock" when a thief cuts its internet.
 * Both are plain secure settings (checked on a Galaxy A54: Google's own page follows them), so with Extra protection the
 * app switches them on itself, like location. "Remote lock" is kept elsewhere by Google and can't be set from here.
 *
 * Owner first: switched on once automatically; if the owner later turns them off, only lost mode turns them on again.
 */
final class TheftProtection {
    private TheftProtection() {}

    private static final String[] KEYS = {"theft_detection_lock_setting", "offline_device_lock_setting"};

    static boolean supported(Context c) {
        ContentResolver cr = c.getContentResolver();
        try {
            if (Settings.Secure.getInt(cr, "theft_detection_lock_supported", -1) == 1) return true;
            return Settings.Secure.getString(cr, KEYS[0]) != null;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isOn(Context c) {
        try {
            for (String k : KEYS) if (Settings.Secure.getInt(c.getContentResolver(), k, 0) != 1) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Without a PIN / pattern / password there is nothing to lock. */
    static boolean hasScreenLock(Context c) {
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        return km != null && km.isDeviceSecure();
    }

    /** @return true when both locks are on afterwards. Needs Extra protection (WRITE_SECURE_SETTINGS). */
    static boolean turnOn(Context c, String why) {
        if (!supported(c) || !LostMode.canWriteSecure(c)) return false;
        if (isOn(c)) return true;
        try {
            for (String k : KEYS) Settings.Secure.putInt(c.getContentResolver(), k, 1);
        } catch (Exception e) {
            Prefs.log(c, "Couldn't turn on Google Theft protection: " + e.getClass().getSimpleName());
            return false;
        }
        boolean on = isOn(c);
        Prefs.log(c, on ? "Google Theft protection turned on (" + why + ")" : "Couldn't turn on Google Theft protection");
        return on;
    }

    /** First time Extra protection is available: switch it on. Never again after that (the owner's choice wins). */
    static void autoOnce(Context c) {
        if (Prefs.get(c).getBoolean("tp_auto_done", false)) return;
        if (!LostMode.canWriteSecure(c) || !supported(c)) return;
        turnOn(c, "set up automatically");
        Prefs.get(c).edit().putBoolean("tp_auto_done", true).apply();
    }

    /** Google's Theft protection page. */
    static Intent page() {
        return new Intent().setClassName("com.google.android.gms",
                "com.google.android.gms.personalsafety.settings.autolock.AutoLockSettingsActivity");
    }

    static Intent pageFallback() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.android.com/settings/theftprotection"));
    }
}
