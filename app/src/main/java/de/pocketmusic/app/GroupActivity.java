package de.pocketmusic.app;

import android.os.Bundle;
import android.widget.ListView;

import de.pocketmusic.app.Library.Track;

/** Titel eines Interpreten, Albums oder Ordners, auch automatische Listen. Schlüssel siehe Lists. */
public final class GroupActivity extends BaseActivity {
    private String key;
    private RowAdapter<Track> adapter;
    private TrackList tracks;
    private Header head;

    @Override protected int tab() { return LIBRARY; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        key = getIntent().getStringExtra("key");
        if (key == null) key = "songs";
        screen("");
        ListView list = fill(Ui.list(this));
        adapter = RowAdapter.tracks(this);
        head = new Header(this, list, key, adapter,
                Ui.iconButton(this, R.drawable.ic_share, "Teilen", Ui.TEXT, v -> Share.playlist(this, Lists.title(key), adapter.items)));
        tracks = new TrackList(this, list, adapter, null, TrackList.player(this, adapter));
    }

    @Override
    public void onLibraryChanged() {
        tracks.set(Lists.tracks(key));
        head.update("Noch keine Titel");
    }

    @Override
    public void onPlayerChanged() {
        adapter.notifyDataSetChanged();
        head.update("Noch keine Titel");
    }
}
