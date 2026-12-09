package org.pursuit.guard;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Typeface;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

/**
 * Shown over the lock screen.
 *  - Wrong PIN (normal mode): black screen for ~1.5 s while the front camera grabs one photo.
 *  - Lost mode: "This phone is lost, call ..." screen with a Call button for 15 s; the person reading it is
 *    looking straight at the front camera, so the photo is taken at the same time.
 */
public class CaptureActivity extends Activity {

    static final String EXTRA_PHOTO = "photo";
    static final String EXTRA_PREVIEW = "preview";

    private static final long WARMUP_MS = 1200;      // let auto-exposure settle so the face isn't black
    private static final long GIVE_UP_MS = 7000;
    private static final long LOST_SCREEN_MS = 15000;

    private HandlerThread thread;
    private Handler handler;
    private CameraDevice camera;
    private ImageReader reader;
    private long startedAt;
    private boolean lostUi;
    private volatile boolean saved, cameraClosed, finishing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getSystemService(NotificationManager.class).cancel(Intruder.NOTIF_ID);

        boolean preview = getIntent().getBooleanExtra(EXTRA_PREVIEW, false);
        boolean photo = getIntent().getBooleanExtra(EXTRA_PHOTO, true) && !preview;
        lostUi = preview || LostMode.isLost(this);

        if (lostUi) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            // Bright screen at full brightness = "selfie flash": lights the face of whoever is reading it.
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = 1f;
            getWindow().setAttributes(lp);
            setContentView(lostView());
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() { done(); }
            }, LOST_SCREEN_MS);
        }

        if (!photo) {
            if (!lostUi) done();
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Prefs.log(this, "Photo skipped: no camera permission");
            if (!lostUi) done();
            return;
        }
        thread = new HandlerThread("capture");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.postDelayed(new Runnable() { public void run() { closeCamera(); } }, GIVE_UP_MS);
        handler.post(new Runnable() { public void run() { openCamera(); } });
    }

    // ---------- lost screen ----------

    private View lostView() {
        final String number = LostMode.contact(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(Color.rgb(255, 214, 0));
        int p = dp(28);
        l.setPadding(p, p, p, p);

        label(l, "মোবাইলটি হারিয়ে গেছে", 32, Color.BLACK, true);
        if (number.isEmpty()) {                 // no contact number configured: just say it's lost
            label(l, "This phone is lost.", 16, Color.rgb(60, 60, 60), false);
            return l;
        }
        label(l, "এই নম্বরে ফোন করুন", 22, Color.BLACK, false);
        label(l, number, 40, Color.BLACK, true);
        label(l, "This phone is lost. Please call the number above.", 16, Color.rgb(60, 60, 60), false);

        Button call = new Button(this);
        call.setText("ফোন করুন / Call");
        call.setAllCaps(false);
        call.setTextSize(20);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(32);
        call.setLayoutParams(lp);
        call.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { callOwner(number); }
        });
        l.addView(call);
        return l;
    }

    private void label(LinearLayout parent, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(6), 0, dp(6));
        parent.addView(t);
    }

    private void callOwner(String number) {
        Prefs.log(this, "Someone tapped 'Call' on the lost screen");
        boolean canCall = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        try {
            startActivity(new Intent(canCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + number)));
        } catch (Exception e) {
            try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number))); } catch (Exception ignored) {}
        }
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    // ---------- camera ----------

    private void openCamera() {
        try {
            CameraManager cm = getSystemService(CameraManager.class);
            String id = null;
            for (String cid : cm.getCameraIdList()) {
                Integer facing = cm.getCameraCharacteristics(cid).get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) { id = cid; break; }
            }
            if (id == null) { closeCamera(); return; }
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size size = pickSize(map.getOutputSizes(ImageFormat.JPEG));
            final Integer orientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);

            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override public void onImageAvailable(ImageReader r) {
                    Image img = r.acquireLatestImage();
                    if (img == null) return;
                    try {
                        if (!saved && SystemClock.elapsedRealtime() - startedAt >= WARMUP_MS) {
                            saved = true;
                            save(img);
                            closeCamera();
                        }
                    } finally {
                        img.close();
                    }
                }
            }, handler);

            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    camera = d;
                    startSession(orientation == null ? 270 : orientation);
                }
                @Override public void onDisconnected(CameraDevice d) { d.close(); closeCamera(); }
                @Override public void onError(CameraDevice d, int error) {
                    Prefs.log(CaptureActivity.this, "Camera error " + error);
                    d.close();
                    closeCamera();
                }
            }, handler);
        } catch (Exception e) {
            Prefs.log(this, "Photo failed: " + e.getMessage());
            closeCamera();
        }
    }

    @SuppressWarnings("deprecation")
    private void startSession(final int orientation) {
        try {
            camera.createCaptureSession(Collections.singletonList(reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            try {
                                CaptureRequest.Builder b = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                b.addTarget(reader.getSurface());
                                b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                b.set(CaptureRequest.JPEG_ORIENTATION, orientation);
                                b.set(CaptureRequest.JPEG_QUALITY, (byte) 85);
                                startedAt = SystemClock.elapsedRealtime();
                                s.setRepeatingRequest(b.build(), null, handler);
                            } catch (Exception e) {
                                closeCamera();
                            }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) { closeCamera(); }
                    }, handler);
        } catch (Exception e) {
            closeCamera();
        }
    }

    private void save(Image img) {
        try {
            ByteBuffer buf = img.getPlanes()[0].getBuffer();
            byte[] bytes = new byte[buf.remaining()];
            buf.get(bytes);
            File dir = photoDir(this);
            String name = "intruder_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
            File f = new File(dir, name);
            try (FileOutputStream os = new FileOutputStream(f)) {
                os.write(bytes);
            }
            prune(dir, 30);
            Prefs.get(this).edit().putLong("last_photo_at", System.currentTimeMillis()).apply();
            Prefs.log(this, "Intruder photo saved: " + name);
            Evidence.add(this, "Face photo taken", name + (LostMode.isLost(this) ? " (lost mode)" : " (wrong PIN)"));
            Telegram.queuePhoto(this, f);
            if (LostMode.isLost(this)) PhotoSms.sendAsync(getApplicationContext(), f);
        } catch (Exception e) {
            Prefs.log(this, "Photo save failed: " + e.getMessage());
        }
    }

    static File photoDir(android.content.Context c) {
        File d = new File(c.createDeviceProtectedStorageContext().getFilesDir(), "intruders");
        d.mkdirs();
        return d;
    }

    private static void prune(File dir, int keep) {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= keep) return;
        Arrays.sort(fs);
        for (int i = 0; i < fs.length - keep; i++) fs[i].delete();
    }

    private static Size pickSize(Size[] sizes) {
        Size best = sizes[0];
        for (Size s : sizes) {   // largest size not wider than 1600 px: clear face, small upload
            if (s.getWidth() <= 1600 && (best.getWidth() > 1600 || s.getWidth() * s.getHeight() > best.getWidth() * best.getHeight()))
                best = s;
        }
        return best;
    }

    private void closeCamera() {
        if (cameraClosed) return;
        cameraClosed = true;
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try { if (camera != null) camera.close(); } catch (Exception ignored) {}
                try { if (reader != null) reader.close(); } catch (Exception ignored) {}
                if (thread != null) thread.quitSafely();
                if (!lostUi) done();       // lost screen stays up for its full 15 s
            }
        });
    }

    private void done() {
        if (finishing) return;
        finishing = true;
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (!cameraClosed && camera != null) {
                    try { camera.close(); } catch (Exception ignored) {}
                }
                finish();
                overridePendingTransition(0, 0);
            }
        });
    }
}
