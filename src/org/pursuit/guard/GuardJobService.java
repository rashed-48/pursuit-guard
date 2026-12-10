package org.pursuit.guard;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;
import android.os.PersistableBundle;

import java.util.List;

public class GuardJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        final PersistableBundle b = params.getExtras();
        new Thread(new Runnable() {
            @Override public void run() {
                boolean retry = false;
                try {
                    retry = handle(GuardJobService.this, b);
                } catch (Throwable t) {
                    Prefs.log(GuardJobService.this, "Error: " + t);
                } finally {
                    jobFinished(params, retry);
                }
            }
        }, "guard-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return false; }

    /** @return true if the job should be retried later (only the Telegram outbox uses this). */
    static boolean handle(Context c, PersistableBundle b) {
        String task = b.getString("task", "");
        int sub = b.getInt("sub", -1);
        String to = b.getString("to", null);

        switch (task) {
            case "flush":
                return !Telegram.flush(c);

            case "check_sim":
                GuardService.ensure(c);          // restart the always-on service if the system killed it
                SimWatcher.check(c);
                if (Telegram.configured(c) && Telegram.pending(c) > 0) Telegram.flush(c);
                break;

            case "alert": {
                String msg = Reporter.build(c, b.getString("reason", "ALERT"), true);
                if (b.getBoolean("test", false)) {
                    // "Test it" screen: one try now, never queued (no balance / no internet = simply not sent).
                    if (Telegram.configured(c)) {
                        try { Telegram.sendMessage(Telegram.token(c), Telegram.chat(c), msg); }
                        catch (Exception e) { Prefs.log(c, "Test Telegram message not sent (no internet?) - not kept for later"); }
                    }
                    boolean any = false;
                    for (String n : Prefs.trusted(c)) any |= Reporter.sendSmsOnce(c, n, msg);
                    if (!any) Ui.toastFromAnyThread(c, L.t(c, "Test SMS যায়নি: Signal বা SIM নেই। পরে আর পাঠানো হবে না।",
                            "Test SMS not sent: no signal or SIM. It won't be sent later."));
                    break;
                }
                Telegram.queueText(c, msg);
                int ok = 0;
                for (String n : Prefs.trusted(c)) if (Reporter.sendSms(c, sub, n, msg)) ok++;
                Prefs.log(c, "Alert sent to " + ok + " number(s): " + b.getString("reason", ""));
                break;
            }

            case "locate": {
                if (b.getBoolean("tg_only", false) || to == null) {
                    Telegram.sendNowOrQueue(c, Reporter.build(c, "Location (requested via Telegram)", true));
                    break;
                }
                String msg = Reporter.build(c, "Location (requested by " + to + ")", true);
                Telegram.queueText(c, msg);
                Reporter.sendSms(c, sub, to, msg);
                // If someone outside the trusted list asked (e.g. you, from a borrowed phone), copy your first contact.
                List<String> t = Prefs.trusted(c);
                if (!Prefs.isTrusted(c, to) && !t.isEmpty()) Reporter.sendSms(c, sub, t.get(0), msg);
                Prefs.log(c, "Location sent to " + to);
                break;
            }

            case "boot_check": {
                if (!GuardService.locked(c)) {
                    Prefs.log(c, "Forced restart, but you unlocked within 2 min - no alert");
                    break;
                }
                Prefs.markSuspicious(c);
                // Before the first unlock only GPS works (Google's network location isn't running yet), and a cold
                // GPS start can take over a minute: wait up to 90 s, then fall back to the last saved position.
                String msg = Reporter.build(c, "Phone was FORCE-RESTARTED and nobody has unlocked it for 2 min", true, 90);
                Telegram.queueText(c, msg);   // goes out over Wi-Fi/data whenever available
                int ok = 0;
                for (String n : Prefs.trusted(c)) if (Reporter.sendSms(c, -1, n, msg)) ok++;
                Prefs.log(c, "Forced-restart alert: Telegram queued, SMS to " + ok
                        + (ok == 0 ? " (no usable SIM yet - SIM PIN?)" : ""));
                // Keep trying: once the phone is carried outdoors, GPS gets a fix.
                TrackAlarmReceiver.start(c, null, -1, 6, 10, false);
                break;
            }

            case "report": {
                java.io.File pdf = EvidencePdf.build(c);
                if (pdf == null) {
                    Prefs.log(c, "Evidence pack failed");
                    break;
                }
                Telegram.queueDocument(c, pdf);
                Prefs.log(c, "Evidence pack built: " + pdf.getName() + (Telegram.configured(c) ? " (queued for Telegram)" : ""));
                break;
            }

            case "sms_flush":
                SmsQueue.flush(c);
                break;

            case "lost_alarm":
                Prefs.log(c, "Lost alarm: voice + flash + vibration, 30 s");
                LostMode.alarm(c, 30);
                break;

            case "ring":
                Prefs.log(c, "Ringing alarm");
                Ringer.ring(c, 60);
                break;

            case "reply":
                Reporter.sendSms(c, sub, to, b.getString("text", ""));
                break;

            case "track": {
                int left = b.getInt("left", 0);
                int interval = b.getInt("interval", 15);
                boolean tgOnly = b.getBoolean("tg_only", false);
                String msg = Reporter.build(c, "Tracking (" + (left - 1) + " more)", true, 75);
                Telegram.queueText(c, msg);
                if (tgOnly) {
                    // command came from Telegram: answer there only
                } else if (to != null) {
                    Reporter.sendSms(c, sub, to, msg);
                } else {
                    for (String n : Prefs.trusted(c)) Reporter.sendSms(c, sub, n, msg);
                }
                if (left - 1 > 0 && Prefs.get(c).getBoolean("tracking", false)) {
                    TrackAlarmReceiver.schedule(c, to, sub, left - 1, interval, interval * 60_000L, tgOnly);
                } else {
                    Prefs.get(c).edit().putBoolean("tracking", false).apply();
                    Prefs.log(c, "Tracking finished");
                }
                break;
            }
        }
        return false;
    }
}
