package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.PowerManager;
import android.text.TextUtils;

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
    private int index = -1, startMs, failures;
    private boolean shuffle, repeat;
    private MediaPlayer mp;
    private boolean prepared, playing, hasFocus, resumeOnGain;
    private VideoTarget video;
    private MediaSession session;
    private final Runnable autosave = new Runnable() {
        @Override
        public void run() {
            if (!playing) return;
            savePosition();
            Ui.MAIN.postDelayed(this, 5000);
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
        createSession();
    }

    // ---- Zustand

    Track current() { return index >= 0 && index < order.size() ? order.get(index) : null; }
    boolean isPlaying() { return playing; }
    /** Kurz unterbrochen, z. B. durch einen Anruf; danach geht es von selbst weiter */
    boolean interrupted() { return resumeOnGain; }
    boolean shuffle() { return shuffle; }
    boolean repeat() { return repeat; }
    int volume() { return am.getStreamVolume(AudioManager.STREAM_MUSIC); }
    int volumeMax() { return am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); }
    VideoTarget video() { return video; }
    private int posMs() { return prepared ? mp.getCurrentPosition() : startMs; }
    int pos() { return posMs() / 1000; }

    int dur() {
        if (prepared) return Math.max(0, mp.getDuration() / 1000);
        Track t = current();
        return t == null ? 0 : t.dur;
    }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void changed() {
        updateSession();
        for (Listener l : listeners) l.onPlayerChanged();
        PlayerService.sync(ctx);
    }

    // ---- Steuerung

    void playList(List<Track> list, int start) {
        if (start < 0 || start >= list.size()) return;
        closeVideo();
        Track first = list.get(start);
        base.clear();
        base.addAll(list);
        reorder(first);
        failures = 0;
        if (!requestFocus()) {
            playing = false;
            startMs = 0;
            release();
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
            List<Track> all = Library.get().list(false);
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
        if (prepared && mp.isPlaying()) mp.pause();
        savePosition();
        changed();
    }

    void next() {
        if (video != null || order.isEmpty()) return;
        failures = 0;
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
        index = (index - 1 + order.size()) % order.size();
        load(0);
        savePosition();
    }

    void seek(int sec) {
        if (video != null) {
            video.videoSeek(sec);
            return;
        }
        if (current() == null) return;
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
        repeat = !repeat;
        savePosition();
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
            startMs = 0;
            release();
        }
        base.remove(t);
        order.remove(t);
        if (was) index = order.isEmpty() ? -1 : Math.min(index, order.size() - 1);
        else index = cur == null ? -1 : order.indexOf(cur);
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
        prepared = false;
        startMs = ms;
        if (t == null) return;
        if (!playing) { // pausiert: erst beim Abspielen laden
            release();
            changed();
            return;
        }
        if (mp == null) {
            mp = new MediaPlayer();
            mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setOnPreparedListener(this);
            mp.setOnCompletionListener(this);
            mp.setOnErrorListener(this);
        } else {
            mp.reset();
        }
        try {
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(t.file.getAbsolutePath());
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            // verzögert, damit eine Liste voller defekter Dateien keinen Rekursionsstapel aufbaut
            final MediaPlayer failed = mp;
            Ui.MAIN.post(() -> {
                if (failed == mp && !prepared) failed();
            });
        }
        changed();
    }

    private void release() {
        if (mp != null) mp.release();
        mp = null;
        prepared = false;
    }

    private void startPlayer() {
        mp.start();
        Ui.MAIN.removeCallbacks(autosave);
        Ui.MAIN.postDelayed(autosave, 5000);
    }

    @Override
    public void onPrepared(MediaPlayer m) {
        if (m != mp) return;
        prepared = true;
        if (startMs > 0) mp.seekTo(startMs);
        if (playing) startPlayer();
        changed();
    }

    @Override
    public void onCompletion(MediaPlayer m) {
        if (m != mp || !prepared) return;
        failures = 0;
        advance();
    }

    @Override
    public boolean onError(MediaPlayer m, int what, int extra) {
        if (m == mp) failed();
        return true;
    }

    private void failed() {
        Track t = current();
        release();
        startMs = 0;
        if (t != null) Ui.toast(ctx, "„" + t.display() + "“ lässt sich nicht abspielen.");
        if (!playing) {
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
        if (index + 1 < order.size()) {
            index++;
        } else {
            index = 0;
            if (!repeat) playing = false;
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
                if (mp != null) mp.setVolume(0.2f, 0.2f);
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                hasFocus = true;
                if (mp != null) mp.setVolume(1, 1);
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
            @Override public void onSeekTo(long ms) { seek((int) (ms / 1000)); }
        }, Ui.MAIN);
    }

    private boolean isActive() { return video != null ? video.videoPlaying() : playing; }

    private void updateSession() {
        Track t = video != null ? video.videoTrack() : current();
        long pos = video != null ? video.videoPos() * 1000L : posMs();
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .setState(isActive() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, 1)
                .build());
        if (t != null) {
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, t.display())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, t.dur * 1000L)
                    .build());
            if (!session.isActive()) session.setActive(true);
        }
    }

    // ---- Speichern

    private static String join(List<Track> l) {
        List<String> s = new ArrayList<>();
        for (Track t : l) s.add(t.rel);
        return TextUtils.join("\n", s);
    }

    private void saveQueue() {
        queue.edit().putString("base", join(base)).putString("order", join(order)).apply();
        savePosition();
    }

    private void savePosition() {
        Track t = current();
        prefs.edit().putString("current", t == null ? "" : t.rel).putInt("pos", posMs())
                .putBoolean("shuffle", shuffle).putBoolean("repeat", repeat).apply();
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
        repeat = prefs.getBoolean("repeat", false);
        read("base", base);
        read("order", order);
        Track cur = Library.get().byRel(prefs.getString("current", ""));
        index = cur == null ? -1 : order.indexOf(cur);
        if (index >= 0) startMs = prefs.getInt("pos", 0);
        else if (!order.isEmpty()) index = 0;
    }

    private void read(String key, List<Track> out) {
        for (String rel : queue.getString(key, "").split("\n")) {
            Track t = rel.length() == 0 ? null : Library.get().byRel(rel);
            if (t != null) out.add(t);
        }
    }
}
