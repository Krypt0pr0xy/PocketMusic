package de.pocketmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;

import de.pocketmusic.app.Library.Track;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cover in Listen und Kacheln: im Hintergrund geladen, im Speicher und verkleinert auf dem Gerät gemerkt.
 * Ohne Cover steht ein Farbverlauf, der zum Namen passt und immer gleich bleibt.
 */
final class Art {
    /** Größe der gemerkten Bilder in Pixeln; Listen benutzen die Hälfte */
    private static final int BIG = 400;
    private static final int DISK_MAX = 1500;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(
            (int) Math.min(24 << 10, Runtime.getRuntime().maxMemory() / 1024 / 10)) {
        @Override protected int sizeOf(String k, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
    };
    /** Titel ohne Cover */
    private static final Set<String> NONE = Collections.synchronizedSet(new HashSet<String>());
    private static final ExecutorService WORKER = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "art");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private Art() {}

    /** Bild mit runden Ecken; circle für Interpreten */
    static ImageView view(Context c, final boolean circle) {
        ImageView v = new ImageView(c);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        final int r = Math.min(Ui.radius(c), Ui.dp(c, 8));
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View x, Outline o) {
                if (circle) o.setOval(0, 0, x.getWidth(), x.getHeight());
                else o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
        return v;
    }

    /** So hoch wie breit, auch nach dem Drehen */
    static View square(ImageView v) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(v.getContext()) {
            @Override protected void onMeasure(int w, int h) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY)); }
        };
        f.addView(v, Ui.MATCH, Ui.MATCH);
        return f;
    }

    private static String key(Track t) {
        return t.file == null ? Library.hash(t.image) : t.id + "-" + Long.toHexString(t.modified) + "-" + Long.toHexString(Edits.cover(t).lastModified());
    }

    /** Text, aus dem die Farbe entsteht: gleiche Alben sehen gleich aus. */
    private static String seed(Track t) { return t.album.length() > 0 ? t.album : t.display(); }

    static void show(ImageView v, Track t, boolean big) {
        if (t == null) show(v, null, "", R.drawable.ic_note, big);
        else show(v, t, seed(t), t.live ? R.drawable.ic_radio : t.song ? R.drawable.ic_note : t.file == null || Library.isPodcast(t) ? R.drawable.ic_podcast : R.drawable.ic_note, big);
    }

    /** Cover von t, bis dahin oder ohne t der Farbverlauf zu seed */
    static void show(final ImageView v, final Track t, String seed, int icon, final boolean big) {
        boolean any = t != null && (t.file != null || t.image.startsWith("http"));
        final String key = !any ? null : key(t) + (big ? "b" : "s");
        String now = key == null ? icon + seed : key + "\n" + seed;
        if (now.equals(v.getTag())) return;
        v.setTag(now);
        Bitmap hit = key == null ? null : CACHE.get(key);
        if (hit != null) {
            v.setImageBitmap(hit);
            return;
        }
        v.setImageDrawable(new Blank(v.getContext(), seed, icon));
        if (key == null || NONE.contains(key(t))) return;
        final Context c = v.getContext().getApplicationContext();
        WORKER.execute(() -> {
            if (!now.equals(v.getTag())) return; // Zeile zeigt inzwischen etwas anderes
            final Bitmap b = get(c, t, big);
            if (b != null) Ui.MAIN.post(() -> {
                if (!now.equals(v.getTag())) return;
                v.setImageBitmap(b);
                v.setAlpha(0.3f);
                v.animate().alpha(1).setDuration(180).start();
            });
        });
    }

    /** Nicht im Hauptthread */
    private static Bitmap get(Context c, Track t, boolean big) {
        String key = key(t);
        Bitmap b = CACHE.get(key + (big ? "b" : "s"));
        if (b != null || NONE.contains(key)) return b;
        File dir = new File(c.getCacheDir(), "art"), f = new File(dir, key);
        try {
            if (f.exists() && f.length() == 0) {
                NONE.add(key);
                return null;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = big ? 1 : 2;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            b = f.exists() ? BitmapFactory.decodeFile(f.getPath(), o) : null;
            if (b == null) {
                Bitmap full = t.file == null ? Covers.fetch(t.image, BIG) : Covers.load(c, t, BIG);
                if (full == null && t.file == null) return null; // vielleicht nur gerade kein Internet
                dir.mkdirs();
                String[] old = dir.list();
                if (old != null && old.length > DISK_MAX) for (String n : old) new File(dir, n).delete();
                File tmp = new File(dir, key + "." + Thread.currentThread().getId());
                FileOutputStream out = new FileOutputStream(tmp);
                try {
                    if (full != null) full.compress(Bitmap.CompressFormat.JPEG, 85, out);
                } finally {
                    Library.close(out);
                }
                if (!tmp.renameTo(f)) tmp.delete();
                if (full == null) {
                    NONE.add(key);
                    return null;
                }
                b = big ? full : Bitmap.createScaledBitmap(full, Math.max(1, full.getWidth() / 2), Math.max(1, full.getHeight() / 2), true);
            }
        } catch (IOException | RuntimeException e) {
            android.util.Log.d("PocketMusic", "Cover nicht gemerkt: " + e);
        }
        if (b != null) CACHE.put(key + (big ? "b" : "s"), b);
        return b;
    }

    /** Farbe des Covers, sofort die zum Namen passende; kommt im Hauptthread, evtl. zweimal */
    static void color(View v, final Track t, final Ui.Callback<Integer> done) {
        done.run(color(t));
        if (t == null || (t.file == null && !t.image.startsWith("http")) || NONE.contains(key(t))) return;
        final Context c = v.getContext().getApplicationContext();
        WORKER.execute(() -> {
            Bitmap b = get(c, t, false);
            if (b == null) return;
            final int color = color(b);
            Ui.MAIN.post(() -> done.run(color));
        });
    }

    static int color(Track t) { return t == null ? Ui.MUTED : hue(seed(t), 0.5f, 0.6f); }

    /** Kräftige Farbe für eine Kachel mit weißer Schrift */
    static int tile(String name) { return hue(name, 0.55f, 0.55f); }

    private static int hue(String seed, float s, float v) {
        int h = seed.hashCode() * 0x9E3779B1; // streut auch ähnliche Namen
        return Color.HSVToColor(new float[]{(h >>> 8) % 360, s, v});
    }

    /** Die auffälligste Farbe des Bilds, kräftige Farben zählen mehr */
    static int color(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 16, 16, true);
        int[] px = new int[256];
        s.getPixels(px, 0, 16, 0, 0, 16, 16);
        double[] w = new double[12], r = new double[12], g = new double[12], bl = new double[12];
        float[] hsv = new float[3];
        int best = 0;
        for (int p : px) {
            Color.colorToHSV(p, hsv);
            int i = (int) (hsv[0] / 30) % 12;
            double x = 0.02 + hsv[1] * hsv[2];
            w[i] += x;
            r[i] += x * Color.red(p);
            g[i] += x * Color.green(p);
            bl[i] += x * Color.blue(p);
            if (w[i] > w[best]) best = i;
        }
        return Color.rgb((int) (r[best] / w[best]), (int) (g[best] / w[best]), (int) (bl[best] / w[best]));
    }

    /** Eine Farbe so gedämpft, dass die Schrift des Themes darauf lesbar bleibt */
    static int calm(int color) {
        float[] h = new float[3];
        Color.colorToHSV(color, h);
        if (Ui.DARK) {
            h[1] = Math.min(h[1], 0.65f);
            h[2] = Math.max(0.22f, Math.min(h[2], 0.42f));
        } else {
            h[1] = Math.min(h[1], 0.28f);
            h[2] = Math.max(h[2], 0.9f);
        }
        return Color.HSVToColor(h);
    }

    /** Farbverlauf mit Symbol */
    private static final class Blank extends Drawable {
        private final Paint paint = new Paint();
        private final int from, to;
        private final Drawable icon;

        Blank(Context c, String seed, int res) {
            from = hue(seed, 0.42f, 0.62f);
            to = hue(seed + "x", 0.55f, 0.34f);
            icon = Ui.icon(c, res, 0xB3FFFFFF);
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect b) {
            paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, from, to, Shader.TileMode.CLAMP));
            int s = Math.min(b.width(), b.height()) * 9 / 40;
            icon.setBounds(b.centerX() - s, b.centerY() - s, b.centerX() + s, b.centerY() + s);
        }

        @Override
        public void draw(Canvas c) {
            c.drawRect(getBounds(), paint);
            icon.draw(c);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
