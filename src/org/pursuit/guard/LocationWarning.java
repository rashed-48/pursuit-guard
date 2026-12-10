package org.pursuit.guard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.location.LocationManager;
import android.provider.Settings;

/**
 * Without the optional extra protection the app can't switch location back on by itself, and with location off
 * Android hides GPS, Wi-Fi and tower data. So while protection is on and location is off, keep a warning in the
 * notification shade with a one-tap way to fix it.
 */
final class LocationWarning {
    private LocationWarning() {}

    private static final String CHANNEL = "location_warning";
    private static final int ID = 88;

    static void update(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        boolean off = lm != null && !lm.isLocationEnabled();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!off || !Prefs.armed(c)) {
            nm.cancel(ID);
            return;
        }
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Location is off", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        PendingIntent fix = PendingIntent.getActivity(c, 89,
                new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), PendingIntent.FLAG_IMMUTABLE);
        String text = L.t(c, "চুরি হলে ফোনের Location পাওয়া যাবে না। চালু করতে এখানে চাপুন।",
                "If the phone is stolen it can't be located. Tap to turn location on.");
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(L.t(c, "Location বন্ধ করা আছে", "Location is turned off"))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(fix)
                // Stuck in the shade only while the owner asked for location to be kept on; otherwise dismissible.
                .setOngoing(Prefs.get(c).getBoolean("keep_location", true))
                .build();
        nm.notify(ID, n);
    }
}
