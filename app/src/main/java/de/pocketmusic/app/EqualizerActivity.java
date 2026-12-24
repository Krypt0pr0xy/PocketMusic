package de.pocketmusic.app;

import android.media.audiofx.Equalizer;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;

import java.util.Locale;

public final class EqualizerActivity extends BaseActivity {
    private LinearLayout body;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scrollScreen("Equalizer");
        Switch on = add(Ui.toggle(this, "Equalizer einschalten", Effects.on(), v -> {
            Effects.setOn(v);
            show();
        }));
        on.setContentDescription("Equalizer einschalten");
        body = add(Ui.column(this));
        show();
    }

    private void show() {
        body.removeAllViews();
        if (!Effects.on()) return;
        final Equalizer eq = Effects.equalizer();
        if (eq == null) {
            body.addView(Ui.text(this, "Dieses Handy bietet keinen Equalizer an.", 14, Ui.MUTED));
            return;
        }
        try {
            int presets = eq.getNumberOfPresets();
            if (presets > 0) body.addView(Ui.section(this, "Voreinstellung"));
            for (int i = 0; i < presets; i += 3) {
                View[] row = new View[3];
                for (int k = 0; k < 3; k++) {
                    final int n = i + k;
                    row[k] = n < presets ? Ui.chip(this, eq.getPresetName((short) n), false, v -> {
                        Effects.preset(n);
                        show();
                    }) : new View(this);
                }
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
                p.topMargin = Ui.dp(this, 8);
                body.addView(Ui.row(this, row), p);
            }
            body.addView(Ui.section(this, "Frequenzen"));
            final short[] range = eq.getBandLevelRange();
            for (short i = 0; i < eq.getNumberOfBands(); i++) {
                final short band = i;
                int hz = eq.getCenterFreq(band) / 1000;
                slider(hz >= 1000 ? String.format(Locale.GERMANY, "%.1f kHz", hz / 1000f) : hz + " Hz",
                        range[1] - range[0], Effects.level(band) - range[0], v -> Effects.setLevel(band, v + range[0]));
            }
        } catch (RuntimeException e) {
            android.util.Log.w("PocketMusic", "Equalizer nicht lesbar", e);
        }
        body.addView(Ui.section(this, "Bass"));
        slider("Verstärkung", 1000, Effects.bass(), Effects::setBass);
    }

    private void slider(String name, int max, int value, Ui.Callback<Integer> changed) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.addView(Ui.text(this, name, 14, Ui.TEXT), new LinearLayout.LayoutParams(Ui.dp(this, 88), Ui.WRAP));
        SeekBar s = Ui.seekBar(this);
        s.setContentDescription(name);
        s.setMax(max);
        s.setProgress(value);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int v, boolean user) { if (user) changed.run(v); }
            @Override public void onStartTrackingTouch(SeekBar x) {}
            @Override public void onStopTrackingTouch(SeekBar x) {}
        });
        row.addView(s, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        body.addView(row);
    }
}
