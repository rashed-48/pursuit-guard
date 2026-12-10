package org.pursuit.guard;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.telephony.ServiceState;
import android.telephony.SmsManager;
import android.telephony.TelephonyManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Every outgoing SMS goes through here: written to an outbox, deleted only once Android reports it left the phone.
 * No SIM, no signal, airplane mode, phone restarted: it waits and goes out when a SIM has service again.
 * Refused by the network while the phone HAS signal (usually no balance): one more try after 2 minutes, then it is
 * dropped for good, so nothing goes out hours later after a recharge.
 *
 * Guard rails (a retry storm once crashed the app and triggered Android's "sending a large number of SMS" prompt):
 *  - only sends when the SIM is actually in service and airplane mode is off;
 *  - after a failure, waits 1, 2, 4 ... up to 60 min before the next try, with only ONE retry pending at a time;
 *  - at most 10 messages per round; messages older than 3 days are dropped.
 */
final class SmsQueue {
    private SmsQueue() {}

    private static final long STALE_SENDING_MS = 10 * 60_000L;
    private static final long MAX_AGE_MS = 3 * 24 * 3600_000L;
    private static final int MAX_PER_ROUND = 10;
    private static final Random RND = new Random();
    private static final AtomicBoolean retryPending = new AtomicBoolean(false);

    static File dir(Context c) {
        File d = new File(c.createDeviceProtectedStorageContext().getFilesDir(), "sms_outbox");
        d.mkdirs();
        return d;
    }

    static int pending(Context c) {
        String[] n = dir(c).list();
        return n == null ? 0 : n.length;
    }

    static int clear(Context c) {
        File[] fs = dir(c).listFiles();
        int n = 0;
        if (fs != null) for (File f : fs) if (f.delete()) n++;
        Prefs.get(c).edit().putInt("sms_fails", 0).putLong("sms_next_try", 0).apply();
        return n;
    }

    /** Queue and try to send right away. */
    static void enqueue(Context c, int sub, String to, String text) {
        if (to == null || to.isEmpty()) return;
        String name = String.format(Locale.US, "%013d_%04d.sms", System.currentTimeMillis(), RND.nextInt(10000));
        try (OutputStream os = new FileOutputStream(new File(dir(c), name))) {
            os.write((sub + "\n" + to + "\n" + text).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Prefs.log(c, "SMS queue write failed: " + e.getMessage());
            return;
        }
        flush(c, false);
    }

    /**
     * Tests from the "Test it" screen: one try right now, never queued or retried. No signal / no balance: the SMS is
     * simply not sent, and nothing goes out later. The result is shown as a toast.
     * @return false when it couldn't even be handed to Android (no SIM / no signal / error)
     */
    static boolean sendOnce(Context c, String to, String text) {
        if (to == null || to.isEmpty()) return false;
        int sub = SimWatcher.firstActiveSub(c);
        if (sub < 0 || !inService(c, sub)) {
            Prefs.log(c, "Test SMS not sent: no SIM or no signal (not kept for later)");
            return false;
        }
        try {
            SmsManager sm = c.getSystemService(SmsManager.class).createForSubscriptionId(sub);
            ArrayList<String> pieces = sm.divideMessage(text);
            String name = String.format(Locale.US, "%s%013d_%04d", TEST_PREFIX, System.currentTimeMillis(), RND.nextInt(10000));
            ArrayList<PendingIntent> si = new ArrayList<>();
            for (int i = 0; i < pieces.size(); i++) si.add(i == pieces.size() - 1 ? sentIntent(c, name) : null);
            sm.sendMultipartTextMessage(to, null, pieces, si, null);
            return true;
        } catch (Exception e) {
            Prefs.log(c, "Test SMS not sent (" + e.getClass().getSimpleName() + ", not kept for later)");
            return false;
        }
    }

    private static final String TEST_PREFIX = "test_";

    static void flush(Context c) { flush(c, false); }

    /** @param force ignore the back-off timer (a SIM just appeared, airplane mode just went off). */
    static synchronized void flush(Context c, boolean force) {
        File[] files = dir(c).listFiles();
        if (files == null || files.length == 0) return;
        Arrays.sort(files);
        long now = System.currentTimeMillis();

        for (File f : files) {
            long born = born(f);
            if (born > 0 && now - born > MAX_AGE_MS) {
                f.delete();
                Prefs.log(c, "Dropped an SMS older than 3 days");
            } else if (f.getName().endsWith("_r.sms") && now - f.lastModified() > REFUSED_MAX_WAIT_MS) {
                // Refused once (no balance?) and the 2-minute retry never ran (app was asleep): drop it, never send late.
                f.delete();
                Prefs.log(c, "SMS not sent: refused by the network earlier (no balance?) - dropped, it will NOT be sent later");
            } else if (f.getName().endsWith(".sending") && now - f.lastModified() > STALE_SENDING_MS) {
                f.renameTo(new File(f.getParent(), base(f) + ".sms"));
            }
        }

        // A forced try (SIM event) may skip the back-off, but at most once per 10 minutes.
        if (force) {
            if (now - Prefs.get(c).getLong("sms_last_force", 0) < 10 * 60_000L) force = false;
            else Prefs.get(c).edit().putLong("sms_last_force", now).apply();
        }
        if (!force && now < Prefs.get(c).getLong("sms_next_try", 0)) return;      // backing off
        int sub0 = SimWatcher.firstActiveSub(c);
        if (sub0 < 0 || !inService(c, sub0)) {                                      // no SIM / no signal / airplane
            scheduleRetry(c, 5 * 60_000L);
            return;
        }

        files = dir(c).listFiles();
        if (files == null) return;
        Arrays.sort(files);
        int sent = 0;
        for (File f : files) {
            if (!f.getName().endsWith(".sms")) continue;
            if (sent >= MAX_PER_ROUND) { scheduleRetry(c, 60_000L); break; }
            String[] parts;
            try { parts = read(f).split("\n", 3); } catch (Exception e) { f.delete(); continue; }
            if (parts.length < 3) { f.delete(); continue; }
            int sub;
            try { sub = Integer.parseInt(parts[0]); } catch (NumberFormatException e) { sub = -1; }
            if (!SimWatcher.isActive(c, sub)) sub = sub0;
            String to = parts[1], text = parts[2];

            File sending = new File(f.getParent(), base(f) + ".sending");
            if (!f.renameTo(sending)) continue;
            sending.setLastModified(System.currentTimeMillis());
            try {
                SmsManager sm = c.getSystemService(SmsManager.class).createForSubscriptionId(sub);
                ArrayList<String> pieces = sm.divideMessage(text);
                ArrayList<PendingIntent> si = new ArrayList<>();
                for (int i = 0; i < pieces.size(); i++) si.add(i == pieces.size() - 1 ? sentIntent(c, sending.getName()) : null);
                sm.sendMultipartTextMessage(to, null, pieces, si, null);
                sent++;
            } catch (Exception e) {
                sending.renameTo(f);
                backOff(c, "SMS to " + to + " not sent (" + e.getClass().getSimpleName() + ")");
                return;
            }
        }
    }

    /** Called by SmsSentReceiver with Android's result for the last part of a message. */
    static void onResult(Context c, String name, int resultCode) {
        if (name.startsWith(TEST_PREFIX)) {                   // a test: report it, never retry
            boolean ok = resultCode == Activity.RESULT_OK;
            Prefs.log(c, ok ? "Test SMS sent" : "Test SMS not sent (code " + resultCode + ", no balance or signal?) - not kept for later");
            Ui.toastFromAnyThread(c, ok
                    ? L.t(c, "✓ Test SMS পাঠানো হয়েছে", "✓ Test SMS sent")
                    : L.t(c, "Test SMS যায়নি (Balance বা Signal নেই?)। পরে আর পাঠানো হবে না।",
                            "Test SMS not sent (no balance or signal?). It won't be sent later."));
            return;
        }
        File sending = new File(dir(c), name);
        if (!sending.exists()) return;
        if (resultCode == Activity.RESULT_OK) {
            sending.delete();
            Prefs.get(c).edit().putInt("sms_fails", 0).putLong("sms_next_try", 0).apply();
        } else {
            int sub = SimWatcher.firstActiveSub(c);
            boolean noSignal = resultCode == SmsManager.RESULT_ERROR_RADIO_OFF || resultCode == SmsManager.RESULT_ERROR_NO_SERVICE
                    || resultCode == 9 /* RESULT_RADIO_NOT_AVAILABLE */ || resultCode == 100 /* RESULT_RIL_RADIO_NOT_AVAILABLE */
                    || sub < 0 || !inService(c, sub);
            if (noSignal) {
                // No signal / airplane mode / no SIM: keep it and send when the phone has service again (a thief's
                // airplane mode or a dead zone must not lose the alert).
                sending.renameTo(new File(sending.getParent(), base(sending) + ".sms"));
                backOff(c, "SMS waiting for signal (code " + resultCode + ")");
                return;
            }
            // The phone HAD signal and the network still refused it: usually no balance. Try once more in 2 minutes
            // (a passing network hiccup), then drop it, so it never goes out hours later after a recharge.
            if (base(sending).endsWith("_r")) {
                sending.delete();
                Prefs.get(c).edit().putInt("sms_fails", 0).putLong("sms_next_try", 0).apply();
                Prefs.log(c, "SMS not sent: the network refused it twice (no balance?) - dropped, it will NOT be sent later");
                return;
            }
            File refused = new File(sending.getParent(), base(sending) + "_r.sms");
            sending.renameTo(refused);
            refused.setLastModified(System.currentTimeMillis());
            Prefs.get(c).edit().putLong("sms_next_try", System.currentTimeMillis() + RETRY_REFUSED_MS).apply();
            Prefs.log(c, "SMS refused by the network (code " + resultCode + ", no balance?) - one more try in 2 min, then dropped");
            scheduleRetry(c, RETRY_REFUSED_MS);
        }
    }

    private static final long RETRY_REFUSED_MS = 2 * 60_000L;
    private static final long REFUSED_MAX_WAIT_MS = 15 * 60_000L;

    private static void backOff(Context c, String why) {
        int n = Prefs.get(c).getInt("sms_fails", 0) + 1;
        long delay = Math.min(60_000L << Math.min(n - 1, 6), 3600_000L);           // 1, 2, 4 ... 60 min
        Prefs.get(c).edit().putInt("sms_fails", n).putLong("sms_next_try", System.currentTimeMillis() + delay).apply();
        if (n == 1 || n % 5 == 0) Prefs.log(c, why + " - retry in " + (delay / 60_000) + " min");
        scheduleRetry(c, delay);
    }

    /** At most one retry waiting at any time. */
    private static void scheduleRetry(final Context c, long delayMs) {
        if (!retryPending.compareAndSet(false, true)) return;
        final Context app = c.getApplicationContext();
        Work.later(new Runnable() {
            @Override public void run() {
                retryPending.set(false);
                flush(app, false);
            }
        }, delayMs);
    }

    static boolean inService(Context c, int sub) {
        try {
            if (Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1) return false;
            ServiceState ss = c.getSystemService(TelephonyManager.class).createForSubscriptionId(sub).getServiceState();
            return ss == null || ss.getState() == ServiceState.STATE_IN_SERVICE;
        } catch (Exception e) {
            return true;      // can't tell: try, the back-off limits the damage
        }
    }

    private static long born(File f) {
        try { return Long.parseLong(f.getName().substring(0, 13)); } catch (Exception e) { return 0; }
    }

    private static PendingIntent sentIntent(Context c, String name) {
        Intent i = new Intent(c, SmsSentReceiver.class).putExtra("file", name);
        return PendingIntent.getBroadcast(c, name.hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static String base(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? n : n.substring(0, dot);
    }

    private static String read(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
