package de.pocketmusic.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Looper;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowNetworkInfo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.Socket;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Spricht den echten Server über einen Socket an. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w360dp-h616dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AppTest {
    private final ExecutorService client = Executors.newCachedThreadPool();

    @Before
    public void startServer() {
        Context c = RuntimeEnvironment.getApplication();
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        Shadows.shadowOf(cm).setNetworkInfo(ConnectivityManager.TYPE_WIFI, ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, NetworkInfo.State.CONNECTED));
        assertNull(WebServer.get().start());
    }

    @After
    public void stopServer() { WebServer.get().stop(); }

    /** Antwort als {Status, Inhalt}; der Hauptthread läuft währenddessen weiter. */
    private String[] raw(final byte[] head, final byte[] body) throws Exception {
        Future<String[]> f = client.submit((Callable<String[]>) () -> {
            try (Socket s = new Socket("127.0.0.1", WebServer.PORT)) {
                s.getOutputStream().write(head);
                if (body != null) s.getOutputStream().write(body);
                s.getOutputStream().flush();
                if (body != null && new String(head, "UTF-8").contains("X-Abort")) return null;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                InputStream in = s.getInputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                String r = b.toString("UTF-8");
                return new String[]{r.substring(9, 12), r.substring(r.indexOf("\r\n\r\n") + 4)};
            }
        });
        while (!f.isDone()) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(2);
        }
        return f.get();
    }

    private String[] call(String method, String target, String pin, byte[] body) throws Exception {
        String h = method + " " + target + " HTTP/1.1\r\nHost: x\r\n" + (pin == null ? "" : "X-Pin: " + pin + "\r\n")
                + (body == null ? "" : "Content-Length: " + body.length + "\r\n") + "\r\n";
        return raw(h.getBytes("UTF-8"), body);
    }

    private String[] call(String method, String target) throws Exception { return call(method, target, WebServer.get().pin(), null); }

    @Test
    public void pinIsRequiredAndLocksAfterFiveAttempts() throws Exception {
        assertEquals("200", call("GET", "/", null, null)[0]);
        String wrong = WebServer.get().pin().equals("000000") ? "000001" : "000000";
        String[] paths = {"GET /api/status", "GET /api/files", "PUT /api/upload?name=a.mp3", "POST /api/control?cmd=toggle", "GET /api/x"};
        for (int i = 0; i < 5; i++) {
            String[] p = paths[i].split(" ");
            assertEquals("401", call(p[0], p[1], i % 2 == 0 ? null : wrong, null)[0]);
        }
        assertEquals("429", call("GET", "/api/status")[0]);
        android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 61000);
        assertEquals("200", call("GET", "/api/status")[0]);
    }

    @Test
    public void uploadListPlayDelete() throws Exception {
        byte[] data = new byte[3000000];
        new Random(1).nextBytes(data);
        String pin = WebServer.get().pin();
        String[] up = call("PUT", "/api/upload?name=..%2F..%2FL%C3%B6we+1.mp3", pin, data);
        assertEquals(Arrays.toString(up), "201", up[0]);
        assertEquals("201", call("PUT", "/api/upload?name=L%C3%B6we+1.mp3", pin, data)[0]);
        assertArrayEquals(data, Files.readAllBytes(new File(Library.get().dir(false), "Löwe 1.mp3").toPath()));
        assertTrue(new File(Library.get().dir(false), "Löwe 1 (2).mp3").exists());
        assertEquals("415", call("PUT", "/api/upload?name=a.exe", pin, data)[0]);
        assertEquals("400", call("PUT", "/api/upload?name=..%2F", pin, data)[0]);
        assertEquals("400", call("PUT", "/api/upload", pin, data)[0]);
        assertEquals("411", call("PUT", "/api/upload?name=a.mp3")[0]);

        JSONArray files = new JSONArray(call("GET", "/api/files")[1]);
        assertEquals(2, files.length());
        JSONObject f = files.getJSONObject(0);
        assertEquals("audio", f.getString("type"));
        assertEquals(3000000, f.getInt("size"));

        assertEquals("404", call("POST", "/api/control?cmd=play&value=zzz")[0]);
        assertEquals("400", call("POST", "/api/control?cmd=volume&value=999")[0]);
        assertEquals("400", call("POST", "/api/control?cmd=foo")[0]);
        assertEquals("204", call("POST", "/api/control?cmd=volume&value=3")[0]);
        assertEquals("204", call("POST", "/api/control?cmd=repeat&value=")[0]);
        JSONObject s = new JSONObject(call("GET", "/api/status")[1]);
        assertEquals(3, s.getInt("vol"));
        assertTrue(s.getBoolean("repeat"));

        assertEquals("204", call("DELETE", "/api/files?id=" + f.getString("id"))[0]);
        assertEquals("404", call("DELETE", "/api/files?id=" + f.getString("id"))[0]);
        assertEquals(1, Library.get().count(false));
    }

    @Test
    public void abortedUploadLeavesNothing() throws Exception {
        raw(("PUT /api/upload?name=a.mp3 HTTP/1.1\r\nX-Abort: 1\r\nX-Pin: " + WebServer.get().pin()
                + "\r\nContent-Length: 5000000\r\n\r\n").getBytes("UTF-8"), new byte[100000]);
        File dir = Library.get().dir(false);
        for (int i = 0; i < 200 && (i < 20 || dir.list().length > 0); i++) Thread.sleep(10);
        assertEquals(0, dir.list().length);
    }

    @Test
    public void cleansNames() {
        assertEquals("test.mp3", WebServer.clean("../../test.mp3"));
        assertEquals("ab.mp3", WebServer.clean("C:\\x\\a:*?b.mp3"));
        assertEquals("", WebServer.clean("..."));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 100; i++) b.append("😀");
        String n = WebServer.clean(b + ".flac");
        assertTrue(n.getBytes(Library.UTF8).length <= 200 && n.endsWith("😀.flac"));
    }

    /** Alle Bildschirme öffnen; mit -Dshots=Ordner werden Bilder gespeichert. */
    @Test
    public void screens() throws Exception {
        String[] names = {"Abendlicht.mp3", "Bergwind.mp3", "Morgenrot.mp3"};
        for (String n : names) assertEquals("201", call("PUT", "/api/upload?name=" + n, WebServer.get().pin(), new byte[1000])[0]);
        assertEquals("201", call("PUT", "/api/upload?name=Urlaub.mp4", WebServer.get().pin(), new byte[1000])[0]);
        shot(MainActivity.class);
        shot(MusicActivity.class);
        shot(NowPlayingActivity.class);
        shot(VideosActivity.class);
        shot(PlaylistsActivity.class);
        shot(PlaylistActivity.class);
        shot(WifiActivity.class);
        shot(SettingsActivity.class);
        android.content.Intent i = VideoActivity.intent(RuntimeEnvironment.getApplication(), Library.get().list(true).get(0));
        RuntimeEnvironment.setQualifiers("w640dp-h360dp-land-xhdpi");
        save(Robolectric.buildActivity(VideoActivity.class, i).setup().get());
        assertFalse(Player.get().isPlaying());
    }

    @Test
    public void themes() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        for (String s : Theme.STYLES) {
            for (int m = Theme.LIGHT; m <= Theme.DARK; m++) {
                Theme.setStyle(c, s);
                Theme.setMode(c, m);
                Theme t = Theme.current(c);
                assertEquals(s, t.name);
                assertEquals(m == Theme.DARK, t.dark);
                assertTrue(call("GET", "/", null, null)[1].contains("applyTheme({\"--bg\""));
                assertEquals(t.radius + "px", new JSONObject(call("GET", "/api/status")[1]).getJSONObject("theme").getString("--r"));
                suffix = "-" + s + m;
                shot(MainActivity.class);
                shot(SettingsActivity.class);
            }
        }
        suffix = "";
    }

    private String suffix = "";

    private void shot(Class<? extends Activity> c) throws Exception { save(Robolectric.buildActivity(c).setup().get()); }

    private void save(Activity a) throws Exception {
        View v = a.getWindow().getDecorView();
        assertTrue(v.getWidth() > 0);
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        String dir = System.getenv("SHOTS");
        if (dir == null) return;
        try (FileOutputStream o = new FileOutputStream(new File(dir, a.getClass().getSimpleName() + suffix + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }
}
