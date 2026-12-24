package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Musik nach Titel, Interpret, Album oder Ordner */
public final class MusicActivity extends BaseActivity {
    private static final String[] NAMES = {"Titel", "Interpret", "Album", "Ordner"}, TYPES = {"", "artist", "album", "folder"};
    private static int tab;
    private final Button[] tabs = new Button[4];
    private EditText search;
    private RowAdapter<Track> adapter;
    private RowAdapter<Map.Entry<String, Integer>> groups;
    private TrackList tracks;
    private ListView list, groupList;
    private TextView info;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Musik");
        action(R.drawable.ic_sort, "Sortieren", v -> new AlertDialog.Builder(this).setTitle("Titel sortieren")
                .setSingleChoiceItems(Lists.SORTS, Lists.sortMode(this), (d, i) -> {
                    Lists.setSortMode(this, i);
                    d.dismiss();
                    onLibraryChanged();
                }).show());
        search = add(Ui.edit(this, "Suchen"));
        for (int i = 0; i < 4; i++) {
            final int n = i;
            tabs[i] = Ui.chip(this, NAMES[i], i == tab, v -> {
                tab = n;
                if (onBack != null) onBack.run();
                onLibraryChanged();
            });
            tabs[i].setPadding(0, 0, 0, 0);
        }
        add(Ui.row(this, tabs));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        list = fill(Ui.list(this));
        adapter = RowAdapter.tracks(this);
        tracks = new TrackList(this, list, adapter, null, TrackList.player(this, adapter));
        groupList = fill(Ui.list(this));
        groups = new RowAdapter<Map.Entry<String, Integer>>(this, false) {
            @Override
            void bind(Map.Entry<String, Integer> e, Holder h) {
                h.title.setText(Lists.title(e.getKey()));
                h.sub.setText(e.getValue() + " Titel");
            }
        };
        groupList.setAdapter(groups);
        groupList.setOnItemClickListener((p, v, i, id) ->
                startActivity(new Intent(this, GroupActivity.class).putExtra("key", groups.items.get(i).getKey())));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { onLibraryChanged(); }
        });
    }

    @Override
    public void onLibraryChanged() {
        String q = search.getText().toString().trim().toLowerCase(Locale.GERMANY);
        for (int i = 0; i < 4; i++) Ui.chip(tabs[i], i == tab);
        list.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        groupList.setVisibility(tab == 0 ? View.GONE : View.VISIBLE);
        boolean any = Library.get().count(false) > 0, found;
        if (tab == 0) {
            List<Track> shown = new ArrayList<>();
            for (Track t : Library.get().songs())
                if ((t.display() + "\n" + t.artist + "\n" + t.album).toLowerCase(Locale.GERMANY).contains(q)) shown.add(t);
            Lists.sort(shown, Lists.sortMode(this));
            tracks.set(shown);
            found = !shown.isEmpty();
        } else {
            List<Map.Entry<String, Integer>> shown = new ArrayList<>();
            for (Map.Entry<String, Integer> e : Lists.groups(TYPES[tab]))
                if (Lists.title(e.getKey()).toLowerCase(Locale.GERMANY).contains(q)) shown.add(e);
            groups.set(shown);
            found = !shown.isEmpty();
        }
        info.setText(!any ? "Noch keine Musik. Lade Dateien über „WLAN-Zugriff“ hoch oder übernimm sie mit „Importieren“."
                : !found ? "Nichts gefunden." : "Lange drücken: auswählen");
        info.setVisibility(tab == 0 || !found ? View.VISIBLE : View.GONE);
    }

    @Override public void onPlayerChanged() { adapter.notifyDataSetChanged(); }
}
