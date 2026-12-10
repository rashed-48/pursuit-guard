package org.pursuit.guard;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The app's small design system: calm colours, large type, big rounded touch targets, light and dark.
 * Built for every age: body text 17sp, buttons at least 56dp tall, strong contrast. The only decorative effect is the
 * frosted-glass status card at the top of the home screen.
 */
final class Ui {
    private Ui() {}

    // ---------- palette ----------

    static boolean dark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static int bg(Context c) { return dark(c) ? 0xFF0E1412 : 0xFFF2F6F4; }
    static int surface(Context c) { return dark(c) ? 0xFF18221E : 0xFFFFFFFF; }
    static int field(Context c) { return dark(c) ? 0xFF222E29 : 0xFFF2F6F4; }
    static int ink(Context c) { return dark(c) ? 0xFFEAF1ED : 0xFF13201A; }
    static int muted(Context c) { return dark(c) ? 0xFFA3B3AB : 0xFF52625A; }
    static int line(Context c) { return dark(c) ? 0xFF2C3B34 : 0xFFDCE5E0; }
    static int accent(Context c) { return dark(c) ? 0xFF45C495 : 0xFF0A7A57; }

    static final int GOOD = 0xFF0B8A60, WARN = 0xFFC27000, BAD = 0xFFC62828;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    // ---------- screen scaffold ----------

    /** A scrolling screen with a title (and a back arrow on sub-screens). Returns the column to fill. */
    static LinearLayout screen(final Activity a, String title, boolean back) {
        a.getWindow().setBackgroundDrawable(new ColorDrawable(bg(a)));
        // Screens rebuild themselves after a change (toggles, saving): keep the user where they were.
        int oldScroll = 0;
        try {
            View content = a.findViewById(android.R.id.content);
            if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0
                    && ((ViewGroup) content).getChildAt(0) instanceof ScrollView) {
                oldScroll = ((ViewGroup) content).getChildAt(0).getScrollY();
            }
        } catch (Exception ignored) {}
        final ScrollView sv = new ScrollView(a);
        sv.setFitsSystemWindows(true);
        sv.setBackgroundColor(bg(a));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(a, 18), dp(a, 14), dp(a, 18), dp(a, 36));
        sv.addView(col);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        if (back) {
            TextView arrow = text(bar, "←", 28, true, ink(a));
            arrow.setPadding(dp(a, 4), 0, dp(a, 16), 0);
            arrow.setContentDescription(L.t(a, "পেছনে", "Back"));
            arrow.setBackground(ripple(a, Color.TRANSPARENT, 0, 24));
            arrow.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { a.finish(); }
            });
        }
        TextView t = text(bar, title, back ? 24 : 28, true, ink(a));
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Language switch in the corner of every screen: shows the language you switch TO.
        TextView lang = text(bar, L.bn(a) ? "English" : "বাংলা", 15, true, accent(a));
        lang.setGravity(Gravity.CENTER);
        lang.setMinHeight(dp(a, 44));
        lang.setPadding(dp(a, 14), dp(a, 6), dp(a, 14), dp(a, 6));
        lang.setBackground(ripple(a, Color.TRANSPARENT, accent(a), 99));
        lang.setContentDescription(L.t(a, "ভাষা বদলান: English", "Change language: Bangla"));
        lang.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                L.toggle(a);
                a.recreate();
            }
        });
        col.addView(bar);
        a.setContentView(sv);
        if (oldScroll > 0) {
            final int y = oldScroll;
            // Restore before the first frame is drawn, so the page never flashes at the top.
            sv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    sv.getViewTreeObserver().removeOnPreDrawListener(this);
                    sv.scrollTo(0, y);
                    return true;
                }
            });
        }
        // Status/navigation bar icon colour: only after setContentView (before it the window has no decor view yet,
        // and getInsetsController() crashes on first creation of a screen).
        try {
            WindowInsetsController ic = a.getWindow().getDecorView().getWindowInsetsController();
            if (ic != null) {
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ic.setSystemBarsAppearance(dark(a) ? 0 : light, light);
            }
        } catch (Exception ignored) {}
        return col;
    }

    // ---------- text ----------

    static TextView text(ViewGroup parent, String s, float sp, boolean bold, int color) {
        TextView t = new TextView(parent.getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        parent.addView(t);
        return t;
    }

    static TextView h2(ViewGroup p, String s) {
        TextView t = text(p, s, 20, true, ink(p.getContext()));
        t.setPadding(0, dp(p.getContext(), 4), 0, dp(p.getContext(), 2));
        return t;
    }

    static TextView body(ViewGroup p, String s) { return text(p, s, 17, false, ink(p.getContext())); }

    /** Makes the given phrases bold wherever they appear in the texts inside {@code root} (e.g. a must-know hint). */
    static void boldIn(android.view.View root, String... phrases) {
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) boldIn(g.getChildAt(i), phrases);
            return;
        }
        if (!(root instanceof TextView)) return;
        TextView tv = (TextView) root;
        CharSequence cs = tv.getText();
        String s = cs.toString();
        android.text.SpannableString sp = null;
        for (String p : phrases) {
            for (int at = s.indexOf(p); at >= 0; at = s.indexOf(p, at + p.length())) {
                if (sp == null) sp = new android.text.SpannableString(cs);
                sp.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), at, at + p.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (sp != null) tv.setText(sp);
    }

    static TextView note(ViewGroup p, String s) {
        TextView t = text(p, s, 15, false, muted(p.getContext()));
        t.setPadding(0, dp(p.getContext(), 2), 0, dp(p.getContext(), 2));
        return t;
    }

    /** Small coloured label: "✓ On", "Off" ... */
    static TextView chip(ViewGroup p, String s, int color) {
        Context c = p.getContext();
        TextView t = text(p, s, 14, true, color);
        GradientDrawable g = new GradientDrawable();
        g.setColor((color & 0x00FFFFFF) | 0x22000000);
        g.setCornerRadius(dp(c, 99));
        t.setBackground(g);
        t.setPadding(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 8);
        t.setLayoutParams(lp);
        return t;
    }

    // ---------- containers ----------

    static LinearLayout card(ViewGroup p) {
        Context c = p.getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(c, 18);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable g = new GradientDrawable();
        g.setColor(surface(c));
        g.setCornerRadius(dp(c, 22));
        g.setStroke(dp(c, 1), line(c));
        card.setBackground(g);
        card.setElevation(dp(c, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 14);
        card.setLayoutParams(lp);
        p.addView(card);
        return card;
    }

    static LinearLayout row(ViewGroup p) {
        Context c = p.getContext();
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 12);
        r.setLayoutParams(lp);
        p.addView(r);
        return r;
    }

    // ---------- buttons & tiles ----------

    /** Big full-width button. primary = filled accent; otherwise outlined. */
    static TextView button(ViewGroup p, String label, boolean primary, View.OnClickListener l) {
        Context c = p.getContext();
        TextView b = text(p, label, 18, true, primary ? Color.WHITE : accent(c));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 56));
        b.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        b.setBackground(primary ? ripple(c, accent(c), 0, 16) : ripple(c, Color.TRANSPARENT, accent(c), 16));
        b.setOnClickListener(l);
        b.setClickable(true);
        b.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 12);
        b.setLayoutParams(lp);
        return b;
    }

    /** White button for use on coloured (glass) backgrounds. */
    static TextView onColorButton(ViewGroup p, String label, int textColor, View.OnClickListener l) {
        Context c = p.getContext();
        TextView b = button(p, label, false, l);
        b.setTextColor(textColor);
        b.setBackground(ripple(c, Color.WHITE, 0, 16));
        return b;
    }

    /** Square-ish home tile: big emoji + short label. */
    static View tile(LinearLayout row, String emoji, String label, View.OnClickListener l) {
        Context c = row.getContext();
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(c, 18), dp(c, 18), dp(c, 14), dp(c, 18));
        t.setMinimumHeight(dp(c, 128));
        t.setBackground(ripple(c, surface(c), line(c), 22));
        t.setElevation(dp(c, 1));
        t.setOnClickListener(l);
        t.setClickable(true);
        t.setFocusable(true);
        t.setContentDescription(label);
        text(t, emoji, 34, false, ink(c));
        TextView lab = text(t, label, 18, true, ink(c));
        lab.setPadding(0, dp(c, 10), 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        int gap = dp(c, 6);
        lp.setMargins(row.getChildCount() == 0 ? 0 : gap, 0, row.getChildCount() == 0 ? gap : 0, 0);
        t.setLayoutParams(lp);
        row.addView(t);
        return t;
    }

    static RippleDrawable ripple(Context c, int fill, int stroke, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) shape.setStroke(dp(c, 2), stroke);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(c, radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(0x33000000 | (accent(c) & 0x00FFFFFF)), shape, mask);
    }

    // ---------- inputs ----------

    static EditText input(ViewGroup p, String label, int inputType) {
        Context c = p.getContext();
        TextView lab = text(p, label, 15, true, muted(c));
        lab.setPadding(0, dp(c, 14), 0, dp(c, 6));
        EditText e = new EditText(c);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setTextSize(19);
        e.setTextColor(ink(c));
        e.setHintTextColor(muted(c));
        e.setMinHeight(dp(c, 54));
        e.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(field(c));
        g.setCornerRadius(dp(c, 14));
        g.setStroke(dp(c, 1), line(c));
        e.setBackground(g);
        p.addView(e);
        return e;
    }

    static int phoneInput() { return InputType.TYPE_CLASS_PHONE; }

    // ---------- the frosted-glass status card ----------

    /** Holder for the glass card: add buttons to {@code panel}. */
    static final class Glass {
        final FrameLayout root;
        final LinearLayout panel;
        Glass(FrameLayout r, LinearLayout p) { root = r; panel = p; }
    }

    /**
     * Status card: a vivid gradient with soft blurred light blobs behind a translucent, white-edged glass panel.
     * Text is white on a saturated base, so it stays readable (the "glass" is decoration, never behind small text).
     */
    static Glass glass(ViewGroup parent, int color, String emoji, String title, String subtitle) {
        Context c = parent.getContext();
        FrameLayout root = new FrameLayout(c);
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{lighten(color, 0.18f), color, darken(color, 0.25f)});
        base.setCornerRadius(dp(c, 28));
        root.setBackground(base);
        root.setClipToOutline(true);
        root.setElevation(dp(c, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 16);
        root.setLayoutParams(lp);

        View blobs = new Blobs(c, color);
        if (Build.VERSION.SDK_INT >= 31) blobs.setRenderEffect(RenderEffect.createBlurEffect(dp(c, 18), dp(c, 18), Shader.TileMode.DECAL));
        root.addView(blobs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(c, 20);
        panel.setPadding(pad, pad, pad, pad);
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x40FFFFFF, 0x1AFFFFFF});
        glass.setCornerRadius(dp(c, 22));
        glass.setStroke(dp(c, 1), 0x70FFFFFF);
        panel.setBackground(glass);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = dp(c, 12);
        plp.setMargins(m, m, m, m);
        root.addView(panel, plp);

        text(panel, emoji, 44, false, Color.WHITE);
        TextView t = text(panel, title, 25, true, Color.WHITE);
        t.setPadding(0, dp(c, 8), 0, dp(c, 2));
        text(panel, subtitle, 17, false, 0xF0FFFFFF);
        parent.addView(root);
        return new Glass(root, panel);
    }

    /** Soft light blobs behind the glass (blurred on Android 12+). */
    private static final class Blobs extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        Blobs(Context c, int color) { super(c); this.color = color; }
        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            blob(cv, w * 0.88f, h * 0.18f, h * 0.75f, 0x88FFFFFF);
            blob(cv, w * 0.10f, h * 0.95f, h * 0.70f, (lighten(color, 0.45f) & 0x00FFFFFF) | 0xAA000000);
            blob(cv, w * 0.55f, h * 0.55f, h * 0.45f, 0x33FFFFFF);
        }
        private void blob(Canvas cv, float x, float y, float r, int col) {
            p.setShader(new RadialGradient(x, y, Math.max(r, 1), col, col & 0x00FFFFFF, Shader.TileMode.CLAMP));
            cv.drawCircle(x, y, r, p);
        }
    }

    static int lighten(int c, float f) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        return Color.rgb(r + Math.round((255 - r) * f), g + Math.round((255 - g) * f), b + Math.round((255 - b) * f));
    }

    static int darken(int c, float f) {
        return Color.rgb(Math.round(Color.red(c) * (1 - f)), Math.round(Color.green(c) * (1 - f)), Math.round(Color.blue(c) * (1 - f)));
    }

    // ---------- misc ----------

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }

    /** Toast from any thread (background jobs, receivers). */
    static void toastFromAnyThread(Context c, final String s) {
        final Context app = c.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() { Toast.makeText(app, s, Toast.LENGTH_LONG).show(); }
        });
    }

    static void copy(Context c, String text) {
        c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Pursuit Guard", text));
        toast(c, L.t(c, "Copy হয়েছে", "Copied"));
    }
}
