package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Process;
import android.util.Log;

import de.pocketmusic.app.Library.Track;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Gleiche Lautstärke: misst jedes Lied an mehreren Stellen und spielt laute leiser. Lauter machen geht nicht ohne Verzerrung,
 * deshalb liegt das Ziel bei der Lautheit eher leiser Lieder.
 */
@SuppressWarnings("deprecation") // getInputBuffers wird nicht gebraucht, KEY_PCM_ENCODING fehlt vor API 24
final class Loudness {
    private static final float TARGET_DB = -17, MIN_DB = -12;
    private static final int PARTS = 6;
    private static final long PART_US = 3000000, TIMEOUT_MS = 20000;
    private static SharedPreferences prefs;
    private static boolean on;
    private static final Set<String> asked = new HashSet<>();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();

    private Loudness() {}

    static void init(Context c) {
        prefs = c.getSharedPreferences("loudness", Context.MODE_PRIVATE);
        on = prefs.getBoolean("on", false);
        asked.clear();
    }

    static boolean on() { return on; }

    static void setOn(boolean value) {
        on = value;
        prefs.edit().putBoolean("on", on).apply();
        Player.get().loudnessChanged();
    }

    /** Name und Größe: bleibt gleich, wenn die Datei in einen anderen Ordner kommt */
    private static String key(Track t) { return "db:" + t.size + ":" + t.name; }

    /** Faktor für die Lautstärke; ohne Messung 1 */
    static float factor(Track t) {
        return !on || t == null || t.file == null ? 1 : factor(prefs.getFloat(key(t), 0));
    }

    static float factor(float db) { return db == 0 ? 1 : (float) Math.pow(10, Math.max(MIN_DB, Math.min(0, TARGET_DB - db)) / 20); }

    /** Misst im Hintergrund, falls noch nicht bekannt. Im Hauptthread aufrufen */
    static void prepare(final Track t) {
        if (!on || t == null || t.file == null || prefs.contains(key(t)) || !asked.add(key(t))) return;
        worker.execute(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            float db = 0;
            try {
                db = measure(t.file.getAbsolutePath());
            } catch (IOException | RuntimeException e) {
                Log.d("PocketMusic", "Lautstärke nicht messbar: " + e);
            }
            prefs.edit().putFloat(key(t), db).apply();
            Ui.MAIN.post(() -> Player.get().loudnessChanged());
        });
    }

    /** Mittlere Lautheit in dBFS ohne die leisen Stellen, 0 = unbekannt */
    static float measure(String path) throws IOException {
        MediaExtractor x = new MediaExtractor();
        MediaCodec codec = null;
        try {
            x.setDataSource(path);
            MediaFormat f = null;
            for (int i = 0; i < x.getTrackCount() && f == null; i++) {
                MediaFormat m = x.getTrackFormat(i);
                if (!String.valueOf(m.getString(MediaFormat.KEY_MIME)).startsWith("audio/")) continue;
                x.selectTrack(i);
                f = m;
            }
            if (f == null) return 0;
            long dur = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) : 0, end = android.os.SystemClock.elapsedRealtime() + TIMEOUT_MS;
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            codec.configure(f, null, null, 0);
            codec.start();
            Meter meter = new Meter();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int parts = dur > PARTS * PART_US * 2 ? PARTS : 1;
            for (int p = 0; p < parts; p++) {
                long from = parts == 1 ? 0 : dur * (p * 2 + 1) / (parts * 2);
                if (from > 0) x.seekTo(from, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                if (p > 0) codec.flush();
                long until = parts == 1 ? 20 * 1000000L : from + PART_US;
                boolean in = true;
                for (boolean go = true; go; ) {
                    if (android.os.SystemClock.elapsedRealtime() > end) return meter.db();
                    if (in) {
                        int b = codec.dequeueInputBuffer(5000);
                        if (b >= 0) {
                            ByteBuffer buf = codec.getInputBuffer(b);
                            int n = buf == null ? -1 : x.readSampleData(buf, 0);
                            long at = x.getSampleTime();
                            if (n < 0 || at > until) {
                                in = false;
                                codec.queueInputBuffer(b, 0, 0, Math.max(0, at), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            } else {
                                codec.queueInputBuffer(b, 0, n, at, 0);
                                x.advance();
                            }
                        }
                    }
                    int o = codec.dequeueOutputBuffer(info, 5000);
                    if (o < 0) continue;
                    ByteBuffer out = codec.getOutputBuffer(o);
                    if (out != null && info.size > 0) {
                        MediaFormat of = codec.getOutputFormat();
                        boolean pcm = !of.containsKey("pcm-encoding") || of.getInteger("pcm-encoding") == AudioFormat.ENCODING_PCM_16BIT;
                        if (!pcm) return 0;
                        out.position(info.offset).limit(info.offset + info.size);
                        meter.add(out.order(ByteOrder.nativeOrder()).asShortBuffer());
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) go = false;
                }
            }
            return meter.db();
        } finally {
            if (codec != null) codec.release();
            x.release();
        }
    }

    /** Mittelt die Leistung über Blöcke; Blöcke weit unter dem Durchschnitt (Pausen, Ausklang) zählen nicht. */
    static final class Meter {
        private final java.util.ArrayList<Double> blocks = new java.util.ArrayList<>();
        private double sum;
        private int n;

        void add(ShortBuffer s) {
            while (s.hasRemaining()) {
                double v = s.get() / 32768.0;
                sum += v * v;
                if (++n < 16384) continue;
                blocks.add(sum / n);
                sum = n = 0;
            }
        }

        float db() {
            double all = 0, kept = 0;
            int m = 0;
            for (double b : blocks) all += b;
            double gate = blocks.isEmpty() ? 0 : all / blocks.size() / 10;
            for (double b : blocks) if (b >= gate) {
                kept += b;
                m++;
            }
            return m == 0 || kept <= 0 ? 0 : (float) Math.min(-0.01, 10 * Math.log10(kept / m));
        }
    }
}
