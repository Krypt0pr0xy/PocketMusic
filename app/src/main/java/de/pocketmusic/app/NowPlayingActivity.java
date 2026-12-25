package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class NowPlayingActivity extends BaseActivity {
    private ImageView cover;
    private TextView title, artist, pos, dur, sleep;
    private SeekBar seek;
    private ImageButton toggle;
    private Button shuffle, repeat, favorite;
    private boolean dragging;
    private Track coverOf;
    private long coverEdited;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updatePosition();
            Ui.MAIN.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Läuft gerade");
        action(R.drawable.ic_playlist, "Warteschlange", v -> startActivity(new Intent(this, QueueActivity.class)));
        action(R.drawable.ic_more, "Mehr", v -> menu());
        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cover.setImageDrawable(note());
        cover.setBackground(Ui.round(this, Ui.SURFACE));
        fill(cover);
        title = Ui.heading(Ui.text(this, "", 22, Ui.TEXT));
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        artist = Ui.oneLine(Ui.text(this, "", 16, Ui.MUTED));
        artist.setGravity(Gravity.CENTER);
        add(artist);
        seek = Ui.seekBar(this);
        seek.setMinimumHeight(Ui.dp(this, 48));
        root.addView(seek, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 48)));
        pos = Ui.text(this, "0:00", 14, Ui.MUTED);
        dur = Ui.text(this, "0:00", 14, Ui.MUTED);
        dur.setGravity(Gravity.RIGHT);
        add(Ui.row(this, pos, dur));
        Player p = Player.get();
        toggle = Ui.roundButton(this, R.drawable.ic_play, "Abspielen", true, v -> p.toggle());
        LinearLayout keys = new LinearLayout(this);
        keys.setGravity(Gravity.CENTER);
        int small = Ui.dp(this, 56), big = Ui.dp(this, 72);
        keys.addView(Ui.roundButton(this, R.drawable.ic_prev, "Zurück", false, v -> p.prev()), small, small);
        LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(big, big);
        mid.leftMargin = mid.rightMargin = Ui.dp(this, 24);
        keys.addView(toggle, mid);
        keys.addView(Ui.roundButton(this, R.drawable.ic_next, "Weiter", false, v -> p.next()), small, small);
        add(keys);
        sleep = Ui.text(this, "", 13, Ui.MUTED);
        sleep.setGravity(Gravity.CENTER);
        sleep.setVisibility(View.GONE);
        add(sleep);
        shuffle = Ui.chip(this, "Zufall", false, v -> p.toggleShuffle());
        repeat = Ui.chip(this, "Wiederholen", false, v -> p.toggleRepeat());
        favorite = Ui.chip(this, "Favorit", false, v -> {
            if (p.current() != null && p.current().url == null) Playlists.get().toggleFavorite(p.current().rel);
            onPlayerChanged();
        });
        root.addView(Ui.row(this, shuffle, repeat, favorite));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) pos.setText(Ui.time(v)); }
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                p.seek(s.getProgress());
            }
        });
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

    private void updatePosition() {
        Player p = Player.get();
        boolean live = p.current() != null && p.current().live;
        seek.setEnabled(!live);
        dur.setText(live ? "Live" : Ui.time(p.dur()));
        String extra = p.sleepAtEnd() ? "Stoppt nach diesem Titel" : p.sleepLeft() > 0 ? "Stoppt in " + p.sleepLeft() + " Min." : "";
        if (p.speed() != 1 && !live) extra = speed(p.speed()) + (extra.isEmpty() ? "" : "  ·  " + extra);
        sleep.setText(extra);
        sleep.setVisibility(extra.isEmpty() ? View.GONE : View.VISIBLE);
        if (dragging) return;
        seek.setMax(p.dur());
        seek.setProgress(p.pos());
        pos.setText(Ui.time(p.pos()));
    }

    @Override public void onLibraryChanged() { onPlayerChanged(); }

    @Override
    public void onPlayerChanged() {
        Player p = Player.get();
        Track t = p.current();
        title.setText(t == null ? "Nichts ausgewählt" : t.display());
        artist.setText(t == null ? "" : t.artist);
        Ui.playing(toggle, p.isPlaying());
        Ui.chip(shuffle, p.shuffle());
        Ui.chip(repeat, p.repeat() != Player.OFF);
        repeat.setText(new String[]{"Wiederholen", "Alle", "Einen"}[p.repeat()]);
        repeat.setContentDescription(Player.REPEAT[p.repeat()]);
        Ui.chip(favorite, t != null && Playlists.get().isFavorite(t.rel));
        updatePosition();
        if (t == null ? coverOf != null : !t.equals(coverOf) || coverEdited != Edits.cover(t).lastModified()) loadCover(t);
    }

    private Drawable note() { return Ui.icon(this, R.drawable.ic_note, Ui.SURFACE_PRESSED); }

    private void loadCover(final Track t) {
        coverOf = t;
        coverEdited = t == null ? 0 : Edits.cover(t).lastModified();
        cover.setImageDrawable(note());
        if (t == null || t.file == null) return;
        new Thread(() -> {
            final Bitmap b = Covers.load(this, t, 700);
            if (b != null) Ui.MAIN.post(() -> {
                if (t.equals(coverOf)) cover.setImageBitmap(b);
            });
        }, "cover").start();
    }

    private static String speed(float s) { return String.format(java.util.Locale.GERMANY, "%.2f", s).replaceAll("0$", "") + "×"; }

    private void menu() {
        final Track t = Player.get().current();
        final boolean file = t != null && t.file != null;
        final List<String> names = new ArrayList<>(Arrays.asList("Gemeinsam hören", "Einschlaf-Timer", "Equalizer"));
        if (Player.canSpeed()) names.add("Geschwindigkeit");
        if (t != null) names.add("Teilen");
        if (file) names.addAll(Arrays.asList("Songtext", "Zu Playlist hinzufügen", "Angaben und Cover bearbeiten", "Titel löschen"));
        new AlertDialog.Builder(this).setItems(names.toArray(new String[0]), (d, i) -> {
            switch (names.get(i)) {
                case "Gemeinsam hören": startActivity(new Intent(this, PartyActivity.class)); break;
                case "Einschlaf-Timer": sleepDialog(); break;
                case "Equalizer": startActivity(new Intent(this, EqualizerActivity.class)); break;
                case "Geschwindigkeit": speedDialog(); break;
                case "Teilen": Share.tracks(this, Collections.singletonList(t)); break;
                case "Songtext": startActivity(new Intent(this, LyricsActivity.class)); break;
                case "Zu Playlist hinzufügen": Dialogs.addToPlaylist(this, Collections.singletonList(t), () -> { }); break;
                case "Angaben und Cover bearbeiten": startActivity(new Intent(this, EditActivity.class).putExtra("id", t.id)); break;
                default: Dialogs.delete(this, Collections.singletonList(t), () -> { });
            }
        }).show();
    }

    private void sleepDialog() {
        final int[] minutes = {0, 10, 20, 30, 45, 60, 90, -1};
        String[] names = new String[minutes.length];
        for (int i = 0; i < names.length; i++) names[i] = minutes[i] == 0 ? "Aus" : minutes[i] < 0 ? "Nach diesem Titel" : "In " + minutes[i] + " Minuten";
        new AlertDialog.Builder(this).setTitle("Einschlaf-Timer").setItems(names, (d, i) -> Player.get().setSleep(minutes[i])).show();
    }

    private void speedDialog() {
        final float[] values = {0.75f, 1, 1.25f, 1.5f, 1.75f, 2};
        String[] names = new String[values.length];
        int now = 1;
        for (int i = 0; i < names.length; i++) {
            names[i] = speed(values[i]);
            if (values[i] == Player.get().speed()) now = i;
        }
        new AlertDialog.Builder(this).setTitle("Geschwindigkeit").setSingleChoiceItems(names, now, (d, i) -> {
            Player.get().setSpeed(values[i]);
            d.dismiss();
        }).show();
    }
}
