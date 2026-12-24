package de.pocketmusic.app;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MusicActivity extends BaseActivity {
    private EditText search;
    private RowAdapter<Track> adapter;
    private TextView info;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Musik");
        search = add(Ui.edit(this, "Titel oder Interpret suchen"));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = RowAdapter.tracks(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            Player.get().playList(adapter.items, i);
            startActivity(new Intent(this, NowPlayingActivity.class));
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            Dialogs.track(this, adapter.items.get(i));
            return true;
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { onLibraryChanged(); }
        });
    }

    @Override
    public void onLibraryChanged() {
        List<Track> all = Library.get().list(false), shown = new ArrayList<>();
        String q = search.getText().toString().trim().toLowerCase(Locale.GERMANY);
        for (Track t : all)
            if ((t.display() + "\n" + t.artist).toLowerCase(Locale.GERMANY).contains(q)) shown.add(t);
        adapter.set(shown);
        info.setText(all.isEmpty() ? "Noch keine Musik. Lade Dateien über „WLAN-Zugriff“ hoch."
                : shown.isEmpty() ? "Nichts gefunden." : "Lange drücken: zu einer Playlist hinzufügen oder löschen");
    }

    @Override public void onPlayerChanged() { adapter.notifyDataSetChanged(); }
}
