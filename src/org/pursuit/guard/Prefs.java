package org.pursuit.guard;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Settings + event log, kept in device-protected storage so they work before the first unlock after a reboot. */
final class Prefs {
    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("guard", Context.MODE_PRIVATE);
    }

    static List<String> trusted(Context c) {
        List<String> out = new ArrayList<>();
        for (String p : get(c).getString("trusted", "").split("[,;\\s]+")) {
            p = p.trim();
            if (!p.isEmpty()) out.add(p);
        }
        return out;
    }

    static String code(Context c) { return get(c).getString("code", "").trim(); }

    static String owner(Context c) { return get(c).getString("owner", "").trim(); }

    static boolean armed(Context c) { return get(c).getBoolean("armed", false); }

    /** "Alert mode" for 24 h after any theft sign: low-battery warnings then also go out by SMS. */
    static void markSuspicious(Context c) {
        long now = System.currentTimeMillis();
        get(c).edit().putLong("suspicious_until", now + 24 * 3600_000L).putLong("suspicious_at", now).apply();
    }

    /** When the latest theft sign happened (older versions only stored the end time: 24 h before it). */
    static long suspiciousSince(Context c) {
        SharedPreferences p = get(c);
        return p.getLong("suspicious_at", p.getLong("suspicious_until", 0) - 24 * 3600_000L);
    }

    /** "Found it": end alert mode as well as lost mode. */
    static void clearSuspicious(Context c) {
        get(c).edit().putLong("suspicious_until", 0).apply();
    }

    static boolean suspicious(Context c) {
        return get(c).getLong("suspicious_until", 0) > System.currentTimeMillis();
    }

    static Set<String> stringSet(Context c, String key) {
        return new HashSet<>(get(c).getStringSet(key, new HashSet<String>()));
    }

    static void putStringSet(Context c, String key, Set<String> v) {
        get(c).edit().putStringSet(key, new HashSet<>(v)).apply();
    }

    static String digits(String s) { return s == null ? "" : s.replaceAll("[^0-9]", ""); }

    /** Compare by the last 10 digits, so +8801711..., 8801711... and 01711... all match. */
    static boolean sameNumber(String a, String b) {
        String da = digits(a), db = digits(b);
        if (da.length() < 6 || db.length() < 6) return false;
        int n = Math.min(10, Math.min(da.length(), db.length()));
        return da.substring(da.length() - n).equals(db.substring(db.length() - n));
    }

    static boolean isTrusted(Context c, String number) {
        for (String t : trusted(c)) if (sameNumber(t, number)) return true;
        return false;
    }

    static synchronized void log(Context c, String msg) {
        android.util.Log.i("PursuitGuard", msg);   // also readable over USB: adb logcat -s PursuitGuard
        String ts = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date());
        String[] lines = (ts + "  " + msg + "\n" + get(c).getString("log", "")).split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, 80); i++) sb.append(lines[i]).append('\n');
        get(c).edit().putString("log", sb.toString()).apply();
    }

    static String log(Context c) { return get(c).getString("log", ""); }
}
