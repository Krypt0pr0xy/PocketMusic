package de.pocketmusic.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Jahresrückblick: Hörzeit, meistgehörte Lieder und Interpreten */
public final class RecapActivity extends BaseActivity {
    private static final int TOP = 5;
    private int year;
    private LinearLayout card;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        List<Integer> years = Stats.years();
        year = getIntent().getIntExtra("year", years.isEmpty() ? Stats.year() : years.get(0));
        scrollScreen("Dein Musikjahr");
        if (years.size() > 1) {
            Button[] chips = new Button[years.size()];
            for (int i = 0; i < chips.length; i++) {
                final int y = years.get(i);
                chips[i] = Ui.chip(this, String.valueOf(y), y == year, v -> {
                    getIntent().putExtra("year", y);
                    recreate();
                });
            }
            wide(Ui.strip(this, 8, chips));
        }
        final List<Track> songs = songs(year);
        if (songs.isEmpty()) {
            add(Ui.text(this, "Noch nichts gehört. Sobald du Musik hörst, entsteht hier dein Rückblick.", 16, Ui.TEXT));
            return;
        }
        card = Ui.column(this);
        int p = Ui.dp(this, 20);
        card.setPadding(p, p, p, p);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{Ui.mix(Ui.BG, Ui.ACCENT, 0.55f), Ui.mix(Ui.BG, Ui.ACCENT, 0.12f)});
        g.setCornerRadius(Ui.radius(this));
        card.setBackground(g);
        TextView t = Ui.heading(Ui.text(this, String.valueOf(year), 44, Ui.TEXT));
        card.addView(t);
        int plays = 0;
        for (Track s : songs) plays += Stats.count(year, s.rel);
        List<String> artists = artists(songs, year);
        card.addView(Ui.text(this, String.format(Locale.GERMANY, "%,d Minuten gehört", minutes(songs, year)), 20, Ui.TEXT));
        card.addView(Ui.text(this, plays + "× abgespielt, " + songs.size() + (songs.size() == 1 ? " Lied" : " verschiedene Lieder") + (artists.isEmpty() ? "" : ", " + artists.size() + (artists.size() == 1 ? " Interpret" : " Interpreten")), 14, Ui.mix(Ui.MUTED, Ui.TEXT, 0.6f)));
        head("Deine Lieder");
        for (int i = 0; i < Math.min(TOP, songs.size()); i++) {
            Track s = songs.get(i);
            row(i + 1, s, false, s.display(), (s.artist.isEmpty() ? "" : s.artist + "  ·  ") + Stats.count(year, s.rel) + "×");
        }
        if (!artists.isEmpty()) head("Deine Interpreten");
        Map<String, Track> samples = Lists.samples("artist");
        for (int i = 0; i < Math.min(TOP, artists.size()); i++) {
            int n = 0;
            for (Track s : songs) if (s.artist.equals(artists.get(i))) n += Stats.count(year, s.rel);
            row(i + 1, samples.get("artist:" + artists.get(i)), true, artists.get(i), n + "× gehört");
        }
        TextView by = Ui.text(this, "PocketMusic", 12, Ui.mix(Ui.MUTED, Ui.TEXT, 0.6f));
        by.setGravity(Gravity.RIGHT);
        by.setPadding(0, p / 2, 0, 0);
        card.addView(by);
        add(card);
        add(Ui.row(this, Ui.button(this, "Teilen", true, v -> share()), Ui.button(this, "Abspielen", false, v -> {
            Player.get().playList(songs.size() > 50 ? new ArrayList<>(songs.subList(0, 50)) : songs, 0);
            NowPlayingActivity.open(this);
        })));
        add(Ui.text(this, "Gezählt wird nur auf diesem Handy.", 13, Ui.MUTED));
    }

    static List<Track> songs(final int year) {
        List<Track> l = new ArrayList<>();
        for (Track t : Library.get().songs()) if (Stats.count(year, t.rel) > 0) l.add(t);
        Collections.sort(l, (a, b) -> Stats.count(year, b.rel) - Stats.count(year, a.rel));
        return l;
    }

    static List<String> artists(List<Track> songs, int year) {
        final Map<String, Integer> n = new HashMap<>();
        for (Track t : songs) if (!t.artist.isEmpty()) n.put(t.artist, (n.containsKey(t.artist) ? n.get(t.artist) : 0) + Stats.count(year, t.rel));
        List<String> l = new ArrayList<>(n.keySet());
        Collections.sort(l, (a, b) -> n.get(a).equals(n.get(b)) ? a.compareToIgnoreCase(b) : n.get(b) - n.get(a));
        return l;
    }

    /** Gemessene Hörzeit; für die Zeit vor der Messung aus Anzahl und Länge geschätzt */
    static int minutes(List<Track> songs, int year) {
        long measured = 0, counted = 0;
        for (int m = 0; m < 12; m++) measured += Stats.seconds(year, m);
        for (Track t : songs) counted += (long) Stats.count(year, t.rel) * t.dur;
        return (int) (Math.max(measured, counted) / 60);
    }

    private void head(String s) {
        TextView t = Ui.section(this, s);
        t.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 4));
        card.addView(t);
    }

    private void row(int n, Track cover, boolean round, String title, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int s = Ui.dp(this, 48), p = Ui.dp(this, 6);
        r.setPadding(0, p, 0, p);
        TextView no = Ui.text(this, String.valueOf(n), 18, Ui.TEXT);
        no.setTypeface(Typeface.DEFAULT_BOLD);
        r.addView(no, Ui.dp(this, 26), Ui.WRAP);
        ImageView i = Art.view(this, round);
        Art.show(i, cover, title, round ? R.drawable.ic_person : R.drawable.ic_note, false);
        r.addView(i, s, s);
        LinearLayout c = Ui.column(this);
        c.setPadding(p * 2, 0, 0, 0);
        c.addView(Ui.oneLine(Ui.plain(Ui.text(this, title, 16, Ui.TEXT))));
        c.addView(Ui.oneLine(Ui.plain(Ui.text(this, sub, 13, Ui.mix(Ui.MUTED, Ui.TEXT, 0.6f)))));
        r.addView(c, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        card.addView(r);
    }

    static Bitmap picture(View v, int back) {
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(back);
        v.draw(c);
        return b;
    }

    private void share() {
        try {
            Share.image(this, picture(card, Ui.BG), "Musikjahr " + year);
        } catch (IOException | RuntimeException e) {
            Ui.toast(this, "Das Bild lässt sich nicht erstellen.");
        }
    }
}
