package de.pocketmusic.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Farben und kleine Bausteine für die Oberfläche. */
final class Ui {
    /** Farben des Themes der sichtbaren Oberfläche, gesetzt von {@link #use} */
    static int BG, SURFACE, SURFACE_PRESSED, LINE, ACCENT, TEXT, MUTED, HEADER, ON_HEADER;
    private static int fill, onFill, btn, onBtn;
    private static boolean frame, plain, stripe;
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
        HEADER = t.header;
        ON_HEADER = t.onHeader;
        fill = t.fill;
        onFill = t.onFill;
        btn = t.btn;
        onBtn = t.onBtn;
        frame = t.name.equals("Terminal");   // Karten mit Rahmen
        plain = t.name.equals("Feuilleton"); // Listen ohne Karten, nur mit Linien
        stripe = t.name.equals("Kontrast");  // Listenkarten mit farbigem Streifen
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
        if (frame) g.setStroke(dp(c, 1), LINE);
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
        int back = accent ? fill : btn, front = accent ? onFill : onBtn;
        b.setBackground(box(c, back, mix(back, front)));
        b.setTextColor(front);
    }

    /** Auswahlknopf: gewählt mit einem Hauch Akzent, sonst nur ein Rahmen */
    static void chip(Button b, boolean on) {
        Context c = b.getContext();
        String tag = on ? "chip an" : "chip aus";
        if (tag.equals(b.getTag())) return;
        b.setTag(tag);
        GradientDrawable g = round(c, on ? mix(BG, ACCENT) : BG);
        g.setStroke(dp(c, 1), on ? ACCENT : LINE);
        b.setBackground(g);
        b.setTextColor(on ? TEXT : MUTED);
        b.setSelected(on);
    }

    static Button chip(Context c, String s, boolean on, View.OnClickListener l) {
        Button b = button(c, s, false, l);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setMinimumHeight(dp(c, 48));
        b.setSingleLine(true);
        chip(b, on);
        return b;
    }

    static Drawable icon(Context c, int res, int color) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }

    /** Symbol ohne Hintergrund, für die Kopfzeile */
    static ImageButton iconButton(Context c, int res, String label, int color, View.OnClickListener l) {
        ImageButton b = new ImageButton(c);
        b.setImageDrawable(icon(c, res, color));
        b.setContentDescription(label);
        TypedValue v = new TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, v, true);
        b.setBackgroundResource(v.resourceId);
        b.setOnClickListener(l);
        return b;
    }

    /** Runder Knopf mit Symbol */
    static ImageButton roundButton(Context c, int res, String label, boolean accent, View.OnClickListener l) {
        int back = accent ? fill : btn, front = accent ? onFill : onBtn;
        ImageButton b = iconButton(c, res, label, front, l);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, oval(mix(back, front)));
        s.addState(new int[]{android.R.attr.state_focused}, oval(mix(back, front)));
        s.addState(new int[]{}, oval(back));
        b.setBackground(s);
        return b;
    }

    /** Abspielen oder Pause */
    static void playing(ImageButton b, boolean on) {
        b.setImageDrawable(icon(b.getContext(), on ? R.drawable.ic_pause : R.drawable.ic_play, onFill));
        b.setContentDescription(on ? "Pause" : "Abspielen");
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    /** Hintergrund einer Listenzeile, null = keine Karte */
    static Drawable rowCard(Context c, boolean selected) {
        if (selected) {
            GradientDrawable g = round(c, mix(BG, ACCENT));
            g.setStroke(dp(c, 1), ACCENT);
            return g;
        }
        if (plain) return null;
        if (!stripe) return round(c, SURFACE);
        LayerDrawable d = new LayerDrawable(new Drawable[]{round(c, ACCENT), round(c, SURFACE)});
        d.setLayerInset(1, dp(c, 4), 0, 0, 0);
        return d;
    }

    static Switch toggle(Context c, String s, boolean on, Callback<Boolean> changed) {
        Switch w = new Switch(c);
        w.setText(s);
        w.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        w.setTextColor(TEXT);
        w.setMinimumHeight(dp(c, 48));
        w.setChecked(on);
        w.setOnCheckedChangeListener((x, v) -> changed.run(v));
        return w;
    }

    static void hideKeyboard(View v) {
        ((InputMethodManager) v.getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    /** Überschrift eines Abschnitts */
    static TextView section(Context c, String s) {
        TextView t = heading(text(c, s, 15, ACCENT));
        t.setPadding(0, dp(c, 8), 0, 0);
        return t;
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
        l.setDivider(new ColorDrawable(plain ? LINE : Color.TRANSPARENT));
        l.setDividerHeight(plain ? 1 : dp(c, 8));
        l.setDrawSelectorOnTop(true);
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
