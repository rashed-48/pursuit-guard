package org.pursuit.guard;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.File;
import java.util.Locale;

/**
 * Pre-records the spoken lost message to a WAV file while the phone is unlocked (the speech engine may not be
 * available after a restart before the first unlock; a plain audio file always is).
 */
final class Voice {
    private Voice() {}

    interface Done { void done(boolean ok, String info); }

    static File file(Context c) {
        return new File(c.createDeviceProtectedStorageContext().getFilesDir(), "lost_voice.wav");
    }

    static String banglaDigits(String number) {
        StringBuilder sb = new StringBuilder();
        for (char ch : number.toCharArray()) {
            if (ch >= '0' && ch <= '9') sb.append((char) ('০' + (ch - '0'))).append(' ');
        }
        return sb.toString().trim();
    }

    static String spacedDigits(String number) {
        StringBuilder sb = new StringBuilder();
        for (char ch : number.toCharArray()) {
            if (ch >= '0' && ch <= '9') sb.append(ch).append(' ');
        }
        return sb.toString().trim();
    }

    static void prepare(final Context ctx, final String number, final Done cb) {
        final Context c = ctx.getApplicationContext();
        final TextToSpeech[] holder = new TextToSpeech[1];
        holder[0] = new TextToSpeech(c, new TextToSpeech.OnInitListener() {
            @Override public void onInit(int status) {
                final TextToSpeech tts = holder[0];
                if (status != TextToSpeech.SUCCESS) {
                    cb.done(false, "Text-to-speech engine not available");
                    return;
                }
                int r = tts.setLanguage(new Locale("bn", "BD"));
                if (r < 0) r = tts.setLanguage(new Locale("bn", "IN"));
                final boolean bangla = r >= 0;
                String text;
                if (bangla) {
                    String n = banglaDigits(number);
                    text = "মোবাইলটি হারিয়ে গেছে। এই নম্বরে ফোন করুন। " + n + "। আবার বলছি, " + n + "।";
                } else {
                    tts.setLanguage(Locale.US);
                    String n = spacedDigits(number);
                    text = "Mobile ti hariye geche. This mobile is lost. Please call " + n + ". Again, " + n + ".";
                }
                tts.setSpeechRate(0.85f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) {
                        tts.shutdown();
                        cb.done(true, bangla ? "Bangla voice message ready"
                                : "English voice ready - install the Bengali voice in Google Text-to-speech for Bangla");
                    }
                    @Override public void onError(String id) {
                        tts.shutdown();
                        cb.done(false, "Voice generation failed");
                    }
                });
                if (tts.synthesizeToFile(text, null, file(c), "lost") != TextToSpeech.SUCCESS) {
                    tts.shutdown();
                    cb.done(false, "Voice generation failed");
                }
            }
        }, "com.google.android.tts");
    }
}
