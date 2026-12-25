package de.pocketmusic.app;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import de.pocketmusic.app.Library.Track;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Nimmt einen Radiosender so auf, wie er gesendet wird. Läuft auch weiter, wenn etwas anderes gespielt wird. */
@SuppressWarnings("deprecation")
final class Recorder {
    /** Unterordner von „Music“ */
    static final String DIR = "Aufnahmen";
    private static final long MAX_MS = 4 * 3600000L, KEEP_FREE = 70L << 20;
    private static final Recorder INSTANCE = new Recorder();
    private Context ctx;
    private volatile Track station;
    private volatile boolean stop;
    private volatile long begin, got;

    static Recorder get() { return INSTANCE; }

    void init(Context c) { ctx = c.getApplicationContext(); }

    /** Der Sender, der gerade aufgenommen wird, oder null */
    Track station() { return station; }

    int seconds() { return begin == 0 ? 0 : (int) ((SystemClock.elapsedRealtime() - begin) / 1000); }

    static boolean own(Track t) { return t.rel.startsWith("Music/" + DIR + "/"); }

    void toggle(Track t) {
        if (station != null) stop();
        else start(t);
    }

    void stop() { stop = true; }

    private void start(final Track t) {
        station = t;
        stop = false;
        begin = got = 0;
        changed();
        new Thread(() -> run(t), "recorder").start();
    }

    private void changed() {
        Ui.MAIN.post(() -> {
            PlayerService.sync(ctx);
            Player.get().edited();
        });
    }

    private static String type(HttpURLConnection c) {
        String t = String.valueOf(c.getContentType()).split(";")[0].trim().toLowerCase(Locale.US);
        if (t.equals("audio/mpeg") || t.equals("audio/mp3")) return "mp3";
        if (t.startsWith("audio/aac") || t.startsWith("audio/x-aac") || t.equals("audio/mp4a-latm")) return "aac";
        return t.equals("audio/ogg") || t.equals("application/ogg") ? "ogg" : null;
    }

    private void run(Track t) {
        PowerManager.WakeLock wake = ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketMusic:record");
        WifiManager.WifiLock wifi = ((WifiManager) ctx.getSystemService(Context.WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketMusic:record");
        wake.acquire(MAX_MS + 60000);
        wifi.acquire();
        HttpURLConnection c = null;
        try {
            c = Downloader.open(t.url);
            String ext = type(c);
            if (ext == null) throw new Library.StoreException("Dieser Sender lässt sich nicht aufnehmen.");
            Date now = new Date();
            String name = WebServer.clean(t.name.replace('/', '-').replace('.', ' ') + " " + new SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(now) + "." + ext);
            begin = SystemClock.elapsedRealtime();
            changed();
            File f = Library.get().store(DIR, name, new Tape(new BufferedInputStream(c.getInputStream(), 16384)), -1, n -> got = n);
            Library.get().scan();
            Track done = Library.get().byRel("Music/" + DIR + "/" + f.getName());
            if (done != null) Library.get().edit(done, t.name + ", " + new SimpleDateFormat("d.M.yyyy HH:mm", Locale.GERMANY).format(now), t.name, DIR);
            Ui.toast(ctx, "Aufnahme gespeichert: " + Ui.time(seconds()) + ", unter „Aufnahmen“.");
        } catch (Library.StoreException e) {
            Ui.toast(ctx, e.getMessage());
        } catch (IOException | RuntimeException e) {
            Log.w("PocketMusic", "Aufnahme fehlgeschlagen", e);
            Ui.toast(ctx, "Der Sender lässt sich nicht aufnehmen.");
        } finally {
            if (c != null) c.disconnect();
            if (wake.isHeld()) wake.release();
            wifi.release();
            station = null;
            begin = 0;
            changed();
        }
    }

    /** Endet beim Anhalten, bei vollem Speicher und bei Abbruch der Verbindung; das bisher Aufgenommene bleibt. */
    private final class Tape extends FilterInputStream {
        Tape(InputStream in) { super(in); }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (stop || SystemClock.elapsedRealtime() - begin > MAX_MS || Library.get().free() < KEEP_FREE) return end();
            try {
                return in.read(b, off, len);
            } catch (IOException e) {
                Log.w("PocketMusic", "Aufnahme abgerissen", e);
                return end();
            }
        }

        private int end() throws IOException {
            if (got == 0) throw new IOException("Nichts empfangen");
            return -1;
        }
    }
}
