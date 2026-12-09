package org.pursuit.guard;

import android.Manifest;
import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final String[] PERMS = {
            Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS,
    };

    private static final String HELP =
            "AUTOMATIC ALERTS to your trusted numbers:\n"
          + " - A new SIM is inserted. The SMS is sent FROM that SIM,\n"
          + "   so the sender number is the thief's number.\n"
          + "   Then a location report every 15 min (8 times), and\n"
          + "   SILENT lost mode: lost screen + face photos by SMS.\n"
          + " - Any SMS that can't go out (no SIM / SIM locked / no\n"
          + "   signal) waits and is sent when a SIM works again.\n"
          + " - 3 wrong PIN attempts.\n"
          + " - From the 2nd wrong PIN: front-camera photo\n"
          + "   (sent to Telegram, max 3 per streak).\n"
          + " - Your SIM missing 10+ min while locked (Telegram).\n"
          + "   Telegram copies of every alert are sent as soon as\n"
          + "   the phone has Wi-Fi or data.\n"
          + " - LAST MESSAGE: phone shutting down/restarting while\n"
          + "   locked -> last location by SMS + Telegram.\n"
          + " - FORCED RESTART (side + vol down): when the phone is\n"
          + "   back on and nobody unlocks it within 2 min -> alert.\n"
          + " - Battery 5% while locked -> Telegram (and SMS in\n"
          + "   alert mode).\n"
          + "   Alert mode = 24 h after any theft sign or command.\n\n"
          + "REMOTE COMMANDS - send an SMS from ANY phone:\n"
          + "   <code> LOCATE    reply with location\n"
          + "   <code> RING      loud alarm 60s, even on silent\n"
          + "   <code> TRACK 10  location every 10 min (12 times)\n"
          + "   <code> STOP      stop tracking\n"
          + "   <code> LOST      LOST MODE: 30 s spoken message +\n"
          + "                    flash + vibration, battery saver,\n"
          + "                    'lost - call ...' screen on every\n"
          + "                    wake, face photos by SMS + Telegram\n"
          + "   <code> FOUND     end lost mode\n"
          + "   <code> REPORT    evidence pack PDF -> Telegram\n"
          + "   <code> STATUS    short status reply\n\n"
          + "TELEGRAM COMMANDS (work with NO SIM, over Wi-Fi/data):\n"
          + "   /locate /ring /track 10 /stop /lost /found\n"
          + "   /report /status /help\n"
          + "   Only your linked chat (or family group) is obeyed.\n\n"
          + "PHOTO BY SMS: you get a notice SMS, then one long SMS\n"
          + "starting 'data:image/webp;base64,'. Copy it whole and\n"
          + "paste into Chrome's address bar to see the face.\n\n"
          + "Keep the code secret. Use letters + digits (e.g. Tiger42x):\n"
          + "Android may delay SMS that look like OTP codes.";

    private static final String TG_HELP =
            "1. In Telegram open @BotFather, send /newbot, pick any name.\n"
          + "2. Copy the token it gives you into the box below.\n"
          + "3. Open your new bot and press START (or send 'hi').\n"
          + "4. Tap 'Link Telegram'.\n"
          + "Tip: to alert family too, add the bot to a family group,\n"
          + "send a message in the group, then tap 'Link Telegram'.";

    private EditText owner, trusted, code, tgToken, lostContact, imei1, imei2;
    private TextView status, log;

    private Button updateBtn;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // First run: the step-by-step setup wizard (phones already set up before v4 skip it).
        if (!Prefs.get(this).getBoolean("setup_done", false)) {
            if (Prefs.armed(this)) {
                Prefs.get(this).edit().putBoolean("setup_done", true).apply();
            } else {
                startActivity(new Intent(this, SetupActivity.class));
                finish();
                return;
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, p, p, p);
        sv.addView(root);

        TextView title = text(root, "Pursuit Guard");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        updateBtn = new Button(this);
        updateBtn.setAllCaps(false);
        updateBtn.setVisibility(View.GONE);
        root.addView(updateBtn);
        status = text(root, "");
        status.setTypeface(Typeface.MONOSPACE);
        button(root, "সেটআপ গাইড / Setup wizard", new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, SetupActivity.class)); } });

        header(root, "Settings");
        owner = field(root, "Your name (appears in alerts)", InputType.TYPE_CLASS_TEXT);
        trusted = field(root, "Trusted numbers, comma separated", InputType.TYPE_CLASS_PHONE);
        code = field(root, "Secret code word (6+ chars, letters and digits)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        lostContact = field(root, "Number shown/spoken when lost", InputType.TYPE_CLASS_PHONE);
        imei1 = field(root, "IMEI 1 (dial *#06#) - for the evidence pack", InputType.TYPE_CLASS_NUMBER);
        imei2 = field(root, "IMEI 2", InputType.TYPE_CLASS_NUMBER);
        button(root, "Save and ARM", new View.OnClickListener() { public void onClick(View v) { arm(); } });
        button(root, "Send test alert", new View.OnClickListener() { public void onClick(View v) { test(); } });

        header(root, "Setup (once)");
        button(root, "1. Grant permissions", new View.OnClickListener() {
            public void onClick(View v) { requestPermissions(PERMS, 1); } });
        button(root, "2. Location: allow all the time", new View.OnClickListener() {
            public void onClick(View v) { requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 2); } });
        button(root, "3. Activate device admin", new View.OnClickListener() {
            public void onClick(View v) { activateAdmin(); } });
        button(root, "4. Battery: unrestricted", new View.OnClickListener() {
            public void onClick(View v) { battery(); } });
        button(root, "5. Allow full-screen alerts (for the photo)", new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.parse("package:" + getPackageName())));
            } });

        header(root, "Telegram (photos + internet alerts)");
        text(root, TG_HELP);
        tgToken = field(root, "Bot token from @BotFather",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        button(root, "Link Telegram", new View.OnClickListener() { public void onClick(View v) { linkTelegram(); } });
        button(root, "Test intruder photo (takes your selfie)", new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, CaptureActivity.class));
                toast("Photo taken - check Telegram in a few seconds");
            } });

        final Button locBtn = new Button(this);
        locBtn.setAllCaps(false);
        locBtn.setText(locLabel());
        locBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean now = !Prefs.get(MainActivity.this).getBoolean("keep_location", true);
                Prefs.get(MainActivity.this).edit().putBoolean("keep_location", now).apply();
                locBtn.setText(locLabel());
                if (now) GuardService.ensure(MainActivity.this);
                refresh();
            } });
        root.addView(locBtn);
        button(root, "Test offline tower location (no GPS, no internet)", new View.OnClickListener() {
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        android.location.Location t = CellDb.locate(MainActivity.this);
                        final String m = t == null
                                ? "Your current tower is not in the offline map (common outside cities)"
                                : String.format(java.util.Locale.US, "Found (%s) +-%dm: %.5f, %.5f",
                                        CellDb.how(t), Math.round(t.getAccuracy()), t.getLatitude(), t.getLongitude());
                        Prefs.log(MainActivity.this, "Tower test: " + m);
                        runOnUiThread(new Runnable() { public void run() { toast(m); refresh(); } });
                    }
                }).start();
            } });

        header(root, "Lost mode");
        button(root, "Prepare spoken message (Bangla)", new View.OnClickListener() {
            public void onClick(View v) { prepareVoice(); } });
        button(root, "Preview lost screen", new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, CaptureActivity.class)
                        .putExtra(CaptureActivity.EXTRA_PREVIEW, true));
            } });
        button(root, "Test lost alarm (30 s, LOUD)", new View.OnClickListener() {
            public void onClick(View v) {
                Jobs.run(MainActivity.this, Jobs.task("lost_alarm"), 0);
                toast("Alarm starting...");
            } });
        final Button sizeBtn = new Button(this);
        sizeBtn.setAllCaps(false);
        sizeBtn.setText("Photo SMS size: " + PhotoSms.LEVEL_NAMES[PhotoSms.level(this)] + "  (tap to change)");
        sizeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int next = (PhotoSms.level(MainActivity.this) + 1) % PhotoSms.BUDGETS.length;
                Prefs.get(MainActivity.this).edit().putInt("photo_sms_level", next).apply();
                sizeBtn.setText("Photo SMS size: " + PhotoSms.LEVEL_NAMES[next] + "  (tap to change)");
            } });
        root.addView(sizeBtn);
        button(root, "Test photo-by-SMS (newest photo to 1st trusted number)", new View.OnClickListener() {
            public void onClick(View v) { testPhotoSms(); } });
        button(root, "End lost mode", new View.OnClickListener() {
            public void onClick(View v) { LostMode.exit(MainActivity.this); refresh(); } });

        header(root, "Evidence pack (police GD / NEIR)");
        text(root, "A PDF with your IMEI, the timeline of every alert, locations, foreign SIMs and intruder photos. "
                + "If the phone is stolen, send '<code> REPORT' by SMS or /report in Telegram and it arrives in Telegram.");
        button(root, "Create evidence pack now", new View.OnClickListener() {
            public void onClick(View v) { evidencePack(); } });

        header(root, "How it works");
        text(root, HELP).setTypeface(Typeface.MONOSPACE);

        header(root, "Event log");
        log = text(root, "");
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextSize(11);

        button(root, "Disarm", new View.OnClickListener() { public void onClick(View v) { disarm(); } });

        header(root, "About");
        text(root, "Pursuit Guard - open source: github.com/" + UpdateCheck.REPO + "\n"
                + "Offline tower map: data (c) OpenCelliD contributors, CC BY-SA 4.0 (opencellid.org).\n"
                + "Use only on your own phone.");

        setContentView(sv);
        owner.setText(Prefs.owner(this));
        trusted.setText(Prefs.get(this).getString("trusted", ""));
        code.setText(Prefs.code(this));
        tgToken.setText(Telegram.token(this));
        lostContact.setText(LostMode.contact(this));
        imei1.setText(Prefs.get(this).getString("imei1", ""));
        imei2.setText(Prefs.get(this).getString("imei2", ""));
    }

    private void evidencePack() {
        toast("Building evidence pack...");
        new Thread(new Runnable() {
            @Override public void run() {
                java.io.File pdf = EvidencePdf.build(MainActivity.this);
                String m;
                if (pdf == null) {
                    m = "Evidence pack failed (see event log)";
                } else {
                    android.net.Uri u = EvidencePdf.saveToDownloads(MainActivity.this, pdf);
                    Telegram.queueDocument(MainActivity.this, pdf);
                    m = "Saved to Downloads: " + pdf.getName() + (Telegram.configured(MainActivity.this) ? " (also sent to Telegram)" : "");
                    if (u == null) m = "Built " + pdf.getName() + " (Downloads copy failed)";
                }
                final String msg = m;
                Prefs.log(MainActivity.this, msg);
                runOnUiThread(new Runnable() { public void run() { toast(msg); refresh(); } });
            }
        }).start();
    }

    private String locLabel() {
        boolean on = Prefs.get(this).getBoolean("keep_location", true);
        return "Keep location always on: " + (on ? "ON" : "OFF (only switched on for alerts)") + "  (tap to change)";
    }

    private void prepareVoice() {
        String n = lostContact.getText().toString().trim();
        if (n.isEmpty()) n = LostMode.contact(this);
        if (n.isEmpty()) { toast("Set the 'Number shown/spoken when lost' or a trusted number first"); return; }
        toast("Recording the spoken message...");
        Voice.prepare(this, n, new Voice.Done() {
            @Override public void done(final boolean ok, final String info) {
                Prefs.log(MainActivity.this, "Voice: " + info);
                runOnUiThread(new Runnable() { public void run() { toast(info); refresh(); } });
            }
        });
    }

    /** Takes the newest stored photo (or asks for a selfie first) and sends it as SMS to the first trusted number. */
    private void testPhotoSms() {
        final java.io.File[] photos = CaptureActivity.photoDir(this).listFiles();
        if (photos == null || photos.length == 0) {
            toast("No photo yet: tap 'Test intruder photo' first, then try again");
            return;
        }
        java.util.Arrays.sort(photos);
        final java.io.File newest = photos[photos.length - 1];
        final java.util.List<String> t = Prefs.trusted(this);
        if (t.isEmpty()) { toast("Add a trusted number first"); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    String data = PhotoSms.encode(MainActivity.this, newest);
                    Reporter.sendSms(MainActivity.this, -1, t.get(0),
                            "[PursuitGuard] TEST photo. Next SMS = the photo: copy it whole and paste into Chrome's address bar.");
                    Reporter.sendSms(MainActivity.this, -1, t.get(0), data);
                    msg = "Sent: " + data.length() + " characters (~" + PhotoSms.parts(data) + " SMS parts)";
                } catch (Exception e) {
                    msg = "Failed: " + e.getMessage();
                }
                Prefs.log(MainActivity.this, "Photo-SMS test: " + msg);
                final String m = msg;
                runOnUiThread(new Runnable() { public void run() { toast(m); refresh(); } });
            }
        }).start();
    }

    private void linkTelegram() {
        final String token = tgToken.getText().toString().trim();
        if (!token.matches("\\d+:[A-Za-z0-9_-]{20,}")) { toast("That doesn't look like a bot token"); return; }
        toast("Contacting Telegram...");
        new Thread(new Runnable() {
            @Override public void run() {
                String result;
                try {
                    String chat = Telegram.detectChat(token);
                    if (chat == null) {
                        result = "No message found. Open your bot in Telegram, press START, then try again.";
                    } else {
                        Prefs.get(MainActivity.this).edit().putString("tg_token", token).putString("tg_chat", chat).apply();
                        int code = Telegram.sendMessage(token, chat,
                                "[PursuitGuard] Linked. Theft alerts and intruder photos from "
                                + (Prefs.owner(MainActivity.this).isEmpty() ? "this" : Prefs.owner(MainActivity.this) + "'s")
                                + " phone will arrive here.");
                        result = code == 200 ? "Telegram linked - check your bot chat" : "Linked, but test message failed (HTTP " + code + ")";
                        Prefs.log(MainActivity.this, "Telegram linked (chat " + chat + ")");
                    }
                } catch (Exception e) {
                    result = "Telegram error: " + e.getMessage();
                }
                final String r = result;
                runOnUiThread(new Runnable() { public void run() { toast(r); refresh(); } });
            }
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        new Thread(new Runnable() {
            @Override public void run() {
                final UpdateCheck.Result r = UpdateCheck.check(MainActivity.this);
                if (r == null) return;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        updateBtn.setText("নতুন আপডেট / Update available: v" + r.version + "  (tap to download)");
                        updateBtn.setVisibility(View.VISIBLE);
                        updateBtn.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View v) {
                                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(r.url))); } catch (Exception ignored) {}
                            } });
                    }
                });
            }
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        refresh();
    }

    private void arm() {
        String err = Arming.arm(this, owner.getText().toString(), trusted.getText().toString(), code.getText().toString(),
                lostContact.getText().toString(), imei1.getText().toString(), imei2.getText().toString());
        toast(err != null ? err : "Armed. Your SIM(s) are remembered as yours.");
        refresh();
    }

    private void disarm() {
        Prefs.get(this).edit().putBoolean("armed", false).apply();
        Jobs.cancelPeriodic(this);
        TrackAlarmReceiver.stop(this);
        GuardService.stop(this);
        LocationWarning.update(this);
        Prefs.log(this, "Disarmed");
        refresh();
    }

    private void test() {
        if (!Prefs.armed(this)) { toast("ARM first"); return; }
        android.os.PersistableBundle b = Jobs.task("alert");
        b.putString("reason", "TEST alert - please ignore");
        Jobs.run(this, b, 0);
        toast("Sending test SMS (takes up to ~40s for a GPS fix)");
    }

    private void activateAdmin() {
        Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, new ComponentName(this, AdminReceiver.class))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Alerts your trusted contacts after 3 wrong PIN attempts, and stops a thief uninstalling Pursuit Guard.");
        startActivity(i);
    }

    private void battery() {
        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName())));
    }

    private void refresh() {
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        PowerManager pm = getSystemService(PowerManager.class);
        boolean perms = true;
        for (String s : PERMS) perms &= granted(s);
        StringBuilder sb = new StringBuilder();
        sb.append(Prefs.armed(this) ? "ARMED\n" : "NOT ARMED\n");
        sb.append(mark(perms)).append(" permissions\n");
        sb.append(mark(granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))).append(" location all the time\n");
        sb.append(mark(dpm.isAdminActive(new ComponentName(this, AdminReceiver.class)))).append(" device admin\n");
        sb.append(mark(pm.isIgnoringBatteryOptimizations(getPackageName()))).append(" battery unrestricted\n");
        sb.append(mark(getSystemService(android.app.NotificationManager.class).canUseFullScreenIntent()))
          .append(" full-screen alerts (photo)\n");
        sb.append(mark(Telegram.configured(this))).append(" Telegram linked\n");
        sb.append(mark(GuardService.running)).append(" last-message service running\n");
        if (Prefs.suspicious(this)) sb.append("ALERT MODE is on (24 h after a theft sign)\n");
        sb.append(mark(Voice.file(this).exists())).append(" spoken lost message ready\n");
        sb.append(mark(LostMode.canWriteSecure(this))).append(" extra controls (optional PC setup)\n");
        if (LostMode.isLost(this)) sb.append("*** LOST MODE IS ON ***\n");
        String[] pending = Telegram.outbox(this).list();
        String[] photos = CaptureActivity.photoDir(this).list();
        sb.append(mark(getSystemService(android.location.LocationManager.class).isLocationEnabled())).append(" location is on\n");
        sb.append("SMS waiting to send: ").append(SmsQueue.pending(this)).append('\n');
        sb.append("Photos stored: ").append(photos == null ? 0 : photos.length)
          .append(", waiting to send: ").append(pending == null ? 0 : pending.length).append('\n');
        sb.append("SIM now: ").append(SimWatcher.describe(this));
        status.setText(sb.toString());
        log.setText(Prefs.log(this));
    }

    // ---------- tiny UI helpers ----------

    private boolean granted(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private static String mark(boolean ok) { return ok ? "[OK] " : "[--] "; }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private TextView text(LinearLayout parent, String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextIsSelectable(true);
        tv.setPadding(0, dp(4), 0, dp(4));
        parent.addView(tv);
        return tv;
    }

    private void header(LinearLayout parent, String s) {
        TextView tv = text(parent, s);
        tv.setTextSize(18);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(20), 0, dp(4));
    }

    private EditText field(LinearLayout parent, String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        parent.addView(e);
        return e;
    }

    private void button(LinearLayout parent, String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        parent.addView(b);
    }
}
