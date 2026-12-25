package de.pocketmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import de.pocketmusic.app.Library.Track;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Cover: ein selbst gewähltes Bild oder das aus der Datei. Nicht im Hauptthread benutzen. */
final class Covers {
    private Covers() {}

    static Bitmap load(Context c, Track t, int max) {
        if (t.file == null) return null;
        File own = Edits.cover(t);
        if (own.exists()) {
            Bitmap b = scale(BitmapFactory.decodeFile(own.getPath()), max);
            if (b != null) return b;
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(t.file.getAbsolutePath());
            byte[] d = r.getEmbeddedPicture();
            if (d == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            sample(o, max);
            return scale(BitmapFactory.decodeByteArray(d, 0, d.length, o), max);
        } catch (RuntimeException e) {
            return null;
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
    }

    private static void sample(BitmapFactory.Options o, int max) {
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= max) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
    }

    private static Bitmap scale(Bitmap b, int max) {
        int size = b == null ? 0 : Math.max(b.getWidth(), b.getHeight());
        if (size <= max) return b;
        return Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * max / size), Math.max(1, b.getHeight() * max / size), true);
    }

    /** Bild aus dem Internet, null wenn es nicht klappt */
    static Bitmap fetch(String url, int max) {
        if (!url.startsWith("http")) return null;
        try {
            byte[] d = Json.bytes(Downloader.open(url).getInputStream(), 8 << 20);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            sample(o, max);
            return scale(BitmapFactory.decodeByteArray(d, 0, d.length, o), max);
        } catch (IOException | RuntimeException e) {
            android.util.Log.d("PocketMusic", "Bild nicht geladen: " + e);
            return null;
        }
    }

    /** Bild aus der Galerie als Cover übernehmen */
    static void save(Context c, Track t, Uri image) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream in = c.getContentResolver().openInputStream(image);
        BitmapFactory.decodeStream(in, null, o);
        Library.close(in);
        sample(o, 700);
        in = c.getContentResolver().openInputStream(image);
        Bitmap b = scale(BitmapFactory.decodeStream(in, null, o), 700);
        Library.close(in);
        if (b == null) throw new IOException("Kein Bild");
        store(t, b);
    }

    static void store(Track t, Bitmap b) throws IOException {
        FileOutputStream out = new FileOutputStream(Edits.cover(t));
        try {
            b.compress(Bitmap.CompressFormat.JPEG, 90, out);
        } finally {
            Library.close(out);
        }
    }
}
