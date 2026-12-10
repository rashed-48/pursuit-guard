package org.pursuit.guard;

import android.content.Context;

import java.util.Locale;

/**
 * Language: the user's choice from the corner button ("bn" / "en"), otherwise the phone's language
 * (Bangla when the phone is set to Bangla, English for everything else).
 */
final class L {
    private L() {}

    static boolean bn(Context c) {
        String chosen = Prefs.get(c).getString("lang", "");
        if ("bn".equals(chosen)) return true;
        if ("en".equals(chosen)) return false;
        Locale l = c.getResources().getConfiguration().getLocales().get(0);
        return l != null && "bn".equals(l.getLanguage());
    }

    static String t(Context c, String bangla, String english) {
        return bn(c) ? bangla : english;
    }

    /** Switch to the other language and remember it. */
    static void toggle(Context c) {
        Prefs.get(c).edit().putString("lang", bn(c) ? "en" : "bn").apply();
    }
}
