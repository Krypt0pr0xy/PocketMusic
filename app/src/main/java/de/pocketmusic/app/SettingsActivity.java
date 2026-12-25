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
        add(new Storage(this, true).view);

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
        final int[] secs = {0, 3, 6, 10};
        final android.widget.Button[] fade = new android.widget.Button[secs.length];
        for (int i = 0; i < secs.length; i++) {
            final int n = i;
            fade[i] = Ui.chip(this, secs[i] == 0 ? "Aus" : secs[i] + " s", secs[i] == Player.get().crossfade(), x -> {
                Player.get().setCrossfade(secs[n]);
                for (int k = 0; k < secs.length; k++) Ui.chip(fade[k], k == n);
            });
        }
        add(Ui.row(this, fade));
        add(Ui.button(this, "Equalizer", false, x -> startActivity(new Intent(this, EqualizerActivity.class))));

        label("Updates (installiert: " + BuildConfig.VERSION_NAME + ")");
        add(Ui.toggle(this, "Automatisch suchen", Updater.auto(this), on -> Updater.setAuto(this, on)));
        add(Ui.button(this, "Jetzt nach Update suchen", false, x -> Updater.check(this, true)));

        label("Handy");
        add(Ui.button(this, "Android-Einstellungen", false, x -> startActivity(new Intent(Settings.ACTION_SETTINGS))));
    }

    private void label(String s) { add(Ui.section(this, s)); }
}
