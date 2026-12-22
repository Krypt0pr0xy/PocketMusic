package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;
import de.pocketmusic.app.Playlists.Playlist;

import java.util.List;

public final class PlaylistActivity extends BaseActivity {
    private Playlist playlist;
    private RowAdapter<Track> adapter;
    private TextView info;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String name = getIntent().getStringExtra("name");
        playlist = name == null ? null : Playlists.get().find(name);
        if (playlist == null) playlist = Playlists.get().find(Playlists.FAVORITES);
        screen(playlist.name);
        add(Ui.row(this, Ui.button(this, "Abspielen", true, v -> play(0)),
                Ui.button(this, "Titel hinzufügen", false, v -> pick())));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = RowAdapter.tracks(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> play(i));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            Track t = adapter.items.get(i);
            Dialogs.confirm(this, "„" + t.display() + "“ aus der Playlist entfernen?", "Entfernen", () -> {
                Playlists.get().remove(playlist, t.rel);
                onLibraryChanged();
            });
            return true;
        });
    }

    private void play(int i) {
        if (adapter.items.isEmpty()) return;
        Player.get().playList(adapter.items, i);
        startActivity(new Intent(this, NowPlayingActivity.class));
    }

    private void pick() {
        final List<Track> all = Library.get().list(false);
        all.removeAll(adapter.items);
        if (all.isEmpty()) {
            Ui.toast(this, "Keine weiteren Titel vorhanden.");
            return;
        }
        String[] names = new String[all.size()];
        for (int i = 0; i < names.length; i++) {
            Track t = all.get(i);
            names[i] = t.artist.length() == 0 ? t.display() : t.display() + " – " + t.artist;
        }
        final boolean[] on = new boolean[names.length];
        new AlertDialog.Builder(this).setTitle("Titel hinzufügen")
                .setMultiChoiceItems(names, on, (d, i, c) -> on[i] = c)
                .setPositiveButton("Hinzufügen", (d, w) -> {
                    for (int i = 0; i < on.length; i++) if (on[i]) Playlists.get().add(playlist, all.get(i).rel);
                    onLibraryChanged();
                })
                .setNegativeButton("Abbrechen", null).show();
    }

    @Override
    public void onLibraryChanged() {
        adapter.set(Playlists.get().tracks(playlist));
        info.setText(adapter.items.isEmpty() ? "Noch keine Titel in dieser Playlist." : "Lange drücken: aus der Playlist entfernen");
    }

    @Override public void onPlayerChanged() { adapter.notifyDataSetChanged(); }
}
