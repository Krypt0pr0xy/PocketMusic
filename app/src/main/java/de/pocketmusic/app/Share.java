package de.pocketmusic.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Lieder und Playlists über das Teilen-Menü verschicken. Eine Playlist ist eine ZIP-Datei mit den Liedern und
 * „playlist.json“; PocketMusic legt sie beim Empfänger wieder an, andere können sie einfach entpacken.
 */
public final class Share extends ContentProvider {
    private static final String AUTHORITY = "de.pocketmusic.app.share", LIST = "playlist.json";
    private static final int MAX_FILES = 5000;

    private static File dir(Context c) { return new File(c.getCacheDir(), "share"); }

    /** Beim App-Start: alte Playlist-Dateien löschen */
    static void init(Context c) { Party.clean(dir(c)); }

    static Uri uri(Track t) { return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("song").appendPath(t.id).appendPath(t.name).build(); }

    static void tracks(Activity a, List<Track> l) {
        ArrayList<Uri> uris = new ArrayList<>();
        StringBuilder links = new StringBuilder();
        boolean video = false;
        for (Track t : l) {
            if (t.file != null) uris.add(uri(t));
            else links.append(t.display()).append('\n').append(!t.web.isEmpty() ? t.web : t.stream != null ? t.stream : t.url).append('\n');
            video |= t.video;
        }
        if (uris.isEmpty()) {
            a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, links.toString().trim()), "Link teilen"));
            return;
        }
        send(a, uris, video ? "video/*" : "audio/*", l.size() == 1 ? "„" + l.get(0).display() + "“ teilen" : l.size() + " Titel teilen");
    }

    private static void send(Activity a, ArrayList<Uri> uris, String type, String title) {
        Intent i = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE).setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (uris.size() == 1) i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        ClipData clip = ClipData.newRawUri(null, uris.get(0));
        for (int n = 1; n < uris.size(); n++) clip.addItem(new ClipData.Item(uris.get(n)));
        i.setClipData(clip);
        a.startActivity(Intent.createChooser(i, title));
    }

    /** Ein Bild der App, z. B. der Jahresrückblick */
    static void image(Activity a, android.graphics.Bitmap b, String title) throws IOException {
        dir(a).mkdirs();
        File f = new File(dir(a), WebServer.clean(title) + ".png");
        FileOutputStream out = new FileOutputStream(f);
        try {
            b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            out.close();
        }
        ArrayList<Uri> l = new ArrayList<>();
        l.add(new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("list").appendPath(f.getName()).build());
        send(a, l, "image/png", title + " teilen");
    }

    static void playlist(final Activity a, final String name, final List<Track> l) {
        final List<Track> files = new ArrayList<>();
        long size = 0;
        for (Track t : l) {
            if (t.file == null || t.video) continue;
            files.add(t);
            size += t.size;
        }
        if (files.isEmpty()) {
            Ui.toast(a, "In dieser Liste sind keine Lieder.");
            return;
        }
        final long total = size;
        new AlertDialog.Builder(a).setTitle("„" + name + "“ teilen (" + Ui.size(size) + ")")
                .setItems(new String[]{"Als Playlist, für PocketMusic", "Nur die Lieder, für alle Apps", "Nur die Titelliste als Text"}, (d, n) -> {
                    if (n == 0) pack(a, name, files, total);
                    else if (n == 1) tracks(a, files);
                    else a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text(name, files)), "Titelliste teilen"));
                }).show();
    }

    static String text(String name, List<Track> l) {
        StringBuilder b = new StringBuilder(name);
        int n = 0;
        for (Track t : l) b.append('\n').append(++n).append(". ").append(t.artist.isEmpty() ? "" : t.artist + " – ").append(t.display());
        return b.toString();
    }

    private static void pack(final Activity a, final String name, final List<Track> l, long size) {
        if (size > dir(a).getUsableSpace() - (100L << 20)) {
            Ui.toast(a, "Zum Verpacken ist zu wenig Speicher frei.");
            return;
        }
        final AlertDialog wait = new AlertDialog.Builder(a).setMessage("Playlist wird verpackt …").setCancelable(false).show();
        final Context c = a.getApplicationContext();
        new Thread(() -> {
            File f = null;
            try {
                f = zip(dir(c), name, l);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("PocketMusic", "Verpacken fehlgeschlagen", e);
            }
            final File done = f;
            Ui.MAIN.post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                wait.dismiss();
                if (done == null) {
                    Ui.toast(a, "Die Playlist lässt sich nicht verpacken.");
                    return;
                }
                ArrayList<Uri> u = new ArrayList<>();
                u.add(new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("list").appendPath(done.getName()).build());
                send(a, u, "application/zip", "„" + name + "“ teilen");
            });
        }, "share").start();
    }

    static File zip(File dir, String name, List<Track> l) throws IOException {
        Party.clean(dir);
        String file = WebServer.clean(name.replace('/', '-').replace('.', ' ') + ".pocketmusic.zip");
        File f = new File(dir, file.isEmpty() ? "Playlist.pocketmusic.zip" : file);
        ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(f)));
        boolean ok = false;
        try {
            z.setLevel(0); // Musik ist schon gepackt
            JSONArray items = new JSONArray();
            Set<String> used = new HashSet<>();
            for (Track t : l) {
                String n = t.name;
                for (int k = 2; !used.add(n.toLowerCase(Locale.US)); k++)
                    n = t.name.substring(0, t.name.lastIndexOf('.')) + " (" + k + ")" + t.name.substring(t.name.lastIndexOf('.'));
                items.put(new JSONObject().put("file", n).put("title", t.display()).put("artist", t.artist).put("album", t.album));
                z.putNextEntry(new ZipEntry(n));
                InputStream in = new FileInputStream(t.file);
                try {
                    byte[] b = new byte[65536];
                    for (int k; (k = in.read(b)) > 0; ) z.write(b, 0, k);
                } finally {
                    Library.close(in);
                }
                z.closeEntry();
            }
            z.putNextEntry(new ZipEntry(LIST));
            z.write(new JSONObject().put("name", name).put("items", items).toString().getBytes(Library.UTF8));
            z.closeEntry();
            z.close();
            ok = true;
            return f;
        } catch (JSONException e) {
            throw new IOException(e);
        } finally {
            Library.close(z);
            if (!ok) f.delete();
        }
    }

    // ---- Empfangen. Nicht im Hauptthread

    /** Nimmt eine Playlist-Datei an und gibt ihren Namen zurück. Schon vorhandene Lieder werden nicht doppelt gespeichert. */
    static String unpack(InputStream raw, Library.Progress progress) throws Exception {
        final Map<String, String> rels = new HashMap<>();
        JSONObject list = null;
        ZipInputStream z = new ZipInputStream(new BufferedInputStream(raw, 65536));
        try {
            int n = 0;
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (e.isDirectory() || ++n > MAX_FILES) continue;
                if (e.getName().equals(LIST)) {
                    list = new JSONObject(Json.text(new FilterClose(z), 8 << 20));
                    continue;
                }
                String name = WebServer.clean(e.getName());
                if (!Boolean.FALSE.equals(Library.videoType(name))) continue;
                progress.at(n);
                rels.put(e.getName(), store(name, new FilterClose(z)));
            }
        } finally {
            Library.close(z);
            Library.get().scan();
        }
        if (rels.isEmpty()) throw new Library.StoreException("In dieser Datei ist keine Musik.");
        final JSONArray items = list == null ? new JSONArray() : list.getJSONArray("items");
        final String wanted = list == null ? "" : Library.clean(list.optString("name"));
        return Ui.onMain(() -> {
            Playlists all = Playlists.get();
            String name = wanted.isEmpty() ? "Geteilte Playlist" : wanted.substring(0, Math.min(60, wanted.length()));
            Playlists.Playlist p = all.create(name);
            for (int k = 2; p == null && k < 1000; k++) p = all.create(name + " (" + k + ")");
            if (p == null) return name;
            if (items.length() == 0) for (String rel : rels.values()) all.add(p, rel);
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.getJSONObject(i);
                String rel = rels.get(o.optString("file"));
                if (rel == null) continue;
                all.add(p, rel);
                Track t = Library.get().byRel(rel);
                if (t != null && Edits.get(rel) == null && !o.optString("title").isEmpty())
                    Library.get().edit(t, o.optString("title"), o.optString("artist"), o.optString("album"));
            }
            Library.get().touch();
            return p.name;
        });
    }

    /** Speichert ein Lied, außer es ist schon da; Ergebnis ist der Pfad in der Sammlung. */
    static String store(String name, InputStream in) throws IOException {
        Library lib = Library.get();
        File f = lib.store("", name, in, -1, k -> { });
        for (Track t : lib.list(false)) {
            if (!t.name.equalsIgnoreCase(name) || t.size != f.length() || t.file.equals(f) || !same(t.file, f)) continue;
            f.delete();
            return t.rel;
        }
        return "Music/" + f.getName();
    }

    private static boolean same(File a, File b) throws IOException {
        InputStream x = new BufferedInputStream(new FileInputStream(a), 65536), y = new BufferedInputStream(new FileInputStream(b), 65536);
        try {
            for (int c; (c = x.read()) == y.read(); ) if (c < 0) return true;
            return false;
        } finally {
            Library.close(x);
            Library.close(y);
        }
    }

    /** Ein Eintrag wird gelesen, die ZIP-Datei bleibt offen. */
    private static final class FilterClose extends java.io.FilterInputStream {
        FilterClose(InputStream in) { super(in); }
        @Override public void close() {}
    }

    // ---- Lesezugriff nur auf die Dateien, die gerade geteilt werden

    private File file(Uri u) throws FileNotFoundException {
        List<String> p = u.getPathSegments();
        if (p.size() == 3 && p.get(0).equals("song")) {
            Track t = Library.get().byId(p.get(1));
            if (t != null && t.file != null) return t.file;
        }
        if (p.size() == 2 && p.get(0).equals("list")) {
            File[] l = dir(getContext()).listFiles();
            if (l != null) for (File f : l) if (f.getName().equals(p.get(1))) return f;
        }
        throw new FileNotFoundException();
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public String getType(Uri u) {
        String n = String.valueOf(u.getLastPathSegment());
        return n.endsWith(".zip") ? "application/zip" : n.endsWith(".png") ? "image/png" : Boolean.TRUE.equals(Library.videoType(n)) ? "video/*" : WebServer.type(n);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri u, String[] projection, String selection, String[] args, String sort) {
        String[] cols = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor c = new MatrixCursor(cols);
        try {
            File f = file(u);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++)
                row[i] = cols[i].equals(OpenableColumns.DISPLAY_NAME) ? f.getName() : cols[i].equals(OpenableColumns.SIZE) ? (Object) f.length() : null;
            c.addRow(row);
        } catch (FileNotFoundException ignored) {
            // leere Antwort
        }
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
