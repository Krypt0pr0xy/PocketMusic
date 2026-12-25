package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.util.Log;

/** Equalizer und Bassverstärkung für die Musikwiedergabe. */
final class Effects {
    private static SharedPreferences prefs;
    private static AudioManager am;
    private static int session;
    private static Equalizer eq;
    private static BassBoost bass;

    /** Lautsprecher-Rollen für „Gemeinsam hören“ */
    static final String[] ROLES = {"all", "left", "right", "bass", "treble"}, ROLE_NAMES = {"Alles", "Links", "Rechts", "Bass", "Höhen"};
    private static final int SPLIT_HZ = 250;
    private static String role = "all";

    private Effects() {}

    static String role() { return role; }

    /** Bass und Höhen brauchen den Equalizer des Handys. */
    static void setRole(String r) {
        if (!java.util.Arrays.asList(ROLES).contains(r) || r.equals(role)) return;
        role = r;
        if (active()) apply();
        else release();
        Player.get().roleChanged();
        Guest.get().roleChanged();
    }

    static void volume(android.media.MediaPlayer m, float v) { m.setVolume(role.equals("right") ? 0 : v, role.equals("left") ? 0 : v); }

    private static boolean band() { return role.equals("bass") || role.equals("treble"); }
    private static boolean active() { return on() || band(); }

    static void init(Context c) {
        prefs = c.getSharedPreferences("effects", Context.MODE_PRIVATE);
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        release();
        session = 0;
        if (on()) apply();
    }

    /** Alle Abspieler teilen sich eine Kennung, damit die Effekte beim Titelwechsel bleiben. */
    static int session() {
        if (session == 0) session = am.generateAudioSessionId();
        return session;
    }

    static boolean on() { return prefs.getBoolean("on", false); }

    static void setOn(boolean on) {
        prefs.edit().putBoolean("on", on).apply();
        if (active()) apply();
        else release();
    }

    /** Zum Einstellen; null, wenn das Handy keinen Equalizer hat */
    static Equalizer equalizer() { return eq; }

    static int level(int band) { return prefs.getInt("band" + band, 0); }
    static int bass() { return prefs.getInt("bass", 0); }

    static void setLevel(int band, int milliBel) {
        prefs.edit().putInt("band" + band, milliBel).apply();
        apply();
    }

    /** 0 bis 1000 */
    static void setBass(int strength) {
        prefs.edit().putInt("bass", strength).apply();
        apply();
    }

    static void preset(int n) {
        if (eq == null) return;
        try {
            eq.usePreset((short) n);
            SharedPreferences.Editor e = prefs.edit();
            for (short b = 0; b < eq.getNumberOfBands(); b++) e.putInt("band" + b, eq.getBandLevel(b));
            e.apply();
        } catch (RuntimeException e) {
            Log.w("PocketMusic", "Voreinstellung nicht möglich", e);
        }
    }

    private static void apply() {
        if (!active()) return;
        try {
            if (eq == null) eq = new Equalizer(0, session());
            short[] range = eq.getBandLevelRange();
            for (short b = 0; b < eq.getNumberOfBands(); b++) {
                int hz = eq.getCenterFreq(b) / 1000, v = on() ? level(b) : 0;
                if (band() && hz > SPLIT_HZ == role.equals("bass")) v = range[0];
                eq.setBandLevel(b, (short) Math.max(range[0], Math.min(range[1], v)));
            }
            eq.setEnabled(true);
        } catch (RuntimeException e) {
            Log.w("PocketMusic", "Kein Equalizer", e);
            eq = null;
        }
        try {
            if (bass == null) bass = new BassBoost(0, session());
            if (bass.getStrengthSupported()) bass.setStrength((short) bass());
            bass.setEnabled(on() && bass() > 0);
        } catch (RuntimeException e) {
            Log.w("PocketMusic", "Keine Bassverstärkung", e);
            bass = null;
        }
    }

    private static void release() {
        if (eq != null) eq.release();
        if (bass != null) bass.release();
        eq = null;
        bass = null;
    }
}
