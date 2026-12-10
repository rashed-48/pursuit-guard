package org.pursuit.guard;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** What to do when the phone is gone: the exact SMS to send (with the user's own code filled in), then the police steps. */
public class LostHelpActivity extends Activity {

    @Override
    protected void onResume() {
        super.onResume();
        LinearLayout col = Ui.screen(this, L.t(this, "ফোন হারালে কী করবেন", "If your phone is lost"), true);
        String code = Prefs.code(this);
        if (code.isEmpty()) code = L.t(this, "<আপনার-Code>", "<your-code>");

        LinearLayout c1 = Ui.card(col);
        Ui.h2(c1, L.t(this, "১. অন্য যেকোনো ফোন থেকে SMS পাঠান", "1. Send an SMS from any other phone"));
        Ui.note(c1, L.t(this, "আপনার হারানো ফোনের নম্বরে পাঠান:", "Send it to your lost phone's number:"));
        command(c1, code + " LOST", L.t(this,
                "Lost mode: ফোন জোরে বাজবে, Screen-এ আপনার নম্বর দেখাবে, যে ফোন ধরবে তার ছবি আপনার কাছে আসবে।",
                "Lost mode: the phone rings loudly, shows your number, and sends you photos of whoever handles it."));
        Ui.note(c1, "📸 " + PhotoSms.costInfo(this)).setPadding(0, Ui.dp(this, 8), 0, 0);
        command(c1, code + " LOCATE", L.t(this, "ফোন কোথায় আছে, Map Link-সহ উত্তর আসবে।", "You get a reply with a map link."));

        LinearLayout c2 = Ui.card(col);
        Ui.h2(c2, L.t(this, "আরও Command", "More commands"));
        command(c2, code + " LOCK", L.t(this, "সাথে সাথে Screen Lock হবে। চোর খোলা ফোন হাতে পেলেও আবার PIN লাগবে।",
                "Locks the screen at once. Even if a thief has it unlocked, the PIN is needed again."));
        command(c2, code + " RING", L.t(this, "১ মিনিট জোরে বাজবে (Silent-এও)", "Rings loudly for 1 minute, even on silent"));
        command(c2, code + " TRACK 10", L.t(this, "প্রতি ১০ মিনিটে Location", "Location every 10 minutes"));
        command(c2, code + " REPORT", L.t(this, "Police-এর জন্য Report (PDF, Telegram-এ)", "Police report (PDF, to Telegram)"));
        command(c2, code + " FOUND", L.t(this, "ফোন পাওয়া গেলে সব বন্ধ", "Found it: turns everything off"));
        if (Telegram.configured(this)) {
            Ui.note(c2, L.t(this, "Telegram-এ SIM ছাড়াও কাজ করে: /lost /locate /lock /ring /found /report",
                    "In Telegram (works without a SIM): /lost /locate /lock /ring /found /report")).setPadding(0, Ui.dp(this, 12), 0, 0);
        }

        LinearLayout c3 = Ui.card(col);
        Ui.h2(c3, L.t(this, "২. এরপর যা করবেন", "2. Then"));
        Ui.body(c3, L.t(this, "• থানায় GD করুন (IMEI লাগবে)", "• File a GD at the police station (needs the IMEI)"));
        String imei = Prefs.get(this).getString("imei1", "");
        if (!imei.isEmpty()) command(c3, imei, L.t(this, "আপনার IMEI", "Your IMEI"));
        Ui.body(c3, L.t(this, "• Operator-এ ফোন করে SIM বন্ধ করুন (GP 121, Robi 121, Banglalink 121, Teletalk 121)",
                "• Call your operator to block the SIM (GP 121, Robi 121, Banglalink 121, Teletalk 121)")).setPadding(0, Ui.dp(this, 12), 0, 0);
        Ui.body(c3, L.t(this, "• bKash/Nagad/ব্যাংকে জানান", "• Tell bKash/Nagad/your bank")).setPadding(0, Ui.dp(this, 8), 0, 0);
        link(c3, L.t(this, "IMEI Block করুন: neir.btrc.gov.bd", "Block the IMEI: neir.btrc.gov.bd"), "https://neir.btrc.gov.bd");
        link(c3, L.t(this, "Google দিয়ে Lock করুন: android.com/lock", "Lock it with Google: android.com/lock"), "https://www.google.com/android/find");

        LinearLayout c4 = Ui.card(col);
        Ui.h2(c4, L.t(this, "ছবি SMS দেখবেন কীভাবে", "How to see a photo SMS"));
        Ui.body(c4, L.t(this, "লম্বা SMS-টি (শুরু data:image…) পুরোটা Copy করে Chrome-এর ঠিকানা বারে Paste করুন।",
                "Copy the whole long SMS (it starts with data:image…) and paste it into Chrome's address bar."));    }

    /** A command in a large monospace box with a Copy button. */
    private void command(LinearLayout parent, final String cmd, String what) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        box.setBackground(Ui.ripple(this, Ui.field(this), Ui.line(this), 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        box.setLayoutParams(lp);
        TextView t = Ui.text(box, cmd, 21, true, Ui.ink(this));
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        Ui.note(box, what + "   ·   " + L.t(this, "চাপলে Copy হবে", "tap to copy"));
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { Ui.copy(LostHelpActivity.this, cmd); }
        });
        parent.addView(box);
    }

    private void link(LinearLayout parent, String label, final String url) {
        Ui.button(parent, label, false, new View.OnClickListener() {
            public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
            }
        });
    }
}
