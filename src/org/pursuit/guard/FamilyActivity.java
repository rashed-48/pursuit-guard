package org.pursuit.guard;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Who gets the alerts, the secret code, the number shown when lost, and the IMEIs. Saving re-arms protection. */
public class FamilyActivity extends Activity {

    private static final int REQ_CONTACT = 10;
    private EditText owner, trusted, code, lostContact, imei1, imei2;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout col = Ui.screen(this, L.t(this, "পরিবার ও গোপন কোড", "Family & secret code"), true);

        LinearLayout c1 = Ui.card(col);
        Ui.h2(c1, L.t(this, "কারা সতর্কবার্তা পাবেন", "Who gets the alerts"));
        Ui.note(c1, L.t(this, "পরিবারের ১-৩ জনের নম্বর। এই ফোনের নিজের নম্বর দেবেন না।",
                "1 to 3 family numbers. Not this phone's own number."));
        trusted = Ui.input(c1, L.t(this, "বিশ্বস্ত নম্বর", "Trusted numbers"), InputType.TYPE_CLASS_PHONE);
        trusted.setHint("01XXXXXXXXX, 01XXXXXXXXX");
        Ui.button(c1, L.t(this, "+ কন্টাক্ট থেকে যোগ করুন", "+ Add from contacts"), false, new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_CONTACT);
                } catch (Exception e) { Ui.toast(FamilyActivity.this, "Contacts app not found"); }
            } });
        lostContact = Ui.input(c1, L.t(this, "হারালে স্ক্রিনে যে নম্বর দেখাবে", "Number shown on screen when lost"), InputType.TYPE_CLASS_PHONE);
        owner = Ui.input(c1, L.t(this, "আপনার নাম (সতর্কবার্তায় দেখাবে)", "Your name (shown in alerts)"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);

        LinearLayout c2 = Ui.card(col);
        Ui.h2(c2, L.t(this, "গোপন কোড", "Secret code"));
        Ui.note(c2, L.t(this, "ফোন হারালে অন্য ফোন থেকে এই কোড দিয়ে SMS পাঠাবেন। কাগজে লিখে রাখুন, পরিবারকে জানান।",
                "You'll text this code from another phone if yours is lost. Write it down and tell your family."));
        code = Ui.input(c2, L.t(this, "কোড (অক্ষর + সংখ্যা)", "Code (letters + numbers)"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        Ui.button(c2, L.t(this, "নতুন কোড বানিয়ে দিন", "Suggest a new code"), false, new View.OnClickListener() {
            public void onClick(View v) { code.setText(Arming.suggestCode()); } });

        LinearLayout c3 = Ui.card(col);
        Ui.h2(c3, "IMEI");
        Ui.note(c3, L.t(this, "পুলিশ রিপোর্ট আর IMEI ব্লক করতে লাগবে।", "Needed for the police report and to block the phone."));
        imei1 = Ui.input(c3, "IMEI 1", InputType.TYPE_CLASS_NUMBER);
        imei2 = Ui.input(c3, "IMEI 2", InputType.TYPE_CLASS_NUMBER);
        Ui.button(c3, L.t(this, "আমার IMEI দেখান (*#06#)", "Show my IMEI (*#06#)"), false, new View.OnClickListener() {
            public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode("*#06#")))); } catch (Exception ignored) {}
            } });

        Ui.button(col, L.t(this, "সেভ করুন", "Save"), true, new View.OnClickListener() {
            public void onClick(View v) { save(); } });

        owner.setText(Prefs.owner(this));
        trusted.setText(Prefs.get(this).getString("trusted", ""));
        code.setText(Prefs.code(this).isEmpty() ? Arming.suggestCode() : Prefs.code(this));
        lostContact.setText(Prefs.get(this).getString("lost_contact", ""));
        imei1.setText(Prefs.get(this).getString("imei1", ""));
        imei2.setText(Prefs.get(this).getString("imei2", ""));
    }

    private void save() {
        String oldContact = LostMode.contact(this);
        String err = Arming.arm(this, owner.getText().toString(), trusted.getText().toString(), code.getText().toString(),
                lostContact.getText().toString(), imei1.getText().toString(), imei2.getText().toString());
        if (err != null) { Ui.toast(this, err); return; }
        String newContact = LostMode.contact(this);
        if (!newContact.equals(oldContact) && !newContact.isEmpty()) {
            Voice.file(this).delete();                     // the spoken message contains the number: record it again
            Voice.prepare(this, newContact, new Voice.Done() {
                @Override public void done(boolean ok, String info) { Prefs.log(FamilyActivity.this, "Voice: " + info); }
            });
        }
        Ui.toast(this, L.t(this, "✓ সেভ হয়েছে", "✓ Saved"));
        finish();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_CONTACT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try (Cursor cur = getContentResolver().query(data.getData(),
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                String n = cur.getString(0).replaceAll("[^0-9+]", "");
                String now = trusted.getText().toString().trim();
                trusted.setText(now.isEmpty() ? n : now + ", " + n);
                if (lostContact.getText().toString().trim().isEmpty()) lostContact.setText(n);
            }
        } catch (Exception e) {
            Ui.toast(this, "Couldn't read that contact");
        }
    }
}
