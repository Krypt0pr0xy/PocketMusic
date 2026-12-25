package de.pocketmusic.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Übernimmt Musik und Videos aus anderen Ordnern des Handys als Kopie. */
public final class ImportActivity extends BaseActivity {
    private static final class Doc {
        final Uri uri;
        final String name, dir;
        final long size;

        Doc(Uri uri, String name, String dir, long size) {
            this.uri = uri;
            this.name = name;
            this.dir = dir;
            this.size = size;
        }
    }

    private static volatile String state = "";
    private static volatile boolean busy;
    private TextView info;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            info.setText(state);
            Ui.MAIN.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scrollScreen("Importieren");
        add(Ui.text(this, "Kopiert Musik und Videos, die schon auf dem Handy liegen, in PocketMusic. Die Originale bleiben, wo sie sind.", 16, Ui.TEXT));
        add(Ui.button(this, "Musik auf dem Handy finden", true, v -> startActivity(new Intent(this, PhoneMusicActivity.class))));
        add(Ui.text(this, "Findet alle Lieder. Du kannst sie sortieren, auswählen und nach Interpret und Album einordnen lassen.", 14, Ui.MUTED));
        add(Ui.button(this, "Ganzen Ordner wählen", false, v -> open(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 2)));
        add(Ui.button(this, "Einzelne Dateien wählen", false, v -> open(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*", "application/ogg"})
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1)));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
    }

    @Override
    protected void onResume() {
        super.onResume();
        tick.run();
    }

    @Override
    protected void onPause() {
        Ui.MAIN.removeCallbacks(tick);
        super.onPause();
    }

    private void open(Intent i, int code) {
        if (busy) return;
        try {
            startActivityForResult(i, code);
        } catch (ActivityNotFoundException e) {
            Ui.toast(this, "Auf diesem Handy gibt es keine Dateiauswahl.");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != Activity.RESULT_OK || data == null || busy) return;
        final Context c = getApplicationContext();
        final Uri tree = code == 2 ? data.getData() : null;
        final List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (tree == null) {
            for (int i = 0; clip != null && i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
            if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
        }
        busy = true;
        state = "Sucht Dateien …";
        new Thread(() -> {
            try {
                List<Doc> docs = new ArrayList<>();
                if (tree != null) collect(c, tree, DocumentsContract.getTreeDocumentId(tree), "", 0, docs);
                for (Uri u : uris) docs.add(single(c, u));
                copy(c, docs, null);
            } catch (RuntimeException e) {
                android.util.Log.w("PocketMusic", "Import fehlgeschlagen", e);
                state = "Der Ordner lässt sich nicht lesen.";
            } finally {
                busy = false;
                Library.get().scan();
            }
        }, "import").start();
    }

    private static void collect(Context c, Uri tree, String id, String dir, int depth, List<Doc> out) {
        Cursor q = c.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE}, null, null, null);
        if (q == null) return;
        try {
            while (q.moveToNext()) {
                String name = q.getString(1);
                if (name == null || name.startsWith(".")) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(q.getString(2))) {
                    // „PocketMusic“ selbst nicht noch einmal kopieren
                    if (depth < 5 && !name.equals("PocketMusic")) collect(c, tree, q.getString(0), WebServer.clean(name), depth + 1, out);
                } else {
                    out.add(new Doc(DocumentsContract.buildDocumentUriUsingTree(tree, q.getString(0)), name, dir, q.isNull(3) ? -1 : q.getLong(3)));
                }
            }
        } finally {
            q.close();
        }
    }

    static boolean busy() { return busy; }

    static String key(String name, long size) { return Sync.key(name, size); }

    /** Was schon in der Sammlung ist */
    static Set<String> known() {
        Set<String> s = new HashSet<>();
        for (int i = 0; i < 2; i++) for (Library.Track t : Library.get().list(i == 1)) s.add(key(t.name, t.size));
        return s;
    }

    static String name(Context c, Uri u) { return single(c, u).name; }

    /** Auswahl aus der Musik des Handys, siehe PhoneMusicActivity.dir */
    static void start(Activity a, List<PhoneMusicActivity.Song> l, int how, final Playlists.Playlist list) {
        a.startActivity(new Intent(a, ImportActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        if (busy) return;
        final Context c = a.getApplicationContext();
        final List<Doc> docs = new ArrayList<>();
        for (PhoneMusicActivity.Song s : l) docs.add(new Doc(s.uri, s.name, PhoneMusicActivity.dir(s, how), s.size));
        busy = true;
        state = "Beginnt …";
        new Thread(() -> {
            try {
                copy(c, docs, list);
            } finally {
                busy = false;
                Library.get().scan();
            }
        }, "import").start();
    }

    private static Doc single(Context c, Uri u) {
        Cursor q = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null);
        try {
            if (q != null && q.moveToFirst()) return new Doc(u, String.valueOf(q.getString(0)), "", q.isNull(1) ? -1 : q.getLong(1));
        } finally {
            if (q != null) q.close();
        }
        return new Doc(u, "", "", -1);
    }

    private static void copy(Context c, List<Doc> docs, final Playlists.Playlist list) {
        Set<String> known = known();
        final List<String> rels = new ArrayList<>();
        List<Doc> todo = new ArrayList<>();
        for (Doc d : docs) if (Library.videoType(WebServer.clean(d.name)) != null) todo.add(d);
        int done = 0, there = 0, failed = 0;
        String error = "";
        for (int i = 0; i < todo.size(); i++) {
            Doc d = todo.get(i);
            String name = WebServer.clean(d.name);
            state = (i + 1) + " von " + todo.size() + ": " + name + "\nBitte die App offen lassen.";
            if (known.contains(key(name, d.size))) {
                there++;
                continue;
            }
            InputStream in = null;
            try {
                in = c.getContentResolver().openInputStream(d.uri);
                if (in == null) throw new IOException("leer");
                File f = Library.get().store(d.dir, name, new BufferedInputStream(in, 65536), -1, n -> { });
                if (!Library.videoType(name)) rels.add("Music/" + (d.dir.isEmpty() ? "" : d.dir + "/") + f.getName());
                done++;
            } catch (IOException | RuntimeException e) {
                failed++;
                if (e instanceof Library.StoreException) {
                    error = " " + e.getMessage();
                    break;
                }
            } finally {
                Library.close(in);
            }
        }
        if (list != null) Ui.MAIN.post(() -> {
            for (String r : rels) Playlists.get().add(list, r);
            Library.get().touch();
        });
        state = todo.isEmpty() ? "Keine passenden Dateien gefunden." : done + " übernommen"
                + (there > 0 ? ", " + there + " schon vorhanden" : "") + (failed > 0 ? ", " + failed + " fehlgeschlagen." + error : "");
    }
}
