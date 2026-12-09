package org.pursuit.guard;

import android.content.Context;
import android.location.Location;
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

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.util.Arrays;
import java.util.List;

/**
 * Offline mobile-tower map of Bangladesh (OpenCelliD data, built by tools/build_celldb.py into assets/celldb.bin).
 * Gives an approximate position with NO GPS and NO internet: exact cell -> same 4G tower site -> tower-area centre.
 */
final class CellDb {
    private CellDb() {}

    private static long[] keys;
    private static float[] lats, lons;
    private static int[] ranges;

    private static long key(int type, int mnc, int area, long cell) {
        return ((long) type << 62) | ((long) (mnc & 0xFF) << 54) | ((long) (area & 0xFFFFF) << 34) | (cell & 0x3FFFFFFFFL);
    }

    private static synchronized boolean load(Context c) {
        if (keys != null) return true;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(c.getAssets().open("celldb.bin")))) {
            if (in.readInt() != 0x50474331) return false;   // "PGC1"
            int n = in.readInt();
            long[] k = new long[n];
            float[] la = new float[n], lo = new float[n];
            int[] r = new int[n];
            for (int i = 0; i < n; i++) {
                k[i] = in.readLong();
                la[i] = in.readFloat();
                lo[i] = in.readFloat();
                r[i] = in.readInt();
            }
            keys = k; lats = la; lons = lo; ranges = r;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static Location find(long k, String how) {
        int i = Arrays.binarySearch(keys, k);
        if (i < 0) return null;
        Location l = new Location("tower");
        l.setLatitude(lats[i]);
        l.setLongitude(lons[i]);
        l.setAccuracy(ranges[i]);
        l.setTime(System.currentTimeMillis());
        android.os.Bundle b = new android.os.Bundle();
        b.putString("how", how);
        l.setExtras(b);
        return l;
    }

    /** Approximate position from the tower the phone is connected to right now, or null. */
    static Location locate(Context c) {
        if (!load(c)) return null;
        List<CellInfo> list;
        try {
            TelephonyManager tm = c.getSystemService(TelephonyManager.class);
            list = tm == null ? null : tm.getAllCellInfo();
        } catch (SecurityException e) {
            return null;
        }
        if (list == null) return null;

        Location best = null;
        for (CellInfo ci : list) {
            if (!ci.isRegistered()) continue;
            String mcc = null, mncS = null;
            int area = -1;
            long cell = -1;
            boolean lte = false;
            if (ci instanceof CellInfoLte) {
                CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
                mcc = id.getMccString(); mncS = id.getMncString(); area = id.getTac(); cell = id.getCi(); lte = true;
            } else if (ci instanceof CellInfoNr) {
                CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) ci).getCellIdentity();
                mcc = id.getMccString(); mncS = id.getMncString(); area = id.getTac(); cell = id.getNci();
            } else if (ci instanceof CellInfoWcdma) {
                CellIdentityWcdma id = ((CellInfoWcdma) ci).getCellIdentity();
                mcc = id.getMccString(); mncS = id.getMncString(); area = id.getLac(); cell = id.getCid();
            } else if (ci instanceof CellInfoGsm) {
                CellIdentityGsm id = ((CellInfoGsm) ci).getCellIdentity();
                mcc = id.getMccString(); mncS = id.getMncString(); area = id.getLac(); cell = id.getCid();
            }
            if (!"470".equals(mcc) || mncS == null || cell < 0 || cell == Integer.MAX_VALUE || area < 0 || area == Integer.MAX_VALUE) continue;
            int mnc;
            try { mnc = Integer.parseInt(mncS); } catch (NumberFormatException e) { continue; }

            Location l = find(key(1, mnc, area, cell), "this tower");
            if (l == null && lte) l = find(key(2, mnc, 0, cell >> 8), "same tower site");
            if (l == null) l = find(key(3, mnc, area, 0), "tower area centre");
            if (l != null && (best == null || l.getAccuracy() < best.getAccuracy())) best = l;
        }
        return best;
    }

    static String how(Location l) {
        android.os.Bundle b = l.getExtras();
        return b == null ? "tower" : b.getString("how", "tower");
    }
}
