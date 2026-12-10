package org.pursuit.guard;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.location.Location;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Evidence pack for the police (GD) and BTRC NEIR: owner + device + IMEI, the key facts (first theft sign,
 * foreign SIMs, last positions), the full timeline, and the intruder photos. A4 PDF, built on the phone itself.
 */
final class EvidencePdf {
    private EvidencePdf() {}

    private static final int W = 595, H = 842, M = 40;          // A4 in points, margin
    private static final SimpleDateFormat TS = new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US);

    private static PdfDocument doc;
    private static PdfDocument.Page page;
    private static Canvas cv;
    private static float y;
    private static int pageNo;

    static synchronized File build(Context c) {
        try {
            doc = new PdfDocument();
            pageNo = 0;
            newPage();

            Paint title = paint(20, true, Color.BLACK);
            Paint h = paint(13, true, Color.BLACK);
            Paint body = paint(10, false, Color.BLACK);
            Paint small = paint(8.5f, false, Color.DKGRAY);

            text("Stolen phone - evidence report", title, 0);
            text("Generated " + TS.format(new Date()) + " by Pursuit Guard on the phone itself", small, 0);
            y += 8;

            // ---- owner & device ----
            section("Owner and device", h);
            String imei1 = Prefs.get(c).getString("imei1", ""), imei2 = Prefs.get(c).getString("imei2", "");
            row("Owner", Prefs.owner(c).isEmpty() ? "(not set)" : Prefs.owner(c), body);
            row("Contact number", LostMode.contact(c), body);
            row("Trusted numbers", join(Prefs.trusted(c)), body);
            row("Phone", Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ")", body);
            row("IMEI 1", imei1.isEmpty() ? "(not set - dial *#06# and enter it in the app)" : imei1, body);
            row("IMEI 2", imei2.isEmpty() ? "(not set)" : imei2, body);
            row("SIM in phone now", SimWatcher.describe(c), body);

            // ---- key facts ----
            List<Evidence.Entry> all = Evidence.all(c);
            section("Key facts", h);
            Evidence.Entry firstSign = null;
            List<String> sims = new ArrayList<>();
            int photos = 0;
            for (Evidence.Entry e : all) {
                boolean sign = e.title.startsWith("NEW SIM") || e.title.contains("WRONG UNLOCK") || e.title.contains("FORCE-RESTARTED")
                        || e.title.startsWith("Lost mode ON") || e.title.startsWith("Lost mode turned on") || e.title.contains("SHUTTING DOWN") || e.title.contains("REMOVED");
                if (sign && firstSign == null) firstSign = e;
                if (e.title.startsWith("NEW SIM")) sims.add(TS.format(new Date(e.time)) + ": " + e.title.replace("NEW SIM inserted: ", ""));
                if (e.title.startsWith("Face photo")) photos++;
            }
            row("First theft sign", firstSign == null ? "none recorded" : TS.format(new Date(firstSign.time)) + " - " + firstSign.title, body);
            row("Foreign SIM cards", sims.isEmpty() ? "none detected" : sims.size() + " (see below)", body);
            for (String s : sims) text("   - " + s, body, 0);
            if (!sims.isEmpty()) {
                text("   The alert SMS for each foreign SIM was sent FROM that SIM: the sender number shown on the", small, 0);
                text("   trusted contact's phone is the number of the SIM the thief inserted.", small, 0);
            }
            Location last = Reporter.lastKnown(c);
            row("Last known position", last == null ? "unknown" : String.format(Locale.US,
                    "%.5f, %.5f (+-%dm) at %s  https://maps.google.com/?q=%.5f,%.5f", last.getLatitude(), last.getLongitude(),
                    Math.round(last.getAccuracy()), TS.format(new Date(last.getTime())), last.getLatitude(), last.getLongitude()), body);
            row("Face photos", photos + " taken (newest below)", body);
            row("Current status", Commands.status(c), body);

            // ---- timeline ----
            section("Timeline (newest last)", h);
            int start = Math.max(0, all.size() - 120);
            if (start > 0) text("(" + start + " older entries omitted)", small, 0);
            for (int i = start; i < all.size(); i++) {
                Evidence.Entry e = all.get(i);
                ensure(30);
                text(TS.format(new Date(e.time)) + "  " + e.title, paint(9.5f, true, Color.BLACK), 0);
                for (String line : e.body.split("\n")) {
                    if (line.isEmpty() || line.startsWith("[PursuitGuard]")) continue;
                    text(line, small, 14);
                }
                y += 3;
            }

            // ---- photos ----
            File[] ph = CaptureActivity.photoDir(c).listFiles();
            if (ph != null && ph.length > 0) {
                Arrays.sort(ph);
                section("Intruder photos (front camera)", h);
                int count = Math.min(8, ph.length);
                float boxW = (W - 2 * M - 20) / 2f, boxH = boxW * 4 / 3f;
                for (int i = 0; i < count; i++) {
                    File f = ph[ph.length - count + i];
                    int col = i % 2;
                    if (col == 0) ensure(boxH + 24);
                    Bitmap b = load(f, 700);
                    if (b != null) {
                        float x = M + col * (boxW + 20);
                        RectF dst = fit(b, x, y, boxW, boxH);
                        cv.drawBitmap(b, null, dst, null);
                        cv.drawText(f.getName().replace("intruder_", "").replace(".jpg", ""), x, y + boxH + 12, small);
                    }
                    if (col == 1 || i == count - 1) y += boxH + 22;
                }
            }

            section("Notes for police / NEIR", h);
            text("This report was produced automatically by an anti-theft app on the stolen phone and sent to the owner.", body, 0);
            text("Locations: LIVE = GPS; APPROX = mobile tower / Wi-Fi lookup; LAST KNOWN = last saved GPS position.", body, 0);
            text("Cell lines (MCC-MNC, TAC/LAC, cell ID) identify the exact tower; the operator can confirm them.", body, 0);

            doc.finishPage(page);
            File dir = new File(c.createDeviceProtectedStorageContext().getFilesDir(), "evidence");
            dir.mkdirs();
            File out = new File(dir, "PursuitGuard_evidence_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date()) + ".pdf");
            try (OutputStream os = new FileOutputStream(out)) {
                doc.writeTo(os);
            }
            doc.close();
            Evidence.add(c, "Evidence pack created", out.getName());
            return out;
        } catch (Exception e) {
            Prefs.log(c, "Evidence PDF error: " + e);
            try { if (doc != null) doc.close(); } catch (Exception ignored) {}
            return null;
        } finally {
            doc = null; page = null; cv = null;
        }
    }

    /** Copy into the public Downloads folder (when you have the phone): My Files > Downloads. */
    static Uri saveToDownloads(Context c, File pdf) {
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, pdf.getName());
            v.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
            Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) return null;
            try (InputStream in = new FileInputStream(pdf); OutputStream os = c.getContentResolver().openOutputStream(uri)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- layout helpers ----------

    private static void newPage() {
        if (page != null) doc.finishPage(page);
        pageNo++;
        page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, pageNo).create());
        cv = page.getCanvas();
        y = M;
        Paint foot = paint(8, false, Color.GRAY);
        cv.drawText("Pursuit Guard evidence report - page " + pageNo, M, H - 20, foot);
    }

    private static void ensure(float needed) {
        if (y + needed > H - M) newPage();
    }

    private static void section(String s, Paint p) {
        ensure(40);
        y += 10;
        text(s, p, 0);
        Paint line = new Paint();
        line.setColor(Color.LTGRAY);
        cv.drawLine(M, y - 2, W - M, y - 2, line);
        y += 4;
    }

    private static void row(String label, String value, Paint p) {
        Paint bold = paint(p.getTextSize(), true, Color.BLACK);
        ensure(p.getTextSize() + 6);
        cv.drawText(label, M, y + p.getTextSize(), bold);
        float x0 = M + 120;
        for (String line : wrap(value, p, W - M - x0)) {
            ensure(p.getTextSize() + 4);
            cv.drawText(line, x0, y + p.getTextSize(), p);
            y += p.getTextSize() + 4;
        }
    }

    private static void text(String s, Paint p, float indent) {
        for (String line : wrap(s, p, W - 2 * M - indent)) {
            ensure(p.getTextSize() + 4);
            cv.drawText(line, M + indent, y + p.getTextSize(), p);
            y += p.getTextSize() + 4;
        }
    }

    private static List<String> wrap(String s, Paint p, float width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            String trial = line.length() == 0 ? word : line + " " + word;
            if (p.measureText(trial) <= width) {
                line.setLength(0);
                line.append(trial);
            } else {
                if (line.length() > 0) out.add(line.toString());
                // very long tokens (URLs) are hard-split
                while (p.measureText(word) > width) {
                    int n = p.breakText(word, true, width, null);
                    out.add(word.substring(0, n));
                    word = word.substring(n);
                }
                line.setLength(0);
                line.append(word);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        if (out.isEmpty()) out.add("");
        return out;
    }

    private static Paint paint(float size, boolean bold, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size);
        p.setColor(color);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return p;
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(", "); sb.append(s); }
        return sb.length() == 0 ? "(none)" : sb.toString();
    }

    private static Bitmap load(File f, int max) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > max) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o2);
        if (b == null) return null;
        try {
            int ori = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            int deg = ori == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : ori == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : ori == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
        } catch (Exception ignored) {}
        return b;
    }

    private static RectF fit(Bitmap b, float x, float y, float w, float h) {
        float s = Math.min(w / b.getWidth(), h / b.getHeight());
        float bw = b.getWidth() * s, bh = b.getHeight() * s;
        return new RectF(x + (w - bw) / 2, y + (h - bh) / 2, x + (w + bw) / 2, y + (h + bh) / 2);
    }
}
