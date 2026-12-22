package de.pocketmusic.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;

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

/** Sucht auf dem Branch „apk“ nach einer neueren Version und installiert sie. */
@SuppressWarnings("deprecation")
final class Updater {
    private static final String BASE = "https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/";

    private Updater() {}

    static void check(final Activity a, final boolean manual) {
        new Thread(() -> {
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                load("version.json", b, null);
                final JSONObject v = new JSONObject(b.toString("UTF-8"));
                if (v.getLong("buildId") > BuildConfig.BUILD_ID) Ui.MAIN.post(() -> offer(a, v));
                else if (manual) Ui.toast(a, "PocketMusic " + BuildConfig.VERSION_NAME + " ist aktuell.");
            } catch (Exception e) {
                if (manual) Ui.toast(a, "Update-Suche fehlgeschlagen. Besteht eine Internetverbindung?");
            }
        }, "update").start();
    }

    private static void offer(final Activity a, final JSONObject v) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a).setTitle("Update verfügbar")
                .setMessage("Version " + v.optString("versionName") + " jetzt laden und installieren?")
                .setPositiveButton("Installieren", (d, w) -> install(a, v.optString("sha256")))
                .setNegativeButton("Später", null).show();
    }

    private static void install(final Activity a, final String sha) {
        final ProgressDialog d = new ProgressDialog(a);
        d.setMessage("Update wird geladen …");
        d.setCancelable(false);
        d.show();
        new Thread(() -> {
            String error = null;
            // Der Android-Installer muss die Datei lesen können
            final File apk = new File(a.getExternalCacheDir(), "PocketMusic.apk");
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
                        .setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            });
        }, "update").start();
    }

    private static void load(String name, OutputStream out, MessageDigest md) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + name).openConnection();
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
