package org.pursuit.guard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/**
 * Apps can't use the camera from the background, so we post a full-screen-intent notification: on a locked phone the
 * system immediately shows CaptureActivity over the lock screen (like an alarm clock), which is then allowed to
 * use the front camera for ~1.5 s and closes itself.
 */
final class Intruder {
    private Intruder() {}

    static final String CHANNEL = "capture";
    static final int NOTIF_ID = 42;

    static void trigger(Context c) { trigger(c, true); }

    /** photo=false: only show the lost screen (photos are rate-limited to one per 2 minutes). */
    static void trigger(Context c, boolean photo) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Security check", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            nm.createNotificationChannel(ch);
        }
        Intent i = new Intent(c, CaptureActivity.class)
                .putExtra(CaptureActivity.EXTRA_PHOTO, photo)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        PendingIntent pi = PendingIntent.getActivity(c, 11, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("Security check")
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .setTimeoutAfter(15_000)
                .build();
        nm.notify(NOTIF_ID, n);
    }
}
