package org.pursuit.guard;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;

import java.io.File;

/**
 * "<code> LOST": phone knows it's lost. Battery saver on, 30 s alarm (spoken message / siren + flash + vibration),
 * a "this phone is lost, call ..." screen every time someone wakes it, and face photos by SMS + Telegram.
 * "<code> FOUND" turns it all off.
 */
final class LostMode {
    private LostMode() {}

    static boolean isLost(Context c) { return Prefs.get(c).getBoolean("lost", false); }

    /** Number shown and spoken on the lost screen: the one set in the app, else the first trusted number. */
    static String contact(Context c) {
        String s = Prefs.get(c).getString("lost_contact", "").trim();
        if (!s.isEmpty()) return s;
        java.util.List<String> t = Prefs.trusted(c);
        return t.isEmpty() ? "" : t.get(0);
    }

    static void enter(Context c, String by, int sub) { enter(c, by, sub, true); }

    /** alarm=false: silent lost mode (used automatically when a foreign SIM goes in). */
    static void enter(Context c, String by, int sub, boolean alarm) {
        Prefs.get(c).edit()
                .putBoolean("lost", true)
                .putString("lost_by", by == null ? "" : by)
                .putInt("lost_sub", sub)
                .putInt("photo_sms_sent", 0)
                .putLong("last_photo_at", 0)
                .apply();
        Prefs.markSuspicious(c);
        Prefs.log(c, "Lost mode turned on" + (by != null ? " (by " + by + ")" : " (automatic: foreign SIM)") + (alarm ? "" : ", silent"));
        Evidence.add(c, "Lost mode turned on", by != null ? "by command from " + by : "automatic: foreign SIM inserted");
        batterySaver(c, true);
        TheftProtection.turnOn(c, "lost mode");     // a thief cutting the internet now locks the screen
        TheftProtection.netTurnOn(c, "lost mode");  // ...and can't turn on airplane mode from the lock screen
        GuardService.ensure(c);
        GuardService.refreshNotification(c);
        if (alarm) Jobs.run(c, Jobs.task("lost_alarm"), 0);
        Telegram.queueText(c, "[PursuitGuard] LOST MODE TURNED ON" + (alarm ? " (alarm ringing)" : " (silent, foreign SIM)")
                + ": lost screen on every wake, face photos by SMS + Telegram.");
    }

    static void exit(Context c) {
        Prefs.get(c).edit().putBoolean("lost", false).apply();
        Prefs.clearSuspicious(c);                 // found it: alert mode ends too
        Evidence.add(c, "Lost mode turned off", "");
        if (Prefs.get(c).getBoolean("we_set_low_power", false)) batterySaver(c, false);
        TrackAlarmReceiver.stop(c);
        GuardService.refreshNotification(c);
        Prefs.log(c, "Lost mode turned off");
        Telegram.queueText(c, "[PursuitGuard] Lost mode turned off.");
    }

    /** Device admin is active and its policy includes locking the screen. */
    static boolean canLock(Context c) {
        try {
            android.app.admin.DevicePolicyManager dpm = c.getSystemService(android.app.admin.DevicePolicyManager.class);
            android.content.ComponentName admin = new android.content.ComponentName(c, AdminReceiver.class);
            return dpm.isAdminActive(admin)
                    && dpm.hasGrantedPolicy(admin, android.app.admin.DeviceAdminInfo.USES_POLICY_FORCE_LOCK);
        } catch (Exception e) {
            return false;
        }
    }

    /** Lock the screen right now (LOCK command, lost mode). A thief holding an unlocked phone is back to the PIN. */
    static boolean lockScreen(Context c, String why) {
        if (!canLock(c)) {
            Prefs.log(c, "Couldn't lock the screen (" + why + "): screen-lock permission not given");
            return false;
        }
        try {
            c.getSystemService(android.app.admin.DevicePolicyManager.class).lockNow();
            Prefs.log(c, "Screen locked (" + why + ")");
            return true;
        } catch (Exception e) {
            Prefs.log(c, "Couldn't lock the screen (" + why + "): " + e.getClass().getSimpleName());
            return false;
        }
    }

    static boolean canWriteSecure(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    /** Normal apps can't toggle battery saver; with WRITE_SECURE_SETTINGS (granted once over USB) we can. */
    static boolean batterySaver(Context c, boolean on) {
        if (!canWriteSecure(c)) {
            Prefs.log(c, "Battery saver: permission missing (needs the one-time USB grant)");
            return false;
        }
        try {
            Settings.Global.putInt(c.getContentResolver(), "low_power", on ? 1 : 0);
            Prefs.get(c).edit().putBoolean("we_set_low_power", on).apply();
            Prefs.log(c, "Battery saver " + (on ? "turned on" : "turned off"));
            return true;
        } catch (Exception e) {
            Prefs.log(c, "Battery saver failed: " + e.getMessage());
            return false;
        }
    }

    /** Spoken message (or siren) at max volume + flash blinking + vibration. Blocks the calling job thread. */
    static void alarm(final Context c, int seconds) {
        final long end = System.currentTimeMillis() + seconds * 1000L;
        AudioManager am = c.getSystemService(AudioManager.class);
        int oldVol = am.getStreamVolume(AudioManager.STREAM_ALARM);
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
        } catch (Exception ignored) {}

        Vibrator vib = null;
        try {
            vib = c.getSystemService(VibratorManager.class).getDefaultVibrator();
            VibrationEffect pattern = VibrationEffect.createWaveform(new long[]{0, 700, 300}, 0);
            if (Build.VERSION.SDK_INT >= 33) {
                vib.vibrate(pattern, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
            } else {
                vib.vibrate(pattern);
            }
        } catch (Exception ignored) {}

        Thread flash = new Thread(new Runnable() {
            @Override public void run() { blink(c, end); }
        }, "flash");
        flash.start();

        MediaPlayer mp = null;
        try {
            File voice = Voice.file(c);
            if (voice.exists() && voice.length() > 2000) {
                mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                mp.setDataSource(voice.getPath());
                mp.setLooping(true);
                mp.prepare();
                mp.start();
                sleepUntil(end);
            } else {
                Ringer.beep(seconds);
            }
        } catch (Exception e) {
            Ringer.beep((int) Math.max(1, (end - System.currentTimeMillis()) / 1000));
        } finally {
            if (mp != null) {
                try { mp.stop(); } catch (Exception ignored) {}
                mp.release();
            }
            if (vib != null) vib.cancel();
            try { flash.join(2000); } catch (InterruptedException ignored) {}
            try { am.setStreamVolume(AudioManager.STREAM_ALARM, oldVol, 0); } catch (Exception ignored) {}
        }
    }

    private static void blink(Context c, long end) {
        CameraManager cm = c.getSystemService(CameraManager.class);
        String id = null;
        try {
            for (String cid : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(cid);
                Boolean hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (hasFlash != null && hasFlash && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    id = cid;
                    break;
                }
            }
        } catch (Exception e) {
            return;
        }
        if (id == null) return;
        boolean on = false;
        try {
            while (System.currentTimeMillis() < end) {
                on = !on;
                cm.setTorchMode(id, on);
                Thread.sleep(350);
            }
        } catch (Exception ignored) {
        } finally {
            try { cm.setTorchMode(id, false); } catch (Exception ignored) {}
        }
    }

    private static void sleepUntil(long end) {
        long ms = end - System.currentTimeMillis();
        if (ms > 0) {
            try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
        }
    }
}
