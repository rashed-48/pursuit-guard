package org.pursuit.guard;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Everything that isn't needed day to day, grouped, each with one plain explanation. */
public class MoreActivity extends Activity {

    private boolean confirmOff;

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        confirmOff = false;            // a refresh must never leave "tap again to turn off" armed
        LinearLayout col = Ui.screen(this, L.t(this, "আরও সেটিংস", "More settings"), true);

        // extra protection
        LinearLayout x = Ui.card(col);
        Ui.h2(x, L.t(this, "💪 অতিরিক্ত সুরক্ষা", "💪 Extra protection"));
        boolean on = LostMode.canWriteSecure(this);
        Ui.chip(x, on ? L.t(this, "✓ চালু করা আছে", "✓ Turned on") : L.t(this, "বন্ধ করা আছে", "Turned off"), on ? Ui.GOOD : Ui.muted(this));
        Ui.note(x, L.t(this, "চোর লোকেশন বন্ধ করলেও অ্যাপ আবার চালু করে দেবে, হারানো মোডে ব্যাটারি সেভার, আর SMS-এ আরও পরিষ্কার ছবি। "
                        + "একবারই করতে হয়, Wi-Fi লাগবে। অ্যাপ নিজেই সঠিক পাতা খুলে দেবে; কোড দেখালে উপরের বার্তার \"✏️ কোড লিখুন\" চাপবেন।",
                "Switches location back on if a thief turns it off, battery saver in lost mode, and clearer photo SMS. "
                        + "One time only, needs Wi-Fi. The app opens each page; when the code shows, tap \"✏️ Enter code\" in the message at the top."))
                .setPadding(0, Ui.dp(this, 8), 0, 0);
        if (!on) {
            Ui.button(x, L.t(this, "শুরু করুন", "Start"), true, new View.OnClickListener() {
                public void onClick(View v) { SelfGrant.start(MoreActivity.this); } });
        }

        // telegram
        LinearLayout tg = Ui.card(col);
        Ui.h2(tg, L.t(this, "✈️ Telegram (ঐচ্ছিক)", "✈️ Telegram (optional)"));
        boolean linked = Telegram.configured(this);
        Ui.chip(tg, linked ? L.t(this, "✓ যুক্ত", "✓ Linked") : L.t(this, "যুক্ত নয়", "Not linked"), linked ? Ui.GOOD : Ui.muted(this));
        Ui.note(tg, L.t(this, "পূর্ণ রঙিন ছবি আর সিম ছাড়াও কমান্ড (/locate, /lost)।\n"
                        + "১) Telegram-এ @BotFather → /newbot → একটা নাম দিন\n২) যে token দেবে সেটা নিচে পেস্ট করুন\n"
                        + "৩) নতুন বটটি খুলে START চাপুন\n৪) \"যুক্ত করুন\" চাপুন",
                "Full-colour photos, and commands without a SIM (/locate, /lost).\n"
                        + "1) In Telegram: @BotFather → /newbot → pick a name\n2) Paste the token it gives you below\n"
                        + "3) Open your new bot and press START\n4) Tap \"Link\"")).setPadding(0, Ui.dp(this, 8), 0, 0);
        final EditText token = Ui.input(tg, "Bot token", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        token.setText(Telegram.token(this));
        Ui.button(tg, L.t(this, "যুক্ত করুন", "Link"), !linked, new View.OnClickListener() {
            public void onClick(View v) { linkTelegram(token.getText().toString().trim()); } });

        // photo sms size + keep location + voice
        LinearLayout opt = Ui.card(col);
        Ui.h2(opt, L.t(this, "🔧 পছন্দ", "🔧 Options"));
        final boolean canBig = LostMode.canWriteSecure(this);
        Ui.body(opt, L.t(this, "SMS-এ ছবির মান", "Photo SMS quality")).setPadding(0, Ui.dp(this, 8), 0, 0);
        String[] names = {L.t(this, "ছোট (~৯ SMS)", "Small (~9 SMS)"), L.t(this, "মাঝারি (~২০ SMS)", "Medium (~20 SMS)"), L.t(this, "বড় (~৩২ SMS)", "Large (~32 SMS)")};
        Ui.button(opt, names[PhotoSms.level(this)] + "  ⟳", false, new View.OnClickListener() {
            public void onClick(View v) {
                if (!canBig) { Ui.toast(MoreActivity.this, L.t(MoreActivity.this, "বড় ছবির জন্য অতিরিক্ত সুরক্ষা চালু করুন", "Turn on Extra protection for larger photos")); return; }
                int next = (PhotoSms.level(MoreActivity.this) + 1) % PhotoSms.BUDGETS.length;
                Prefs.get(MoreActivity.this).edit().putInt("photo_sms_level", next).apply();
                build();
            } });
        final boolean keep = Prefs.get(this).getBoolean("keep_location", true);
        Ui.body(opt, L.t(this, "লোকেশন সবসময় চালু রাখা", "Keep location always on")).setPadding(0, Ui.dp(this, 14), 0, 0);
        Ui.chip(opt, keep ? L.t(this, "✓ চালু করা আছে", "✓ Turned on") : L.t(this, "বন্ধ করা আছে", "Turned off"),
                keep ? Ui.GOOD : Ui.muted(this));
        Ui.note(opt, keep
                ? L.t(this, "কেউ লোকেশন বন্ধ করলে অ্যাপ আবার চালু করে দেবে। নিজে লোকেশন বন্ধ রাখতে চাইলে আগে নিচের বোতামে এটা বন্ধ করুন।",
                        "If anyone turns location off, the app turns it back on. To keep location off yourself, first turn this off with the button below.")
                : L.t(this, "আপনি লোকেশন বন্ধ রাখতে পারবেন। শুধু হারানো মোডে, বা ফোন লক থাকা অবস্থায় চুরির সন্দেহ হলে অ্যাপ লোকেশন চালু করবে।",
                        "You can keep location turned off. The app only turns it on in lost mode, or when theft is suspected while the phone is locked."))
                .setPadding(0, Ui.dp(this, 8), 0, 0);
        Ui.button(opt, keep ? L.t(this, "বন্ধ করুন", "Turn it off") : L.t(this, "চালু করুন", "Turn it on"), !keep, new View.OnClickListener() {
            public void onClick(View v) {
                Prefs.get(MoreActivity.this).edit().putBoolean("keep_location", !keep).apply();
                if (!keep) GuardService.ensure(MoreActivity.this);
                LocationWarning.update(MoreActivity.this);
                build();
            } });
        Ui.body(opt, L.t(this, "হারালে যে কথা বাজবে", "Spoken message when lost")).setPadding(0, Ui.dp(this, 14), 0, 0);
        Ui.button(opt, Voice.file(this).exists() ? L.t(this, "✓ তৈরি · আবার রেকর্ড করুন", "✓ Ready · record again") : L.t(this, "তৈরি করুন", "Create"),
                false, new View.OnClickListener() { public void onClick(View v) { voice(); } });

        // evidence
        LinearLayout ev = Ui.card(col);
        Ui.h2(ev, L.t(this, "👮 পুলিশ রিপোর্ট", "👮 Police report"));
        Ui.note(ev, L.t(this, "IMEI, সময়, লোকেশন, চোরের সিম ও ছবিসহ PDF। Downloads ফোল্ডারে সেভ হবে।",
                "A PDF with your IMEI, timeline, locations, the thief's SIM and photos. Saved to Downloads."));
        Ui.button(ev, L.t(this, "রিপোর্ট তৈরি করুন", "Create report"), false, new View.OnClickListener() {
            public void onClick(View v) { evidence(); } });

        // setup, log, off
        LinearLayout misc = Ui.card(col);
        Ui.button(misc, L.t(this, "সেটআপ গাইড আবার খুলুন", "Open the setup guide again"), false, new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MoreActivity.this, SetupActivity.class)); } });
        final TextView log = Ui.text(misc, Prefs.log(this), 12, false, Ui.muted(this));
        log.setTypeface(Typeface.MONOSPACE);
        log.setVisibility(View.GONE);
        log.setTextIsSelectable(true);
        Ui.button(misc, L.t(this, "কার্যক্রমের তালিকা দেখান", "Show activity log"), false, new View.OnClickListener() {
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

        Ui.note(col, "Pursuit Guard · github.com/" + UpdateCheck.REPO + "\n"
                + L.t(this, "টাওয়ার ম্যাপের তথ্য © OpenCelliD (CC BY-SA 4.0)। শুধু নিজের ফোনে ব্যবহার করুন।",
                "Tower map data © OpenCelliD contributors (CC BY-SA 4.0). Use only on your own phone."))
                .setPadding(0, Ui.dp(this, 20), 0, 0);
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
        if (n.isEmpty()) { Ui.toast(this, L.t(this, "আগে \"পরিবার ও গোপন কোড\"-এ নম্বর দিন", "Add a number in \"Family & secret code\" first")); return; }
        Ui.toast(this, L.t(this, "রেকর্ড হচ্ছে…", "Recording…"));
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
                    m = L.t(MoreActivity.this, "✓ Downloads-এ সেভ হয়েছে", "✓ Saved to Downloads");
                }
                runOnUiThread(new Runnable() { public void run() { Ui.toast(MoreActivity.this, m); } });
            }
        }).start();
    }

    private void linkTelegram(final String token) {
        if (!token.matches("\\d+:[A-Za-z0-9_-]{20,}")) {
            Ui.toast(this, L.t(this, "এটা বটের token মনে হচ্ছে না", "That doesn't look like a bot token"));
            return;
        }
        Ui.toast(this, L.t(this, "Telegram-এ যোগাযোগ হচ্ছে…", "Contacting Telegram…"));
        new Thread(new Runnable() {
            @Override public void run() {
                String result;
                try {
                    String chat = Telegram.detectChat(token);
                    if (chat == null) {
                        result = L.t(MoreActivity.this, "বার্তা পাওয়া যায়নি। বটটি খুলে START চাপুন, তারপর আবার চেষ্টা করুন।",
                                "No message found. Open your bot, press START, then try again.");
                    } else {
                        Prefs.get(MoreActivity.this).edit().putString("tg_token", token).putString("tg_chat", chat).apply();
                        Telegram.sendMessage(token, chat, "[PursuitGuard] Linked. Theft alerts and photos will arrive here.");
                        Prefs.log(MoreActivity.this, "Telegram linked (chat " + chat + ")");
                        result = L.t(MoreActivity.this, "✓ যুক্ত হয়েছে", "✓ Linked");
                    }
                } catch (Exception e) {
                    result = "Telegram: " + e.getMessage();
                }
                final String r = result;
                runOnUiThread(new Runnable() { public void run() { Ui.toast(MoreActivity.this, r); build(); } });
            }
        }).start();
    }
}
