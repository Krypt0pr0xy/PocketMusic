package de.pocketmusic.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;

import de.pocketmusic.app.Library.Track;

import java.io.IOException;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** Wecker mit einer Liste oder einem Sender. Spielt nach 25 Sekunden nichts, klingelt der Weckton des Handys. */
@SuppressWarnings("deprecation")
public final class Alarm extends BroadcastReceiver {
    static final int SNOOZE_MIN = 10;
    private static final int ID = 7, CHECK_MS = 25000, RISE_MS = 40000, STEPS = 10;
    private static final String CHANNEL = "alarm", RING = "de.pocketmusic.app.RING", STOP = "de.pocketmusic.app.STOP", SNOOZE = "de.pocketmusic.app.SNOOZE";
    private static MediaPlayer tone;
    private static boolean ringing;
    private static int before = -1;
    private static PowerManager.WakeLock wake;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("alarm", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return prefs(c).getBoolean("on", false); }
    static int time(Context c) { return prefs(c).getInt("time", 7 * 60); }
    /** Bit 0 = Montag; 0 = einmalig */
    static int days(Context c) { return prefs(c).getInt("days", 0); }
    static String source(Context c) { return prefs(c).getString("source", "songs"); }
    static int volume(Context c) { return prefs(c).getInt("volume", 60); }
    static boolean ringing() { return ringing; }

    /** Nächster Zeitpunkt nach „now“ */
    static long next(long now, int time, int days) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, time / 60);
        c.set(Calendar.MINUTE, time % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        for (int i = 0; i < 9; i++) {
            int day = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            if (c.getTimeInMillis() > now && (days == 0 || (days >> day & 1) == 1)) break;
            c.add(Calendar.DAY_OF_MONTH, 1);
        }
        return c.getTimeInMillis();
    }

    private static PendingIntent intent(Context c, String action) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Alarm.class).setAction(action), PlayerService.immutable(PendingIntent.FLAG_UPDATE_CURRENT));
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 31 || ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms();
    }

    /** Stellt den Wecker neu, z. B. nach Änderung oder Neustart. Zeitpunkt oder 0 = aus */
    static long schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent ring = intent(c, RING);
        long now = System.currentTimeMillis(), at = prefs(c).getLong("snooze", 0);
        if (at <= now) at = on(c) ? next(now, time(c), days(c)) : 0;
        if (at == 0 || !allowed(c)) {
            am.cancel(ring);
            return 0;
        }
        try {
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, PendingIntent.getActivity(c, 3, new Intent(c, AlarmActivity.class), PlayerService.immutable(PendingIntent.FLAG_UPDATE_CURRENT))), ring);
        } catch (SecurityException e) {
            Log.w("PocketMusic", "Wecker nicht erlaubt", e);
            return 0;
        }
        return at;
    }

    @Override
    public void onReceive(Context x, Intent i) {
        Context c = x.getApplicationContext();
        String a = String.valueOf(i.getAction());
        switch (a) {
            case RING: ring(c); break;
            case STOP: stop(c); break;
            case SNOOZE: snooze(c); break;
            default: schedule(c); // Neustart, Update, Uhr oder Zeitzone geändert
        }
    }

    /** Was der Wecker spielt; Lieder gemischt, Sender zuerst der gewählte */
    static List<Track> tracks(String source) {
        if (source.startsWith("radio:")) {
            Track t = Radio.get().find(source.substring(6));
            return t == null ? Library.get().songs() : Collections.singletonList(t);
        }
        List<Track> l = Lists.tracks(source);
        if (l.isEmpty()) l = Library.get().songs();
        Collections.shuffle(l);
        return l;
    }

    static void ring(final Context c) {
        prefs(c).edit().remove("snooze").putBoolean("on", on(c) && days(c) != 0).apply(); // einmaliger Wecker ist damit erledigt
        schedule(c);
        if (wake == null) wake = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketMusic:alarm");
        wake.acquire(120000);
        ringing = true;
        note(c);
        Player p = Player.get();
        before = before < 0 ? p.volume() : before;
        p.setSleep(0);
        rise(p, 1);
        List<Track> l = tracks(source(c));
        if (l.isEmpty()) tone(c);
        else p.playList(l, 0);
        Ui.MAIN.removeCallbacksAndMessages(CHANNEL);
        Ui.MAIN.postAtTime(() -> {
            if (ringing && !p.sounding()) tone(c);
        }, CHANNEL, android.os.SystemClock.uptimeMillis() + CHECK_MS);
        for (int n = 2; n <= STEPS; n++) {
            final int step = n;
            Ui.MAIN.postAtTime(() -> {
                if (ringing) rise(p, step);
            }, CHANNEL, android.os.SystemClock.uptimeMillis() + (long) RISE_MS * n / STEPS);
        }
    }

    /** Wird in 40 Sekunden so laut wie eingestellt. */
    private static void rise(Player p, int step) {
        int goal = Math.max(1, Math.round(p.volumeMax() * volume(App.get()) / 100f));
        try {
            p.setVolume(Math.max(1, goal * step / STEPS));
        } catch (SecurityException e) { // „Nicht stören“ lässt es nicht zu
            Log.w("PocketMusic", "Lautstärke nicht geändert", e);
        }
    }

    private static void tone(Context c) {
        if (tone != null) return;
        Uri u = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (u == null) return;
        MediaPlayer m = new MediaPlayer();
        try {
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            m.setWakeMode(c, PowerManager.PARTIAL_WAKE_LOCK);
            m.setDataSource(c, u);
            m.setLooping(true);
            m.prepare();
            m.start();
            tone = m;
        } catch (IOException | RuntimeException e) {
            Log.w("PocketMusic", "Kein Weckton", e);
            m.release();
        }
    }

    private static void quiet(Context c) {
        ringing = false;
        Ui.MAIN.removeCallbacksAndMessages(CHANNEL);
        if (tone != null) tone.release();
        tone = null;
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(ID);
        if (wake != null && wake.isHeld()) wake.release();
        Library.get().touch(); // Bildschirm schließen
    }

    static void stop(Context c) {
        quiet(c);
        Player.get().pauseAny();
        if (before >= 0) try {
            Player.get().setVolume(before);
        } catch (SecurityException ignored) {
            // bleibt, wie es ist
        }
        before = -1;
    }

    /** Musik läuft weiter, der Wecker ist erledigt. */
    static void keep(Context c) {
        quiet(c);
        before = -1;
    }

    static void snooze(Context c) {
        stop(c);
        prefs(c).edit().putLong("snooze", System.currentTimeMillis() + SNOOZE_MIN * 60000L).apply();
        schedule(c);
        Ui.toast(c, "Weckt in " + SNOOZE_MIN + " Minuten wieder.");
    }

    private static void note(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Wecker", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null, null); // die Musik ist der Ton
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(c, 4, new Intent(c, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PlayerService.immutable(PendingIntent.FLAG_UPDATE_CURRENT));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c).setPriority(Notification.PRIORITY_MAX);
        nm.notify(ID, b.setSmallIcon(R.drawable.ic_alarm).setContentTitle("Wecker").setContentText("Guten Morgen").setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setContentIntent(open).setFullScreenIntent(open, true)
                .addAction(R.drawable.ic_sleep, SNOOZE_MIN + " Min. schlummern", intent(c, SNOOZE)).addAction(R.drawable.ic_close, "Stopp", intent(c, STOP)).build());
    }
}
