package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;

/** Wie oft und wann zuletzt ein Titel gehört wurde, auch je Jahr. Bleibt auf dem Handy. */
final class Stats {
    /** Erstes Jahr mit eigener Zählung */
    private static final int FIRST = 2026;
    private static SharedPreferences prefs;
    private static int seconds;

    private Stats() {}

    static void init(Context c) {
        prefs = c.getSharedPreferences("stats", Context.MODE_PRIVATE);
        if (prefs.contains("years")) return;
        // Bisher gab es keine Jahre: alles Gezählte gehört ins laufende
        SharedPreferences.Editor e = prefs.edit().putBoolean("years", true);
        for (java.util.Map.Entry<String, ?> x : prefs.getAll().entrySet())
            if (x.getKey().startsWith("n:") && x.getValue() instanceof Integer) e.putInt(year() + ":" + x.getKey().substring(2), (Integer) x.getValue());
        e.apply();
    }

    static int year() { return Math.max(FIRST, Calendar.getInstance().get(Calendar.YEAR)); }

    static int count(String rel) { return prefs.getInt("n:" + rel, 0); }
    static long last(String rel) { return prefs.getLong("t:" + rel, 0); }
    static int count(int year, String rel) { return prefs.getInt(year + ":" + rel, 0); }
    /** Gehörte Sekunden eines Monats, 0 = Januar */
    static int seconds(int year, int month) { return prefs.getInt(year + ":#" + month, 0); }

    static void played(String rel) {
        String y = year() + ":" + rel;
        prefs.edit().putInt("n:" + rel, count(rel) + 1).putLong("t:" + rel, System.currentTimeMillis()).putInt(y, prefs.getInt(y, 0) + 1).apply();
    }

    /** Zählt die Hörzeit, gespeichert wird nur jede halbe Minute. */
    static void heard(int sec) {
        seconds += sec;
        if (seconds < 30) return;
        String k = year() + ":#" + Calendar.getInstance().get(Calendar.MONTH);
        prefs.edit().putInt(k, prefs.getInt(k, 0) + seconds).apply();
        seconds = 0;
    }

    /** Jahre, in denen etwas gehört wurde, das neueste zuerst */
    static java.util.List<Integer> years() {
        java.util.TreeSet<Integer> s = new java.util.TreeSet<>(java.util.Collections.reverseOrder());
        for (String k : prefs.getAll().keySet()) if (k.matches("(?s)20\\d\\d:.*")) s.add(Integer.parseInt(k.substring(0, 4)));
        return new java.util.ArrayList<>(s);
    }

    static void move(String from, String to) {
        if (count(from) == 0) return;
        SharedPreferences.Editor e = prefs.edit().putInt("n:" + to, count(from)).putLong("t:" + to, last(from)).remove("n:" + from).remove("t:" + from);
        for (int y = FIRST; y <= year(); y++) if (count(y, from) > 0) e.putInt(y + ":" + to, count(y, from)).remove(y + ":" + from);
        e.apply();
    }

    static void forget(String rel) {
        SharedPreferences.Editor e = prefs.edit().remove("n:" + rel).remove("t:" + rel);
        for (int y = FIRST; y <= year(); y++) e.remove(y + ":" + rel);
        e.apply();
    }
}
