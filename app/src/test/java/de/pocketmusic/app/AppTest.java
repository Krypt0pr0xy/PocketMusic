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
        Player.get().playList(Library.get().list(false), 0);
        Player.get().setSleep(30);
        shot(NowPlayingActivity.class);
        for (Class<? extends Activity> c : Arrays.asList(QueueActivity.class, GroupActivity.class, EqualizerActivity.class, LyricsActivity.class,
                ImportActivity.class, RadioActivity.class, PodcastsActivity.class)) shot(c);
        Player.get().pause();
        android.content.Intent e = new android.content.Intent().putExtra("id", Library.get().list(false).get(0).id);
        save(Robolectric.buildActivity(EditActivity.class, e).setup().get());
        Activity m = Robolectric.buildActivity(MusicActivity.class).setup().get();
        android.widget.ListView list = find(m.getWindow().getDecorView());
        for (int k = 0; k < 2; k++) list.getOnItemLongClickListener().onItemLongClick(list, null, k, k);
        suffix = "-Auswahl";
        idle();
        save(m);
        suffix = "";
        m.onBackPressed();
        assertFalse(m.isFinishing()); // beendet nur die Auswahl
        android.content.Intent i = VideoActivity.intent(RuntimeEnvironment.getApplication(), Library.get().list(true).get(0));
        RuntimeEnvironment.setQualifiers("w640dp-h360dp-land-xhdpi");
        save(Robolectric.buildActivity(VideoActivity.class, i).setup().get());
        assertFalse(Player.get().isPlaying());
    }

    @Test
    public void deleteInApp() throws Exception {
        for (String n : new String[]{"Eins.mp3", "Zwei.mp3"})
            assertEquals("201", call("PUT", "/api/upload?name=" + n, WebServer.get().pin(), new byte[1000])[0]);
        java.util.List<Library.Track> l = Library.get().list(false);
        Library.Track t = l.get(0);
        Playlists.Playlist fav = Playlists.get().find(Playlists.FAVORITES);
        Playlists.get().add(fav, t.rel);
        Player.get().playList(l, 0);
        Dialogs.delete(Robolectric.buildActivity(MusicActivity.class).setup().get(), java.util.Collections.singletonList(t), () -> { });
        assertTrue(t.file.exists()); // erst nach der Rückfrage
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        for (int i = 0; i < 200 && !Playlists.get().tracks(fav).isEmpty() | t.file.exists(); i++) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertFalse(t.file.exists());
        assertEquals(1, Library.get().count(false));
        assertEquals("Zwei.mp3", Player.get().current().name);
        assertTrue(Playlists.get().tracks(fav).isEmpty());
    }

    private static android.widget.ListView find(View v) {
        if (v instanceof android.widget.ListView && v.getVisibility() == View.VISIBLE) return (android.widget.ListView) v;
        if (!(v instanceof android.view.ViewGroup)) return null;
        for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
            android.widget.ListView l = find(((android.view.ViewGroup) v).getChildAt(i));
            if (l != null) return l;
        }
        return null;
    }

    private static void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }

    private void songs(String... names) throws Exception {
        for (String n : names) assertEquals("201", call("PUT", "/api/upload?name=" + n + ".mp3", WebServer.get().pin(), new byte[1000])[0]);
    }

    private static String queue() {
        StringBuilder b = new StringBuilder();
        for (Library.Track t : Player.get().queue()) b.append(t.name.charAt(0));
        return b.toString();
    }

    @Test
    public void queueRepeatAndGapless() throws Exception {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(20000, 0));
        songs("A", "B", "C", "D");
        Player p = Player.get();
        java.util.List<Library.Track> l = Library.get().list(false);
        p.playList(l, 0);
        idle();
        assertEquals("ABCD", queue());
        p.enqueue(java.util.Collections.singletonList(l.get(3)), true);
        assertEquals("ADBC", queue());
        p.enqueue(Arrays.asList(l.get(0), l.get(3)), false);
        assertEquals("ABCD", queue());
        p.move(3, 1);
        assertEquals("ADBC", queue());
        idle();
        // Zu Ende: der vorbereitete Titel übernimmt
        for (int i = 0; i < 21; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertEquals("D.mp3", p.current().name);
        assertTrue(p.isPlaying());
        assertEquals(1, Stats.count(l.get(0).rel));
        p.setCrossfade(3);
        for (int i = 0; i < 21; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertEquals("B.mp3", p.current().name);
        assertTrue(p.isPlaying());
        p.setCrossfade(0);
        p.toggleRepeat();
        p.toggleRepeat();
        assertEquals(Player.ONE, p.repeat());
        for (int i = 0; i < 25; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertEquals("B.mp3", p.current().name);
        p.toggleRepeat();
        p.setSleep(-1);
        for (int i = 0; i < 25; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertFalse(p.isPlaying());
        assertEquals("C.mp3", p.current().name);
        p.playAny();
        p.setSleep(1);
        assertEquals(1, p.sleepLeft());
        p.toggleRepeat();
        for (int i = 0; i < 61; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertFalse(p.isPlaying());
        assertEquals(0, p.sleepLeft());
        assertEquals("auto:top", 4, Lists.tracks("auto:new").size());
        assertFalse(Lists.tracks("auto:top").isEmpty());
        p.toggleRepeat();
        p.toggleRepeat();
    }

    @Test
    public void groupsEditsAndCar() throws Exception {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(20000, 0));
        songs("Eins", "Zwei", "Drei");
        Library lib = Library.get();
        lib.store("Reise", "Vier.mp3", new java.io.ByteArrayInputStream(new byte[9]), 9, n -> { });
        lib.store(Podcasts.DIR, "Folge.mp3", new java.io.ByteArrayInputStream(new byte[9]), 9, n -> { });
        lib.scan();
        assertEquals(4, lib.songs().size());
        assertEquals(1, Lists.tracks("podcasts").size());
        assertEquals(3, Lists.groups("folder").size());
        assertEquals("Vier.mp3", Lists.tracks("folder:Reise").get(0).name);
        Library.Track t = Lists.search("eins").get(0);
        lib.edit(t, "Neuer Name", "Band", "Platte");
        lib.scan();
        assertEquals("Neuer Name", lib.byId(t.id).display());
        assertEquals("artist:Band", Lists.groups("artist").get(0).getKey());
        assertEquals("Unbekannter Interpret", Lists.title(Lists.groups("artist").get(1).getKey()));

        // Android Auto: jeder Ordner lässt sich öffnen, jeder Titel abspielen
        CarService car = Robolectric.buildService(CarService.class).create().get();
        assertTrue(car.onGetRoot("de.pocketmusic.app", android.os.Process.myUid(), null) != null);
        assertNull(car.onGetRoot("com.example.fremd", 12345, null));
        assertEquals(4, CarService.children("root").size());
        int playable = 0;
        java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(Arrays.asList("root"));
        while (!todo.isEmpty()) {
            for (android.media.browse.MediaBrowser.MediaItem i : CarService.children(todo.poll())) {
                if (i.isBrowsable()) todo.add(i.getMediaId());
                else playable++;
            }
        }
        assertTrue(playable > 10);
        Lists.play(Lists.id("artist:Band", t));
        assertEquals(t, Player.get().current());
        Lists.playSearch(RuntimeEnvironment.getApplication(), "vier");
        assertEquals("Vier.mp3", Player.get().current().name);
        Player.get().pause();
        assertTrue(Widget.build(RuntimeEnvironment.getApplication()).apply(RuntimeEnvironment.getApplication(), null) != null);
    }

    @Test
    public void webPlaylistsDownloadAndTexts() throws Exception {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(20000, 0));
        songs("Eins", "Zwei");
        String a = Library.get().list(false).get(0).id, b = Library.get().list(false).get(1).id;
        assertEquals("204", call("POST", "/api/playlist?cmd=create&name=Auto")[0]);
        assertEquals("400", call("POST", "/api/playlist?cmd=create&name=auto")[0]);
        assertEquals("204", call("POST", "/api/playlist?cmd=add&name=Auto&id=" + a)[0]);
        assertEquals("204", call("POST", "/api/playlist?cmd=add&name=Auto&id=" + b)[0]);
        assertEquals("204", call("POST", "/api/playlist?cmd=up&name=Auto&id=" + b)[0]);
        assertEquals("204", call("POST", "/api/playlist?cmd=rename&name=Auto&to=Fahrt")[0]);
        assertEquals("400", call("POST", "/api/playlist?cmd=delete&name=Favoriten")[0]);
        JSONArray l = new JSONArray(call("GET", "/api/playlists")[1]);
        JSONObject p = l.getJSONObject(l.length() - 4);
        assertEquals("list:Fahrt", p.getString("key"));
        assertEquals(b, p.getJSONArray("items").getJSONObject(0).getString("id"));
        assertEquals("204", call("POST", "/api/control?cmd=list&value=list:Fahrt")[0]);
        assertEquals(b, Player.get().current().id);
        assertEquals("204", call("POST", "/api/playlist?cmd=delete&name=Fahrt")[0]);

        String url = new JSONObject(call("POST", "/api/ticket?id=" + a)[1]).getString("url");
        String[] d = call("GET", url, null, null);
        assertEquals("200", d[0]);
        assertEquals(1000, d[1].length());
        assertEquals("404", call("GET", url, null, null)[0]); // gilt nur einmal

        String pin = WebServer.get().pin();
        assertEquals("507", call("PUT", "/api/upload?name=Drei.lrc", pin, new byte[5])[0]);
        assertEquals("201", call("PUT", "/api/upload?name=Eins.lrc", pin, "[00:01.50]Hallo\n[00:03]Welt".getBytes("UTF-8"))[0]);
        Library.Track t = Library.get().byId(a);
        java.util.List<Cues.Cue> c = Cues.lrc(Json.text(new java.io.FileInputStream(Library.side(t, "lrc")), 1000));
        assertEquals(1500, c.get(0).from);
        assertEquals(1, Cues.at(c, 3000));
        assertEquals("204", call("DELETE", "/api/files?id=" + a)[0]);
        assertNull(Library.side(t, "lrc"));
    }

    @Test
    public void feedsAndFormats() throws Exception {
        String rss = "<?xml version='1.0'?><rss xmlns:itunes='x'><channel><title>Sendung</title><image><title>Bild</title></image>"
                + "<item><title>Zwei &amp; mehr</title><itunes:duration>1:02:03</itunes:duration><enclosure url='https://x.y/2.mp3'/></item>"
                + "<item><title>Ohne Ton</title></item><item><title>Eins</title><enclosure url='https://x.y/1.mp3'/></item></channel></rss>";
        Podcasts.Feed f = Podcasts.parse(new java.io.ByteArrayInputStream(rss.getBytes("UTF-8")));
        assertEquals("Sendung", f.title);
        assertEquals(2, f.episodes.size());
        assertEquals("Zwei & mehr", f.episodes.get(0).display());
        assertEquals(3723, f.episodes.get(0).dur);
        java.util.List<Cues.Cue> c = Cues.subtitles("WEBVTT\n\n1\n00:01.000 --> 00:02.500\n<i>Hallo</i>\nDu\n\n01:00:00,000 --> 01:00:01,000\r\nEnde\n");
        assertEquals(2, c.size());
        assertEquals("Hallo\nDu", Cues.subtitle(c, 1200));
        assertEquals("", Cues.subtitle(c, 2600));
        assertEquals(3600000, c.get(1).from);
        Library.Track s = Radio.parse("[{\"name\":\"Sender\",\"url_resolved\":\"http://a.b/c\",\"country\":\"CH\",\"bitrate\":128}]").get(0);
        Radio.get().add(s);
        Radio.get().init(RuntimeEnvironment.getApplication());
        assertEquals("Sender", Radio.get().find("http://a.b/c").display());
        Player.get().playList(Radio.get().stations(), 0);
        assertEquals(0, Player.get().dur());
        Player.get().pause();
        shot(RadioActivity.class);
        if (System.getenv("LIVE") == null) return;
        assertFalse(Radio.search("srf 3").isEmpty());
        java.util.List<Podcasts.Podcast> pods = Podcasts.search("zeitsprung");
        assertFalse(Podcasts.load(pods.get(0).url).episodes.isEmpty());
    }

    private JSONObject download(String url) throws Exception {
        assertEquals("201", call("POST", "/api/download?url=" + java.net.URLEncoder.encode(url, "UTF-8"))[0]);
        for (int i = 0; i < 500; i++) {
            JSONObject d = new JSONObject(call("GET", "/api/status")[1]).getJSONArray("downloads").getJSONObject(0);
            if (d.getString("state").equals("done") || d.getString("state").equals("error")) return d;
            Thread.sleep(10);
        }
        throw new AssertionError("Download hängt");
    }

    @Test
    public void downloads() throws Exception {
        byte[] data = new byte[700000];
        new Random(2).nextBytes(data);
        java.net.ServerSocket web = new java.net.ServerSocket(0);
        String base = "http://127.0.0.1:" + web.getLocalPort();
        client.submit(() -> {
            while (true) {
                try (Socket s = web.accept()) {
                    java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream()));
                    String p = r.readLine().split(" ")[1].split("\\?")[0];
                    while (!r.readLine().isEmpty()) ;
                    byte[] body = data;
                    String head = "200 OK\r\nContent-Type: audio/mpeg";
                    if (p.equals("/moved")) head = "302 Found\r\nLocation: /Lied%20eins.mp3?x=1";
                    if (p.equals("/get")) head += "\r\nContent-Disposition: attachment; filename=\"x.mp3\"; filename*=UTF-8''L%C3%B6we.mp3";
                    if (p.equals("/feed")) {
                        head = "200 OK\r\nContent-Type: application/rss+xml";
                        body = "<rss><enclosure length='1' url='/stream?a=1&amp;b=2'/></rss>".getBytes("UTF-8");
                    }
                    if (p.equals("/page")) {
                        head = "200 OK\r\nContent-Type: text/html; charset=utf-8";
                        body = "<p>nichts</p>".getBytes("UTF-8");
                    }
                    if (p.equals("/missing")) head = "404 Not Found";
                    if (!p.equals("/stream")) head += "\r\nContent-Length: " + (body.length + (p.equals("/short") ? 10 : 0));
                    s.getOutputStream().write(("HTTP/1.1 " + head + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                    s.getOutputStream().write(body);
                } catch (java.net.SocketException e) {
                    if (web.isClosed()) return null;
                }
            }
        });
        try {
            File dir = Library.get().dir(false);
            assertEquals("done", download("Schau: " + base + "/moved").getString("state"));
            assertArrayEquals(data, Files.readAllBytes(new File(dir, "Lied eins.mp3").toPath()));
            assertEquals("Löwe.mp3", download(base + "/get").getString("name"));
            assertEquals("stream.mp3", download(base + "/feed").getString("name"));
            assertArrayEquals(data, Files.readAllBytes(new File(dir, "stream.mp3").toPath()));
            assertTrue(download(base + "/page").getString("error").contains("keine Musik"));
            assertTrue(download(base + "/missing").getString("error").contains("nichts"));
            assertEquals("error", download(base + "/short").getString("state"));
            assertEquals(3, dir.list().length);
            assertEquals("400", call("POST", "/api/download?url=ftp%3A%2F%2Fx%2Fa.mp3")[0]);
            shot(DownloadActivity.class);
            int id = Downloader.get().list().get(0).id;
            assertEquals("204", call("DELETE", "/api/download?id=" + id)[0]);
            assertEquals("404", call("DELETE", "/api/download?id=" + id)[0]);
        } finally {
            web.close();
        }
    }

    @Test
    public void archive() throws Exception {
        assertNull(Archive.query(" -\" ", false));
        assertTrue(Archive.query("Jazz\" OR x", true).startsWith("(title:\"jazz\" OR creator:\"jazz\" OR subject:\"jazz\") AND (title:\"or\""));
        assertEquals("CC BY-NC", Archive.license("http://creativecommons.org/licenses/by-nc/3.0/"));
        assertEquals("Gemeinfrei", Archive.license("http://creativecommons.org/publicdomain/mark/1.0/"));
        java.util.List<Archive.Entry> l = Archive.files("i d", new JSONObject("{\"files\":[{\"name\":\"d/B song.flac\",\"source\":\"original\",\"title\":\"B\",\"track\":\"2/9\",\"length\":\"01:05\"},{\"name\":\"d/B song.mp3\",\"source\":\"derivative\",\"original\":\"d/B song.flac\",\"size\":\"500\"},{\"name\":\"d/B song_64kb.mp3\",\"source\":\"derivative\",\"original\":\"d/B song.flac\",\"size\":\"50\"},{\"name\":\"a.ogg\",\"source\":\"original\",\"track\":\"1\",\"size\":\"7\",\"length\":\"9.8\"},{\"name\":\"x.mp3\",\"source\":\"original\",\"private\":\"true\"},{\"name\":\"x.png\",\"source\":\"original\"},{\"name\":\"f.avi\",\"source\":\"original\"},{\"name\":\"f.mp4\",\"source\":\"derivative\",\"original\":\"f.avi\"}]}"));
        assertEquals(3, l.size());
        assertEquals("https://archive.org/download/i%20d/a.ogg", l.get(0).url);
        assertEquals("https://archive.org/download/i%20d/d/B%20song.mp3", l.get(1).url);
        assertEquals("B", l.get(1).title);
        assertEquals(65, l.get(1).dur);
        assertTrue(l.get(2).url.endsWith("f.mp4"));
        shot(SearchActivity.class);
        if (System.getenv("LIVE") == null) return;
        JSONArray hits = new JSONArray(call("GET", "/api/search?q=proleter+curses&type=audio")[1]);
        assertEquals("DWK123", hits.getJSONObject(0).getString("id"));
        JSONArray files = new JSONArray(call("GET", "/api/search/item?id=DWK123")[1]);
        assertEquals("April Showers", files.getJSONObject(0).getString("title"));
        JSONObject d = download(files.getJSONObject(0).getString("url"));
        assertEquals("done", d.getString("state"));
        assertEquals(files.getJSONObject(0).getLong("size"), d.getLong("got"));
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
