package de.pocketmusic.app;

import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.ListView;

import de.pocketmusic.app.Library.Track;
import de.pocketmusic.app.Playlists.Playlist;

import java.util.List;

public final class PlaylistActivity extends BaseActivity {
    private Playlist playlist;
    private RowAdapter<Track> adapter;
    private TrackList tracks;
    private Header head;

    @Override protected int tab() { return LIBRARY; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String name = getIntent().getStringExtra("name");
        playlist = name == null ? null : Playlists.get().find(name);
        if (playlist == null) playlist = Playlists.get().find(Playlists.FAVORITES);
        screen("");
        action(R.drawable.ic_more, "Playlist bearbeiten", v -> Dialogs.editPlaylist(this, playlist, () -> {
            if (Playlists.get().all().contains(playlist)) recreate(playlist.name);
            else finish();
        })).setVisibility(Playlists.isFavorites(playlist) ? android.view.View.GONE : android.view.View.VISIBLE);
        ListView list = fill(Ui.list(this));
        adapter = RowAdapter.tracks(this);
        head = new Header(this, list, "list:" + playlist.name, adapter,
                Ui.iconButton(this, R.drawable.ic_add, "Titel hinzufügen", Ui.TEXT, v -> pick()),
                Ui.iconButton(this, R.drawable.ic_share, "Teilen", Ui.TEXT, v -> Share.playlist(this, playlist.name, adapter.items)));
        tracks = new TrackList(this, list, adapter, playlist, TrackList.player(this, adapter));
    }

    private void recreate(String name) {
        getIntent().putExtra("name", name);
        recreate();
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
        tracks.set(Playlists.get().tracks(playlist));
        head.update("Noch keine Titel. Mit + kommen welche dazu.");
    }

    @Override
    public void onPlayerChanged() {
        adapter.notifyDataSetChanged();
        head.update("Noch keine Titel. Mit + kommen welche dazu.");
    }
}
