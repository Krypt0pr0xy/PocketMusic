package de.pocketmusic.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.util.Log;
import android.util.Xml;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Abonnierte Podcasts. Neue Folgen lädt die App auf Wunsch selbst, höchstens alle 6 Stunden und nur im WLAN. */
@SuppressWarnings("deprecation") // getActiveNetwork gibt es erst ab API 23
final class Podcasts {
    /** Unterordner von „Music“ für geladene Folgen */
    static final String DIR = "Podcasts";
    private static final int MAX = 200, NEW_MAX = 3;
    private static final long EVERY_MS = 6 * 3600000L;
    private static final Podcasts INSTANCE = new Podcasts();

    static final class Podcast {
        final String url, title;
        /** Adresse des Bilds oder leer */
        String image = "";
        /** Adresse der neuesten schon bekannten Folge */
        String seen;
        boolean auto;

        Podcast(String url, String title) {
            this.url = url;
            this.title = title;
        }

        Podcast(String url, String title, String image) {
            this(url, title);
            this.image = image.startsWith("http") ? image : "";
        }

        /** Für das Bild in Listen */
        Track cover() {
            Track t = new Track(url, title, "", 0, false);
            t.image = image;
            return t;
        }
    }

    static final class Feed {
        String title = "", image = "";
        final List<Track> episodes = new ArrayList<>();
    }

    private Context ctx;
    private File file;
    private final List<Podcast> list = new ArrayList<>();
    private boolean checking;

    static Podcasts get() { return INSTANCE; }

    synchronized void init(Context c) {
        ctx = c.getApplicationContext();
        file = new File(c.getFilesDir(), "podcasts.json");
        list.clear();
        JSONArray a = Json.load(file);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !o.optString("url").startsWith("http")) continue;
            Podcast p = new Podcast(o.optString("url"), o.optString("title"), o.optString("image"));
            p.seen = o.optString("seen");
            p.auto = o.optBoolean("auto");
            list.add(p);
        }
    }

    synchronized List<Podcast> all() { return new ArrayList<>(list); }

    synchronized Podcast find(String url) {
        for (Podcast p : list) if (p.url.equals(url)) return p;
        return null;
    }

    synchronized void add(Podcast p) {
        if (find(p.url) != null) return;
        list.add(p);
        save();
    }

    synchronized void remove(Podcast p) {
        if (list.remove(p)) save();
    }

    synchronized void save() {
        JSONArray a = new JSONArray();
        try {
            for (Podcast p : list) a.put(new JSONObject().put("url", p.url).put("title", p.title).put("image", p.image).put("seen", p.seen == null ? "" : p.seen).put("auto", p.auto));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        Json.save(file, a);
    }

    /** Sendungen von SRF, die es in keinem Verzeichnis gibt (z. B. Maloney), und das Verzeichnis von Apple Podcasts. Nicht im Hauptthread */
    static List<Podcast> search(String text) throws IOException {
        List<Podcast> srf = new ArrayList<>(), l;
        try {
            srf = Srf.shows(text);
        } catch (IOException | RuntimeException e) {
            Log.w("PocketMusic", "SRF nicht erreichbar", e);
        }
        try {
            l = apple(text);
        } catch (IOException e) {
            if (srf.isEmpty()) throw e;
            l = new ArrayList<>();
        }
        for (int i = srf.size() - 1; i >= 0; i--) {
            boolean known = false; // dann reicht der Feed aus dem Verzeichnis
            for (Podcast p : l) known |= p.title.equalsIgnoreCase(srf.get(i).title) && p.url.contains("srf.ch");
            if (!known) l.add(0, srf.get(i));
        }
        return l;
    }

    private static List<Podcast> apple(String text) throws IOException {
        List<Podcast> l = new ArrayList<>();
        String land = java.util.Locale.getDefault().getCountry();
        try {
            JSONArray a = new JSONObject(Json.text(Downloader.open("https://itunes.apple.com/search?media=podcast&limit=40"
                    + (land.matches("[A-Z]{2}") ? "&country=" + land : "") + "&term=" + Uri.encode(text)).getInputStream(), 4 << 20)).getJSONArray("results");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (o.optString("feedUrl").startsWith("http")) l.add(new Podcast(o.getString("feedUrl"), o.optString("collectionName"),
                        o.optString("artworkUrl600", o.optString("artworkUrl100"))));
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return l;
    }

    /** Nicht im Hauptthread */
    static Feed load(String url) throws IOException {
        if (Srf.isShow(url)) return Srf.show(Json.text(Downloader.open(url).getInputStream(), 8 << 20));
        InputStream in = new BufferedInputStream(Downloader.open(url).getInputStream(), 32768);
        try {
            return parse(in);
        } catch (XmlPullParserException e) {
            throw new IOException(e);
        } finally {
            Library.close(in);
        }
    }

    static Feed parse(InputStream in) throws IOException, XmlPullParserException {
        Feed f = new Feed();
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        x.setInput(in, null);
        String title = "", url = null;
        int dur = 0, depth = 0;
        for (int e = x.getEventType(); e != XmlPullParser.END_DOCUMENT && f.episodes.size() < MAX; e = x.next()) {
            if (e == XmlPullParser.END_TAG && x.getName().equals("item")) {
                if (url != null) f.episodes.add(new Track(url, title.isEmpty() ? "Folge" : title, f.title, dur, false));
                depth = 0;
            }
            if (e != XmlPullParser.START_TAG) continue;
            switch (x.getName()) {
                case "item":
                    depth = x.getDepth();
                    title = "";
                    url = null;
                    dur = 0;
                    break;
                case "title":
                    if (depth == 0 && f.title.isEmpty()) f.title = Library.clean(x.nextText());
                    else if (depth > 0 && x.getDepth() == depth + 1) title = Library.clean(x.nextText());
                    break;
                case "itunes:image":
                    String img = x.getAttributeValue(null, "href");
                    if (depth == 0 && f.image.isEmpty() && img != null && img.startsWith("http")) f.image = img;
                    break;
                case "enclosure":
                    String u = x.getAttributeValue(null, "url");
                    if (depth > 0 && u != null && u.trim().startsWith("http")) url = u.trim();
                    break;
                case "itunes:duration":
                    if (depth > 0) dur = seconds(x.nextText());
                    break;
                default:
            }
        }
        for (Track t : f.episodes) t.image = f.image;
        return f;
    }

    /** „3723“, „62:03“ oder „1:02:03“ */
    static int seconds(String s) {
        int n = 0;
        for (String p : s.trim().split(":")) n = n * 60 + Library.parse(p);
        return n;
    }

    /** Lädt eine Folge als Datei in den Ordner „Podcasts“. */
    static void download(Track t) { Downloader.get().add(t); }

    private static String key(String url) { return url.replaceFirst("(?i)(\\.(mp3|m4a|aac|ogg))\\?.*", "$1"); }

    /** Merkt, welche Datei zu einer Folge gehört. */
    static void loaded(Context c, String url, String rel) {
        c.getSharedPreferences("episodes", Context.MODE_PRIVATE).edit().putString(key(url), rel).apply();
    }

    /** Die geladene Datei einer Folge oder null */
    static Track file(Context c, Track episode) {
        String rel = c.getSharedPreferences("episodes", Context.MODE_PRIVATE).getString(key(episode.url), null);
        return rel == null ? null : Library.get().byRel(rel);
    }

    /** Adresse der Folge, auch wenn sie als Datei vorliegt */
    private static String episode(Context c, Track t) {
        if (t.url != null) return key(t.url);
        for (java.util.Map.Entry<String, ?> e : c.getSharedPreferences("episodes", Context.MODE_PRIVATE).getAll().entrySet())
            if (t.rel.equals(e.getValue())) return e.getKey();
        return t.rel;
    }

    static boolean heard(Context c, Track t) { return c.getSharedPreferences("heard", Context.MODE_PRIVATE).contains(episode(c, t)); }

    static void setHeard(Context c, Track t, boolean on) {
        android.content.SharedPreferences.Editor e = c.getSharedPreferences("heard", Context.MODE_PRIVATE).edit();
        if (on) e.putLong(episode(c, t), System.currentTimeMillis()).apply();
        else e.remove(episode(c, t)).apply();
    }

    /** Gehörte Folgen vom Handy löschen? */
    static boolean deleteHeard(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("deleteHeard", false); }
    static void setDeleteHeard(Context c, boolean on) { c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("deleteHeard", on).apply(); }

    /** Beim Öffnen der App: neue Folgen der Podcasts mit automatischem Laden holen. */
    void autoCheck() {
        final android.content.SharedPreferences prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE);
        final List<Podcast> todo = new ArrayList<>();
        for (Podcast p : all()) if (p.auto) todo.add(p);
        long age = System.currentTimeMillis() - prefs.getLong("podcastCheck", 0);
        if (todo.isEmpty() || checking || (age >= 0 && age < EVERY_MS)) return;
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkInfo net = cm.getActiveNetworkInfo();
        if (net == null || !net.isConnected() || cm.isActiveNetworkMetered()) return;
        checking = true;
        new Thread(() -> {
            boolean ok = false;
            for (Podcast p : todo) {
                try {
                    fetchNew(p, load(p.url));
                    ok = true;
                } catch (IOException | RuntimeException e) {
                    Log.w("PocketMusic", "Podcast nicht erreichbar", e);
                }
            }
            if (ok) prefs.edit().putLong("podcastCheck", System.currentTimeMillis()).apply();
            checking = false;
        }, "podcasts").start();
    }

    /** Lädt alles, was seit dem letzten Mal dazukam, höchstens drei Folgen. */
    void fetchNew(Podcast p, Feed f) {
        if (f.episodes.isEmpty()) return;
        for (int i = 0; i < Math.min(NEW_MAX, f.episodes.size()); i++) {
            Track t = f.episodes.get(i);
            if (t.url.equals(p.seen)) break;
            download(t);
        }
        p.seen = f.episodes.get(0).url;
        save();
    }
}
