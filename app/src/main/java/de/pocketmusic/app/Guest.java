package de.pocketmusic.app;

import android.content.Context;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.DhcpInfo;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Gemeinsam hören, Seite des Gastes: lädt das laufende und das nächste Lied vom Gastgeber und hält die eigene
 * Wiedergabe über einen Uhrenabgleich im Takt. Öffentliche Methoden nur im Hauptthread benutzen.
 */
@SuppressWarnings("deprecation")
final class Guest implements MediaPlayer.OnPreparedListener, MediaPlayer.OnErrorListener, MediaPlayer.OnSeekCompleteListener,
        MediaPlayer.OnCompletionListener, AudioManager.OnAudioFocusChangeListener {
    private static final int TICK_MS = 200, LEAD_MS = 300, JUMP_MS = 350;
    private static final Guest INSTANCE = new Guest();

    interface Listener { void onGuestChanged(); }

    /** Runde beendet oder Code falsch */
    static final class Refused extends IOException {
        Refused(String m) { super(m); }
    }

    private Context ctx;
    private AudioManager am;
    private File dir;
    private Listener listener;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final String id = UUID.randomUUID().toString();
    private volatile int session;
    private volatile String base;
    private volatile JSONObject state;
    /** Uhr des Gastgebers minus eigene Uhr */
    private volatile long clock;
    private volatile boolean clockKnown;
    private int ahead;
    private boolean muted, interrupted, broken;
    private String info = "";
    private MediaPlayer mp;
    private String loaded;
    private boolean ready, seeking, ended;
    private long seekStart, lastJump, startedAt;
    private int seekTo;
    private float speed = 1, volume = 1;
    /** Selbst gewählte Lautsprecher-Rolle, null = was der Gastgeber verteilt */
    private String role;
    private double drift;
    private WifiManager.WifiLock wifi;
    private PowerManager.WakeLock wake;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!active()) return;
            sync();
            Ui.MAIN.postDelayed(this, TICK_MS);
        }
    };

    static Guest get() { return INSTANCE; }

    void init(Context c) {
        ctx = c.getApplicationContext();
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        dir = new File(c.getCacheDir(), "guest");
        Party.clean(dir);
        ahead = c.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("ahead", 0);
    }

    boolean active() { return base != null; }
    JSONObject state() { return state; }
    boolean muted() { return muted; }
    String info() { return info; }
    int ahead() { return ahead; }
    void setListener(Listener l) { listener = l; }

    /** Ausgleich für träge Bluetooth-Kopfhörer: so viele Millisekunden früher spielen */
    void setAhead(int ms) {
        ahead = ms;
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("ahead", ms).apply();
    }

    void setRole(String r) {
        role = r;
        applyRole();
    }

    private void applyRole() {
        String given = state == null ? "" : state.optString("role");
        Effects.setRole(role != null ? role : given.isEmpty() ? "all" : given);
    }

    void roleChanged() {
        if (mp != null) Effects.volume(mp, volume);
    }

    private void changed() {
        if (listener != null) listener.onGuestChanged();
        PlayerService.sync(ctx);
    }

    // ---- Netz: das WLAN benutzen, auch wenn es kein Internet hat und Android lieber über Mobilfunk ginge

    private static Network wlan(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities x = cm.getNetworkCapabilities(n);
            if (x != null && x.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return n;
        }
        return null;
    }

    static HttpURLConnection open(Context ctx, String url) throws IOException {
        Network n = wlan(ctx);
        URL u = new URL(url);
        HttpURLConnection c = (HttpURLConnection) (n == null ? u.openConnection() : n.openConnection(u));
        c.setConnectTimeout(4000);
        c.setReadTimeout(10000);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        return c;
    }

    private static void check(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        if (code < 300) return;
        String m = "Fehler " + code;
        try {
            m = new JSONObject(Json.text(c.getErrorStream(), 10000)).getString("error");
        } catch (IOException | JSONException | RuntimeException ignored) {
            // ohne Begründung
        }
        if (code == 410 || code == 404 || code == 429) throw new Refused(m);
        throw new Library.StoreException(m);
    }

    private static String get(Context c, String url) throws IOException {
        HttpURLConnection h = open(c, url);
        try {
            check(h);
            return Json.text(h.getInputStream(), 8 << 20);
        } finally {
            h.disconnect();
        }
    }

    /** Sucht zwei Sekunden lang Runden im selben Netz: Adresse -> Name. Nicht im Hauptthread */
    static Map<String, String> find(Context c) {
        Map<String, String> found = new LinkedHashMap<>();
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            s.setBroadcast(true);
            s.setSoTimeout(400);
            Network n = wlan(c);
            if (n != null && Build.VERSION.SDK_INT >= 22) n.bindSocket(s);
            List<InetAddress> to = new ArrayList<>();
            to.add(InetAddress.getByName("255.255.255.255"));
            DhcpInfo d = ((WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE)).getDhcpInfo();
            if (d != null && d.gateway != 0) to.add(ip(d.gateway)); // Gastgeber mit eigenem Hotspot
            if (d != null && d.ipAddress != 0 && d.netmask != 0) to.add(ip(d.ipAddress | ~d.netmask));
            byte[] q = Finder.PARTY.getBytes(Library.UTF8), b = new byte[512];
            for (int round = 0; round < 5; round++) {
                for (InetAddress a : to) {
                    try {
                        s.send(new DatagramPacket(q, q.length, a, Finder.PORT));
                    } catch (IOException ignored) {
                        // z. B. Rundruf im Netz gesperrt
                    }
                }
                try {
                    while (true) {
                        DatagramPacket p = new DatagramPacket(b, b.length);
                        s.receive(p);
                        JSONObject o = new JSONObject(new String(b, 0, p.getLength(), Library.UTF8));
                        found.put(p.getAddress().getHostAddress() + ":" + o.getInt("port"), Library.clean(o.getString("name")));
                    }
                } catch (SocketTimeoutException ignored) {
                    // nächste Runde
                }
            }
        } catch (IOException | JSONException | RuntimeException e) {
            Log.w("PocketMusic", "Suche nach Runden", e);
        } finally {
            if (s != null) s.close();
        }
        return found;
    }

    private static InetAddress ip(int le) throws IOException {
        return InetAddress.getByAddress(new byte[]{(byte) le, (byte) (le >> 8), (byte) (le >> 16), (byte) (le >> 24)});
    }

    /** Nur Adressen im eigenen Netz; null, wenn etwas nicht stimmt */
    static String link(String host, String code) {
        if (host == null || code == null) return null;
        host = host.trim().replaceFirst("^http://", "").replaceFirst("/.*$", "");
        code = code.replaceAll("\\s", "");
        if (host.indexOf(':') < 0) host += ":" + WebServer.PORT;
        if (!code.matches("\\d{6}") || !host.matches("(10|127|169\\.254|192\\.168|172\\.(1[6-9]|2\\d|3[01]))(\\.\\d{1,3}){2,3}:\\d{2,5}")) return null;
        return "http://" + host + "/p/" + code;
    }

    // ---- Beitreten und Verlassen

    void join(String link) {
        leave("");
        if (Party.get().active()) Party.get().stop();
        Player.get().pauseAny();
        base = link;
        info = "Verbindet …";
        muted = interrupted = clockKnown = false;
        role = null;
        volume = 1;
        focus();
        wifi = ((WifiManager) ctx.getSystemService(Context.WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketMusic:guest");
        wifi.acquire();
        wake = ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketMusic:guest");
        wake.acquire(12 * 3600000L);
        final int mine = ++session;
        new Thread(() -> talk(mine, link), "guest").start();
        Ui.MAIN.post(tick);
        changed();
    }

    void leave(String why) {
        if (!active()) return;
        final String old = base;
        session++;
        base = null;
        state = null;
        info = why;
        Ui.MAIN.removeCallbacks(tick);
        release();
        Effects.setRole("all");
        am.abandonAudioFocus(this);
        wifi.release();
        if (wake.isHeld()) wake.release();
        loader.execute(() -> {
            if (!active()) Party.clean(dir);
        });
        new Thread(() -> {
            try {
                get(ctx, old + "/leave?guest=" + id);
            } catch (IOException ignored) {
                // Gastgeber merkt es nach ein paar Sekunden selbst
            }
        }, "guest-leave").start();
        changed();
        if (!why.isEmpty()) Ui.toast(ctx, why);
    }

    private void talk(final int mine, String link) {
        int rev = -1, fails = 0;
        long synced = 0;
        while (session == mine) {
            try {
                if (!clockKnown || SystemClock.elapsedRealtime() - synced > 30000) {
                    measureClock(link);
                    synced = SystemClock.elapsedRealtime();
                }
                final JSONObject s = new JSONObject(get(ctx, link + "/state?rev=" + rev + "&guest=" + id + "&name=" + Uri.encode(Party.name(ctx))));
                rev = s.getInt("rev");
                fails = 0;
                if (session != mine) return;
                state = s;
                fetch(mine, link, s);
                Ui.MAIN.post(() -> {
                    if (session != mine) return;
                    info = "";
                    applyRole();
                    sync();
                    changed();
                });
            } catch (final Refused e) {
                Ui.MAIN.post(() -> {
                    if (session == mine) leave(e.getMessage());
                });
                return;
            } catch (IOException | JSONException e) {
                Log.d("PocketMusic", "Gastgeber antwortet nicht: " + e);
                final boolean over = ++fails > 12;
                Ui.MAIN.post(() -> {
                    if (session != mine) return;
                    if (over) {
                        leave("Der Gastgeber ist nicht mehr erreichbar.");
                        return;
                    }
                    info = "Verbindung unterbrochen, versucht es weiter …";
                    changed();
                });
                SystemClock.sleep(Math.min(3000, 500L * fails));
            }
        }
    }

    /**
     * Die schnellste von mehreren Messungen zählt. Jede Anfrage baut eine neue Verbindung auf (ein Hin und Her),
     * erst danach geht die Frage hin und die Antwort zurück: Die Uhr wird also nach drei Vierteln der Zeit gelesen.
     */
    private void measureClock(String link) throws IOException, JSONException {
        long best = Long.MAX_VALUE, offset = 0;
        for (int i = 0; i < 8; i++) {
            long a = SystemClock.elapsedRealtimeNanos();
            long host = new JSONObject(get(ctx, link + "/time")).getLong("t");
            long took = SystemClock.elapsedRealtimeNanos() - a;
            if (took >= best) continue;
            best = took;
            offset = host - (a + took * 3 / 4) / 1000000;
        }
        if (clockKnown && best > 80000000L) return; // Netz gerade träge, alte Messung ist besser
        clock = offset;
        clockKnown = true;
    }

    // ---- Dateien

    private File file(String track) { return new File(dir, track.replaceAll("[^0-9a-f]", "")); }

    private void fetch(final int mine, final String link, JSONObject s) {
        final String now = s.has("url") ? "" : s.optString("id"), next = s.optString("next");
        loader.execute(() -> {
            if (session != mine) return;
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) if (!f.getName().equals(now) && !f.getName().equals(next)) f.delete();
            for (String t : new String[]{now, next}) {
                if (t.isEmpty() || file(t).exists() || !wanted(mine, t)) continue;
                try {
                    download(mine, link, t);
                    Ui.MAIN.post(this::sync);
                } catch (IOException e) {
                    Log.d("PocketMusic", "Lied nicht geladen: " + e);
                }
            }
        });
    }

    private boolean wanted(int mine, String t) {
        JSONObject s = state;
        return session == mine && s != null && (t.equals(s.optString("id")) || t.equals(s.optString("next")));
    }

    private void download(int mine, String link, String t) throws IOException {
        File part = new File(dir, "part");
        HttpURLConnection c = open(ctx, link + "/file/" + t);
        InputStream in = null;
        OutputStream out = null;
        try {
            check(c);
            in = c.getInputStream();
            out = new FileOutputStream(part);
            byte[] b = new byte[65536];
            long got = 0;
            for (int n; (n = in.read(b)) > 0; got += n) {
                if (!wanted(mine, t)) throw new IOException("nicht mehr gebraucht");
                out.write(b, 0, n);
            }
            if (got != c.getContentLength()) throw new IOException("unvollständig");
            out.close();
            out = null;
            part.renameTo(file(t));
        } finally {
            Library.close(in);
            Library.close(out);
            c.disconnect();
            part.delete();
        }
    }

    // ---- Lieder hinzufügen. Beides nicht im Hauptthread

    /** Was der Gastgeber hat; die Kennung steht in url. */
    List<Track> songs() throws IOException, JSONException {
        List<Track> l = new ArrayList<>();
        JSONArray a = new JSONArray(get(ctx, base + "/songs"));
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            l.add(new Track(o.getString("id"), o.optString("title"), o.optString("artist"), 0, false));
        }
        return l;
    }

    void vote(String track) throws IOException {
        HttpURLConnection c = open(ctx, base + "/vote?guest=" + id + "&id=" + track);
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(0);
            c.getOutputStream().close();
            check(c);
        } finally {
            c.disconnect();
        }
    }

    void wish(Track t) throws IOException {
        String q = "?guest=" + id + "&name=" + Uri.encode(Party.name(ctx));
        boolean own = t.file != null;
        HttpURLConnection c = open(ctx, base + (own ? "/upload" + q + "&file=" + Uri.encode(t.name) : "/wish" + q + "&id=" + t.url));
        try {
            c.setRequestMethod(own ? "PUT" : "POST");
            c.setDoOutput(true);
            c.setReadTimeout(30000);
            c.setFixedLengthStreamingMode(own ? t.file.length() : 0);
            OutputStream out = c.getOutputStream();
            if (own) {
                InputStream in = new FileInputStream(t.file);
                try {
                    byte[] b = new byte[65536];
                    for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                } finally {
                    Library.close(in);
                }
            }
            out.close();
            check(c);
        } finally {
            c.disconnect();
        }
    }

    // ---- Wiedergabe im Takt

    private boolean focus() {
        return am.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    /** Nur auf diesem Handy anhalten oder wieder einsteigen */
    void mute(boolean on) {
        if (!active() || muted == on) return;
        if (!on) {
            Player.get().pauseAny();
            if (!focus()) return;
            interrupted = false;
        }
        muted = on;
        sync();
        changed();
    }

    @Override
    public void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS) mute(true);
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) interrupted = true;
        else if (change == AudioManager.AUDIOFOCUS_GAIN) interrupted = false;
        volume = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ? 0.2f : 1;
        roleChanged();
        if (active()) sync();
    }

    private void release() {
        if (mp != null) mp.release();
        mp = null;
        loaded = null;
        ready = seeking = ended = broken = false;
        speed = 1;
        drift = 0;
    }

    private void load(String track, String url) {
        release();
        loaded = track;
        mp = new MediaPlayer();
        if (Effects.session() > 0) mp.setAudioSessionId(Effects.session());
        Effects.volume(mp, volume);
        mp.setOnPreparedListener(this);
        mp.setOnErrorListener(this);
        mp.setOnSeekCompleteListener(this);
        mp.setOnCompletionListener(this);
        mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
        try {
            mp.setDataSource(url.isEmpty() ? file(track).getPath() : url);
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            broken = true;
        }
    }

    /** Wo der Gastgeber jetzt gerade ist, samt eigenem Ausgleich */
    private double target(JSONObject s) {
        double t = s.optDouble("pos");
        if (s.optBoolean("playing")) t += (SystemClock.elapsedRealtime() + clock - s.optLong("at")) * s.optDouble("speed", 1);
        return t + ahead;
    }

    private void sync() {
        JSONObject s = state;
        if (s == null) return;
        String track = s.optString("id"), url = s.optString("url");
        if (track.isEmpty()) {
            release();
            return;
        }
        if (!track.equals(loaded)) {
            if (url.isEmpty() && !file(track).exists()) {
                if (mp != null) release(); // das alte Lied nicht weiterspielen
                return;
            }
            load(track, url);
            return;
        }
        if (!ready || broken) return;
        long now = SystemClock.elapsedRealtime();
        if (!s.optBoolean("playing") || muted || interrupted || !clockKnown) {
            seeking = false;
            if (mp.isPlaying()) mp.pause();
            return;
        }
        if (s.optBoolean("live")) {
            if (!mp.isPlaying()) mp.start();
            return;
        }
        double target = target(s);
        int length = mp.getDuration();
        if (ended && target < length - 2000) ended = false; // Gastgeber hat zurückgespult oder wiederholt
        if (ended || (length > 0 && target > length - 100)) return;
        if (seeking && now - seekStart < 4000) return;
        if (!mp.isPlaying()) {
            jump(target, s);
            return;
        }
        if (now - startedAt < 400) return;
        double d = mp.getCurrentPosition() - target;
        if (Math.abs(d) > JUMP_MS || (!Player.canSpeed() && Math.abs(d) > 100)) {
            if (now - lastJump > (Player.canSpeed() ? 2500 : 8000)) jump(target, s);
            return;
        }
        drift = drift * 0.6 + d * 0.4;
        float host = (float) s.optDouble("speed", 1);
        // kleine Abweichungen unhörbar über das Tempo ausgleichen
        float want = Math.abs(drift) < 12 ? host : host * (float) (1 - Math.max(-0.04, Math.min(0.04, drift / 2500)));
        if (Player.canSpeed() && Math.abs(want - speed) > 0.002) setSpeed(want);
    }

    private void setSpeed(float v) {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(v));
        } catch (RuntimeException e) {
            Log.d("PocketMusic", "Tempo nicht möglich: " + e);
        }
        speed = v;
    }

    /** Springt etwas voraus und startet, wenn der Gastgeber dort ankommt. */
    private void jump(double target, JSONObject s) {
        lastJump = seekStart = SystemClock.elapsedRealtime();
        drift = 0;
        if (mp.isPlaying()) mp.pause();
        if (target < 80 && mp.getCurrentPosition() == 0) {
            begin();
            return;
        }
        seeking = true;
        seekTo = (int) Math.max(0, target + LEAD_MS * s.optDouble("speed", 1));
        if (Build.VERSION.SDK_INT >= 26) mp.seekTo(seekTo, MediaPlayer.SEEK_CLOSEST);
        else mp.seekTo(seekTo);
    }

    private void begin() {
        startedAt = SystemClock.elapsedRealtime();
        mp.start();
        float host = state == null ? 1 : (float) state.optDouble("speed", 1);
        if (Player.canSpeed() && speed != host) setSpeed(host);
    }

    @Override
    public void onSeekComplete(final MediaPlayer m) {
        if (m != mp || !seeking || state == null) return;
        long wait = (long) (seekTo - target(state));
        Ui.MAIN.postDelayed(() -> {
            if (m != mp || !seeking) return;
            seeking = false;
            begin();
        }, Math.max(0, Math.min(wait, 1000)));
    }

    @Override
    public void onPrepared(MediaPlayer m) {
        if (m != mp) return;
        ready = true;
        sync();
    }

    @Override public void onCompletion(MediaPlayer m) { if (m == mp) ended = true; }

    @Override
    public boolean onError(MediaPlayer m, int what, int extra) {
        if (m == mp && !broken) {
            broken = true;
            Ui.toast(ctx, "Dieses Lied lässt sich hier nicht abspielen.");
        }
        return true;
    }

    /** Lädt das laufende Lied noch? */
    boolean loading() { return state != null && !state.optString("id").isEmpty() && !ready && !broken; }

    int pos() { return state == null ? 0 : (int) Math.max(0, (target(state) - ahead) / 1000); }
}
