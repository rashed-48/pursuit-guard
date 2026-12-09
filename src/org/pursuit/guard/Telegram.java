package org.pursuit.guard;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * Second alert channel over the internet (Wi-Fi or mobile data): Telegram bot.
 * Everything goes into an on-device outbox first; a network-constrained job delivers it whenever a connection appears.
 */
final class Telegram {
    private Telegram() {}

    static final int FLUSH_JOB_ID = 2;
    private static final Random RND = new Random();

    static String token(Context c) { return Prefs.get(c).getString("tg_token", "").trim(); }

    static String chat(Context c) { return Prefs.get(c).getString("tg_chat", "").trim(); }

    static boolean configured(Context c) { return !token(c).isEmpty() && !chat(c).isEmpty(); }

    // ---------- outbox ----------

    static int pending(Context c) {
        String[] n = outbox(c).list();
        return n == null ? 0 : n.length;
    }

    static File outbox(Context c) {
        File d = new File(c.createDeviceProtectedStorageContext().getFilesDir(), "outbox");
        d.mkdirs();
        return d;
    }

    private static String stamp() {
        return String.format(Locale.US, "%013d_%04d", System.currentTimeMillis(), RND.nextInt(10000));
    }

    static void queueText(Context c, String text) {
        if (!configured(c)) return;
        try (OutputStream os = new FileOutputStream(new File(outbox(c), stamp() + ".txt"))) {
            os.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Prefs.log(c, "Outbox write failed: " + e.getMessage());
        }
        scheduleFlush(c);
    }

    static void queuePhoto(Context c, File jpg) {
        if (!configured(c)) return;
        try (InputStream in = new FileInputStream(jpg);
             OutputStream os = new FileOutputStream(new File(outbox(c), stamp() + ".jpg"))) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } catch (IOException e) {
            Prefs.log(c, "Outbox photo failed: " + e.getMessage());
        }
        scheduleFlush(c);
    }

    /** Any file (the evidence PDF) - sent as a Telegram document. */
    static void queueDocument(Context c, File f) {
        if (!configured(c)) return;
        try (InputStream in = new FileInputStream(f);
             OutputStream os = new FileOutputStream(new File(outbox(c), stamp() + ".pdf"))) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } catch (IOException e) {
            Prefs.log(c, "Outbox document failed: " + e.getMessage());
        }
        scheduleFlush(c);
    }

    static void scheduleFlush(Context c) {
        JobInfo ji = new JobInfo.Builder(FLUSH_JOB_ID, new ComponentName(c, GuardJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setExtras(Jobs.task("flush"))
                .build();
        c.getSystemService(JobScheduler.class).schedule(ji);   // fixed id: replaces, never piles up
        // Try right away in-process too; the job above is the fallback that waits for a network.
        final Context app = c.getApplicationContext();
        Work.later(new Runnable() {
            @Override public void run() { flush(app); }
        }, 0);
    }

    /** @return true when the outbox is empty (or only had undeliverable items), false = retry later. */
    static synchronized boolean flush(Context c) {
        if (!configured(c)) return true;
        File[] files = outbox(c).listFiles();
        if (files == null || files.length == 0) return true;
        Arrays.sort(files);
        boolean retry = false;
        int failsInRow = 0;
        long now = System.currentTimeMillis();
        for (File f : files) {
            long born;
            try { born = Long.parseLong(f.getName().substring(0, 13)); } catch (Exception e) { born = now; }
            if (now - born > 3 * 24 * 3600_000L) {          // undeliverable for 3 days: give up on it
                f.delete();
                Prefs.log(c, "Telegram: dropped an item older than 3 days");
                continue;
            }
            int code;
            try {
                if (f.getName().endsWith(".pdf")) {
                    code = sendFile(token(c), chat(c), f, "sendDocument", "document", "application/pdf",
                            "PursuitGuard_evidence.pdf", "[PursuitGuard] Evidence pack for police GD / NEIR");
                } else if (f.getName().endsWith(".jpg")) {
                    long ts = Long.parseLong(f.getName().substring(0, 13));
                    String when = new SimpleDateFormat("HH:mm:ss dd/MM/yyyy", Locale.US).format(new Date(ts));
                    code = sendPhoto(token(c), chat(c), f, "[PursuitGuard] Wrong-PIN photo taken " + when);
                } else {
                    code = sendMessage(token(c), chat(c), readText(f));
                }
            } catch (Exception e) {
                // Keep this item for later but carry on with the others: one stuck upload must not block replies.
                Prefs.log(c, "Telegram send failed for " + f.getName() + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
                retry = true;
                // Offline, or Telegram unreachable on every address: stop this round instead of trying each item.
                if (!GeoLookup.online(c) || ++failsInRow >= 2) return false;
                continue;
            }
            failsInRow = 0;
            if (code == 200 || (code >= 400 && code < 500 && code != 429)) {
                if (code != 200) Prefs.log(c, "Telegram rejected " + f.getName() + " (HTTP " + code + "), dropped");
                f.delete();
            } else {
                Prefs.log(c, "Telegram busy (HTTP " + code + "), will retry");
                return false;          // 429 / 5xx: retry later
            }
        }
        return !retry;
    }

    /** Command replies: send immediately (they must not wait behind photos in the queue); queue only on failure. */
    static void sendNowOrQueue(Context c, String text) {
        if (!configured(c)) return;
        try {
            int code = sendMessage(token(c), chat(c), text, 10000);
            if (code == 200) return;
            Prefs.log(c, "Telegram reply HTTP " + code + ", queued");
        } catch (Exception e) {
            Prefs.log(c, "Telegram reply failed (" + e.getClass().getSimpleName() + "), queued");
        }
        queueText(c, text);
    }

    // ---------- Bot API ----------

    private static String api(String token, String method) {
        return "https://api.telegram.org/bot" + token + "/" + method;
    }

    static int sendMessage(String token, String chat, String text) throws IOException {
        return sendMessage(token, chat, text, 15000);
    }

    static int sendMessage(String token, String chat, String text, int timeoutMs) throws IOException {
        String body = "chat_id=" + URLEncoder.encode(chat, "UTF-8")
                + "&disable_web_page_preview=true&text=" + URLEncoder.encode(text, "UTF-8");
        return TgHttp.post("/bot" + token + "/sendMessage", "application/x-www-form-urlencoded",
                body.getBytes(StandardCharsets.UTF_8), timeoutMs).code;
    }

    static int sendPhoto(String token, String chat, File f, String caption) throws IOException {
        return sendFile(token, chat, f, "sendPhoto", "photo", "image/jpeg", f.getName(), caption);
    }

    static int sendFile(String token, String chat, File f, String method, String field, String mime,
                        String filename, String caption) throws IOException {
        String b = "----pursuit" + System.currentTimeMillis();
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        formField(os, b, "chat_id", chat);
        formField(os, b, "caption", caption);
        os.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + field + "\"; filename=\"" + filename
                + "\"\r\nContent-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        os.write(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return TgHttp.post("/bot" + token + "/" + method, "multipart/form-data; boundary=" + b, os.toByteArray(), 60000).code;
    }

    /** After the user sends any message to the bot: find that chat's id. Returns null if nothing found. */
    static String detectChat(String token) throws Exception {
        TgHttp.Resp r = TgHttp.get("/bot" + token + "/getUpdates", 20000);
        if (r.code != 200) throw new IOException("Token rejected by Telegram (HTTP " + r.code + ")");
        String json = r.body;
        JSONArray result = new JSONObject(json).getJSONArray("result");
        for (int i = result.length() - 1; i >= 0; i--) {
            JSONObject u = result.getJSONObject(i);
            JSONObject msg = u.optJSONObject("message");
            if (msg == null) msg = u.optJSONObject("my_chat_member");
            if (msg != null && msg.has("chat")) return String.valueOf(msg.getJSONObject("chat").getLong("id"));
        }
        return null;
    }

    // ---------- helpers ----------

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setRequestMethod("POST");
        con.setDoOutput(true);
        return con;
    }

    private static void formField(OutputStream os, String b, String name, String value) throws IOException {
        os.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n")
                .getBytes(StandardCharsets.UTF_8));
    }

    private static String readText(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return readAll(in);
        }
    }

    static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
