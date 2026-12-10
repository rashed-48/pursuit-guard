package org.pursuit.guard;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Home: one glance answers "is my phone protected?". A frosted-glass status card (green / amber / red), a short
 * list of things to fix with one button each, and four big tiles. Everything technical lives behind "More".
 */
public class MainActivity extends Activity {

    private UpdateCheck.Result update;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Prefs.get(this).getBoolean("setup_done", false)) {
            if (Prefs.armed(this)) {
                Prefs.get(this).edit().putBoolean("setup_done", true).apply();
            } else {
                startActivity(new Intent(this, SetupActivity.class));
                finish();
                return;
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
        if (Prefs.armed(this) && !GuardService.running) {
            // Just updated or force-stopped: start the service now (allowed while the app is open) and re-check,
            // instead of showing "the protection service isn't running" for a few seconds.
            GuardService.ensure(this);
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() { if (!isFinishing() && !isDestroyed()) build(); }
            }, 1500);
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final UpdateCheck.Result r = UpdateCheck.check(MainActivity.this);
                if (r == null) return;
                runOnUiThread(new Runnable() {
                    @Override public void run() { update = r; build(); }
                });
            }
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        // After "Don't allow" twice Android stops asking and the Fix button would seem dead: open the app's page instead.
        for (int i = 0; i < permissions.length && i < results.length; i++) {
            if (results[i] != android.content.pm.PackageManager.PERMISSION_GRANTED
                    && !shouldShowRequestPermissionRationale(permissions[i])) {
                Ui.toast(this, L.t(this, "Permissions → Location → \"Allow all the time\" বেছে নিন",
                        "Tap Permissions → Location → \"Allow all the time\""));
                try { startActivity(Arming.appInfoIntent(this)); } catch (Exception ignored) {}
                break;
            }
        }
        build();
    }

    // ---------- what needs fixing ----------

    private static final class Issue {
        final String text, fix;
        final Runnable action;
        Issue(String text, String fix, Runnable action) { this.text = text; this.fix = fix; this.action = action; }
    }

    private List<Issue> issues() {
        final Context c = this;
        List<Issue> list = new ArrayList<>();
        String fix = L.t(c, "ঠিক করুন", "Fix");
        if (!Arming.permissions(c)) {
            list.add(new Issue(L.t(c, "কিছু Permission বাকি আছে", "Some permissions are missing"), fix, open(new Intent(c, SetupActivity.class))));
        }
        if (Arming.granted(c, Manifest.permission.ACCESS_FINE_LOCATION) && !Arming.backgroundLocation(c)) {
            list.add(new Issue(L.t(c, "Location-এর Permission \"সবসময়\" দিতে হবে", "Location must be allowed \"all the time\""), fix,
                    new Runnable() { public void run() { requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 2); } }));
        }
        LocationManager lm = getSystemService(LocationManager.class);
        if (lm != null && !lm.isLocationEnabled()) {
            list.add(new Issue(L.t(c, "Location বন্ধ: চুরি হলে ফোন খোঁজা যাবে না", "Location is turned off: a stolen phone can't be found"),
                    L.t(c, "চালু করুন", "Turn on"), open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))));
        }
        if (!Arming.admin(c)) {
            // Active from an older version: only the new screen-lock permission is missing.
            list.add(new Issue(Arming.adminActive(c)
                    ? L.t(c, "SMS দিয়ে Screen Lock করার Permission দিন", "Allow locking the screen by SMS (LOCK)")
                    : L.t(c, "ভুল PIN দিলে ছবি তোলা বন্ধ আছে", "Wrong-PIN photos are turned off"), fix, open(Arming.adminIntent(c))));
        }
        if (!Arming.battery(c)) {
            list.add(new Issue(L.t(c, "ফোন App-টিকে ঘুম পাড়িয়ে দিতে পারে", "The phone may put the app to sleep"), fix, open(Arming.batteryIntent(c))));
        }
        if (!Arming.fullScreen(c)) {
            list.add(new Issue(L.t(c, "Lock screen-এ চোরের ছবি তোলা বন্ধ", "Thief photos on the lock screen are turned off"), fix, open(Arming.fullScreenIntent(c))));
        }
        if (Prefs.armed(c) && !GuardService.running) {
            list.add(new Issue(L.t(c, "সুরক্ষা Service চলছে না", "The protection service isn't running"), L.t(c, "চালু করুন", "Start"),
                    new Runnable() { public void run() {
                        GuardService.ensure(MainActivity.this);
                        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() { public void run() { build(); } }, 1200);
                    } }));
        }
        return list;
    }

    private Runnable open(final Intent i) {
        return new Runnable() {
            public void run() {
                try { startActivity(i); } catch (Exception e) { Ui.toast(MainActivity.this, L.t(MainActivity.this, "খোলা গেল না", "Couldn't open it")); }
            }
        };
    }

    // ---------- screen ----------

    private void build() {
        LinearLayout col = Ui.screen(this, "Pursuit Guard", false);

        if (update != null) {
            Ui.button(col, L.t(this, "⬇ নতুন Update আছে (v" + update.version + ")", "⬇ Update available (v" + update.version + ")"), true,
                    new View.OnClickListener() { public void onClick(View v) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(update.url))); } catch (Exception ignored) {}
                    } });
        }

        final List<Issue> issues = issues();
        if (LostMode.isLost(this)) {
            Ui.Glass g = Ui.glass(col, Ui.BAD, "🚨", L.t(this, "Lost mode চালু করা আছে", "Lost mode is turned on"),
                    L.t(this, "ফোনটি হারানো হিসেবে চিহ্নিত। কেউ ফোন হাতে নিলে ছবি তোলা হচ্ছে।",
                            "This phone is marked as lost. Anyone who picks it up is being photographed."));
            Ui.onColorButton(g.panel, L.t(this, "ফোন পাওয়া গেছে", "I found my phone"), Ui.BAD, new View.OnClickListener() {
                public void onClick(View v) { LostMode.exit(MainActivity.this); build(); } });
        } else if (!Prefs.armed(this)) {
            Ui.Glass g = Ui.glass(col, Ui.WARN, "⚠️", L.t(this, "সুরক্ষা বন্ধ করা আছে", "Protection is turned off"),
                    L.t(this, "Setup শেষ করুন, মাত্র ৩ মিনিট লাগবে।", "Finish the setup; it takes about 3 minutes."));
            Ui.onColorButton(g.panel, L.t(this, "Setup শুরু করুন", "Start setup"), Ui.WARN, new View.OnClickListener() {
                public void onClick(View v) { startActivity(new Intent(MainActivity.this, SetupActivity.class)); } });
        } else if (!issues.isEmpty()) {
            Ui.glass(col, Ui.WARN, "⚠️",
                    L.t(this, issues.size() + "টি জিনিস ঠিক করা দরকার", issues.size() == 1 ? "1 thing needs fixing" : issues.size() + " things need fixing"),
                    L.t(this, "নিচের Button চাপলেই ঠিক হয়ে যাবে।", "Tap the buttons below to fix it."));
        } else {
            Ui.glass(col, Ui.GOOD, "🛡️", L.t(this, "আপনার ফোন সুরক্ষিত", "Your phone is protected"),
                    L.t(this, "সব ঠিক আছে। ফোন চুরি হলে App প্রস্তুত।", "Everything is working. If the phone is stolen, the app is ready."));
        }

        if (Prefs.armed(this) && !issues.isEmpty()) {
            LinearLayout card = Ui.card(col);
            Ui.h2(card, L.t(this, "যা ঠিক করতে হবে", "To fix"));
            for (final Issue i : issues) {
                Ui.body(card, "• " + i.text).setPadding(0, Ui.dp(this, 12), 0, 0);
                Ui.button(card, i.fix, true, new View.OnClickListener() { public void onClick(View v) { i.action.run(); } });
            }
        }

        LinearLayout r1 = Ui.row(col);
        Ui.tile(r1, "🆘", L.t(this, "ফোন হারালে কী করবেন", "If your phone is lost"), go(LostHelpActivity.class));
        Ui.tile(r1, "🧪", L.t(this, "Test করুন", "Test it"), go(TestActivity.class));
        LinearLayout r2 = Ui.row(col);
        Ui.tile(r2, "👨‍👩‍👧", L.t(this, "পরিবার ও Secret code", "Family & secret code"), go(FamilyActivity.class));
        Ui.tile(r2, "⚙️", L.t(this, "আরও Settings", "More settings"), go(MoreActivity.class));

        if (Prefs.armed(this) && !LostMode.canWriteSecure(this)) {
            Ui.note(col, L.t(this, "💪 আরও শক্তিশালী সুরক্ষা চান? \"আরও Settings\" → \"অতিরিক্ত সুরক্ষা\"",
                    "💪 Want stronger protection? \"More settings\" → \"Extra protection\"")).setPadding(0, Ui.dp(this, 18), 0, 0);
        }
    }

    private View.OnClickListener go(final Class<?> screen) {
        return new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, screen)); }
        };
    }
}
