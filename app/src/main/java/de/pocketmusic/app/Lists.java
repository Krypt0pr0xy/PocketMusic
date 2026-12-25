package de.pocketmusic.app;

import android.content.Context;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Alle Titellisten mit einem Schlüssel: songs, artist:…, album:…, folder:…, list:… (Playlist), auto:new, auto:top,
 * auto:recent, podcasts, radio. App, Android Auto und Sprachsuche benutzen dieselben. Nur im Hauptthread benutzen.
 */
final class Lists {
    static final String[] SORTS = {"Name", "Interpret", "Neueste zuerst", "Dauer", "Meistgespielt"};
    static final String[] AUTO = {"auto:new", "auto:recent", "auto:top"};
    private static final int AUTO_MAX = 100;

    private Lists() {}

    static String title(String key) {
        int i = key.indexOf(':');
        String name = i < 0 ? "" : key.substring(i + 1);
        switch (i < 0 ? key : key.substring(0, i)) {
            case "songs": return "Alle Titel";
            case "podcasts": return "Geladene Folgen";
            case "radio": return "Radio";
            case "auto": return name.equals("new") ? "Zuletzt hinzugefügt" : name.equals("top") ? "Meistgespielt" : "Zuletzt gehört";
            case "artist": return name.length() == 0 ? "Unbekannter Interpret" : name;
            case "album": return name.length() == 0 ? "Ohne Album" : name;
            case "folder": return name.length() == 0 ? "Hauptordner" : name;
            default: return name;
        }
    }

    /** Zu jedem Interpreten, Album oder Ordner ein Titel für das Cover */
    static Map<String, Track> samples(String type) {
        Map<String, Track> m = new java.util.HashMap<>();
        for (Track t : Library.get().list(false)) {
            String k = type + ":" + value(type, t);
            if (!m.containsKey(k)) m.put(k, t);
        }
        return m;
    }

    /** Bild zu einer Liste; first ist ihr erster Titel oder null */
    static void show(android.widget.ImageView v, String key, Track first, boolean big) {
        int icon = key.startsWith("artist:") ? R.drawable.ic_person : key.startsWith("folder:") ? R.drawable.ic_folder
                : key.equals("list:" + Playlists.FAVORITES) ? R.drawable.ic_favorite : key.equals("podcasts") ? R.drawable.ic_podcast
                : key.startsWith("list:") || key.startsWith("auto:") ? R.drawable.ic_playlist : R.drawable.ic_note;
        boolean fixed = key.equals("list:" + Playlists.FAVORITES) || key.startsWith("auto:") || key.equals("songs"); // eigenes Zeichen statt Cover
        Art.show(v, fixed ? null : first, key.startsWith("album:") ? title(key) : key, icon, big);
    }

    private static String folder(Track t) {
        int a = t.rel.indexOf('/'), b = t.rel.lastIndexOf('/');
        return b > a ? t.rel.substring(a + 1, b) : "";
    }

    private static String value(String type, Track t) {
        return type.equals("artist") ? t.artist : type.equals("album") ? t.album : folder(t);
    }

    /** type: artist, album oder folder. Liefert Schlüssel und Anzahl, nach Namen sortiert, Unbekanntes am Ende. */
    static List<Map.Entry<String, Integer>> groups(String type) {
        Map<String, Integer> m = new TreeMap<>((a, b) -> {
            if (a.isEmpty() != b.isEmpty()) return a.isEmpty() ? 1 : -1;
            int c = a.compareToIgnoreCase(b);
            return c != 0 ? c : a.compareTo(b);
        });
        for (Track t : type.equals("folder") ? Library.get().list(false) : Library.get().songs()) {
            String v = value(type, t);
            m.put(v, m.containsKey(v) ? m.get(v) + 1 : 1);
        }
        List<Map.Entry<String, Integer>> l = new ArrayList<>();
        for (Map.Entry<String, Integer> e : m.entrySet()) l.add(new java.util.AbstractMap.SimpleEntry<>(type + ":" + e.getKey(), e.getValue()));
        return l;
    }

    static List<Track> tracks(String key) {
        int i = key.indexOf(':');
        final String type = i < 0 ? key : key.substring(0, i), name = i < 0 ? "" : key.substring(i + 1);
        List<Track> out = new ArrayList<>();
        switch (type) {
            case "songs":
                return Library.get().songs();
            case "podcasts":
                for (Track t : Library.get().list(false)) if (Library.isPodcast(t)) out.add(t);
                sort(out, 2);
                return out;
            case "radio":
                return Radio.get().stations();
            case "list":
                Playlists.Playlist p = Playlists.get().find(name);
                return p == null ? out : Playlists.get().tracks(p);
            case "auto":
                for (Track t : Library.get().songs()) if (name.equals("new") || Stats.count(t.rel) > 0) out.add(t);
                if (name.equals("recent")) Collections.sort(out, by(t -> -Stats.last(t.rel)));
                else sort(out, name.equals("new") ? 2 : 4);
                return out.size() > AUTO_MAX ? new ArrayList<>(out.subList(0, AUTO_MAX)) : out;
            default:
                for (Track t : type.equals("folder") ? Library.get().list(false) : Library.get().songs())
                    if (value(type, t).equals(name)) out.add(t);
                if (type.equals("album")) Collections.sort(out, by(t -> t.no));
                return out;
        }
    }

    private interface Num { long of(Track t); }

    private static Comparator<Track> by(Num n) { return (a, b) -> Long.compare(n.of(a), n.of(b)); }

    /** Sortiert eine nach Namen sortierte Liste, bei Gleichstand bleibt der Name. */
    static void sort(List<Track> l, int mode) {
        if (mode == 1) Collections.sort(l, (a, b) -> a.artist.compareToIgnoreCase(b.artist));
        else if (mode == 2) Collections.sort(l, by(t -> -t.modified));
        else if (mode == 3) Collections.sort(l, by(t -> t.dur));
        else if (mode == 4) Collections.sort(l, by(t -> -Stats.count(t.rel)));
    }

    static int sortMode(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("sort", 0); }
    static void setSortMode(Context c, int m) { c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("sort", m).apply(); }

    // ---- Android Auto und Sprachsuche

    /** Kennung eines Titels in einer Liste: Schlüssel, Zeilenumbruch, Titel-ID (leer = von Anfang an) */
    static String id(String key, Track t) { return key + "\n" + (t == null ? "" : t.id); }

    static void play(String id) {
        int n = id.indexOf('\n');
        if (n < 0) return;
        List<Track> l = tracks(id.substring(0, n));
        String track = id.substring(n + 1);
        int start = 0;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(track)) start = i;
        if (track.isEmpty() && Player.get().shuffle() && !l.isEmpty()) start = (int) (Math.random() * l.size());
        Player.get().playList(l, start);
    }

    /** Titel, Interpret, Album, Playlist oder Sender; ohne Suchwort geht es einfach weiter. */
    static void playSearch(Context c, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.GERMANY);
        if (q.isEmpty()) {
            Player.get().playAny();
            return;
        }
        for (Playlists.Playlist p : Playlists.get().all()) {
            if (p.name.toLowerCase(Locale.GERMANY).equals(q) && !Playlists.get().tracks(p).isEmpty()) {
                Player.get().playList(Playlists.get().tracks(p), 0);
                return;
            }
        }
        List<Track> hits = search(q);
        if (hits.isEmpty()) Ui.toast(c, "Nichts gefunden zu „" + query + "“.");
        else Player.get().playList(hits, 0);
    }

    static List<Track> search(String q) {
        List<Track> best = new ArrayList<>(), rest = new ArrayList<>();
        List<Track> all = Library.get().list(false);
        all.addAll(Radio.get().stations());
        String[] words = q.toLowerCase(Locale.GERMANY).trim().split("\\s+");
        for (Track t : all) {
            String s = (t.display() + "\n" + t.artist + "\n" + t.album).toLowerCase(Locale.GERMANY);
            boolean ok = true;
            for (String w : words) ok &= s.contains(w);
            if (ok) (t.display().equalsIgnoreCase(q.trim()) || t.artist.equalsIgnoreCase(q.trim()) ? best : rest).add(t);
        }
        best.addAll(rest);
        return best;
    }
}
