package de.pocketmusic.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/** Kleiner HTTP-Server für die Web-Oberfläche. start() und stop() nur im Hauptthread. */
@SuppressWarnings("deprecation")
final class WebServer {
    static final int PORT = 8080;
    private static final int MAX_CONNECTIONS = 8, TIMEOUT_MS = 30000, MAX_WRONG = 5, MAX_HEAD = 16384;
    private static final long IDLE_MS = 15 * 60000L, LOCK_MS = 60000L;
    private static final WebServer INSTANCE = new WebServer();

    interface Listener { void onServerChanged(); }

    /** Antwort mit Fehlerstatus und verständlicher Meldung */
    private static final class HttpError extends Exception {
        final int code;

        HttpError(int code, String message) {
            super(message);
            this.code = code;
        }
    }

    private static final class Request {
        String method, path;
        final Map<String, String> query = new HashMap<>(), headers = new HashMap<>();
    }

    private Context ctx;
    private SharedPreferences prefs;
    private volatile ServerSocket server;
    private volatile String pin;
    private volatile long lastActivity;
    private WifiManager.WifiLock wifiLock;
    private PowerManager.WakeLock wakeLock;
    private int wrong;
    private long lockedUntil;
    private byte[] page;
    private final Semaphore slots = new Semaphore(MAX_CONNECTIONS);
    private final AtomicInteger uploads = new AtomicInteger();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Runnable idleCheck = new Runnable() {
        @Override
        public void run() {
            if (server == null) return;
            if (uploads.get() == 0 && SystemClock.elapsedRealtime() - lastActivity > IDLE_MS) stop();
            else Ui.MAIN.postDelayed(this, 30000);
        }
    };
    private final BroadcastReceiver network = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (!wifiConnected()) stop();
            else changed(); // Adresse kann sich geändert haben
        }
    };

    static WebServer get() { return INSTANCE; }

    void init(Context c) {
        ctx = c.getApplicationContext();
        prefs = c.getSharedPreferences("server", Context.MODE_PRIVATE);
        pin = prefs.getString("pin", null);
        if (pin == null) newPin();
    }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void changed() {
        for (Listener l : listeners) l.onServerChanged();
        if (Player.get() != null) PlayerService.sync(ctx);
    }

    String pin() { return pin; }

    void newPin() {
        pin = String.format(Locale.US, "%06d", new SecureRandom().nextInt(1000000));
        prefs.edit().putString("pin", pin).apply();
    }

    boolean isRunning() { return server != null; }

    private WifiManager wifi() { return (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE); }

    private boolean wifiConnected() {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo n = cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
        return n != null && n.isConnected();
    }

    /** null, solange keine Adresse bekannt ist */
    String address() {
        int ip = wifi().getConnectionInfo().getIpAddress();
        return ip == 0 ? null : String.format(Locale.US, "http://%d.%d.%d.%d:%d",
                ip & 255, ip >> 8 & 255, ip >> 16 & 255, ip >>> 24, PORT);
    }

    /** Liefert eine Fehlermeldung oder null. */
    String start() {
        if (server != null) return null;
        if (!wifiConnected()) return "Bitte zuerst mit einem WLAN verbinden.";
        final ServerSocket s;
        try {
            s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(PORT));
        } catch (IOException e) {
            return "Port " + PORT + " ist belegt.";
        }
        server = s;
        synchronized (this) {
            wrong = 0;
            lockedUntil = 0;
        }
        wifiLock = wifi().createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketMusic");
        wifiLock.acquire();
        wakeLock = ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketMusic:server");
        wakeLock.acquire();
        lastActivity = SystemClock.elapsedRealtime();
        ctx.registerReceiver(network, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        Ui.MAIN.postDelayed(idleCheck, 30000);
        new Thread(() -> accept(s), "http").start();
        changed();
        return null;
    }

    void stop() {
        ServerSocket s = server;
        if (s == null) return;
        server = null;
        Library.close(s);
        wifiLock.release();
        wakeLock.release();
        ctx.unregisterReceiver(network);
        Ui.MAIN.removeCallbacks(idleCheck);
        changed();
    }

    private void accept(ServerSocket s) {
        while (!s.isClosed()) {
            try {
                slots.acquire(); // weitere Verbindungen warten in der Schlange des Systems
            } catch (InterruptedException e) {
                return;
            }
            try {
                final Socket c = s.accept();
                new Thread(() -> {
                    try {
                        handle(c);
                    } finally {
                        Library.close(c);
                        slots.release();
                    }
                }, "http-client").start();
            } catch (IOException e) {
                slots.release();
                if (!s.isClosed()) SystemClock.sleep(200);
            }
        }
    }

    private void handle(Socket c) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        try {
            c.setSoTimeout(TIMEOUT_MS);
            InputStream in = new BufferedInputStream(c.getInputStream(), 32768);
            OutputStream out = c.getOutputStream();
            boolean unread = false;
            try {
                Request r = read(in);
                if (r == null) return;
                unread = r.method.equals("PUT");
                route(r, in, out);
                return;
            } catch (HttpError e) {
                sendJson(out, e.code, new JSONObject().put("error", e.getMessage()).toString());
            } catch (IOException e) {
                return; // Verbindung unterbrochen
            } catch (Exception e) {
                Log.e("PocketMusic", "Anfrage fehlgeschlagen", e);
                sendJson(out, 500, "{\"error\":\"Interner Fehler.\"}");
            }
            if (unread) drain(c, in);
        } catch (IOException | JSONException e) {
            Log.d("PocketMusic", "Verbindung beendet: " + e);
        }
    }

    /** Ohne kurzes Weiterlesen verwirft der Browser die Fehlerantwort auf einen laufenden Upload. */
    private void drain(Socket c, InputStream in) throws IOException {
        c.shutdownOutput();
        c.setSoTimeout(1000);
        byte[] b = new byte[32768];
        long end = SystemClock.elapsedRealtime() + 3000;
        while (SystemClock.elapsedRealtime() < end && in.read(b) >= 0) ;
    }

    // ---- Anfrage lesen

    private static Request read(InputStream in) throws IOException, HttpError {
        int[] budget = {MAX_HEAD};
        String first = line(in, budget);
        if (first == null) return null;
        String[] p = first.split(" ");
        if (p.length != 3 || !p[2].startsWith("HTTP/1.")) throw new HttpError(400, "Ungültige Anfrage.");
        Request r = new Request();
        r.method = p[0];
        int q = p[1].indexOf('?');
        r.path = q < 0 ? p[1] : p[1].substring(0, q);
        if (q >= 0) {
            for (String part : p[1].substring(q + 1).split("&")) {
                int e = part.indexOf('=');
                if (e > 0) r.query.put(decode(part.substring(0, e)), decode(part.substring(e + 1)));
            }
        }
        for (String l; (l = line(in, budget)) != null && l.length() > 0; ) {
            int d = l.indexOf(':');
            if (d > 0) r.headers.put(l.substring(0, d).trim().toLowerCase(Locale.US), l.substring(d + 1).trim());
        }
        return r;
    }

    private static String decode(String s) throws IOException, HttpError {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (IllegalArgumentException e) {
            throw new HttpError(400, "Ungültige Anfrage.");
        }
    }

    private static String line(InputStream in, int[] budget) throws IOException, HttpError {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) != '\n'; b.write(c)) {
            if (c < 0) return null;
            if (--budget[0] < 0) throw new HttpError(400, "Anfrage zu lang.");
        }
        return new String(b.toByteArray(), Library.UTF8).trim();
    }

    // ---- Anfragen beantworten

    private void route(Request r, InputStream in, OutputStream out) throws Exception {
        if (r.path.equals("/") && r.method.equals("GET")) {
            lastActivity = SystemClock.elapsedRealtime();
            send(out, 200, "text/html; charset=utf-8", themed());
            return;
        }
        if (r.path.startsWith("/download/") && r.method.equals("GET")) {
            lastActivity = SystemClock.elapsedRealtime();
            download(r.path.substring(10), out);
            return;
        }
        if (!r.path.startsWith("/api/")) throw new HttpError(404, "Adresse unbekannt.");
        checkPin(r.headers.get("x-pin"));
        lastActivity = SystemClock.elapsedRealtime();
        switch (r.method + " " + r.path) {
            case "GET /api/status":
                sendJson(out, 200, status());
                break;
            case "POST /api/control":
                control(r.query.get("cmd"), r.query.get("value"));
                send(out, 204, null, null);
                break;
            case "GET /api/files":
                sendJson(out, 200, files());
                break;
            case "DELETE /api/files":
                delete(r.query.get("id"));
                send(out, 204, null, null);
                break;
            case "GET /api/playlists":
                sendJson(out, 200, playlists());
                break;
            case "POST /api/playlist":
                playlist(r);
                send(out, 204, null, null);
                break;
            case "POST /api/ticket":
                sendJson(out, 201, ticket(r.query.get("id")));
                break;
            case "PUT /api/upload":
                upload(r, in);
                sendJson(out, 201, "{}");
                break;
            case "GET /api/search":
            case "GET /api/search/item":
                sendJson(out, 200, search(r));
                break;
            case "POST /api/download":
                if (!Downloader.get().add(r.query.get("url"))) throw new HttpError(400, "Das ist kein Link. Er muss mit http:// oder https:// beginnen.");
                sendJson(out, 201, "{}");
                break;
            case "DELETE /api/download":
                if (!Downloader.get().remove(number(r.query.get("id"), Integer.MAX_VALUE))) throw new HttpError(404, "Download nicht gefunden.");
                send(out, 204, null, null);
                break;
            default:
                throw new HttpError(404, "Adresse unbekannt.");
        }
    }

    private synchronized void checkPin(String given) throws HttpError {
        long now = SystemClock.elapsedRealtime();
        if (now < lockedUntil) throw new HttpError(429, "Zu viele falsche PINs. Bitte eine Minute warten.");
        if (given != null && MessageDigest.isEqual(given.getBytes(Library.UTF8), pin.getBytes(Library.UTF8))) {
            wrong = 0;
            return;
        }
        if (++wrong >= MAX_WRONG) {
            wrong = 0;
            lockedUntil = now + LOCK_MS;
        }
        throw new HttpError(401, "Die PIN stimmt nicht.");
    }

    private synchronized byte[] page() throws IOException {
        if (page == null) {
            InputStream in = ctx.getAssets().open("web/index.html");
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                page = b.toByteArray();
            } finally {
                Library.close(in);
            }
        }
        return page;
    }

    /** Die Seite trägt schon bei der PIN-Abfrage die Farben des Handys. */
    private byte[] themed() throws Exception {
        String s = new String(page(), Library.UTF8);
        return s.replace("/*THEME*/null", Theme.current(ctx).css().toString()).getBytes(Library.UTF8);
    }

    private String status() throws Exception {
        JSONObject o = Ui.onMain(() -> {
            Player p = Player.get();
            Player.VideoTarget v = p.video();
            Track t = v != null ? v.videoTrack() : p.current();
            return new JSONObject()
                    .put("title", t == null ? "" : t.display())
                    .put("playing", v != null ? v.videoPlaying() : p.isPlaying())
                    .put("pos", v != null ? v.videoPos() : p.pos())
                    .put("dur", v != null ? v.videoDur() : p.dur())
                    .put("vol", p.volume()).put("volMax", p.volumeMax())
                    .put("shuffle", p.shuffle()).put("repeat", p.repeat() != Player.OFF).put("repeatOne", p.repeat() == Player.ONE);
        });
        return o.put("free", Library.get().free()).put("downloads", Downloader.get().json()).put("theme", Theme.current(ctx).css()).toString();
    }

    private static int number(String s, int max) throws HttpError {
        try {
            int v = (int) Double.parseDouble(s);
            if (v >= 0 && v <= max) return v;
        } catch (RuntimeException ignored) {
            // fehlt oder ist keine Zahl
        }
        throw new HttpError(400, "Ungültiger Wert.");
    }

    private void control(final String cmd, final String value) throws Exception {
        if (cmd == null) throw new HttpError(400, "Befehl fehlt.");
        Ui.onMain(() -> {
            Player p = Player.get();
            switch (cmd) {
                case "toggle": p.toggle(); break;
                case "prev": p.prev(); break;
                case "next": p.next(); break;
                case "shuffle": p.toggleShuffle(); break;
                case "repeat": p.toggleRepeat(); break;
                case "seek": p.seek(number(value, Integer.MAX_VALUE / 1000)); break;
                case "list":
                    if (value == null || Lists.tracks(value).isEmpty()) throw new HttpError(404, "Diese Liste ist leer.");
                    Lists.play(Lists.id(value, null));
                    break;
                case "volume": p.setVolume(number(value, p.volumeMax())); break;
                case "play":
                    if (value == null) throw new HttpError(400, "Datei fehlt.");
                    Track t = Library.get().byId(value);
                    if (t == null) throw new HttpError(404, "Datei nicht gefunden.");
                    if (t.video) {
                        if (Build.VERSION.SDK_INT >= 29 && !App.visible()) // Android erlaubt es sonst nicht
                            throw new HttpError(409, "Für Videos bitte zuerst PocketMusic am Handy öffnen.");
                        ctx.startActivity(VideoActivity.intent(ctx, t).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } else {
                        List<Track> all = Library.get().list(false);
                        p.playList(all, all.indexOf(t));
                    }
                    break;
                default:
                    throw new HttpError(400, "Unbekannter Befehl.");
            }
            return null;
        });
    }

    private String files() throws JSONException {
        JSONArray a = new JSONArray();
        for (int i = 0; i < 2; i++) {
            for (Track t : Library.get().list(i == 1)) {
                a.put(new JSONObject().put("id", t.id).put("name", t.name)
                        .put("type", t.video ? "video" : "audio").put("size", t.size));
            }
        }
        return a.toString();
    }

    /** Playlists und automatische Listen; Letztere lassen sich nur abspielen */
    private static String playlists() throws Exception {
        return Ui.onMain(() -> {
            JSONArray a = new JSONArray();
            for (Playlists.Playlist p : Playlists.get().all()) a.put(playlist("list:" + p.name).put("fixed", Playlists.isFavorites(p)));
            for (String k : Lists.AUTO) a.put(playlist(k).put("auto", true));
            return a.toString();
        });
    }

    private static JSONObject playlist(String key) throws JSONException {
        JSONArray items = new JSONArray();
        for (Track t : Lists.tracks(key)) items.put(new JSONObject().put("id", t.id).put("name", t.display()).put("artist", t.artist));
        return new JSONObject().put("key", key).put("name", Lists.title(key)).put("items", items);
    }

    private static void playlist(final Request r) throws Exception {
        final String cmd = String.valueOf(r.query.get("cmd")), name = String.valueOf(r.query.get("name")), to = r.query.get("to"), id = r.query.get("id");
        Ui.onMain(() -> {
            Playlists all = Playlists.get();
            if (cmd.equals("create")) {
                if (all.create(name) == null) throw new HttpError(400, "Der Name ist leer oder schon vergeben.");
                return null;
            }
            Playlists.Playlist p = all.find(name);
            if (p == null) throw new HttpError(404, "Playlist nicht gefunden.");
            if (cmd.equals("rename") || cmd.equals("delete")) {
                if (Playlists.isFavorites(p)) throw new HttpError(400, "„Favoriten“ ist fest vorhanden.");
                if (cmd.equals("delete")) all.delete(p);
                else if (to == null || !all.rename(p, to)) throw new HttpError(400, "Der Name ist leer oder schon vergeben.");
                return null;
            }
            Track t = id == null ? null : Library.get().byId(id);
            if (t == null || t.video) throw new HttpError(404, "Datei nicht gefunden.");
            switch (cmd) {
                case "add": all.add(p, t.rel); break;
                case "remove": all.remove(p, t.rel); break;
                case "up": all.move(p, t.rel, -1); break;
                case "down": all.move(p, t.rel, 1); break;
                default: throw new HttpError(400, "Unbekannter Befehl.");
            }
            return null;
        });
        Library.get().touch();
    }

    // ---- Vom Handy auf den PC: ein Einmal-Link, denn beim Herunterladen kann der Browser keine PIN mitschicken

    private static final long TICKET_MS = 60000;
    private final Map<String, Object[]> tickets = new HashMap<>();

    private synchronized String ticket(String id) throws HttpError, JSONException {
        Track t = id == null ? null : Library.get().byId(id);
        if (t == null) throw new HttpError(404, "Datei nicht gefunden.");
        long now = SystemClock.elapsedRealtime();
        for (java.util.Iterator<Object[]> i = tickets.values().iterator(); i.hasNext(); ) if (now > (long) i.next()[1]) i.remove();
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder key = new StringBuilder();
        for (byte x : b) key.append(String.format(Locale.US, "%02x", x & 255));
        tickets.put(key.toString(), new Object[]{t, now + TICKET_MS});
        return new JSONObject().put("url", "/download/" + key).toString();
    }

    private void download(String key, OutputStream out) throws IOException, HttpError {
        Object[] t;
        synchronized (this) {
            t = tickets.remove(key);
        }
        if (t == null || SystemClock.elapsedRealtime() > (long) t[1]) throw new HttpError(404, "Dieser Link ist abgelaufen.");
        Track track = (Track) t[0];
        if (!track.file.exists()) throw new HttpError(404, "Datei nicht gefunden.");
        FileInputStream in = new FileInputStream(track.file);
        uploads.incrementAndGet(); // hält den Server wach
        try {
            out.write(("HTTP/1.1 200 OK\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n"
                    + "Content-Type: application/octet-stream\r\nContent-Length: " + track.file.length()
                    + "\r\nContent-Disposition: attachment; filename*=UTF-8''" + android.net.Uri.encode(track.name) + "\r\n\r\n").getBytes(Library.UTF8));
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; lastActivity = SystemClock.elapsedRealtime()) out.write(b, 0, n);
            out.flush();
        } finally {
            uploads.decrementAndGet();
            Library.close(in);
        }
    }

    private void delete(String id) throws Exception {
        if (id == null) throw new HttpError(400, "Datei fehlt.");
        final Track t = Library.get().byId(id);
        if (t == null) throw new HttpError(404, "Datei nicht gefunden.");
        if (!Library.get().delete(t)) throw new HttpError(500, "Die Datei lässt sich nicht löschen.");
    }

    private static String search(Request r) throws HttpError, JSONException {
        JSONArray a = new JSONArray();
        try {
            if (r.path.endsWith("/item")) {
                String id = r.query.get("id");
                if (id == null) throw new HttpError(400, "Kennung fehlt.");
                for (Archive.Entry e : Archive.files(id)) a.put(e.json());
            } else {
                for (Archive.Hit h : Archive.search(r.query.get("q"), "video".equals(r.query.get("type")))) a.put(h.json());
            }
        } catch (IOException e) {
            throw new HttpError(502, "Das Internet Archive ist nicht erreichbar.");
        }
        return a.toString();
    }

    // ---- Upload

    private void upload(Request r, InputStream in) throws IOException, HttpError {
        String length = r.headers.get("content-length");
        if (length == null) throw new HttpError(411, "Dateigröße fehlt.");
        long size;
        try {
            size = Long.parseLong(length);
        } catch (NumberFormatException e) {
            size = -1;
        }
        String name = clean(r.query.get("name"));
        if (size < 0 || name.length() == 0) throw new HttpError(400, "Ungültiger Dateiname oder ungültige Größe.");
        boolean side = name.indexOf('.') > 0 && Library.isSide(name);
        if (!side && Library.videoType(name) == null) throw new HttpError(415, "Dieser Dateityp ist nicht erlaubt.");
        uploads.incrementAndGet();
        try {
            Library.Progress alive = n -> lastActivity = SystemClock.elapsedRealtime();
            if (side) Library.get().storeSide(name, in, size, alive);
            else Library.get().store(name, in, size, alive);
        } catch (Library.StoreException e) {
            throw new HttpError(507, e.getMessage());
        } finally {
            lastActivity = SystemClock.elapsedRealtime();
            uploads.decrementAndGet();
        }
        Library.get().scan();
    }

    /** Entfernt Pfade und verbotene Zeichen, höchstens 200 Byte. Leer = ungültig. */
    static String clean(String raw) {
        if (raw == null) return "";
        String n = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1)
                .replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]", "").trim().replaceAll("^[.\\s]+", "");
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 ? n.substring(dot) : "", base = dot > 0 ? n.substring(0, dot) : n;
        if (ext.length() > 10) return "";
        while (base.length() > 0 && (base + ext).getBytes(Library.UTF8).length > 200)
            base = base.substring(0, base.offsetByCodePoints(base.length(), -1));
        return base.trim() + ext;
    }

    // ---- Antworten

    private static void sendJson(OutputStream out, int code, String json) throws IOException {
        send(out, code, "application/json; charset=utf-8", json.getBytes(Library.UTF8));
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws IOException {
        StringBuilder h = new StringBuilder("HTTP/1.1 ").append(code).append(' ').append(reason(code))
                .append("\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n");
        if (body != null) h.append("Content-Type: ").append(type).append("\r\nContent-Length: ").append(body.length).append("\r\n");
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(h.append("\r\n").toString().getBytes(Library.UTF8));
        if (body != null) b.write(body);
        out.write(b.toByteArray());
        out.flush();
    }

    private static String reason(int code) {
        switch (code) {
            case 200: return "OK";
            case 201: return "Created";
            case 204: return "No Content";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 404: return "Not Found";
            case 409: return "Conflict";
            case 411: return "Length Required";
            case 415: return "Unsupported Media Type";
            case 429: return "Too Many Requests";
            case 502: return "Bad Gateway";
            case 507: return "Insufficient Storage";
            default: return "Internal Server Error";
        }
    }
}
