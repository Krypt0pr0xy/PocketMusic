package de.pocketmusic.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import de.pocketmusic.app.Library.Track;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Musikwiedergabe mit Warteschlange. Nur im Hauptthread benutzen. */
@SuppressWarnings("deprecation") // AudioFocusRequest gibt es erst ab API 26
final class Player implements MediaPlayer.OnPreparedListener, MediaPlayer.OnCompletionListener,
        MediaPlayer.OnErrorListener, AudioManager.OnAudioFocusChangeListener {

    interface Listener { void onPlayerChanged(); }

    /** Der offene Videobildschirm; solange es ihn gibt, gelten Steuerbefehle für das Video. */
    interface VideoTarget {
        Track videoTrack();
        boolean videoPlaying();
        int videoPos();
        int videoDur();
        void videoToggle();
        void videoSeek(int sec);
        void videoClose();
    }

    private static Player instance;

    private final Context ctx;
    private final AudioManager am;
    private final SharedPreferences prefs, queue;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** base = Reihenfolge der Liste, order = Reihenfolge der Wiedergabe */
    private final List<Track> base = new ArrayList<>(), order = new ArrayList<>();
    /** Wiederholen: aus, alle, einen */
    static final int OFF = 0, ALL = 1, ONE = 2;
    /** Ab dieser Länge (Hörbuch, Podcast, Mix) wird die Stelle gemerkt */
    private static final int LONG_SEC = 15 * 60;
    private int index = -1, startMs, failures, repeat;
    private boolean shuffle, counted;
    MediaPlayer mp;
    /** Vorbereiteter nächster Titel für einen Wechsel ohne Pause; linked = Android wechselt selbst */
    private MediaPlayer nextMp;
    /** Läuft beim Überblenden noch leiser werdend mit */
    MediaPlayer fading;
    private Track nextOf;
    private boolean nextReady, linked;
    private long fadeStart;
    private float duck = 1, speed = 1, applied = 1;
    /** Faktor für gleiche Lautstärke */
    private float gain = 1, fadingGain = 1;
    private long skipAt = -9999;
    private int skipTo;
    /** Auswahl für das Überblenden in Sekunden, 0 = aus */
    static final int[] FADES = {0, 3, 6, 10};
    private int crossfade;
    /** Einschlaf-Timer: Zeitpunkt oder Ende des Titels */
    private long sleepAt;
    private boolean sleepAtEnd;
    private Bitmap art;
    private Track artOf;
    private String metaKey;
    private final WifiManager.WifiLock wifi;
    private boolean prepared, playing, hasFocus, resumeOnGain;
    private VideoTarget video;
    private MediaSession session;
    /** Zählt hoch, damit eine späte Antwort nicht den falschen Titel startet */
    private int resolving;
    private final Runnable autosave = new Runnable() {
        @Override
        public void run() {
            if (!playing) return;
            savePosition();
            count();
            if (sounding()) Stats.heard(5);
            Ui.MAIN.postDelayed(this, 5000);
        }
    };
    private final Runnable sleep = () -> {
        sleepAt = 0;
        pauseAny();
        changed();
    };
    private static final int AHEAD_MS = 30000;
    private final Runnable sync = this::syncNext;
    private final Runnable fader = new Runnable() {
        @Override
        public void run() {
            if (fading != null) {
                float f = (SystemClock.elapsedRealtime() - fadeStart) / (crossfade * 1000f);
                if (f >= 1) {
                    endFade();
                } else {
                    // Sinus statt gerader Linie: zusammen bleibt es gleich laut, ohne Loch in der Mitte
                    Effects.volume(fading, (float) Math.cos(f * Math.PI / 2) * duck * fadingGain);
                    Effects.volume(mp, (float) Math.sin(f * Math.PI / 2) * duck * gain);
                }
                Ui.MAIN.postDelayed(this, 60);
                return;
            }
            if (!playing || !prepared || crossfade == 0) return;
            long left = (long) ((mp.getDuration() - mp.getCurrentPosition()) / speed) - crossfade * 1000L;
            if (left <= 0 && nextReady && peek() != null && blends()) takeOver(true);
            Ui.MAIN.postDelayed(this, Math.max(60, Math.min(left, 1000)));
        }
    };

    static Player get() { return instance; }

    static void init(Context c) {
        instance = new Player(c.getApplicationContext());
        instance.restore();
    }

    private Player(Context c) {
        ctx = c;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        prefs = c.getSharedPreferences("player", Context.MODE_PRIVATE);
        queue = c.getSharedPreferences("queue", Context.MODE_PRIVATE);
        wifi = ((WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketMusic:stream");
        wifi.setReferenceCounted(false);
        createSession();
    }

    // ---- Zustand

    Track current() { return index >= 0 && index < order.size() ? order.get(index) : null; }
    boolean isPlaying() { return playing; }
    /** Kurz unterbrochen, z. B. durch einen Anruf; danach geht es von selbst weiter */
    boolean interrupted() { return resumeOnGain; }
    boolean shuffle() { return shuffle; }
    int repeat() { return repeat; }
    float speed() { return speed; }
    int crossfade() { return crossfade; }
    List<Track> queue() { return new ArrayList<>(order); }
    int index() { return index; }
    Bitmap art() { return current() != null && current().equals(artOf) ? art : null; }
    boolean sleepAtEnd() { return sleepAtEnd; }
    /** Minuten bis zum Einschlafen, 0 = aus */
    int sleepLeft() { return sleepAt == 0 ? 0 : (int) Math.max(1, (sleepAt - SystemClock.elapsedRealtime() + 59999) / 60000); }
    int volume() { return am.getStreamVolume(AudioManager.STREAM_MUSIC); }
    int volumeMax() { return am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); }
    VideoTarget video() { return video; }
    int posMs() { return prepared ? mp.getCurrentPosition() : startMs; }
    int pos() { return posMs() / 1000; }

    int dur() {
        Track t = current();
        if (t != null && t.live) return 0;
        if (prepared) return Math.max(0, mp.getDuration() / 1000);
        return t == null ? 0 : t.dur;
    }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    /** Podcast, Hörbuch oder langer Mix: Springen ist dort wichtiger als Zufall und Wiederholen. */
    static boolean talk(Track t) { return t != null && !t.live && !t.song && (t.url != null || Library.isPodcast(t) || t.dur >= LONG_SEC); }

    /** Springt um Sekunden vor oder zurück. */
    void skip(int sec) {
        if (video != null || dur() <= 0) return;
        long now = SystemClock.elapsedRealtime();
        int from = now - skipAt < 1500 ? skipTo : pos(); // mehrmals schnell getippt: der Abspieler ist noch nicht so weit
        skipAt = now;
        seek(skipTo = Math.max(0, Math.min(from + sec, dur() - 1)));
    }

    static boolean canFavor(Track t) { return t != null && (t.url == null || t.live || t.song); }

    /** Lied in den Favoriten oder Sender bei den Lieblingssendern */
    static boolean isFavorite(Track t) { return t != null && (t.song ? Discover.liked(t) : t.live ? Radio.get().find(t.url) != null : Playlists.get().isFavorite(t.rel)); }

    void toggleFavorite(Track t) {
        if (!canFavor(t)) return;
        if (t.song) Discover.toggle(t);
        else if (!t.live) Playlists.get().toggleFavorite(t.rel);
        else if (isFavorite(t)) Radio.get().remove(t);
        else Radio.get().add(t);
        changed();
    }

    /** Lautstärke gemessen oder Ausgleich umgeschaltet */
    void loudnessChanged() {
        gain = Loudness.factor(current());
        if (mp != null && fading == null) Effects.volume(mp, duck * gain);
        if (nextMp != null) Effects.volume(nextMp, duck * Loudness.factor(nextOf));
        measure();
    }

    private void measure() {
        for (int i = Math.max(0, index); i < Math.min(order.size(), index + 4); i++) Loudness.prepare(order.get(i));
    }

    private void changed() {
        if (playing) measure();
        syncNext();
        loadArt();
        Track t = current();
        if (playing && t != null && t.url != null) wifi.acquire();
        else if (wifi.isHeld()) wifi.release();
        updateSession();
        for (Listener l : listeners) l.onPlayerChanged();
        PlayerService.sync(ctx);
        Widget.update(ctx);
    }

    // ---- Steuerung

    void playList(List<Track> list, int start) {
        if (start < 0 || start >= list.size()) return;
        closeVideo();
        savePosition();
        Track first = list.get(start);
        base.clear();
        base.addAll(list);
        reorder(first);
        failures = 0;
        if (!requestFocus()) {
            playing = false;
            release();
            startMs = 0;
            saveQueue();
            changed();
            return;
        }
        playing = true;
        load(0);
        saveQueue();
    }

    /** Baut die Wiedergabereihenfolge neu auf; „first“ bleibt der aktuelle Titel. */
    private void reorder(Track first) {
        order.clear();
        order.addAll(base);
        if (shuffle) {
            Collections.shuffle(order);
            if (first != null && order.remove(first)) order.add(0, first);
        }
        index = first == null ? -1 : order.indexOf(first);
    }

    void toggle() {
        if (video != null) video.videoToggle();
        else if (playing) pause();
        else play();
    }

    void playAny() {
        if (video == null) play();
        else if (!video.videoPlaying()) video.videoToggle();
    }

    void pauseAny() {
        if (video != null && video.videoPlaying()) video.videoToggle();
        if (playing) pause();
    }

    private void play() {
        if (current() == null) {
            List<Track> all = Library.get().songs();
            if (all.isEmpty()) Ui.toast(ctx, "Noch keine Musik vorhanden.");
            else playList(all, shuffle ? (int) (Math.random() * all.size()) : 0);
            return;
        }
        if (playing) return;
        if (!requestFocus()) return;
        playing = true;
        failures = 0;
        if (prepared) startPlayer();
        else if (mp == null) load(startMs); // sonst startet onPrepared
        changed();
    }

    void pause() {
        resumeOnGain = false;
        playing = false;
        endFade();
        if (prepared && mp.isPlaying()) mp.pause();
        savePosition();
        if (current() != null && current().live) release(); // Sender beim Fortsetzen neu verbinden
        changed();
    }

    void next() {
        if (video != null || order.isEmpty()) return;
        failures = 0;
        savePosition();
        if (dur() > 0 && pos() >= dur() * 0.95) finished(current());
        index = (index + 1) % order.size();
        load(0);
        savePosition();
    }

    void prev() {
        if (video != null || order.isEmpty()) return;
        failures = 0;
        if (pos() > 3) {
            seek(0);
            return;
        }
        savePosition();
        index = (index - 1 + order.size()) % order.size();
        load(0);
        savePosition();
    }

    void seek(int sec) {
        if (video != null) {
            video.videoSeek(sec);
            return;
        }
        if (current() == null || current().live) return;
        endFade();
        int ms = Math.max(0, Math.min(sec, Math.max(0, dur()))) * 1000;
        if (prepared) mp.seekTo(ms);
        startMs = ms;
        savePosition();
        changed();
    }

    void toggleShuffle() {
        shuffle = !shuffle;
        reorder(current());
        saveQueue();
        changed();
    }

    void toggleRepeat() {
        repeat = (repeat + 1) % 3;
        savePosition();
        changed();
    }

    /** API 23: Geschwindigkeit ohne Änderung der Tonhöhe */
    static boolean canSpeed() { return Build.VERSION.SDK_INT >= 23; }

    void setSpeed(float s) {
        speed = s;
        prefs.edit().putFloat("speed", s).apply();
        if (prepared && mp.isPlaying()) applySpeed();
        changed();
    }

    private void applySpeed() {
        if (!canSpeed() || current() == null) return;
        float s = current().live ? 1 : speed;
        if (s == applied) return;
        try {
            mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(s));
            applied = s;
        } catch (RuntimeException e) {
            Log.w("PocketMusic", "Geschwindigkeit nicht möglich", e);
        }
    }

    /** Gesprochenes und sehr kurze Stücke nicht überblenden; beim gemeinsamen Hören wechseln alle Handys auf einen Schlag. */
    private boolean blends() {
        return crossfade > 0 && !talk(current()) && !talk(nextOf) && !Party.get().active()
                && Math.min(mp.getDuration(), nextMp.getDuration()) > crossfade * 3000;
    }

    /** Sekunden, 0 = nahtlos ohne Überblenden */
    void setCrossfade(int sec) {
        endFade();
        crossfade = sec;
        prefs.edit().putInt("crossfade", sec).apply();
        dropNext();
        changed();
        startFader();
    }

    /** minutes: 0 = aus, -1 = am Ende des Titels */
    void setSleep(int minutes) {
        Ui.MAIN.removeCallbacks(sleep);
        sleepAtEnd = minutes < 0;
        sleepAt = minutes > 0 ? SystemClock.elapsedRealtime() + minutes * 60000L : 0;
        if (minutes > 0) Ui.MAIN.postDelayed(sleep, minutes * 60000L);
        changed();
    }

    // ---- Warteschlange

    /** next: direkt nach dem laufenden Titel, sonst ans Ende. Schon vorhandene Titel werden verschoben. */
    void enqueue(List<Track> list, boolean next) {
        Track cur = current();
        if (cur == null) {
            playList(list, 0);
            return;
        }
        List<Track> l = new ArrayList<>(list);
        l.remove(cur);
        base.removeAll(l);
        order.removeAll(l);
        index = order.indexOf(cur);
        order.addAll(next ? index + 1 : order.size(), l);
        base.addAll(next ? base.indexOf(cur) + 1 : base.size(), l);
        saveQueue();
        changed();
    }

    /** Wunsch eines Gastes: nach dem laufenden Titel und den schon wartenden Wünschen. false = steht schon an */
    boolean wish(Track t, java.util.Set<String> wishes) {
        Track cur = current();
        if (cur == null) {
            playList(Collections.singletonList(t), 0);
            return true;
        }
        if (t.equals(cur)) return false;
        for (int i = index + 1; i < order.size() && wishes.contains(order.get(i).id); i++) if (t.equals(order.get(i))) return false;
        base.remove(t);
        order.remove(t);
        index = order.indexOf(cur);
        int at = index + 1;
        while (at < order.size() && wishes.contains(order.get(at).id)) at++;
        base.add(base.indexOf(order.get(at - 1)) + 1, t);
        order.add(at, t);
        saveQueue();
        changed();
        return true;
    }

    /** Spielt ab einer bestimmten Stelle */
    void playAt(List<Track> list, int i, int ms) {
        playList(list, i);
        if (current() == null) return;
        if (prepared) mp.seekTo(ms);
        startMs = ms;
        savePosition();
    }

    /** Neue Reihenfolge für alles nach dem laufenden Titel */
    void arrange(List<Track> next) {
        if (index < 0 || order.subList(index + 1, order.size()).equals(next)) return;
        List<Track> l = new ArrayList<>(order.subList(0, index + 1));
        l.addAll(next);
        order.clear();
        order.addAll(l);
        if (!shuffle) {
            base.clear();
            base.addAll(order);
        }
        saveQueue();
        changed();
    }

    /** Ersetzt die Warteschlange hinter dem laufenden Titel. */
    void follow(List<Track> next) {
        Track cur = current();
        if (cur == null) return;
        base.clear();
        base.add(cur);
        base.addAll(next);
        order.clear();
        order.addAll(base);
        index = 0;
        saveQueue();
        changed();
    }

    /** Lautsprecher-Rolle beim gemeinsamen Hören geändert */
    void roleChanged() {
        if (mp != null && fading == null) Effects.volume(mp, duck * gain);
    }

    /** Ist wirklich etwas zu hören, also nicht nur am Laden? */
    boolean sounding() { return playing && prepared && video == null; }

    void jump(int i) {
        if (i < 0 || i >= order.size() || !requestFocus()) return;
        closeVideo();
        savePosition();
        failures = 0;
        index = i;
        playing = true;
        load(0);
        savePosition();
    }

    void move(int from, int to) {
        if (from < 0 || to < 0 || from >= order.size() || to >= order.size()) return;
        Track cur = current();
        order.add(to, order.remove(from));
        if (!shuffle) {
            base.clear();
            base.addAll(order);
        }
        index = order.indexOf(cur);
        saveQueue();
        changed();
    }

    void setVolume(int v) {
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(0, Math.min(v, volumeMax())), 0);
    }

    /** Muss vor dem Löschen der Datei aufgerufen werden. */
    void removed(Track t) {
        if (video != null && t.equals(video.videoTrack())) closeVideo();
        Track cur = current();
        boolean was = t.equals(cur);
        if (was) {
            playing = false;
            release();
            startMs = 0;
        }
        base.remove(t);
        order.remove(t);
        if (was) index = order.isEmpty() ? -1 : Math.min(index, order.size() - 1);
        else index = cur == null ? -1 : order.indexOf(cur);
        saveQueue();
        changed();
    }

    /** Dateien liegen jetzt woanders; was läuft, spielt ungestört weiter. */
    void moved(java.util.Map<String, Track> to) {
        boolean any = false;
        for (List<Track> l : java.util.Arrays.asList(base, order)) {
            for (int i = 0; i < l.size(); i++) {
                Track t = to.get(l.get(i).rel);
                if (t == null) continue;
                l.set(i, t);
                any = true;
            }
        }
        if (!any) return;
        dropNext();
        artOf = null;
        saveQueue();
        changed();
    }

    // ---- Video

    void setVideo(VideoTarget v) {
        if (playing) pause();
        video = v;
        changed();
    }

    /** VideoView holt sich den Audiofokus selbst; hier zurückholen, damit Unterbrechungen ankommen. */
    void videoStarted() {
        hasFocus = false;
        requestFocus();
        changed();
    }

    void videoChanged() { changed(); }

    void clearVideo(VideoTarget v) {
        if (video != v) return;
        video = null;
        changed();
    }

    private void closeVideo() {
        VideoTarget v = video;
        video = null;
        if (v != null) v.videoClose();
    }

    // ---- MediaPlayer

    private void load(int ms) {
        Track t = current();
        resolving++;
        endFade();
        dropNext();
        prepared = false;
        counted = false;
        gain = Loudness.factor(t);
        startMs = ms == 0 && t != null ? remembered(t) : ms;
        if (t == null) return;
        if (!playing) { // pausiert: erst beim Abspielen laden
            release();
            changed();
            return;
        }
        if (mp == null) mp = create();
        else mp.reset();
        applied = 1;
        if (t.url != null && t.stream == null && Srf.match(t.url)) resolve(mp, t);
        else try {
            open(mp, t);
        } catch (IOException | RuntimeException e) {
            // verzögert, damit eine Liste voller defekter Dateien keinen Rekursionsstapel aufbaut
            final MediaPlayer failed = mp;
            Ui.MAIN.post(() -> {
                if (failed == mp && !prepared) failed();
            });
        }
        changed();
    }

    /** Folgen von SRF nennen nur eine Seite: erst die Adresse der Datei holen, dann abspielen. */
    private void resolve(final MediaPlayer m, final Track t) {
        final int mine = ++resolving;
        new Thread(() -> {
            String url = null;
            try {
                Track found = Srf.find(t.url);
                if (found != null) url = found.url;
            } catch (IOException | RuntimeException e) {
                Log.w("PocketMusic", "Folge nicht erreichbar", e);
            }
            t.stream = url;
            Ui.MAIN.post(() -> {
                if (mine != resolving || m != mp || prepared || !t.equals(current())) return; // inzwischen läuft etwas anderes
                try {
                    if (t.stream == null) failed();
                    else open(m, t);
                } catch (IOException | RuntimeException e) {
                    failed();
                }
            });
        }, "resolve").start();
    }

    private MediaPlayer create() {
        MediaPlayer m = new MediaPlayer();
        m.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK);
        m.setOnPreparedListener(this);
        m.setOnCompletionListener(this);
        m.setOnErrorListener(this);
        return m;
    }

    private static void open(MediaPlayer m, Track t) throws IOException {
        if (Effects.session() > 0) m.setAudioSessionId(Effects.session());
        m.setAudioStreamType(AudioManager.STREAM_MUSIC);
        m.setDataSource(t.stream != null ? t.stream : t.url != null ? t.url : t.file.getAbsolutePath());
        m.prepareAsync();
    }

    /** Was nach dem laufenden Titel von selbst kommt */
    Track peek() {
        if (!playing || sleepAtEnd || repeat == ONE || current() == null) return null;
        if (index + 1 < order.size()) return order.get(index + 1);
        return repeat == ALL && order.size() > 1 ? order.get(0) : null;
    }

    private static boolean stream(Track t) { return t.url != null && !t.song; }

    /** Hält den vorbereiteten Titel passend zur Warteschlange. */
    private void syncNext() {
        Track n = prepared && video == null ? peek() : null;
        if (n != null && (stream(n) || stream(current()))) n = null;
        Ui.MAIN.removeCallbacks(sync);
        if (n != null && n.song && !playing) { // in der Pause bliebe die Verbindung nicht offen
            dropNext();
            return;
        }
        if (n == null ? nextOf == null : n.equals(nextOf)) return;
        if (n != null && n.song) { // erst kurz vorher verbinden, sonst bricht die Leitung beim Warten ab
            long left = (long) ((mp.getDuration() - mp.getCurrentPosition()) / speed) - AHEAD_MS;
            if (left > 0) {
                dropNext();
                Ui.MAIN.postDelayed(sync, left + 200);
                return;
            }
        }
        dropNext();
        if (n == null) return;
        nextOf = n;
        nextMp = create();
        try {
            open(nextMp, n);
        } catch (IOException | RuntimeException e) { // der normale Wechsel meldet den Fehler
            nextMp.release();
            nextMp = null;
        }
    }

    private void dropNext() {
        if (linked && mp != null) {
            try {
                mp.setNextMediaPlayer(null);
            } catch (RuntimeException ignored) {
                // wird ohnehin neu geladen
            }
        }
        if (nextMp != null) nextMp.release();
        nextMp = null;
        nextOf = null;
        nextReady = linked = false;
    }

    /** Der vorbereitete Titel übernimmt, beim Überblenden läuft der alte leiser weiter. */
    private void takeOver(boolean fade) {
        MediaPlayer old = mp;
        finished(current());
        index = order.indexOf(nextOf);
        mp = nextMp;
        nextMp = null;
        nextOf = null;
        nextReady = linked = false;
        prepared = true;
        counted = false;
        startMs = 0;
        failures = 0;
        if (fade) {
            fading = old;
            fadingGain = gain;
            fadeStart = SystemClock.elapsedRealtime();
            Effects.volume(mp, 0);
        } else {
            old.release();
        }
        applied = 1;
        gain = Loudness.factor(current());
        if (!fade) Effects.volume(mp, duck * gain);
        startPlayer();
        savePosition();
        changed();
    }

    private void endFade() {
        if (fading == null) return;
        fading.release();
        fading = null;
        if (mp != null) Effects.volume(mp, duck * gain);
    }

    private void startFader() {
        Ui.MAIN.removeCallbacks(fader);
        if (crossfade > 0) Ui.MAIN.post(fader);
    }

    /** Zu Ende gehört: beginnt wieder von vorn, Folgen gelten als gehört und werden auf Wunsch gelöscht. */
    private void finished(final Track t) {
        VideoStore.keep(t.rel, 0, 1);
        if (!talk(t)) return;
        Podcasts.setHeard(ctx, t, true);
        if (Library.isPodcast(t) && Podcasts.deleteHeard(ctx)) Ui.MAIN.postDelayed(() -> { // erst nach dem Wechsel zum nächsten Titel
            if (t.equals(current()) && playing) return;
            new Thread(() -> {
                try {
                    Library.get().delete(t);
                } catch (Exception e) {
                    Log.w("PocketMusic", "Gehörte Folge nicht gelöscht", e);
                }
            }, "delete").start();
        }, 15000);
    }

    private int remembered(Track t) { return t.live || t.dur < LONG_SEC ? 0 : VideoStore.position(t.rel); }

    /** Zählt einen Titel nach 30 Sekunden oder der Hälfte als gehört. */
    private void count() {
        Track t = current();
        if (counted || t == null || stream(t) || t.rel.startsWith("party/") || !prepared || pos() < Math.min(30, dur() / 2)) return;
        counted = true;
        if (t.song) Discover.heard(t);
        else Stats.played(t.rel);
    }

    private void release() {
        endFade();
        dropNext();
        if (mp != null) mp.release();
        mp = null;
        prepared = false;
    }

    private void startPlayer() {
        mp.start();
        applySpeed();
        startFader();
        Ui.MAIN.removeCallbacks(autosave);
        Ui.MAIN.postDelayed(autosave, 5000);
    }

    @Override
    public void onPrepared(MediaPlayer m) {
        if (m == nextMp) {
            nextReady = true;
            Effects.volume(m, duck * Loudness.factor(nextOf));
            if (remembered(nextOf) > 0) m.seekTo(remembered(nextOf));
            if (prepared && !blends()) {
                try {
                    mp.setNextMediaPlayer(m);
                    linked = true;
                } catch (RuntimeException e) {
                    Log.w("PocketMusic", "Nahtloser Wechsel nicht möglich", e);
                }
            }
            return;
        }
        if (m != mp) return;
        prepared = true;
        Effects.volume(mp, duck * gain);
        if (startMs > 0) mp.seekTo(startMs);
        if (playing) startPlayer();
        changed();
    }

    @Override
    public void onCompletion(MediaPlayer m) {
        if (m == fading) {
            endFade();
            return;
        }
        if (m != mp || !prepared) return;
        if (current().live) { // Verbindung abgerissen
            failed();
            return;
        }
        failures = 0;
        if (nextReady && nextOf.equals(peek())) takeOver(false);
        else advance();
    }

    @Override
    public boolean onError(MediaPlayer m, int what, int extra) {
        if (m == mp) failed();
        else if (m == nextMp) { // der normale Wechsel meldet den Fehler
            nextMp.release();
            nextMp = null;
            nextReady = linked = false;
        } else if (m == fading) endFade();
        return true;
    }

    private void failed() {
        Track t = current();
        release();
        startMs = 0;
        if (t != null) Ui.toast(ctx, "„" + t.display() + "“ lässt sich nicht abspielen." + (t.url == null ? "" : " Besteht eine Internetverbindung?"));
        if (t != null && t.url != null && (!t.song || failures >= 2)) playing = false; // ohne Internet nicht die ganze Liste durchgehen
        if (!playing) {
            failures = 0;
            changed();
            return;
        }
        if (++failures >= order.size()) {
            failures = 0;
            playing = false;
            savePosition();
            changed();
            return;
        }
        advance();
    }

    /** Titel zu Ende oder defekt: weiter, am Listenende nur mit Wiederholen von vorn. */
    private void advance() {
        if (order.isEmpty()) return;
        if (prepared) finished(current());
        boolean broken = !prepared;
        if (repeat != ONE || broken) {
            if (index + 1 < order.size()) index++;
            else {
                index = 0;
                if (repeat == OFF) playing = false;
            }
        }
        if (sleepAtEnd) {
            sleepAtEnd = false;
            playing = false;
        }
        load(0);
        savePosition();
    }

    // ---- Audiofokus und Fernbedienung

    private boolean requestFocus() {
        if (!hasFocus) {
            hasFocus = am.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (!hasFocus) Ui.toast(ctx, "Eine andere App gibt gerade Ton aus.");
        }
        return hasFocus;
    }

    @Override
    public void onAudioFocusChange(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                hasFocus = false;
                pauseAny();
                resumeOnGain = false;
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                boolean resume = playing;
                pauseAny();
                resumeOnGain = resume;
                changed();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                duck = 0.2f;
                if (mp != null) Effects.volume(mp, duck * gain);
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                hasFocus = true;
                duck = 1;
                if (mp != null) Effects.volume(mp, duck * gain);
                boolean go = resumeOnGain && video == null;
                resumeOnGain = false;
                if (go) play();
                changed();
                break;
            default:
        }
    }

    MediaSession.Token token() { return session.getSessionToken(); }

    /** Sperrbildschirm, Headset und Bluetooth. */
    private void createSession() {
        session = new MediaSession(ctx, "PocketMusic");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { playAny(); }
            @Override public void onPause() { pauseAny(); }
            @Override public void onStop() { pauseAny(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onRewind() { skip(-15); }
            @Override public void onFastForward() { skip(30); }
            @Override public void onSeekTo(long ms) { seek((int) (ms / 1000)); }
            @Override public void onSkipToQueueItem(long id) { jump((int) id); }
            @Override public void onPlayFromMediaId(String id, Bundle extras) { Lists.play(id); }
            @Override public void onPlayFromSearch(String q, Bundle extras) { Lists.playSearch(ctx, q); }
            @Override public void onCustomAction(String a, Bundle extras) {
                if (a.equals("back")) skip(-15);
                else if (a.equals("ahead")) skip(30);
                else if (a.equals("shuffle")) toggleShuffle();
                else if (a.equals("repeat")) toggleRepeat();
                else if (a.equals("favorite")) toggleFavorite(current());
            }
        }, Ui.MAIN);
        session.setSessionActivity(PendingIntent.getActivity(ctx, 1, new Intent(ctx, NowPlayingActivity.class),
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
    }

    private boolean isActive() { return video != null ? video.videoPlaying() : playing; }

    private void updateSession() {
        Track t = video != null ? video.videoTrack() : current();
        long pos = video != null ? video.videoPos() * 1000L : posMs();
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM
                        | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_FAST_FORWARD
                        | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH
                        | (t != null && t.live ? 0 : PlaybackState.ACTION_SEEK_TO))
                .setActiveQueueItemId(index)
                .setState(!isActive() ? PlaybackState.STATE_PAUSED : video == null && !prepared && t != null && t.url != null
                        ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PLAYING, pos, video == null ? speed : 1);
        if (video == null && talk(t)) {
            b.addCustomAction("back", "15 Sekunden zurück", R.drawable.ic_rewind);
            b.addCustomAction("ahead", "30 Sekunden vor", R.drawable.ic_forward);
        } else if (video == null && t != null) {
            b.addCustomAction("shuffle", shuffle ? "Zufall aus" : "Zufall an", shuffle ? R.drawable.ic_shuffle_on : R.drawable.ic_shuffle);
            b.addCustomAction("repeat", REPEAT[repeat], repeat == ONE ? R.drawable.ic_repeat_one : repeat == ALL ? R.drawable.ic_repeat_on : R.drawable.ic_repeat);
            if (canFavor(t)) {
                boolean fav = isFavorite(t);
                b.addCustomAction("favorite", "Favorit", fav ? R.drawable.ic_favorite : R.drawable.ic_favorite_border);
            }
        }
        session.setPlaybackState(b.build());
        if (t == null) return;
        String key = t.id + t.display() + t.artist + t.album + t.dur + (art() != null) + index + "/" + order.size();
        if (key.equals(metaKey)) return;
        metaKey = key;
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, t.display())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, t.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, t.live ? -1 : t.dur * 1000L)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, video == null ? art() : null)
                .build());
        List<MediaSession.QueueItem> q = new ArrayList<>();
        for (int i = Math.max(0, index - 10); i < Math.min(order.size(), index + 90); i++) {
            Track x = order.get(i);
            q.add(new MediaSession.QueueItem(new MediaDescription.Builder().setMediaId(x.id).setTitle(x.display()).setSubtitle(x.artist).build(), i));
        }
        session.setQueue(q);
        session.setQueueTitle("Warteschlange");
        if (!session.isActive()) session.setActive(true);
    }

    static final String[] REPEAT = {"Wiederholen", "Alle wiederholen", "Titel wiederholen"};

    /** Cover für Sperrbildschirm, Auto und Benachrichtigung */
    private void loadArt() {
        final Track t = current();
        if (t == null || t.equals(artOf)) return;
        artOf = t;
        art = null;
        if (t.url != null && t.image.isEmpty()) return;
        new Thread(() -> {
            final Bitmap b = t.url != null ? Covers.fetch(t.image, 320) : Covers.load(ctx, t, 320);
            if (b != null) Ui.MAIN.post(() -> {
                if (!t.equals(artOf)) return;
                art = b;
                changed();
            });
        }, "art").start();
    }

    /** Cover oder Angaben wurden geändert. */
    void edited() {
        artOf = null;
        changed();
    }

    // ---- Speichern

    private static String join(List<Track> l) {
        List<String> s = new ArrayList<>();
        for (Track t : l) s.add(t.rel);
        return TextUtils.join("\n", s);
    }

    private void saveQueue() {
        metaKey = null;
        Discover.queued(order);
        queue.edit().putString("base", join(base)).putString("order", join(order)).apply();
        savePosition();
    }

    private void savePosition() {
        Track t = current();
        if (t != null && !t.live && dur() >= LONG_SEC) VideoStore.keep(t.rel, posMs(), dur() * 1000);
        prefs.edit().putString("current", t == null ? "" : t.rel).putInt("pos", posMs())
                .putBoolean("shuffle", shuffle).putInt("repeatMode", repeat).apply();
    }

    /** microSD eingebunden oder entfernt. */
    void storageChanged() {
        closeVideo();
        playing = false;
        release();
        base.clear();
        order.clear();
        startMs = 0;
        restore();
        changed();
    }

    private void restore() {
        shuffle = prefs.getBoolean("shuffle", false);
        repeat = prefs.getInt("repeatMode", prefs.getBoolean("repeat", false) ? ALL : OFF);
        speed = canSpeed() ? prefs.getFloat("speed", 1) : 1;
        crossfade = prefs.getInt("crossfade", 6);
        read("base", base);
        read("order", order);
        Track cur = find(prefs.getString("current", ""));
        index = cur == null ? -1 : order.indexOf(cur);
        if (index >= 0) startMs = prefs.getInt("pos", 0);
        else if (!order.isEmpty()) index = 0;
    }

    private void read(String key, List<Track> out) {
        for (String rel : queue.getString(key, "").split("\n")) {
            Track t = rel.length() == 0 ? null : find(rel);
            if (t != null) out.add(t);
        }
    }

    private static Track find(String rel) {
        return Audius.own(rel) ? Discover.find(rel) : rel.startsWith("http") ? Radio.get().find(rel) : Library.get().byRel(rel);
    }
}
