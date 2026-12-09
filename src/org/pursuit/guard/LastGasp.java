package org.pursuit.guard;

import android.content.Context;
import android.os.SystemClock;

/** The "last message": sent when the phone is shutting down or about to die. Must finish within a few seconds. */
final class LastGasp {
    private LastGasp() {}

    private static final long SMS_RADIO_WINDOW_MS = 5000;

    static void run(Context c, String reason, boolean sms, boolean freshFix) {
        long start = SystemClock.elapsedRealtime();
        String msg = Reporter.build(c, reason, freshFix);
        Prefs.log(c, "Last message: " + reason + (sms ? " (SMS+Telegram)" : " (Telegram)"));

        int sent = 0;
        if (sms) {
            for (String n : Prefs.trusted(c)) if (Reporter.sendSms(c, -1, n, msg)) sent++;
        }

        if (Telegram.configured(c)) {
            boolean ok = false;
            try {
                ok = Telegram.sendMessage(Telegram.token(c), Telegram.chat(c), msg, 3500) == 200;
            } catch (Exception ignored) {}
            // No internet right now: the outbox survives the reboot and is delivered when a connection returns.
            if (!ok) Telegram.queueText(c, msg);
        }

        // Keep the radio alive long enough for the SMS to actually leave the phone.
        if (sent > 0) {
            long wait = SMS_RADIO_WINDOW_MS - (SystemClock.elapsedRealtime() - start);
            if (wait > 0) {
                try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
            }
        }
    }
}
