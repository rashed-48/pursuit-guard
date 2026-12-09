package org.pursuit.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Android tells us here whether a queued SMS really left the phone. */
public class SmsSentReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try {
            String file = i.getStringExtra("file");
            if (file != null) SmsQueue.onResult(c, file, getResultCode());
        } catch (Throwable t) {
            Prefs.log(c, "SMS result handling failed: " + t);
        }
    }
}
