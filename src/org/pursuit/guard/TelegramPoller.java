package org.pursuit.guard;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Telegram commands: /locate /ring /track 10 /stop /lost /found /report /status /help.
 * Long-polls the bot (one request per ~50 s while idle: very little data/battery) whenever the phone has internet,
 * so the phone can be controlled with NO SIM inside. Only messages from the linked chat are obeyed.
 */
final class TelegramPoller implements Runnable {

    private final Context c;
    private volatile boolean running = true;

    TelegramPoller(Context c) { this.c = c.getApplicationContext(); }

    void stop() { running = false; }

    @Override
    public void run() {
        while (running) {
            try {
                if (!Prefs.armed(c) || !Telegram.configured(c) || !online()) {
                    sleep(30_000);
                    continue;
                }
                poll();
            } catch (Exception e) {
                Prefs.log(c, "Telegram commands: " + e.getClass().getSimpleName() + " " + e.getMessage());
                sleep(20_000);
            }
        }
    }

    private boolean online() {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        Network n = cm == null ? null : cm.getActiveNetwork();
        return n != null;
    }

    private void poll() throws Exception {
        long offset = Prefs.get(c).getLong("tg_offset", 0);
        boolean first = offset == 0;
        // First run: skip old messages (e.g. the "hi" you sent while linking) instead of executing them.
        String path = "/bot" + Telegram.token(c) + "/getUpdates?timeout=" + (first ? 0 : 50)
                + (first ? "&offset=-1" : "&offset=" + offset) + "&allowed_updates=%5B%22message%22%5D";
        TgHttp.Resp r = TgHttp.get(path, 65_000);      // works even where api.telegram.org's usual address is blocked
        int code = r.code;
        if (code != 200) {
            Prefs.log(c, "Telegram commands: getUpdates HTTP " + code + (code == 409 ? " (a webhook or another app is reading this bot)" : ""));
            sleep(60_000);
            return;
        }
        String json = r.body;

        JSONArray result = new JSONObject(json).getJSONArray("result");
        long next = offset;
        for (int i = 0; i < result.length(); i++) {
            JSONObject u = result.getJSONObject(i);
            next = Math.max(next, u.getLong("update_id") + 1);
            if (first) continue;
            JSONObject msg = u.optJSONObject("message");
            if (msg == null || !msg.has("text") || !msg.has("chat")) continue;
            String chat = String.valueOf(msg.getJSONObject("chat").getLong("id"));
            String text = msg.getString("text").trim();
            if (!chat.equals(Telegram.chat(c))) {                     // obey the linked chat only
                Prefs.log(c, "Telegram: ignored '" + text + "' from chat " + chat + " (linked chat is " + Telegram.chat(c) + ")");
                continue;
            }
            Prefs.log(c, "Telegram command received: " + text);
            handle(text);
        }
        if (first && next == 0) next = 1;
        if (first) Prefs.log(c, "Telegram commands: listening (skipped " + result.length() + " old message(s))");
        Prefs.get(c).edit().putLong("tg_offset", next).apply();
    }

    private void handle(String text) {
        if (!text.startsWith("/")) return;
        String[] parts = text.substring(1).split("\\s+");
        String cmd = parts[0];
        int at = cmd.indexOf('@');                                // "/locate@MyBot" in groups
        if (at > 0) cmd = cmd.substring(0, at);
        String reply = Commands.exec(c, cmd, parts.length > 1 ? parts[1] : null, null, -1);
        if (reply != null) Telegram.sendNowOrQueue(c, "[PursuitGuard] " + reply);
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
