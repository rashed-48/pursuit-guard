package org.pursuit.guard;

import android.app.Activity;
import android.content.Intent;
import android.location.Location;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.view.View;
import android.widget.LinearLayout;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Try each feature safely: what it does in one line, one button. */
public class TestActivity extends Activity {

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout col = Ui.screen(this, L.t(this, "Test করুন", "Test it"), true);
        Ui.note(col, L.t(this, "ফোন চুরি হলে যা ঘটবে, এখানে নিরাপদে দেখে নিন।",
                "See safely what will happen if your phone is stolen.")).setPadding(0, Ui.dp(this, 6), 0, 0);

        test(col, "📩", L.t(this, "Test SMS", "Test SMS"),
                L.t(this, "পরিবারের কাছে Location-সহ একটি Test SMS যাবে (৪০ সেকেন্ড পর্যন্ত লাগতে পারে)।",
                        "Your family gets a test SMS with the location (can take up to 40 seconds)."),
                L.t(this, "পাঠান", "Send"), new Runnable() { public void run() {
                    if (!Prefs.armed(TestActivity.this)) { Ui.toast(TestActivity.this, L.t(TestActivity.this, "আগে Setup শেষ করুন", "Finish the setup first")); return; }
                    PersistableBundle b = Jobs.task("alert");
                    b.putString("reason", "TEST alert - please ignore");
                    b.putBoolean("test", true);                 // one try only, never queued for later
                    Jobs.run(TestActivity.this, b, 0);
                    Ui.toast(TestActivity.this, L.t(TestActivity.this, "পাঠানো হচ্ছে…", "Sending…"));
                } });

        test(col, "🟨", L.t(this, "হারানো ফোনের Screen", "Lost-phone screen"),
                L.t(this, "চোর বা যে ফোন পাবে সে কী দেখবে।", "What a thief or finder will see."),
                L.t(this, "দেখুন", "Show"), new Runnable() { public void run() {
                    startActivity(new Intent(TestActivity.this, CaptureActivity.class).putExtra(CaptureActivity.EXTRA_PREVIEW, true));
                } });

        test(col, "🔊", L.t(this, "Alarm", "Alarm"),
                L.t(this, "৩০ সেকেন্ড জোরে কথা, Flash আর কাঁপুনি। সাবধান, খুব জোরে বাজে!",
                        "30 seconds of loud voice, flashing light and vibration. Careful: it's very loud!"),
                L.t(this, "বাজান", "Play"), new Runnable() { public void run() {
                    Jobs.run(TestActivity.this, Jobs.task("lost_alarm"), 0);
                } });

        test(col, "🔒", L.t(this, "Screen Lock (LOCK)", "Screen lock (LOCK)"),
                L.t(this, "SMS-এ LOCK পাঠালে যা হবে: Screen সাথে সাথে Lock হবে। খুলতে আপনার PIN লাগবে।",
                        "What LOCK by SMS does: the screen locks at once. Your PIN opens it."),
                L.t(this, "Lock করুন", "Lock now"), new Runnable() { public void run() {
                    if (!LostMode.lockScreen(TestActivity.this, "test")) {
                        Ui.toast(TestActivity.this, L.t(TestActivity.this, "Permission নেই: Home Page-এ \"ঠিক করুন\" চাপুন",
                                "Not allowed yet: tap \"Fix\" on the home screen"));
                    }
                } });

        test(col, "📸", L.t(this, "চোরের ছবি", "Thief photo"),
                L.t(this, "সামনের Camera দিয়ে একটা ছবি তুলবে (Telegram Link করা থাকলে সেখানে যাবে)।",
                        "Takes a front-camera photo (sent to Telegram if it's linked)."),
                L.t(this, "ছবি তুলুন", "Take photo"), new Runnable() { public void run() {
                    startActivity(new Intent(TestActivity.this, CaptureActivity.class));
                } });

        test(col, "🖼️", L.t(this, "SMS-এ ছবি", "Photo by SMS"),
                L.t(this, "শেষ তোলা ছবিটি প্রথম পরিবারের নম্বরে SMS-এ যাবে। এই Test-এ প্রায় " + PhotoSms.n(this, PhotoSms.smsPerPhoto(this))
                                + "টি SMS খরচ হবে, এই ফোনের Balance থেকে।",
                        "Sends the latest photo by SMS to your first family number. This test uses about "
                                + PhotoSms.smsPerPhoto(this) + " SMS from this phone's balance."),
                L.t(this, "পাঠান", "Send"), new Runnable() { public void run() { photoSms(); } });

        test(col, "🗼", L.t(this, "Internet ছাড়া Location", "Location without internet"),
                L.t(this, "মোবাইল Tower থেকে আনুমানিক Location বের করতে পারছে কিনা।", "Checks the approximate location from the mobile tower."),
                L.t(this, "Test", "Check"), new Runnable() { public void run() { tower(); } });
    }

    private void test(LinearLayout col, String emoji, String title, String what, String action, final Runnable r) {
        LinearLayout card = Ui.card(col);
        Ui.h2(card, emoji + "  " + title);
        Ui.note(card, what);
        Ui.button(card, action, true, new View.OnClickListener() { public void onClick(View v) { r.run(); } });
    }

    private void photoSms() {
        final File[] photos = CaptureActivity.photoDir(this).listFiles();
        if (photos == null || photos.length == 0) {
            Ui.toast(this, L.t(this, "আগে \"চোরের ছবি\" Test করুন", "Try \"Thief photo\" first"));
            return;
        }
        Arrays.sort(photos);
        final File newest = photos[photos.length - 1];
        final List<String> t = Prefs.trusted(this);
        if (t.isEmpty()) { Ui.toast(this, L.t(this, "আগে পরিবারের নম্বর দিন", "Add a family number first")); return; }
        Ui.toast(this, L.t(this, "পাঠানো হচ্ছে…", "Sending…"));
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    String data = PhotoSms.encode(TestActivity.this, newest);
                    // A test: one try now, never queued. No balance / no signal = not sent, nothing goes out later.
                    boolean ok = Reporter.sendSmsOnce(TestActivity.this, t.get(0),
                            "[PursuitGuard] TEST photo. Next SMS = the photo: copy it whole and paste into Chrome's address bar.");
                    if (ok) ok = Reporter.sendSmsOnce(TestActivity.this, t.get(0), data);
                    msg = ok ? L.t(TestActivity.this, "পাঠানো হচ্ছে (" + PhotoSms.n(TestActivity.this, PhotoSms.parts(data)) + "টি SMS অংশ)…",
                                    "Sending (" + PhotoSms.parts(data) + " SMS parts)…")
                            : L.t(TestActivity.this, "যায়নি: Signal বা SIM নেই। পরে আর পাঠানো হবে না।",
                                    "Not sent: no signal or SIM. It won't be sent later.");
                } catch (Exception e) {
                    msg = "Failed: " + e.getMessage();
                }
                final String m = msg;
                runOnUiThread(new Runnable() { public void run() { Ui.toast(TestActivity.this, m); } });
            }
        }).start();
    }

    private void tower() {
        new Thread(new Runnable() {
            @Override public void run() {
                Location t = CellDb.locate(TestActivity.this);
                final String m = t == null
                        ? L.t(TestActivity.this, "এই Tower-টি Map-এ নেই (শহরের বাইরে এমন হয়)", "This tower isn't in the offline map (common outside cities)")
                        : String.format(Locale.US, L.t(TestActivity.this, "পাওয়া গেছে ±%d মিটার: %.5f, %.5f", "Found ±%d m: %.5f, %.5f"),
                                Math.round(t.getAccuracy()), t.getLatitude(), t.getLongitude());
                runOnUiThread(new Runnable() { public void run() { Ui.toast(TestActivity.this, m); } });
            }
        }).start();
    }
}
