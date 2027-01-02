package de.pocketmusic.app;

import android.net.Uri;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lieder zum direkten Anhören von audius.co: Künstler veröffentlichen dort selbst, die Schnittstelle ist frei. Nicht im Hauptthread */
final class Audius {
    static final String BASE = "https://api.audius.co/v1/";
    private static final String STREAM = BASE + "tracks/", APP = "app_name=PocketMusic";
    /** Kürzeres sind meist Schnipsel, Längeres DJ-Sets */
    private static final int MIN_SEC = 60, MAX_SEC = 15 * 60 - 1, PER_ARTIST = 3;

    private Audius() {}

    static boolean own(String url) { return url.startsWith(STREAM); }

    private static String get(String path) throws IOException {
        return Json.text(Downloader.open(BASE + path + (path.contains("?") ? "&" : "?") + APP).getInputStream(), 16 << 20);
    }

    /** Was in einer Stilrichtung von Audius diesen Monat läuft */
    static List<Track> genre(String g) throws IOException {
        return few(parse(get("tracks/trending?time=month&limit=100&genre=" + Uri.encode(g)), null));
    }

    /** Lieder, die ein Wort im Titel oder in den Schlagwörtern haben, die meistgehörten zuerst */
    static List<Track> word(String w) throws IOException { return few(parse(get("tracks/search?limit=100&query=" + Uri.encode(w)), w)); }

    static List<Track> search(String q) throws IOException { return parse(get("tracks/search?limit=60&query=" + Uri.encode(q)), null); }

    static List<Track> artist(String id) throws IOException { return parse(get("users/" + Uri.encode(id) + "/tracks?limit=100&sort=plays"), null); }

    /** Ähnliche Künstler: Kennung und Name */
    static Map<String, String> related(String id) throws IOException {
        Map<String, String> m = new java.util.LinkedHashMap<>();
        try {
            JSONArray a = new JSONObject(get("users/" + Uri.encode(id) + "/related?limit=10")).optJSONArray("data");
            for (int i = 0; a != null && i < a.length(); i++) if (a.getJSONObject(i).optInt("track_count") > 0) m.put(a.getJSONObject(i).getString("id"), a.getJSONObject(i).optString("name"));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return m;
    }

    private static String plain(String s) { return s.toLowerCase(Locale.US).replaceAll("[\\s_&-]", ""); }

    /** word: nur Treffer, die es wirklich nennen; die Suche liefert auch Entferntes */
    static List<Track> parse(String json, String word) throws IOException {
        List<Track> l = new ArrayList<>();
        final Map<Track, Integer> plays = new HashMap<>();
        try {
            JSONArray a = new JSONObject(json).optJSONArray("data");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i), user = o.optJSONObject("user"), art = o.optJSONObject("artwork");
                int sec = o.optInt("duration");
                String title = o.optString("title").trim(), tags = o.isNull("tags") ? "" : o.optString("tags");
                if (user == null || title.isEmpty() || sec < MIN_SEC || sec > MAX_SEC || o.optBoolean("is_stream_gated") || !o.optBoolean("is_streamable", true) || o.optBoolean("is_unlisted")) continue;
                if (word != null && !plain(tags + "|" + title + "|" + o.optString("genre")).contains(plain(word))) continue;
                Track t = new Track(STREAM + Uri.encode(o.getString("id")) + "/stream?" + APP, title, user.optString("name").trim(), sec, false);
                if (art != null && !art.isNull("480x480")) t.image = art.optString("480x480");
                t.genre = o.isNull("genre") ? "" : o.optString("genre");
                t.artistId = user.optString("id");
                t.web = o.isNull("permalink") ? "" : "https://audius.co" + o.optString("permalink");
                if (plays.put(t, o.optInt("play_count")) == null) l.add(t);
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
        if (word != null) Collections.sort(l, (x, y) -> plays.get(y) - plays.get(x));
        return l;
    }

    /** Höchstens ein paar Lieder je Künstler */
    private static List<Track> few(List<Track> all) {
        Map<String, Integer> n = new HashMap<>();
        List<Track> l = new ArrayList<>();
        for (Track t : all) {
            int k = n.containsKey(t.artistId) ? n.get(t.artistId) : 0;
            n.put(t.artistId, k + 1);
            if (k < PER_ARTIST) l.add(t);
        }
        return l;
    }
}
