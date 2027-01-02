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
 * auto:recent, auto:forgotten, auto:mix, podcasts, radio, online (Lieder aus dem Internet mit Herz). App, Android Auto und Sprachsuche benutzen dieselben. Nur im Hauptthread benutzen.
 */
final class Lists {
    static final String[] SORTS = {"Name", "Interpret", "Neueste zuerst", "Dauer", "Meistgespielt"};
    static final String[] AUTO = {"auto:mix", "auto:new", "auto:recent", "auto:top", "auto:forgotten"};
    private static final int AUTO_MAX = 100, SIMILAR_MAX = 40;
    private static final long FORGOTTEN_MS = 30L * 86400000;

    private Lists() {}

    static String title(String key) {
        int i = key.indexOf(':');
        String name = i < 0 ? "" : key.substring(i + 1);
        switch (i < 0 ? key : key.substring(0, i)) {
            case "songs": return "Alle Titel";
            case "podcasts": return "Geladene Folgen";
            case "radio": return "Radio";
            case "online": return "Online-Favoriten";
            case "auto": return name.equals("new") ? "Zuletzt hinzugefügt" : name.equals("top") ? "Meistgespielt" : name.equals("mix") ? "Dein Mix" : name.equals("forgotten") ? "Lange nicht gehört" : "Zuletzt gehört";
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
            case "online":
                return Discover.likes();
            case "list":
                Playlists.Playlist p = Playlists.get().find(name);
                return p == null ? out : Playlists.get().tracks(p);
            case "auto":
                if (name.equals("mix")) return mix();
                if (name.equals("forgotten")) {
                    long old = System.currentTimeMillis() - FORGOTTEN_MS;
                    for (Track t : Library.get().songs()) if (Stats.count(t.rel) > 0 && Stats.last(t.rel) < old) out.add(t);
                    Collections.sort(out, by(t -> Stats.last(t.rel)));
                    return out.size() > AUTO_MAX ? new ArrayList<>(out.subList(0, AUTO_MAX)) : out;
                }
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

    /** Lieder, die zu diesem passen: Interpret, Album, Stil, gemeinsame Playlist oder Ordner. Das Lied selbst steht vorne. */
    static List<Track> similar(final Track t, java.util.Random r) {
        final Map<Track, Double> score = new java.util.HashMap<>();
        List<java.util.Set<String>> lists = new ArrayList<>();
        for (Playlists.Playlist p : Playlists.get().all()) if (p.items.contains(t.rel)) lists.add(new java.util.HashSet<>(p.items));
        String artist = t.artist.isEmpty() ? "" : Sorter.key(t.artist);
        for (Track x : Library.get().songs()) {
            if (x.equals(t) || Recorder.own(x)) continue;
            double n = 0;
            if (!artist.isEmpty() && artist.equals(Sorter.key(x.artist))) n += 4;
            if (!t.genre.isEmpty() && t.genre.equalsIgnoreCase(x.genre)) n += 3;
            if (!t.album.isEmpty() && t.album.equalsIgnoreCase(x.album)) n += 1;
            if (!folder(t).isEmpty() && folder(t).equals(folder(x))) n += 2;
            for (java.util.Set<String> l : lists) if (l.contains(x.rel)) n += 2;
            if (n > 0) score.put(x, n + r.nextDouble() * 4); // etwas Zufall, sonst kommt immer dasselbe
        }
        List<Track> l = new ArrayList<>(score.keySet());
        Collections.sort(l, (a, b) -> Double.compare(score.get(b), score.get(a)));
        if (l.size() > SIMILAR_MAX) l = new ArrayList<>(l.subList(0, SIMILAR_MAX));
        l.add(0, t);
        return l;
    }

    /** Aus den Lieblingen und dem, was dazu passt; jeden Tag anders */
    private static List<Track> mix() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        java.util.Random r = new java.util.Random(c.get(java.util.Calendar.YEAR) * 1000L + c.get(java.util.Calendar.DAY_OF_YEAR));
        List<Track> top = tracks("auto:top");
        if (top.size() < 5) return new ArrayList<>(); // noch zu wenig gehört
        if (top.size() > 30) top = top.subList(0, 30);
        Collections.shuffle(top, r);
        java.util.LinkedHashSet<Track> out = new java.util.LinkedHashSet<>();
        for (Track t : top.subList(0, 5)) {
            List<Track> l = similar(t, r);
            out.addAll(l.subList(0, Math.min(8, l.size())));
        }
        List<Track> l = new ArrayList<>(out);
        Collections.shuffle(l, r);
        return l;
    }

    /** Spielt ähnliche Lieder. Läuft das Lied schon, geht es ohne Unterbrechung weiter. */
    static void playSimilar(Context c, Track t) {
        List<Track> l = similar(t, new java.util.Random());
        if (l.size() == 1) {
            Ui.toast(c, "Noch nichts Ähnliches gefunden. „Lieder ordnen“ ergänzt Interpret und Stil.");
            return;
        }
        if (t.equals(Player.get().current())) {
            Player.get().follow(l.subList(1, l.size()));
            Ui.toast(c, (l.size() - 1) + " ähnliche Lieder kommen als Nächstes.");
        } else Player.get().playList(l, 0);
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
