package de.pocketmusic.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.IBinder;

/** Hält Wiedergabe und Webserver im Vordergrund und zeigt die Benachrichtigung. */
@SuppressWarnings("deprecation") // Benachrichtigungskanäle gibt es erst ab API 26
public final class PlayerService extends Service {
    private static final int ID = 1;
    private static PlayerService running;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Player.get().pauseAny();
        }
    };

    private static boolean needed() {
        return Player.get().isPlaying() || Player.get().video() != null || WebServer.get().isRunning()
                || Downloader.get().current() != null;
    }

    static void sync(Context c) {
        if (running != null) running.refresh();
        else if (needed()) c.startService(new Intent(c, PlayerService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = this;
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        if ("prev".equals(a)) Player.get().prev();
        else if ("toggle".equals(a)) Player.get().toggle();
        else if ("next".equals(a)) Player.get().next();
        refresh();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = null;
        unregisterReceiver(noisy);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    private void refresh() {
        if (running != this) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (needed()) {
            startForeground(ID, build(true));
            return;
        }
        // pausiert: Benachrichtigung bleibt, lässt sich aber wegwischen
        if (Player.get().current() == null) {
            stopForeground(true);
            running = null;
            stopSelf();
        } else {
            stopForeground(false);
            nm.notify(ID, build(false));
        }
    }

    private Notification build(boolean ongoing) {
        Player p = Player.get();
        Library.Track t = p.video() != null ? p.video().videoTrack() : p.current();
        boolean playing = p.video() != null ? p.video().videoPlaying() : p.isPlaying();
        String text = t == null ? "" : t.artist;
        if (WebServer.get().isRunning()) {
            String address = WebServer.get().address();
            text = "WLAN-Zugriff: " + (address == null ? "an" : address);
        }
        Downloader.Item d = Downloader.get().current();
        if (d != null) text = "Lädt: " + d.name;
        Class<?> target = t == null ? (d != null ? DownloadActivity.class : WifiActivity.class) : t.video ? VideoActivity.class : NowPlayingActivity.class;
        Notification.Builder b = new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(t == null ? "PocketMusic" : t.display())
                .setContentText(text)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(ongoing)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT));
        if (t != null) {
            b.setStyle(new Notification.MediaStyle().setMediaSession(p.token()).setShowActionsInCompactView(0, 1, 2));
            b.addAction(R.drawable.ic_prev, "Zurück", action("prev"));
            b.addAction(playing ? R.drawable.ic_pause : R.drawable.ic_play, playing ? "Pause" : "Abspielen", action("toggle"));
            b.addAction(R.drawable.ic_next, "Weiter", action("next"));
        }
        return b.build();
    }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, 0, new Intent(this, PlayerService.class).setAction(a), 0);
    }
}
