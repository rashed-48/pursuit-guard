package org.pursuit.guard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Html;

import java.net.InetSocketAddress;

/**
 * "Extra protection (optional)": grants WRITE_SECURE_SETTINGS to this app through the phone's own Wireless
 * debugging, with a live guide that watches the user's progress and pops up only the next step:
 *   1. Developer options off   -> About phone, "Build number" (tap 7 times)          [Settings.Global]
 *   2. Wireless debugging off  -> the Wireless debugging page itself: the switch      [its mDNS service]
 *   3. pairing window closed   -> same page: "Pair device with pairing code"
 *   4. pairing window open     -> heads-up with an inline reply for the 6-digit code  [pairing mDNS]
 *
 * Why notifications: Android closes the pairing window as soon as any activity comes on top of Settings, and
 * Settings hides other apps' overlay windows on the Wireless debugging screens (anti-tapjacking, verified on a
 * Samsung A54). The notification shade is the one place the code can be typed while the window stays open.
 * Keys exist only in memory for this one run.
 */
final class SelfGrant {
    private SelfGrant() {}

    static final String CHANNEL = "selfgrant2";
    static final int NOTIF_ID = 77;
    static final String KEY_CODE = "code";
    private static final long GUIDE_MS = 15 * 60_000L;

    private static volatile boolean guiding, codeAsked, busy;
    private static volatile InetSocketAddress pairingAt;
    private static volatile int shownStep;

    // ---------- Settings deep links, with the next option highlighted ----------

    /** The Wireless debugging page itself (as when long-pressing its Quick Settings tile). */
    static Intent wirelessDebuggingPage(Context c) {
        Intent i = new Intent("android.service.quicksettings.action.QS_TILE_PREFERENCES")
                .setClassName("com.android.settings", "com.android.settings.Settings$DevelopmentSettingsActivity")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, new ComponentName("com.android.settings",
                        "com.android.settings.development.qstile.DevelopmentTiles$WirelessDebugging"));
        highlight(i, "adb_pair_method_code_pref");
        if (c.getPackageManager().resolveActivity(i, 0) == null) return developerOptions();
        return i;
    }

    static Intent developerOptions() {
        return highlight(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), "toggle_adb_wireless");
    }

    static Intent aboutPhone() {
        return highlight(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), "build_number");
    }

    /** Android Settings flashes the preference with this key when the screen opens. */
    private static Intent highlight(Intent i, String key) {
        Bundle args = new Bundle();
        args.putString(":settings:fragment_args_key", key);
        i.putExtra(":settings:fragment_args_key", key);
        i.putExtra(":settings:show_fragment_args", args);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    static boolean developerOptionsOn(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
    }

    /** Connected to any Wi-Fi network, even one without internet (Android may then keep mobile data as default). */
    @SuppressWarnings("deprecation")
    static boolean onWifi(Context c) {
        try {
            android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
            for (android.net.Network n : cm.getAllNetworks()) {
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return true;
            }
            return false;
        } catch (Exception e) {
            return true;                      // can't tell: don't block the guide
        }
    }

    // ---------- the guide ----------

    /** Called from the app (foreground): opens the first screen right away, then follows the user. */
    static void start(Context c) {
        final Context app = c.getApplicationContext();
        try {
            c.startActivity(developerOptionsOn(c) ? wirelessDebuggingPage(c) : aboutPhone());
        } catch (Exception e) {
            try { c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
        }
        if (guiding) return;
        guiding = true;
        codeAsked = false;
        pairingAt = null;
        shownStep = 0;
        Work.later(new Runnable() {
            @Override public void run() { guide(app); }
        }, 500);
    }

    private static void guide(Context c) {
        long end = System.currentTimeMillis() + GUIDE_MS;
        try {
            while (guiding && System.currentTimeMillis() < end) {
                if (busy) { sleep(1000); continue; }
                if (LostMode.canWriteSecure(c)) { finished(c); return; }
                if (!developerOptionsOn(c)) {
                    step(c, 1, "ধাপ ১/৩: <b>Build number</b>-এ ৭ বার চাপুন<br>Step 1 of 3: tap <b>Build number</b> 7 times",
                            "<b>Software information</b> → <b>Build number</b>-এ দ্রুত ৭ বার চাপুন, যতক্ষণ না "
                            + "\"Developer mode has been turned on\" দেখায় (PIN চাইতে পারে)।<br>"
                            + "Step 1 of 3: open <b>Software information</b> and tap <b>Build number</b> 7 times.",
                            aboutPhone());
                    sleep(1500);
                    continue;
                }
                if (!onWifi(c)) {
                    // Wireless debugging refuses to switch on without a Wi-Fi network. No home Wi-Fi is common:
                    // another phone's hotspot works, and it needs no internet (pairing stays inside this phone).
                    step(c, 20, "Wi-Fi-এ যুক্ত হোন<br>Connect to Wi-Fi first",
                            "Wireless debugging-এর জন্য <b>যেকোনো Wi-Fi লাগবে</b>। Wi-Fi না থাকলে <b>অন্য কারো ফোনের Hotspot-এ যুক্ত হোন</b>, "
                            + "<b>Internet লাগবে না</b> (ওই ফোনের Mobile data বন্ধ থাকলেও চলবে)।<br>"
                            + "Wireless debugging <b>needs any Wi-Fi</b>. No Wi-Fi? <b>Connect to another phone's hotspot</b>. "
                            + "<b>Internet isn't needed</b> (its mobile data can even be off).",
                            new Intent(Settings.ACTION_WIFI_SETTINGS));
                    sleep(2000);
                    continue;
                }
                if (AdbWireless.discover(c, AdbWireless.CONNECT_SERVICE, 2500) == null) {
                    step(c, 2, "ধাপ ২/৩: উপরের <b>Switch-টি চালু</b> করুন<br>Step 2 of 3: switch <b>Wireless debugging</b> on",
                            "<b>Wireless debugging</b>-এর Switch চালু করে <b>Allow</b> চাপুন। <b>Wi-Fi চালু থাকতে হবে</b>। "
                            + "(এই Page না খুললে এখানে চাপুন)<br>"
                            + "Step 2 of 3: switch <b>Wireless debugging</b> on at the top, then <b>Allow</b>.",
                            wirelessDebuggingPage(c));
                    continue;
                }
                InetSocketAddress pair = AdbWireless.discover(c, AdbWireless.PAIRING_SERVICE, 3000);
                if (pair == null) {
                    codeAsked = false;
                    step(c, 3, "ধাপ ৩/৩: <b>Pair device with pairing code</b> চাপুন<br>Step 3 of 3: tap <b>Pair device with pairing code</b>",
                            "Switch-এর নিচের <b>Pair device with pairing code</b> চাপুন। Code দেখালে আমি একটা Notification পাঠাব, "
                            + "সেখানেই Code লিখবেন।<br>Step 3 of 3: tap <b>Pair device with pairing code</b>. When the code "
                            + "shows, a message pops up here to type it in.",
                            wirelessDebuggingPage(c));
                    continue;
                }
                pairingAt = pair;
                if (!codeAsked) {
                    codeAsked = true;
                    askCode(c, "👉 এখানে <b>✏️ Code লিখুন</b> চাপুন<br>👉 Tap <b>✏️ Enter code</b> here",
                            "Screen-এর ৬ সংখ্যার Code-টি এখানেই লিখে <b>➤</b> চাপুন। Code-এর Window খোলা থাকবে।<br>"
                            + "Tap <b>✏️ Enter code</b> below, type the 6 digits from the screen, press <b>➤</b>.");
                }
                sleep(2000);
            }
        } catch (Throwable t) {
            Prefs.log(c, "Extra protection guide stopped: " + t);
        } finally {
            guiding = false;
        }
    }

    /** From the notification reply: pair, connect, grant. */
    static void onCode(final Context c, String typed) {
        final String code = typed == null ? "" : typed.replaceAll("[^0-9]", "");
        if (code.length() != 6) {
            askCode(c, "✗ Code-টি ৬ সংখ্যার: আবার <b>✏️ Code লিখুন</b><br>✗ The code has 6 digits",
                    "আবার <b>✏️ Code লিখুন</b> চাপুন।<br>Tap <b>✏️ Enter code</b> again.");
            return;
        }
        busy = true;
        progress(c, "Pair করা হচ্ছে… / Pairing…");
        Work.later(new Runnable() {
            @Override public void run() {
                try { runGrant(c, code); } finally { busy = false; }
            }
        }, 0);
    }

    private static void runGrant(Context c, String code) {
        String pkg = c.getPackageName();
        try {
            AdbKeys keys = AdbKeys.generate();
            InetSocketAddress pairAt = pairingAt != null ? pairingAt : AdbWireless.discover(c, AdbWireless.PAIRING_SERVICE, 12000);
            if (pairAt == null) {
                codeAsked = false;
                shownStep = 0;
                return;                                   // the guide shows step 3 again
            }
            AdbWireless.pair(pairAt, code, keys, "PursuitGuard@" + Build.MODEL.replace(' ', '_'));
            progress(c, "Pair হয়েছে, চালু করা হচ্ছে… / Paired, finishing…");

            InetSocketAddress connectAt = AdbWireless.discover(c, AdbWireless.CONNECT_SERVICE, 15000);
            if (connectAt == null) throw new Exception("Wireless debugging connection not found");
            String out = AdbWireless.shell(connectAt, keys,
                    "pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS; "
                    + "settings put global sms_outgoing_check_max_count 300");
            if (!LostMode.canWriteSecure(c)) throw new Exception(out.isEmpty() ? "permission was not granted" : out);
            finished(c);
        } catch (AdbWireless.WrongCodeException e) {
            codeAsked = false;
            shownStep = 0;
            notify(c, base(c, "✗ Code ভুল / Wrong code",
                    "<b>Pair device with pairing code</b> আবার চাপুন, নতুন Code দিয়ে চেষ্টা করুন।<br>"
                    + "Tap <b>Pair device with pairing code</b> again and use the new code.").build());
            sleep(3000);
        } catch (Throwable t) {
            Prefs.log(c, "Extra protection failed: " + t);
            codeAsked = false;
            pairingAt = null;
            shownStep = 0;
            notify(c, base(c, "✗ হয়নি / Didn't work",
                    "<b>Pair device with pairing code</b> আবার চাপুন, নতুন Code দিন।<br>"
                    + "Tap <b>Pair device with pairing code</b> again for a new code.").build());
            sleep(3000);
        }
    }

    private static void finished(Context c) {
        guiding = false;
        Prefs.log(c, "Extra protection granted via Wireless debugging");
        TheftProtection.autoOnce(c);
        if (Prefs.armed(c)) GuardService.ensure(c);
        PendingIntent off = PendingIntent.getActivity(c, 79, wirelessDebuggingPage(c), PendingIntent.FLAG_IMMUTABLE);
        notify(c, base(c, "✓ অতিরিক্ত সুরক্ষা চালু / Extra protection is turned on",
                "শেষ কাজ: <b>এখানে চাপুন</b> → <b>Wireless debugging</b> বন্ধ করুন। Permission থেকে যাবে।<br>"
                + "Last thing: tap <b>here</b> and switch Wireless debugging <b>off</b>. The permission stays.")
                .setContentIntent(off)
                .setAutoCancel(true)
                .build());
    }

    // ---------- notifications ----------

    private static void step(Context c, int number, String titleHtml, String bodyHtml, Intent open) {
        if (shownStep == number) return;            // pop up once per step, not on every check
        shownStep = number;
        PendingIntent pi = PendingIntent.getActivity(c, 80 + number, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        notify(c, base(c, titleHtml, bodyHtml)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(null, "খুলুন / Open", pi).build())
                .setOngoing(true)
                .build());
    }

    /**
     * Code entry inside the notification (inline reply). Deliberately no content intent: tapping the body must not
     * open anything, because any screen on top of Settings closes the pairing window.
     */
    private static void askCode(Context c, String titleHtml, String bodyHtml) {
        shownStep = 4;
        RemoteInput input = new RemoteInput.Builder(KEY_CODE).setLabel("৬ সংখ্যার Code / 6-digit code").build();
        PendingIntent reply = PendingIntent.getBroadcast(c, 77, new Intent(c, SelfGrantReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        notify(c, base(c, titleHtml, bodyHtml)
                .addAction(new Notification.Action.Builder(null, "✏️ Code লিখুন / Enter code", reply).addRemoteInput(input).build())
                .setOngoing(true)
                .build());
    }

    private static void progress(Context c, String title) {
        notify(c, base(c, title, "").setProgress(0, 0, true).setOngoing(true).build());
    }

    private static Notification.Builder base(Context c, String titleHtml, String bodyHtml) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.deleteNotificationChannel("selfgrant");
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Extra protection setup", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(Html.fromHtml(pick(c, titleHtml), Html.FROM_HTML_MODE_LEGACY))
                .setCategory(Notification.CATEGORY_RECOMMENDATION);
        if (!bodyHtml.isEmpty()) {
            CharSequence text = Html.fromHtml(pick(c, bodyHtml), Html.FROM_HTML_MODE_LEGACY);
            b.setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text));
        }
        return b;
    }

    /**
     * Texts here are written "Bangla<br>English" or "Bangla / English": show only the phone's language.
     * (Split on " / " with spaces, so "ধাপ ১/৩" stays intact.)
     */
    static String pick(Context c, String s) {
        String[] parts = s.contains("<br>") ? s.split("<br>", 2) : s.contains(" / ") ? s.split(" / ", 2) : new String[]{s};
        if (parts.length < 2) return s;
        return (L.bn(c) ? parts[0] : parts[1]).trim();
    }

    private static void notify(Context c, Notification n) {
        c.getSystemService(NotificationManager.class).notify(NOTIF_ID, n);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
