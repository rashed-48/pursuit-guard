package org.pursuit.guard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.location.Location;
import android.media.ExifInterface;
import android.media.FaceDetector;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Face photo over plain SMS, no mobile data needed.
 * Crop to the face, grey-scale, auto-contrast, then the best WebP that fits the byte budget, sent as a
 * "data:image/webp;base64,..." text (joined SMS parts arriving as one message). Paste it into Chrome's address bar,
 * or into tools/photo-decoder.html. All characters are in the plain GSM SMS alphabet (~114 bytes per SMS part).
 */
final class PhotoSms {
    private PhotoSms() {}

    /** Byte budget per photo: Small / Medium / Large. Base64 adds 1/3, one SMS part carries 153 characters. */
    static final int[] BUDGETS = {1000, 2200, 3600};
    static final String[] LEVEL_NAMES = {"Small (~9 SMS parts)", "Medium (~20 SMS parts)", "Large (~32 SMS parts)"};

    static int level(Context c) {
        // Without the optional PC setup Android allows ~30 SMS parts per 30 min (more triggers a prompt on the
        // thief's screen), so stay at Small (~9 parts).
        if (!LostMode.canWriteSecure(c)) return 0;
        int l = Prefs.get(c).getInt("photo_sms_level", 1);
        return Math.max(0, Math.min(BUDGETS.length - 1, l));
    }

    /** Without the PC setup: one photo SMS per 20 minutes, to one recipient (stays under Android's SMS limit). */
    static boolean limited(Context c) { return !LostMode.canWriteSecure(c); }

    static int maxPerLost(Context c) {
        int l = level(c);
        return l == 0 ? 5 : l == 1 ? 4 : 3;
    }

    static void sendAsync(final Context c, final File jpg) {
        new Thread(new Runnable() {
            @Override public void run() { send(c, jpg); }
        }, "photo-sms").start();
    }

    static void send(Context c, File jpg) {
        int sent = Prefs.get(c).getInt("photo_sms_sent", 0);
        if (sent >= maxPerLost(c)) {
            Prefs.log(c, "Photo SMS limit (" + maxPerLost(c) + ") reached - photos still go to Telegram");
            return;
        }
        if (limited(c)) {
            long last = Prefs.get(c).getLong("photo_sms_last", 0);
            if (System.currentTimeMillis() - last < 20 * 60_000L) {
                Prefs.log(c, "Photo SMS skipped (max 1 per 20 min without PC setup) - photo still goes to Telegram");
                return;
            }
            Prefs.get(c).edit().putLong("photo_sms_last", System.currentTimeMillis()).apply();
        }
        String data;
        try {
            data = encode(c, jpg);
        } catch (Exception e) {
            Prefs.log(c, "Photo SMS encode failed: " + e.getMessage());
            return;
        }
        Prefs.get(c).edit().putInt("photo_sms_sent", sent + 1).apply();

        String when = new SimpleDateFormat("HH:mm dd/MM", Locale.US).format(new Date());
        Location loc = Reporter.lastKnown(c);
        String notice = "[PursuitGuard] Face photo taken " + when
                + (loc != null ? String.format(Locale.US, " near https://maps.google.com/?q=%.5f,%.5f", loc.getLatitude(), loc.getLongitude()) : "")
                + "\nNEXT SMS = the photo. Copy that whole message and paste it into Chrome's address bar (or the photo decoder page).";

        for (String to : recipients(c)) {
            Reporter.sendSms(c, -1, to, notice);
            Reporter.sendSms(c, -1, to, data);
        }
        Prefs.log(c, "Photo sent by SMS (" + data.length() + " chars, ~" + parts(data) + " SMS parts)");
    }

    static int parts(String data) { return (data.length() + 152) / 153; }

    /** Typical SMS for one photo at the current quality (the picture itself), plus the note SMS sent before it. */
    static final int[] PHOTO_PARTS = {9, 20, 32};
    static final int NOTE_PARTS = 2;

    static int smsPerPhoto(Context c) { return PHOTO_PARTS[level(c)] + NOTE_PARTS; }

    /**
     * Plain-language cost, shown wherever photo SMS is mentioned: SMS per photo, the most a lost mode can use,
     * and who receives them. SMS are paid from this phone's balance.
     */
    static String costInfo(Context c) {
        int per = smsPerPhoto(c), max = maxPerLost(c), people = limited(c) ? 1 : 2;
        String s = L.t(c,
                "খরচ: প্রতিটি ছবিতে প্রায় " + n(c, per) + "টি SMS (ছবি " + n(c, PHOTO_PARTS[level(c)]) + " + Note " + n(c, NOTE_PARTS)
                        + "), এই ফোনের Balance থেকে। Lost mode-এ সর্বোচ্চ " + n(c, max) + "টি ছবি যায়, মানে প্রতি জনের কাছে সর্বোচ্চ প্রায় "
                        + n(c, per * max) + "টি SMS। যায়: যে নম্বর থেকে LOST পাঠানো হয়েছে আর আপনার প্রথম পারিবারিক নম্বরে"
                        + (people == 1 ? " (শুধু ১ জনকে)।" : " (সর্বোচ্চ ২ জন)।"),
                "Cost: about " + per + " SMS per photo (" + PHOTO_PARTS[level(c)] + " for the photo + " + NOTE_PARTS
                        + " for a note), from this phone's balance. Lost mode sends at most " + max + " photos: up to about "
                        + (per * max) + " SMS for each person. They go to the number that sent LOST and your first family number"
                        + (people == 1 ? " (only 1 person)." : " (up to 2 people)."));
        if (limited(c)) {
            s += L.t(c, " অতিরিক্ত সুরক্ষা ছাড়া: শুধু Small quality, প্রতি ২০ মিনিটে ১টি ছবি।",
                    " Without Extra protection: Small only, 1 photo every 20 minutes.");
        }
        return s;
    }

    /** Number in the app's language (Bangla digits in Bangla). */
    static String n(Context c, int v) {
        String s = String.valueOf(v);
        if (!L.bn(c)) return s;
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) b.append(ch >= '0' && ch <= '9' ? (char) ('০' + (ch - '0')) : ch);
        return b.toString();
    }

    /** Whoever sent LOST, plus your first trusted contact if that's someone else. */
    static List<String> recipients(Context c) {
        List<String> out = new ArrayList<>();
        String by = Prefs.get(c).getString("lost_by", "");
        if (!by.isEmpty()) out.add(by);
        List<String> t = Prefs.trusted(c);
        if (!t.isEmpty() && (by.isEmpty() || !Prefs.sameNumber(by, t.get(0)))) out.add(t.get(0));
        if (limited(c) && out.size() > 1) return out.subList(0, 1);
        return out;
    }

    static String encode(Context c, File jpg) throws Exception {
        String path = jpg.getPath();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 1200) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeFile(path, o);
        if (b == null) throw new IllegalStateException("cannot decode photo");
        int rot = exifRotation(path);
        if (rot != 0) b = rotate(b, rot);

        Bitmap face = autoContrast(grayscale(faceCrop(b)));
        int budget = BUDGETS[level(c)];
        byte[] d = bestFit(face, budget);
        return "data:image/webp;base64," + Base64.encodeToString(d, Base64.NO_WRAP);
    }

    /**
     * Largest image that still keeps decent quality (q >= 32); if nothing fits, accept lower quality; last resort the
     * smallest result. Resolution matters more than JPEG-style quality for recognising a face, up to a point.
     */
    private static byte[] bestFit(Bitmap src, int budget) {
        int[] widths = {224, 192, 176, 160, 144, 128, 112, 96, 80, 64, 48};
        int[] qualities = {80, 68, 56, 46, 38, 32, 26, 20};
        byte[] smallest = null;
        for (int minQ : new int[]{32, 20}) {
            for (int w : widths) {
                if (w > src.getWidth()) continue;
                int h = Math.max(1, Math.round(w * src.getHeight() / (float) src.getWidth()));
                Bitmap s = Bitmap.createScaledBitmap(src, w, h, true);
                for (int q : qualities) {
                    if (q < minQ) break;
                    byte[] d = webp(s, q);
                    if (smallest == null || d.length < smallest.length) smallest = d;
                    if (d.length <= budget) return d;
                }
            }
        }
        if (smallest == null) smallest = webp(Bitmap.createScaledBitmap(src, 48, Math.max(1, 48 * src.getHeight() / src.getWidth()), true), 20);
        return smallest;
    }

    private static byte[] webp(Bitmap b, int quality) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, bos);
        return bos.toByteArray();
    }

    private static int exifRotation(String path) {
        try {
            int o = new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Exception ignored) {}
        return 0;
    }

    private static Bitmap rotate(Bitmap b, int deg) {
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    /** Find the face; if the camera saved the picture sideways, also try it turned 90 degrees either way. */
    private static Bitmap faceCrop(Bitmap b) {
        for (int deg : new int[]{0, 90, 270}) {
            Bitmap r = deg == 0 ? b : rotate(b, deg);
            Bitmap crop = detect(r);
            if (crop != null) return crop;
        }
        // No face found: centre of the upper frame, where a face looking at the screen usually is.
        int W = b.getWidth(), H = b.getHeight();
        int cw = (int) (W * 0.62f);
        int ch = Math.min(H, (int) (cw * 1.3f));
        return Bitmap.createBitmap(b, (W - cw) / 2, clamp((int) (H * 0.10f), 0, H - ch), cw, ch);
    }

    private static Bitmap detect(Bitmap b) {
        try {
            int W = b.getWidth(), H = b.getHeight();
            float scale = Math.min(1f, 480f / Math.max(W, H));
            int sw = ((int) (W * scale)) & ~1;          // FaceDetector needs an even width and RGB_565
            int sh = (int) (H * scale);
            Bitmap small = Bitmap.createScaledBitmap(b, sw, sh, true).copy(Bitmap.Config.RGB_565, false);
            FaceDetector.Face[] faces = new FaceDetector.Face[1];
            if (new FaceDetector(sw, sh, 1).findFaces(small, faces) < 1 || faces[0] == null) return null;
            PointF mid = new PointF();
            faces[0].getMidPoint(mid);
            float e = faces[0].eyesDistance() / scale;
            float mx = mid.x / scale, my = mid.y / scale;
            int cw = Math.min(W, (int) (e * 2.8f));      // tight: forehead to chin, ear to ear
            int ch = Math.min(H, (int) (e * 3.5f));
            if (cw < 24 || ch < 24) return null;
            int x = clamp((int) (mx - cw / 2f), 0, W - cw);
            int y = clamp((int) (my - ch * 0.40f), 0, H - ch);
            return Bitmap.createBitmap(b, x, y, cw, ch);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap grayscale(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        new Canvas(out).drawBitmap(src, 0, 0, p);
        return out;
    }

    /** Stretch the darkest 1% to black and the brightest 1% to white: dim faces become readable. */
    private static Bitmap autoContrast(Bitmap g) {
        int w = g.getWidth(), h = g.getHeight();
        int[] px = new int[w * h];
        g.getPixels(px, 0, w, 0, 0, w, h);
        int[] hist = new int[256];
        for (int v : px) hist[v & 0xFF]++;
        int cut = px.length / 100, lo = 0, hi = 255, acc = 0;
        for (int i = 0; i < 256; i++) { acc += hist[i]; if (acc > cut) { lo = i; break; } }
        acc = 0;
        for (int i = 255; i >= 0; i--) { acc += hist[i]; if (acc > cut) { hi = i; break; } }
        if (hi - lo < 10) return g;
        float s = 255f / (hi - lo), t = -lo * s;
        ColorMatrix cm = new ColorMatrix(new float[]{
                s, 0, 0, 0, t,
                0, s, 0, 0, t,
                0, 0, s, 0, t,
                0, 0, 0, 1, 0});
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        new Canvas(out).drawBitmap(g, 0, 0, p);
        return out;
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
