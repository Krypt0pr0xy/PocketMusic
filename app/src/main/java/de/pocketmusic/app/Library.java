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
        volatile String title = "", artist = "";
        volatile int dur;
        volatile boolean meta;

        Track(String rel, File file, boolean video) {
            this.rel = rel;
            this.file = file;
            this.video = video;
            name = file.getName();
            size = file.length();
            modified = file.lastModified();
            id = hash(rel);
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
    /** rel -> {modified, size, title, artist, dur} */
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
                t.title = m[2];
                t.artist = m[3];
                t.dur = parse(m[4]);
                t.meta = true;
            }
            out.put(t.id, t);
        }
    }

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
        scan();
        if (ok) Ui.onMain(() -> {
            Playlists.get().forget(t.rel);
            VideoStore.forget(t.rel);
            return null;
        });
        return ok;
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
        if (size > free() - RESERVE) throw new StoreException("Der Speicher ist voll.");
        if (size > FAT32_MAX && removable) throw new StoreException("Dateien über 4 GB passen nicht auf die microSD-Karte.");
        File base = root, dir = dir(videoType(name)), part;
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

    private void receive(InputStream in, File part, long size, Progress progress) throws IOException {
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
                    if (free() < RESERVE) throw new StoreException("Der Speicher ist voll.");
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
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(t.file.getAbsolutePath());
                t.title = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
                t.artist = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
                t.dur = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000;
            } catch (RuntimeException ignored) {
                // unlesbare Datei: Dateiname genügt
            } finally {
                try {
                    r.release();
                } catch (Exception ignored) {
                }
            }
            t.meta = true;
            synchronized (this) {
                metaCache.put(t.rel, new String[]{"" + t.modified, "" + t.size, t.title, t.artist, "" + t.dur});
            }
            if (++n % 25 == 0) notifyChanged();
        }
        if (n > 0) {
            saveMeta();
            notifyChanged();
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\p{Cntrl}]+", " ").trim();
    }

    private static int parse(String s) {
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
                if (f.length == 6) metaCache.put(f[0], Arrays.copyOfRange(f, 1, 6));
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

    private static String hash(String s) {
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
