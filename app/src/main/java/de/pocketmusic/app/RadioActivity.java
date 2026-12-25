package de.pocketmusic.app;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Internetradio: gemerkte Sender und Suche */
public final class RadioActivity extends BaseActivity {
    private EditText field;
    private TextView info;
    private RowAdapter<Track> adapter;
    /** null = die gemerkten Sender werden gezeigt */
    private List<Track> hits;
    private int request;

    @Override protected int tab() { return SEARCH; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Radio");
        field = add(Ui.edit(this, "Sender suchen oder https://…"));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, a, e) -> {
            search();
            return true;
        });
        add(Ui.row(this, Ui.button(this, "Suchen", true, v -> search()), Ui.button(this, "Meine Sender", false, v -> {
            request++;
            hits = null;
            field.setText("");
            onPlayerChanged();
        })));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Track>(this, RowAdapter.COVER) {
            @Override
            void bind(Track t, Holder h) {
                h.title.setText(t.name);
                Art.show(h.image, t, false);
                h.title.setTextColor(t.equals(Player.get().current()) ? Ui.ACCENT : Ui.TEXT);
                h.sub.setText((hits != null && Radio.get().find(t.url) != null ? "Gemerkt  ·  " : "") + t.artist);
            }
        };
        adapter.more = this::menu;
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            Track t = adapter.items.get(i);
            if (t.equals(Player.get().current())) Player.get().toggle();
            else Player.get().playList(adapter.items, i);
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            menu(adapter.items.get(i));
            return true;
        });
    }

    private void menu(final Track t) {
        final boolean known = Radio.get().find(t.url) != null;
        new AlertDialog.Builder(this).setTitle(t.name).setItems(new String[]{known ? "Nicht mehr merken" : "Sender merken", Recorder.get().station() == null ? "Aufnehmen" : "Aufnahme beenden", "Aufnahmen anzeigen"}, (d, n) -> {
            if (n == 1) Recorder.get().toggle(t);
            if (n == 2) openList("folder:" + Recorder.DIR);
            if (n > 0) return;
            if (known) Radio.get().remove(t);
            else Radio.get().add(t);
            onPlayerChanged();
        }).show();
    }

    @Override
    public void onPlayerChanged() {
        adapter.set(hits == null ? Radio.get().stations() : hits);
        Track t = Player.get().current();
        String now = t != null && t.live && Player.get().isPlaying() ? "Läuft: " + t.name + ". Antippen hält an.\n" : "";
        if (Recorder.get().station() != null) now = "● Nimmt auf: " + Recorder.get().station().name + ". Beenden über ⋮.\n" + now;
        info.setText(now + (hits != null ? hits.isEmpty() ? "Nichts gefunden." : "Antippen spielt, über ⋮ merkst du den Sender."
                : adapter.items.isEmpty() ? "Noch keine Sender gemerkt. Suche nach einem Namen, zum Beispiel SRF 3." : "Meine Sender"));
    }

    private void search() {
        final String text = field.getText().toString().trim();
        if (text.isEmpty()) return;
        final int mine = ++request;
        Ui.hideKeyboard(field);
        info.setText("Sucht …");
        new Thread(() -> {
            List<Track> l = null;
            boolean own = text.startsWith("http://") || text.startsWith("https://");
            try {
                if (own) {
                    l = new ArrayList<>();
                    l.add(Radio.own(text, ""));
                } else {
                    l = Radio.search(text);
                }
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("PocketMusic", "Radiosuche fehlgeschlagen", e);
            }
            final List<Track> found = l;
            Ui.MAIN.post(() -> {
                if (mine != request) return;
                if (found != null) hits = found;
                onPlayerChanged();
                if (found == null) info.setText("Nicht erreichbar. Besteht eine Internetverbindung?");
            });
        }, "radio").start();
    }
}
