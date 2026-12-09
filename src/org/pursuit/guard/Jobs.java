package org.pursuit.guard;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.PersistableBundle;

/**
 * JobScheduler is used for exactly two fixed-id jobs: the 15-minute watchdog (id 1) and the Telegram outbox (id 2,
 * see Telegram.scheduleFlush). Everything else runs in-process through Work - never a new job id per task, which
 * once hit Android's 150-jobs-per-app limit and crashed the app.
 */
final class Jobs {
    private Jobs() {}

    static final int PERIODIC_ID = 1;

    static PersistableBundle task(String name) {
        PersistableBundle b = new PersistableBundle();
        b.putString("task", name);
        return b;
    }

    /** Fallback SIM check / service restart every 15 minutes, survives reboots. */
    static void schedulePeriodic(Context c) {
        JobInfo ji = new JobInfo.Builder(PERIODIC_ID, new ComponentName(c, GuardJobService.class))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .setExtras(task("check_sim"))
                .build();
        c.getSystemService(JobScheduler.class).schedule(ji);
    }

    static void cancelPeriodic(Context c) {
        c.getSystemService(JobScheduler.class).cancel(PERIODIC_ID);
    }

    /** Run a task now or after a delay, in-process. */
    static void run(Context c, PersistableBundle b, long delayMs) {
        Work.task(c, b, delayMs);
    }

    /** Remove the one-off jobs older versions created (they piled up to Android's 150-job limit). */
    static int cancelStale(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        int n = 0;
        for (JobInfo j : js.getAllPendingJobs()) {
            if (j.getId() != PERIODIC_ID && j.getId() != Telegram.FLUSH_JOB_ID) {
                js.cancel(j.getId());
                n++;
            }
        }
        return n;
    }
}
