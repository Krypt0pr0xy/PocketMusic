package de.pocketmusic.app;

import android.content.Context;
import android.net.Uri;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lieblingssender; die Suche läuft über das freie Verzeichnis radio-browser.info. */
final class Radio {
    private static final Radio INSTANCE = new Radio();
    private static final String[] SERVERS = {"de1", "de2", "all"};
    private File file;
    private final List<Track> stations = new ArrayList<>();

    static Radio get() { return INSTANCE; }

    synchronized void init(Context c) {
        file = new File(c.getFilesDir(), "radio.json");
        stations.clear();
        JSONArray a = Json.load(file);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optString("url").startsWith("http")) stations.add(station(o.optString("url"), o.optString("name"), o.optString("info")));
        }
    }

    private static Track station(String url, String name, String info) { return new Track(url, name, info, 0, true); }

    synchronized List<Track> stations() { return new ArrayList<>(stations); }

    synchronized Track find(String url) {
        for (Track t : stations) if (t.url.equals(url)) return t;
        return null;
    }

    synchronized void add(Track t) {
        if (find(t.url) != null) return;
        stations.add(t);
        save();
    }

    synchronized void remove(Track t) {
        if (stations.remove(t)) save();
    }

    /** An den Anfang der Lieblingssender */
    synchronized void first(Track t) {
        if (!stations.remove(t)) return;
        stations.add(0, t);
        save();
    }

    private void save() {
        JSONArray a = new JSONArray();
        try {
            for (Track t : stations) a.put(new JSONObject().put("url", t.url).put("name", t.name).put("info", t.artist));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        Json.save(file, a);
    }

    /** Nicht im Hauptthread */
    static List<Track> search(String text) throws IOException { return find("name", text); }

    /** Sender mit diesem Schlagwort. Nicht im Hauptthread */
    static List<Track> tag(String tag) throws IOException { return find("tagExact=true&tag", tag); }

    private static List<Track> find(String by, String text) throws IOException {
        IOException last = null;
        for (String s : SERVERS) {
            try {
                return parse(Json.text(Downloader.open("https://" + s + ".api.radio-browser.info/json/stations/search?limit=60&hidebroken=true&order=clickcount&reverse=true&" + by + "="
                        + Uri.encode(text)).getInputStream(), 4 << 20));
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    static List<Track> parse(String json) throws IOException {
        List<Track> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String url = o.optString("url_resolved"), info = o.optString("country");
                if (!url.startsWith("http")) url = o.optString("url");
                if (!url.startsWith("http")) continue;
                if (o.optInt("bitrate") > 0) info += (info.isEmpty() ? "" : "  ·  ") + o.optInt("bitrate") + " kbit/s";
                Track t = station(url, Library.clean(o.optString("name")), info);
                if (!t.name.isEmpty() && !l.contains(t)) l.add(t);
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return l;
    }

    private static final Pattern STREAM = Pattern.compile("(?im)^(?:File\\d+=)?\\s*(https?://\\S+)");

    /** Eigene Adresse; bei .m3u- und .pls-Listen zählt der erste Eintrag. Nicht im Hauptthread */
    static Track own(String url, String name) throws IOException {
        String path = String.valueOf(Uri.parse(url).getPath()).toLowerCase(java.util.Locale.US);
        if (path.endsWith(".m3u") || path.endsWith(".pls")) {
            Matcher m = STREAM.matcher(Json.text(Downloader.open(url).getInputStream(), 100000));
            if (!m.find()) throw new IOException("Leere Liste");
            url = m.group(1);
        }
        return station(url, name.trim().isEmpty() ? String.valueOf(Uri.parse(url).getHost()) : name.trim(), "");
    }
}
