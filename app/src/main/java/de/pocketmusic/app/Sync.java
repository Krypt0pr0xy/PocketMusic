package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Abgleich mit dem gekoppelten PC und „hier weiterhören“. Der PC fragt an und überträgt, das Handy antwortet nur.
 * Der Schlüssel aus der Kopplung ersetzt die PIN allein für /sync/.
 */
final class Sync {
    private static final long PC_GONE_MS = 15000;
    private static Context ctx;
    private static SharedPreferences prefs;
    /** Server wurde von Hand ausgeschaltet: bis zum nächsten App-Start nicht selbst einschalten */
    static boolean off;
    private static JSONObject pc;
    private static long seen;
    private static volatile boolean pausePc;

    private Sync() {}

    static void init(Context c) {
        ctx = c.getApplicationContext();
        prefs = c.getSharedPreferences("sync", Context.MODE_PRIVATE);
        pc = null;
        off = pausePc = false;
    }

    static boolean paired() { return prefs.contains("token"); }
    static String pcName() { return prefs.getString("pc", "PC"); }
    static String id() { return prefs.getString("id", ""); }
    static boolean auto() { return prefs.getBoolean("auto", true); }
    static void setAuto(boolean on) { prefs.edit().putBoolean("auto", on).apply(); }

    private static String random() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.US, "%02x", x & 255));
        return s.toString();
    }

    /** Eine neue Kopplung ersetzt die alte. */
    static String pair(String name) throws JSONException {
        String n = Library.clean(name == null ? "" : name), token = random(), id = random();
        prefs.edit().putString("token", token).putString("id", id).putString("pc", n.isEmpty() ? "PC" : n.substring(0, Math.min(40, n.length()))).apply();
        return new JSONObject().put("token", token).put("id", id).put("name", Build.MODEL == null ? "Handy" : Build.MODEL).toString();
    }

    static void unpair() {
        prefs.edit().remove("token").remove("id").remove("pc").apply();
        pc = null;
    }

    static boolean allowed(String token) {
        String mine = prefs.getString("token", null);
        return mine != null && token != null && MessageDigest.isEqual(mine.getBytes(Library.UTF8), token.getBytes(Library.UTF8));
    }

    /** App geöffnet: für den PC erreichbar sein. Der Server schaltet sich ohne Nutzung wieder ab. */
    static void wake() {
        if (paired() && auto() && !off && !WebServer.get().isRunning()) WebServer.get().startOnWifi();
    }

    /** Hält den Server an, solange die App benutzt wird */
    static boolean busy() { return paired() && auto() && (App.visible() || Player.get().isPlaying()); }

    static String files() throws JSONException {
        JSONArray a = new JSONArray();
        for (Track t : Library.get().songs()) {
            int from = t.rel.indexOf('/') + 1, to = t.rel.lastIndexOf('/');
            a.put(new JSONObject().put("id", t.id).put("name", t.name).put("dir", to > from ? t.rel.substring(from, to) : "").put("size", t.size));
        }
        return a.toString();
    }

    /** Unterordner vom PC, jeder Teil bereinigt */
    static String dir(String raw) {
        StringBuilder b = new StringBuilder();
        int depth = 0;
        for (String p : (raw == null ? "" : raw).split("/")) {
            p = WebServer.clean(p);
            if (p.isEmpty() || (depth == 0 && p.equals(Podcasts.DIR)) || ++depth > 4) continue;
            b.append(b.length() == 0 ? "" : "/").append(p);
        }
        return b.toString();
    }

    /** Der PC meldet, was dort läuft, und erfährt, was hier läuft. Im Hauptthread */
    static String exchange(String pcState) throws JSONException {
        JSONObject now = pcState.isEmpty() ? new JSONObject() : new JSONObject(pcState);
        boolean news = pc == null || !now.optString("title").equals(pc.optString("title")) || SystemClock.elapsedRealtime() - seen > PC_GONE_MS;
        pc = now;
        seen = SystemClock.elapsedRealtime();
        Player p = Player.get();
        Track t = p.current();
        JSONObject o = new JSONObject().put("free", Library.get().free()).put("pause", pausePc);
        pausePc = false;
        if (t != null && t.file != null && !t.rel.startsWith("party/")) {
            o.put("song", new JSONObject().put("id", t.id).put("name", t.name).put("size", t.size).put("title", t.display()).put("artist", t.artist)
                    .put("pos", p.posMs()).put("dur", p.dur()).put("playing", p.isPlaying()));
        }
        if (news) Library.get().touch();
        return o.toString();
    }

    /** Was am PC läuft oder dort angehalten wurde; null, wenn nichts zum Weiterhören da ist */
    static String offer() {
        if (pc == null || SystemClock.elapsedRealtime() - seen > PC_GONE_MS) return null;
        String title = pc.optString("title");
        if (title.isEmpty() || pc.optLong("pos") < 1000) return null;
        Player p = Player.get();
        if (p.isPlaying() && !pc.optBoolean("playing")) return null;
        return title;
    }

    /** Übernimmt das Lied vom PC an derselben Stelle. false, wenn es hier noch fehlt */
    static boolean takeOver() {
        if (offer() == null) return true;
        Track found = null;
        String want = key(pc.optString("name"), pc.optLong("size"));
        for (Track t : Library.get().list(false)) if (key(t.name, t.size).equals(want)) found = t;
        if (found == null) return false;
        long pos = pc.optLong("pos") + (pc.optBoolean("playing") ? SystemClock.elapsedRealtime() - seen : 0);
        pausePc = pc.optBoolean("playing");
        List<Track> all = Library.get().songs();
        int at = all.indexOf(found);
        Player.get().playAt(at < 0 ? Collections.singletonList(found) : all, Math.max(0, at), (int) pos);
        pc = null;
        return true;
    }

    /** Gleiche Datei auf beiden Geräten: Name ohne „ (2)“ und Größe. Dieselbe Regel steht in sync.py. */
    static String key(String name, long size) {
        name = WebServer.clean(name).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return base.replaceFirst(" \\(\\d+\\)$", "") + (dot > 0 ? name.substring(dot) : "") + "|" + size;
    }
}
