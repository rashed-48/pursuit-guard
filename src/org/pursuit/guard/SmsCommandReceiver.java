package org.pursuit.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PersistableBundle;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionManager;

/**
 * "<code> LOCATE|LOCK|RING|TRACK [min]|STOP|LOST|FOUND|REPORT|STATUS"
 * Accepted from ANY number (so you can use a borrowed phone after a theft); the secret code is the key.
 */
public class SmsCommandReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent intent) {
        try {
            handle(c, intent);
        } catch (Throwable t) {
            Prefs.log(c, "SMS command handling failed: " + t);
        }
    }

    private void handle(Context c, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        if (!Prefs.armed(c)) return;
        String code = Prefs.code(c);
        if (code.length() < 6) return;

        SmsMessage[] msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (msgs == null || msgs.length == 0) return;
        String from = msgs[0].getOriginatingAddress();
        StringBuilder body = new StringBuilder();
        for (SmsMessage m : msgs) body.append(m.getMessageBody());

        String[] parts = body.toString().trim().split("\\s+");
        if (parts.length < 2 || !parts[0].equals(code)) return;   // code is case-sensitive

        int sub = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1);
        String reply = Commands.exec(c, parts[1], parts.length > 2 ? parts[2] : null, from, sub);
        if (reply != null) {
            PersistableBundle b = Jobs.task("reply");
            b.putString("to", from);
            b.putInt("sub", sub);
            b.putString("text", "[PursuitGuard] " + reply);
            Jobs.run(c, b, 0);
        }
    }
}
