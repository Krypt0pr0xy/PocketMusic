package de.pocketmusic.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

import de.pocketmusic.app.Library.Track;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@SuppressWarnings("deprecation")
public final class VideoActivity extends Activity implements Player.VideoTarget {
    private static final int HIDE_MS = 3000;
    private Theme theme;
    private Track track;
    private VideoView view;
    private View top, bottom;
    private TextView pos, dur;
    private SeekBar seek;
    private Button toggle, unlock;
    private boolean prepared, dragging, locked, stopped;
    /** Soll laufen, sobald das Video (wieder) geladen ist */
    private boolean autoplay = true;
    private int resumeMs;
    private List<Cues.Cue> cues = new ArrayList<>();
    private boolean subs;
    private TextView subtitle;
    private final Runnable hide = () -> show(false);
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            update();
            Ui.MAIN.postDelayed(this, cues.isEmpty() ? 500 : 200);
        }
    };

    static Intent intent(Context c, Track t) { return new Intent(c, VideoActivity.class).putExtra("id", t.id); }

    @Override
    protected void onCreate(Bundle b) {
        // Bedienelemente liegen über dem Bild, daher immer die dunkle Variante
        theme = Theme.find(Theme.style(this), true);
        setTheme(theme.res);
        Ui.use(theme);
        super.onCreate(b);
        String id = getIntent().getStringExtra("id");
        track = id == null ? null : Library.get().byId(id);
        if (track == null) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        resumeMs = VideoStore.position(track.rel);
        build();
        view.setOnPreparedListener(m -> {
            prepared = true;
            if (resumeMs > 0) view.seekTo(resumeMs);
            if (autoplay) view.start();
            Player.get().videoStarted();
            show(true);
        });
        view.setOnCompletionListener(m -> {
            VideoStore.save(track.rel, 1, 1); // gesehen
            prepared = false;
            finish();
        });
        view.setOnErrorListener((m, what, extra) -> {
            Ui.toast(this, "„" + track.display() + "“ lässt sich nicht abspielen.");
            prepared = false;
            finish();
            return true;
        });
        Player.get().setVideo(this);
        view.setVideoPath(track.file.getAbsolutePath());
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new VideoView(this);
        root.addView(view, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        int p = Ui.dp(this, 12);
        TextView title = Ui.oneLine(Ui.heading(Ui.text(this, track.display(), 18, Ui.TEXT)));
        title.setBackgroundColor(0xAA000000);
        title.setPadding(p, p, p, p);
        LinearLayout head = new LinearLayout(this);
        head.setBackgroundColor(0xAA000000);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(title, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        title.setBackground(null);
        loadSubtitles();
        if (!cues.isEmpty()) {
            Button b = Ui.chip(this, "Untertitel", subs, null);
            b.setOnClickListener(v -> {
                subs = !subs;
                getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("subs", subs).apply();
                Ui.chip(b, subs);
                show(true);
            });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.dp(this, 112), Ui.WRAP);
            l.rightMargin = p;
            head.addView(b, l);
        }
        subtitle = Ui.text(this, "", 20, 0xFFFFFFFF);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setShadowLayer(Ui.dp(this, 3), 0, 0, 0xFF000000);
        FrameLayout.LayoutParams s = new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM);
        s.setMargins(p * 2, 0, p * 2, p * 2);
        root.addView(subtitle, s);
        top = head;
        root.addView(top, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.TOP));

        LinearLayout bar = Ui.column(this);
        bar.setBackgroundColor(0xAA000000);
        bar.setPadding(p, 0, p, p);
        bar.setClickable(true);
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(pos = Ui.text(this, "0:00", 14, Ui.TEXT));
        line.addView(seek = Ui.seekBar(this), new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        line.addView(dur = Ui.text(this, "0:00", 14, Ui.TEXT));
        bar.addView(line);
        toggle = Ui.button(this, "Pause", true, v -> videoToggle());
        bar.addView(Ui.row(this, Ui.button(this, "−10 s", false, v -> skip(-10)), toggle,
                Ui.button(this, "+10 s", false, v -> skip(10)),
                Ui.button(this, "Sperren", false, v -> {
                    locked = true;
                    show(true);
                })));
        bottom = bar;
        root.addView(bottom, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM));

        unlock = Ui.button(this, "Gesperrt – zum Entsperren lange drücken", false, null);
        unlock.setPadding(p * 2, p, p * 2, p);
        unlock.setOnClickListener(v -> show(true));
        unlock.setOnLongClickListener(v -> {
            locked = false;
            show(true);
            return true;
        });
        FrameLayout.LayoutParams up = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        up.bottomMargin = p * 2;
        root.addView(unlock, up);

        root.setOnClickListener(v -> show((locked ? unlock : bottom).getVisibility() != View.VISIBLE));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) pos.setText(Ui.time(v)); }
            @Override public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
                Ui.MAIN.removeCallbacks(hide);
            }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                videoSeek(s.getProgress());
                show(true);
            }
        });
        setContentView(root);
        show(true);
    }

    /** Bedienelemente zeigen; nach 3 Sekunden verschwinden sie wieder. */
    private void show(boolean on) {
        Ui.MAIN.removeCallbacks(hide);
        top.setVisibility(on && !locked ? View.VISIBLE : View.GONE);
        bottom.setVisibility(on && !locked ? View.VISIBLE : View.GONE);
        unlock.setVisibility(on && locked ? View.VISIBLE : View.GONE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        update();
        if (on) Ui.MAIN.postDelayed(hide, HIDE_MS);
    }

    private void loadSubtitles() {
        subs = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("subs", true);
        for (String e : new String[]{"srt", "vtt"}) {
            File f = Library.side(track, e);
            if (f == null || !cues.isEmpty()) continue;
            try {
                cues = Cues.subtitles(Json.text(new FileInputStream(f), 2 << 20));
            } catch (IOException x) {
                android.util.Log.w("PocketMusic", "Untertitel unlesbar", x);
            }
        }
    }

    private void update() {
        String text = subs && prepared ? Cues.subtitle(cues, view.getCurrentPosition()) : "";
        if (!text.contentEquals(subtitle.getText())) subtitle.setText(text);
        subtitle.setTranslationY(bottom.getVisibility() == View.VISIBLE ? -bottom.getHeight() : 0);
        toggle.setText(videoPlaying() ? "Pause" : "Abspielen");
        dur.setText(Ui.time(videoDur()));
        if (dragging) return;
        seek.setMax(videoDur());
        seek.setProgress(videoPos());
        pos.setText(Ui.time(videoPos()));
    }

    private void skip(int sec) {
        videoSeek(videoPos() + sec);
        show(true);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getStringExtra("id") == null || i.getStringExtra("id").equals(track.id)) return;
        savePosition();
        prepared = false;
        finish();
        startActivity(new Intent(i).setFlags(0));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.use(theme);
        if (track == null) return;
        if (stopped) {
            stopped = false;
            if (prepared && autoplay) view.start(); // Oberfläche blieb erhalten, z. B. nach einem Dialog
        }
        tick.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (track == null) return;
        Ui.MAIN.removeCallbacks(tick);
        if (prepared) {
            autoplay = view.isPlaying();
            savePosition();
            view.pause();
        }
        stopped = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        prepared = false; // die Videofläche geht verloren, danach wird neu geladen
    }

    @Override
    protected void onDestroy() {
        Ui.MAIN.removeCallbacks(hide);
        Player.get().clearVideo(this);
        super.onDestroy();
    }

    private void savePosition() {
        if (!prepared) return;
        resumeMs = view.getCurrentPosition();
        VideoStore.save(track.rel, resumeMs, view.getDuration());
    }

    @Override
    public void onBackPressed() {
        if (locked) show(true);
        else super.onBackPressed();
    }

    // ---- Steuerung, auch über den Browser

    @Override public Track videoTrack() { return track; }
    @Override public boolean videoPlaying() { return prepared && view.isPlaying(); }
    @Override public int videoPos() { return prepared ? view.getCurrentPosition() / 1000 : resumeMs / 1000; }
    @Override public int videoDur() { return prepared ? Math.max(0, view.getDuration() / 1000) : track.dur; }

    @Override
    public void videoToggle() {
        if (!prepared) return;
        if (view.isPlaying()) {
            view.pause();
            savePosition();
        } else {
            view.start();
        }
        show(true);
        Player.get().videoChanged();
    }

    @Override
    public void videoSeek(int sec) {
        if (!prepared) return;
        view.seekTo(Math.max(0, Math.min(sec, videoDur())) * 1000);
        update();
    }

    @Override
    public void videoClose() {
        savePosition();
        finish();
    }
}
