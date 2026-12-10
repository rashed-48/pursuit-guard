package org.pursuit.guard;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.CancellationSignal;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.SmsManager;
import android.telephony.TelephonyManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Builds the evidence SMS: location, cell tower, nearby Wi-Fi, SIM, battery. ASCII only, to keep SMS segments small. */
final class Reporter {
    private Reporter() {}

    static String build(Context c, String reason, boolean freshFix) {
        return build(c, reason, freshFix, 40);
    }

    /**
     * Location switched off = no GPS, and Android also hides cell-tower and Wi-Fi info from apps. With
     * WRITE_SECURE_SETTINGS (granted once over USB) the app can switch it back on (verified on the A54).
     */
    static boolean ensureLocationOn(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        if (lm == null) return false;
        if (lm.isLocationEnabled()) return true;
        if (!LostMode.canWriteSecure(c)) return false;
        try {
            android.provider.Settings.Secure.putInt(c.getContentResolver(), "location_mode", 3);
        } catch (Exception e) {
            return false;
        }
        for (int i = 0; i < 20 && !lm.isLocationEnabled(); i++) {
            try { Thread.sleep(150); } catch (InterruptedException ignored) {}
        }
        boolean on = lm.isLocationEnabled();
        Prefs.log(c, on ? "Location was turned off - turned it back on" : "Location was turned off - could not turn it back on");
        return on;
    }

    static String build(Context c, String reason, boolean freshFix, int fixTimeoutSec) {
        ensureLocationOn(c);
        StringBuilder sb = new StringBuilder();
        sb.append("[PursuitGuard] ").append(reason);
        String owner = Prefs.owner(c);
        if (!owner.isEmpty()) sb.append(" - ").append(owner).append("'s phone");
        sb.append('\n');

        Location loc = freshFix ? currentLocation(c, fixTimeoutSec) : null;
        boolean live = loc != null;
        if (loc != null) saveLocation(c, loc);
        if (loc == null) loc = lastKnown(c);
        if (loc != null) {
            long ageMin = Math.max(0, (System.currentTimeMillis() - loc.getTime()) / 60_000);
            sb.append(live ? "LIVE location: " : "LAST KNOWN location (" + ageAgo(ageMin) + "): ")
              .append("https://maps.google.com/?q=")
              .append(String.format(Locale.US, "%.5f,%.5f", loc.getLatitude(), loc.getLongitude()))
              .append(" +-").append(Math.round(loc.getAccuracy())).append("m at ").append(time(loc.getTime())).append('\n');
        } else {
            sb.append("Location: no GPS fix yet (GPS needs open sky; will keep trying)\n");
        }
        // No live GPS fix: Wi-Fi + tower lookup if there is internet (precise), else the offline tower map.
        if (!live) {
            Location t = GeoLookup.lookup(c);
            String src;
            if (t != null) {
                src = CellDb.how(t) + ", online";
            } else {
                t = CellDb.locate(c);
                src = t == null ? null : "mobile " + CellDb.how(t) + ", offline";
            }
            if (t != null) {
                sb.append("APPROX location (").append(src).append("): https://maps.google.com/?q=")
                  .append(String.format(Locale.US, "%.5f,%.5f", t.getLatitude(), t.getLongitude()))
                  .append(" +-").append(Math.round(t.getAccuracy())).append("m\n");
            }
        }
        String cell = cell(c);
        if (!cell.isEmpty()) sb.append("Cell: ").append(cell).append('\n');
        String wifi = wifi(c);
        if (!wifi.isEmpty()) sb.append("WiFi: ").append(wifi).append('\n');
        sb.append("SIM: ").append(SimWatcher.describe(c)).append('\n');
        sb.append("Battery ").append(battery(c)).append("%, sent ").append(time(System.currentTimeMillis()));
        String out = ascii(sb.toString());
        Evidence.add(c, reason, out);
        return out;
    }

    /**
     * Queues the SMS and sends it now if any SIM works; otherwise it waits in the queue and goes out as soon as one
     * does. Returns true once queued (delivery is retried until Android confirms it left the phone).
     */
    static boolean sendSms(Context c, int subId, String to, String text) {
        if (to == null || to.isEmpty()) return false;
        SmsQueue.enqueue(c, subId, to, text);
        return true;
    }

    /** For tests only: one try now, never queued (see SmsQueue.sendOnce). */
    static boolean sendSmsOnce(Context c, String to, String text) {
        return SmsQueue.sendOnce(c, to, text);
    }

    // ---------- location ----------

    static Location currentLocation(Context c, int timeoutSec) {
        final LocationManager lm = c.getSystemService(LocationManager.class);
        if (lm == null || !lm.isLocationEnabled()) return null;

        List<String> providers = new ArrayList<>();
        if (lm.hasProvider(LocationManager.FUSED_PROVIDER) && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER))
            providers.add(LocationManager.FUSED_PROVIDER);
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER);
        if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER);
        if (providers.isEmpty()) return null;

        final Location[] best = {null};
        final CountDownLatch done = new CountDownLatch(providers.size());
        ExecutorService ex = Executors.newSingleThreadExecutor();
        List<CancellationSignal> signals = new ArrayList<>();
        for (String p : providers) {
            CancellationSignal s = new CancellationSignal();
            signals.add(s);
            try {
                lm.getCurrentLocation(p, s, ex, new Consumer<Location>() {
                    @Override public void accept(Location l) {
                        synchronized (best) {
                            if (l != null && (best[0] == null || l.getAccuracy() < best[0].getAccuracy())) best[0] = l;
                        }
                        done.countDown();
                    }
                });
            } catch (SecurityException | IllegalArgumentException e) {
                done.countDown();
            }
        }
        try { done.await(timeoutSec, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        for (CancellationSignal s : signals) s.cancel();
        ex.shutdown();
        synchronized (best) { return best[0]; }
    }

    static Location lastKnown(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        if (lm == null) return null;
        Location newest = saved(c);
        for (String p : lm.getAllProviders()) {
            try {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (newest == null || l.getTime() > newest.getTime())) newest = l;
            } catch (SecurityException ignored) {}
        }
        return newest;
    }

    private static String ageAgo(long min) {
        if (min < 1) return "just now";
        if (min < 120) return min + " min ago";
        return (min / 60) + " h ago";
    }

    /** Keep the newest fix in device-protected storage: survives reboots and is readable before the first unlock. */
    static void saveLocation(Context c, Location l) {
        if (l == null) return;
        Location old = saved(c);
        if (old != null && old.getTime() >= l.getTime()) return;
        Prefs.get(c).edit()
                .putString("last_loc", l.getLatitude() + "," + l.getLongitude() + "," + l.getAccuracy() + "," + l.getTime())
                .apply();
    }

    /** Position cached by GuardService (survives in device-protected storage, so it's usable right after a reboot). */
    private static Location saved(Context c) {
        try {
            String[] p = Prefs.get(c).getString("last_loc", "").split(",");
            if (p.length < 4) return null;
            Location l = new Location("saved");
            l.setLatitude(Double.parseDouble(p[0]));
            l.setLongitude(Double.parseDouble(p[1]));
            l.setAccuracy(Float.parseFloat(p[2]));
            l.setTime(Long.parseLong(p[3]));
            return l;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- cell tower: lets the operator/police locate the phone even without GPS ----------

    static String cell(Context c) {
        try {
            TelephonyManager tm = c.getSystemService(TelephonyManager.class);
            List<CellInfo> list = tm == null ? null : tm.getAllCellInfo();
            if (list == null) return "";
            StringBuilder sb = new StringBuilder();
            for (CellInfo ci : list) {
                if (!ci.isRegistered()) continue;
                String s = null;
                if (ci instanceof CellInfoLte) {
                    CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
                    s = "4G " + id.getMccString() + "-" + id.getMncString() + " TAC " + id.getTac() + " CI " + id.getCi();
                } else if (ci instanceof CellInfoNr) {
                    CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) ci).getCellIdentity();
                    s = "5G " + id.getMccString() + "-" + id.getMncString() + " TAC " + id.getTac() + " NCI " + id.getNci();
                } else if (ci instanceof CellInfoWcdma) {
                    CellIdentityWcdma id = ((CellInfoWcdma) ci).getCellIdentity();
                    s = "3G " + id.getMccString() + "-" + id.getMncString() + " LAC " + id.getLac() + " CID " + id.getCid();
                } else if (ci instanceof CellInfoGsm) {
                    CellIdentityGsm id = ((CellInfoGsm) ci).getCellIdentity();
                    s = "2G " + id.getMccString() + "-" + id.getMncString() + " LAC " + id.getLac() + " CID " + id.getCid();
                }
                if (s != null) {
                    if (sb.length() > 0) sb.append("; ");
                    sb.append(s);
                }
            }
            return sb.toString();
        } catch (SecurityException e) {
            return "";
        }
    }

    // ---------- nearby Wi-Fi: names + MAC addresses identify the building ----------

    @SuppressWarnings("deprecation")
    static String wifi(Context c) {
        try {
            WifiManager wm = c.getApplicationContext().getSystemService(WifiManager.class);
            List<ScanResult> rs = wm == null ? null : wm.getScanResults();
            if (rs == null || rs.isEmpty()) return "";
            rs = new ArrayList<>(rs);
            Collections.sort(rs, new Comparator<ScanResult>() {
                @Override public int compare(ScanResult a, ScanResult b) { return b.level - a.level; }
            });
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(3, rs.size()); i++) {
                ScanResult r = rs.get(i);
                String ssid = r.SSID == null ? "" : r.SSID;
                if (i > 0) sb.append("; ");
                sb.append(ssid.isEmpty() ? "(hidden)" : ssid).append(' ').append(r.BSSID);
            }
            return sb.toString();
        } catch (SecurityException e) {
            return "";
        }
    }

    static int battery(Context c) {
        BatteryManager bm = c.getSystemService(BatteryManager.class);
        return bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }

    static String time(long ms) {
        return new SimpleDateFormat("HH:mm dd/MM", Locale.US).format(new Date(ms));
    }

    static String ascii(String s) {
        return s.replaceAll("[^\\x0A\\x20-\\x7E]", "?");
    }
}
