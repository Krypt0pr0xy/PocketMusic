package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** Eigene Angaben zu Titeln (Name, Interpret, Album, Cover). Die Musikdateien bleiben unverändert. */
final class Edits {
    private static SharedPreferences prefs;
    private static File covers;

    private Edits() {}

    static void init(Context c) {
        prefs = c.getSharedPreferences("edits", Context.MODE_PRIVATE);
        covers = new File(c.getFilesDir(), "covers");
        covers.mkdirs();
    }

    /** {Titel, Interpret, Album, Stil, Nummer} oder null; die letzten beiden fehlen in älteren Einträgen */
    static String[] get(String rel) {
        String s = prefs.getString(rel, null);
        String[] p = s == null ? null : s.split("\n", -1);
        return p != null && p.length >= 3 ? p : null;
    }

    static void put(String rel, String title, String artist, String album, String genre, int no) {
        prefs.edit().putString(rel, title + "\n" + artist + "\n" + album + "\n" + genre + "\n" + no).apply();
    }

    static void restore(String rel, String[] own) {
        if (own == null) prefs.edit().remove(rel).apply();
        else prefs.edit().putString(rel, android.text.TextUtils.join("\n", own)).apply();
    }

    static void move(Library.Track from, Library.Track to) {
        String s = prefs.getString(from.rel, null);
        if (s != null) prefs.edit().putString(to.rel, s).remove(from.rel).apply();
        cover(from).renameTo(cover(to));
    }

    static File cover(Library.Track t) { return new File(covers, t.id + ".jpg"); }

    static void forget(Library.Track t) {
        prefs.edit().remove(t.rel).apply();
        cover(t).delete();
    }
}
