package org.pursuit.guard;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** Receives the pairing code typed into the "Extra protection" notification. */
public class SelfGrantReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try {
            Bundle r = RemoteInput.getResultsFromIntent(i);
            CharSequence code = r == null ? null : r.getCharSequence(SelfGrant.KEY_CODE);
            SelfGrant.onCode(c.getApplicationContext(), code == null ? "" : code.toString());
        } catch (Throwable t) {
            Prefs.log(c, "Pairing code handling failed: " + t);
        }
    }
}
