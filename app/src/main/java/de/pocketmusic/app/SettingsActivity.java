package de.pocketmusic.app;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;

public final class SettingsActivity extends BaseActivity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scrollScreen("Einstellungen");

        label("Speicher");
        View st = add(new Storage(this, true).view);
        st.setOnClickListener(x -> open(CleanActivity.class));
        add(Ui.button(this, "Aufräumen", false, x -> open(CleanActivity.class)));

        label("Design");
        View[] v = new View[Theme.STYLES.length];
        for (int i = 0; i < v.length; i++) {
            final String s = Theme.STYLES[i];
            v[i] = Ui.chip(this, s, s.equals(Theme.style(this)), x -> {
                Theme.setStyle(this, s);
                recreate();
            });
        }
        add(Ui.row(this, v[0], v[1], v[2]));
        add(Ui.row(this, v[3], v[4]));

        label("Helligkeit");
        v = new View[Theme.MODES.length];
        for (int i = 0; i < v.length; i++) {
            final int m = i;
            v[i] = Ui.chip(this, Theme.MODES[i], m == Theme.mode(this), x -> {
                Theme.setMode(this, m);
                recreate();
            });
        }
        add(Ui.row(this, v));

        label("Titel überblenden");
        final int[] secs = Player.FADES;
        final android.widget.Button[] fade = new android.widget.Button[secs.length];
        for (int i = 0; i < secs.length; i++) {
            final int n = i;
            fade[i] = Ui.chip(this, secs[i] == 0 ? "Aus" : secs[i] + " s", secs[i] == Player.get().crossfade(), x -> {
                Player.get().setCrossfade(secs[n]);
                for (int k = 0; k < secs.length; k++) Ui.chip(fade[k], k == n);
            });
        }
        add(Ui.row(this, fade));
        add(Ui.text(this, "Das Lied wird am Ende leiser, das nächste mischt sich schon dazu. Nicht bei Podcasts und beim gemeinsamen Hören.", 14, Ui.MUTED));
        add(Ui.toggle(this, "Gleiche Lautstärke für alle Lieder", Loudness.on(), Loudness::setOn));
        add(Ui.text(this, "Misst jedes Lied und spielt laute leiser.", 14, Ui.MUTED));
        add(Ui.button(this, "Equalizer", false, x -> startActivity(new Intent(this, EqualizerActivity.class))));

        label("Wecker");
        add(Ui.button(this, "Wecker stellen", false, x -> open(AlarmActivity.class)));

        label("Sicherung");
        add(Ui.text(this, "Playlists, Favoriten, Sender, Podcast-Abos, Namen, Cover und Einstellungen als Datei, zum Beispiel für ein neues Handy. Die Musik selbst ist nicht dabei; übertrage sie am besten vorher.", 14, Ui.MUTED));
        add(Ui.row(this, Ui.button(this, "Sichern", false, x -> choose(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").putExtra(Intent.EXTRA_TITLE,
                "PocketMusic Sicherung " + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".zip"), 1)),
                Ui.button(this, "Zurückholen", false, x -> choose(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), 2))));

        label("Updates (installiert: " + BuildConfig.VERSION_NAME + ")");
        add(Ui.toggle(this, "Automatisch suchen", Updater.auto(this), on -> Updater.setAuto(this, on)));
        add(Ui.button(this, "Jetzt nach Update suchen", false, x -> Updater.check(this, true)));

        label("Handy");
        add(Ui.button(this, "Android-Einstellungen", false, x -> startActivity(new Intent(Settings.ACTION_SETTINGS))));
    }

    private void choose(Intent i, int code) {
        try {
            startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE), code);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(this, "Auf diesem Handy gibt es keine Dateiauswahl.");
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        final android.net.Uri u = result == RESULT_OK && data != null ? data.getData() : null;
        if (u == null) return;
        if (code == 1) backup(u, true);
        else if (code == 2) Dialogs.confirm(this, "Sicherung zurückholen? Sie ersetzt Playlists, Sender, Abos, Namen und Einstellungen auf diesem Handy.", "Ersetzen", () -> backup(u, false));
    }

    private void backup(final android.net.Uri u, final boolean write) {
        final android.content.Context c = getApplicationContext();
        Ui.toast(c, write ? "Sichert …" : "Holt zurück …");
        new Thread(() -> {
            try {
                if (write) Backup.write(c, c.getContentResolver().openOutputStream(u));
                else Backup.read(c, c.getContentResolver().openInputStream(u));
                Ui.toast(c, write ? "Gesichert." : "Alles ist wieder da.");
                Ui.MAIN.post(() -> {
                    if (!write && !isFinishing() && !isDestroyed()) recreate();
                });
            } catch (Library.StoreException e) {
                Ui.toast(c, e.getMessage());
            } catch (java.io.IOException | RuntimeException e) {
                android.util.Log.w("PocketMusic", "Sicherung fehlgeschlagen", e);
                Ui.toast(c, write ? "Das Sichern ist fehlgeschlagen." : "Das ist keine lesbare Sicherung von PocketMusic.");
            }
        }, "backup").start();
    }

    private void label(String s) { add(Ui.section(this, s)); }
}
