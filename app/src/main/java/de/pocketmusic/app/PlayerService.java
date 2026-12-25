package de.pocketmusic.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/** Hält Wiedergabe und Webserver im Vordergrund und zeigt die Benachrichtigung. */
@SuppressWarnings("deprecation")
public final class PlayerService extends Service {
    private static final int ID = 1;
    private static final String CHANNEL = "player";
    private static PlayerService running;
    /** Zuletzt wurde als Gast mitgehört */
    private boolean party;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Player.get().pauseAny();
            Guest.get().mute(true);
        }
    };

    private static boolean needed() {
        return Player.get().isPlaying() || Player.get().interrupted() || Player.get().video() != null || WebServer.get().isRunning()
                || Downloader.get().current() != null || Recorder.get().station() != null || Guest.get().active();
    }

    static void sync(Context c) {
        if (running != null) running.refresh();
        else if (needed()) {
            Intent i = new Intent(c, PlayerService.class);
            try {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
                else c.startService(i);
            } catch (IllegalStateException e) { // aus dem Hintergrund nicht erlaubt; beim nächsten Öffnen klappt es
                Log.w("PocketMusic", "Dienst nicht gestartet", e);
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "Wiedergabe und WLAN-Zugriff", NotificationManager.IMPORTANCE_LOW);
            c.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
        running = this;
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        foreground(); // nach startForegroundService in jedem Fall Pflicht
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
            party = Guest.get().active();
            foreground();
            return;
        }
        // pausiert: Benachrichtigung bleibt, lässt sich aber wegwischen
        if (Player.get().current() == null || party) {
            party = false;
            stopForeground(true);
            running = null;
            stopSelf();
        } else {
            stopForeground(false);
            nm.notify(ID, build(false));
        }
    }

    private void foreground() {
        try {
            if (Build.VERSION.SDK_INT < 29) {
                startForeground(ID, build(true));
                return;
            }
            Player p = Player.get();
            int type = 0;
            if (Guest.get().active() || p.isPlaying() || p.interrupted() || p.video() != null) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
            if (WebServer.get().isRunning()) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
            if (Downloader.get().current() != null || Recorder.get().station() != null) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            startForeground(ID, build(true), type == 0 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK : type);
        } catch (IllegalStateException e) { // ab Android 12 aus dem Hintergrund nicht immer erlaubt
            Log.w("PocketMusic", "Kein Vordergrunddienst", e);
        }
    }

    /** Ab Android 6 verlangt, Voraussetzung ab Android 12 */
    static int immutable(int flags) { return Build.VERSION.SDK_INT >= 23 ? flags | PendingIntent.FLAG_IMMUTABLE : flags; }

    private Notification build(boolean ongoing) {
        Player p = Player.get();
        Library.Track t = p.video() != null ? p.video().videoTrack() : p.current();
        boolean playing = p.video() != null ? p.video().videoPlaying() : p.isPlaying();
        if (Guest.get().active()) {
            org.json.JSONObject s = Guest.get().state();
            return base(ongoing, GuestActivity.class)
                    .setContentTitle(s == null || s.optString("title").isEmpty() ? "Gemeinsam hören" : s.optString("title"))
                    .setContentText(s == null ? Guest.get().info() : "Gemeinsam hören mit " + s.optString("host")).build();
        }
        String text = t == null ? "" : t.artist;
        if (WebServer.get().isRunning()) {
            String address = WebServer.get().address();
            text = "WLAN-Zugriff: " + (address == null ? "an" : address);
        }
        Downloader.Item d = Downloader.get().current();
        if (d != null) text = "Lädt: " + d.name;
        if (Recorder.get().station() != null) text = "Nimmt auf: " + Recorder.get().station().name;
        Class<?> target = t == null ? (d != null ? DownloadActivity.class : WifiActivity.class) : t.video ? VideoActivity.class : NowPlayingActivity.class;
        if (Party.get().active()) text = "Gemeinsam hören: Code " + Party.get().code();
        Notification.Builder b = base(ongoing, target)
                .setContentTitle(t == null ? "PocketMusic" : t.display())
                .setContentText(text)
                .setLargeIcon(p.video() == null ? p.art() : null);
        if (t != null) {
            b.setStyle(new Notification.MediaStyle().setMediaSession(p.token()).setShowActionsInCompactView(0, 1, 2));
            b.addAction(R.drawable.ic_prev, "Zurück", action("prev"));
            b.addAction(playing ? R.drawable.ic_pause : R.drawable.ic_play, playing ? "Pause" : "Abspielen", action("toggle"));
            b.addAction(R.drawable.ic_next, "Weiter", action("next"));
        }
        return b.build();
    }

    private Notification.Builder base(boolean ongoing, Class<?> target) {
        return (Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this))
                .setSmallIcon(R.drawable.ic_notify)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(ongoing)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), immutable(PendingIntent.FLAG_UPDATE_CURRENT)));
    }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, 0, new Intent(this, PlayerService.class).setAction(a), immutable(0));
    }
}
