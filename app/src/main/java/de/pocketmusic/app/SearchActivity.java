package de.pocketmusic.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Archive.Hit;

import java.util.ArrayList;
import java.util.List;

/** Freie Musik und Videos im Internet Archive suchen. */
public final class SearchActivity extends BaseActivity {
    private EditText field;
    private Button music, videos;
    private TextView info;
    private RowAdapter<Hit> adapter;
    private boolean video;
    private int request;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Freie Musik suchen");
        field = add(Ui.edit(this, "Titel, Künstler oder Stil"));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, a, e) -> {
            search();
            return true;
        });
        music = Ui.button(this, "Musik", true, v -> type(false));
        videos = Ui.button(this, "Videos", false, v -> type(true));
        add(Ui.row(this, music, videos));
        add(Ui.button(this, "Suchen", false, v -> search()));
        info = add(Ui.text(this, "Durchsucht das Internet Archive nach Werken mit freier Lizenz. Bekannte Chart-Musik ist dort nicht dabei.", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Hit>(this, false) {
            @Override
            void bind(Hit t, Holder h) {
                h.title.setText(t.title);
                h.sub.setText(t.creator.length() == 0 ? t.license : t.creator + "  ·  " + t.license);
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            Hit t = adapter.items.get(i);
            startActivity(new Intent(this, SearchItemActivity.class).putExtra("id", t.id).putExtra("title", t.title));
        });
    }

    private void type(boolean v) {
        video = v;
        Ui.style(music, !v);
        Ui.style(videos, v);
        if (field.getText().toString().trim().length() > 0) search();
    }

    private void search() {
        final String text = field.getText().toString();
        final boolean wanted = video;
        final int mine = ++request;
        if (Archive.query(text, wanted) == null) return;
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0);
        info.setText("Sucht …");
        adapter.set(new ArrayList<>());
        new Thread(() -> {
            List<Hit> hits = null;
            try {
                hits = Archive.search(text, wanted);
            } catch (Exception e) {
                android.util.Log.w("PocketMusic", "Suche fehlgeschlagen", e);
            }
            final List<Hit> found = hits;
            Ui.MAIN.post(() -> {
                if (mine != request) return; // inzwischen neu gesucht
                if (found == null) info.setText("Das Internet Archive ist nicht erreichbar. Besteht eine Internetverbindung?");
                else {
                    adapter.set(found);
                    info.setText(found.isEmpty() ? "Nichts gefunden." : "Antippen zeigt die Dateien zum Laden.");
                }
            });
        }, "search").start();
    }
}
