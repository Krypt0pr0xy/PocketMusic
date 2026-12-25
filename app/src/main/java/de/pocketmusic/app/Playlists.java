package de.pocketmusic.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Playlists, gespeichert als JSON. Nur im Hauptthread benutzen. */
final class Playlists {
    static final String FAVORITES = "Favoriten";
    private static final Playlists INSTANCE = new Playlists();

    static final class Playlist {
        String name;
        final List<String> items = new ArrayList<>();

        Playlist(String name) { this.name = name; }
    }

    private File file;
    private final List<Playlist> lists = new ArrayList<>();

    static Playlists get() { return INSTANCE; }

    void init(Context c) {
        file = new File(c.getFilesDir(), "playlists.json");
        lists.clear();
        if (!load(file)) {
            lists.clear();
            load(new File(file.getPath() + ".tmp"));
        }
        if (find(FAVORITES) == null) lists.add(0, new Playlist(FAVORITES));
    }

    List<Playlist> all() { return new ArrayList<>(lists); }

    Playlist find(String name) {
        for (Playlist p : lists) if (p.name.equalsIgnoreCase(name)) return p;
        return null;
    }

    /** null, wenn der Name leer oder vergeben ist */
    Playlist create(String name) {
        name = name.trim();
        if (name.length() == 0 || find(name) != null) return null;
        Playlist p = new Playlist(name);
        lists.add(p);
        save();
        return p;
    }

    boolean rename(Playlist p, String name) {
        name = name.trim();
        Playlist other = find(name);
        if (name.length() == 0 || isFavorites(p) || (other != null && other != p)) return false;
        p.name = name;
        save();
        return true;
    }

    void delete(Playlist p) {
        if (isFavorites(p)) return;
        lists.remove(p);
        save();
    }

    static boolean isFavorites(Playlist p) { return FAVORITES.equals(p.name); }

    void add(Playlist p, String rel) {
        if (p.items.contains(rel)) return;
        p.items.add(rel);
        save();
    }

    void remove(Playlist p, String rel) {
        if (p.items.remove(rel)) save();
    }

    /** Verschiebt einen Titel um „by“ Plätze. */
    void move(Playlist p, String rel, int by) {
        int i = p.items.indexOf(rel), to = i + by;
        // Dateien, die gerade fehlen (microSD entfernt), überspringen
        while (to >= 0 && to < p.items.size() && Library.get().byRel(p.items.get(to)) == null) to += by;
        if (i < 0 || to < 0 || to >= p.items.size()) return;
        p.items.add(to, p.items.remove(i));
        save();
    }

    /** Verschiebt einen Titel vor oder hinter einen anderen. */
    void place(Playlist p, String rel, String next, boolean before) {
        if (rel.equals(next) || !p.items.contains(next) || !p.items.remove(rel)) return;
        p.items.add(p.items.indexOf(next) + (before ? 0 : 1), rel);
        save();
    }

    boolean isFavorite(String rel) { return find(FAVORITES).items.contains(rel); }

    void toggleFavorite(String rel) {
        Playlist f = find(FAVORITES);
        if (f.items.contains(rel)) remove(f, rel);
        else add(f, rel);
    }

    /** Dateien liegen jetzt woanders: alter Pfad -> neuer */
    void moved(java.util.Map<String, String> rels) {
        boolean changed = false;
        for (Playlist p : lists) {
            for (int i = 0; i < p.items.size(); i++) {
                String to = rels.get(p.items.get(i));
                if (to == null) continue;
                if (p.items.contains(to)) p.items.remove(i--); // steht schon in der Liste
                else p.items.set(i, to);
                changed = true;
            }
        }
        if (changed) save();
    }

    void forget(String rel) {
        boolean changed = false;
        for (Playlist p : lists) changed |= p.items.remove(rel);
        if (changed) save();
    }

    List<Library.Track> tracks(Playlist p) {
        List<Library.Track> l = new ArrayList<>();
        for (String rel : p.items) {
            Library.Track t = Library.get().byRel(rel);
            if (t != null) l.add(t);
        }
        return l;
    }

    private boolean load(File f) {
        if (!f.exists()) return false;
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
            JSONArray a = new JSONArray(new String(b, 0, n, Library.UTF8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Playlist p = new Playlist(o.getString("name"));
                JSONArray items = o.getJSONArray("items");
                for (int k = 0; k < items.length(); k++) p.items.add(items.getString(k));
                lists.add(p);
            }
            return true;
        } catch (IOException | JSONException e) {
            return false;
        } finally {
            Library.close(in);
        }
    }

    private void save() {
        File tmp = new File(file.getPath() + ".tmp");
        FileOutputStream out = null;
        try {
            JSONArray a = new JSONArray();
            for (Playlist p : lists) a.put(new JSONObject().put("name", p.name).put("items", new JSONArray(p.items)));
            out = new FileOutputStream(tmp);
            out.write(a.toString().getBytes(Library.UTF8));
            out.getFD().sync();
            out.close();
            out = null;
            tmp.renameTo(file);
        } catch (IOException | JSONException e) {
            android.util.Log.e("PocketMusic", "Playlists nicht gespeichert", e);
        } finally {
            Library.close(out);
        }
    }
}
