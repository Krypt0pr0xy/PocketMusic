package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Räumt Lieder auf: liest „Interpret - Titel“, fasst Schreibweisen zusammen (acdcVEVO = AC/DC), ergänzt Album und Cover
 * und legt die Dateien in Ordner. Der letzte Lauf lässt sich rückgängig machen.
 */
final class Sorter {
    /** Ordner: je Interpret, je Interpret und Album, nicht verschieben */
    static final int F_ARTIST = 0, F_ALBUM = 1, F_KEEP = 2;
    /** Alben: ursprüngliche, eines je Interpret, unverändert */
    static final int A_ORIGINAL = 0, A_ONE = 1, A_KEEP = 2;
    private static final int CHUNK = 25;

    /** Was mit einem Lied geschieht */
    static final class Item {
        final Track track;
        String title, artist, album, genre = "", cover = "";
        /** Interpret nur aus dem Kanalnamen geraten, taugt nicht als Schreibweise */
        boolean guessed;
        int no;

        Item(Track t) {
            track = t;
            title = t.display();
            artist = t.artist;
            album = t.album;
        }

        boolean changed() { return !title.equals(track.display()) || !artist.equals(track.artist) || !album.equals(track.album); }
    }

    /** Alle Lieder eines Interpreten; name leer = nicht erkannt */
    static final class Group {
        String name;
        final List<Item> items = new ArrayList<>();
        boolean on = true;

        Group(String name) { this.name = name; }
    }

    private static final Pattern DASH = Pattern.compile("^(.{1,80}?)\\s+[-–—~|]\\s+(.+)$"),
            JUNK = Pattern.compile("(?i)\\s*[(\\[{][^()\\[\\]{}]*\\b(official|offiziell\\w*|videoclip|video|clip|audio|lyrics?|lyric video|songtext|visuali[sz]er|hd|hq|uhd|4k|1080p|720p|high quality|with lyrics|m/?v|explicit|free download)\\b[^()\\[\\]{}]*[)\\]}]"),
            TAIL = Pattern.compile("(?i)\\s*[-–|,]?\\s+(official\\s+(music\\s+|lyric\\s+)?(video|audio)|lyric video|music video|with lyrics|hd|hq|4k)\\s*$"),
            YOUTUBE_ID = Pattern.compile("\\s*\\[[\\w-]{11}\\]\\s*$"),
            FEAT = Pattern.compile("(?i)^(.+?)\\s*[(\\[]?\\b(?:feat\\.?|ft\\.?|featuring)\\s+([^)\\]]+)[)\\]]?\\s*$"),
            UNKNOWN = Pattern.compile("(?i)<?unknown>?( artist)?|unbekannt(er (interpret|künstler))?|various artists|verschiedene( interpreten)?|n/?a|youtube");

    private Sorter() {}

    /** Vergleichsform: ohne Akzente, Zeichen, Leerstellen und „The“ */
    static String key(String s) {
        String k = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replace("&", "and").replaceFirst("^the\\s+", "").replaceAll("[^\\p{L}\\p{N}]+", "");
        return k.isEmpty() ? s.trim().toLowerCase(Locale.ROOT) : k;
    }

    static String title(String s) {
        String t = s.indexOf(' ') < 0 ? s.replace('_', ' ') : s;
        t = YOUTUBE_ID.matcher(t).replaceFirst("");
        t = JUNK.matcher(t).replaceAll("");
        for (String old = ""; !old.equals(t); ) {
            old = t;
            t = TAIL.matcher(t).replaceFirst("");
        }
        t = t.replaceAll("\\s+", " ").trim();
        if (t.length() > 2 && t.matches("^[\"„“»'].*[\"“”«']$")) t = t.substring(1, t.length() - 1).trim();
        return t.isEmpty() ? s.trim() : t;
    }

    private static boolean channel(String artist) { return artist.matches("(?i).*(vevo|\\s[-–]\\sTopic|\\bofficial\\b|\\bofficiel\\b|\\boffiziell\\b|\\bchannel\\b|\\brecords?\\b).*"); }

    /** Name eines Kanals ohne Beiwerk */
    static String artist(String s) {
        String a = s.replaceFirst("(?i)\\s+[-–]\\s+Topic\\s*$", "").replaceAll("(?i)\\s*[(\\[]?\\b(official|officiel|offiziell)(\\s+(channel|music|artist|video))?\\b[)\\]]?", "").trim();
        if (a.matches("(?i).+vevo")) {
            a = a.substring(0, a.length() - 4).trim();
            if (a.indexOf(' ') < 0) a = a.replaceAll("(?<=\\p{Ll})(?=\\p{Lu})", " "); // TaylorSwiftVEVO
        }
        return UNKNOWN.matcher(a).matches() ? "" : a.replaceAll("\\s+", " ");
    }

    /** Teilt alle Lieder nach Interpreten auf. Ändert noch nichts. */
    static List<Group> plan(List<Track> tracks) {
        List<Item> items = new ArrayList<>();
        // Wie oft steht derselbe Name vorne? Ab zwei Liedern ist es ein Interpret.
        Map<String, Integer> fronts = new HashMap<>(), artists = new HashMap<>();
        for (Track t : tracks) {
            if (Recorder.own(t)) continue;
            Matcher m = DASH.matcher(raw(t));
            if (m.find()) add(fronts, key(front(m.group(1))));
            if (!artist(t.artist).isEmpty() && !channel(t.artist)) add(artists, key(artist(t.artist)));
        }
        for (Track t : tracks) if (!Recorder.own(t)) items.add(read(t, fronts, artists)); // Aufnahmen bleiben, wo sie sind
        Map<String, Map<String, Integer>> names = new HashMap<>();
        for (Item i : items) {
            Map<String, Integer> n = names.get(key(i.artist));
            if (n == null) names.put(key(i.artist), n = new LinkedHashMap<>());
            n.put(i.artist, (n.containsKey(i.artist) ? n.get(i.artist) : 0) + (i.guessed ? 1 : 1000));
        }
        Map<String, Group> groups = new HashMap<>();
        List<Group> out = new ArrayList<>();
        for (Item i : items) {
            String k = key(i.artist);
            Group g = groups.get(k);
            if (g == null) {
                groups.put(k, g = new Group(best(names.get(k))));
                g.on = !g.name.isEmpty();
                out.add(g);
            }
            i.artist = g.name;
            g.items.add(i);
        }
        Collections.sort(out, (a, b) -> a.name.isEmpty() != b.name.isEmpty() ? a.name.isEmpty() ? 1 : -1 : a.name.compareToIgnoreCase(b.name));
        return out;
    }

    private static void add(Map<String, Integer> m, String k) { m.put(k, m.containsKey(k) ? m.get(k) + 1 : 1); }

    private static String front(String s) {
        Matcher f = FEAT.matcher(s);
        return artist(f.find() ? f.group(1) : s);
    }

    /** Titel ohne Beiwerk; bei Dateinamen auch ohne Nummer davor */
    private static String raw(Track t) {
        String s = title(t.display());
        return t.title.isEmpty() ? s.replaceFirst("^\\d{1,3}\\s*[.)_-]+\\s*(?=\\p{L})|^0\\d\\s+(?=\\p{L})", "") : s;
    }

    private static Item read(Track t, Map<String, Integer> fronts, Map<String, Integer> artists) {
        Item i = new Item(t);
        String raw = raw(t), tag = artist(t.artist);
        i.title = raw;
        i.artist = tag;
        i.guessed = channel(t.artist);
        Matcher m = DASH.matcher(raw);
        if (m.find()) {
            String left = front(m.group(1)), right = m.group(2).trim(), l = key(left), a = key(tag);
            boolean same = !tag.isEmpty() && (l.equals(a) || l.startsWith(a) || a.startsWith(l));
            boolean reversed = !tag.isEmpty() && !same && key(right).equals(a);
            if (reversed) i.title = m.group(1).trim();
            else if (!left.isEmpty() && (tag.isEmpty() || i.guessed || same || fronts.get(l) > 1 || artists.containsKey(l))) {
                i.artist = same && !i.guessed && !l.equals(a) ? tag : left;
                i.guessed = false;
                i.title = title(right);
                Matcher f = FEAT.matcher(m.group(1));
                if (f.find() && !FEAT.matcher(i.title).find()) i.title += " (feat. " + f.group(2).trim() + ")";
            }
        }
        Matcher f = FEAT.matcher(i.artist); // Gast im Interpreten-Feld
        if (f.find()) {
            i.artist = f.group(1).trim();
            if (!FEAT.matcher(i.title).find()) i.title += " (feat. " + f.group(2).trim() + ")";
        }
        return i;
    }

    /** Häufigste Schreibweise; bei Gleichstand die mit Großbuchstaben und Zeichen */
    private static String best(Map<String, Integer> names) {
        String best = "";
        int top = -1;
        for (Map.Entry<String, Integer> e : names.entrySet()) {
            String n = e.getKey();
            int score = e.getValue() * 10 + (n.equals(n.toLowerCase(Locale.ROOT)) ? 0 : 5) + (n.length() > key(n).length() ? 2 : 0) - (n.length() > 4 && n.equals(n.toUpperCase(Locale.ROOT)) ? 3 : 0);
            if (score > top) {
                top = score;
                best = n;
            }
        }
        return best;
    }

    // ---- Ausführen

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sorter", Context.MODE_PRIVATE); }

    private static volatile String state = "";
    private static volatile boolean busy, stop;

    static String state() { return state; }
    static boolean busy() { return busy; }
    static void stop() { stop = true; }

    private static boolean goes(Item i, int mode) {
        if (mode == F_KEEP) return false;
        String to = folder(i, mode), from = folder(i.track);
        return !from.equals(to) && !(mode == F_ARTIST && from.startsWith(to + "/"));
    }

    /** Gibt es an diesem Lied noch etwas zu tun? */
    static boolean open(Item i, int folders, int albums, boolean online) {
        return i.artist.isEmpty() || i.changed() || goes(i, folders) || (albums == A_ONE ? !i.album.equals(i.artist) : albums == A_ORIGINAL && online && i.album.isEmpty());
    }

    static String folder(Item i, int mode) {
        String a = PhoneMusicActivity.part(i.artist, "Unbekannter Interpret");
        return mode == F_ALBUM ? a + "/" + PhoneMusicActivity.part(i.album, "Ohne Album") : a;
    }

    /** Unterordner, in dem die Datei jetzt liegt */
    static String folder(Track t) {
        int a = t.rel.indexOf('/'), b = t.rel.lastIndexOf('/');
        return b > a ? t.rel.substring(a + 1, b) : "";
    }

    /** Im Hintergrund; quiet: ohne Meldung, für neue Lieder */
    static void start(final Context ctx, final List<Group> groups, final int folders, final int albums, final boolean online, final boolean quiet) {
        if (busy) return;
        busy = true;
        stop = false;
        state = "Beginnt …";
        final Context c = ctx.getApplicationContext();
        final long begin = System.currentTimeMillis();
        new Thread(() -> {
            int done = 0, moved = 0;
            boolean offline = false;
            JSONArray undo = new JSONArray();
            try {
                List<Group> todo = new ArrayList<>();
                for (Group g : groups) if (g.on && !g.name.isEmpty()) todo.add(g);
                for (int n = 0; n < todo.size() && !stop; n++) {
                    Group g = todo.get(n);
                    if (online && !offline) {
                        state = (n + 1) + " von " + todo.size() + ": " + g.name + "\nSucht Alben und Cover …";
                        try {
                            Catalog.complete(c, g, albums == A_ORIGINAL);
                        } catch (IOException | RuntimeException e) {
                            android.util.Log.w("PocketMusic", "Musikverzeichnis nicht erreichbar", e);
                            offline = true;
                        }
                    }
                    state = (n + 1) + " von " + todo.size() + ": " + g.name;
                    Map<Track, String> move = new LinkedHashMap<>();
                    for (Item i : g.items) {
                        if (albums == A_ONE) i.album = i.artist;
                        else if (albums == A_KEEP) i.album = i.track.album;
                        String[] old = Edits.get(i.track.rel);
                        boolean goes = goes(i, folders);
                        if (!i.changed() && i.genre.isEmpty() && !goes) continue;
                        undo.put(new JSONObject().put("rel", i.track.rel).put("dir", folder(i.track)).put("old", old == null ? JSONObject.NULL : android.text.TextUtils.join("\n", old)));
                        if (goes) move.put(i.track, folder(i, folders));
                        if (i.changed() || !i.genre.isEmpty()) Library.get().edit(i.track, i.title, i.artist, i.album, i.genre, i.no);
                        done++;
                    }
                    Map<String, String> rels = move(move);
                    moved += rels.size();
                    for (int k = 0; k < undo.length(); k++) {
                        JSONObject o = undo.getJSONObject(k);
                        String now = rels.get(o.getString("rel"));
                        if (now != null && !o.has("now")) o.put("now", now);
                    }
                    if (!quiet || done > 0) Json.save(undoFile(c), undo); // nach jedem Interpreten, falls die App beendet wird
                }
                prefs(c).edit().putLong("since", begin).apply();
                state = done == 0 ? "Alles ist schon sortiert." : done + " Lieder sortiert" + (moved > 0 ? ", " + moved + " in Ordner gelegt" : "") + "."
                        + (offline ? "\nOhne Internet: Alben und Cover fehlen noch. Später einfach noch einmal sortieren." : "");
            } catch (JSONException | RuntimeException e) {
                android.util.Log.e("PocketMusic", "Sortieren fehlgeschlagen", e);
                state = "Das Sortieren ist fehlgeschlagen.";
            } finally {
                busy = false;
                Library.get().touch();
                Ui.MAIN.post(() -> Player.get().edited());
            }
        }, "sorter").start();
    }

    private static Map<String, String> move(Map<Track, String> todo) {
        Map<String, String> all = new HashMap<>();
        Map<Track, String> part = new LinkedHashMap<>();
        for (Map.Entry<Track, String> e : todo.entrySet()) {
            part.put(e.getKey(), e.getValue());
            if (part.size() < CHUNK) continue;
            all.putAll(Library.get().move(part));
            part.clear();
        }
        if (!part.isEmpty()) all.putAll(Library.get().move(part));
        return all;
    }

    private static File undoFile(Context c) { return new File(c.getFilesDir(), "sorter.json"); }

    static boolean canUndo(Context c) { return !busy && undoFile(c).exists(); }

    /** Nimmt Namen und Ordner des letzten Laufs zurück; geholte Cover bleiben. */
    static void undo(Context ctx) {
        if (busy) return;
        busy = true;
        state = "Macht rückgängig …";
        final Context c = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                JSONArray a = Json.load(undoFile(c));
                Map<Track, String> move = new LinkedHashMap<>();
                int n = 0;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Track t = Library.get().byRel(o.optString("now", o.getString("rel")));
                    if (t == null) continue;
                    n++;
                    Library.get().restore(t, o.isNull("old") ? null : o.getString("old").split("\n", -1));
                    if (o.has("now")) move.put(t, o.getString("dir"));
                }
                move(move);
                undoFile(c).delete();
                state = n + " Lieder sind wieder wie vorher.";
            } catch (JSONException | RuntimeException e) {
                android.util.Log.e("PocketMusic", "Rückgängig fehlgeschlagen", e);
                state = "Das hat nicht geklappt.";
            } finally {
                busy = false;
                Library.get().touch();
                Ui.MAIN.post(() -> Player.get().edited());
            }
        }, "sorter").start();
    }

    /** Beim Öffnen der App: Lieder, die seit dem letzten Lauf dazukamen, mit denselben Einstellungen sortieren. */
    static void auto(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("auto", false) || busy || ImportActivity.busy() || Downloader.get().current() != null || WebServer.get().isRunning()) return;
        long since = p.getLong("since", 0);
        List<Track> all = Library.get().songs();
        for (Track t : all) if (!t.meta) return; // Angaben werden noch gelesen, beim nächsten Mal
        List<Group> groups = new ArrayList<>();
        for (Group g : plan(all)) {
            for (java.util.Iterator<Item> i = g.items.iterator(); i.hasNext(); ) if (i.next().track.modified <= since) i.remove();
            if (!g.items.isEmpty() && g.on) groups.add(g);
        }
        if (!groups.isEmpty()) start(c, groups, p.getInt("folders", F_ARTIST), p.getInt("albums", A_ORIGINAL), p.getBoolean("online", true), true);
    }
}
