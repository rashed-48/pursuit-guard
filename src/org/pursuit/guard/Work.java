package org.pursuit.guard;

import android.content.Context;
import android.os.PersistableBundle;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Background work inside the app's own process. The always-on foreground service keeps the process alive, so this
 * has none of JobScheduler's limits (max 150 jobs per app, run quotas that delayed or blocked urgent tasks).
 * JobScheduler is kept only for the 15-minute watchdog and the network-waiting Telegram outbox.
 */
final class Work {
    private Work() {}

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor();
    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    static void task(Context c, PersistableBundle b, long delayMs) {
        final Context app = c.getApplicationContext();
        final PersistableBundle copy = new PersistableBundle(b);
        later(new Runnable() {
            @Override public void run() {
                try {
                    GuardJobService.handle(app, copy);
                } catch (Throwable t) {
                    Prefs.log(app, "Task " + copy.getString("task", "?") + " failed: " + t);
                }
            }
        }, delayMs);
    }

    static void later(final Runnable r, long delayMs) {
        final Runnable safe = new Runnable() {
            @Override public void run() {
                try {
                    r.run();
                } catch (Throwable t) {
                    android.util.Log.w("PursuitGuard", "Background task failed: " + t);
                }
            }
        };
        TIMER.schedule(new Runnable() {
            @Override public void run() { POOL.execute(safe); }
        }, Math.max(0, delayMs), TimeUnit.MILLISECONDS);
    }
}
