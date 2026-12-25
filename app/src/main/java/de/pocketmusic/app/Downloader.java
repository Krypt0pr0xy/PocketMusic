package de.pocketmusic.app;

import android.content.Context;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.webkit.MimeTypeMap;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lädt Musik und Videos über einen Link: direkt auf eine Datei, auf eine Seite, die eine Datei einbindet,
 * auf einen Podcast-Feed (neueste Folge) oder auf einen Audiobeitrag von SRF.
 */
final class Downloader {
    static final int WAIT = 0, RUN = 1, DONE = 2, ERROR = 3;
    private static final String[] STATES = {"wait", "run", "done", "error"};
    private static final int MAX_PAGE = 3 << 20, KEEP = 20;
    private static final Pattern LINK = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);
    private static final String MEDIA = "mp3|m4a|aac|flac|ogg|wav|mp4|m4v|3gp|mkv|webm";
    /** Reihenfolge = Vorrang. Gruppe 1 ist der Link. */
    private static final Pattern[] EMBEDDED = {
            Pattern.compile("<enclosure\\b[^>]*?\\burl\\s*=\\s*[\"']([^\"']+)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("<(?:audio|video|source)\\b[^>]*?\\ssrc\\s*=\\s*[\"']([^\"']+)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("<meta\\b[^>]*?og:(?:audio|video)(?::url|:secure_url)?[\"'][^>]*?content\\s*=\\s*[\"']([^\"']+)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("href\\s*=\\s*[\"']([^\"']+?\\.(?:" + MEDIA + ")(?:\\?[^\"']*)?)[\"']", Pattern.CASE_INSENSITIVE),
    };
    private static final Map<String, String> TYPES = new HashMap<>();
    private static final Downloader INSTANCE = new Downloader();

    static {
        String[] t = {"audio/mpeg", "mp3", "audio/mp3", "mp3", "audio/mp4", "m4a", "audio/x-m4a", "m4a", "audio/aac", "aac",
                "audio/flac", "flac", "audio/x-flac", "flac", "audio/ogg", "ogg", "application/ogg", "ogg", "audio/wav", "wav",
                "audio/x-wav", "wav", "audio/wave", "wav", "video/mp4", "mp4", "video/x-m4v", "m4v", "video/3gpp", "3gp",
                "video/x-matroska", "mkv", "video/webm", "webm", "audio/webm", "webm"};
        for (int i = 0; i < t.length; i += 2) TYPES.put(t[i], t[i + 1]);
    }

    interface Listener { void onDownloadsChanged(); }

    static final class Item {
        private static int next = 1;
        final int id;
        final String url;
        /** Gewünschter Name ohne Endung und Unterordner, leer = wie auf dem Server */
        String title = "", dir = "";
        /** Podcast-Folge: Name der Sendung und Bild */
        String show = "", image = "";
        volatile String name, error = "";
        volatile int state = WAIT;
        volatile long got, size = -1;
        volatile boolean cancelled;

        Item(String url) {
            synchronized (Item.class) {
                id = next++;
            }
            this.url = url;
            name = url;
        }

        boolean active() { return state == WAIT || state == RUN; }
    }

    private static final class Cancelled extends IOException {}

    private Context ctx;
    private final List<Item> items = new ArrayList<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    static Downloader get() { return INSTANCE; }

    void init(Context c) { ctx = c.getApplicationContext(); }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void changed() {
        Ui.MAIN.post(() -> {
            for (Listener l : listeners) l.onDownloadsChanged();
            PlayerService.sync(ctx);
        });
    }

    /** Erster Link in einem Text, null wenn keiner da ist. */
    static String findLink(String text) {
        Matcher m = LINK.matcher(text == null ? "" : text);
        return m.find() ? m.group() : null;
    }

    /** false, wenn der Text keinen Link enthält */
    boolean add(String text) { return add(text, "", ""); }

    /** Podcast-Folge in den Ordner „Podcasts“ laden */
    void add(Library.Track t) {
        Item i = new Item(t.url);
        i.title = i.name = t.title;
        i.dir = Podcasts.DIR;
        i.show = t.artist;
        i.image = t.image;
        add(i);
    }

    /** Laufender oder zuletzt fehlgeschlagener Download dieser Adresse, sonst null */
    synchronized Item find(String url) {
        for (Item i : items) if (i.url.equals(url)) return i;
        return null;
    }

    boolean add(String text, String title, String dir) {
        String url = findLink(text);
        if (url == null) return false;
        Item i = new Item(url);
        i.title = title;
        i.dir = dir;
        if (!title.isEmpty()) i.name = title;
        add(i);
        return true;
    }

    private void add(final Item i) {
        synchronized (this) {
            items.add(0, i);
            for (int k = items.size() - 1; k >= KEEP; k--) if (!items.get(k).active()) items.remove(k);
        }
        worker.execute(() -> run(i));
        changed();
    }

    /** Bricht ab oder nimmt den fertigen Eintrag aus der Liste. Die geladene Datei bleibt. */
    boolean remove(int id) {
        synchronized (this) {
            for (Item i : items) {
                if (i.id != id) continue;
                i.cancelled = true;
                items.remove(i);
                changed();
                return true;
            }
        }
        return false;
    }

    synchronized List<Item> list() { return new ArrayList<>(items); }

    /** Der laufende Download oder null */
    synchronized Item current() {
        for (Item i : items) if (i.state == RUN) return i;
        for (Item i : items) if (i.state == WAIT) return i;
        return null;
    }

    JSONArray json() throws JSONException {
        JSONArray a = new JSONArray();
        for (Item i : list()) {
            a.put(new JSONObject().put("id", i.id).put("name", i.name).put("state", STATES[i.state])
                    .put("got", i.got).put("size", i.size).put("error", i.error));
        }
        return a;
    }

    @SuppressWarnings("deprecation")
    private void run(Item i) {
        if (i.cancelled) return;
        PowerManager.WakeLock wake = ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketMusic:download");
        WifiManager.WifiLock wifi = ((WifiManager) ctx.getSystemService(Context.WIFI_SERVICE))
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketMusic:download");
        wake.acquire(6 * 3600000L);
        wifi.acquire();
        i.state = RUN;
        changed();
        try {
            Library.Track srf = Srf.match(i.url) ? Srf.find(i.url) : null;
            if (srf != null) {
                i.title = i.name = srf.title;
                i.dir = Podcasts.DIR;
                i.show = srf.artist;
                i.image = srf.image;
            }
            fetch(i, srf == null ? i.url : srf.url, srf == null);
            if (!i.show.isEmpty()) episode(i);
            i.state = DONE;
        } catch (Cancelled e) {
            i.state = ERROR;
        } catch (Library.StoreException e) {
            fail(i, e.getMessage());
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("PocketMusic", "Download fehlgeschlagen", e);
            fail(i, "Verbindung fehlgeschlagen. Stimmt der Link?");
        } finally {
            wifi.release();
            if (wake.isHeld()) wake.release();
            changed();
        }
    }

    /** Folge mit Titel, Sendung und Bild versehen */
    private void episode(Item i) throws IOException {
        Library.Track t = Library.get().byRel("Music/" + i.dir + "/" + i.name);
        if (t == null) return;
        Podcasts.loaded(ctx, i.url, t.rel);
        android.graphics.Bitmap b = Covers.load(ctx, t, 100) != null ? null : Covers.fetch(i.image, 700);
        if (b != null) Covers.store(t, b);
        Library.get().edit(t, i.title, i.show, i.show);
    }

    /** Titel zum direkten Anhören aus denselben Links wie beim Laden. Nicht im Hauptthread */
    static Library.Track stream(String text) throws IOException {
        String link = findLink(text);
        if (link == null) throw new Library.StoreException("Das ist kein Link. Er muss mit http:// oder https:// beginnen.");
        Library.Track srf = Srf.match(link) ? Srf.find(link) : null;
        if (srf != null) return srf;
        for (int n = 0; n < 2 && link != null; n++) {
            HttpURLConnection c = open(link);
            try {
                String type = type(c);
                if (page(type)) {
                    link = n == 0 ? embedded(c.getInputStream(), c.getURL()) : null;
                    continue;
                }
                String name = name(c, type);
                if (name == null) break;
                if (Library.videoType(name)) throw new Library.StoreException("Videos bitte laden, direkt anhören geht nur mit Musik.");
                return new Library.Track(link, name.substring(0, name.lastIndexOf('.')), String.valueOf(c.getURL().getHost()), 0, false);
            } finally {
                c.disconnect();
            }
        }
        throw new Library.StoreException("Unter diesem Link liegt keine Musik- oder Videodatei.");
    }

    private static String type(HttpURLConnection c) {
        return c.getContentType() == null ? "" : c.getContentType().split(";")[0].trim().toLowerCase(Locale.US);
    }

    private static boolean page(String type) { return type.startsWith("text/") || type.endsWith("xml") || type.endsWith("json"); }

    private static void fail(Item i, String message) {
        i.error = message;
        i.state = ERROR;
    }

    static HttpURLConnection open(String link) throws IOException {
        URL u = new URL(link);
        for (int hop = 0; hop < 8; hop++) { // Android folgt Weiterleitungen von http zu https nicht selbst
            if (!u.getProtocol().equals("http") && !u.getProtocol().equals("https"))
                throw new Library.StoreException("Nur Links mit http oder https sind möglich.");
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "PocketMusic");
            c.setRequestProperty("Accept-Encoding", "identity"); // sonst fehlt die Dateigröße
            int code = c.getResponseCode();
            String to = c.getHeaderField("Location");
            if (code >= 300 && code < 400 && to != null) {
                c.disconnect();
                u = new URL(u, to);
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new Library.StoreException(code == 404 || code == 410 ? "Unter diesem Link gibt es nichts (mehr)."
                        : code == 401 || code == 403 ? "Die Seite erlaubt den Download nicht." : "Die Seite meldet Fehler " + code + ".");
            }
            return c;
        }
        throw new Library.StoreException("Der Link leitet endlos weiter.");
    }

    private void fetch(final Item i, String link, boolean mayBePage) throws IOException {
        HttpURLConnection c = open(link);
        String next = null;
        try {
            String type = type(c);
            InputStream in = new BufferedInputStream(c.getInputStream(), 65536);
            boolean page = page(type);
            String name = page ? null : name(c, type);
            if (name == null) {
                if (page && mayBePage) next = embedded(in, c.getURL());
                if (next == null) throw new Library.StoreException("Unter diesem Link liegt keine Musik- oder Videodatei.");
            } else {
                if (!i.title.isEmpty()) {
                    String own = WebServer.clean(i.title.replace('/', '-').replace('.', ' ') + name.substring(name.lastIndexOf('.')));
                    if (Library.videoType(own) != null) name = own;
                }
                i.name = name;
                i.size = length(c);
                Library lib = Library.get();
                File f = lib.store(i.dir, name, in, i.size, n -> {
                    i.got = n;
                    if (i.cancelled) throw new Cancelled();
                });
                i.name = f.getName();
                lib.scan();
            }
        } finally {
            c.disconnect();
        }
        if (next != null) fetch(i, next, false);
    }

    private static long length(HttpURLConnection c) {
        try {
            return Long.parseLong(c.getHeaderField("Content-Length"));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Dateiname aus Kopfzeile oder Adresse, Endung notfalls aus dem Dateityp. null = kein Medium. */
    private static String name(HttpURLConnection c, String type) {
        String n = disposition(c.getHeaderField("Content-Disposition"));
        if (n == null) n = Uri.parse(c.getURL().toString()).getLastPathSegment();
        n = WebServer.clean(n);
        if (n.length() > 0 && Library.videoType(n) != null) return n;
        String ext = TYPES.get(type);
        if (ext == null) ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
        if (ext == null) return null;
        n = WebServer.clean((n.length() == 0 ? "Download" : n) + "." + ext);
        return Library.videoType(n) == null ? null : n;
    }

    static String disposition(String h) {
        if (h == null) return null;
        Matcher m = Pattern.compile("filename\\*\\s*=\\s*[\\w-]+'[^']*'([^;]+)", Pattern.CASE_INSENSITIVE).matcher(h);
        if (m.find()) return Uri.decode(m.group(1).trim());
        m = Pattern.compile("filename\\s*=\\s*(?:\"([^\"]*)\"|([^;]+))", Pattern.CASE_INSENSITIVE).matcher(h);
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) : m.group(2).trim();
    }

    private static String embedded(InputStream in, URL base) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; b.size() < MAX_PAGE && (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        String html = b.toString("UTF-8");
        for (Pattern p : EMBEDDED) {
            Matcher m = p.matcher(html);
            while (m.find()) {
                try {
                    URL u = new URL(base, m.group(1).trim().replace("&amp;", "&").replace("&#38;", "&"));
                    if (u.getProtocol().startsWith("http")) return u.toString();
                } catch (MalformedURLException ignored) {
                    // z. B. blob: oder data:, nächster Treffer
                }
            }
        }
        return null;
    }
}
