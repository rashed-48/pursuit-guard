package org.pursuit.guard;

import android.content.Context;
import android.location.Location;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.TelephonyManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Online position from nearby Wi-Fi routers + the current tower (Unwired Labs LocationAPI, same token as OpenCelliD).
 * Much more precise than the tower alone (Wi-Fi: often 20-100 m). Only used when there is no live GPS fix and the
 * phone has internet; otherwise the offline tower map (CellDb) is used.
 */
final class GeoLookup {
    private GeoLookup() {}

    private static final String ENDPOINT = "https://ap1.unwiredlabs.com/v2/process.php";

    static boolean online(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    @SuppressWarnings("deprecation")
    static Location lookup(Context c) {
        String token = Secrets.LOCATION_TOKEN;
        if (token == null || token.isEmpty() || !online(c)) return null;
        try {
            JSONObject req = new JSONObject();
            req.put("token", token);
            req.put("address", 0);

            JSONArray cells = new JSONArray();
            try {
                List<CellInfo> list = c.getSystemService(TelephonyManager.class).getAllCellInfo();
                if (list != null) {
                    for (CellInfo ci : list) {
                        if (!ci.isRegistered()) continue;
                        JSONObject cell = new JSONObject();
                        String radio = null, mcc = null, mnc = null;
                        long area = -1, cid = -1;
                        if (ci instanceof CellInfoLte) {
                            CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
                            radio = "lte"; mcc = id.getMccString(); mnc = id.getMncString(); area = id.getTac(); cid = id.getCi();
                        } else if (ci instanceof CellInfoNr) {
                            CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) ci).getCellIdentity();
                            radio = "nr"; mcc = id.getMccString(); mnc = id.getMncString(); area = id.getTac(); cid = id.getNci();
                        } else if (ci instanceof CellInfoWcdma) {
                            CellIdentityWcdma id = ((CellInfoWcdma) ci).getCellIdentity();
                            radio = "umts"; mcc = id.getMccString(); mnc = id.getMncString(); area = id.getLac(); cid = id.getCid();
                        } else if (ci instanceof CellInfoGsm) {
                            CellIdentityGsm id = ((CellInfoGsm) ci).getCellIdentity();
                            radio = "gsm"; mcc = id.getMccString(); mnc = id.getMncString(); area = id.getLac(); cid = id.getCid();
                        }
                        if (radio == null || mcc == null || mnc == null || cid < 0 || cid == Integer.MAX_VALUE) continue;
                        if (!req.has("radio")) {
                            req.put("radio", radio);
                            req.put("mcc", Integer.parseInt(mcc));
                            req.put("mnc", Integer.parseInt(mnc));
                        }
                        cell.put("lac", area);
                        cell.put("cid", cid);
                        cells.put(cell);
                    }
                }
            } catch (SecurityException ignored) {}
            if (cells.length() > 0) req.put("cells", cells);

            JSONArray wifi = new JSONArray();
            try {
                List<ScanResult> rs = c.getApplicationContext().getSystemService(WifiManager.class).getScanResults();
                if (rs != null) {
                    for (ScanResult r : rs) {
                        if (wifi.length() >= 10) break;
                        JSONObject w = new JSONObject();
                        w.put("bssid", r.BSSID);
                        w.put("signal", r.level);
                        wifi.put(w);
                    }
                }
            } catch (SecurityException ignored) {}
            if (wifi.length() > 0) req.put("wifi", wifi);
            if (cells.length() == 0 && wifi.length() == 0) return null;

            HttpURLConnection con = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            con.setConnectTimeout(6000);
            con.setReadTimeout(8000);
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = con.getOutputStream()) {
                os.write(req.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (con.getResponseCode() != 200) { con.disconnect(); return null; }
            String body;
            try (InputStream in = con.getInputStream()) { body = Telegram.readAll(in); }
            con.disconnect();

            JSONObject res = new JSONObject(body);
            if (!"ok".equals(res.optString("status"))) return null;
            Location l = new Location("lookup");
            l.setLatitude(res.getDouble("lat"));
            l.setLongitude(res.getDouble("lon"));
            l.setAccuracy((float) res.optDouble("accuracy", 1000));
            l.setTime(System.currentTimeMillis());
            android.os.Bundle extras = new android.os.Bundle();
            extras.putString("how", wifi.length() > 0 ? "Wi-Fi + tower lookup" : "tower lookup");
            l.setExtras(extras);
            return l;
        } catch (Exception e) {
            return null;
        }
    }
}
