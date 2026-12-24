package de.pocketmusic.app;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Switch;

public final class SettingsActivity extends BaseActivity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scrollScreen("Einstellungen");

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

        label("Updates (installiert: " + BuildConfig.VERSION_NAME + ")");
        Switch auto = add(new Switch(this));
        auto.setText("Automatisch suchen");
        auto.setTextSize(16);
        auto.setTextColor(Ui.TEXT);
        auto.setMinimumHeight(Ui.dp(this, 48));
        auto.setChecked(Updater.auto(this));
        auto.setOnCheckedChangeListener((x, on) -> Updater.setAuto(this, on));
        add(Ui.button(this, "Jetzt nach Update suchen", false, x -> Updater.check(this, true)));

        label("Handy");
        add(Ui.button(this, "Android-Einstellungen", false, x -> startActivity(new Intent(Settings.ACTION_SETTINGS))));
    }

    private void label(String s) { add(Ui.section(this, s)); }
}
