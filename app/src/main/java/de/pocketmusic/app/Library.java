package de.pocketmusic.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.MediaMetadataRetriever;
import android.os.Environment;
import android.os.Process;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Der Ordner „PocketMusic“ mit seinen Dateien. */
final class Library {
    static final Charset UTF8 = Charset.forName("UTF-8");
    private static final List<String> AUDIO = Arrays.asList("mp3", "m4a", "aac", "flac", "ogg", "wav");
    private static final List<String> VIDEO = Arrays.asList("mp4", "m4v", "3gp", "mkv", "webm");
    private static final Library INSTANCE = new Library();

    private static final long RESERVE = 50L << 20, FAT32_MAX = 0xFFFFFFFFL;
    private final Object storeLock = new Object();

    interface Listener { void onLibraryChanged(); }

    static final class Track {
        final String id, rel, name;
        final File file;
        final boolean video;
        final long size, modified;
        /** Bildadresse bei Beiträgen aus dem Internet, sonst leer */
        String image = "";
        /** Adresse bei Radio und Podcasts, sonst null. live = Sender ohne Anfang und Ende */
        final String url;
        final boolean live;
        /** Lied aus dem Internet (Audius), also kein Podcast */
        final boolean song;
        /** Nur bei Liedern aus dem Internet: Kennung des Künstlers und Seite zum Teilen */
        String artistId = "", web = "";
        /** Aufgelöste Adresse, wenn url nur eine Seite nennt (SRF) */
        volatile String stream;
        volatile String title = "", artist = "", album = "";
        /** Stil, z. B. Rock, oder leer */
        volatile String genre = "";
        volatile int dur, no;
        volatile boolean meta;

        Track(String rel, File file, boolean video) {
            this.rel = rel;
            this.file = file;
            this.video = video;
            name = file.getName();
            size = file.length();
            modified = file.lastModified();
            id = hash(rel);
            url = null;
            live = song = false;
        }

        /** Wird direkt aus dem Internet abgespielt */
        Track(String url, String title, String artist, int dur, boolean live) {
            rel = this.url = url;
            this.live = live;
            song = Audius.own(url);
            this.title = name = title;
            this.artist = artist;
            this.dur = dur;
            file = null;
            video = false;
            size = modified = 0;
            meta = true;
            id = hash(url);
        }

        String display() {
            if (!video && title.length() > 0) return title;
            int dot = name.lastIndexOf('.');
            return dot > 0 ? name.substring(0, dot) : name;
        }

        @Override public boolean equals(Object o) { return o instanceof Track && ((Track) o).id.equals(id); }
        @Override public int hashCode() { return id.hashCode(); }
    }

    private volatile File root;
    private File cacheFile;
    private volatile boolean removable;
    private Map<String, Track> byId = new HashMap<>();
    /** rel -> {modified, size, title, artist, dur, album, no} */
    private final Map<String, String[]> metaCache = new HashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService metaWorker = Executors.newSingleThreadExecutor();

    static Library get() { return INSTANCE; }

    void init(Context c) {
        chooseRoot(c);
        cacheFile = new File(c.getFilesDir(), "meta.tsv");
        loadMeta();
        deleteParts(root, 0);
        scan();
        // Beim Gerätestart wird die microSD oft erst nach der App eingebunden
        final Context app = c.getApplicationContext();
        IntentFilter f = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        f.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        f.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        f.addDataScheme("file");
        app.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context x, Intent i) {
                reload(app);
            }
        }, f);
    }

    /** Speicherort neu wählen: microSD eingebunden oder entfernt, Berechtigung erteilt. */
    void reload(Context c) {
        File old = root;
        chooseRoot(c);
        if (root.equals(old)) return;
        deleteParts(root, 0);
        scan();
        Player.get().storageChanged();
    }

    /** Auf der microSD darf eine App ab Android 4.4 nur in ihren eigenen Ordner schreiben. */
    private void chooseRoot(Context c) {
        removable = false;
        File[] dirs = c.getExternalFilesDirs(null);
        for (int i = 1; i < dirs.length; i++) {
            if (dirs[i] != null && use(new File(dirs[i], "PocketMusic"))) {
                removable = true;
                return;
            }
        }
        if (use(new File(Environment.getExternalStorageDirectory(), "PocketMusic"))) return;
        if (dirs.length > 0 && dirs[0] != null && use(new File(dirs[0], "PocketMusic"))) return;
        use(new File(c.getFilesDir(), "PocketMusic"));
    }

    /** Prüft Schreibbarkeit durch eine Testdatei. */
    private boolean use(File dir) {
        File test = new File(dir, ".test");
        try {
            File music = new File(dir, "Music"), videos = new File(dir, "Videos");
            music.mkdirs();
            videos.mkdirs();
            test.delete();
            if (!test.createNewFile() || !test.delete() || !music.isDirectory() || !videos.isDirectory()) return false;
        } catch (IOException e) {
            return false;
        }
        root = dir;
        return true;
    }

    private void deleteParts(File dir, int depth) {
        File[] files = dir.listFiles();
        if (files == null || depth > 6) return;
        for (File f : files) {
            if (f.isDirectory()) deleteParts(f, depth + 1);
            else if (f.getName().endsWith(".part")) f.delete();
        }
    }

    File root() { return root; }
    File dir(boolean video) { return new File(root, video ? "Videos" : "Music"); }
    boolean removable() { return removable; }
    long free() { return root.getUsableSpace(); }

    /** null = nicht erlaubt, sonst true für Video */
    static Boolean videoType(String name) {
        String e = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.US);
        if (name.lastIndexOf('.') < 1) return null;
        return AUDIO.contains(e) ? Boolean.FALSE : VIDEO.contains(e) ? Boolean.TRUE : null;
    }

    void scan() {
        synchronized (this) {
            Map<String, Track> fresh = new HashMap<>();
            collect(new File(root, "Music"), "Music", 0, fresh);
            collect(new File(root, "Videos"), "Videos", 0, fresh);
            byId = fresh;
        }
        metaWorker.execute(this::readMeta);
        notifyChanged();
    }

    private void collect(File dir, String rel, int depth, Map<String, Track> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName();
            if (name.startsWith(".")) continue;
            String r = rel + "/" + name;
            if (f.isDirectory()) {
                if (depth < 5) collect(f, r, depth + 1, out);
                continue;
            }
            Boolean video = videoType(name);
            if (video == null) continue;
            Track t = new Track(r, f, video), old = byId.get(t.id);
            if (old != null && old.size == t.size && old.modified == t.modified) t = old;
            String[] m = metaCache.get(r);
            if (!t.meta && m != null && m[0].equals(String.valueOf(t.modified)) && m[1].equals(String.valueOf(t.size))) {
                fill(t, m);
            }
            out.put(t.id, t);
        }
    }

    /** Zwischengespeicherte Angaben, darüber die eigenen Änderungen */
    private static void fill(Track t, String[] m) {
        String[] own = Edits.get(t.rel);
        t.title = own == null ? m[2] : own[0];
        t.artist = own == null ? m[3] : own[1];
        t.album = own == null ? m[5] : own[2];
        t.dur = parse(m[4]);
        t.no = own != null && own.length > 4 && parse(own[4]) > 0 ? parse(own[4]) : parse(m[6]);
        t.genre = own != null && own.length > 3 && !own[3].isEmpty() ? own[3] : m.length > 7 ? m[7] : "";
        t.meta = true;
    }

    /** Alle eigenen Angaben neu einsetzen, nach einer Sicherung */
    synchronized void refill() {
        for (Track t : byId.values()) {
            String[] m = metaCache.get(t.rel);
            if (m != null) fill(t, m);
        }
        notifyChanged();
    }

    /** Eigene Angaben; die Datei selbst bleibt unverändert. */
    void edit(Track t, String title, String artist, String album) { edit(t, title, artist, album, "", 0); }

    /** genre leer und no 0: bleiben, wie sie sind */
    void edit(Track t, String title, String artist, String album, String genre, int no) {
        String[] own = Edits.get(t.rel);
        String g = !genre.isEmpty() ? clean(genre) : own != null && own.length > 3 ? own[3] : "";
        int n = no > 0 ? no : own != null && own.length > 4 ? parse(own[4]) : 0;
        Edits.put(t.rel, clean(title), clean(artist), clean(album), g, n);
        t.title = clean(title);
        t.artist = clean(artist);
        t.album = clean(album);
        if (!g.isEmpty()) t.genre = g;
        if (n > 0) t.no = n;
        notifyChanged();
    }

    /** Setzt frühere eigene Angaben wieder ein, null = die aus der Datei */
    void restore(Track t, String[] own) {
        Edits.restore(t.rel, own);
        String[] m;
        synchronized (this) {
            m = metaCache.get(t.rel);
        }
        if (m != null) fill(t, m);
        notifyChanged();
    }

    /**
     * Legt Lieder in andere Unterordner von „Music“. Eigene Angaben, Cover, Playlists, Zählung und Wiedergabe ziehen mit um.
     * Liefert alte und neue Pfade der Lieder, die umgezogen sind. Nicht im Hauptthread aufrufen.
     */
    Map<String, String> move(Map<Track, String> todo) {
        final Map<String, Track> moved = new HashMap<>();
        Map<String, String> rels = new HashMap<>();
        java.util.Set<File> left = new java.util.HashSet<>();
        for (Map.Entry<Track, String> e : todo.entrySet()) {
            Track t = e.getKey();
            if (t.file == null || t.video || byId(t.id) != t) continue;
            File dir = e.getValue().isEmpty() ? dir(false) : new File(dir(false), e.getValue()), to;
            dir.mkdirs();
            synchronized (storeLock) {
                to = unique(dir, t.name);
                if (!t.file.renameTo(to)) continue;
            }
            for (String x : SIDE) {
                File s = side(t, x);
                String n = to.getName();
                if (s != null) s.renameTo(new File(dir, n.substring(0, n.lastIndexOf('.')) + "." + x));
            }
            String rel = "Music/" + (e.getValue().isEmpty() ? "" : e.getValue() + "/") + to.getName();
            Track n = new Track(rel, to, false);
            Edits.move(t, n);
            Stats.move(t.rel, rel);
            VideoStore.move(t.rel, rel);
            synchronized (this) {
                String[] m = metaCache.remove(t.rel);
                if (m != null) metaCache.put(rel, m);
                if (m != null && m[0].equals(String.valueOf(n.modified))) fill(n, m);
                byId.remove(t.id);
                byId.put(n.id, n);
            }
            moved.put(t.rel, n);
            rels.put(t.rel, rel);
            left.add(t.file.getParentFile());
        }
        for (File d : left) // leer gewordene Ordner
            for (File f = d; !f.equals(dir(false)) && f.delete(); ) f = f.getParentFile();
        if (moved.isEmpty()) return rels;
        metaWorker.execute(() -> {
            readMeta(); // falls Angaben noch fehlten
            saveMeta();
        });
        try {
            Ui.onMain(() -> {
                Playlists.get().moved(rels);
                Player.get().moved(moved);
                return null;
            });
        } catch (Exception e) {
            android.util.Log.e("PocketMusic", "Playlists nicht umgestellt", e);
        }
        notifyChanged();
        return rels;
    }

    /** Musik ohne geladene Podcast-Folgen */
    List<Track> songs() {
        List<Track> l = list(false);
        for (java.util.Iterator<Track> i = l.iterator(); i.hasNext(); ) if (isPodcast(i.next())) i.remove();
        return l;
    }

    static boolean isPodcast(Track t) { return t.rel.startsWith("Music/" + Podcasts.DIR + "/"); }

    synchronized List<Track> list(boolean video) {
        List<Track> l = new ArrayList<>();
        for (Track t : byId.values()) if (t.video == video) l.add(t);
        final Map<Track, String> keys = new HashMap<>();
        for (Track t : l) keys.put(t, t.display().toLowerCase(Locale.GERMANY) + "\n" + t.rel);
        Collections.sort(l, (a, b) -> keys.get(a).compareTo(keys.get(b)));
        return l;
    }

    synchronized int count(boolean video) {
        int n = 0;
        for (Track t : byId.values()) if (t.video == video) n++;
        return n;
    }

    synchronized Track byId(String id) { return byId.get(id); }

    Track byRel(String rel) { return byId(hash(rel)); }

    /** Löscht die Datei und nimmt sie aus Wiedergabe und Playlists. Nicht im Hauptthread aufrufen. */
    boolean delete(final Track t) throws Exception {
        Ui.onMain(() -> {
            Player.get().removed(t);
            return null;
        });
        boolean ok = t.file.delete() || !t.file.exists();
        if (ok) for (String e : SIDE) if (side(t, e) != null) side(t, e).delete();
        scan();
        if (ok) Ui.onMain(() -> {
            Edits.forget(t);
            Stats.forget(t.rel);
            Playlists.get().forget(t.rel);
            VideoStore.forget(t.rel);
            return null;
        });
        return ok;
    }

    // ---- Songtexte und Untertitel liegen neben der Datei und heißen gleich

    private static final List<String> SIDE = Arrays.asList("lrc", "srt", "vtt");

    /** Songtext oder Untertitel? */
    static boolean isSide(String name) { return SIDE.contains(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.US)); }

    static File sideFile(Track t, String ext) {
        String n = t.file.getName();
        return new File(t.file.getParentFile(), n.substring(0, n.lastIndexOf('.')) + "." + ext);
    }

    /** null, wenn es keine gibt */
    static File side(Track t, String ext) {
        File f = t.file == null ? null : sideFile(t, ext);
        return f != null && f.exists() ? f : null;
    }

    /** Speichert einen Songtext oder Untertitel bei der gleichnamigen Datei und ersetzt den alten. */
    void storeSide(String name, InputStream in, long size, Progress progress) throws IOException {
        if (size > 2 << 20) throw new StoreException("Die Textdatei ist zu groß.");
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.US), stem = name.substring(0, name.lastIndexOf('.'));
        for (Track t : list(!ext.equals("lrc"))) {
            if (!t.name.substring(0, t.name.lastIndexOf('.')).equalsIgnoreCase(stem)) continue;
            File target = sideFile(t, ext), part = new File(target.getPath() + ".part");
            try {
                receive(in, part, size, progress);
                target.delete();
                if (!part.renameTo(target)) throw new StoreException("Die Datei ließ sich nicht speichern.");
            } finally {
                part.delete();
            }
            return;
        }
        throw new StoreException("Zuerst die passende Musik- oder Videodatei „" + stem + "“ hochladen.");
    }

    // ---- Neue Dateien

    /** Datei ließ sich nicht speichern; die Meldung ist für den Benutzer bestimmt. */
    static final class StoreException extends IOException {
        StoreException(String message) { super(message); }
    }

    interface Progress { void at(long bytes) throws IOException; }

    /**
     * Schreibt nach &lt;name&gt;.part und benennt erst nach vollständigem Empfang um. Überschreibt nie.
     * size = -1: unbekannt, bis zum Ende lesen. Danach muss scan() folgen.
     */
    File store(String name, InputStream in, long size, Progress progress) throws IOException {
        return store("", name, in, size, progress);
    }

    /** sub = Unterordner, leer für keinen */
    File store(String sub, String name, InputStream in, long size, Progress progress) throws IOException {
        if (size > free() - RESERVE) throw new StoreException("Der Speicher ist voll.");
        if (size > FAT32_MAX && removable) throw new StoreException("Dateien über 4 GB passen nicht auf die microSD-Karte.");
        File base = root, dir = sub.length() == 0 ? dir(videoType(name)) : new File(dir(videoType(name)), sub), part;
        dir.mkdirs();
        synchronized (storeLock) {
            File target = unique(dir, name);
            if (!target.getCanonicalPath().startsWith(base.getCanonicalPath() + File.separator))
                throw new StoreException("Ungültiger Dateiname.");
            part = new File(dir, target.getName() + ".part");
            boolean created;
            try {
                created = part.createNewFile();
            } catch (IOException e) {
                created = false;
            }
            if (!created) throw new StoreException("Der Speicher ist nicht beschreibbar.");
        }
        File done = null;
        try {
            receive(in, part, size, progress);
            synchronized (storeLock) {
                File target = new File(dir, part.getName().substring(0, part.getName().length() - 5));
                if (target.exists()) target = unique(dir, name);
                if (part.renameTo(target)) done = target;
            }
            if (done == null) throw new StoreException("Die Datei ließ sich nicht speichern.");
            return done;
        } finally {
            if (done == null) part.delete();
        }
    }

    static void receive(InputStream in, File part, long size, Progress progress) throws IOException {
        FileOutputStream f = null;
        try {
            f = new FileOutputStream(part);
            byte[] buf = new byte[65536];
            long got = 0, check = 0;
            while (size < 0 || got < size) {
                int n = in.read(buf, 0, size < 0 ? buf.length : (int) Math.min(buf.length, size - got));
                if (n < 0) {
                    if (size < 0) break;
                    throw new EOFException();
                }
                try {
                    f.write(buf, 0, n);
                } catch (IOException e) {
                    throw new StoreException(got > FAT32_MAX - buf.length
                            ? "Schreibfehler: Dateien über 4 GB passen nicht auf diesen Speicher."
                            : "Schreibfehler: Speicher voll oder Karte entfernt.");
                }
                got += n;
                progress.at(got);
                if (size < 0 && got - check > 8 << 20) {
                    check = got;
                    if (part.getUsableSpace() < RESERVE) throw new StoreException("Der Speicher ist voll.");
                }
            }
            try {
                f.getFD().sync();
            } catch (IOException e) {
                throw new StoreException("Schreibfehler: Speicher voll oder Karte entfernt.");
            }
        } finally {
            close(f);
        }
    }

    private static File unique(File dir, String name) {
        int dot = name.lastIndexOf('.');
        File f = new File(dir, name);
        for (int i = 2; f.exists() || new File(dir, f.getName() + ".part").exists(); i++)
            f = new File(dir, name.substring(0, dot) + " (" + i + ")" + name.substring(dot));
        return f;
    }

    /** Oberflächen auffrischen, z. B. nach geänderten Playlists */
    void touch() { notifyChanged(); }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void notifyChanged() {
        Ui.MAIN.post(() -> {
            for (Listener l : listeners) l.onLibraryChanged();
        });
    }

    // ---- Titel, Interpret und Länge

    private void readMeta() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        List<Track> todo = new ArrayList<>();
        synchronized (this) {
            for (Track t : byId.values()) if (!t.meta) todo.add(t);
        }
        int n = 0;
        for (Track t : todo) {
            if (!t.file.exists()) continue;
            String[] m = {"" + t.modified, "" + t.size, "", "", "0", "", "0", ""};
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(t.file.getAbsolutePath());
                m[2] = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
                m[3] = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
                m[4] = "" + parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000;
                m[5] = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
                String no = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER);
                m[6] = "" + parse(no == null ? null : no.split("/")[0]);
                m[7] = genre(clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)));
            } catch (RuntimeException ignored) {
                // unlesbare Datei: Dateiname genügt
            } finally {
                try {
                    r.release();
                } catch (Exception ignored) {
                }
            }
            fill(t, m);
            synchronized (this) {
                metaCache.put(t.rel, m);
            }
            if (++n % 25 == 0) notifyChanged();
        }
        if (n > 0) {
            saveMeta();
            notifyChanged();
        }
    }

    /** Alte Dateien nennen nur eine Nummer wie „(17)“, die hilft nicht weiter. */
    private static String genre(String s) { return s.matches("[()\\d\\s]*") ? "" : s; }

    static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\p{Cntrl}]+", " ").trim();
    }

    static int parse(String s) {
        try {
            return s == null ? 0 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void loadMeta() {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(cacheFile), UTF8));
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = line.split("\t", -1);
                if (f.length == 8 || f.length == 9) metaCache.put(f[0], Arrays.copyOfRange(f, 1, f.length));
            }
        } catch (IOException ignored) {
            // noch kein Zwischenspeicher
        } finally {
            close(r);
        }
    }

    private void saveMeta() {
        BufferedWriter w = null;
        try {
            w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(cacheFile), UTF8));
            synchronized (this) {
                for (Track t : byId.values()) {
                    String[] m = metaCache.get(t.rel);
                    if (m == null || t.rel.indexOf('\t') >= 0 || t.rel.indexOf('\n') >= 0) continue;
                    w.write(t.rel);
                    for (String s : m) w.append('\t').append(s);
                    w.write('\n');
                }
            }
        } catch (IOException ignored) {
            // wird beim nächsten Start neu gelesen
        } finally {
            close(w);
        }
    }

    static void close(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (IOException ignored) {
        }
    }

    static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(UTF8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(String.format(Locale.US, "%02x", d[i] & 255));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
