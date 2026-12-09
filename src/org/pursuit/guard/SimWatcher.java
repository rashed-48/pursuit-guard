package org.pursuit.guard;

import android.content.Context;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Detects a foreign SIM. Android gives every new SIM card a new subscription id (the same card keeps its id),
 * so an active subscription that was not present when you armed the app = someone else's SIM.
 * The alert is sent THROUGH that SIM, so your contact sees the thief's number as the sender.
 */
final class SimWatcher {
    private SimWatcher() {}

    static List<SubscriptionInfo> active(Context c) {
        try {
            List<SubscriptionInfo> l = c.getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
            return l == null ? new ArrayList<SubscriptionInfo>() : l;
        } catch (SecurityException e) {
            return new ArrayList<>();
        }
    }

    static String key(SubscriptionInfo si) {
        return si.getSubscriptionId() + ":" + si.getMccString() + si.getMncString();
    }

    static String number(Context c, SubscriptionInfo si) {
        try {
            String n = c.getSystemService(SubscriptionManager.class).getPhoneNumber(si.getSubscriptionId());
            return n == null ? "" : n;
        } catch (Exception e) {
            return "";
        }
    }

    static String label(Context c, SubscriptionInfo si) {
        StringBuilder sb = new StringBuilder();
        sb.append(si.getCarrierName()).append(" (").append(si.getMccString()).append(si.getMncString())
          .append(", slot ").append(si.getSimSlotIndex() + 1).append(", id ").append(si.getSubscriptionId()).append(')');
        String n = number(c, si);
        if (!n.isEmpty()) sb.append(" no. ").append(n);
        return sb.toString();
    }

    static String describe(Context c) {
        List<SubscriptionInfo> subs = active(c);
        if (subs.isEmpty()) return "none active";
        StringBuilder sb = new StringBuilder();
        for (SubscriptionInfo si : subs) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(label(c, si));
        }
        return sb.toString();
    }

    static boolean isActive(Context c, int sub) {
        if (sub < 0) return false;
        for (SubscriptionInfo si : active(c)) if (si.getSubscriptionId() == sub) return true;
        return false;
    }

    static int firstActiveSub(Context c) {
        List<SubscriptionInfo> subs = active(c);
        return subs.isEmpty() ? -1 : subs.get(0).getSubscriptionId();
    }

    /** Remember the SIMs present right now as "yours". */
    static int baseline(Context c) {
        Set<String> keys = new HashSet<>();
        for (SubscriptionInfo si : active(c)) keys.add(key(si));
        Prefs.putStringSet(c, "known_sims", keys);
        Prefs.putStringSet(c, "alerted_sims", new HashSet<String>());
        Prefs.get(c).edit().putLong("missing_since", 0).putBoolean("missing_alerted", false).apply();
        return keys.size();
    }

    static synchronized void check(Context c) {
        if (!Prefs.armed(c)) return;
        Set<String> known = Prefs.stringSet(c, "known_sims");
        Set<String> alerted = Prefs.stringSet(c, "alerted_sims");
        List<SubscriptionInfo> subs = active(c);
        boolean anyKnown = false;

        for (SubscriptionInfo si : subs) {
            String k = key(si);
            if (known.contains(k)) { anyKnown = true; continue; }
            if (alerted.contains(k)) continue;

            String label = label(c, si);
            Prefs.log(c, "NEW SIM detected: " + label);
            Prefs.markSuspicious(c);
            String msg = Reporter.build(c, "NEW SIM inserted: " + label
                    + "\nTHIS SMS CAME FROM THE NEW SIM - the sender number is the thief's number.", true);
            Telegram.queueText(c, msg);
            boolean sent = false;
            for (String n : Prefs.trusted(c)) sent |= Reporter.sendSms(c, si.getSubscriptionId(), n, msg);
            if (sent) {
                // Queued (the SMS queue retries until it really leaves the phone).
                alerted.add(k);
                Prefs.putStringSet(c, "alerted_sims", alerted);
                Prefs.log(c, "SIM alert sent; tracking every 15 min x8");
                TrackAlarmReceiver.start(c, null, si.getSubscriptionId(), 8, 15, false);

                // Silent lost mode: lost screen + face photos by SMS (from this SIM) + Telegram. No siren, so the
                // thief doesn't learn the phone is reporting. The loud alarm is only for your own LOST command.
                if (!LostMode.isLost(c)) LostMode.enter(c, null, si.getSubscriptionId(), false);
                // Screen on right now = someone is holding the phone (probably just put the SIM in): photo now.
                if (c.getSystemService(android.os.PowerManager.class).isInteractive() && GuardService.locked(c)) {
                    Intruder.trigger(c, true);
                }
            }
        }

        SmsQueue.flush(c, !subs.isEmpty());   // a SIM may have just become usable: send anything waiting

        android.content.SharedPreferences p = Prefs.get(c);
        if (!known.isEmpty() && !anyKnown) {
            long now = System.currentTimeMillis();
            long since = p.getLong("missing_since", 0);
            if (since == 0) {
                since = now;
                p.edit().putLong("missing_since", now).apply();
                Prefs.log(c, "Your SIM is missing or still PIN-locked");
                Jobs.run(c, Jobs.task("check_sim"), MISSING_ALERT_MS + 60_000);   // re-check after the grace period
            }
            // Owner rebooting and typing the SIM PIN a bit later is normal. Missing for 10+ min while the phone
            // stays locked is not: tell Telegram over Wi-Fi/data (no SIM = no SMS).
            boolean locked = c.getSystemService(android.app.KeyguardManager.class).isDeviceLocked();
            if (locked && now - since >= MISSING_ALERT_MS && !p.getBoolean("missing_alerted", false)) {
                p.edit().putBoolean("missing_alerted", true).apply();
                Prefs.log(c, "SIM missing 10+ min while locked: Telegram alert queued");
                Telegram.queueText(c, Reporter.build(c, "Your SIM has been REMOVED (or not unlocked) for 10+ min and the phone is locked", true));
            }
        } else if (anyKnown) {
            p.edit().putLong("missing_since", 0).putBoolean("missing_alerted", false).apply();
        }
    }

    static final long MISSING_ALERT_MS = 10 * 60_000L;
}
