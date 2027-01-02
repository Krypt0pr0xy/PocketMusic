package de.pocketmusic.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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

    private final java.util.List<org.robolectric.android.controller.ActivityController<?>> open = new java.util.ArrayList<>();

    /** Merkt sich den Bildschirm: offen gebliebene würden in den nächsten Tests weiter mithören. */
    private <T extends Activity> org.robolectric.android.controller.ActivityController<T> build(Class<T> c, android.content.Intent i) {
        org.robolectric.android.controller.ActivityController<T> a = Robolectric.buildActivity(c, i);
        open.add(a);
        return a;
    }

    private <T extends Activity> org.robolectric.android.controller.ActivityController<T> build(Class<T> c) { return build(c, null); }

    @After
    public void stopServer() {
        for (org.robolectric.android.controller.ActivityController<?> a : open) if (!a.get().isDestroyed()) a.close();
        WebServer.get().stop();
    }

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
        shot(PlaylistActivity.class);
        shot(WifiActivity.class);
        shot(SettingsActivity.class);
        Player.get().playList(Library.get().list(false), 0);
        Player.get().setSleep(30);
        shot(NowPlayingActivity.class);
        for (Class<? extends Activity> c : Arrays.asList(QueueActivity.class, GroupActivity.class, EqualizerActivity.class, LyricsActivity.class,
                ImportActivity.class, PhoneMusicActivity.class, RadioActivity.class, PodcastsActivity.class)) shot(c);
        Player.get().pause();
        android.content.Intent e = new android.content.Intent().putExtra("id", Library.get().list(false).get(0).id);
        save(build(EditActivity.class, e).setup().get());
        Activity m = build(MusicActivity.class).setup().get();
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
        save(build(VideoActivity.class, i).setup().get());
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
        Dialogs.delete(build(MusicActivity.class).setup().get(), java.util.Collections.singletonList(t), () -> { });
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

    /** Herz bei Sendern: in der Liste, bei „Läuft gerade“ und über die Fernbedienung */
    @Test
    public void radioFavorites() throws Exception {
        List<Library.Track> l = Radio.parse("[{\"name\":\"Nacht FM\",\"url_resolved\":\"http://a.b/n\",\"country\":\"CH\"},{\"name\":\"Tag FM\",\"url_resolved\":\"http://a.b/t\"}]");
        for (Library.Track t : Radio.get().stations()) Radio.get().remove(t);
        Player p = Player.get();
        p.playList(l, 0);
        NowPlayingActivity n = build(NowPlayingActivity.class).setup().get();
        View heart = labelled(n.root, "Zu den Favoriten");
        assertEquals(View.VISIBLE, heart.getVisibility());
        heart.performClick();
        assertEquals("Aus den Favoriten entfernen", heart.getContentDescription());
        assertTrue(Player.isFavorite(l.get(0)));
        p.toggleFavorite(l.get(1));
        Radio.get().first(l.get(1));
        Radio.get().init(RuntimeEnvironment.getApplication()); // gespeichert
        assertEquals(Arrays.asList(l.get(1), l.get(0)), Radio.get().stations());
        assertFalse("Lieder bleiben getrennt", Playlists.get().isFavorite(l.get(0).rel));
        RadioActivity r = build(RadioActivity.class).setup().get();
        settle();
        suffix = "-Favoriten";
        save(r);
        suffix = "";
        labelled(r.root, "Aus den Favoriten entfernen").performClick();
        assertEquals(Arrays.asList(l.get(0)), Radio.get().stations());
        p.toggleFavorite(l.get(0));
        assertTrue(Radio.get().stations().isEmpty());
        p.pause();
    }

    private static String online(String id, String artist, String more) {
        return "{\"id\":\"" + id + "\",\"title\":\"Lied " + id + "\",\"duration\":200,\"genre\":\"Techno\",\"user\":{\"id\":\"" + artist + "\",\"name\":\"K " + artist + "\"}" + more + "}";
    }

    /** Lieder aus dem Internet: lesen, Herz, Warteschlange, Überblenden, Empfehlungen */
    @Test
    public void onlineSongs() throws Exception {
        List<Library.Track> l = Audius.parse("{\"data\":[" + online("a", "1", ",\"play_count\":5,\"tags\":\"Dark Synth,x\",\"permalink\":\"/k/a\",\"artwork\":{\"480x480\":\"https://i/a.jpg\"}") + ","
                + online("b", "2", ",\"play_count\":9,\"tags\":\"darksynth\",\"artwork\":null") + "," + online("c", "3", ",\"tags\":null") + ","
                + online("d", "4", ",\"tags\":\"darksynth\",\"is_stream_gated\":true") + "," + online("e", "5", ",\"tags\":\"darksynth\",\"is_unlisted\":true") + "]}", "darksynth");
        assertEquals("nur passende, die meistgehörten zuerst", 2, l.size());
        Library.Track b = l.get(0), a = l.get(1);
        assertEquals("Lied b", b.title);
        assertEquals("https://i/a.jpg", a.image);
        assertEquals("https://audius.co/k/a", a.web);
        assertTrue(a.song && !a.live && !Player.talk(a) && Player.canFavor(a));
        for (Discover.Style s : Discover.STYLES) assertSame(s, Discover.match(s.name));
        assertEquals("Techno", Discover.match("Melodic Techno").name);
        assertNull(Discover.match("Hörspiel"));

        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(60000, 0));
        Player p = Player.get();
        p.playList(Arrays.asList(a, b), 0);
        assertFalse(Player.isFavorite(a));
        p.toggleFavorite(a);
        assertTrue(Player.isFavorite(a));
        seconds(53);
        assertEquals(a, p.current());
        seconds(3);
        assertEquals("blendet über", b, p.current());
        assertTrue(p.fading != null);
        p.pause();
        Discover.init(RuntimeEnvironment.getApplication()); // gespeichert
        assertEquals(Arrays.asList(a), Discover.likes());
        assertEquals("1", Discover.likes().get(0).artistId);
        assertEquals("Warteschlange bleibt", b, Discover.find(b.url));
        Discover.Plan plan = new Discover.Plan(0);
        assertEquals("Techno", plan.styles.get(0).name);
        assertEquals(a, plan.seeds.get(0));
        assertTrue("schon gehört", plan.known.contains(a));
        Discover.block(a);
        assertEquals(Arrays.asList(b), Discover.fresh(l, new Discover.Plan(0).blocked, plan.known, new Random(1)));
        suffix = "-Favoriten";
        shot(StyleActivity.class);
        suffix = "";
        NowPlayingActivity n = build(NowPlayingActivity.class).setup().get();
        assertEquals(View.VISIBLE, labelled(n.root, "Zu den Favoriten").getVisibility());

        if (!LIVE) return;
        Discover.choose(new java.util.HashSet<>(Arrays.asList("Synthwave", "Darksynth", "Cyberpunk")));
        for (Discover.Style s : Discover.STYLES) {
            int songs = Discover.songs(s).size(), stations = Discover.stations(s).size();
            System.out.println("STIL " + s.name + " " + songs + " " + stations);
            assertTrue(s.name, songs >= 15 && stations >= 3);
        }
        for (String q : new String[]{"w360dp-h616dp-port-xhdpi", "w616dp-h336dp-land-xhdpi"}) {
            RuntimeEnvironment.setQualifiers(q);
            suffix = q.contains("land") ? "-quer" : "";
            DiscoverActivity d = build(DiscoverActivity.class).setup().get();
            until(() -> labelled(d.root, "geladen") != null);
            for (int i = 0; i < 40; i++) settle();
            save(d);
            View scroll = d.root;
            while (!(scroll instanceof android.widget.ScrollView)) scroll = (View) scroll.getParent();
            scroll.scrollTo(0, 1000);
            suffix += "-unten";
            save(d);
            suffix = q.contains("land") ? "-quer" : "";
            StyleActivity s = build(StyleActivity.class, new android.content.Intent().putExtra("style", "Darksynth")).setup().get();
            for (int i = 0; i < 40; i++) settle();
            save(s);
        }
        suffix = "";
        assertFalse(Audius.search("synthwave").isEmpty());
        java.net.HttpURLConnection c = Downloader.open(Discover.songs(Discover.style("Darksynth")).get(0).url);
        assertEquals("audio/mpeg", c.getContentType());
        c.disconnect();
    }

    private static View labelled(View v, String label) {
        if (label.equals(String.valueOf(v.getContentDescription()))) return v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
            View x = labelled(((android.view.ViewGroup) v).getChildAt(i), label);
            if (x != null) return x;
        }
        return null;
    }

    private static void seconds(int n) {
        for (int i = 0; i < n * 5; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
    }

    /** Das Ende wird leiser, das nächste Lied dabei lauter; beide laufen gleichzeitig. */
    @Test
    public void crossfade() throws Exception {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(60000, 0));
        songs("A", "B", "C");
        Player p = Player.get();
        assertEquals("ab Werk an", 6, p.crossfade());
        p.playList(Library.get().list(false), 0);
        seconds(53);
        assertEquals("A.mp3", p.current().name);
        assertNull(p.fading);
        float lastOld = 1.01f, lastNew = -0.01f;
        seconds(1);
        for (int i = 0; i < 5; i++) {
            seconds(1);
            assertEquals("B.mp3", p.current().name);
            assertTrue(p.fading.isPlaying() && p.mp.isPlaying());
            float a = Shadows.shadowOf(p.fading).getLeftVolume(), b = Shadows.shadowOf(p.mp).getLeftVolume();
            assertTrue(a + " " + b, a < lastOld && b > lastNew);
            assertEquals("zusammen gleich laut", 1, a * a + b * b, 0.01f);
            lastOld = a;
            lastNew = b;
        }
        seconds(2);
        assertNull(p.fading);
        assertEquals(1, Shadows.shadowOf(p.mp).getLeftVolume(), 0);
        assertTrue(p.isPlaying() && p.pos() >= 6);
        // Gemeinsam hören: harter Wechsel, aber ohne Pause
        p.seek(50);
        Party.get().start();
        seconds(8);
        assertNull(p.fading);
        assertEquals("B.mp3", p.current().name);
        seconds(4);
        assertEquals("C.mp3", p.current().name);
        assertEquals(1, Shadows.shadowOf(p.mp).getLeftVolume(), 0);
        Party.get().stop();
        p.pause();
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
        JSONObject p = l.getJSONObject(l.length() - 1 - Lists.AUTO.length);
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
    public void srf() throws Exception {
        String page = "https://www.srf.ch/audio/maloney/der-klabautermann?id=AUDI20261004_NR_0002#played";
        assertTrue(Srf.match(page));
        assertFalse(Srf.match("https://www.srf.ch/feed/podcast/sd/x.xml"));
        assertFalse(Srf.match("https://notsrf.ch/audio/x"));
        assertEquals("[ef8bed0e-d20f, aaaaaaaa-1]", Srf.ids("urn:srf:audio:ef8bed0e-d20f&quot; urn:srf:video:bbbbbbbb-1 urn:srf:audio:ef8bed0e-d20f urn%3Asrf%3Aaudio%3Aaaaaaaaa-1").toString());
        String json = "{'chapterUrn':'u1','show':{'title':'Maloney'},'chapterList':[{'urn':'u0','title':'Falsch'},{'urn':'u1','title':'Der Klabautermann',"
                + "'duration':1495300,'imageUrl':'https://x/b.jpg'%s,'resourceList':[{'url':'https://x/a.m3u8'},{'url':'https://x/a.mp3'}]}]}";
        Library.Track t = Srf.parse(String.format(json, ""));
        assertEquals("https://x/a.mp3 Der Klabautermann Maloney 1495", t.url + " " + t.title + " " + t.artist + " " + t.dur);
        try {
            Srf.parse(String.format(json, ",'blockReason':'STARTDATE'"));
            org.junit.Assert.fail();
        } catch (Library.StoreException e) {
            assertTrue(e.getMessage().contains("noch nicht"));
        }
        if (System.getenv("LIVE") == null) return;
        t = Downloader.stream(page);
        assertEquals("Der Klabautermann", t.title);
        JSONObject d = download(page);
        assertEquals(d.toString(), "done", d.getString("state"));
        assertEquals("Der Klabautermann.mp3", d.getString("name"));
        Library.Track f = Library.get().byRel("Music/Podcasts/Der Klabautermann.mp3");
        assertEquals("Maloney", f.artist);
        assertTrue(Edits.cover(f).length() > 1000);
        assertEquals(23924973, f.size);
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

    /** Drehen und zurück: Seite und Eingaben bleiben, danach ist alles wieder an seinem Platz. */
    @Test
    public void rotation() throws Exception {
        for (String n : new String[]{"Abendlicht.mp3", "Bergwind.mp3", "Morgenrot.mp3", "Seeblick.mp3", "Nachtzug.mp3"})
            call("PUT", "/api/upload?name=" + n, WebServer.get().pin(), new byte[1000]);
        Player.get().playList(Library.get().list(false), 0);
        for (Class<? extends Activity> c : Arrays.asList(MainActivity.class, MusicActivity.class, NowPlayingActivity.class, PlaylistActivity.class, GroupActivity.class,
                QueueActivity.class, SearchActivity.class, PodcastsActivity.class, PodcastActivity.class, RadioActivity.class, DiscoverActivity.class, StyleActivity.class, DownloadActivity.class, SortActivity.class, CleanActivity.class,
                LyricsActivity.class, EqualizerActivity.class, SettingsActivity.class, ImportActivity.class, PhoneMusicActivity.class, WifiActivity.class,
                VideosActivity.class, PartyActivity.class, PartyAddActivity.class, GuestActivity.class, AlarmActivity.class, RecapActivity.class)) {
            RuntimeEnvironment.setQualifiers("w360dp-h616dp-port-xhdpi");
            org.robolectric.android.controller.ActivityController<? extends Activity> k = build(c, new android.content.Intent().putExtra("key", "songs")).setup();
            BaseActivity a = (BaseActivity) k.get();
            List<String> before = places(a);
            for (String q : new String[]{"w616dp-h336dp-land-xhdpi", "w360dp-h616dp-port-xhdpi"}) {
                RuntimeEnvironment.setQualifiers(q);
                k.configurationChange(new android.content.res.Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration()));
                settle();
                assertSame(c.getSimpleName(), a, k.get());
                boolean land = q.contains("land");
                assertEquals(land, a.flat());
                View d = a.getWindow().getDecorView(); // Robolectric passt das Fenster nicht selbst an
                int w = land ? 1232 : 720, h = land ? 672 : 1232;
                for (int i = 0; i < 2; i++) {
                    d.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                    d.layout(0, 0, w, h);
                    settle();
                }
                for (View f : a.fills) if (f.getVisibility() == View.VISIBLE && f.getLayoutParams().height == 0) assertTrue(c.getSimpleName() + " " + q + " " + f.getHeight(), f.getHeight() > Ui.dp(a, land ? 120 : 30));
            }
            assertEquals(c.getSimpleName(), before, places(a));
            k.pause().stop().destroy();
            RuntimeEnvironment.setQualifiers("w616dp-h336dp-land-xhdpi");
            k = build(c, new android.content.Intent().putExtra("key", "songs")).setup(); // schon quer geöffnet
            settle();
            suffix = "-quer";
            save(k.get());
            suffix = "";
            if (c == SearchActivity.class) assertTrue(((BaseActivity) k.get()).root.getChildAt(0) instanceof android.widget.ScrollView);
            k.pause().stop().destroy();
        }
    }

    private static List<String> places(BaseActivity a) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < a.root.getChildCount(); i++) l.add(System.identityHashCode(a.root.getChildAt(i)) + " " + ((android.widget.LinearLayout.LayoutParams) a.root.getChildAt(i).getLayoutParams()).weight);
        return l;
    }

    /** Wie ein Bild auf dem Handy: Hintergrundarbeit abwarten */
    private static void settle() throws Exception {
        for (int i = 0; i < 25; i++) {
            Thread.sleep(15);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(30));
        }
    }

    private Activity look(Class<? extends Activity> c, String name, String... extra) throws Exception {
        android.content.Intent i = new android.content.Intent();
        for (int n = 0; n < extra.length; n += 2) i.putExtra(extra[n], extra[n + 1]);
        Activity a = build(c, i).setup().get();
        settle();
        suffix = "-" + name;
        save(a);
        suffix = "";
        return a;
    }

    /** Oberfläche mit Covern: Kopf der Playlist, Kacheln, Miniplayer und Wechsel der Bereiche */
    @Test
    public void look() throws Exception {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(210000, 0));
        Context c = RuntimeEnvironment.getApplication();
        String[][] demo = {{"Küstenlicht", "Nordlicht Trio", "Meer"}, {"Ebbe", "Nordlicht Trio", "Meer"}, {"Asphalt", "Mira Sol", "Stadtnacht"},
                {"Neonregen", "Mira Sol", "Stadtnacht"}, {"Gipfelbuch", "Alpenfunk", "Höhenmeter"}, {"Föhn", "Alpenfunk", "Höhenmeter"}, {"Ohne Cover", "Unbekannte Band", "Skizzen"}};
        for (int i = 0; i < demo.length; i++) songs("Lied" + i);
        for (int i = 0; i < demo.length; i++) {
            Library.Track t = Library.get().byRel("Music/Lied" + i + ".mp3");
            if (i < 6) {
                Bitmap b = Bitmap.createBitmap(500, 500, Bitmap.Config.ARGB_8888);
                Canvas x = new Canvas(b);
                android.graphics.Paint q = new android.graphics.Paint();
                int[][] k = {{0xFF0B4F6C, 0xFFFBB13C}, {0xFF5B1A60, 0xFFFF5C8A}, {0xFF1E6B3A, 0xFFE9F5DB}};
                x.drawColor(k[i / 2][0]);
                q.setColor(k[i / 2][1]);
                x.drawCircle(250, 200 + i * 20, 130, q);
                Covers.store(t, b);
            }
            Library.get().edit(t, demo[i][0], demo[i][1], demo[i][2]);
        }
        Library.get().scan();
        settle();
        Playlists.Playlist p = Playlists.get().create("Feierabend");
        for (Library.Track t : Library.get().songs()) Playlists.get().add(p, t.rel);
        Playlists.get().add(Playlists.get().find(Playlists.FAVORITES), Library.get().songs().get(2).rel);
        for (Library.Track t : Library.get().songs()) Stats.played(t.rel);
        Player.get().playList(Library.get().songs(), 4);
        String[][] styles = {{"Standard", "2"}, {"Standard", "1"}, {"Magazin", "2"}, {"Kontrast", "1"}, {"Terminal", "2"}, {"Feuilleton", "1"}};
        for (String[] s : styles) {
            Theme.setStyle(c, s[0]);
            Theme.setMode(c, Integer.parseInt(s[1]));
            String n = s[0] + s[1];
            look(MainActivity.class, n);
            look(NowPlayingActivity.class, n);
            look(PlaylistActivity.class, n, "name", "Feierabend");
            look(SearchActivity.class, n);
            for (int t = 0; t < 4; t++) {
                MusicActivity.tab = t;
                look(MusicActivity.class, n + t);
            }
            MusicActivity.tab = 0;
        }
        Theme.setStyle(c, Theme.STYLES[0]);
        Theme.setMode(c, Theme.DARK);
        long[] use = Storage.usage();
        assertEquals(7000, use[0]);
        assertEquals(use[5], use[0] + use[1] + use[2] + use[3] + use[4]);
        Activity home = look(MainActivity.class, "x");
        ((View) ((BaseActivity) home).root.getParent()).scrollTo(0, 5000);
        suffix = "-unten";
        save(home);
        suffix = "";
        look(DownloadActivity.class, "x");
        look(PartyActivity.class, "x");
        look(PodcastsActivity.class, "x");
        look(QueueActivity.class, "x");
        look(ImportActivity.class, "x");

        // Kopf der Playlist zählt beim Antippen nicht mit
        Activity a = look(PlaylistActivity.class, "x", "name", "Feierabend");
        android.widget.ListView l = find(a.getWindow().getDecorView());
        assertEquals(1, l.getHeaderViewsCount());
        l.getOnItemClickListener().onItemClick(l, null, 1, 0);
        assertEquals(Playlists.get().tracks(p).get(0), Player.get().current());
        l.getOnItemClickListener().onItemClick(l, null, 0, 0);
        assertEquals(Playlists.get().tracks(p).get(0), Player.get().current());

        // Suche in der eigenen Musik beim Tippen
        SearchActivity search = (SearchActivity) look(SearchActivity.class, "x");
        android.widget.EditText field = (android.widget.EditText) search.root.getChildAt(0);
        field.setText("mira");
        assertEquals(2, find(search.getWindow().getDecorView()).getCount());
        ((BaseActivity) a).go(BaseActivity.LIBRARY);
        assertTrue(a.isFinishing()); // Unterseite geht zu, der Bereich auf
        assertEquals(MusicActivity.class.getName(), Shadows.shadowOf(a).getNextStartedActivity().getComponent().getClassName());
        Player.get().pause();
    }

    @Test
    public void podcastEpisodes() throws Exception {
        String shows = "{\"searchResultShowList\":[{\"title\":\"Maloney\",\"lead\":\"Die Fälle des Philip Maloney\",\"transmission\":\"RADIO\",\"urn\":\"urn:srf:show:radio:1\"},"
                + "{\"title\":\"Maloney\",\"transmission\":\"TV\",\"urn\":\"urn:srf:show:tv:1\"},{\"title\":\"Anderes\",\"transmission\":\"RADIO\",\"urn\":\"urn:srf:show:radio:2\"}]}";
        java.util.List<Podcasts.Podcast> l = Srf.shows(shows, "Philipp Maloney");
        assertEquals(1, l.size());
        assertTrue(Srf.isShow(l.get(0).url));
        Podcasts.Feed f = Srf.show("{\"show\":{\"title\":\"Maloney\",\"imageUrl\":\"https://x.y/b.jpg\"},\"episodeList\":[{\"mediaList\":[{\"mediaType\":\"AUDIO\",\"urn\":\"urn:srf:audio:12345678-a\",\"title\":\"Eiszeit\",\"duration\":61000}]},"
                + "{\"mediaList\":[{\"mediaType\":\"AUDIO\",\"urn\":\"urn:srf:audio:12345678-b\",\"title\":\"Später\",\"blockReason\":\"STARTDATE\"}]}]}");
        assertEquals(1, f.episodes.size());
        assertEquals(61, f.episodes.get(0).dur);
        assertTrue(Srf.match(f.episodes.get(0).url));
        assertEquals("[12345678-a]", Srf.ids(f.episodes.get(0).url).toString());
        // Weiter und Zurück gehen durch die Folgen
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(60000, 0));
        java.util.List<Library.Track> eps = new java.util.ArrayList<>();
        for (int n = 1; n < 4; n++) eps.add(new Library.Track("https://x.y/" + n + ".mp3", "Folge " + n, "Sendung", 60, false));
        Player.get().playList(eps, 0);
        idle();
        Player.get().next();
        idle();
        assertEquals("Folge 2", Player.get().current().display());
        assertTrue(Player.get().isPlaying());
        Player.get().prev();
        assertEquals("Folge 1", Player.get().current().display());
        Player.get().pause();
        if (System.getenv("LIVE") == null) return;
        l = Podcasts.search("Philipp Maloney");
        assertEquals("Maloney", l.get(0).title);
        java.util.List<Library.Track> all = Podcasts.load(l.get(0).url).episodes; // Folgen von SRF: Adresse kommt erst beim Abspielen
        Player.get().playList(all, 0);
        Player.get().next(); // überholt die erste Anfrage
        for (int i = 0; i < 1000 && !Player.get().sounding(); i++) {
            idle();
            Thread.sleep(20);
        }
        assertTrue(Player.get().sounding());
        assertEquals(all.get(1), Player.get().current());
        assertTrue(all.get(1).stream.contains(".mp3"));
        Player.get().pause();
        java.util.List<Podcasts.Podcast> todo = new java.util.ArrayList<>(Arrays.asList(l.get(0)));
        for (String u : new String[]{"https://www.srf.ch/feed/podcast/sd/5ba1cc91-64f2-4583-a72c-7d8194d7b163.xml", "https://kickbasepodcast.podigee.io/feed/mp3",
                "https://anchor.fm/s/ed19c1c8/podcast/rss"}) todo.add(new Podcasts.Podcast(u, "Test"));
        for (Podcasts.Podcast p : todo) {
            Library.Track e = Podcasts.load(p.url).episodes.get(0);
            Podcasts.download(e);
            Downloader.Item d = Downloader.get().find(e.url);
            for (int i = 0; i < 9000 && d.active(); i++) {
                idle();
                Thread.sleep(20);
            }
            assertEquals(p.url + ": " + d.error, Downloader.DONE, d.state);
            Library.Track t = Podcasts.file(RuntimeEnvironment.getApplication(), e);
            assertTrue(t.file.length() > 1000000);
            assertEquals(e.artist, t.artist);
            assertTrue(Edits.cover(t).exists() || Covers.load(RuntimeEnvironment.getApplication(), t, 100) != null);
        }
        android.content.Intent i = PodcastActivity.intent(RuntimeEnvironment.getApplication(), l.get(0));
        Activity a = build(PodcastActivity.class, i).setup().get();
        for (int n = 0; n < 200; n++) {
            idle();
            Thread.sleep(20);
        }
        save(a);
        MusicActivity.tab = MusicActivity.EPISODES;
        look(MusicActivity.class, "Folgen");
        MusicActivity.tab = 0;
    }

    private String[] party(String method, String path, byte[] body) throws Exception {
        return call(method, "/p/" + Party.get().code() + "/" + path, null, body);
    }

    @Test
    public void partyHost() throws Exception {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(20000, 0));
        songs("A", "B", "C", "D");
        java.util.List<Library.Track> l = Library.get().songs();
        Player p = Player.get();
        p.playList(l.subList(0, 3), 0);
        idle();
        assertEquals("410", call("GET", "/p/123456/time", null, null)[0]);
        assertNull(Party.get().start());
        String code = Party.get().code();
        assertTrue(code.matches("\\d{6}"));
        assertEquals("404", call("GET", "/p/", null, null)[0]);
        assertTrue(call("GET", "/p/" + code, null, null)[1].contains("Mithören"));
        assertEquals("401", call("GET", "/api/files", code, null)[0]); // der Code ersetzt keine PIN

        JSONObject s = new JSONObject(party("GET", "state?rev=-1&guest=g1&name=Kim", null)[1]);
        assertEquals(l.get(0).id, s.getString("id"));
        assertEquals(l.get(1).id, s.getString("next"));
        assertTrue(s.getBoolean("playing"));
        assertEquals(2, s.getJSONArray("queue").length());
        assertEquals(java.util.Collections.singletonList("Kim"), Party.get().names());
        assertEquals("200", party("GET", "file/" + l.get(0).id, null)[0]);
        assertEquals("404", party("GET", "file/" + l.get(3).id, null)[0]); // nicht die ganze Sammlung
        assertEquals(4, new JSONArray(party("GET", "songs", null)[1]).length());

        // Wünsche in der Reihenfolge, in der sie kommen, vor der restlichen Liste
        assertEquals("201", party("POST", "wish?name=Kim&id=" + l.get(3).id, null)[0]);
        assertEquals("409", party("POST", "wish?name=Kim&id=" + l.get(3).id, null)[0]);
        assertEquals("409", party("POST", "wish?name=Kim&id=" + l.get(0).id, null)[0]);
        assertEquals("415", party("PUT", "upload?name=Kim&file=x.mp4", new byte[9])[0]);
        assertEquals("201", party("PUT", "upload?name=Jon&file=..%2FMeins.mp3", new byte[5000])[0]);
        idle();
        assertEquals("[A, D, Meins, B, C]", titles(p));
        Library.Track own = p.queue().get(2);
        assertTrue(own.file.exists());
        s = new JSONObject(party("GET", "state?rev=-1", null)[1]);
        assertEquals("Jon", s.getJSONArray("queue").getJSONObject(1).getString("by"));
        assertEquals(4, Library.get().count(false)); // fremde Lieder kommen nicht in die Sammlung

        android.net.wifi.WifiManager w = (android.net.wifi.WifiManager) RuntimeEnvironment.getApplication().getSystemService(Context.WIFI_SERVICE);
        Shadows.shadowOf(w.getConnectionInfo()).setInetAddress(java.net.InetAddress.getByName("192.168.178.123"));
        assertEquals("http://192.168.178.123:8080/p/" + code, Party.get().link());
        shot(PartyActivity.class);
        suffix = "-Runde";
        shot(MainActivity.class);
        suffix = "";
        String link = "http://192.168.178.123:8080/p/" + code;
        Bitmap b = Qr.bitmap(link, 4);
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        assertEquals(link, new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(
                new com.google.zxing.RGBLuminanceSource(b.getWidth(), b.getHeight(), px)))).getText());

        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 9; i++) assertEquals("404", call("GET", "/p/" + wrong + "/time", null, null)[0]);
        assertEquals("429", party("GET", "time", null)[0]);
        Party.get().stop();
        assertEquals("410", call("GET", "/p/" + code + "/state", null, null)[0]);
        assertFalse(own.file.exists());
        assertEquals("[A, D, B, C]", titles(p));
        suffix = "-Start";
        shot(PartyActivity.class);
        suffix = "";
    }

    @Test
    public void partyVotesAndRoles() throws Exception {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(200000, 0));
        songs("A", "B", "C", "D");
        java.util.List<Library.Track> l = Library.get().songs();
        Player p = Player.get();
        p.playList(l, 0);
        idle();
        assertNull(Party.get().start());
        party("GET", "state?rev=-1&guest=g1&name=Kim", null);
        party("GET", "state?rev=-1&guest=g2&name=Jon", null);
        assertEquals("409", party("POST", "vote?guest=g1&id=" + l.get(2).id, null)[0]); // ist ausgeschaltet
        assertEquals("[A, B, C, D]", titles(p));
        Party.get().setVoting(true);
        assertEquals("200", party("POST", "vote?guest=g1&id=" + l.get(2).id, null)[0]);
        assertEquals("200", party("POST", "vote?guest=g1&id=" + l.get(3).id, null)[0]);
        assertEquals("200", party("POST", "vote?guest=g2&id=" + l.get(3).id, null)[0]);
        assertEquals("409", party("POST", "vote?guest=fremd&id=" + l.get(3).id, null)[0]);
        assertEquals("409", party("POST", "vote?guest=g1&id=" + l.get(0).id, null)[0]); // läuft schon
        assertEquals("[A, D, C, B]", titles(p));
        JSONObject q = new JSONObject(party("GET", "state?rev=-1&guest=g2", null)[1]).getJSONArray("queue").getJSONObject(1);
        assertEquals("1 false", q.getInt("votes") + " " + q.getBoolean("mine"));
        shot(QueueActivity.class);
        party("POST", "vote?guest=g1&id=" + l.get(3).id, null); // zurückgenommen
        party("POST", "vote?guest=g2&id=" + l.get(3).id, null);
        assertEquals("[A, C, D, B]", titles(p));
        p.next();
        idle();
        assertEquals(0, Party.get().votes(l.get(2).id));

        assertEquals("", new JSONObject(party("GET", "state?rev=-1&guest=g1", null)[1]).getString("role"));
        Party.get().setOrchestra(true);
        assertEquals("left", Effects.role());
        assertEquals("right", new JSONObject(party("GET", "state?rev=-1&guest=g1", null)[1]).getString("role"));
        assertEquals("left", new JSONObject(party("GET", "state?rev=-1&guest=g2", null)[1]).getString("role"));
        Effects.setRole("bass");
        suffix = "-Orchester";
        shot(PartyActivity.class);
        suffix = "";
        Party.get().stop();
        assertEquals("all", Effects.role());
        Party.get().setVoting(false);
    }

    @Test
    public void sharePlaylist() throws Exception {
        songs("Eins", "Zwei");
        Library lib = Library.get();
        java.util.List<Library.Track> l = lib.songs();
        lib.edit(l.get(0), "Erstes Lied", "Mila", "Album");
        File dir = new File(RuntimeEnvironment.getApplication().getCacheDir(), "share");
        File zip = Share.zip(dir, "Meine / Liste", l);
        assertEquals("Meine - Liste.pocketmusic.zip", zip.getName());
        assertEquals("L\n1. Mila – Erstes Lied\n2. Zwei", Share.text("L", l));
        // schon da: nichts doppelt, aber die Playlist
        assertEquals("Meine / Liste", Share.unpack(new java.io.FileInputStream(zip), n -> { }));
        assertEquals(2, lib.count(false));
        assertEquals(2, Playlists.get().tracks(Playlists.get().find("Meine / Liste")).size());
        // auf einem anderen Handy
        for (Library.Track t : l) lib.delete(t);
        idle();
        assertEquals(0, lib.count(false));
        String name = Share.unpack(new java.io.FileInputStream(zip), n -> { });
        assertEquals("Meine / Liste (2)", name);
        java.util.List<Library.Track> got = Playlists.get().tracks(Playlists.get().find(name));
        assertEquals("Erstes Lied Mila", got.get(0).title + " " + got.get(0).artist);
        // kein Ausbruch aus dem Ordner
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(b);
        z.putNextEntry(new java.util.zip.ZipEntry("../../boese.mp3"));
        z.write(1);
        z.close();
        Share.unpack(new java.io.ByteArrayInputStream(b.toByteArray()), n -> { });
        assertTrue(new File(lib.dir(false), "boese.mp3").exists());
        android.content.ContentProvider p = Robolectric.setupContentProvider(Share.class, "de.pocketmusic.app.share");
        assertEquals("audio/mpeg", p.getType(Share.uri(got.get(0))));
        android.database.Cursor c = p.query(Share.uri(got.get(0)), null, null, null, null);
        assertTrue(c.moveToFirst());
        assertEquals("Eins.mp3", c.getString(0));
        try {
            p.openFile(android.net.Uri.parse("content://de.pocketmusic.app.share/list/..%2F..%2Fshared_prefs%2Fserver.xml"), "r");
            org.junit.Assert.fail();
        } catch (java.io.FileNotFoundException expected) {
            // gut
        }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_STREAM, Share.uri(got.get(0)));
        save(build(ReceiveActivity.class, i).setup().get());
    }

    @Test
    public void importSorting() {
        PhoneMusicActivity.Song a = new PhoneMusicActivity.Song(), b = new PhoneMusicActivity.Song();
        a.title = "Zebra"; a.artist = "AC/DC"; a.album = "../x"; a.folder = "Download"; a.added = 1;
        b.title = "Äpfel"; b.artist = "Zoe"; b.added = 2;
        assertEquals("AC-DC/-x", PhoneMusicActivity.dir(a, 0));
        assertEquals("Zoe/Ohne Album", PhoneMusicActivity.dir(b, 0));
        assertEquals("AC-DC", PhoneMusicActivity.dir(a, 1));
        assertEquals("Download", PhoneMusicActivity.dir(a, 2));
        java.util.List<PhoneMusicActivity.Song> l = Arrays.asList(a, b);
        PhoneMusicActivity.sort(l, 0);
        assertEquals("Äpfel", l.get(0).title);
        PhoneMusicActivity.sort(l, 1);
        assertEquals("Zebra", l.get(0).title);
        PhoneMusicActivity.sort(l, 4);
        assertEquals("Äpfel", l.get(0).title);
    }

    private static org.robolectric.fakes.RoboCursor phoneSongs() {
        org.robolectric.fakes.RoboCursor c = new org.robolectric.fakes.RoboCursor();
        c.setColumnNames(Arrays.asList("_id", "_display_name", "title", "artist", "album", "duration", "_size", "date_added", "_data"));
        c.setResults(new Object[][]{
                {1L, "berg.mp3", "Bergwind", "Tal", "Gipfel", 200000L, 4000L, 5L, "/storage/emulated/0/Music/berg.mp3"},
                {2L, "abend.mp3", "Abendlicht", "<unknown>", "", 180000L, 5000L, 9L, "/storage/emulated/0/Download/abend.mp3"},
                {3L, "ping.mp3", "Ping", "", "", 2000L, 100L, 1L, "/storage/emulated/0/Notifications/ping.mp3"}});
        return c;
    }

    @Test
    public void importFromPhone() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_MEDIA_AUDIO);
        org.robolectric.shadows.ShadowContentResolver r = Shadows.shadowOf(app.getContentResolver());
        android.net.Uri all = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        r.setCursor(all, phoneSongs());
        r.registerInputStream(android.content.ContentUris.withAppendedId(all, 1), new java.io.ByteArrayInputStream(new byte[4000]));
        r.registerInputStream(android.content.ContentUris.withAppendedId(all, 2), new java.io.ByteArrayInputStream(new byte[5000]));
        PhoneMusicActivity a = build(PhoneMusicActivity.class).setup().get();
        android.widget.ListView list = find(a.getWindow().getDecorView());
        until(() -> list.getAdapter().getCount() == 2); // ohne den Hinweiston
        suffix = "-Liste";
        save(a);
        suffix = "";
        r.setCursor(all, phoneSongs()); // ein Test-Cursor lässt sich nur einmal lesen
        java.util.List<PhoneMusicActivity.Song> l = PhoneMusicActivity.find(app);
        assertEquals(2, l.size());
        PhoneMusicActivity.sort(l, 0);
        Playlists.Playlist p = Playlists.get().create("Vom Handy");
        ImportActivity.start(a, l, 0, p);
        until(() -> !ImportActivity.busy() && Playlists.get().tracks(p).size() == 2);
        assertEquals("[Music/Unbekannter Interpret/Ohne Album/abend.mp3, Music/Tal/Gipfel/berg.mp3]", p.items.toString());
        r.setCursor(all, phoneSongs());
        assertEquals(0, PhoneMusicActivity.find(app).size()); // beim zweiten Mal ist nichts mehr neu
    }

    /** Der echte Abgleich der Linux-Version gegen den echten Server der App */
    @Test
    public void syncWithPc() throws Exception {
        assertEquals("lied.mp3|5", Sync.key("Lied (2).mp3", 5));
        assertEquals("A/B", Sync.dir("../A/./B/"));
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(200000, 0));
        assertEquals("401", call("POST", "/sync/state", WebServer.get().pin(), null)[0]);
        songs("Handy");
        byte[] own = new byte[2000];
        assertEquals("201", call("PUT", "/api/upload?name=Beide.mp3", WebServer.get().pin(), own)[0]);
        File script = new File("../linux/tests/sync_with_app.py");
        java.nio.file.Path tmp = Files.createTempDirectory("pc");
        Process p = new ProcessBuilder("python3", script.getPath(), tmp.toString(), WebServer.get().pin()).redirectErrorStream(true).start();
        java.io.BufferedReader out = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
        java.util.List<String> log = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        client.submit((Callable<Void>) () -> {
            for (String s; (s = out.readLine()) != null; ) log.add(s);
            return null;
        });
        until(() -> log.contains("ABGEGLICHEN") || !p.isAlive());
        assertTrue(log.toString(), log.contains("ABGEGLICHEN"));
        assertTrue(new File(Library.get().dir(false), "Ordner/PC Lied.mp3").exists());
        assertEquals(3, Library.get().count(false));
        until(() -> "PC Lied".equals(Sync.offer()));
        shot(MainActivity.class);
        assertTrue(Sync.takeOver()); // vom PC übernehmen
        until(() -> Player.get().pos() >= 61);
        assertEquals("PC Lied", Player.get().current().display());
        until(() -> log.contains("PC PAUSE"));
        until(() -> log.contains("FERTIG") || !p.isAlive()); // und zurück an den PC
        assertTrue(log.toString(), log.contains("FERTIG"));
        assertFalse(Player.get().isPlaying());
        shot(WifiActivity.class);
        Sync.unpair();
    }

    private static String titles(Player p) {
        java.util.List<String> l = new java.util.ArrayList<>();
        for (Library.Track t : p.queue()) l.add(t.display());
        return l.toString();
    }

    /** Der Gast steigt mitten im Lied ein, folgt der Pause und verlässt die beendete Runde. */
    @Test
    public void partyGuest() throws Exception {
        assertEquals("http://192.168.1.5:8080/p/012345", Guest.link("192.168.1.5", "012 345"));
        assertNull(Guest.link("example.com", "012345"));
        assertNull(Guest.link("8.8.8.8", "012345"));
        assertNull(Guest.link("192.168.1.5", "12345"));
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(200000, 0));
        java.util.concurrent.atomic.AtomicBoolean playing = new java.util.concurrent.atomic.AtomicBoolean(true), over = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.net.ServerSocket h = new java.net.ServerSocket(18099);
        client.submit((Callable<Void>) () -> {
          while (true) try (Socket x = h.accept()) {
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(x.getInputStream()));
            String line = in.readLine();
            while (!in.readLine().isEmpty()) ;
            asked.add(line.substring(0, line.lastIndexOf(' ')));
            String path = line.split(" ")[1].substring(9).split("\\?")[0];
            long now = android.os.SystemClock.elapsedRealtime() + 5000000;
            boolean end = over.get(); // einmal lesen, sonst passen Status und Inhalt nicht zusammen
            byte[] a = path.startsWith("/file") ? new byte[3000] : path.equals("/time") ? ("{\"t\":" + now + "}").getBytes()
                    : end ? "{\"error\":\"Ende\"}".getBytes()
                    : ("{\"rev\":1,\"guests\":2,\"host\":\"Mila\",\"playing\":" + playing + ",\"speed\":1,\"at\":" + now + ",\"pos\":60000,\"id\":\"aa\",\"title\":\"Abendlicht\","
                    + "\"artist\":\"Nordwind\",\"dur\":200000,\"live\":false,\"next\":\"bb\",\"queue\":[{\"id\":\"bb\",\"title\":\"Bergwind\",\"artist\":\"Tal\",\"by\":\"Kim\"},{\"id\":\"cc\",\"title\":\"Morgenrot\",\"artist\":\"Tal\",\"by\":\"\"}]}").getBytes();
            x.getOutputStream().write(("HTTP/1.1 " + (end && path.equals("/state") ? 410 : 200) + " x\r\nConnection: close\r\nContent-Length: " + a.length + "\r\n\r\n").getBytes());
            x.getOutputStream().write(a);
          }
        });
        Guest g = Guest.get();
        Player.get().pauseAny();
        // Robolectric kann über ein bestimmtes Netz nicht verbinden
        Shadows.shadowOf((ConnectivityManager) RuntimeEnvironment.getApplication().getSystemService(Context.CONNECTIVITY_SERVICE)).clearAllNetworks();
        g.join("http://127.0.0.1:18099/p/123456");
        android.media.MediaPlayer[] mp = new android.media.MediaPlayer[1];
        java.lang.reflect.Field f = Guest.class.getDeclaredField("mp");
        f.setAccessible(true);
        until(() -> (mp[0] = (android.media.MediaPlayer) f.get(g)) != null && mp[0].isPlaying());
        assertTrue("" + mp[0].getCurrentPosition(), Math.abs(mp[0].getCurrentPosition() - 60000) < 400);
        until(() -> asked.contains("GET /p/123456/file/bb")); // das nächste Lied liegt schon bereit
        shot(GuestActivity.class);
        shot(PartyAddActivity.class);
        g.mute(true);
        assertFalse(mp[0].isPlaying());
        g.mute(false);
        until(() -> mp[0].isPlaying());
        playing.set(false);
        until(() -> !mp[0].isPlaying());
        over.set(true);
        until(() -> !g.active());
        assertEquals("Ende", g.info());
        until(() -> new File(RuntimeEnvironment.getApplication().getCacheDir(), "guest").list().length == 0);
        h.close();
    }

    /** Umziehen in Ordner: Playlist, Zählung, Songtext und Wiedergabe bleiben, und alles lässt sich zurücknehmen. */
    @Test
    public void sortsIntoFolders() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(20000, 0));
        Library lib = Library.get();
        for (String n : new String[]{"Hells Bells", "Highway to Hell", "Thunderstruck"})
            lib.store(n.startsWith("Th") ? "Alt" : "", "AC DC - " + n + ".mp3", new java.io.ByteArrayInputStream(new byte[900]), 900, x -> { });
        lib.store("Rauschen.mp3", new java.io.ByteArrayInputStream(new byte[900]), 900, x -> { });
        lib.scan();
        until(() -> lib.list(false).get(0).meta && lib.list(false).get(3).meta);
        lib.storeSide("AC DC - Hells Bells.lrc", new java.io.ByteArrayInputStream(new byte[9]), 9, x -> { });
        for (Library.Track t : lib.songs()) if (!t.name.startsWith("R")) lib.edit(t, "AC/DC - " + t.display().substring(8), "acdcVEVO", "");
        Library.Track bells = Lists.search("hells bells").get(0);
        Playlists.Playlist p = Playlists.get().create("Hart");
        Playlists.get().add(p, bells.rel);
        Stats.played(bells.rel);
        Covers.store(bells, Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888));
        Player.get().playList(lib.songs(), 0);
        idle();
        Sorter.prefs(app).edit().putBoolean("online", LIVE).commit();
        SortActivity a = build(SortActivity.class).setup().get();
        save(a);
        Sorter.start(app, Sorter.plan(lib.songs()), Sorter.F_ARTIST, Sorter.A_ORIGINAL, LIVE, false);
        until(() -> !Sorter.busy());
        idle();
        assertTrue(Sorter.state(), Sorter.state().startsWith("3 Lieder sortiert, 3 in Ordner gelegt."));
        suffix = "-Fertig";
        save(a);
        suffix = "";
        File dir = new File(lib.dir(false), "AC-DC");
        assertEquals(4, dir.list().length); // drei Lieder und ein Songtext
        assertFalse(new File(lib.dir(false), "Alt").exists());
        assertEquals("AC/DC", Lists.title(Lists.groups("artist").get(0).getKey()));
        assertEquals(3, Lists.tracks("artist:AC/DC").size());
        Library.Track now = Playlists.get().tracks(p).get(0);
        assertEquals("Hells Bells", now.display());
        assertEquals("Music/AC-DC/AC DC - Hells Bells.mp3", now.rel);
        assertEquals(1, Stats.count(now.rel));
        assertTrue(Edits.cover(now).exists());
        assertEquals(LIVE ? "Back In Black" : "", now.album);
        assertTrue(Library.side(now, "lrc") != null);
        assertTrue(Player.get().isPlaying());
        assertEquals("AC/DC", Player.get().current().artist);
        assertEquals("Music/AC-DC", Player.get().current().rel.substring(0, 11));
        lib.scan();
        assertEquals("AC/DC", lib.byId(now.id).artist);
        if (LIVE) {
            MusicActivity.tab = MusicActivity.ALBUMS;
            Activity m = build(MusicActivity.class).setup().get();
            for (int i = 0; i < 50; i++) { idle(); Thread.sleep(20); }
            suffix = "-Sortiert";
            save(m);
            suffix = "";
            MusicActivity.tab = 0;
        }
        Sorter.undo(app);
        until(() -> !Sorter.busy());
        idle();
        assertEquals("[Music/AC DC - Hells Bells.mp3]", p.items.toString());
        assertEquals("acdcVEVO", Playlists.get().tracks(p).get(0).artist);
        assertFalse(dir.exists());
        assertFalse(Sorter.canUndo(app));
        // Neue Lieder von selbst
        Sorter.prefs(app).edit().putBoolean("auto", true).putBoolean("online", false).putLong("since", 0).commit();
        WebServer.get().stop();
        idle();
        Sorter.auto(app);
        until(() -> !Sorter.busy());
        assertEquals(4, dir.list().length);
        Player.get().pause();
    }

    private static final boolean LIVE = System.getenv("LIVE") != null;

    private static void put(String dir, String name, int size) throws Exception {
        Library.get().store(dir, name, new java.io.ByteArrayInputStream(new byte[size]), size, x -> { });
    }

    private void scanned() throws Exception {
        Library.get().scan();
        until(() -> {
            for (Library.Track t : Library.get().list(false)) if (!t.meta) return false;
            return true;
        });
    }

    @Test
    public void alarmTimes() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(2026, java.util.Calendar.DECEMBER, 25, 8, 0, 0); // Freitag
        c.set(java.util.Calendar.MILLISECOND, 0);
        long now = c.getTimeInMillis();
        assertEquals(now + 3600000, Alarm.next(now, 9 * 60, 0));
        assertEquals(now + 23 * 3600000L, Alarm.next(now, 7 * 60, 0));
        assertEquals(now + 24 * 3600000L, Alarm.next(now, 8 * 60, 0)); // genau jetzt: erst morgen
        assertEquals(now + 71 * 3600000L, Alarm.next(now, 7 * 60, 1)); // Montag
        assertEquals(now + 3600000, Alarm.next(now, 9 * 60, 1 << 4));
        assertEquals(now + 6 * 86400000L + 23 * 3600000L, Alarm.next(now, 7 * 60, 1 << 4));
    }

    @Test
    public void alarmRings() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(200000, 0));
        put("", "Morgenlied.mp3", 700);
        scanned();
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true);
        Alarm.prefs(app).edit().putBoolean("on", true).putInt("time", 6 * 60 + 30).putInt("volume", 60).commit();
        long at = Alarm.schedule(app);
        assertTrue(at > System.currentTimeMillis());
        android.app.AlarmManager am = (android.app.AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        assertEquals(at, am.getNextAlarmClock().getTriggerTime());
        shot(AlarmActivity.class);
        Player.get().setVolume(3);
        new Alarm().onReceive(app, new android.content.Intent("de.pocketmusic.app.RING"));
        idle();
        assertTrue(Player.get().isPlaying());
        assertFalse(Alarm.on(app)); // war einmalig
        for (int i = 0; i < 41; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertEquals(Math.round(Player.get().volumeMax() * 0.6f), Player.get().volume());
        RingActivity r = build(RingActivity.class).setup().get();
        save(r);
        Alarm.snooze(app);
        idle();
        assertTrue(r.isFinishing());
        assertFalse(Player.get().isPlaying());
        assertEquals(3, Player.get().volume());
        long left = am.getNextAlarmClock().getTriggerTime() - System.currentTimeMillis();
        assertTrue("" + left, left > 9 * 60000 && left <= 10 * 60000);
        Alarm.prefs(app).edit().clear().commit();
        assertEquals(0, Alarm.schedule(app));
        assertNull(am.getNextAlarmClock());
    }

    @Test
    public void backupAndRestore() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        put("", "Eins.mp3", 500);
        put("Alt", "Zwei.mp3", 600);
        scanned();
        Library lib = Library.get();
        Library.Track one = lib.byRel("Music/Eins.mp3"), two = lib.byRel("Music/Alt/Zwei.mp3");
        Playlists.Playlist p = Playlists.get().create("Reise");
        Playlists.get().add(p, two.rel);
        Playlists.get().toggleFavorite(one.rel);
        lib.edit(two, "Zweites Lied", "Band", "Platte", "Rock", 4);
        Covers.store(two, Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888));
        Stats.played(two.rel);
        Radio.get().add(new Library.Track("http://sender/x", "Sender", "", 0, true));
        Podcasts.get().add(new Podcasts.Podcast("http://feed/x", "Sendung"));
        Theme.setStyle(app, "Magazin");
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        Backup.write(app, b);
        assertFalse(new String(b.toByteArray(), "ISO-8859-1").contains(WebServer.get().pin()));

        // „Neues Handy“: alles weg, das zweite Lied liegt in einem anderen Ordner
        java.util.Map<Library.Track, String> m = new java.util.HashMap<>();
        m.put(two, "Neu");
        assertEquals(1, lib.move(m).size());
        for (String n : new String[]{"edits", "stats", "settings"}) app.getSharedPreferences(n, Context.MODE_PRIVATE).edit().clear().commit();
        Edits.cover(lib.byRel("Music/Neu/Zwei.mp3")).delete();
        Playlists.get().delete(p);
        Playlists.get().toggleFavorite(one.rel);
        Radio.get().remove(Radio.get().find("http://sender/x"));
        Podcasts.get().remove(Podcasts.get().find("http://feed/x"));

        try {
            Backup.read(app, new java.io.ByteArrayInputStream(new byte[]{1, 2, 3}));
            throw new AssertionError("kaputte Datei angenommen");
        } catch (java.io.IOException expected) {
            assertNull(Playlists.get().find("Reise"));
        }
        Backup.read(app, new java.io.ByteArrayInputStream(b.toByteArray()));
        idle();
        Library.Track now = lib.byRel("Music/Neu/Zwei.mp3");
        assertEquals("Zweites Lied", now.display());
        assertEquals("Rock", now.genre);
        assertEquals("[Music/Neu/Zwei.mp3]", Playlists.get().find("Reise").items.toString());
        assertTrue(Playlists.get().isFavorite(one.rel));
        assertEquals(1, Stats.count(now.rel));
        assertEquals(1, Stats.count(Stats.year(), now.rel));
        assertTrue(Edits.cover(now).exists());
        assertEquals("Sender", Radio.get().find("http://sender/x").name);
        assertEquals("Sendung", Podcasts.get().find("http://feed/x").title);
        assertEquals("Magazin", Theme.style(app));
        Theme.setStyle(app, "Standard");
    }

    @Test
    public void cleansUpDuplicates() throws Exception {
        put("", "Queen - Innuendo.mp3", 900);
        put("Alt", "Queen - Innuendo (Official Video).mp3", 5000);
        put("", "Queen - Bijou.mp3", 800);
        scanned();
        Library lib = Library.get();
        java.util.List<java.util.List<Library.Track>> d = CleanActivity.duplicates(lib.songs());
        assertEquals(1, d.size());
        assertEquals(5000, d.get(0).get(0).size); // die bessere Fassung bleibt
        Playlists.Playlist p = Playlists.get().create("Q");
        Playlists.get().add(p, "Music/Queen - Innuendo.mp3");
        CleanActivity a = build(CleanActivity.class).setup().get();
        save(a);
        button(a.getWindow().getDecorView(), "löschen, macht").performClick();
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        until(() -> lib.songs().size() == 2);
        idle();
        assertEquals("[Music/Alt/Queen - Innuendo (Official Video).mp3]", p.items.toString());
    }

    private static View button(View v, String text) {
        if (v instanceof android.widget.Button && ((android.widget.Button) v).getText().toString().contains(text)) return v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
            View x = button(((android.view.ViewGroup) v).getChildAt(i), text);
            if (x != null) return x;
        }
        return null;
    }

    @Test
    public void recapSimilarAndForgotten() throws Exception {
        String[][] l = {{"Sonne", "Rammstein", "Metal"}, {"Engel", "Rammstein", "Metal"}, {"Sonate", "Beethoven", "Klassik"}, {"Fade", "Metallica", "metal"}, {"Hells Bells", "AC/DC", "Rock"}, {"TNT", "AC/DC", "Rock"}};
        for (String[] x : l) put("", x[0] + ".mp3", 500 + x[0].length());
        scanned();
        Library lib = Library.get();
        for (int i = 0; i < l.length; i++) {
            Library.Track t = lib.byRel("Music/" + l[i][0] + ".mp3");
            lib.edit(t, l[i][0], l[i][1], "", l[i][2], 0);
            t.dur = 240;
            for (int k = 0; k < 7 - i; k++) Stats.played(t.rel);
        }
        java.util.List<Library.Track> s = Lists.similar(lib.byRel("Music/Sonne.mp3"), new Random(1));
        assertEquals("Sonne", s.get(0).display());
        assertEquals(3, s.size()); // Engel und Fade, nicht Beethoven
        assertEquals("Engel", s.get(1).display().equals("Engel") ? "Engel" : s.get(2).display());
        assertTrue(Lists.tracks("auto:mix").size() >= 5);
        assertEquals(Lists.tracks("auto:mix"), Lists.tracks("auto:mix"));
        assertTrue(Lists.tracks("auto:forgotten").isEmpty());
        Stats.move("Music/Sonate.mp3", "Music/Sonate2.mp3");
        assertEquals(5, Stats.count(Stats.year(), "Music/Sonate2.mp3"));
        Stats.move("Music/Sonate2.mp3", "Music/Sonate.mp3");
        RuntimeEnvironment.getApplication().getSharedPreferences("stats", Context.MODE_PRIVATE).edit().putLong("t:Music/Sonate.mp3", 1000).commit();
        assertEquals("Sonate", Lists.tracks("auto:forgotten").get(0).display());
        int y = Stats.year();
        assertEquals("[Rammstein, AC/DC, Beethoven, Metallica]", RecapActivity.artists(RecapActivity.songs(y), y).toString());
        assertEquals(27 * 4, RecapActivity.minutes(RecapActivity.songs(y), y));
        RecapActivity a = build(RecapActivity.class).setup().get();
        save(a);
        button(a.getWindow().getDecorView(), "Teilen").performClick();
        android.content.Intent i = Shadows.shadowOf(a).getNextStartedActivity();
        assertTrue(i != null);
        android.net.Uri u = ((android.content.Intent) i.getParcelableExtra(android.content.Intent.EXTRA_INTENT)).getParcelableExtra(android.content.Intent.EXTRA_STREAM);
        assertEquals("image/png", new Share().getType(u));
        shot(MainActivity.class);
        shot(SettingsActivity.class);
    }

    @Test
    public void dragsRows() throws Exception {
        for (String n : new String[]{"A", "B", "C", "D"}) put("", n + ".mp3", 500 + n.charAt(0));
        scanned();
        Player.get().playList(Library.get().songs(), 0);
        Player.get().pause();
        QueueActivity q = build(QueueActivity.class).setup().get();
        drag(find(q.getWindow().getDecorView()), 0, 2);
        assertEquals("BCAD", queue());
        assertEquals("A.mp3", Player.get().current().name);
        save(q);
        Playlists.Playlist p = Playlists.get().create("Zug");
        for (Library.Track t : Library.get().songs()) Playlists.get().add(p, t.rel);
        p.items.add(1, "Music/fehlt.mp3"); // Karte gerade entfernt
        PlaylistActivity a = build(PlaylistActivity.class, new android.content.Intent().putExtra("name", "Zug")).setup().get();
        drag(find(a.getWindow().getDecorView()), 1, 0);
        assertEquals("[Music/B.mp3, Music/A.mp3, Music/fehlt.mp3, Music/C.mp3, Music/D.mp3]", p.items.toString());
        suffix = "-Griff";
        save(a);
        suffix = "";
    }

    private static void drag(android.widget.ListView l, int from, int to) {
        idle();
        int h = l.getHeaderViewsCount();
        float x = l.getWidth() - 20;
        View a = l.getChildAt(from + h), b = l.getChildAt(to + h);
        float y = a.getTop() + a.getHeight() / 2f, end = b.getTop() + b.getHeight() / 2f;
        long t = android.os.SystemClock.uptimeMillis();
        l.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0));
        for (int i = 1; i <= 10; i++) l.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + i * 16, android.view.MotionEvent.ACTION_MOVE, x, y + (end - y) * i / 10, 0));
        l.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 200, android.view.MotionEvent.ACTION_UP, x, end, 0));
        idle();
    }

    @Test
    public void recordsRadio() throws Exception {
        java.net.ServerSocket h = new java.net.ServerSocket(18098);
        client.submit((Callable<Void>) () -> {
            while (true) try (Socket x = h.accept()) {
                java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(x.getInputStream()));
                String line = in.readLine();
                while (!in.readLine().isEmpty()) ;
                boolean ok = line.contains("/ok");
                x.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: " + (ok ? "audio/mpeg" : "application/vnd.apple.mpegurl") + "\r\nConnection: close\r\n\r\n").getBytes());
                for (int i = 0; ok && i < 5000; i++) {
                    x.getOutputStream().write(new byte[1000]);
                    Thread.sleep(5);
                }
            } catch (java.io.IOException e) {
                if (h.isClosed()) return null;
            }
        });
        Recorder r = Recorder.get();
        r.toggle(new Library.Track("http://127.0.0.1:18098/hls", "HLS", "", 0, true));
        until(() -> r.station() == null);
        assertEquals(0, Library.get().count(false));
        Library.Track t = new Library.Track("http://127.0.0.1:18098/ok", "SRF 3", "", 0, true);
        r.toggle(t);
        until(() -> r.seconds() >= 1);
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(-1, 0));
        Player.get().playList(java.util.Collections.singletonList(t), 0);
        idle();
        suffix = "-Aufnahme";
        shot(NowPlayingActivity.class);
        suffix = "";
        r.toggle(t);
        until(() -> r.station() == null);
        idle();
        Library.Track f = Lists.tracks("folder:" + Recorder.DIR).get(0);
        assertTrue("" + f.size, f.size > 20000);
        assertTrue(f.name, f.name.matches("SRF 3 20\\d\\d-\\d\\d-\\d\\d \\d\\d-\\d\\d\\.mp3"));
        assertTrue(f.display(), f.display().startsWith("SRF 3, "));
        assertTrue(Sorter.plan(Library.get().songs()).isEmpty());
        Player.get().pause();
        h.close();
    }

    /** Folgen: Springen, „gehört“ und Löschen danach */
    @Test
    public void podcastKeysAndHeard() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider(d -> new org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(60000, 0));
        put(Podcasts.DIR, "Folge 1.mp3", 700);
        put(Podcasts.DIR, "Folge 2.mp3", 800);
        scanned();
        java.util.List<Library.Track> l = Library.get().list(false);
        Podcasts.loaded(app, "http://x/1.mp3?a=1", l.get(0).rel);
        Podcasts.setDeleteHeard(app, true);
        Player p = Player.get();
        p.playList(l, 0);
        idle();
        p.skip(15);
        p.skip(15);
        idle();
        assertTrue("" + p.pos(), p.pos() >= 29 && p.pos() <= 31);
        suffix = "-Podcast";
        shot(NowPlayingActivity.class);
        suffix = "";
        p.skip(-15);
        idle();
        assertTrue("" + p.pos(), p.pos() >= 14 && p.pos() <= 16);
        p.skip(-15);
        p.skip(-15);
        idle();
        assertEquals(0, p.pos());
        Library.Track web = new Library.Track("http://x/1.mp3?b=2", "Folge 1", "", 0, false);
        assertFalse(Podcasts.heard(app, web));
        for (int i = 0; i < 62; i++) Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertEquals("Folge 2.mp3", p.current().name);
        assertTrue(Podcasts.heard(app, web)); // dieselbe Folge aus dem Internet
        until(() -> !l.get(0).file.exists());
        assertTrue(l.get(1).file.exists());
        Podcasts.setDeleteHeard(app, false);
        p.pause();
    }

    @Test
    public void loudness() {
        Loudness.Meter quiet = new Loudness.Meter(), loud = new Loudness.Meter();
        short[] a = new short[16384 * 4], b = new short[16384 * 4];
        for (int i = 0; i < a.length; i++) {
            a[i] = (short) (Math.sin(i / 20.0) * 3277); // -23 dB
            b[i] = i > 16384 * 3 ? 0 : (short) (Math.sin(i / 20.0) * 32767 * 0.9); // -4 dB, am Ende still
        }
        quiet.add(java.nio.ShortBuffer.wrap(a));
        loud.add(java.nio.ShortBuffer.wrap(b));
        assertEquals(-23, quiet.db(), 0.2);
        assertEquals(-3.9, loud.db(), 0.3);
        assertEquals(1, Loudness.factor(quiet.db()), 0);
        assertEquals(0.25, Loudness.factor(loud.db()), 0.03);
        assertEquals(1, Loudness.factor(0f), 0);
    }

    private static void until(Callable<Boolean> c) throws Exception {
        for (int i = 0; i < 1500 && !c.call(); i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20));
            Thread.sleep(5);
        }
        assertTrue(c.call());
    }

    private String suffix = "";

    private void shot(Class<? extends Activity> c) throws Exception { save(build(c).setup().get()); }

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
