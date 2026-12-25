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

    /** Umbenennen oder löschen; „Favoriten“ bleibt, wie sie ist */
    static void editPlaylist(final Activity a, final Playlists.Playlist p, final Runnable done) {
        if (Playlists.isFavorites(p)) {
            Ui.toast(a, "„Favoriten“ ist fest vorhanden.");
            return;
        }
        new AlertDialog.Builder(a).setTitle(p.name).setItems(new String[]{"Umbenennen", "Löschen"}, (d, i) -> {
            if (i == 0) {
                input(a, "Umbenennen", p.name, name -> {
                    if (!Playlists.get().rename(p, name)) Ui.toast(a, "Der Name ist leer oder schon vergeben.");
                    done.run();
                });
            } else {
                confirm(a, "Playlist „" + p.name + "“ löschen? Die Musikdateien bleiben erhalten.", "Löschen", () -> {
                    Playlists.get().delete(p);
                    done.run();
                });
            }
        }).show();
    }

    static void newPlaylist(Activity a, final Ui.Callback<Playlists.Playlist> ok) {
        input(a, "Neue Playlist", "", name -> {
            Playlists.Playlist p = Playlists.get().create(name);
            if (p == null) Ui.toast(a, "Der Name ist leer oder schon vergeben.");
            else ok.run(p);
        });
    }

    static void delete(final Activity a, final List<Library.Track> l, final Runnable done) {
        String what = l.size() == 1 ? "„" + l.get(0).display() + "“" : l.size() + " Dateien";
        confirm(a, what + " endgültig löschen?", "Löschen", () -> {
            done.run();
            new Thread(() -> {
                int failed = 0;
                for (Library.Track t : l) {
                    try {
                        if (!Library.get().delete(t)) failed++;
                    } catch (Exception e) {
                        android.util.Log.w("PocketMusic", "Löschen fehlgeschlagen", e);
                        failed++;
                    }
                }
                if (failed > 0) Ui.toast(a, failed == 1 ? "Eine Datei lässt sich nicht löschen." : failed + " Dateien lassen sich nicht löschen.");
            }, "delete").start();
        });
    }

    static void addToPlaylist(final Activity a, final List<Library.Track> l, final Runnable done) {
        final List<Playlists.Playlist> all = Playlists.get().all();
        String[] names = new String[all.size() + 1];
        for (int i = 0; i < all.size(); i++) names[i] = all.get(i).name;
        names[all.size()] = "Neue Playlist …";
        final Ui.Callback<Playlists.Playlist> add = p -> {
            for (Library.Track t : l) Playlists.get().add(p, t.rel);
            done.run();
            Ui.toast(a, "Zu „" + p.name + "“ hinzugefügt.");
        };
        new AlertDialog.Builder(a).setTitle("Hinzufügen zu")
                .setItems(names, (d, i) -> {
                    if (i < all.size()) add.run(all.get(i));
                    else newPlaylist(a, add);
                }).show();
    }
}
