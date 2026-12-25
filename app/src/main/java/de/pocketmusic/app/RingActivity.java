package de.pocketmusic.app;

import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Der klingelnde Wecker, auch über dem Sperrbildschirm */
public final class RingActivity extends BaseActivity {
    private TextView time, title;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            time.setText(new SimpleDateFormat("HH:mm", Locale.GERMANY).format(new Date()));
            Ui.MAIN.postDelayed(this, 1000);
        }
    };

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        screen("Wecker");
        time = Ui.heading(Ui.text(this, "", 84, Ui.TEXT));
        time.setGravity(Gravity.CENTER);
        root.addView(new View(this), new android.widget.LinearLayout.LayoutParams(1, 0, 1));
        add(time);
        title = add(Ui.text(this, "", 18, Ui.MUTED));
        title.setGravity(Gravity.CENTER);
        root.addView(new View(this), new android.widget.LinearLayout.LayoutParams(1, 0, 1));
        View snooze = add(Ui.button(this, Alarm.SNOOZE_MIN + " Minuten schlummern", true, v -> {
            Alarm.snooze(this);
            finish();
        }));
        snooze.setMinimumHeight(Ui.dp(this, 88));
        add(Ui.button(this, "Aufstehen, Musik weiterlaufen lassen", false, v -> {
            Alarm.keep(this);
            finish();
        }));
        add(Ui.button(this, "Stopp", false, v -> {
            Alarm.stop(this);
            finish();
        }));
    }

    @Override
    public void onLibraryChanged() {
        if (!Alarm.ringing()) finish();
    }

    @Override
    public void onPlayerChanged() {
        Track t = Player.get().current();
        title.setText(t == null ? "" : t.display() + (t.artist.isEmpty() || t.live ? "" : "\n" + t.artist));
    }

    @Override
    protected void onResume() {
        super.onResume();
        tick.run();
    }

    @Override
    protected void onPause() {
        Ui.MAIN.removeCallbacks(tick);
        super.onPause();
    }
}
