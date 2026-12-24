package de.pocketmusic.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.UUID;

/** Sucht auf dem Branch „apk“ nach einer neueren Version und installiert sie. */
@SuppressWarnings("deprecation")
final class Updater {
    private static final String BASE = "https://raw.githubusercontent.com/Krypt0pr0xy/PocketMusic/apk/";

    private static final long INTERVAL_MS = 24 * 3600000L;
    private static volatile long nextCheck;

    private Updater() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("update", Context.MODE_PRIVATE); }

    static boolean auto(Context c) { return prefs(c).getBoolean("auto", true); }
    static void setAuto(Context c, boolean on) { prefs(c).edit().putBoolean("auto", on).apply(); }

    /** Beim Start und danach täglich: Als Startbildschirm läuft die App wochenlang durch. */
    static void autoCheck(Activity a) {
        long now = SystemClock.elapsedRealtime();
        if (!auto(a) || now < nextCheck) return;
        nextCheck = now + INTERVAL_MS;
        check(a, false);
    }

    static void check(final Activity a, final boolean manual) {
        new Thread(() -> {
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                load("version.json", b, null);
                final JSONObject v = new JSONObject(b.toString("UTF-8"));
                long build = v.getLong("buildId");
                // „Später“ gilt für die automatische Suche, bis es eine neuere Version gibt
                if (!manual && build == prefs(a).getLong("declined", 0)) return;
                if (build > BuildConfig.BUILD_ID) Ui.MAIN.post(() -> offer(a, v));
                else if (manual) Ui.toast(a, "PocketMusic " + BuildConfig.VERSION_NAME + " ist aktuell.");
            } catch (Exception e) {
                if (!manual) nextCheck = 0; // offline: beim nächsten Öffnen erneut
                if (manual) Ui.toast(a, "Update-Suche fehlgeschlagen. Besteht eine Internetverbindung?");
            }
        }, "update").start();
    }

    private static void offer(final Activity a, final JSONObject v) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a).setTitle("Update verfügbar")
                .setMessage("Version " + v.optString("versionName") + " jetzt laden und installieren?")
                .setPositiveButton("Installieren", (d, w) -> install(a, v.optString("sha256")))
                .setNegativeButton("Später", (d, w) -> prefs(a).edit().putLong("declined", v.optLong("buildId")).apply()).show();
    }

    private static void install(final Activity a, final String sha) {
        final ProgressDialog d = new ProgressDialog(a);
        d.setMessage("Update wird geladen …");
        d.setCancelable(false);
        d.show();
        new Thread(() -> {
            String error = null;
            // Vor Android 7 kann der Installer nur gewöhnliche Dateien lesen
            final boolean old = Build.VERSION.SDK_INT < 24;
            final File apk = old ? new File(a.getExternalCacheDir(), "PocketMusic.apk") : UpdateProvider.file(a);
            FileOutputStream out = null;
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                out = new FileOutputStream(apk);
                load("PocketMusic.apk", out, md);
                StringBuilder hex = new StringBuilder();
                for (byte x : md.digest()) hex.append(String.format(Locale.US, "%02x", x & 255));
                if (!hex.toString().equalsIgnoreCase(sha)) error = "Das Update ist beschädigt. Bitte später erneut versuchen.";
            } catch (Exception e) {
                error = "Das Update ließ sich nicht laden.";
            } finally {
                Library.close(out);
            }
            final String message = error;
            Ui.MAIN.post(() -> {
                if (!a.isDestroyed()) d.dismiss();
                if (message != null) Ui.toast(a, message);
                else a.startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(old ? Uri.fromFile(apk) : UpdateProvider.URI, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION));
            });
        }, "update").start();
    }

    private static void load(String name, OutputStream out, MessageDigest md) throws IOException {
        // Zufallswert, damit kein veralteter Zwischenspeicher von GitHub antwortet
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + name + "?n=" + UUID.randomUUID()).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            InputStream in = c.getInputStream();
            byte[] b = new byte[32768];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                if (md != null) md.update(b, 0, n);
            }
        } finally {
            c.disconnect();
        }
    }
}
