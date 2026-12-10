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
        netAutoOnce(c);
        if (Prefs.get(c).getBoolean("tp_auto_done", false)) return;
        if (!LostMode.canWriteSecure(c) || !supported(c)) return;
        turnOn(c, "set up automatically");
        Prefs.get(c).edit().putBoolean("tp_auto_done", true).apply();
    }

    // ---------- Samsung "Lock network and security" ----------
    // Secure lock settings → Lock network and security: on a locked phone, airplane mode / mobile data / Wi-Fi can't be
    // switched off from the quick panel without the PIN, so a thief can't simply cut the phone off the network.
    // Stored as secure "lock_function_val" (found on a Galaxy A54 / One UI 8.5: 1 = on, 0 = off).

    private static final String NET_KEY = "lock_function_val";

    static boolean netSupported(Context c) {
        try { return Settings.Secure.getString(c.getContentResolver(), NET_KEY) != null; }
        catch (Exception e) { return false; }
    }

    static boolean netOn(Context c) {
        try { return Settings.Secure.getInt(c.getContentResolver(), NET_KEY, 0) == 1; }
        catch (Exception e) { return false; }
    }

    static boolean netTurnOn(Context c, String why) {
        if (!netSupported(c) || !LostMode.canWriteSecure(c)) return false;
        if (netOn(c)) return true;
        try {
            Settings.Secure.putInt(c.getContentResolver(), NET_KEY, 1);
        } catch (Exception e) {
            Prefs.log(c, "Couldn't turn on Lock network and security: " + e.getClass().getSimpleName());
            return false;
        }
        boolean on = netOn(c);
        if (on) Prefs.log(c, "Samsung Lock network and security turned on (" + why + ")");
        return on;
    }

    /** Separate flag from Theft protection, so phones that already had that done still get this once. */
    static void netAutoOnce(Context c) {
        if (Prefs.get(c).getBoolean("netlock_auto_done", false)) return;
        if (!LostMode.canWriteSecure(c) || !netSupported(c)) return;
        netTurnOn(c, "set up automatically");
        Prefs.get(c).edit().putBoolean("netlock_auto_done", true).apply();
    }

    /** Samsung's "Lock screen and AOD" page; "Secure lock settings" is on it. */
    static Intent lockScreenPage() {
        return new Intent("com.android.settings.LOCKSCREEN_SETTINGS");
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
