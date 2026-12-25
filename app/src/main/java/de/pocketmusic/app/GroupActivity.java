package de.pocketmusic.app;

import android.os.Bundle;
import android.widget.ListView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Titel eines Interpreten, Albums oder Ordners, auch automatische Listen. Schlüssel siehe Lists. */
public final class GroupActivity extends BaseActivity {
    private String key;
    private RowAdapter<Track> adapter;
    private TrackList tracks;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        key = getIntent().getStringExtra("key");
        if (key == null) key = "songs";
        screen(Lists.title(key));
        action(R.drawable.ic_share, "Teilen", v -> Share.playlist(this, Lists.title(key), adapter.items));
        adapter = RowAdapter.tracks(this);
        TrackList.Open open = TrackList.player(this, adapter);
        add(Ui.row(this, Ui.button(this, "Abspielen", true, v -> open.at(0)),
                Ui.button(this, "Gemischt", false, v -> {
                    List<Track> l = new ArrayList<>(adapter.items);
                    Collections.shuffle(l);
                    Player.get().playList(l, 0);
                })));
        ListView list = fill(Ui.list(this));
        tracks = new TrackList(this, list, adapter, null, open);
    }

    @Override public void onLibraryChanged() { tracks.set(Lists.tracks(key)); }
    @Override public void onPlayerChanged() { adapter.notifyDataSetChanged(); }
}
