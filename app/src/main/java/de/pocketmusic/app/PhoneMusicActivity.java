package de.pocketmusic.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Zeigt die Musik, die schon auf dem Handy liegt, zum Auswählen, Sortieren und Übernehmen. */
public final class PhoneMusicActivity extends BaseActivity {
    static final class Song {
        Uri uri;
        String name = "", title = "", artist = "", album = "", folder = "";
        long size, added;
        int sec;
    }

    private static final String[] SORTS = {"Titel", "Interpret", "Album", "Ordner", "Neueste"};
    private static final int MIN_SEC = 30; // Klingel- und Hinweistöne
    private int sort;
    private final Button[] chips = new Button[SORTS.length];
    private List<Song> songs = new ArrayList<>();
    private final Set<Song> selected = new LinkedHashSet<>();
    private RowAdapter<Song> adapter;
    private EditText search;
    private TextView info;
    private Button all, go;
    private boolean loading;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Musik auf dem Handy");
        search = add(Ui.edit(this, "Suchen"));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { show(); }
        });
        for (int i = 0; i < SORTS.length; i++) {
            final int n = i;
            chips[i] = Ui.chip(this, SORTS[i], i == 0, v -> {
                sort = n;
                show();
            });
            chips[i].setPadding(0, 0, 0, 0);
            chips[i].setTextSize(13);
            chips[i].setSingleLine(true);
        }
        add(Ui.row(this, chips));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Song>(this, RowAdapter.PLAIN) {
            @Override
            void bind(Song s, Holder h) {
                h.title.setText((selected.contains(s) ? "✓ " : "") + s.title);
                h.title.setTextColor(selected.contains(s) ? Ui.ACCENT : Ui.TEXT);
                String x = sort == 2 ? s.album : sort == 3 ? s.folder : s.artist;
                h.sub.setText((x.isEmpty() ? "Unbekannt" : x) + "  ·  " + Ui.time(s.sec));
            }
        };
        adapter.selected = selected;
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            Song s = adapter.items.get(i);
            if (!selected.remove(s)) selected.add(s);
            show();
        });
        all = Ui.button(this, "Alle", false, v -> {
            if (selected.containsAll(adapter.items)) selected.removeAll(adapter.items);
            else selected.addAll(adapter.items);
            show();
        });
        go = Ui.button(this, "", true, v -> {
            if (allowed()) choose();
            else requestPermissions(new String[]{permission()}, 1);
        });
        add(Ui.row(this, all, go));
        if (allowed()) load();
        else if (b == null) requestPermissions(new String[]{permission()}, 1);
        show();
    }

    private static String permission() { return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE; }

    private boolean allowed() { return Build.VERSION.SDK_INT < 23 || checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED; }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (allowed()) load();
        show();
    }

    private void load() {
        loading = true;
        final Context c = getApplicationContext();
        new Thread(() -> {
            final List<Song> l = find(c);
            Ui.MAIN.post(() -> {
                loading = false;
                songs = l;
                selected.clear();
                selected.addAll(l);
                show();
            });
        }, "phone-music").start();
    }

    /** Alle Lieder des Handys, die PocketMusic noch nicht hat */
    @SuppressWarnings("deprecation")
    static List<Song> find(Context c) {
        List<Song> l = new ArrayList<>();
        Set<String> known = ImportActivity.known();
        Cursor q = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, new String[]{"_id", "_display_name", "title", "artist", "album",
                "duration", "_size", "date_added", "_data"}, "is_music != 0", null, null);
        if (q == null) return l;
        try {
            while (q.moveToNext()) {
                Song s = new Song();
                s.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, q.getLong(0));
                String path = text(q, 8);
                s.name = text(q, 1).isEmpty() ? path.substring(path.lastIndexOf('/') + 1) : text(q, 1);
                s.title = text(q, 2);
                s.artist = text(q, 3).equals("<unknown>") ? "" : text(q, 3);
                s.album = text(q, 4);
                s.sec = (int) (q.getLong(5) / 1000);
                s.size = q.getLong(6);
                s.added = q.getLong(7);
                String[] p = path.split("/");
                s.folder = p.length > 1 ? p[p.length - 2] : "";
                String name = WebServer.clean(s.name);
                if (s.title.isEmpty()) s.title = s.name;
                if (s.sec < MIN_SEC || path.contains("/PocketMusic/") || path.contains("/de.pocketmusic.app/")
                        || !Boolean.FALSE.equals(Library.videoType(name)) || known.contains(ImportActivity.key(name, s.size))) continue;
                l.add(s);
            }
        } finally {
            q.close();
        }
        return l;
    }

    private static String text(Cursor q, int i) { return Library.clean(q.getString(i)); }

    static void sort(List<Song> l, final int by) {
        final Collator c = Collator.getInstance(Locale.GERMANY);
        final Comparator<Song> title = (a, b) -> c.compare(a.title, b.title);
        Collections.sort(l, (a, b) -> {
            int r = by == 4 ? Long.compare(b.added, a.added) : by == 0 ? 0 : c.compare(field(a, by), field(b, by));
            return r != 0 ? r : title.compare(a, b);
        });
    }

    private static String field(Song s, int by) { return by == 1 ? s.artist : by == 2 ? s.album : s.folder; }

    private void show() {
        for (int i = 0; i < chips.length; i++) Ui.chip(chips[i], i == sort);
        String q = search.getText().toString().trim().toLowerCase(Locale.GERMANY);
        List<Song> l = new ArrayList<>();
        for (Song s : songs) if ((s.title + "\n" + s.artist + "\n" + s.album + "\n" + s.folder).toLowerCase(Locale.GERMANY).contains(q)) l.add(s);
        sort(l, sort);
        adapter.set(l);
        long size = 0;
        for (Song s : selected) size += s.size;
        go.setEnabled(!allowed() || !selected.isEmpty() && !ImportActivity.busy());
        all.setVisibility(songs.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        go.setVisibility(allowed() && songs.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        go.setText(!allowed() ? "Zugriff erlauben" : selected.isEmpty() ? "Übernehmen" : selected.size() + " übernehmen");
        all.setText(!l.isEmpty() && selected.containsAll(l) ? "Keine" : "Alle");
        info.setText(!allowed() ? "PocketMusic darf die Musik auf dem Handy nicht lesen. Erlaube es in den Android-Einstellungen oder wähle unter „Importieren“ einen Ordner."
                : loading ? "Sucht Musik …" : songs.isEmpty() ? "Keine neue Musik gefunden. Alles ist schon in PocketMusic."
                : l.isEmpty() ? "Nichts gefunden." : selected.isEmpty() ? "Antippen wählt aus." : Ui.size(size) + " werden kopiert, " + Ui.size(Library.get().free()) + " sind frei.");
    }

    private void choose() {
        new AlertDialog.Builder(this).setTitle("Wie einsortieren?")
                .setItems(new String[]{"Nach Interpret und Album", "Nach Interpret", "Ordner wie auf dem Handy", "Alles in einen Ordner"}, (d, n) -> {
                    List<String> names = new ArrayList<>();
                    names.add("Keine Playlist");
                    names.add("Neue Playlist …");
                    for (Playlists.Playlist p : Playlists.get().all()) names.add(p.name);
                    new AlertDialog.Builder(this).setTitle("Auch in eine Playlist?").setItems(names.toArray(new String[0]), (e, i) -> {
                        if (i == 0) start(n, null);
                        else if (i == 1) Dialogs.newPlaylist(this, p -> start(n, p));
                        else start(n, Playlists.get().find(names.get(i)));
                    }).show();
                }).show();
    }

    private void start(int how, Playlists.Playlist p) {
        List<Song> l = new ArrayList<>(selected);
        sort(l, sort); // Reihenfolge der Playlist wie angezeigt
        ImportActivity.start(this, l, how, p);
        finish();
    }

    /** Unterordner in der Sammlung */
    static String dir(Song s, int how) {
        String artist = part(s.artist, "Unbekannter Interpret");
        return how == 0 ? artist + "/" + part(s.album, "Ohne Album") : how == 1 ? artist : how == 2 ? part(s.folder, "") : "";
    }

    private static String part(String s, String empty) {
        s = WebServer.clean(s.replace('/', '-').replace('\\', '-').replace('.', ' ').trim());
        if (s.length() > 60) s = s.substring(0, Character.isHighSurrogate(s.charAt(59)) ? 59 : 60).trim();
        return s.isEmpty() || s.equals(Podcasts.DIR) ? empty : s;
    }
}
