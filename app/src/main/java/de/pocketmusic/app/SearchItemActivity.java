package de.pocketmusic.app;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Archive.Entry;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Dateien eines Fundes, einzeln oder zusammen laden. */
public final class SearchItemActivity extends BaseActivity {
    private RowAdapter<Entry> adapter;
    private final Set<String> loaded = new HashSet<>();

    @Override protected int tab() { return SEARCH; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final String id = getIntent().getStringExtra("id"), title = getIntent().getStringExtra("title");
        screen(title);
        final Button all = add(Ui.button(this, "Alle laden", true, v -> all()));
        all.setVisibility(View.GONE);
        final TextView info = add(Ui.text(this, "Lädt die Liste …", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Entry>(this, RowAdapter.PLAIN) {
            @Override
            void bind(Entry e, Holder h) {
                h.title.setText(e.title);
                h.title.setTextColor(loaded.contains(e.url) ? Ui.ACCENT : Ui.TEXT);
                h.sub.setText((e.dur > 0 ? Ui.time(e.dur) + "  ·  " : "") + (e.size > 0 ? Ui.size(e.size) : "")
                        + (loaded.contains(e.url) ? "  ·  wird geladen" : ""));
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, x) -> load(adapter.items.get(i)));
        new Thread(() -> {
            List<Entry> l = null;
            try {
                l = Archive.files(id);
            } catch (Exception e) {
                android.util.Log.w("PocketMusic", "Liste fehlgeschlagen", e);
            }
            final List<Entry> files = l;
            Ui.MAIN.post(() -> {
                if (files == null) {
                    info.setText("Das Internet Archive ist nicht erreichbar. Besteht eine Internetverbindung?");
                    return;
                }
                adapter.set(files);
                info.setText(files.isEmpty() ? "Hier gibt es keine passenden Dateien." : "Antippen lädt die Datei. Der Fortschritt steht unter „Link laden“.");
                all.setVisibility(files.size() > 1 ? View.VISIBLE : View.GONE);
            });
        }, "search").start();
    }

    private void load(Entry e) {
        if (!loaded.add(e.url)) return;
        Downloader.get().add(e.url);
        adapter.notifyDataSetChanged();
    }

    private void all() {
        long sum = 0;
        for (Entry e : adapter.items) sum += Math.max(0, e.size);
        Dialogs.confirm(this, adapter.items.size() + " Dateien (" + Ui.size(sum) + ") laden?", "Laden", () -> {
            for (Entry e : adapter.items) load(e);
        });
    }
}
