package org.pursuit.guard;

import android.app.Application;
import android.os.Looper;

/**
 * Safety net: an unexpected error in a BACKGROUND thread (network glitch, odd server reply) is logged and that thread
 * ends, instead of Android killing the whole app - which would also stop the always-on protection.
 * Errors on the main thread still go to Android's handler (the app restarts cleanly through START_STICKY / boot).
 */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                if (t == Looper.getMainLooper().getThread() && system != null) {
                    system.uncaughtException(t, e);
                    return;
                }
                try {
                    Prefs.log(App.this, "Background error caught (" + t.getName() + "): " + e);
                } catch (Throwable ignored) {}
            }
        });
    }
}
