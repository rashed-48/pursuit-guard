package org.pursuit.guard;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * First-run setup for ordinary users, in Bangla and English: one step at a time, each with a single button and a
 * tick when done. No PC needed. Explains Android's "restricted settings" step for apps installed from a download.
 */
public class SetupActivity extends Activity implements View.OnClickListener {

    private static final int REQ_PERMS = 1, REQ_BG = 2, REQ_CONTACT = 10;
    private static final int GREEN = Color.rgb(0, 106, 78), GREY = Color.rgb(110, 110, 110);

    private TextView sPerms, sBg, sAdmin, sBattery, sFull, restrictedHelp, doneText, sLocOn, sExtra;
    private EditText owner, trusted, code, lostContact, imei1, imei2;
    private CheckBox consent;
    private LinearLayout root;
    private boolean finished;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        root.setPadding(p, p, p, p);
        sv.addView(root);

        TextView t = text(root, "Pursuit Guard", 26, true, Color.BLACK);
        text(root, "আপনার ফোন চুরি হলে খুঁজে পেতে সাহায্য করবে। নিচের ধাপগুলো একবার করুন (৩-৫ মিনিট)।\n"
                + "Helps you find your phone if it's stolen. Do these steps once (3-5 minutes).", 15, false, GREY);

        // 0. consent
        LinearLayout c0 = card("নিজের ফোন / Your own phone",
                "এই App শুধু নিজের ফোনে Install করুন। অন্যের ফোনে গোপনে Install করা বেআইনি।\n"
                + "Install only on your own phone. Installing it on someone else's phone without consent is illegal.");
        consent = new CheckBox(this);
        consent.setText("এটা আমার নিজের ফোন / This is my own phone");
        c0.addView(consent);

        // 1. permissions
        LinearLayout c1 = card("১. Permissions",
                "নিচের Button চাপলে কয়েকটি প্রশ্ন আসবে (SMS, Location, Camera, ফোন)। প্রতিটিতে \"Allow\" চাপুন।\n"
                + "Location-এর প্রশ্নে \"While using the app\" চাপুন। \"সবসময়\" পরের ধাপে করবেন।\n"
                + "Tap the button below. A few questions pop up (SMS, location, camera, phone): tap \"Allow\" on each.\n"
                + "For location, tap \"While using the app\". \"All the time\" comes in the next step.");
        button(c1, "Permission দিন / Allow", "perms");
        restrictedHelp = text(c1, "⚠ কোনো প্রশ্ন না এলে, বা \"Restricted setting\" লেখা এলে:\n"
                + "১) নিচের \"App info খুলুন\" চাপুন  ২) উপরে ডানে ⋮ চাপুন  ৩) \"Allow restricted settings\" চাপুন  "
                + "৪) ফিরে এসে আবার \"Permission দিন\" চাপুন।\n"
                + "If nothing pops up, or you see \"Restricted setting\": 1) tap \"Open App info\" below  2) tap ⋮ (top right)  "
                + "3) tap \"Allow restricted settings\"  4) come back and tap \"Allow\" again.",
                13, false, Color.rgb(160, 60, 0));
        restrictedHelp.setVisibility(View.GONE);
        button(c1, "App info খুলুন / Open App info", "appinfo");
        sPerms = status(c1);

        // 2. background location
        LinearLayout c2 = card("২. সবসময় Location / Location all the time",
                "যাতে ফোন Lock থাকলেও, পকেটে থাকলেও App Location জানতে পারে। Button চাপলে একটা Page খুলবে: "
                + "সেখানে \"Allow all the time\" বেছে নিন, \"Use precise location\" চালু রাখুন, তারপর Back (←) চেপে ফিরে আসুন।\n"
                + "So the app can find the phone even when it's locked in a pocket. Tap the button: on the page that opens, "
                + "choose \"Allow all the time\", keep \"Use precise location\" turned on, then press back (←).");
        button(c2, "Page খুলুন / Open the page", "bg");
        sBg = status(c2);
        text(c2, "ফোনের Location-ও চালু রাখুন। বন্ধ থাকলে চুরি হলে ফোন খোঁজা কঠিন।\n"
                + "Also keep the phone's location turned on. If it's off, a stolen phone is hard to find.", 13, false, GREY);
        button(c2, "Location চালু করুন / Turn location on", "location");
        sLocOn = status(c2);

        // 3. device admin
        LinearLayout c3 = card("৩. চোর যেন App মুছতে না পারে / Stop a thief deleting the app",
                "কেউ ভুল PIN দিলে App তার ছবি তুলে আপনাকে জানাবে, আর চোর App-টি মুছতে পারবে না। "
                + "Button চাপুন, পরের Page-এর নিচে \"Activate\" চাপুন।\n"
                + "When someone enters a wrong PIN, the app photographs them and tells you, and a thief can't delete the app. "
                + "Tap the button, then tap \"Activate\" at the bottom of the next page.\n"
                + "(\"Restricted setting\" লেখা এলে / If it says \"Restricted setting\": App info → ⋮ → Allow restricted settings, as in step 1)");
        button(c3, "চালু করুন / Activate", "admin");
        sAdmin = status(c3);

        // 4. battery
        LinearLayout c4 = card("৪. Battery",
                "যাতে Battery বাঁচাতে গিয়ে ফোন App-টি বন্ধ করে না দেয়। Button চাপুন, তারপর \"Allow\" চাপুন।\n"
                + "So the phone never stops the app to save battery. Tap the button, then tap \"Allow\".");
        button(c4, "Permission দিন / Allow", "battery");
        sBattery = status(c4);
        if ("samsung".equalsIgnoreCase(android.os.Build.MANUFACTURER)) {
            text(c4, "Samsung ফোনে এটাও করুন: নিচের Button চাপুন → নিচে Scroll করে \"Background usage limits\" → "
                    + "\"Never auto sleeping apps\" → উপরে + চাপুন → Pursuit Guard-এ Tick দিন → \"Add\"।\n"
                    + "On Samsung also do this: tap the button below → scroll down to \"Background usage limits\" → "
                    + "\"Never auto sleeping apps\" → tap + at the top → tick Pursuit Guard → \"Add\".", 13, false, GREY);
            button(c4, "Battery Settings খুলুন / Open battery settings", "samsung_battery");
        }

        // 5. full screen (photo over the lock screen)
        LinearLayout c5 = card("৫. Lock অবস্থায় চোরের ছবি / Thief photo while locked",
                "ফোন Lock থাকলেও চোরের ছবি তুলতে এটা লাগে। Button চাপুন, \"Full screen alerts\" Page-এ \"Allow permission\" Switch-টি "
                + "চালু করুন, তারপর Back (←) চেপে ফিরে আসুন।\n"
                + "Needed to photograph a thief while the phone is locked. Tap the button; on the \"Full screen alerts\" page "
                + "turn on \"Allow permission\", then press back (←).");
        button(c5, "চালু করুন / Turn on", "full");
        sFull = status(c5);

        // 6. details
        LinearLayout c6 = card("৬. আপনার তথ্য / Your details",
                "পরিবারের নম্বর: চুরি হলে যাদের কাছে Alert আর Location SMS-এ যাবে। পরিবারের কারো নম্বর দিন, এই ফোনের নয়। "
                + "একাধিক হলে কমা (,) দিয়ে লিখুন।\n"
                + "Family numbers: the people who get the theft alerts and location by SMS. Use a family member's number, "
                + "not this phone's. Separate several with commas.");
        owner = field(c6, "আপনার নাম / Your name", InputType.TYPE_CLASS_TEXT);
        trusted = field(c6, "পরিবারের নম্বর / Family numbers (01XXXXXXXXX, ...)", InputType.TYPE_CLASS_PHONE);
        button(c6, "Contact থেকে বাছুন / Pick from contacts", "contact");
        code = field(c6, "Secret code", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        text(c6, "ফোন হারালে অন্য যেকোনো ফোন থেকে এই Code দিয়ে SMS পাঠাবেন, যেমন \"<Code> LOST\"। একটা Code বানিয়ে দেওয়া আছে, "
                + "চাইলে বদলাতে পারেন। Code-টি লিখে রাখুন আর পরিবারকে জানান।\n"
                + "If the phone is lost, you send this code by SMS from any other phone, e.g. \"<code> LOST\". "
                + "One is already filled in; you can change it. Write it down and tell your family.", 13, false, GREY);
        lostContact = field(c6, "হারালে Screen-এ যে নম্বর দেখাবে / Number shown when lost", InputType.TYPE_CLASS_PHONE);
        text(c6, "যে ফোনটি খুঁজে পাবে সে এই নম্বরে ফোন করবে। খালি রাখলে প্রথম পরিবারের নম্বরটি দেখাবে।\n"
                + "Whoever finds the phone will call this number. Leave it empty to use the first family number.", 13, false, GREY);
        imei1 = field(c6, "IMEI 1 (Optional)", InputType.TYPE_CLASS_NUMBER);
        imei2 = field(c6, "IMEI 2 (Optional)", InputType.TYPE_CLASS_NUMBER);
        button(c6, "IMEI দেখুন (*#06#) / Show my IMEI", "imei");
        text(c6, "Button চাপলে Dialer খুলবে; কিছু না দেখালে Call Button চাপুন। দুটি ১৫ অঙ্কের নম্বর দেখাবে, সেগুলো উপরে লিখুন। "
                + "থানায় GD করতে লাগবে।\n"
                + "The dialer opens; if nothing shows, press call. You'll see two 15-digit numbers: type them above. "
                + "Needed to file a police GD.", 13, false, GREY);

        // 7. finish
        LinearLayout c7 = card("৭. সুরক্ষা চালু / Turn on protection", "");
        Button go = button(c7, "সুরক্ষা চালু করুন / Turn on protection", "finish");
        go.setTextSize(18);
        doneText = text(c7, "", 14, false, GREEN);
        doneText.setVisibility(View.GONE);

        // ---- optional ----
        text(root, "\nআরও সুরক্ষা (Optional) / More protection (optional)", 20, true, Color.BLACK);

        if ("samsung".equalsIgnoreCase(android.os.Build.MANUFACTURER)) {
            LinearLayout s1 = card("Samsung: Lock screen থেকে বন্ধ করা আটকান / Block switching things off while locked",
                    "চোর যেন Lock screen থেকেই Location, Mobile data বা Airplane mode বদলাতে না পারে।\n"
                    + "So a thief can't switch off location or mobile data, or turn on airplane mode, from the lock screen.\n\n"
                    + "পরের Page-এ / On the next page: Secure lock settings → PIN দিন → \"Lock network and security\" চালু করুন। "
                    + "সাথে \"Require authentication to power off\" থাকলে সেটাও চালু করুন।");
            button(s1, "Settings খুলুন / Open settings", "samsung");
            text(s1, "(এটা App নিজে দেখতে পারে না, নিজে চালু করে নিন / The app can't check this, so turn it on yourself)", 12, false, GREY);
        }

        LinearLayout x = card("অতিরিক্ত সুরক্ষা / Extra protection",
                "চালু করলে: Location কেউ বন্ধ করলে App নিজেই আবার চালু করবে, Lost mode-এ Battery saver, আর চোরের আরও পরিষ্কার ছবি SMS-এ।\n"
                + "Adds: location is switched back on automatically, battery saver in lost mode, and clearer thief photos by SMS.\n\n"
                + "একবারই করতে হয়, ৩-৫ মিনিট, Wi-Fi চালু রাখুন (Wi-Fi না থাকলে অন্য ফোনের Hotspot-এ যুক্ত হোন, Internet লাগবে না)। \"শুরু করুন\" চাপলে App সঠিক Page খুলে দেবে আর "
                + "প্রতিটি ধাপ উপরে Notification হিসেবে দেখাবে।\n"
                + "Code দেখালে উপরে Notification আসবে → \"✏️ Code লিখুন\" চাপুন → Code লিখে ➤ চাপুন। (Notification-এর লেখায় নয়, Button-এ চাপুন।)\n\n"
                + "One time only, 3-5 minutes, keep Wi-Fi on (no Wi-Fi? connect to another phone's hotspot, no internet needed). Tap Start: the app opens the right page and pops up each step. "
                + "When the code shows, a message pops up → tap \"✏️ Enter code\" → type it → press ➤.");
        Ui.boldIn(x, "Wi-Fi চালু রাখুন (Wi-Fi না থাকলে অন্য ফোনের Hotspot-এ যুক্ত হোন, Internet লাগবে না)",
                "keep Wi-Fi on (no Wi-Fi? connect to another phone's hotspot, no internet needed)");
        button(x, "শুরু করুন / Start", "extra");
        sExtra = status(x);

        setContentView(sv);

        // Pre-fill
        owner.setText(Prefs.owner(this));
        trusted.setText(Prefs.get(this).getString("trusted", ""));
        String k = Prefs.code(this);
        code.setText(k.isEmpty() ? Arming.suggestCode() : k);
        lostContact.setText(Prefs.get(this).getString("lost_contact", ""));
        imei1.setText(Prefs.get(this).getString("imei1", ""));
        imei2.setText(Prefs.get(this).getString("imei2", ""));
        consent.setChecked(Prefs.get(this).getBoolean("consent", false));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode == REQ_PERMS && !Arming.smsAllowed(this)) restrictedHelp.setVisibility(View.VISIBLE);
        // Android stops asking after "Don't allow" twice (and never asks for restricted ones): the request then fails
        // silently and the button would seem dead. Send the user to the app's own page to allow it there.
        boolean blocked = false;
        for (int i = 0; i < permissions.length && i < results.length; i++) {
            if (results[i] != android.content.pm.PackageManager.PERMISSION_GRANTED
                    && !shouldShowRequestPermissionRationale(permissions[i])) blocked = true;
        }
        if (blocked) {
            // Sideloaded (Facebook) installs: SMS is "restricted" and greyed out until the ⋮ menu unlocks it.
            if (requestCode == REQ_PERMS && !Arming.smsAllowed(this))
                toast("উপরে ডানে ⋮ → \"Allow restricted settings\", তারপর Permissions → প্রতিটিতে Allow দিন / "
                        + "Tap ⋮ (top right) → \"Allow restricted settings\", then Permissions → allow each one");
            else toast("Permissions চাপুন → প্রতিটিতে Allow দিন / Tap Permissions → allow each one");
            open(Arming.appInfoIntent(this));
        }
        refresh();
    }

    /** "Allow" for something that's already allowed: Android shows nothing, so say so instead of looking dead. */
    private boolean already(boolean done, String what) {
        if (done) toast("✓ " + what);
        return done;
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (Exception e) { startActivity(Arming.appInfoIntent(this)); }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_CONTACT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try (Cursor cur = getContentResolver().query(data.getData(),
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                String n = cur.getString(0).replaceAll("[^0-9+]", "");
                String cur0 = trusted.getText().toString().trim();
                trusted.setText(cur0.isEmpty() ? n : cur0 + ", " + n);
                if (lostContact.getText().toString().trim().isEmpty()) lostContact.setText(n);
            }
        } catch (Exception e) {
            toast("Couldn't read that contact");
        }
    }

    private boolean checkConsent() {
        if (!consent.isChecked()) { toast("আগে নিশ্চিত করুন এটা আপনার ফোন / Confirm it's your own phone first"); return false; }
        Prefs.get(this).edit().putBoolean("consent", true).apply();
        return true;
    }

    private void refresh() {
        mark(sPerms, Arming.permissions(this));
        mark(sBg, Arming.backgroundLocation(this));
        mark(sAdmin, Arming.admin(this));
        mark(sBattery, Arming.battery(this));
        mark(sFull, Arming.fullScreen(this));
        boolean locOn = getSystemService(android.location.LocationManager.class).isLocationEnabled();
        sLocOn.setText(locOn ? "✓ Location চালু করা আছে / Location is turned on" : "✗ Location বন্ধ করা আছে / Location is turned off");
        sLocOn.setTextColor(locOn ? GREEN : Color.rgb(190, 30, 30));
        mark(sExtra, LostMode.canWriteSecure(this));
    }

    private void finishSetup() {
        if (!checkConsent()) return;
        String err = Arming.arm(this, owner.getText().toString(), trusted.getText().toString(), code.getText().toString(),
                lostContact.getText().toString(), imei1.getText().toString(), imei2.getText().toString());
        if (err != null) { toast(err); return; }
        String k = Prefs.code(this);
        StringBuilder missing = new StringBuilder();
        if (!Arming.backgroundLocation(this)) missing.append("\n• ধাপ ২ / step 2 (location)");
        if (!Arming.admin(this)) missing.append("\n• ধাপ ৩ / step 3 (wrong-PIN photos)");
        if (!Arming.battery(this)) missing.append("\n• ধাপ ৪ / step 4 (battery)");
        if (!Arming.fullScreen(this)) missing.append("\n• ধাপ ৫ / step 5 (photo)");
        doneText.setText("✓ সুরক্ষা চালু হয়েছে! / Protection is turned on!\n\n"
                + "ফোন হারালে যেকোনো ফোন থেকে এই নম্বরে SMS পাঠান / If lost, SMS your number from any phone:\n"
                + "   " + k + " LOST     (Lost mode / lost mode)\n"
                + "   " + k + " LOCATE   (Location / location)\n"
                + "   " + k + " FOUND    (পাওয়া গেছে / found)\n\n"
                + "এই Code লিখে রাখুন এবং পরিবারকে জানান। / Write this code down and tell your family."
                + (missing.length() > 0 ? "\n\nএখনও বাকি / Still to do (recommended):" + missing : ""));
        doneText.setVisibility(View.VISIBLE);
        if (finished) return;            // buttons below are added once
        finished = true;
        Button home = button((LinearLayout) doneText.getParent(), "Test SMS পাঠান / Send a test SMS", "test");
        button((LinearLayout) home.getParent(), "শেষ / Done", "done");
        toast("✓ Protection is turned on");
    }

    /** One click handler for every button, by action name (lambdas don't compile against android.jar here). */
    @Override
    public void onClick(View v) {
        String action = String.valueOf(v.getTag());
        switch (action) {
            case "perms":
                if (!checkConsent()) break;
                if (already(Arming.permissions(this), "আগেই দেওয়া আছে / Already allowed")) break;
                requestPermissions(Arming.PERMS, REQ_PERMS);
                break;
            case "appinfo":
                open(Arming.appInfoIntent(this));
                break;
            case "bg":
                if (!Arming.granted(this, Manifest.permission.ACCESS_FINE_LOCATION)) { toast("আগে ধাপ ১ করুন / Do step 1 first"); return; }
                if (already(Arming.backgroundLocation(this), "আগেই দেওয়া আছে / Already allowed")) break;
                requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQ_BG);
                break;
            case "admin":
                if (already(Arming.admin(this), "আগেই চালু করা আছে / Already turned on")) break;
                open(Arming.adminIntent(this));
                break;
            case "battery":
                if (already(Arming.battery(this), "আগেই দেওয়া আছে / Already allowed")) break;
                try { startActivity(Arming.batteryIntent(this)); }
                catch (Exception e) { open(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                break;
            case "samsung_battery":
                open(new Intent().setClassName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"));
                break;
            case "full":
                if (already(Arming.fullScreen(this), "আগেই চালু করা আছে / Already turned on")) break;
                open(Arming.fullScreenIntent(this));
                break;
            case "contact":
                try {
                    startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_CONTACT);
                } catch (Exception e) { toast("Contacts app not found"); }
                break;
            case "imei":
                try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode("*#06#")))); }
                catch (Exception e) { toast("Dialer-এ *#06# লিখুন / Dial *#06#"); }
                break;
            case "finish":
                finishSetup();
                break;
            case "test": {
                android.os.PersistableBundle b = Jobs.task("alert");
                b.putString("reason", "TEST alert - please ignore");
                b.putBoolean("test", true);                     // one try only, never queued for later
                Jobs.run(this, b, 0);
                toast("পাঠানো হচ্ছে… / Sending… (~40 s)");
                break;
            }
            case "location":
                if (already(getSystemService(android.location.LocationManager.class).isLocationEnabled(),
                        "Location আগেই চালু করা আছে / Location is already turned on")) break;
                open(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                break;
            case "samsung":
                try {
                    startActivity(new Intent().setClassName("com.android.settings", "com.android.settings.Settings$LockscreenSettingsActivity"));
                } catch (Exception e) {
                    startActivity(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS));
                }
                break;
            case "about":
                startActivity(new Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS));
                break;
            case "extra":
                if (LostMode.canWriteSecure(this)) { toast("✓ আগেই চালু আছে / Already on"); break; }
                if (!Arming.granted(this, Manifest.permission.POST_NOTIFICATIONS)) { toast("আগে ধাপ ১ করুন / Do step 1 first"); break; }
                SelfGrant.start(this);
                break;
            case "done":
                startActivity(new Intent(this, MainActivity.class));
                finish();
                break;
        }
    }

    // ---------- UI helpers ----------

    private LinearLayout card(String title, String body) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        c.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.rgb(213, 223, 217));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        c.setLayoutParams(lp);
        text(c, title, 18, true, Color.BLACK);
        if (!body.isEmpty()) text(c, body, 14, false, Color.rgb(60, 60, 60));
        root.addView(c);
        return c;
    }

    private TextView status(LinearLayout parent) {
        TextView s = text(parent, "", 14, true, GREY);
        return s;
    }

    private void mark(TextView s, boolean ok) {
        s.setText(ok ? "✓ হয়েছে / Done" : "○ বাকি / Not done yet");
        s.setTextColor(ok ? GREEN : GREY);
    }

    private TextView text(LinearLayout parent, String s, int sp, boolean bold, int color) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(4), 0, dp(4));
        tv.setTextIsSelectable(!bold);
        parent.addView(tv);
        return tv;
    }

    private EditText field(LinearLayout parent, String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        parent.addView(e);
        return e;
    }

    private Button button(LinearLayout parent, String label, String action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTag(action);
        b.setOnClickListener(this);
        parent.addView(b);
        return b;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    /**
     * Messages here are written "Bangla / English". Android 12+ cuts a toast after two lines, so show only the
     * chosen language (keeping a leading ✓ on both halves).
     */
    private void toast(String s) {
        int i = s.indexOf(" / ");
        if (i > 0) {
            String bn = s.substring(0, i), en = s.substring(i + 3);
            if (bn.startsWith("✓ ") && !en.startsWith("✓")) en = "✓ " + en;
            s = L.t(this, bn, en);
        }
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
