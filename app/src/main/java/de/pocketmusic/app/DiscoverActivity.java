package de.pocketmusic.app;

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
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** „Für dich“: Lieder und Sender nach gewählten Stilen, Herzen und Gehörtem, darunter alle Stile. */
public final class DiscoverActivity extends BaseActivity {
    private static final int CARDS = 15;
    private static List<Discover.Shelf> loaded;
    private static String loadedFor = "";
    private static int round;
    private LinearLayout shelves, tiles;
    private Button play;
    private TextView info;
    private int request;

    @Override protected int tab() { return SEARCH; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scrollScreen("Für dich");
        action(R.drawable.ic_repeat, "Neue Vorschläge", v -> {
            round++;
            loaded = null;
            refresh();
        });
        action(R.drawable.ic_favorite, "Deine Online-Favoriten", v -> StyleActivity.likes(this));
        info = add(Ui.text(this, "", 15, Ui.MUTED));
        play = add(Ui.button(this, "Online-Mix abspielen", true, v -> play(loaded.get(0).items, 0)));
        shelves = Ui.column(this);
        shelves.setClipChildren(false);
        root.addView(shelves);
        root.addView(Ui.section(this, "Alle Stile"));
        add(Ui.button(this, "Lieblingsstile wählen", false, v -> choose(this, this::refresh)));
        tiles = Ui.column(this);
        root.addView(tiles);
        onTurn(this::tiles);
        TextView about = add(Ui.text(this, "Die Lieder kommen von Audius, wo Künstler selbst veröffentlichen, die Sender von radio-browser.info. Dafür ist Internet nötig. "
                + "Was du magst, bleibt auf dem Handy; abgefragt werden nur Stile und Künstler.", 13, Ui.MUTED));
        about.setPadding(0, Ui.dp(this, 16), 0, 0);
    }

    /** Auswahl der Lieblingsstile */
    static void choose(BaseActivity a, Runnable done) {
        final String[] names = new String[Discover.STYLES.length];
        final boolean[] on = new boolean[names.length];
        final Set<String> chosen = Discover.chosen();
        for (int i = 0; i < names.length; i++) on[i] = chosen.contains(names[i] = Discover.STYLES[i].name);
        new android.app.AlertDialog.Builder(a).setTitle("Was hörst du gern?").setMultiChoiceItems(names, on, (d, i, c) -> on[i] = c)
                .setPositiveButton("Fertig", (d, w) -> {
                    Set<String> s = new HashSet<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) s.add(names[i]);
                    Discover.choose(s);
                    done.run();
                }).setNegativeButton("Abbrechen", null).show();
    }

    private void tiles() {
        tiles.removeAllViews();
        int n = flat() ? 4 : 2, gap = Ui.dp(this, 8);
        for (int i = 0; i < Discover.STYLES.length; i += n) {
            View[] v = new View[n];
            for (int k = 0; k < n; k++) v[k] = i + k < Discover.STYLES.length ? tile(Discover.STYLES[i + k]) : new View(this);
            LinearLayout row = Ui.row(this, v);
            for (View x : v) x.getLayoutParams().height = Ui.MATCH;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 56));
            p.bottomMargin = gap;
            tiles.addView(row, p);
        }
    }

    private View tile(final Discover.Style s) {
        TextView t = Ui.oneLine(Ui.heading(Ui.text(this, s.name, 15, 0xFFFFFFFF)));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 8), 0);
        t.setBackground(Ui.ripple(Ui.round(this, Art.tile(s.name)), 0xFFFFFFFF));
        t.setOnClickListener(v -> StyleActivity.open(this, s));
        return t;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    /** Lädt neu, wenn sich die Stile geändert haben oder ein neuer Tag ist. */
    private void refresh() {
        final Discover.Plan plan = new Discover.Plan(round);
        final String key = new java.util.TreeSet<>(Discover.chosen()) + "/" + plan.blocked + "/" + Calendar.getInstance().get(Calendar.DAY_OF_YEAR) + "/" + round + "/" + plan.empty();
        final int mine = ++request;
        if (plan.empty()) {
            loaded = null;
            show("Wähle ein paar Stile, dann stellt PocketMusic dir hier Lieder und Sender zusammen. Mit jedem Herz und jedem gehörten Lied passt es besser.");
            return;
        }
        if (loaded != null && key.equals(loadedFor)) {
            show("");
            return;
        }
        loaded = null;
        show("Stellt Vorschläge zusammen …");
        new Thread(() -> {
            List<Discover.Shelf> l = null;
            try {
                l = Discover.load(plan);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("PocketMusic", "Vorschläge nicht geladen", e);
            }
            final List<Discover.Shelf> found = l;
            Ui.MAIN.post(() -> {
                if (mine != request || isDestroyed()) return;
                loaded = found;
                loadedFor = key;
                show(found == null ? "Nicht erreichbar. Besteht eine Internetverbindung?" : found.isEmpty() ? "Nichts gefunden. Wähle noch andere Stile." : "");
            });
        }, "discover").start();
    }

    private void show(String text) {
        info.setText(text);
        info.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        boolean mix = loaded != null && !loaded.isEmpty() && loaded.get(0).items.get(0).song;
        play.setVisibility(mix ? View.VISIBLE : View.GONE);
        shelves.removeAllViews();
        shelves.setContentDescription(loaded == null ? null : "geladen");
        if (loaded == null) return;
        for (final Discover.Shelf s : loaded) {
            List<View> cards = new ArrayList<>();
            for (int i = 0; i < Math.min(CARDS, s.items.size()); i++) {
                final int at = i;
                Track t = s.items.get(i);
                ImageView v = Art.view(this, false);
                Art.show(v, t, true);
                cards.add(card(v, t.display(), t.artist, 132, x -> play(s.items, at)));
            }
            shelf(shelves, s.title, s.style != null ? x -> StyleActivity.open(this, s.style) : s.artist != null ? x -> StyleActivity.artist(this, s.artist) : null, cards);
        }
    }

    private void play(List<Track> l, int at) {
        Player.get().playList(new ArrayList<>(l), at);
        NowPlayingActivity.open(this);
    }
}
