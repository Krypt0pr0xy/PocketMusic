package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Titelliste mit Mehrfachauswahl: lange drücken wählt aus, die Kopfzeile zeigt dann die Aktionen. */
final class TrackList {
    interface Open { void at(int i); }

    private final BaseActivity a;
    private final RowAdapter<Track> adapter;
    private final Playlists.Playlist playlist;
    private final Set<Track> selected = new LinkedHashSet<>();
    private LinearLayout tools;
    private TextView count;

    /** playlist: null, wenn die Liste keine Playlist ist */
    TrackList(BaseActivity a, ListView list, RowAdapter<Track> adapter, Playlists.Playlist playlist, Open open) {
        this.a = a;
        this.adapter = adapter;
        this.playlist = playlist;
        adapter.selected = selected;
        adapter.more = t -> actions(java.util.Collections.singletonList(t));
        list.setAdapter(adapter);
        final int head = list.getHeaderViewsCount(); // Kopf der Playlist-Seite zählt mit
        list.setOnItemClickListener((p, v, n, id) -> {
            int i = n - head;
            if (i < 0 || i >= adapter.items.size()) return;
            if (selected.isEmpty()) open.at(i);
            else toggle(adapter.items.get(i));
        });
        list.setOnItemLongClickListener((p, v, n, id) -> {
            int i = n - head;
            if (i >= 0 && i < adapter.items.size()) toggle(adapter.items.get(i));
            return true;
        });
    }

    /** Spielt die Liste ab dem angetippten Titel. Läuft er schon, geht nur die große Ansicht auf. */
    static Open player(BaseActivity a, RowAdapter<Track> adapter) {
        return i -> {
            if (!adapter.items.get(i).equals(Player.get().current())) Player.get().playList(adapter.items, i);
            else if (!Player.get().isPlaying()) Player.get().toggle();
            NowPlayingActivity.open(a);
        };
    }

    void set(List<Track> l) {
        adapter.set(l);
        if (selected.retainAll(l)) show();
    }

    private void toggle(Track t) {
        if (!selected.remove(t)) selected.add(t);
        show();
    }

    private void clear() {
        selected.clear();
        show();
    }

    private void show() {
        adapter.notifyDataSetChanged();
        boolean on = !selected.isEmpty();
        if (on && tools == null) build();
        if (tools != null) tools.setVisibility(on ? View.VISIBLE : View.GONE);
        a.bar.setVisibility(on ? View.GONE : View.VISIBLE);
        a.onBack = on ? this::clear : null;
        if (!on) return;
        count.setText(String.valueOf(selected.size()));
        count.setContentDescription(selected.size() + " ausgewählt");
    }

    private void build() {
        int p = Ui.dp(a, 4), size = Ui.dp(a, 48);
        tools = new LinearLayout(a);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setBackgroundColor(Ui.HEADER);
        tools.setPadding(p, p, p, p);
        tools.addView(Ui.iconButton(a, R.drawable.ic_close, "Auswahl beenden", Ui.ON_HEADER, v -> clear()), size, size);
        count = Ui.oneLine(Ui.heading(Ui.text(a, "", 18, Ui.ON_HEADER)));
        count.setPadding(p, 0, p, 0);
        tools.addView(count, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        tools.addView(Ui.button(a, "Alle", false, v -> {
            selected.addAll(adapter.items);
            show();
        }), new LinearLayout.LayoutParams(Ui.WRAP, size));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.WRAP, size);
        l.leftMargin = l.rightMargin = p * 2;
        tools.addView(Ui.button(a, "Aktionen", true, v -> actions()), l);
        ((ViewGroup) a.bar.getParent()).addView(tools, 1);
    }

    private void actions() {
        final List<Track> l = new ArrayList<>();
        for (Track t : adapter.items) if (selected.contains(t)) l.add(t); // in der angezeigten Reihenfolge
        if (!l.isEmpty()) actions(l);
    }

    private void actions(final List<Track> l) {
        final Track one = l.size() == 1 ? l.get(0) : null;
        final List<String> names = new ArrayList<>();
        final List<Runnable> run = new ArrayList<>();
        if (!l.get(0).video) {
            names.add("Als Nächstes spielen");
            run.add(() -> queue(l, true));
            names.add("An die Warteschlange anhängen");
            run.add(() -> queue(l, false));
            names.add("Zu Playlist hinzufügen");
            run.add(() -> Dialogs.addToPlaylist(a, l, this::clear));
            if (one != null) {
                names.add("Ähnliche Lieder spielen");
                run.add(() -> {
                    Lists.playSimilar(a, one);
                    clear();
                });
            }
            names.add("Automatisch ordnen");
            run.add(() -> {
                SortActivity.open(a, l);
                clear();
            });
            if (one != null) {
                names.add("Angaben und Cover bearbeiten");
                run.add(() -> {
                    a.startActivity(new Intent(a, EditActivity.class).putExtra("id", one.id));
                    clear();
                });
            }
        }
        if (playlist != null) {
            if (one != null) {
                names.add("Nach oben");
                run.add(() -> move(one, -1));
                names.add("Nach unten");
                run.add(() -> move(one, 1));
            }
            names.add("Aus der Playlist entfernen");
            run.add(() -> {
                for (Track t : l) Playlists.get().remove(playlist, t.rel);
                clear();
                a.onLibraryChanged();
            });
        }
        names.add("Teilen");
        run.add(() -> {
            Share.tracks(a, l);
            clear();
        });
        names.add("Löschen");
        run.add(() -> Dialogs.delete(a, l, this::clear));
        new AlertDialog.Builder(a).setTitle(one != null ? one.display() : l.size() + " Dateien")
                .setItems(names.toArray(new String[0]), (d, i) -> run.get(i).run()).show();
    }

    private void queue(List<Track> l, boolean next) {
        boolean idle = Player.get().current() == null;
        Player.get().enqueue(l, next);
        if (!idle) Ui.toast(a, next ? "Kommt als Nächstes." : "Zur Warteschlange hinzugefügt.");
        clear();
    }

    private void move(Track t, int by) {
        Playlists.get().move(playlist, t.rel, by);
        a.onLibraryChanged();
    }
}
