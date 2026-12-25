package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Merkt sich, wie weit ein Video gesehen wurde. */
final class VideoStore {
    private static SharedPreferences prefs;

    private VideoStore() {}

    static void init(Context c) { prefs = c.getSharedPreferences("videos", Context.MODE_PRIVATE); }

    static int position(String rel) { return prefs.getInt("pos:" + rel, 0); }

    static String last() { return prefs.getString("last", ""); }

    /** Ab 95 % gilt ein Video als gesehen und beginnt wieder von vorn. */
    static void save(String rel, int posMs, int durMs) {
        if (durMs > 0 && posMs >= durMs * 0.95) posMs = 0;
        prefs.edit().putInt("pos:" + rel, posMs).putString("last", rel).apply();
    }

    /** Wie save(), für lange Musiktitel, Hörbücher und Podcasts */
    static void keep(String rel, int posMs, int durMs) {
        if (posMs < 5000 || posMs >= durMs * 0.95) {
            if (position(rel) > 0) forget(rel);
        } else {
            prefs.edit().putInt("pos:" + rel, posMs).apply();
        }
    }

    static void move(String from, String to) {
        int p = position(from);
        if (p > 0) prefs.edit().putInt("pos:" + to, p).remove("pos:" + from).apply();
    }

    static void forget(String rel) { prefs.edit().remove("pos:" + rel).apply(); }
}
