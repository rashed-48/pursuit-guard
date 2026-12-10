package org.pursuit.guard;

import android.Manifest;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;

import java.security.SecureRandom;

/** Setup checks and the "turn protection on" step, shared by the setup wizard and the settings screen. */
final class Arming {
    private Arming() {}

    static final String[] PERMS = {
            Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS,
    };

    static boolean granted(Context c, String p) { return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    static boolean permissions(Context c) {
        for (String p : PERMS) if (!granted(c, p)) return false;
        return true;
    }

    static boolean smsAllowed(Context c) {
        return granted(c, Manifest.permission.SEND_SMS) && granted(c, Manifest.permission.RECEIVE_SMS);
    }

    static boolean backgroundLocation(Context c) { return granted(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION); }

    /** Active AND allowed to lock the screen (older installs activated it before the LOCK command existed). */
    static boolean admin(Context c) {
        return adminActive(c) && LostMode.canLock(c);
    }

    static boolean adminActive(Context c) {
        return c.getSystemService(DevicePolicyManager.class).isAdminActive(new ComponentName(c, AdminReceiver.class));
    }

    static boolean battery(Context c) {
        return c.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName());
    }

    static boolean fullScreen(Context c) {
        return c.getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    static Intent adminIntent(Context c) {
        return new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, new ComponentName(c, AdminReceiver.class))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "ভুল PIN দিলে Alert পাঠায়, চোর App-টি মুছতে পারে না, আর SMS-এ LOCK পাঠালে Screen Lock হয়ে যায়।\n"
                        + "Alerts your contacts after wrong PIN attempts, stops a thief uninstalling Pursuit Guard, "
                        + "and locks the screen when you send LOCK by SMS.");
    }

    static Intent batteryIntent(Context c) {
        return new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + c.getPackageName()));
    }

    static Intent fullScreenIntent(Context c) {
        return new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + c.getPackageName()));
    }

    /** App info page: where "Allow restricted settings" lives (three-dot menu, top right). */
    static Intent appInfoIntent(Context c) {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.getPackageName()));
    }

    /** An easy-to-type code word: a Bangla word in English letters + 4 digits, e.g. "Shapla4821". */
    static String suggestCode() {
        String[] words = {"Shapla", "Padma", "Moyna", "Akash", "Ilish", "Jamrul", "Kodom", "Bokul", "Doyel", "Megh"};
        SecureRandom r = new SecureRandom();
        return words[r.nextInt(words.length)] + (1000 + r.nextInt(9000));
    }

    static boolean validCode(String k) {
        return k != null && k.length() >= 6 && !k.contains(" ") && k.matches(".*[A-Za-z].*");
    }

    /** Saves the settings and turns protection on. Returns null on success, otherwise a message for the user. */
    static String arm(Context c, String owner, String trusted, String code, String lostContact, String imei1, String imei2) {
        trusted = trusted == null ? "" : trusted.trim();
        code = code == null ? "" : code.trim();
        if (trusted.isEmpty()) return L.t(c, "অন্তত একটি পরিবারের নম্বর দিন", "Add at least one family number");
        if (!validCode(code)) return L.t(c, "Code: অন্তত ৬টি অক্ষর, কোনো Space নয়, অন্তত একটি ইংরেজি অক্ষর",
                "Code: at least 6 characters, no spaces, at least one letter");
        if (!granted(c, Manifest.permission.READ_PHONE_STATE) || !smsAllowed(c)) {
            return L.t(c, "আগে Setup-এ Permission-গুলো দিন", "Allow the permissions in the setup first");
        }
        Prefs.get(c).edit()
                .putString("owner", owner == null ? "" : owner.trim())
                .putString("trusted", trusted)
                .putString("code", code)
                .putString("lost_contact", lostContact == null ? "" : lostContact.trim())
                .putString("imei1", imei1 == null ? "" : imei1.trim())
                .putString("imei2", imei2 == null ? "" : imei2.trim())
                .apply();
        // With the optional PC setup the app may raise Android's 30-SMS-parts-per-30-min limit (photo SMS are long).
        if (LostMode.canWriteSecure(c)) {
            try { Settings.Global.putInt(c.getContentResolver(), "sms_outgoing_check_max_count", 300); } catch (Exception ignored) {}
        }
        int sims = SimWatcher.baseline(c);
        if (sims == 0) return L.t(c, "কোনো সক্রিয় SIM পাওয়া যায়নি। SIM ঢুকিয়ে আবার চেষ্টা করুন।", "No active SIM found. Insert your SIM and try again.");
        Prefs.get(c).edit().putBoolean("armed", true).putBoolean("setup_done", true).apply();
        Jobs.schedulePeriodic(c);
        GuardService.ensure(c);
        if (!Voice.file(c).exists()) {
            String n = LostMode.contact(c);
            if (!n.isEmpty()) {
                final Context app = c.getApplicationContext();
                Voice.prepare(app, n, new Voice.Done() {
                    @Override public void done(boolean ok, String info) { Prefs.log(app, "Voice: " + info); }
                });
            }
        }
        Prefs.log(c, "ARMED. Your SIM(s): " + SimWatcher.describe(c));
        LocationWarning.update(c);
        return null;
    }
}
