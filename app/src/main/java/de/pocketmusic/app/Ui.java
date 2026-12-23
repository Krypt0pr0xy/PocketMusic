package de.pocketmusic.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Farben und kleine Bausteine für die Oberfläche. */
final class Ui {
    /** Farben des Themes der sichtbaren Oberfläche, gesetzt von {@link #use} */
    static int BG, SURFACE, SURFACE_PRESSED, LINE, ACCENT, ACCENT_PRESSED, ON_ACCENT, TEXT, MUTED;
    private static int radius;
    private static Typeface head = Typeface.DEFAULT_BOLD;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Callback<T> { void run(T value); }

    private Ui() {}

    static void use(Theme t) {
        BG = t.bg;
        SURFACE = t.card;
        SURFACE_PRESSED = t.pressed;
        LINE = t.line;
        ACCENT = t.accent;
        ACCENT_PRESSED = mix(t.accent, t.onAccent);
        ON_ACCENT = t.onAccent;
        TEXT = t.text;
        MUTED = t.dim;
        radius = t.radius;
        head = Typeface.create(t.font, Typeface.BOLD);
    }

    /** a mit 20 % b */
    private static int mix(int a, int b) {
        return Color.rgb((Color.red(a) * 4 + Color.red(b)) / 5, (Color.green(a) * 4 + Color.green(b)) / 5,
                (Color.blue(a) * 4 + Color.blue(b)) / 5);
    }

    /** Überschrift in der Schrift des Themes */
    static TextView heading(TextView t) {
        t.setTypeface(head);
        return t;
    }

    static SeekBar seekBar(Context c) {
        SeekBar s = new SeekBar(c);
        s.setProgressTintList(ColorStateList.valueOf(ACCENT));
        s.setThumbTintList(ColorStateList.valueOf(ACCENT));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(MUTED));
        return s;
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        g.setStroke(dp(c, 1), color == SURFACE || color == SURFACE_PRESSED ? LINE : color);
        return g;
    }

    static Drawable box(Context c, int color, int pressed) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(c, pressed));
        s.addState(new int[]{android.R.attr.state_focused}, round(c, pressed));
        s.addState(new int[]{}, round(c, color));
        return s;
    }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    static TextView oneLine(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static TextView bold(TextView t) {
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Button button(Context c, CharSequence s, boolean accent, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        style(b, accent);
        b.setMinimumHeight(dp(c, 56));
        int p = dp(c, 8);
        b.setPadding(p, p, p, p);
        b.setOnClickListener(l);
        return b;
    }

    static void style(Button b, boolean accent) {
        Context c = b.getContext();
        if (b.getTag() != null && b.getTag().equals(accent)) return;
        b.setTag(accent);
        b.setBackground(accent ? box(c, ACCENT, ACCENT_PRESSED) : box(c, SURFACE, SURFACE_PRESSED));
        b.setTextColor(accent ? ON_ACCENT : TEXT);
    }

    static EditText edit(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setBackground(round(c, SURFACE));
        e.setMinimumHeight(dp(c, 48));
        int p = dp(c, 12);
        e.setPadding(p, p, p, p);
        return e;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** Zeile mit gleich breiten Elementen. */
    static LinearLayout row(Context c, View... children) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < children.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
            if (i > 0) p.leftMargin = dp(c, 8);
            l.addView(children[i], p);
        }
        return l;
    }

    static ListView list(Context c) {
        ListView l = new ListView(c);
        l.setDivider(new ColorDrawable(LINE));
        l.setDividerHeight(1);
        l.setCacheColorHint(0);
        l.setFastScrollEnabled(true);
        return l;
    }

    static void toast(final Context c, final String s) {
        MAIN.post(() -> Toast.makeText(c.getApplicationContext(), s, Toast.LENGTH_LONG).show());
    }

    static String time(int s) {
        s = Math.max(0, s);
        int h = s / 3600, m = s / 60 % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s % 60) : String.format(Locale.US, "%d:%02d", m, s % 60);
    }

    static String size(long b) {
        return b >= 1000000000L ? String.format(Locale.GERMANY, "%.1f GB", b / 1e9) : String.format(Locale.GERMANY, "%.0f MB", b / 1e6);
    }

    /** Führt etwas im Hauptthread aus und wartet auf das Ergebnis. */
    @SuppressWarnings("unchecked")
    static <T> T onMain(final Callable<T> c) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) return c.call();
        final Object[] result = new Object[1];
        final Exception[] error = new Exception[1];
        final CountDownLatch done = new CountDownLatch(1);
        MAIN.post(() -> {
            try {
                result[0] = c.call();
            } catch (Exception e) {
                error[0] = e;
            }
            done.countDown();
        });
        if (!done.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Hauptthread antwortet nicht");
        if (error[0] != null) throw error[0];
        return (T) result[0];
    }
}
