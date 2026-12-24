package de.pocketmusic.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;

import java.util.List;

final class Dialogs {
    private Dialogs() {}

    static void input(Activity a, String title, String value, final Ui.Callback<String> ok) {
        final EditText e = Ui.edit(a, "Name");
        e.setText(value);
        e.setSelection(value.length());
        FrameLayout f = new FrameLayout(a);
        int p = Ui.dp(a, 20);
        f.setPadding(p, p / 2, p, 0);
        f.addView(e);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(f)
                .setPositiveButton("OK", (x, w) -> ok.run(e.getText().toString()))
                .setNegativeButton("Abbrechen", null).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        e.requestFocus();
    }

    static void confirm(Activity a, String text, String yes, final Runnable ok) {
        new AlertDialog.Builder(a).setMessage(text)
                .setPositiveButton(yes, (x, w) -> ok.run())
                .setNegativeButton("Abbrechen", null).show();
    }

    static void newPlaylist(Activity a, final Ui.Callback<Playlists.Playlist> ok) {
        input(a, "Neue Playlist", "", name -> {
            Playlists.Playlist p = Playlists.get().create(name);
            if (p == null) Ui.toast(a, "Der Name ist leer oder schon vergeben.");
            else ok.run(p);
        });
    }

    /** Nach langem Drücken auf einen Titel in der Musikliste */
    static void track(final Activity a, final Library.Track t) {
        new AlertDialog.Builder(a).setTitle(t.display())
                .setItems(new String[]{"Zu Playlist hinzufügen", "Löschen"}, (d, i) -> {
                    if (i == 0) addToPlaylist(a, t);
                    else delete(a, t);
                }).show();
    }

    static void delete(final Activity a, final Library.Track t) {
        confirm(a, "„" + t.display() + "“ endgültig löschen?", "Löschen", () -> new Thread(() -> {
            boolean ok = false;
            try {
                ok = Library.get().delete(t);
            } catch (Exception e) {
                android.util.Log.w("PocketMusic", "Löschen fehlgeschlagen", e);
            }
            if (!ok) Ui.toast(a, "Die Datei lässt sich nicht löschen.");
        }, "delete").start());
    }

    static void addToPlaylist(final Activity a, final Library.Track t) {
        final List<Playlists.Playlist> all = Playlists.get().all();
        String[] names = new String[all.size() + 1];
        for (int i = 0; i < all.size(); i++) names[i] = all.get(i).name;
        names[all.size()] = "Neue Playlist …";
        final Ui.Callback<Playlists.Playlist> add = p -> {
            Playlists.get().add(p, t.rel);
            Ui.toast(a, "Zu „" + p.name + "“ hinzugefügt.");
        };
        new AlertDialog.Builder(a).setTitle("„" + t.display() + "“ hinzufügen zu")
                .setItems(names, (d, i) -> {
                    if (i < all.size()) add.run(all.get(i));
                    else newPlaylist(a, add);
                }).show();
    }
}
