package org.pursuit.guard;

import android.content.Context;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Apps installed from a download don't update themselves: check GitHub Releases at most twice a day and offer the
 * newer version. Updates must be signed with the same key as the installed app (see README).
 */
final class UpdateCheck {
    private UpdateCheck() {}

    static final String REPO = "rashed-48/pursuit-guard";

    static final class Result {
        final String version, url;
        Result(String version, String url) { this.version = version; this.url = url; }
    }

    /** Newer release, or null (none, offline, or checked recently). Call off the main thread. */
    static Result check(Context c) {
        long last = Prefs.get(c).getLong("update_checked", 0);
        if (System.currentTimeMillis() - last < 12 * 3600_000L) {
            String v = Prefs.get(c).getString("update_version", "");
            return newer(c, v) ? new Result(v, Prefs.get(c).getString("update_url", "")) : null;
        }
        try {
            HttpURLConnection con = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
            con.setConnectTimeout(8000);
            con.setReadTimeout(8000);
            con.setRequestProperty("Accept", "application/vnd.github+json");
            con.setRequestProperty("User-Agent", "PursuitGuard");
            if (con.getResponseCode() != 200) { con.disconnect(); return null; }
            String body;
            try (InputStream in = con.getInputStream()) { body = Telegram.readAll(in); }
            con.disconnect();
            JSONObject o = new JSONObject(body);
            String v = o.optString("tag_name", "").replaceFirst("^[vV]", "");
            String url = o.optString("html_url", "https://github.com/" + REPO + "/releases");
            Prefs.get(c).edit().putLong("update_checked", System.currentTimeMillis())
                    .putString("update_version", v).putString("update_url", url).apply();
            return newer(c, v) ? new Result(v, url) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean newer(Context c, String remote) {
        if (remote == null || remote.isEmpty()) return false;
        try {
            String local = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            return compare(remote, local) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Compares "4.10" vs "4.9" numerically, part by part. */
    static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; }
    }
}
