package org.pursuit.guard;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Append-only record of everything that happened (alerts with their full location text, SIM changes, commands,
 * photos, lost mode). It is the raw material for the evidence pack PDF. Kept in device-protected storage.
 */
final class Evidence {
    private Evidence() {}

    private static final int MAX_ENTRIES = 400;

    static final class Entry {
        final long time;
        final String title, body;
        Entry(long time, String title, String body) { this.time = time; this.title = title; this.body = body; }
    }

    static File file(Context c) {
        return new File(c.createDeviceProtectedStorageContext().getFilesDir(), "evidence.jsonl");
    }

    static synchronized void add(Context c, String title, String body) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("title", title == null ? "" : title);
            o.put("body", body == null ? "" : body);
            try (OutputStream os = new FileOutputStream(file(c), true)) {
                os.write((o.toString() + "\n").getBytes(StandardCharsets.UTF_8));
            }
            trim(c);
        } catch (Exception ignored) {}
    }

    static synchronized List<Entry> all(Context c) {
        List<Entry> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                try {
                    JSONObject o = new JSONObject(line);
                    out.add(new Entry(o.getLong("t"), o.optString("title"), o.optString("body")));
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Keep the newest MAX_ENTRIES (rewritten only when it grows 25% past the limit). */
    private static void trim(Context c) {
        File f = file(c);
        if (f.length() < 200_000) return;
        List<Entry> all = all(c);
        if (all.size() <= MAX_ENTRIES * 5 / 4) return;
        List<Entry> keep = all.subList(all.size() - MAX_ENTRIES, all.size());
        try (OutputStream os = new FileOutputStream(f, false)) {
            for (Entry e : keep) {
                JSONObject o = new JSONObject();
                o.put("t", e.time);
                o.put("title", e.title);
                o.put("body", e.body);
                os.write((o.toString() + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }
}
