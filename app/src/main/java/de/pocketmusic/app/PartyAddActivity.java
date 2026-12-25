package de.pocketmusic.app;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Als Gast ein Lied in die gemeinsame Playlist geben, vom Gastgeber oder vom eigenen Handy */
public final class PartyAddActivity extends BaseActivity {
    private boolean own;
    private Button host, mine;
    private EditText search;
    private TextView info;
    private RowAdapter<Track> adapter;
    /** null = lädt noch */
    private List<Track> songs;
    private String error;
    private final Set<Track> sending = new HashSet<>(), sent = new HashSet<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Lied hinzufügen");
        host = Ui.chip(this, "Vom Gastgeber", true, v -> tab(false));
        mine = Ui.chip(this, "Von meinem Handy", false, v -> tab(true));
        add(Ui.row(this, host, mine));
        search = add(Ui.edit(this, "Suchen"));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { show(); }
        });
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Track>(this, RowAdapter.COVER) {
            @Override
            void bind(Track t, Holder h) {
                h.title.setText(t.display());
                Art.show(h.image, t, false);
                h.title.setTextColor(sent.contains(t) ? Ui.ACCENT : Ui.TEXT);
                h.sub.setText(sending.contains(t) ? "Wird gesendet …" : sent.contains(t) ? "Hinzugefügt" : t.artist);
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> send(adapter.items.get(i)));
        load();
    }

    private void tab(boolean x) {
        own = x;
        Ui.chip(host, !x);
        Ui.chip(mine, x);
        show();
    }

    private void load() {
        if (!Guest.get().active()) {
            error = "Du bist in keiner Runde.";
            show();
            return;
        }
        new Thread(() -> {
            List<Track> l = null;
            String e = null;
            try {
                l = Guest.get().songs();
            } catch (IOException | JSONException x) {
                e = "Der Gastgeber antwortet nicht.";
            }
            final List<Track> found = l;
            final String problem = e;
            Ui.MAIN.post(() -> {
                songs = found;
                error = problem;
                show();
            });
        }, "party-songs").start();
    }

    private void show() {
        String q = search.getText().toString().trim().toLowerCase(Locale.GERMANY);
        List<Track> all = own ? Library.get().songs() : songs, l = new ArrayList<>();
        if (all != null) for (Track t : all) if ((t.display() + "\n" + t.artist).toLowerCase(Locale.GERMANY).contains(q)) l.add(t);
        adapter.set(l);
        info.setText(!own && error != null ? error : all == null ? "Lädt …" : l.isEmpty() ? "Nichts gefunden."
                : own ? "Antippen schickt das Lied an den Gastgeber." : "Antippen fügt das Lied hinzu.");
    }

    private void send(final Track t) {
        if (!Guest.get().active() || sent.contains(t) || !sending.add(t)) return;
        adapter.notifyDataSetChanged();
        new Thread(() -> {
            String problem = null;
            try {
                Guest.get().wish(t);
            } catch (Library.StoreException | Guest.Refused e) {
                problem = e.getMessage();
            } catch (IOException e) {
                problem = "Das hat nicht geklappt. Ist der Gastgeber noch erreichbar?";
            }
            final String text = problem;
            Ui.MAIN.post(() -> {
                sending.remove(t);
                if (text == null) sent.add(t);
                else Ui.toast(this, text);
                adapter.notifyDataSetChanged();
            });
        }, "party-wish").start();
    }

    @Override public void onLibraryChanged() { show(); }
}
