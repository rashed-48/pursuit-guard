package org.pursuit.guard;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.location.LocationManager;
import android.net.Uri;
import android.provider.Settings;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Everything that isn't needed day to day, grouped, each with one plain explanation. */
public class MoreActivity extends Activity {

    private boolean confirmOff;
    private boolean tgChange;          // Telegram already linked and the user tapped "Change bot"

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        confirmOff = false;            // a refresh must never leave "tap again to turn off" armed
        LinearLayout col = Ui.screen(this, L.t(this, "আরও Settings", "More settings"), true);

        // extra protection
        LinearLayout x = Ui.card(col);
        Ui.h2(x, L.t(this, "💪 অতিরিক্ত সুরক্ষা", "💪 Extra protection"));
        boolean on = LostMode.canWriteSecure(this);
        Ui.chip(x, on ? L.t(this, "✓ চালু করা আছে", "✓ Turned on") : L.t(this, "বন্ধ করা আছে", "Turned off"), on ? Ui.GOOD : Ui.muted(this));
        Ui.note(x, L.t(this, "চোর Location বন্ধ করলেও App আবার চালু করে দেবে, Google Theft protection নিজেই চালু হবে, Lost mode-এ Battery saver, আর SMS-এ আরও পরিষ্কার ছবি। "
                        + "একবারই করতে হয়, Wi-Fi লাগবে (না থাকলে অন্য ফোনের Hotspot, Internet লাগবে না)। App নিজেই সঠিক Page খুলে দেবে; Code দেখালে উপরের Notification-এর \"✏️ Code লিখুন\" চাপবেন।",
                "Switches location back on if a thief turns it off, turns on Google Theft protection for you, battery saver in lost mode, and clearer photo SMS. "
                        + "One time only, needs Wi-Fi (or another phone's hotspot, no internet needed). The app opens each page; when the code shows, tap \"✏️ Enter code\" in the message at the top."))
                .setPadding(0, Ui.dp(this, 8), 0, 0);
        Ui.boldIn(x, "Wi-Fi লাগবে (না থাকলে অন্য ফোনের Hotspot, Internet লাগবে না)",
                "needs Wi-Fi (or another phone's hotspot, no internet needed)");
        if (!on) {
            Ui.button(x, L.t(this, "শুরু করুন", "Start"), true, new View.OnClickListener() {
                public void onClick(View v) { SelfGrant.start(MoreActivity.this); } });
        }

        if (TheftProtection.supported(this)) theftCard(col);
        if (TheftProtection.netSupported(this)) netLockCard(col);

        // photo sms size + keep location + voice
        LinearLayout opt = Ui.card(col);
        Ui.h2(opt, L.t(this, "🔧 Options", "🔧 Options"));
        final boolean canBig = LostMode.canWriteSecure(this);
        Ui.body(opt, L.t(this, "SMS-এ ছবির Quality", "Photo SMS quality")).setPadding(0, Ui.dp(this, 8), 0, 0);
        String[] names = {L.t(this, "ছোট (~৯ SMS)", "Small (~9 SMS)"), L.t(this, "মাঝারি (~২০ SMS)", "Medium (~20 SMS)"), L.t(this, "বড় (~৩২ SMS)", "Large (~32 SMS)")};
        Ui.button(opt, names[PhotoSms.level(this)] + "  ⟳", false, new View.OnClickListener() {
            public void onClick(View v) {
                if (!canBig) { Ui.toast(MoreActivity.this, L.t(MoreActivity.this, "বড় ছবির জন্য অতিরিক্ত সুরক্ষা চালু করুন", "Turn on Extra protection for larger photos")); return; }
                int next = (PhotoSms.level(MoreActivity.this) + 1) % PhotoSms.BUDGETS.length;
                Prefs.get(MoreActivity.this).edit().putInt("photo_sms_level", next).apply();
                build();
            } });
        Ui.note(opt, PhotoSms.costInfo(this)).setPadding(0, Ui.dp(this, 8), 0, 0);
        final boolean keep = Prefs.get(this).getBoolean("keep_location", true);
        Ui.body(opt, L.t(this, "Location সবসময় চালু রাখা", "Keep location always on")).setPadding(0, Ui.dp(this, 14), 0, 0);
        Ui.chip(opt, keep ? L.t(this, "✓ চালু করা আছে", "✓ Turned on") : L.t(this, "বন্ধ করা আছে", "Turned off"),
                keep ? Ui.GOOD : Ui.muted(this));
        Ui.note(opt, keep
                ? L.t(this, "কেউ Location বন্ধ করলে App আবার চালু করে দেবে। নিজে Location বন্ধ রাখতে চাইলে আগে নিচের Button-এ এটা বন্ধ করুন।",
                        "If anyone turns location off, the app turns it back on. To keep location off yourself, first turn this off with the button below.")
                : L.t(this, "আপনি Location বন্ধ রাখতে পারবেন। শুধু Lost mode-এ, বা ফোন Lock থাকা অবস্থায় চুরির সন্দেহ হলে App Location চালু করবে।",
                        "You can keep location turned off. The app only turns it on in lost mode, or when theft is suspected while the phone is locked."))
                .setPadding(0, Ui.dp(this, 8), 0, 0);
        Ui.button(opt, keep ? L.t(this, "বন্ধ করুন", "Turn it off") : L.t(this, "চালু করুন", "Turn it on"), !keep, new View.OnClickListener() {
            public void onClick(View v) {
                final MoreActivity a = MoreActivity.this;
                Prefs.get(a).edit().putBoolean("keep_location", !keep).apply();
                LocationWarning.update(a);
                build();
                if (keep) return;
                // Just turned on: switch location on now, not only the next time someone switches it off.
                GuardService.ensure(a);
                LocationManager lm = a.getSystemService(LocationManager.class);
                if (lm == null || lm.isLocationEnabled()) return;
                if (!LostMode.canWriteSecure(a)) {
                    // Without Extra protection the app can't switch it on itself: take the user to the switch.
                    Ui.toast(a, L.t(a, "Location চালু করুন", "Turn location on"));
                    try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); } catch (Exception ignored) {}
                    return;
                }
                new Thread(new Runnable() {
                    public void run() {
                        final boolean ok = Reporter.ensureLocationOn(a);
                        LocationWarning.update(a);
                        a.runOnUiThread(new Runnable() { public void run() {
                            if (a.isFinishing() || a.isDestroyed()) return;
                            if (ok) {
                                Ui.toast(a, L.t(a, "✓ Location চালু করা হয়েছে", "✓ Location turned on"));
                            } else {
                                // Shouldn't happen, but never claim success: hand the user the switch instead.
                                Ui.toast(a, L.t(a, "Location চালু করুন", "Turn location on"));
                                try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); } catch (Exception ignored) {}
                            }
                            build();
                        } });
                    }
                }, "location-on").start();
            } });
        Ui.body(opt, L.t(this, "হারালে যে কথা বাজবে", "Spoken message when lost")).setPadding(0, Ui.dp(this, 14), 0, 0);
        Ui.button(opt, Voice.file(this).exists() ? L.t(this, "✓ তৈরি · আবার Record করুন", "✓ Ready · record again") : L.t(this, "তৈরি করুন", "Create"),
                false, new View.OnClickListener() { public void onClick(View v) { voice(); } });

        // evidence
        LinearLayout ev = Ui.card(col);
        Ui.h2(ev, L.t(this, "👮 Police Report", "👮 Police report"));
        Ui.note(ev, L.t(this, "IMEI, সময়, Location, চোরের SIM ও ছবিসহ PDF। Downloads Folder-এ Save হবে।",
                "A PDF with your IMEI, timeline, locations, the thief's SIM and photos. Saved to Downloads."));
        Ui.button(ev, L.t(this, "Report তৈরি করুন", "Create report"), false, new View.OnClickListener() {
            public void onClick(View v) { evidence(); } });

        // setup, log, off
        LinearLayout misc = Ui.card(col);
        Ui.button(misc, L.t(this, "Setup Guide আবার খুলুন", "Open the setup guide again"), false, new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MoreActivity.this, SetupActivity.class)); } });
        final TextView log = Ui.text(misc, Prefs.log(this), 12, false, Ui.muted(this));
        log.setTypeface(Typeface.MONOSPACE);
        log.setVisibility(View.GONE);
        log.setTextIsSelectable(true);
        Ui.button(misc, L.t(this, "Activity log দেখান", "Show activity log"), false, new View.OnClickListener() {
            public void onClick(View v) { log.setVisibility(log.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE); } });
        if (Prefs.armed(this)) {
            final TextView off = Ui.button(misc, L.t(this, "সুরক্ষা বন্ধ করুন", "Turn protection off"), false, null);
            off.setTextColor(Ui.BAD);
            off.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (!confirmOff) {
                        confirmOff = true;
                        off.setText(L.t(MoreActivity.this, "নিশ্চিত? আবার চাপুন", "Sure? Tap again"));
                        return;
                    }
                    disarm();
                } });
        }

        telegramCard(col);

        Ui.note(col, "Pursuit Guard · github.com/" + UpdateCheck.REPO + "\n"
                + L.t(this, "Tower Map-এর তথ্য © OpenCelliD (CC BY-SA 4.0)। শুধু নিজের ফোনে ব্যবহার করুন।",
                "Tower map data © OpenCelliD contributors (CC BY-SA 4.0). Use only on your own phone."))
                .setPadding(0, Ui.dp(this, 20), 0, 0);
    }

    /** Google's built-in screen lock on snatch / internet cut. With Extra protection one tap (or nothing) turns it on. */
    private void theftCard(LinearLayout col) {
        LinearLayout t = Ui.card(col);
        Ui.h2(t, L.t(this, "🛡 Google Theft protection", "🛡 Google Theft protection"));
        final boolean on = TheftProtection.isOn(this);
        Ui.chip(t, on ? L.t(this, "✓ চালু করা আছে", "✓ Turned on") : L.t(this, "বন্ধ করা আছে", "Turned off"), on ? Ui.GOOD : Ui.muted(this));
        Ui.note(t, L.t(this, "কেউ ফোন ছিনিয়ে দৌড় দিলে, বা Internet বন্ধ করে দিলে, ফোন নিজে থেকে Lock হয়ে যাবে।",
                "If someone snatches the phone and runs, or cuts its internet, the screen locks by itself."))
                .setPadding(0, Ui.dp(this, 8), 0, 0);
        if (!TheftProtection.hasScreenLock(this)) {
            Ui.note(t, L.t(this, "⚠ আগে ফোনে Screen lock (PIN বা Pattern) দিন, নাহলে এটা কিছুই Lock করতে পারবে না।",
                    "⚠ Set a screen lock (PIN or pattern) first, otherwise there is nothing to lock."))
                    .setPadding(0, Ui.dp(this, 8), 0, 0);
        }
        if (on) return;
        final boolean auto = LostMode.canWriteSecure(this);
        if (!auto) {
            Ui.note(t, L.t(this, "নিচের Button চাপুন, তারপর \"Theft detection lock\" আর \"Offline device lock\" চালু করুন।",
                    "Tap the button, then turn on \"Theft detection lock\" and \"Offline device lock\"."))
                    .setPadding(0, Ui.dp(this, 8), 0, 0);
        }
        Ui.button(t, auto ? L.t(this, "চালু করুন", "Turn it on") : L.t(this, "Settings খুলুন", "Open settings"), true,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        if (auto && TheftProtection.turnOn(MoreActivity.this, "More settings")) {
                            Ui.toast(MoreActivity.this, L.t(MoreActivity.this, "✓ Theft protection চালু করা হয়েছে", "✓ Theft protection turned on"));
                            build();
                            return;
                        }
                        try { startActivity(TheftProtection.page()); }
                        catch (Exception e) {
                            try { startActivity(TheftProtection.pageFallback()); } catch (Exception ignored) {}
                        }
                    }
                });
    }

    /** Samsung only: airplane mode / mobile data can't be switched off from the lock screen without the PIN. */
    private void netLockCard(LinearLayout col) {
        LinearLayout t = Ui.card(col);
        Ui.h2(t, L.t(this, "📶 Network Lock (Samsung)", "📶 Network lock (Samsung)"));
        final boolean on = TheftProtection.netOn(this);
        Ui.chip(t, on ? L.t(this, "✓ চালু করা আছে", "✓ Turned on") : L.t(this, "বন্ধ করা আছে", "Turned off"), on ? Ui.GOOD : Ui.muted(this));
        Ui.note(t, L.t(this, "ফোন Lock থাকলে চোর Airplane mode চালু বা Mobile data বন্ধ করতে পারবে না, তাই ফোন আপনার কাছে Location পাঠাতে পারবে।",
                "While the phone is locked, a thief can't turn on airplane mode or turn off mobile data, so the phone can still send you its location."))
                .setPadding(0, Ui.dp(this, 8), 0, 0);
        if (on) return;
        final boolean auto = LostMode.canWriteSecure(this);
        if (!auto) {
            Ui.note(t, L.t(this, "নিচের Button চাপুন → \"Secure lock settings\" → \"Lock network and security\" চালু করুন।",
                    "Tap the button → \"Secure lock settings\" → turn on \"Lock network and security\"."))
                    .setPadding(0, Ui.dp(this, 8), 0, 0);
        }
        Ui.button(t, auto ? L.t(this, "চালু করুন", "Turn it on") : L.t(this, "Settings খুলুন", "Open settings"), true,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        if (auto && TheftProtection.netTurnOn(MoreActivity.this, "More settings")) {
                            Ui.toast(MoreActivity.this, L.t(MoreActivity.this, "✓ Network Lock চালু করা হয়েছে", "✓ Network lock turned on"));
                            build();
                            return;
                        }
                        try { startActivity(TheftProtection.lockScreenPage()); }
                        catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); } catch (Exception ignored) {} }
                    }
                });
    }

    /**
     * Optional, so it sits last and starts with a question: people without Telegram answer "No" once and only see
     * a one-line reminder that SMS already does everything. "tg_use" = "" (not asked yet) / "yes" / "no".
     */
    private void telegramCard(LinearLayout col) {
        LinearLayout tg = Ui.card(col);
        Ui.h2(tg, L.t(this, "✈️ Telegram (Optional)", "✈️ Telegram (optional)"));
        final boolean linked = Telegram.configured(this);
        String use = Prefs.get(this).getString("tg_use", "");

        if (linked && !tgChange) {
            Ui.chip(tg, L.t(this, "✓ Linked", "✓ Linked"), Ui.GOOD);
            Ui.note(tg, L.t(this, "চুরির Alert আর রঙিন ছবি Telegram-এও আসবে। SIM ছাড়াও Command কাজ করবে (/locate, /lost)।",
                    "Theft alerts and colour photos also arrive in Telegram. Commands work without a SIM too (/locate, /lost)."))
                    .setPadding(0, Ui.dp(this, 8), 0, 0);
            Ui.button(tg, L.t(this, "Bot বদলান", "Change bot"), false, new View.OnClickListener() {
                public void onClick(View v) { tgChange = true; build(); } });
            return;
        }
        if (linked) use = "yes";

        if (use.isEmpty()) {
            Ui.body(tg, L.t(this, "আপনি কি Telegram ব্যবহার করেন?", "Do you use Telegram?")).setPadding(0, Ui.dp(this, 8), 0, 0);
            Ui.note(tg, L.t(this, "না করলেও সমস্যা নেই: সবকিছু SMS-এ কাজ করে।", "If not, that's fine: everything works by SMS."));
            Ui.button(tg, L.t(this, "হ্যাঁ, ব্যবহার করি", "Yes, I use Telegram"), true, telegramAnswer("yes"));
            Ui.button(tg, L.t(this, "না, বাদ দিন", "No, skip this"), false, telegramAnswer("no"));
            return;
        }

        if ("no".equals(use)) {
            Ui.note(tg, L.t(this, "বাদ দেওয়া হয়েছে। সবকিছু SMS-এ কাজ করবে।", "Skipped. Everything works by SMS."))
                    .setPadding(0, Ui.dp(this, 8), 0, 0);
            Ui.button(tg, L.t(this, "আমি Telegram ব্যবহার করি", "I do use Telegram"), false, telegramAnswer("yes"));
            return;
        }

        Ui.chip(tg, linked ? L.t(this, "✓ Linked", "✓ Linked") : L.t(this, "Link করা নেই", "Not linked"), linked ? Ui.GOOD : Ui.muted(this));
        Ui.note(tg, L.t(this, "পূর্ণ রঙিন ছবি আর SIM ছাড়াও Command (/locate, /lost)।\n"
                        + "১) Telegram-এ @BotFather → /newbot → একটা নাম দিন\n২) যে token দেবে সেটা নিচে Paste করুন\n"
                        + "৩) নতুন Bot-টি খুলে START চাপুন\n৪) \"Link করুন\" চাপুন",
                "Full-colour photos, and commands without a SIM (/locate, /lost).\n"
                        + "1) In Telegram: @BotFather → /newbot → pick a name\n2) Paste the token it gives you below\n"
                        + "3) Open your new bot and press START\n4) Tap \"Link\"")).setPadding(0, Ui.dp(this, 8), 0, 0);
        final EditText token = Ui.input(tg, "Bot token", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        token.setText(Telegram.token(this));
        Ui.button(tg, L.t(this, "Link করুন", "Link"), true, new View.OnClickListener() {
            public void onClick(View v) { linkTelegram(token.getText().toString().trim()); } });
        if (linked) {
            Ui.button(tg, L.t(this, "Cancel", "Cancel"), false, new View.OnClickListener() {
                public void onClick(View v) { tgChange = false; build(); } });
        } else {
            Ui.button(tg, L.t(this, "Telegram নেই, বাদ দিন", "I don't use Telegram, skip"), false, telegramAnswer("no"));
        }
    }

    private View.OnClickListener telegramAnswer(final String answer) {
        return new View.OnClickListener() {
            public void onClick(View v) {
                Prefs.get(MoreActivity.this).edit().putString("tg_use", answer).apply();
                build();
            }
        };
    }

    private void disarm() {
        Prefs.get(this).edit().putBoolean("armed", false).apply();
        Jobs.cancelPeriodic(this);
        TrackAlarmReceiver.stop(this);
        GuardService.stop(this);
        LocationWarning.update(this);
        Prefs.log(this, "Disarmed");
        confirmOff = false;
        Ui.toast(this, L.t(this, "সুরক্ষা বন্ধ হয়েছে", "Protection is turned off"));
        build();
    }

    private void voice() {
        String n = LostMode.contact(this);
        if (n.isEmpty()) { Ui.toast(this, L.t(this, "আগে \"পরিবার ও Secret code\"-এ নম্বর দিন", "Add a number in \"Family & secret code\" first")); return; }
        Ui.toast(this, L.t(this, "Record হচ্ছে…", "Recording…"));
        Voice.prepare(this, n, new Voice.Done() {
            @Override public void done(boolean ok, final String info) {
                Prefs.log(MoreActivity.this, "Voice: " + info);
                runOnUiThread(new Runnable() { public void run() { Ui.toast(MoreActivity.this, info); build(); } });
            }
        });
    }

    private void evidence() {
        Ui.toast(this, L.t(this, "তৈরি হচ্ছে…", "Creating…"));
        new Thread(new Runnable() {
            @Override public void run() {
                java.io.File pdf = EvidencePdf.build(MoreActivity.this);
                final String m;
                if (pdf == null) {
                    m = L.t(MoreActivity.this, "হয়নি", "Failed");
                } else {
                    EvidencePdf.saveToDownloads(MoreActivity.this, pdf);
                    Telegram.queueDocument(MoreActivity.this, pdf);
                    m = L.t(MoreActivity.this, "✓ Downloads-এ Save হয়েছে", "✓ Saved to Downloads");
                }
                runOnUiThread(new Runnable() { public void run() { Ui.toast(MoreActivity.this, m); } });
            }
        }).start();
    }

    private void linkTelegram(final String token) {
        if (!token.matches("\\d+:[A-Za-z0-9_-]{20,}")) {
            Ui.toast(this, L.t(this, "এটা Bot-এর token মনে হচ্ছে না", "That doesn't look like a bot token"));
            return;
        }
        Ui.toast(this, L.t(this, "Telegram-এ যোগাযোগ হচ্ছে…", "Contacting Telegram…"));
        new Thread(new Runnable() {
            @Override public void run() {
                String result;
                try {
                    String chat = Telegram.detectChat(token);
                    if (chat == null) {
                        result = L.t(MoreActivity.this, "Message পাওয়া যায়নি। Bot-টি খুলে START চাপুন, তারপর আবার চেষ্টা করুন।",
                                "No message found. Open your bot, press START, then try again.");
                    } else {
                        Prefs.get(MoreActivity.this).edit().putString("tg_token", token).putString("tg_chat", chat)
                                .putString("tg_use", "yes").apply();
                        tgChange = false;
                        Telegram.sendMessage(token, chat, "[PursuitGuard] Linked. Theft alerts and photos will arrive here.");
                        Prefs.log(MoreActivity.this, "Telegram linked (chat " + chat + ")");
                        result = L.t(MoreActivity.this, "✓ Link হয়েছে", "✓ Linked");
                    }
                } catch (Exception e) {
                    Prefs.log(MoreActivity.this, "Telegram link failed: " + e);
                    result = L.t(MoreActivity.this, "Telegram-এ যোগাযোগ করা যায়নি। Internet দেখে আবার চেষ্টা করুন।",
                            "Couldn't reach Telegram. Check the internet and try again.");
                }
                final String r = result;
                runOnUiThread(new Runnable() { public void run() { Ui.toast(MoreActivity.this, r); build(); } });
            }
        }).start();
    }
}
