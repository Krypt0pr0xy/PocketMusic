package de.pocketmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Album, Cover und Stil aus dem öffentlichen Musikverzeichnis von Apple. Gesendet werden nur Interpret und Titel. */
final class Catalog {
    /** Der Dienst erlaubt etwa 20 Anfragen in der Minute. */
    private static final long PAUSE_MS = 3200;
    private static final int SINGLE_MAX = 15;
    private static long last;

    static final class Song {
        String title = "", artist = "", album = "", genre = "", cover = "";
        int sec, tracks, no;
        String year = "";
    }

    private Catalog() {}

    /** Ergänzt Album, Stil und fehlende Cover aller Lieder eines Interpreten. */
    static void complete(Context c, Sorter.Group g, boolean albums) throws IOException {
        List<Sorter.Item> open = new ArrayList<>();
        for (Sorter.Item i : g.items) if (needs(c, i, albums)) open.add(i);
        if (open.isEmpty()) return;
        java.util.Map<String, Bitmap> covers = new java.util.HashMap<>();
        List<Song> all = search(g.name, 200);
        int asked = 0;
        for (Sorter.Item i : open) {
            Song s = match(all, g.name, i.title, i.track.dur);
            if (s == null && asked++ < SINGLE_MAX) s = match(search(g.name + " " + plain(i.title), 25), g.name, i.title, i.track.dur);
            if (s == null) continue;
            if (albums && i.album.isEmpty()) {
                i.album = s.album;
                i.no = s.no;
            }
            if (i.track.genre.isEmpty()) i.genre = s.genre;
            if (s.cover.isEmpty() || hasCover(c, i)) continue;
            Bitmap b = covers.get(s.cover);
            if (b == null) {
                b = Covers.fetch(s.cover, 700);
                if (b == null) continue;
                covers.clear(); // höchstens eines im Speicher
                covers.put(s.cover, b);
            }
            Covers.store(i.track, b);
        }
    }

    private static boolean hasCover(Context c, Sorter.Item i) { return Covers.load(c, i.track, 64) != null; }

    private static boolean needs(Context c, Sorter.Item i, boolean albums) { return (albums && i.album.isEmpty()) || !hasCover(c, i); }

    private static synchronized void pause() throws IOException {
        long wait = last + PAUSE_MS - android.os.SystemClock.elapsedRealtime();
        try {
            if (last > 0 && wait > 0) Thread.sleep(wait);
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
        last = android.os.SystemClock.elapsedRealtime();
    }

    /** Nicht im Hauptthread */
    static List<Song> search(String text, int limit) throws IOException {
        pause();
        String land = Locale.getDefault().getCountry();
        return parse(Json.text(Downloader.open("https://itunes.apple.com/search?media=music&entity=song&limit=" + limit
                + (land.matches("[A-Z]{2}") ? "&country=" + land : "") + "&term=" + Uri.encode(text)).getInputStream(), 4 << 20));
    }

    static List<Song> parse(String json) throws IOException {
        List<Song> l = new ArrayList<>();
        try {
            JSONArray a = new JSONObject(json).getJSONArray("results");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Song s = new Song();
                s.title = Library.clean(o.optString("trackName"));
                s.artist = Library.clean(o.optString("artistName"));
                s.album = Library.clean(o.optString("collectionName"));
                if (o.has("collectionArtistName")) s.album += "\n"; // Sampler
                s.genre = Library.clean(o.optString("primaryGenreName"));
                s.cover = o.optString("artworkUrl100").replace("100x100", "600x600");
                s.sec = o.optInt("trackTimeMillis") / 1000;
                s.tracks = o.optInt("trackCount");
                s.no = o.optInt("trackNumber");
                String date = o.optString("releaseDate");
                s.year = date.length() < 4 ? "" : date.substring(0, 4);
                if (!s.title.isEmpty()) l.add(s);
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return l;
    }

    /** Titel ohne Zusätze in Klammern und nach Bindestrichen */
    private static String plain(String title) {
        String s = title.replaceAll("\\s*[(\\[][^)\\]]*[)\\]]", "").replaceFirst("(?i)\\s+[-–]\\s+.*(remaster|live|mix|version|edit).*$", "").trim();
        return s.isEmpty() ? title : s;
    }

    /** Das Studioalbum zuerst; Sampler, Live-Alben und Singles nur, wenn nichts anderes passt. null = nichts Passendes */
    static Song match(List<Song> l, String artist, String title, int sec) {
        String a = Sorter.key(artist), t = Sorter.key(plain(title));
        boolean live = title.matches("(?i).*\\blive\\b.*");
        // Lieder aus vielen Jahren auf einem Album: eine Zusammenstellung
        java.util.Map<String, java.util.Set<String>> years = new java.util.HashMap<>();
        for (Song s : l) {
            java.util.Set<String> y = years.get(s.album);
            if (y == null) years.put(s.album, y = new java.util.HashSet<>());
            if (!s.year.isEmpty()) y.add(s.year);
        }
        Song best = null;
        int top = Integer.MIN_VALUE;
        for (Song s : l) {
            String x = Sorter.key(s.artist);
            if (!Sorter.key(plain(s.title)).equals(t) || !(x.equals(a) || x.startsWith(a + "and") || x.startsWith(a + "feat"))) continue;
            String album = s.album.toLowerCase(Locale.ROOT);
            int score = 0;
            if (s.album.endsWith("\n")) score -= 60;
            if (years.get(s.album).size() > 2) score -= 30;
            if ((s.title + " " + album).matches("(?s).*\\b(live|concert|tour|unplugged)\\b.*") != live) score -= 40;
            if (album.matches("(?s).*\\b(best of|greatest|hits|collection|essential|anthology|soundtrack|compilation|karaoke|tribute|ultimate|years|playlist|box|motion picture)\\b.*")) score -= 30;
            if (album.contains("- single") || (s.tracks > 0 && s.tracks < 5)) score -= 25;
            if (sec > 0 && s.sec > 0) score -= Math.min(20, Math.abs(sec - s.sec) / 3);
            if (score > top) {
                top = score;
                best = s;
            }
        }
        if (best == null) return null;
        Song s = new Song();
        s.title = best.title;
        s.artist = best.artist;
        s.genre = best.genre;
        s.cover = best.cover;
        s.sec = best.sec;
        s.no = best.no;
        s.year = best.year;
        s.album = album(best.album);
        return s;
    }

    /** „Back In Black (Remastered)“ und „Back In Black“ sind dasselbe Album. */
    static String album(String s) {
        return s.trim().replaceAll("(?i)\\s*[(\\[][^)\\]]*(remaster|deluxe|edition|version|bonus|expanded|anniversary|explicit)[^)\\]]*[)\\]]", "").replaceFirst("(?i)\\s+-\\s+(single|ep)$", "").trim();
    }
}
