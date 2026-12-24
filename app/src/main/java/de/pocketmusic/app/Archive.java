package de.pocketmusic.app;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Suche im Internet Archive nach Musik und Videos mit freier Lizenz. Gleiche Regeln wie linux/pocketmusic/archive.py. */
final class Archive {
    private static final String SITE = "https://archive.org";
    private static final int MAX_BYTES = 12 << 20, MAX_FILES = 500;

    static final class Hit {
        final String id, title, creator, license;

        Hit(String id, String title, String creator, String license) {
            this.id = id;
            this.title = title;
            this.creator = creator;
            this.license = license;
        }

        JSONObject json() throws JSONException {
            return new JSONObject().put("id", id).put("title", title).put("creator", creator).put("license", license);
        }
    }

    static final class Entry {
        String title, url, sort;
        long size;
        int dur, rank;

        JSONObject json() throws JSONException {
            return new JSONObject().put("title", title).put("url", url).put("size", size).put("dur", dur);
        }
    }

    private Archive() {}

    /** Jedes Wort muss in Titel, Künstler oder Schlagwort vorkommen. null = nichts zu suchen */
    static String query(String text, boolean video) {
        StringBuilder q = new StringBuilder();
        for (String w : (text == null ? "" : text).split("[^\\p{L}\\p{N}]+")) {
            if (w.length() == 0) continue;
            w = w.toLowerCase(Locale.ROOT); // AND, OR und NOT sind sonst Befehle
            q.append("(title:\"").append(w).append("\" OR creator:\"").append(w).append("\" OR subject:\"").append(w).append("\") AND ");
        }
        return q.length() == 0 ? null : q + "mediatype:" + (video ? "movies" : "audio")
                + " AND licenseurl:(*creativecommons* OR *publicdomain*)"
                + " AND NOT access-restricted-item:true AND NOT collection:stream_only";
    }

    static List<Hit> search(String text, boolean video) throws IOException, JSONException {
        List<Hit> hits = new ArrayList<>();
        String q = query(text, video);
        if (q == null) return hits;
        JSONArray docs = load(SITE + "/advancedsearch.php?q=" + Uri.encode(q)
                + "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=licenseurl&sort[]=downloads+desc&rows=50&output=json")
                .getJSONObject("response").getJSONArray("docs");
        for (int i = 0; i < docs.length(); i++) {
            JSONObject d = docs.getJSONObject(i);
            String id = d.getString("identifier");
            hits.add(new Hit(id, text(d, "title", id), text(d, "creator", ""), license(text(d, "licenseurl", ""))));
        }
        return hits;
    }

    static List<Entry> files(String id) throws IOException, JSONException {
        return files(id, load(SITE + "/metadata/" + Uri.encode(id)));
    }

    /** Von jedem Titel gibt es mehrere Formate; genommen wird das, das auf dem Handy am besten läuft. */
    static List<Entry> files(String id, JSONObject item) throws JSONException {
        JSONArray files = item.optJSONArray("files");
        Map<String, Entry> best = new HashMap<>();
        Map<String, JSONObject> byName = new HashMap<>();
        for (int i = 0; files != null && i < files.length(); i++) byName.put(files.getJSONObject(i).getString("name"), files.getJSONObject(i));
        for (JSONObject f : byName.values()) {
            String name = f.getString("name");
            int rank = rank(name, f.optString("source").equals("derivative"));
            if (rank < 0 || f.optString("private").equals("true")) continue;
            String original = f.optString("original", name);
            JSONObject o = byName.containsKey(original) ? byName.get(original) : f;
            String key = base(o.getString("name"));
            Entry old = best.get(key);
            if (old != null && old.rank <= rank) continue;
            Entry e = new Entry();
            e.rank = rank;
            e.title = text(f, "title", text(o, "title", base(name.substring(name.lastIndexOf('/') + 1))));
            e.url = SITE + "/download/" + Uri.encode(id) + "/" + Uri.encode(name, "/");
            e.size = f.optLong("size", -1);
            e.dur = seconds(f.optString("length", o.optString("length")));
            e.sort = String.format(Locale.US, "%06d", number(text(f, "track", text(o, "track", "")))) + key.toLowerCase(Locale.ROOT);
            best.put(key, e);
        }
        List<Entry> l = new ArrayList<>(best.values());
        Collections.sort(l, (a, b) -> a.sort.compareTo(b.sort));
        return l.size() > MAX_FILES ? new ArrayList<>(l.subList(0, MAX_FILES)) : l;
    }

    /** Kleiner ist besser, -1 = kein Medium */
    private static int rank(String name, boolean derivative) {
        Boolean video = Library.videoType(name);
        if (video == null) return -1;
        String n = name.toLowerCase(Locale.ROOT);
        String ext = n.substring(n.lastIndexOf('.') + 1);
        if (video) return ext.equals("mp4") ? derivative ? 0 : 1 : ext.equals("m4v") ? 2 : 3;
        if (ext.equals("mp3")) return n.endsWith("_64kb.mp3") ? 13 : 10;
        return ext.equals("m4a") ? 11 : ext.equals("ogg") ? 12 : 14;
    }

    private static String base(String name) {
        int dot = name.lastIndexOf('.');
        return dot > name.lastIndexOf('/') + 1 ? name.substring(0, dot) : name;
    }

    /** Felder sind mal Text, mal eine Liste. */
    private static String text(JSONObject o, String key, String none) {
        Object v = o.opt(key);
        if (v instanceof JSONArray) v = ((JSONArray) v).opt(0);
        String s = v == null || v == JSONObject.NULL ? "" : v.toString().trim();
        return s.length() == 0 ? none : s;
    }

    private static int number(String s) {
        try {
            return Math.min(999999, Integer.parseInt(s.split("/")[0].trim()));
        } catch (RuntimeException e) {
            return 999999;
        }
    }

    /** „264.71“ oder „04:29“ */
    static int seconds(String s) {
        try {
            double t = 0;
            for (String p : s.split(":")) t = t * 60 + Double.parseDouble(p);
            return (int) t;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String license(String url) {
        if (url.contains("publicdomain")) return "Gemeinfrei";
        String[] p = url.split("/licenses/");
        return p.length < 2 ? "" : "CC " + p[1].split("/")[0].toUpperCase(Locale.ROOT);
    }

    private static JSONObject load(String url) throws IOException, JSONException {
        HttpURLConnection c = Downloader.open(url);
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[32768];
            for (int n; (n = in.read(buf)) > 0; ) {
                b.write(buf, 0, n);
                if (b.size() > MAX_BYTES) throw new IOException("Antwort zu groß");
            }
            return new JSONObject(b.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }
}
