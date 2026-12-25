package de.pocketmusic.app;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;

/** Anzeige, wie viel Speicher frei ist und was ihn belegt. Zeigt den Speicher, auf dem die Musik liegt. */
final class Storage {
    private static final String[] NAMES = {"Musik", "Podcasts", "Videos", "Anderes"};
    private static final long LOW = 500L * 1000 * 1000;
    final LinearLayout view;
    private final Context c;
    private final TextView head, legend;
    private final LinearLayout line;
    private long[] shown;

    /** card: als Karte mit Fläche dahinter */
    Storage(Context c, boolean card) {
        this.c = c;
        int p = Ui.dp(c, 16);
        view = Ui.column(c);
        if (card) {
            view.setPadding(p, p * 3 / 4, p, p * 3 / 4);
            view.setBackground(Ui.round(c, Ui.SURFACE));
        }
        view.addView(head = Ui.heading(Ui.text(c, "", 15, Ui.TEXT)));
        line = new LinearLayout(c);
        line.setBackground(Ui.round(c, Ui.SURFACE_PRESSED));
        line.setClipToOutline(true);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(c, 8));
        l.topMargin = l.bottomMargin = p / 2;
        view.addView(line, l);
        view.addView(legend = Ui.plain(Ui.text(c, "", 13, Ui.MUTED)));
        update();
    }

    private static int[] colors() { return new int[]{Ui.ACCENT, Ui.mix(Ui.ACCENT, 0xFFE0A030, 0.75f), Ui.mix(Ui.ACCENT, 0xFFB050D0, 0.75f), Ui.MUTED}; }

    /** Belegt durch Musik, Podcasts, Videos, Anderes; dann frei und gesamt */
    static long[] usage() {
        Library lib = Library.get();
        long[] n = new long[6];
        for (Library.Track t : lib.list(false)) n[Library.isPodcast(t) ? 1 : 0] += t.size;
        for (Library.Track t : lib.list(true)) n[2] += t.size;
        n[4] = lib.free();
        n[5] = lib.root().getTotalSpace();
        n[3] = Math.max(0, n[5] - n[4] - n[0] - n[1] - n[2]);
        return n;
    }

    void update() {
        long[] n = usage();
        if (Arrays.equals(n, shown)) return;
        shown = n;
        boolean low = n[4] < LOW;
        head.setText((low ? "Speicher fast voll: " : "") + Ui.size(n[4]) + " frei von " + Ui.size(n[5]) + (Library.get().removable() ? " (microSD)" : ""));
        head.setTextColor(low ? Theme.current(c).bad : Ui.TEXT);
        line.removeAllViews();
        SpannableStringBuilder b = new SpannableStringBuilder();
        int[] colors = colors();
        float rest = 1;
        for (int i = 0; i < NAMES.length; i++) {
            if (n[i] == 0 || n[5] == 0) continue;
            float part = Math.min(rest, Math.max(0.01f, n[i] / (float) n[5])); // auch Kleines bleibt sichtbar
            rest -= part;
            View v = new View(c);
            v.setBackgroundColor(colors[i]);
            line.addView(v, new LinearLayout.LayoutParams(0, Ui.MATCH, part));
            if (b.length() > 0) b.append("   ");
            int at = b.length();
            b.append("● ");
            b.setSpan(new ForegroundColorSpan(colors[i]), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.append(NAMES[i]).append(' ').append(Ui.size(n[i]).replace(' ', ' '));
        }
        line.addView(new View(c), new LinearLayout.LayoutParams(0, Ui.MATCH, Math.max(0, rest)));
        legend.setText(b);
    }
}
