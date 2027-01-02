package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Stile und Empfehlungen für Lieder aus dem Internet. Was jemand mag, steht nur auf dem Handy: gewählte Stile, Herzen und zuletzt Gehörtes.
 * Außer {@link #load} und {@link #songs} nur im Hauptthread benutzen.
 */
final class Discover {
    static final class Style {
        final String name;
        /** Stilrichtung bei Audius oder mit „?“ davor ein Suchwort; radio = Schlagwort im Senderverzeichnis */
        private final String source, radio;

        Style(String name, String source, String radio) {
            this.name = name;
            this.source = source;
            this.radio = radio;
        }
    }

    static final Style[] STYLES = {
            new Style("Synthwave", "?synthwave", "synthwave"), new Style("Darksynth", "?darksynth", "darksynth"), new Style("Cyberpunk", "?cyberpunk", "cyberpunk"),
            new Style("Techno", "Techno", "techno"), new Style("House", "House", "house"), new Style("Trance", "Trance", "trance"),
            new Style("Psytrance", "?psytrance", "psytrance"), new Style("Hardstyle", "Hardstyle", "hardstyle"), new Style("Drum & Bass", "Drum & Bass", "drum and bass"),
            new Style("Dubstep", "Dubstep", "dubstep"), new Style("Phonk", "?phonk", "phonk"), new Style("Lo-Fi", "Lo-Fi", "lofi"),
            new Style("Chillout", "?chillout", "chillout"), new Style("Ambient", "Ambient", "ambient"), new Style("Chiptune", "?chiptune", "chiptune"),
            new Style("Hip-Hop", "Hip-Hop/Rap", "hip hop"), new Style("R&B", "R&B/Soul", "rnb"), new Style("Pop", "Pop", "pop"),
            new Style("Rock", "Rock", "rock"), new Style("Metal", "Metal", "metal"), new Style("Punk", "Punk", "punk"),
            new Style("Alternative", "Alternative", "alternative"), new Style("Jazz", "Jazz", "jazz"), new Style("Blues", "Blues", "blues"),
            new Style("Funk", "Funk", "funk"), new Style("Disco", "Disco", "disco"), new Style("Reggae", "Reggae", "reggae"),
            new Style("Latin", "Latin", "latin"), new Style("Country", "Country", "country"), new Style("Klassik", "Classical", "classical"),
            new Style("Filmmusik", "Soundtrack", "soundtrack")};

    /** Eine Reihe auf „Für dich“ */
    static final class Shelf {
        final String title;
        /** Ziel von „Alle“: Stil oder Künstler, sonst null */
        final Style style;
        final Track artist;
        final List<Track> items;

        Shelf(String title, Style style, Track artist, List<Track> items) {
            this.title = title;
            this.style = style;
            this.artist = artist;
            this.items = items;
        }
    }

    private static final int RECENT = 200, QUEUE = 300, LIKES = 1000;
    private static SharedPreferences prefs;
    private static File likesFile, recentFile, queueFile;
    private static List<Track> likes = new ArrayList<>(), recent = new ArrayList<>(), queue = new ArrayList<>();

    private Discover() {}

    static void init(Context c) {
        prefs = c.getSharedPreferences("discover", Context.MODE_PRIVATE);
        likes = read(likesFile = new File(c.getFilesDir(), "online.json"));
        recent = read(recentFile = new File(c.getFilesDir(), "online-recent.json"));
        queue = read(queueFile = new File(c.getFilesDir(), "online-queue.json"));
    }

    private static List<Track> read(File f) {
        List<Track> l = new ArrayList<>();
        JSONArray a = Json.load(f);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !Audius.own(o.optString("url"))) continue;
            Track t = new Track(o.optString("url"), o.optString("title"), o.optString("artist"), o.optInt("dur"), false);
            t.image = o.optString("image");
            t.genre = o.optString("genre");
            t.artistId = o.optString("artistId");
            t.web = o.optString("web");
            l.add(t);
        }
        return l;
    }

    private static void write(File f, List<Track> l) {
        JSONArray a = new JSONArray();
        try {
            for (Track t : l) a.put(new JSONObject().put("url", t.url).put("title", t.title).put("artist", t.artist).put("dur", t.dur).put("image", t.image)
                    .put("genre", t.genre).put("artistId", t.artistId).put("web", t.web));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        Json.save(f, a);
    }

    private static void first(List<Track> l, Track t, int max) {
        l.remove(t);
        l.add(0, t);
        while (l.size() > max) l.remove(l.size() - 1);
    }

    // ---- Was jemand mag

    static List<Track> likes() { return new ArrayList<>(likes); }
    static boolean liked(Track t) { return likes.contains(t); }

    static void toggle(Track t) {
        if (!likes.remove(t)) first(likes, t, LIKES);
        write(likesFile, likes);
    }

    static void heard(Track t) {
        first(recent, t, RECENT);
        write(recentFile, recent);
    }

    /** Merkt die Lieder der Warteschlange, damit es nach einem Neustart weitergeht. */
    static void queued(List<Track> order) {
        List<Track> l = new ArrayList<>();
        for (Track t : order) if (t.song && l.size() < QUEUE) l.add(t);
        if (l.equals(queue)) return;
        queue = l;
        write(queueFile, l);
    }

    static Track find(String url) {
        for (List<Track> l : java.util.Arrays.asList(queue, likes, recent)) for (Track t : l) if (t.url.equals(url)) return t;
        return null;
    }

    static Set<String> chosen() { return new HashSet<>(prefs.getStringSet("styles", new HashSet<>())); }

    static void choose(Set<String> names) { prefs.edit().putStringSet("styles", new HashSet<>(names)).apply(); }

    /** Diesen Künstler nicht mehr vorschlagen */
    static void block(Track t) {
        Set<String> s = blocked();
        s.add(t.artistId);
        prefs.edit().putStringSet("blocked", s).apply();
    }

    private static Set<String> blocked() { return new HashSet<>(prefs.getStringSet("blocked", new HashSet<>())); }

    static Style style(String name) {
        for (Style s : STYLES) if (s.name.equals(name)) return s;
        return null;
    }

    /** Stil zu einer Angabe wie „Hip-Hop/Rap“ oder „Melodic Techno“, sonst null */
    static Style match(String genre) {
        if (genre.isEmpty()) return null;
        String g = genre.toLowerCase(Locale.US);
        for (Style s : STYLES) if (g.equals(s.name.toLowerCase(Locale.US)) || g.equals(s.source.toLowerCase(Locale.US))) return s;
        for (Style s : STYLES) if (g.contains(s.name.toLowerCase(Locale.US)) || g.contains(s.radio)) return s;
        return null;
    }

    private static void score(Map<Style, Double> m, String genre, double n) {
        Style s = match(genre);
        if (s != null) m.put(s, (m.containsKey(s) ? m.get(s) : 0) + n);
    }

    /** Die passendsten Stile: gewählt, mit Herz, online gehört und aus der eigenen Musik. Täglich etwas anders gemischt */
    static List<Style> taste(int max, Random r) {
        final Map<Style, Double> m = new LinkedHashMap<>();
        for (String s : chosen()) score(m, s, 8);
        for (Track t : likes) score(m, t.genre, 2);
        for (Track t : recent) score(m, t.genre, 0.5);
        for (Track t : Library.get().songs()) if (!t.genre.isEmpty() && Stats.count(t.rel) > 0) score(m, t.genre, Math.min(3, Stats.count(t.rel) * 0.3));
        for (Map.Entry<Style, Double> e : m.entrySet()) e.setValue(Math.min(20, e.getValue()) * (0.5 + r.nextDouble()));
        List<Style> l = new ArrayList<>(m.keySet());
        Collections.sort(l, (a, b) -> Double.compare(m.get(b), m.get(a)));
        return l.size() > max ? new ArrayList<>(l.subList(0, max)) : l;
    }

    // ---- Empfehlungen

    /** Was {@link #load} im Hintergrund braucht */
    static final class Plan {
        final List<Style> styles;
        final List<Track> seeds = new ArrayList<>();
        final Set<String> blocked = blocked();
        final Set<Track> known = new HashSet<>(recent);
        final Random random;

        /** round: bei jedem Neuladen eine andere Zahl */
        Plan(int round) {
            Calendar c = Calendar.getInstance();
            random = new Random((c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR)) * 100 + round);
            styles = taste(5, random);
            Set<String> artists = new HashSet<>();
            List<Track> l = new ArrayList<>(likes.subList(0, Math.min(40, likes.size())));
            Collections.shuffle(l, random);
            l.addAll(recent.subList(0, Math.min(20, recent.size())));
            for (Track t : l) if (seeds.size() < 2 && !t.artistId.isEmpty() && !blocked.contains(t.artistId) && artists.add(t.artistId)) seeds.add(t);
        }

        boolean empty() { return styles.isEmpty() && seeds.isEmpty(); }
    }

    /** Lieder eines Stils. Nicht im Hauptthread */
    static List<Track> songs(Style s) throws IOException {
        List<Track> l = s.source.startsWith("?") ? Audius.word(s.source.substring(1)) : Audius.genre(s.source);
        for (Track t : l) t.genre = s.name;
        return l;
    }

    static List<Track> stations(Style s) throws IOException { return Radio.tag(s.radio); }

    /** Gemischt, aber Beliebtes (steht vorne) eher zuerst; schon Gehörtes ans Ende, Ausgeblendetes weg */
    static List<Track> fresh(List<Track> l, Set<String> blocked, Set<Track> known, Random r) {
        List<Track> a = new ArrayList<>(), b = new ArrayList<>();
        final Map<Track, Double> at = new HashMap<>();
        for (int i = 0; i < l.size(); i++) at.put(l.get(i), (i + 5) * r.nextDouble());
        for (Track t : l) if (!blocked.contains(t.artistId)) (known.contains(t) ? b : a).add(t);
        Collections.sort(a, (x, y) -> Double.compare(at.get(x), at.get(y)));
        a.addAll(b);
        return a;
    }

    /** Reihen für „Für dich“, die erste ist der Mix. Einzelne Ausfälle werden übergangen. Nicht im Hauptthread */
    static List<Shelf> load(Plan p) throws IOException {
        List<Shelf> out = new ArrayList<>();
        List<Track> radio = new ArrayList<>();
        IOException last = null;
        for (Track t : p.seeds) {
            try {
                List<Track> l = new ArrayList<>();
                List<String> ids = new ArrayList<>(Audius.related(t.artistId).keySet());
                Collections.shuffle(ids, p.random);
                for (String id : ids.subList(0, Math.min(4, ids.size()))) {
                    List<Track> x = Audius.artist(id);
                    l.addAll(x.subList(0, Math.min(4, x.size())));
                }
                l = fresh(l, p.blocked, p.known, p.random);
                if (!l.isEmpty()) out.add(new Shelf("Weil du " + t.artist + " hörst", null, t, l));
            } catch (IOException e) {
                last = e;
            }
        }
        int at = 0;
        for (Style s : p.styles) {
            try {
                List<Track> l = fresh(songs(s), p.blocked, p.known, p.random);
                if (!l.isEmpty()) out.add(at++, new Shelf(s.name, s, null, l));
            } catch (IOException e) {
                last = e;
            }
            try {
                List<Track> l = stations(s);
                radio.addAll(l.subList(0, Math.min(3, l.size())));
            } catch (IOException e) {
                last = e;
            }
        }
        if (out.isEmpty() && radio.isEmpty() && last != null) throw last;
        Set<Track> mix = new LinkedHashSet<>();
        for (int i = 0; i < 15; i++) for (Shelf s : out) if (i < s.items.size()) mix.add(s.items.get(i));
        if (!mix.isEmpty()) out.add(0, new Shelf("Dein Online-Mix", null, null, new ArrayList<>(mix)));
        if (!radio.isEmpty()) out.add(new Shelf("Sender für dich", null, null, new ArrayList<>(new LinkedHashSet<>(radio))));
        return out;
    }
}
