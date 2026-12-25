package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Lieder automatisch nach Interpret und Album ordnen: zeigt vorher, was geschieht. */
public final class SortActivity extends BaseActivity {
    private static final String[] FOLDERS = {"Interpret", "Interpret + Album", "So lassen"}, ALBUMS = {"Original", "Eines je Interpret", "So lassen"};
    private SharedPreferences prefs;
    private RowAdapter<Sorter.Group> adapter;
    private TextView info, state;
    private Button go, undo;
    private View options, list;
    /** Nur diese Lieder, null = alle */
    private Set<String> only;
    private boolean planned, was;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            show();
            Ui.MAIN.postDelayed(this, 500);
        }
    };

    static void open(BaseActivity a, List<Track> l) {
        ArrayList<String> ids = new ArrayList<>();
        for (Track t : l) ids.add(t.id);
        a.startActivity(new Intent(a, SortActivity.class).putExtra("ids", ids));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Sorter.prefs(this);
        ArrayList<String> ids = getIntent().getStringArrayListExtra("ids");
        if (ids != null) only = new HashSet<>(ids);
        screen("Lieder sortieren");
        root.setClipChildren(true);
        state = add(Ui.text(this, "", 16, Ui.TEXT));
        LinearLayout head = Ui.column(this);
        options = head;
        head.addView(Ui.text(this, "Fasst alle Lieder eines Interpreten zusammen, auch wenn sie verschieden angeschrieben sind, und räumt die Titel auf.", 14, Ui.MUTED));
        chips(head, "Dateien in Ordner legen", FOLDERS, "folders");
        chips(head, "Alben", ALBUMS, "albums");
        head.addView(Ui.toggle(this, "Alben und Cover aus dem Internet", online(), on -> {
            prefs.edit().putBoolean("online", on).apply();
            planned = false;
            show();
        }));
        head.addView(Ui.text(this, "Fragt dafür Interpret und Titel bei Apple an.", 13, Ui.MUTED));
        head.addView(Ui.toggle(this, "Neue Lieder automatisch sortieren", prefs.getBoolean("auto", false), on -> prefs.edit().putBoolean("auto", on)
                .putLong("since", System.currentTimeMillis()).apply()));
        info = Ui.text(this, "", 14, Ui.MUTED);
        info.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 8));
        head.addView(info);
        ListView l = fill(Ui.list(this));
        list = l;
        l.addHeaderView(head, null, false);
        l.setFastScrollEnabled(false);
        adapter = new RowAdapter<Sorter.Group>(this, RowAdapter.ROUND) {
            @Override
            void bind(Sorter.Group g, Holder h) {
                Track t = g.items.get(0).track;
                h.title.setText(g.name.isEmpty() ? "Nicht erkannt" : g.name);
                Set<String> names = new java.util.LinkedHashSet<>();
                for (Sorter.Item i : g.items) names.add(i.title);
                h.sub.setText((g.items.size() == 1 ? "1 Lied" : g.items.size() + " Lieder") + "  ·  " + android.text.TextUtils.join(", ", names));
                Art.show(h.image, t, g.name, R.drawable.ic_person, false);
                h.icon(g.on ? R.drawable.ic_check : R.drawable.ic_add, g.on ? "Ausgewählt" : "Nicht ausgewählt", g.on ? Ui.ACCENT : Ui.MUTED);
                h.title.setAlpha(g.on ? 1 : 0.6f);
            }
        };
        adapter.more = this::toggle;
        l.setAdapter(adapter);
        l.setOnItemClickListener((p, v, i, id) -> {
            Object o = p.getItemAtPosition(i);
            if (o != null) details((Sorter.Group) o);
        });
        undo = add(Ui.button(this, "Letztes Sortieren rückgängig machen", false, v -> Dialogs.confirm(this,
                "Namen und Ordner vom letzten Sortieren zurücksetzen?", "Zurücksetzen", () -> {
                    Sorter.undo(this);
                    show();
                })));
        go = add(Ui.button(this, "", true, v -> {
            if (Sorter.busy()) Sorter.stop();
            else if (adapter.items.isEmpty()) covers();
            else start();
        }));
    }

    private boolean online() { return prefs.getBoolean("online", true); }

    private void chips(LinearLayout head, String title, String[] names, final String key) {
        head.addView(Ui.section(this, title));
        final Button[] b = new Button[names.length];
        for (int i = 0; i < b.length; i++) {
            final int n = i;
            b[i] = Ui.chip(this, names[i], i == prefs.getInt(key, 0), v -> {
                prefs.edit().putInt(key, n).apply();
                for (int k = 0; k < b.length; k++) Ui.chip(b[k], k == n);
                planned = false;
                show();
            });
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.leftMargin = p.rightMargin = -Ui.dp(this, 16);
        head.addView(Ui.strip(this, 8, b), p);
        head.setClipChildren(false);
    }

    private void toggle(Sorter.Group g) {
        if (g.name.isEmpty()) {
            details(g);
            return;
        }
        g.on = !g.on;
        show();
    }

    /** Was wird aus welchem Titel? Der Name lässt sich hier auch ändern. */
    private void details(final Sorter.Group g) {
        StringBuilder b = new StringBuilder();
        for (Sorter.Item i : g.items) {
            if (b.length() > 0) b.append("\n\n");
            b.append(i.title);
            String old = (i.track.artist.isEmpty() ? "" : i.track.artist + ": ") + i.track.display();
            if (!i.title.equals(i.track.display()) || !g.name.equals(i.track.artist)) b.append("\nbisher  ").append(old);
        }
        new AlertDialog.Builder(this).setTitle(g.name.isEmpty() ? "Nicht erkannt" : g.name).setMessage(b)
                .setPositiveButton("OK", null)
                .setNeutralButton("Interpret ändern", (d, w) -> Dialogs.input(this, "Interpret", g.name, name -> {
                    g.name = Library.clean(name);
                    g.on = !g.name.isEmpty();
                    for (Sorter.Item i : g.items) i.artist = g.name;
                    show();
                })).show();
    }

    private void start() {
        Sorter.start(this, new ArrayList<>(adapter.items), prefs.getInt("folders", 0), prefs.getInt("albums", 0), online(), false);
        show();
    }

    /** Alles ist sortiert: nur noch fehlende Cover und Stile holen */
    private void covers() {
        Sorter.start(this, Sorter.plan(Library.get().songs()), Sorter.F_KEEP, Sorter.A_KEEP, true, false);
        show();
    }

    private void plan() {
        List<Track> all = Library.get().songs();
        List<Sorter.Group> l = Sorter.plan(all); // Schreibweisen aus der ganzen Sammlung
        int folders = prefs.getInt("folders", 0), albums = prefs.getInt("albums", 0);
        for (java.util.Iterator<Sorter.Group> g = l.iterator(); g.hasNext(); ) {
            Sorter.Group x = g.next();
            for (java.util.Iterator<Sorter.Item> i = x.items.iterator(); i.hasNext(); ) {
                Sorter.Item s = i.next();
                if ((only != null && !only.contains(s.track.id)) || !Sorter.open(s, folders, albums, online())) i.remove();
            }
            if (x.items.isEmpty()) g.remove();
        }
        planned = true;
        adapter.set(l);
    }

    private void show() {
        boolean busy = Sorter.busy();
        if (was && !busy) planned = false;
        was = busy;
        options.setVisibility(busy ? View.GONE : View.VISIBLE);
        list.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
        state.setText(Sorter.state());
        state.setVisibility(Sorter.state().isEmpty() ? View.GONE : View.VISIBLE);
        if (!busy && !planned) {
            only = Sorter.state().isEmpty() ? only : null; // nach dem Umziehen gelten neue Kennungen
            plan();
        }
        int songs = 0, artists = 0;
        for (Sorter.Group g : adapter.items) if (g.on) {
            artists++;
            songs += g.items.size();
        }
        info.setText(adapter.items.isEmpty() ? Library.get().songs().isEmpty() ? "Noch keine Musik vorhanden." : "Alles ist sortiert." : "Antippen zeigt die Lieder, der Haken wählt ab.");
        go.setText(busy ? "Anhalten" : songs == 0 ? "Nichts zu sortieren" : songs + (songs == 1 ? " Lied" : " Lieder") + " von " + artists + (artists == 1 ? " Interpret" : " Interpreten") + " sortieren");
        boolean covers = !busy && adapter.items.isEmpty() && online() && !Library.get().songs().isEmpty();
        if (covers) go.setText("Fehlende Cover suchen");
        go.setEnabled(busy || songs > 0 || covers);
        Ui.style(go, !busy);
        undo.setVisibility(Sorter.canUndo(this) ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    @Override
    public void onLibraryChanged() {
        if (Sorter.busy()) return;
        // Neue Angaben gelesen: neu aufteilen, solange nichts von Hand gewählt ist
        for (Sorter.Group g : adapter.items) if (g.on == g.name.isEmpty()) return;
        planned = false;
        show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        tick.run();
    }

    @Override
    protected void onPause() {
        Ui.MAIN.removeCallbacks(tick);
        super.onPause();
    }
}
