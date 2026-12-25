package de.pocketmusic.app;

import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Platz schaffen: doppelte Lieder, große Dateien und gehörte Podcast-Folgen */
public final class CleanActivity extends BaseActivity {
    private static final String[] NAMES = {"Doppelte", "Große Dateien", "Gehörte Folgen"};
    private static final int BIG_MAX = 100;
    private final Button[] tabs = new Button[NAMES.length];
    private final Set<Track> chosen = new LinkedHashSet<>();
    private final Map<Track, Track> keep = new HashMap<>();
    private Storage storage;
    private RowAdapter<Track> adapter;
    private TextView info;
    private Button go;
    private int tab;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Aufräumen");
        root.setClipChildren(true);
        storage = new Storage(this, true);
        add(storage.view);
        for (int i = 0; i < tabs.length; i++) {
            final int n = i;
            tabs[i] = Ui.chip(this, NAMES[i], i == 0, v -> {
                tab = n;
                load();
            });
        }
        add(Ui.strip(this, 8, tabs)).getChildAt(0).setPadding(0, 0, 0, 0);
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Track>(this, RowAdapter.COVER) {
            @Override
            void bind(Track t, Holder h) {
                h.title.setText(t.display());
                h.title.setTextColor(Ui.TEXT);
                String s = Ui.size(t.size);
                if (tab == 0) s = (keep.get(t) == null ? "Bleibt  ·  " : "Doppelt  ·  ") + s;
                if (!t.artist.isEmpty()) s += "  ·  " + t.artist;
                h.sub.setText(s + (tab == 0 ? "  ·  " + t.rel.substring(t.rel.indexOf('/') + 1) : ""));
                Art.show(h.image, t, false);
                boolean on = chosen.contains(t);
                h.icon(on ? R.drawable.ic_check : R.drawable.ic_add, on ? "Wird gelöscht" : "Zum Löschen wählen", on ? Ui.ACCENT : Ui.MUTED);
            }
        };
        adapter.more = this::toggle;
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> toggle(adapter.items.get(i)));
        go = add(Ui.button(this, "", true, v -> delete()));
    }

    private void toggle(Track t) {
        if (!chosen.remove(t)) chosen.add(t);
        show();
    }

    /** Dasselbe Lied: gleicher Interpret und Titel, höchstens drei Sekunden Unterschied. Das Beste steht vorne. */
    static List<List<Track>> duplicates(List<Track> all) {
        Map<String, List<Track>> m = new LinkedHashMap<>();
        for (Sorter.Group g : Sorter.plan(all)) {
            for (Sorter.Item i : g.items) {
                String k = Sorter.key(g.name) + "\n" + Sorter.key(i.title);
                List<Track> l = m.get(k);
                if (l == null) m.put(k, l = new ArrayList<>());
                l.add(i.track);
            }
        }
        List<List<Track>> out = new ArrayList<>();
        for (List<Track> l : m.values()) {
            Collections.sort(l, (a, b) -> a.dur != b.dur ? a.dur - b.dur : 0);
            List<Track> part = new ArrayList<>();
            for (Track t : l) {
                if (!part.isEmpty() && t.dur - part.get(0).dur > 3) {
                    if (part.size() > 1) out.add(part);
                    part = new ArrayList<>();
                }
                part.add(t);
            }
            if (part.size() > 1) out.add(part);
        }
        for (List<Track> l : out) Collections.sort(l, (a, b) -> Long.compare(b.size, a.size)); // größer = bessere Qualität
        return out;
    }

    private void load() {
        chosen.clear();
        keep.clear();
        List<Track> l = new ArrayList<>();
        if (tab == 0) {
            for (List<Track> same : duplicates(Library.get().songs())) {
                for (int i = 0; i < same.size(); i++) {
                    l.add(same.get(i));
                    if (i == 0) continue;
                    chosen.add(same.get(i));
                    keep.put(same.get(i), same.get(0));
                }
            }
        } else if (tab == 1) {
            l.addAll(Library.get().list(false));
            l.addAll(Library.get().list(true));
            Collections.sort(l, (a, b) -> Long.compare(b.size, a.size));
            if (l.size() > BIG_MAX) l = new ArrayList<>(l.subList(0, BIG_MAX));
        } else {
            for (Track t : Lists.tracks("podcasts")) if (Podcasts.heard(this, t)) l.add(t);
            chosen.addAll(l);
        }
        adapter.set(l);
        show();
    }

    private void show() {
        chosen.retainAll(adapter.items);
        for (int i = 0; i < tabs.length; i++) Ui.chip(tabs[i], i == tab);
        long size = 0;
        for (Track t : chosen) size += t.size;
        info.setText(tab == 0 ? adapter.items.isEmpty() ? "Keine doppelten Lieder gefunden." : "Von jedem Lied bleibt die beste Fassung, auch in den Playlists. Antippen ändert die Auswahl."
                : tab == 1 ? adapter.items.isEmpty() ? "Noch keine Dateien vorhanden." : "Die größten Dateien zuerst. Antippen wählt aus."
                : adapter.items.isEmpty() ? "Keine gehörten Folgen auf dem Handy." : "Diese Folgen hast du zu Ende gehört.");
        go.setVisibility(adapter.items.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        go.setEnabled(!chosen.isEmpty());
        go.setText(chosen.isEmpty() ? "Löschen" : chosen.size() + " löschen, macht " + Ui.size(size) + " frei");
        adapter.notifyDataSetChanged();
    }

    private void delete() {
        final List<Track> l = new ArrayList<>(chosen);
        final Map<String, String> swap = new HashMap<>();
        for (Track t : l) if (keep.get(t) != null && !chosen.contains(keep.get(t))) swap.put(t.rel, keep.get(t).rel);
        Dialogs.delete(this, l, () -> {
            Playlists.get().moved(swap);
            chosen.clear();
        });
    }

    @Override
    public void onLibraryChanged() {
        storage.update();
        Set<Track> before = new LinkedHashSet<>(chosen), old = new java.util.HashSet<>(adapter.items);
        load();
        if (old.isEmpty()) return;
        Set<Track> fresh = new LinkedHashSet<>(chosen); // eigene Auswahl behalten
        chosen.clear();
        for (Track t : adapter.items) if (old.contains(t) ? before.contains(t) : fresh.contains(t)) chosen.add(t);
        show();
    }
}
