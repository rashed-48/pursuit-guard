package org.pursuit.guard;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.Looper;

/**
 * Always-on (foreground) service. Android only delivers the SHUTDOWN broadcast to receivers registered by a running
 * app, so something has to be running to get the "last message" out. Also keeps a recent location cached.
 */
public class GuardService extends Service {

    static final int NOTIF_ID = 7;
    static final String CHANNEL = "status2";
    static volatile boolean running;

    private boolean registered;
    private LocationListener locListener;
    private TelegramPoller poller;

    static void ensure(Context c) {
        if (!Prefs.armed(c)) return;
        try {
            c.startForegroundService(new Intent(c, GuardService.class));
        } catch (Exception e) {
            Prefs.log(c, "Guard service start blocked: " + e.getClass().getSimpleName());
        }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, GuardService.class));
    }

    static boolean locked(Context c) {
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        return km == null || km.isDeviceLocked();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.armed(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIF_ID, buildNotification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        running = true;
        oneTimeCleanup();
        if (!registered) {
            register();
            registered = true;
        }
        return START_STICKY;
    }

    /**
     * v3.4: drop the one-off jobs older versions piled up (they hit Android's 150-job limit and crashed the app), and
     * the SMS queue built up by the retry storm during testing, so nobody gets a burst of stale test messages.
     */
    private void oneTimeCleanup() {
        int stale = Jobs.cancelStale(this);
        if (Telegram.configured(this)) Telegram.scheduleFlush(this);   // deliver anything left in the Telegram queue
        if (!Prefs.get(this).getBoolean("cleanup_v34", false)) {
            int sms = SmsQueue.clear(this);
            Prefs.get(this).edit().putBoolean("cleanup_v34", true).apply();
            Prefs.log(this, "Update cleanup: " + stale + " stuck background jobs cancelled, " + sms + " stale test SMS cleared");
        }
    }

    /** Airplane mode switched off: send anything that was waiting for signal. */
    private final BroadcastReceiver airplaneReceiver = new BroadcastReceiver() {
        @Override public void onReceive(final Context c, Intent i) {
            if (i.getBooleanExtra("state", false)) return;
            Work.later(new Runnable() {
                @Override public void run() { SmsQueue.flush(c, true); }
            }, 30_000);   // give the radio time to register
        }
    };

    static final String LOST_CHANNEL = "lost";

    /** Normal: hidden "Protection active". Lost mode: public "This phone is lost - call ..." on the lock screen. */
    static Notification buildNotification(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        // v4: the "protected" notification is visible (low priority, no sound), so the app can never run unnoticed on
        // someone else's phone. Channel importance can't be raised later, hence a new channel id.
        if (nm.getNotificationChannel("status") != null) nm.deleteNotificationChannel("status");
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Protection status", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(LOST_CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(LOST_CHANNEL, "Lost phone message", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setSound(null, null);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (LostMode.isLost(c)) {
            String n = LostMode.contact(c);
            return new Notification.Builder(c, LOST_CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("মোবাইলটি হারিয়ে গেছে - This phone is lost")
                    .setContentText("এই নম্বরে ফোন করুন / Please call " + n)
                    .setStyle(new Notification.BigTextStyle().bigText("এই নম্বরে ফোন করুন / Please call " + n))
                    .setOngoing(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .build();
        }
        android.app.PendingIntent open = android.app.PendingIntent.getActivity(c, 3,
                new Intent(c, MainActivity.class), android.app.PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(L.t(c, "ফোন সুরক্ষিত", "Phone protected"))
                .setContentText(L.t(c, "Pursuit Guard এই ফোনটি পাহারা দিচ্ছে", "Pursuit Guard is protecting this phone"))
                .setContentIntent(open)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .build();
    }

    static void refreshNotification(Context c) {
        if (running) c.getSystemService(NotificationManager.class).notify(NOTIF_ID, buildNotification(c));
    }

    private void register() {
        registerReceiver(shutdownReceiver, new IntentFilter(Intent.ACTION_SHUTDOWN), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(screenReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(locationModeReceiver, new IntentFilter(LocationManager.MODE_CHANGED_ACTION), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(airplaneReceiver, new IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        poller = new TelegramPoller(this);
        new Thread(poller, "telegram-commands").start();
        new Thread(new Runnable() {
            @Override public void run() {
                enforceLocation(GuardService.this);
                LocationWarning.update(GuardService.this);
                TheftProtection.autoOnce(GuardService.this);
            }
        }, "location-on").start();

        // Keep a "last known location" fresh (every ~5 min, low power) in storage that survives a forced restart.
        // The passive listener also captures, for free, any fix another app (Maps, etc.) gets.
        try {
            LocationManager lm = getSystemService(LocationManager.class);
            locListener = new LocationListener() {
                @Override public void onLocationChanged(Location l) { Reporter.saveLocation(GuardService.this, l); }
            };
            Reporter.saveLocation(this, Reporter.lastKnown(this));
            String p = lm.hasProvider(LocationManager.FUSED_PROVIDER) ? LocationManager.FUSED_PROVIDER : LocationManager.NETWORK_PROVIDER;
            // Registered even if location is off right now: updates resume as soon as it's switched back on.
            lm.requestLocationUpdates(p, 5 * 60_000L, 0f, locListener, Looper.getMainLooper());
            lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 60_000L, 0f, locListener, Looper.getMainLooper());
        } catch (Exception e) {
            Prefs.log(this, "Location refresh unavailable: " + e.getClass().getSimpleName());
        }
    }

    private final BroadcastReceiver shutdownReceiver = new BroadcastReceiver() {
        @Override public void onReceive(final Context c, Intent i) {
            // Remember that this was an orderly shutdown. A boot WITHOUT this flag = forced restart (see EventReceiver).
            Prefs.get(c).edit().putBoolean("shutdown_seen", true).commit();
            if (!Prefs.armed(c)) return;
            if (!locked(c) && !Prefs.suspicious(c)) {
                Prefs.log(c, "Shutdown while unlocked - no alert");
                return;
            }
            // goAsync keeps the shutdown waiting for us (Android allows up to ~10 s), so the SMS leaves before the radio dies.
            final PendingResult pr = goAsync();
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        Prefs.markSuspicious(c);
                        LastGasp.run(c, "PHONE IS SHUTTING DOWN / RESTARTING while locked (last location below)", true, false);
                    } finally {
                        pr.finish();
                    }
                }
            }, "last-gasp").start();
        }
    };

    /**
     * Why location must be switched back on right now, or null if the owner's choice stands:
     * the "Keep location always on" setting is ON, or lost mode is on, or a theft sign (alert mode) came AFTER the
     * owner last switched location off on the unlocked phone, and the phone is locked. Alert mode alone must not
     * override the owner: it also starts after the owner's own tests and commands.
     */
    static String forceLocationReason(Context c) {
        if (!Prefs.armed(c)) return null;
        if (Prefs.get(c).getBoolean("keep_location", true)) return "keep-location setting is on";
        if (LostMode.isLost(c)) return "lost mode";
        if (Prefs.suspicious(c) && locked(c)
                && Prefs.suspiciousSince(c) > Prefs.get(c).getLong("owner_loc_off_at", 0)) return "theft alert, phone locked";
        return null;
    }

    static boolean shouldForceLocation(Context c) { return forceLocationReason(c) != null; }

    /** Switched off on the unlocked phone = the owner's own choice; remembered so alert mode doesn't undo it. */
    static void noteOwnerLocationChoice(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        if (lm != null && !lm.isLocationEnabled() && !locked(c)) {
            Prefs.get(c).edit().putLong("owner_loc_off_at", System.currentTimeMillis()).apply();
        }
    }

    static void enforceLocation(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        if (lm == null || lm.isLocationEnabled()) return;
        String why = forceLocationReason(c);
        if (why == null) return;
        Prefs.log(c, "Location was turned off - turning it back on (" + why + ")");
        Reporter.ensureLocationOn(c);
    }

    /** Location switched off (by anyone): switch it straight back on if it must stay on. */
    private final BroadcastReceiver locationModeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(final Context c, Intent i) {
            new Thread(new Runnable() {
                @Override public void run() {
                    noteOwnerLocationChoice(c);
                    enforceLocation(c);
                    LocationWarning.update(c);   // still off (no extra protection): warn the owner with a one-tap fix
                }
            }, "location-on").start();
        }
    };

    /** Lost mode: every time someone wakes the phone, show the lost screen; take a face photo at most every 2 min. */
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!LostMode.isLost(c) || !locked(c)) return;
            long now = System.currentTimeMillis();
            android.content.SharedPreferences p = Prefs.get(c);
            if (now - p.getLong("lost_screen_at", 0) < 15_000) return;
            p.edit().putLong("lost_screen_at", now).apply();
            boolean photo = now - p.getLong("last_photo_at", 0) >= 120_000;
            Intruder.trigger(c, photo);
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(final Context c, Intent i) {
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level < 0 || scale <= 0) return;
            final int pct = level * 100 / scale;
            boolean charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            if (charging || pct > 10) {
                if (Prefs.get(c).getBoolean("low_sent", false)) Prefs.get(c).edit().putBoolean("low_sent", false).apply();
                return;
            }
            if (pct <= 5 && Prefs.armed(c) && locked(c) && !Prefs.get(c).getBoolean("low_sent", false)) {
                Prefs.get(c).edit().putBoolean("low_sent", true).apply();
                final boolean sms = Prefs.suspicious(c);
                new Thread(new Runnable() {
                    @Override public void run() {
                        LastGasp.run(c, "Battery " + pct + "% - phone will die soon (last location below)", sms, true);
                    }
                }, "low-battery").start();
            }
        }
    };

    @Override
    public void onDestroy() {
        running = false;
        if (poller != null) poller.stop();
        if (registered) {
            try { unregisterReceiver(shutdownReceiver); } catch (Exception ignored) {}
            try { unregisterReceiver(batteryReceiver); } catch (Exception ignored) {}
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
            try { unregisterReceiver(locationModeReceiver); } catch (Exception ignored) {}
            try { unregisterReceiver(airplaneReceiver); } catch (Exception ignored) {}
            try {
                if (locListener != null) getSystemService(LocationManager.class).removeUpdates(locListener);
            } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
