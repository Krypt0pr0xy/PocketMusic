package de.pocketmusic.app;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.SystemClock;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Gemeinsam hören, Seite des Gastgebers. Gäste holen sich die Datei über den Webserver und richten ihre Wiedergabe
 * nach Uhr und Position dieses Handys. Ein eigener Code erlaubt nur Mithören und Wünschen, nicht die Verwaltung.
 */
final class Party implements Player.Listener {
    private static final int WAIT_MS = 3000, GONE_MS = 12000, FIXED_SEC = 15, MAX_WRONG = 10, MAX_UPLOADS = 200;
    private static final long LOCK_MS = 60000, MAX_FILE = 500L << 20;
    private static final Party INSTANCE = new Party();

    interface Listener { void onPartyChanged(); }

    private static final class Member {
        String name, role;
        long seen;
    }

    private Context ctx;
    private File dir;
    private volatile String code;
    private boolean ownServer;
    private int rev, uploads;
    private Listener listener;
    private final Map<String, Member> members = new LinkedHashMap<>();
    /** Titel-ID -> Name des Gastes */
    private final Map<String, String> wishes = new HashMap<>();
    private final List<Track> guests = new ArrayList<>();
    /** Adresse -> {falsche Versuche, gesperrt bis} */
    private final Map<String, long[]> wrong = new HashMap<>();
    /** Titel-ID -> Gäste, die dafür gestimmt haben */
    private final Map<String, Set<String>> votes = new HashMap<>();
    private boolean orchestra;
    private int seats;
    private String playing = "";
    private final Runnable shutdown = () -> {
        if (code == null && ownServer) WebServer.get().stop();
    };

    static Party get() { return INSTANCE; }

    void init(Context c) {
        ctx = c.getApplicationContext();
        dir = new File(c.getCacheDir(), "party");
        clean(dir);
    }

    static void clean(File dir) {
        File[] l = dir.listFiles();
        if (l != null) for (File f : l) f.delete();
        dir.mkdirs();
    }

    static String name(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("partyName", Build.MODEL == null ? "Handy" : Build.MODEL);
    }

    static void setName(Context c, String n) {
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("partyName", Library.clean(n)).apply();
    }

    boolean active() { return code != null; }
    String code() { return code; }
    void setListener(Listener l) { listener = l; }

    /** Adresse für den QR-Code, null solange unbekannt */
    String link() {
        String a = WebServer.get().address();
        return a == null || code == null ? null : a + "/p/" + code;
    }

    /** Liefert eine Fehlermeldung oder null. */
    String start() {
        if (active()) return null;
        Ui.MAIN.removeCallbacks(shutdown);
        boolean ran = WebServer.get().isRunning() && !ownServer;
        String error = WebServer.get().start();
        if (error != null) return error;
        ownServer = !ran;
        clean(dir);
        synchronized (this) {
            members.clear();
            wishes.clear();
            guests.clear();
            wrong.clear();
            uploads = seats = 0;
            votes.clear();
            code = String.format(Locale.US, "%06d", new SecureRandom().nextInt(1000000));
        }
        Player.get().addListener(this);
        PlayerService.sync(ctx);
        return null;
    }

    void stop() {
        if (!active()) return;
        List<Track> temp;
        synchronized (this) {
            code = null;
            temp = new ArrayList<>(guests);
            guests.clear();
            notifyAll();
        }
        Player.get().removeListener(this);
        for (Track t : temp) {
            Player.get().removed(t);
            t.file.delete();
        }
        Effects.setRole("all");
        orchestra = false;
        // Gäste sollen das Ende noch erfahren
        if (ownServer) Ui.MAIN.postDelayed(shutdown, WAIT_MS + 1500);
        PlayerService.sync(ctx);
        changed();
    }

    @Override
    public void onPlayerChanged() {
        Track t = Player.get().current();
        String now = t == null ? "" : t.id;
        if (!now.equals(playing)) { // neuer Titel: seine Stimmen sind verbraucht, der Rest wird neu sortiert
            playing = now;
            synchronized (this) {
                votes.remove(now);
            }
            arrange();
        }
        news();
    }

    private synchronized void news() {
        rev++;
        notifyAll();
    }

    // ---- Abstimmen und Orchester. Im Hauptthread

    boolean voting() { return ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("voting", false); }

    void setVoting(boolean on) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("voting", on).apply();
        arrange();
        news();
    }

    boolean orchestra() { return orchestra; }

    /** Die Gäste bekommen abwechselnd rechts und links, dieses Handy links. Jeder kann seine Rolle ändern. */
    void setOrchestra(boolean on) {
        orchestra = on;
        Effects.setRole(on ? "left" : "all");
        news();
    }

    synchronized int votes(String id) {
        Set<String> v = votes.get(id);
        return v == null ? 0 : v.size();
    }

    /** Meiste Stimmen zuerst, sonst bleibt die Reihenfolge. Kurz vor Schluss nicht mehr, der nächste Titel ist dann schon überall geladen. */
    private void arrange() {
        Player p = Player.get();
        if (!active() || !voting() || p.index() < 0) return;
        if (p.isPlaying() && p.dur() > 0 && p.dur() - p.pos() < FIXED_SEC) return;
        List<Track> next = new ArrayList<>(p.queue().subList(p.index() + 1, p.queue().size()));
        java.util.Collections.sort(next, (a, b) -> votes(b.id) - votes(a.id));
        p.arrange(next);
    }

    /** Stimme geben oder zurücknehmen. false, wenn das gerade nicht geht */
    boolean vote(final String track, final String guest) throws Exception {
        return Ui.onMain(() -> {
            Player p = Player.get();
            if (!voting() || guest == null || guest.length() > 40) return false;
            boolean there = false;
            for (int i = p.index() + 1; i < p.queue().size(); i++) there |= p.queue().get(i).id.equals(track);
            if (!there) return false;
            synchronized (this) {
                if (!members.containsKey(guest)) return false;
                Set<String> v = votes.get(track);
                if (v == null) votes.put(track, v = new HashSet<>());
                if (!v.remove(guest)) v.add(guest);
            }
            arrange();
            news();
            return true;
        });
    }

    private void changed() {
        Ui.MAIN.post(() -> {
            if (listener != null) listener.onPartyChanged();
        });
    }

    /** 0 = passt, sonst HTTP-Status */
    synchronized int check(String given, String ip) {
        if (code == null) return 410;
        long now = SystemClock.elapsedRealtime();
        long[] w = wrong.get(ip);
        if (w != null && now < w[1]) return 429;
        if (code.equals(given)) return 0;
        if (w == null) wrong.put(ip, w = new long[2]);
        if (++w[0] >= MAX_WRONG) {
            w[0] = 0;
            w[1] = now + LOCK_MS;
        }
        return 404;
    }

    synchronized List<String> names() {
        List<String> l = new ArrayList<>();
        for (Member m : members.values()) l.add(m.name);
        return l;
    }

    private void seen(String id, String name) {
        boolean news = false;
        long now = SystemClock.elapsedRealtime();
        synchronized (this) {
            if (id != null && id.length() <= 40 && (members.containsKey(id) || members.size() < 60)) {
                Member m = members.get(id);
                if (m == null) {
                    members.put(id, m = new Member());
                    m.role = seats++ % 2 == 0 ? "right" : "left";
                }
                String n = shortName(name);
                news = !n.equals(m.name);
                m.name = n;
                m.seen = now;
            }
            for (java.util.Iterator<Member> i = members.values().iterator(); i.hasNext(); ) {
                if (now - i.next().seen < GONE_MS) continue;
                i.remove();
                news = true;
            }
        }
        if (news) changed();
    }

    void left(String id) {
        synchronized (this) {
            if (members.remove(id) == null) return;
        }
        changed();
    }

    private static String shortName(String n) {
        n = n == null ? "" : Library.clean(n);
        return n.isEmpty() ? "Gast" : n.substring(0, Math.min(30, n.length()));
    }

    /** Wartet bis zu drei Sekunden auf eine Änderung, damit alle sofort davon erfahren. null = Runde beendet */
    String state(int known, final String guest, String name) throws Exception {
        seen(guest, name);
        synchronized (this) {
            long end = SystemClock.elapsedRealtime() + WAIT_MS;
            for (long left; code != null && known == rev && (left = end - SystemClock.elapsedRealtime()) > 0; ) wait(left);
            if (code == null) return null;
        }
        return Ui.onMain(() -> json(guest)).toString();
    }

    private JSONObject json(String guest) throws JSONException {
        Player p = Player.get();
        Track t = p.current(), next = p.peek();
        boolean video = p.video() != null;
        JSONObject o = new JSONObject();
        synchronized (this) {
            o.put("rev", rev).put("guests", members.size());
            Member m = members.get(guest);
            o.put("role", orchestra && m != null ? m.role : "").put("voting", voting());
        }
        o.put("host", name(ctx)).put("playing", p.sounding()).put("speed", p.speed()).put("video", video);
        // Position und Uhrzeit müssen zusammengehören
        o.put("at", SystemClock.elapsedRealtime()).put("pos", p.posMs());
        if (t != null && !video) {
            o.put("id", t.id).put("title", t.display()).put("artist", t.artist).put("dur", p.dur() * 1000L).put("live", t.live);
            if (t.url != null) o.put("url", t.stream != null ? t.stream : t.url);
        }
        if (next != null && next.url == null) o.put("next", next.id);
        JSONArray q = new JSONArray();
        List<Track> l = p.queue();
        for (int i = p.index() + 1; i < Math.min(l.size(), p.index() + 41); i++) q.put(item(l.get(i), guest));
        return o.put("queue", q);
    }

    private JSONObject item(Track t, String guest) throws JSONException {
        String by;
        boolean mine;
        synchronized (this) {
            by = wishes.get(t.id);
            mine = votes.containsKey(t.id) && votes.get(t.id).contains(guest);
        }
        return new JSONObject().put("id", t.id).put("title", t.display()).put("artist", t.artist).put("by", by == null ? "" : by)
                .put("votes", votes(t.id)).put("mine", mine);
    }

    /** Alle Titel, die sich Gäste wünschen können */
    String songs() throws Exception {
        JSONArray a = new JSONArray();
        for (Track t : Library.get().songs()) a.put(new JSONObject().put("id", t.id).put("title", t.display()).put("artist", t.artist));
        return a.toString();
    }

    /** Nur was gerade läuft oder als Nächstes kommt, nicht die ganze Sammlung */
    Track file(final String id) throws Exception {
        return Ui.onMain(() -> {
            Player p = Player.get();
            List<Track> l = p.queue();
            for (int i = Math.max(0, p.index() - 1); i < Math.min(l.size(), p.index() + 3); i++)
                if (l.get(i).id.equals(id) && l.get(i).file != null) return l.get(i);
            Track n = p.peek();
            return n != null && n.id.equals(id) ? n : null;
        });
    }

    /** false = steht schon an oder läuft */
    boolean wish(final Track t, final String name, final String guest) throws Exception {
        return Ui.onMain(() -> {
            Set<String> known;
            synchronized (this) {
                known = new HashSet<>(wishes.keySet());
            }
            if (!Player.get().wish(t, known)) return false;
            synchronized (this) {
                wishes.put(t.id, shortName(name));
                if (guest != null && members.containsKey(guest)) votes.put(t.id, new HashSet<>(java.util.Collections.singleton(guest)));
            }
            arrange();
            news();
            return true;
        });
    }

    /** Lied vom Handy eines Gastes; es wird nach der Runde gelöscht. */
    void upload(String name, InputStream in, long size, String by, String guest) throws Exception {
        if (size > MAX_FILE) throw new Library.StoreException("Die Datei ist zu groß.");
        if (size > dir.getUsableSpace() - (100L << 20)) throw new Library.StoreException("Der Speicher des Gastgebers ist voll.");
        File f;
        synchronized (this) {
            if (uploads >= MAX_UPLOADS) throw new Library.StoreException("In dieser Runde sind schon genug Lieder dazugekommen.");
            f = new File(dir, ++uploads + "-" + name);
        }
        boolean ok = false;
        try {
            Library.receive(in, f, size, n -> {
                if (!active()) throw new IOException("beendet");
            });
            Track t = new Track("party/" + f.getName(), f, false);
            meta(t, name);
            synchronized (this) {
                if (!active()) return;
                guests.add(t);
            }
            ok = true;
            wish(t, by, guest);
        } finally {
            if (!ok) f.delete();
        }
    }

    private static void meta(Track t, String name) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(t.file.getAbsolutePath());
            t.title = Library.clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
            t.artist = Library.clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
            t.dur = Library.parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000;
        } catch (RuntimeException ignored) {
            // Dateiname genügt
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
        if (t.title.isEmpty()) t.title = name.substring(0, name.lastIndexOf('.'));
        t.meta = true;
    }
}
