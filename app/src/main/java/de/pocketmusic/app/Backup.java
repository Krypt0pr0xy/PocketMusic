package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Sicherung als ZIP-Datei: Playlists, Favoriten, Sender, Podcast-Abos, eigene Angaben, Cover, Zählung und Einstellungen.
 * Nicht dabei: die Musik selbst sowie PIN und Kopplung mit dem PC.
 */
final class Backup {
    private static final String[] PREFS = {"edits", "effects", "settings", "player", "episodes", "heard", "stats", "videos", "sorter", "loudness", "discover"},
            FILES = {"playlists.json", "radio.json", "podcasts.json", "online.json"};
    private static final List<String> SKIP = Arrays.asList("current", "pos", "podcastCheck", "since");
    private static final String DATA = "pocketmusic.json";
    private static final int VERSION = 1, MAX = 32 << 20;

    private Backup() {}

    static void write(Context c, OutputStream to) throws IOException {
        ZipOutputStream z = new ZipOutputStream(to);
        try {
            JSONObject all = new JSONObject(), prefs = new JSONObject();
            for (String p : PREFS) {
                JSONObject o = new JSONObject();
                for (Map.Entry<String, ?> e : c.getSharedPreferences(p, Context.MODE_PRIVATE).getAll().entrySet()) {
                    Object v = e.getValue();
                    if (SKIP.contains(e.getKey()) || v == null || v instanceof java.util.Set) continue;
                    String type = v instanceof Integer ? "i" : v instanceof Long ? "l" : v instanceof Float ? "f" : v instanceof Boolean ? "b" : "s";
                    o.put(e.getKey(), type + v);
                }
                prefs.put(p, o);
            }
            JSONObject files = new JSONObject(); // zum Wiederfinden, wenn die Musik am neuen Ort anders einsortiert ist
            for (Library.Track t : Library.get().list(false)) files.put(t.rel, Sync.key(t.name, t.size));
            all.put("version", VERSION).put("prefs", prefs).put("files", files);
            z.putNextEntry(new ZipEntry(DATA));
            z.write(all.toString().getBytes(Library.UTF8));
            for (String f : FILES) add(z, f, new File(c.getFilesDir(), f));
            File[] covers = new File(c.getFilesDir(), "covers").listFiles();
            if (covers != null) for (File f : covers) add(z, "covers/" + f.getName(), f);
            z.finish();
            z.flush();
        } catch (JSONException e) {
            throw new IOException(e);
        } finally {
            Library.close(z);
        }
    }

    private static void add(ZipOutputStream z, String name, File f) throws IOException {
        if (!f.exists()) return;
        z.putNextEntry(new ZipEntry(name));
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) z.write(b, 0, n);
        } finally {
            in.close();
        }
    }

    /** Ersetzt den jetzigen Stand. Erst alles lesen, dann schreiben: eine kaputte Datei ändert nichts. Nicht im Hauptthread */
    static void read(final Context c, InputStream from) throws IOException {
        final Map<String, String> texts = new HashMap<>();
        final File tmp = new File(c.getCacheDir(), "backup");
        Party.clean(tmp);
        tmp.mkdirs();
        ZipInputStream z = new ZipInputStream(from);
        try {
            long total = 0;
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String n = e.getName();
                boolean cover = n.matches("covers/[0-9a-f]{16}\\.jpg");
                if (!cover && !n.equals(DATA) && !Arrays.asList(FILES).contains(n)) continue;
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int k; (k = z.read(buf)) > 0; ) {
                    b.write(buf, 0, k);
                    if (b.size() > MAX || (total += k) > 1L << 30) throw new IOException("Zu groß");
                }
                if (!cover) texts.put(n, new String(b.toByteArray(), Library.UTF8));
                else {
                    FileOutputStream o = new FileOutputStream(new File(tmp, n.substring(7)));
                    try {
                        b.writeTo(o);
                    } finally {
                        o.close();
                    }
                }
            }
            if (!texts.containsKey(DATA)) throw new IOException("Keine Sicherung");
            final JSONObject all = new JSONObject(texts.get(DATA));
            if (all.getInt("version") > VERSION) throw new Library.StoreException("Die Sicherung stammt aus einer neueren Version. Bitte zuerst die App aktualisieren.");
            final Map<String, String> rels = moved(all.getJSONObject("files"));
            for (String f : FILES) if (texts.containsKey(f)) new JSONArray(texts.get(f)); // lesbar?
            Ui.onMain(() -> {
                apply(c, all.getJSONObject("prefs"), texts, tmp, rels);
                return null;
            });
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e);
        } finally {
            Library.close(z);
            Party.clean(tmp);
        }
    }

    /** Alter Pfad -> Pfad hier, für Lieder, die jetzt anders einsortiert sind */
    private static Map<String, String> moved(JSONObject files) throws JSONException {
        Map<String, String> here = new HashMap<>(), out = new HashMap<>();
        for (Library.Track t : Library.get().list(false)) here.put(Sync.key(t.name, t.size), t.rel);
        for (java.util.Iterator<String> i = files.keys(); i.hasNext(); ) {
            String rel = i.next(), now = here.get(files.getString(rel));
            if (now != null && Library.get().byRel(rel) == null) out.put(rel, now);
        }
        return out;
    }

    private static void apply(Context c, JSONObject prefs, Map<String, String> texts, File covers, Map<String, String> rels) throws JSONException, IOException {
        for (String p : PREFS) {
            JSONObject o = prefs.optJSONObject(p);
            if (o == null) continue;
            SharedPreferences.Editor e = c.getSharedPreferences(p, Context.MODE_PRIVATE).edit();
            if (!p.equals("player")) e.clear();
            for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) {
                String k = i.next(), s = o.getString(k), v = s.substring(1), key = rel(k, rels);
                switch (s.charAt(0)) {
                    case 'i': e.putInt(key, Integer.parseInt(v)); break;
                    case 'l': e.putLong(key, Long.parseLong(v)); break;
                    case 'f': e.putFloat(key, Float.parseFloat(v)); break;
                    case 'b': e.putBoolean(key, Boolean.parseBoolean(v)); break;
                    default: e.putString(key, rels.containsKey(v) ? rels.get(v) : v);
                }
            }
            if (p.equals("sorter")) e.putLong("since", System.currentTimeMillis());
            e.commit();
        }
        for (String f : FILES) if (texts.containsKey(f)) Json.save(new File(c.getFilesDir(), f), new JSONArray(texts.get(f)));
        Map<String, String> ids = new HashMap<>();
        for (Map.Entry<String, String> e : rels.entrySet()) ids.put(Library.hash(e.getKey()), Library.hash(e.getValue()));
        File dir = new File(c.getFilesDir(), "covers");
        File[] l = covers.listFiles();
        if (l != null) for (File f : l) {
            String id = f.getName().substring(0, 16);
            File to = new File(dir, (ids.containsKey(id) ? ids.get(id) : id) + ".jpg");
            to.delete();
            if (!f.renameTo(to)) throw new IOException("Cover nicht gespeichert");
        }
        Radio.get().init(c);
        Discover.init(c);
        Podcasts.get().init(c);
        Playlists.get().init(c);
        Playlists.get().moved(rels);
        Effects.init(c);
        Loudness.init(c);
        Library.get().refill();
        Player.get().storageChanged();
    }

    /** Schlüssel mit Pfad umschreiben, z. B. „n:Music/…“ oder „2026:Music/…“ */
    private static String rel(String key, Map<String, String> rels) {
        int i = key.indexOf("Music/");
        String to = i < 0 ? null : rels.get(key.substring(i));
        return to == null ? key : key.substring(0, i) + to;
    }
}
