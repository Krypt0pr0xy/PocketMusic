package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.ListView;

import de.pocketmusic.app.Playlists.Playlist;

public final class PlaylistsActivity extends BaseActivity {
    private RowAdapter<Playlist> adapter;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Playlists");
        add(Ui.button(this, "Neue Playlist", true, v -> Dialogs.newPlaylist(this, this::open)));
        android.view.View[] auto = new android.view.View[Lists.AUTO.length];
        String[] names = {"Neu", "Zuletzt gehört", "Meistgespielt"};
        for (int i = 0; i < auto.length; i++) {
            final String key = Lists.AUTO[i];
            auto[i] = Ui.chip(this, names[i], false, v -> startActivity(new Intent(this, GroupActivity.class).putExtra("key", key)));
            auto[i].setPadding(0, 0, 0, 0);
        }
        add(Ui.row(this, auto));
        add(Ui.text(this, "Lange drücken: umbenennen oder löschen", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Playlist>(this, false) {
            @Override
            void bind(Playlist p, Holder h) {
                h.title.setText(p.name);
                h.sub.setText(Playlists.get().tracks(p).size() + " Titel");
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> open(adapter.items.get(i)));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            edit(adapter.items.get(i));
            return true;
        });
    }

    private void open(Playlist p) { startActivity(new Intent(this, PlaylistActivity.class).putExtra("name", p.name)); }

    private void edit(final Playlist p) {
        if (Playlists.isFavorites(p)) {
            Ui.toast(this, "„Favoriten“ ist fest vorhanden.");
            return;
        }
        new AlertDialog.Builder(this).setTitle(p.name).setItems(new String[]{"Umbenennen", "Löschen"}, (d, i) -> {
            if (i == 0) {
                Dialogs.input(this, "Umbenennen", p.name, name -> {
                    if (!Playlists.get().rename(p, name)) Ui.toast(this, "Der Name ist leer oder schon vergeben.");
                    onLibraryChanged();
                });
            } else {
                Dialogs.confirm(this, "Playlist „" + p.name + "“ löschen? Die Musikdateien bleiben erhalten.", "Löschen", () -> {
                    Playlists.get().delete(p);
                    onLibraryChanged();
                });
            }
        }).show();
    }

    @Override public void onLibraryChanged() { adapter.set(Playlists.get().all()); }
}
