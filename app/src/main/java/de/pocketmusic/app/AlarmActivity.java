package de.pocketmusic.app;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Wecker stellen */
public final class AlarmActivity extends BaseActivity {
    private static final String[] DAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};
    private final Button[] days = new Button[DAYS.length];
    private SharedPreferences prefs;
    private TextView time, info;
    private Button source, allow;
    private Switch on;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Alarm.prefs(this);
        scrollScreen("Wecker");
        time = Ui.heading(Ui.text(this, "", 72, Ui.TEXT));
        time.setGravity(Gravity.CENTER);
        time.setOnClickListener(v -> new TimePickerDialog(this, (p, h, m) -> set(prefs.edit().putInt("time", h * 60 + m).putBoolean("on", true)),
                Alarm.time(this) / 60, Alarm.time(this) % 60, true).show());
        add(time);
        on = add(Ui.toggle(this, "Wecker ist an", Alarm.on(this), v -> {
            if (v != Alarm.on(this)) set(prefs.edit().putBoolean("on", v));
        }));
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < DAYS.length; i++) {
            final int n = i;
            days[i] = Ui.chip(this, DAYS[i], false, v -> set(prefs.edit().putInt("days", Alarm.days(this) ^ 1 << n)));
            days[i].setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.WRAP, 1);
            if (i > 0) p.leftMargin = Ui.dp(this, 4);
            row.addView(days[i], p);
        }
        add(row);
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        allow = add(Ui.button(this, "Wecker in Android erlauben", true, v -> {
            if (android.os.Build.VERSION.SDK_INT >= 31) startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName())));
        }));
        add(Ui.section(this, "Weckt mit"));
        source = add(Ui.button(this, "", false, v -> pick()));
        add(Ui.section(this, "Lautstärke"));
        SeekBar bar = Ui.seekBar(this);
        bar.setMax(90);
        bar.setProgress(Alarm.volume(this) - 10);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int v, boolean user) { if (user) prefs.edit().putInt("volume", v + 10).apply(); }
            @Override public void onStartTrackingTouch(SeekBar x) {}
            @Override public void onStopTrackingTouch(SeekBar x) {}
        });
        add(bar);
        add(Ui.text(this, "Wird langsam lauter. Ohne Internet oder Musik klingelt der Weckton des Handys. Das Handy muss eingeschaltet sein.", 14, Ui.MUTED));
        add(Ui.button(this, "Ausprobieren", false, v -> {
            boolean was = Alarm.on(this);
            Alarm.ring(getApplicationContext());
            set(prefs.edit().putBoolean("on", was));
            open(RingActivity.class);
        }));
    }

    private void set(SharedPreferences.Editor e) {
        e.remove("snooze").apply();
        Alarm.schedule(this);
        show();
    }

    private void pick() {
        final List<String> keys = new ArrayList<>(), names = new ArrayList<>();
        keys.add("songs");
        for (Playlists.Playlist p : Playlists.get().all()) if (!Playlists.get().tracks(p).isEmpty()) keys.add("list:" + p.name);
        keys.add("auto:top");
        for (String k : keys) names.add(Lists.title(k));
        for (Library.Track t : Radio.get().stations()) {
            keys.add("radio:" + t.url);
            names.add("Radio: " + t.name);
        }
        new AlertDialog.Builder(this).setTitle("Weckt mit").setItems(names.toArray(new String[0]), (d, i) -> set(prefs.edit().putString("source", keys.get(i)))).show();
    }

    private void show() {
        int t = Alarm.time(this), d = Alarm.days(this);
        time.setText(String.format(Locale.US, "%02d:%02d", t / 60, t % 60));
        time.setAlpha(Alarm.on(this) ? 1 : 0.5f);
        on.setChecked(Alarm.on(this));
        for (int i = 0; i < days.length; i++) Ui.chip(days[i], (d >> i & 1) == 1);
        String s = Alarm.source(this);
        Library.Track r = s.startsWith("radio:") ? Radio.get().find(s.substring(6)) : null;
        source.setText(r != null ? "Radio: " + r.name : Lists.title(s.startsWith("radio:") ? "songs" : s));
        long at = Alarm.schedule(this);
        boolean ok = Alarm.allowed(this);
        allow.setVisibility(ok ? android.view.View.GONE : android.view.View.VISIBLE);
        info.setText(!ok ? "Android erlaubt der App noch keinen Wecker." : at == 0 ? "Aus" : "Klingelt am " + new SimpleDateFormat("EEEE, d. MMMM 'um' HH:mm", Locale.GERMANY).format(new Date(at)) + (d == 0 ? ", einmalig." : "."));
    }

    @Override
    protected void onResume() {
        super.onResume();
        show();
    }
}
