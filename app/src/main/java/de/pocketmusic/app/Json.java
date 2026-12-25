package de.pocketmusic.app;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Kleine Listen als JSON-Datei, sicher ersetzt über eine .tmp-Datei. */
final class Json {
    private Json() {}

    static JSONArray load(File f) {
        for (File x : new File[]{f, new File(f.getPath() + ".tmp")}) {
            if (!x.exists()) continue;
            try {
                return new JSONArray(text(new FileInputStream(x), 8 << 20));
            } catch (IOException | JSONException e) {
                android.util.Log.w("PocketMusic", x.getName() + " ist unlesbar", e);
            }
        }
        return new JSONArray();
    }

    static void save(File f, JSONArray a) {
        File tmp = new File(f.getPath() + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(a.toString().getBytes(Library.UTF8));
            out.getFD().sync();
            out.close();
            out = null;
            tmp.renameTo(f);
        } catch (IOException e) {
            android.util.Log.e("PocketMusic", f.getName() + " nicht gespeichert", e);
        } finally {
            Library.close(out);
        }
    }

    /** Liest höchstens max Byte als UTF-8 und schließt den Strom. */
    static String text(InputStream in, int max) throws IOException {
        String s = new String(bytes(in, max), Library.UTF8);
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    static byte[] bytes(InputStream in, int max) throws IOException {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; b.size() < max && (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return b.toByteArray();
        } finally {
            Library.close(in);
        }
    }
}
