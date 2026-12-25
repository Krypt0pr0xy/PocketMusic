package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Wie oft und wann zuletzt ein Titel gehört wurde. Bleibt auf dem Handy. */
final class Stats {
    private static SharedPreferences prefs;

    private Stats() {}

    static void init(Context c) { prefs = c.getSharedPreferences("stats", Context.MODE_PRIVATE); }

    static int count(String rel) { return prefs.getInt("n:" + rel, 0); }
    static long last(String rel) { return prefs.getLong("t:" + rel, 0); }

    static void played(String rel) {
        prefs.edit().putInt("n:" + rel, count(rel) + 1).putLong("t:" + rel, System.currentTimeMillis()).apply();
    }

    static void move(String from, String to) {
        if (count(from) > 0) prefs.edit().putInt("n:" + to, count(from)).putLong("t:" + to, last(from)).remove("n:" + from).remove("t:" + from).apply();
    }

    static void forget(String rel) { prefs.edit().remove("n:" + rel).remove("t:" + rel).apply(); }
}
