package de.pocketmusic.app;

import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Podcasts.Podcast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Abonnierte Podcasts und Suche */
public final class PodcastsActivity extends BaseActivity {
    private EditText field;
    private TextView info;
    private RowAdapter<Podcast> adapter;
    /** null = die Abos werden gezeigt */
    private List<Podcast> hits;
    private int request;

    @Override protected int tab() { return SEARCH; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Podcasts");
        field = add(Ui.edit(this, "Podcast suchen oder Feed-Adresse"));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, a, e) -> {
            search();
            return true;
        });
        add(Ui.row(this, Ui.button(this, "Suchen", true, v -> search()), Ui.button(this, "Meine Podcasts", false, v -> {
            request++;
            hits = null;
            field.setText("");
            show();
        })));
        add(Ui.button(this, "Geladene Folgen", false, v -> openList("podcasts")));
        add(Ui.toggle(this, "Gehörte Folgen vom Handy löschen", Podcasts.deleteHeard(this), on -> Podcasts.setDeleteHeard(this, on)));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Podcast>(this, RowAdapter.COVER) {
            @Override
            void bind(Podcast p, Holder h) {
                Podcast mine = Podcasts.get().find(p.url);
                h.title.setText(p.title);
                Art.show(h.image, p.cover(), p.title, R.drawable.ic_podcast, false);
                h.sub.setText(mine == null ? "Podcast" : mine.auto ? "Abonniert, neue Folgen werden geladen" : "Abonniert");
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((x, v, i, id) -> open(adapter.items.get(i)));
    }

    private void open(Podcast p) { startActivity(PodcastActivity.intent(this, p)); }

    @Override
    protected void onResume() {
        super.onResume();
        show();
    }

    private void show() {
        adapter.set(hits == null ? Podcasts.get().all() : hits);
        info.setText(hits != null ? hits.isEmpty() ? "Nichts gefunden." : "Suchergebnisse"
                : adapter.items.isEmpty() ? "Noch nichts abonniert. Suche nach einer Sendung, zum Beispiel Maloney." : "Meine Podcasts");
    }

    private void search() {
        final String text = field.getText().toString().trim();
        if (text.isEmpty()) return;
        Ui.hideKeyboard(field);
        if (text.startsWith("http://") || text.startsWith("https://")) {
            open(new Podcast(text, "Podcast"));
            return;
        }
        final int mine = ++request;
        info.setText("Sucht …");
        new Thread(() -> {
            List<Podcast> l = null;
            try {
                l = Podcasts.search(text);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("PocketMusic", "Podcastsuche fehlgeschlagen", e);
            }
            final List<Podcast> found = l;
            Ui.MAIN.post(() -> {
                if (mine != request) return;
                if (found != null) hits = found;
                show();
                if (found == null) info.setText("Nicht erreichbar. Besteht eine Internetverbindung?");
            });
        }, "podcasts").start();
    }
}
