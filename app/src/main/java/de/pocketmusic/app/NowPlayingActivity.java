package de.pocketmusic.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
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

/** Der laufende Titel groß, in der Farbe seines Covers. Nach unten wischen schließt, seitlich wischen wechselt den Titel. */
public final class NowPlayingActivity extends BaseActivity {
    private ImageView cover;
    private TextView title, artist, pos, dur, sleep;
    private SeekBar seek;
    private ImageButton toggle, shuffle, repeat, favorite;
    private boolean dragging;
    private Track coverOf;
    private long coverEdited;
    private int top;
    private ValueAnimator fade;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updatePosition();
            Ui.MAIN.postDelayed(this, 500);
        }
    };

    static void open(Activity a) {
        a.startActivity(new Intent(a, NowPlayingActivity.class));
        a.overridePendingTransition(R.anim.up, R.anim.stay);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.stay, R.anim.down);
    }

    @Override protected boolean fillFirst() { return true; }

    /** Hält das Cover quadratisch und mittig, egal wie viel Platz bleibt. */
    private static final class Square extends FrameLayout {
        Square(Context c) { super(c); }

        @Override
        protected void onMeasure(int w, int h) {
            super.onMeasure(w, h);
            int s = Math.min(getMeasuredWidth(), getMeasuredHeight());
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final Player p = Player.get();
        int s = Ui.dp(this, 8), key = Ui.dp(this, 48);
        page = root = Ui.column(this);
        root.setPadding(s * 3, s / 2, s * 3, s);
        setContentView(root);

        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(Ui.iconButton(this, R.drawable.ic_down, "Schließen", Ui.TEXT, v -> finish()), key, key);
        TextView head = Ui.oneLine(Ui.plain(Ui.text(this, "Läuft gerade", 13, Ui.TEXT)));
        head.setGravity(Gravity.CENTER);
        bar.addView(head, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        bar.addView(Ui.iconButton(this, R.drawable.ic_more, "Mehr", Ui.TEXT, v -> menu()), key, key);
        LinearLayout.LayoutParams edge = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        edge.leftMargin = edge.rightMargin = -s * 3 / 2;
        root.addView(bar, edge);

        Square square = new Square(this);
        square.setPadding(0, s, 0, s);
        cover = Art.view(this, false);
        cover.setElevation(s);
        square.addView(cover, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        square.setClipToPadding(false);
        square.setClipChildren(false);
        fill(square);
        Swipe.on(square, p::next, p::prev, null, this::finish);
        Swipe.on(bar, null, null, null, this::finish);

        LinearLayout names = Ui.column(this);
        names.addView(title = Ui.oneLine(Ui.heading(Ui.text(this, "", 22, Ui.TEXT))));
        names.addView(artist = Ui.oneLine(Ui.plain(Ui.text(this, "", 16, Ui.MUTED))));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, s, 0, 0);
        line.addView(names, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        favorite = Ui.iconButton(this, R.drawable.ic_favorite_border, "Favorit", Ui.TEXT, v -> {
            p.toggleFavorite(p.current());
            v.setScaleX(0.6f);
            v.setScaleY(0.6f);
            v.animate().scaleX(1).scaleY(1).setDuration(220).start();
        });
        line.addView(favorite, key, key);
        ((LinearLayout.LayoutParams) favorite.getLayoutParams()).rightMargin = -s * 3 / 2;
        line.setClipToPadding(false);
        root.addView(line);

        seek = Ui.seekBar(this);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.TEXT));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.TEXT));
        seek.setPadding(s, 0, s, 0);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 40));
        sp.leftMargin = sp.rightMargin = -s;
        root.addView(seek, sp);
        pos = Ui.plain(Ui.text(this, "0:00", 12, Ui.MUTED));
        dur = Ui.plain(Ui.text(this, "0:00", 12, Ui.MUTED));
        dur.setGravity(Gravity.RIGHT);
        sleep = Ui.oneLine(Ui.plain(Ui.text(this, "", 12, Ui.MUTED)));
        sleep.setGravity(Gravity.CENTER);
        LinearLayout times = Ui.row(this, pos, sleep, dur);
        ((LinearLayout.LayoutParams) sleep.getLayoutParams()).weight = 4;
        root.addView(times);

        shuffle = Ui.iconButton(this, R.drawable.ic_shuffle, "Zufall", Ui.TEXT, v -> {
            if (Player.talk(p.current())) p.skip(-15);
            else p.toggleShuffle();
        });
        repeat = Ui.iconButton(this, R.drawable.ic_repeat, "Wiederholen", Ui.TEXT, v -> {
            if (p.current() != null && p.current().live) Recorder.get().toggle(p.current());
            else if (Player.talk(p.current())) p.skip(30);
            else p.toggleRepeat();
        });
        toggle = Ui.roundButton(this, R.drawable.ic_play, "Abspielen", true, v -> p.toggle());
        ImageButton prev = Ui.iconButton(this, R.drawable.ic_prev, "Zurück", Ui.TEXT, v -> p.prev());
        ImageButton next = Ui.iconButton(this, R.drawable.ic_next, "Weiter", Ui.TEXT, v -> p.next());
        for (ImageButton x : new ImageButton[]{prev, next, toggle}) {
            x.setScaleType(ImageView.ScaleType.FIT_CENTER);
            x.setPadding(s * 5 / 4, s * 5 / 4, s * 5 / 4, s * 5 / 4);
        }
        toggle.setPadding(s * 2, s * 2, s * 2, s * 2);
        LinearLayout keys = spread(shuffle, prev, toggle, next, repeat);
        int big = Ui.dp(this, 68);
        toggle.getLayoutParams().width = toggle.getLayoutParams().height = big;
        prev.getLayoutParams().width = prev.getLayoutParams().height = next.getLayoutParams().width = next.getLayoutParams().height = Ui.dp(this, 56);
        keys.setPadding(0, s, 0, s);
        root.addView(keys);

        root.addView(spread(
                Ui.iconButton(this, R.drawable.ic_sleep, "Einschlaf-Timer", Ui.MUTED, v -> sleepDialog()),
                Ui.iconButton(this, R.drawable.ic_lyrics, "Songtext", Ui.MUTED, v -> open(LyricsActivity.class)),
                Ui.iconButton(this, R.drawable.ic_group, "Gemeinsam hören", Ui.MUTED, v -> open(PartyActivity.class)),
                Ui.iconButton(this, R.drawable.ic_share, "Teilen", Ui.MUTED, v -> {
                    if (p.current() != null) Share.tracks(this, Collections.singletonList(p.current()));
                }),
                Ui.iconButton(this, R.drawable.ic_playlist, "Warteschlange", Ui.MUTED, v -> open(QueueActivity.class))));
        paint(top = Ui.mix(Ui.BG, Ui.SURFACE_PRESSED, 0.5f));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar x, int v, boolean user) { if (user) pos.setText(Ui.time(v)); }
            @Override public void onStartTrackingTouch(SeekBar x) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar x) {
                dragging = false;
                p.seek(x.getProgress());
            }
        });
    }

    /** Knöpfe über die ganze Breite verteilt, die äußeren am Rand */
    private LinearLayout spread(View... views) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        int size = Ui.dp(this, 48);
        for (int i = 0; i < views.length; i++) {
            if (i > 0) l.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            l.addView(views[i], size, size);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.leftMargin = p.rightMargin = -Ui.dp(this, 12);
        l.setLayoutParams(p);
        return l;
    }

    private void paint(int color) {
        root.setBackground(Ui.fade(color));
        statusBar(color);
    }

    /** Blendet den Hintergrund zur Farbe des neuen Covers über. */
    @Override
    protected void tint(int color) {
        final int from = top, to = Art.calm(color);
        if (from == to) return;
        if (fade != null) fade.cancel();
        fade = ValueAnimator.ofFloat(0, 1).setDuration(400);
        fade.addUpdateListener(a -> paint(top = Ui.mix(from, to, (float) a.getAnimatedValue())));
        fade.start();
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
        if (Recorder.get().station() != null) extra = "● Aufnahme " + Ui.time(Recorder.get().seconds()) + (extra.isEmpty() ? "" : "  ·  " + extra);
        sleep.setText(extra);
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
        artist.setText(t == null ? "" : t.artist.isEmpty() && !t.live ? "Unbekannter Interpret" : t.artist);
        Ui.playing(toggle, p.isPlaying());
        shuffle.setImageDrawable(Ui.icon(this, R.drawable.ic_shuffle, p.shuffle() ? Ui.ACCENT : Ui.TEXT));
        shuffle.setContentDescription(p.shuffle() ? "Zufall ist an" : "Zufall ist aus");
        repeat.setImageDrawable(Ui.icon(this, p.repeat() == Player.ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat, p.repeat() == Player.OFF ? Ui.TEXT : Ui.ACCENT));
        repeat.setContentDescription(Player.REPEAT[p.repeat()]);
        if (Player.talk(t)) {
            shuffle.setImageDrawable(new Jump(this, -15, Ui.TEXT));
            shuffle.setContentDescription("15 Sekunden zurück");
            repeat.setImageDrawable(new Jump(this, 30, Ui.TEXT));
            repeat.setContentDescription("30 Sekunden vor");
        }
        shuffle.setVisibility(t != null && t.live ? View.INVISIBLE : View.VISIBLE);
        if (t != null && t.live) {
            boolean rec = Recorder.get().station() != null;
            repeat.setImageDrawable(Ui.icon(this, rec ? R.drawable.ic_stop : R.drawable.ic_record, Theme.current(this).bad));
            repeat.setContentDescription(rec ? "Aufnahme beenden" : "Radio aufnehmen");
        }
        boolean liked = Player.isFavorite(t);
        favorite.setVisibility(t == null || Player.canFavor(t) ? View.VISIBLE : View.INVISIBLE);
        favorite.setImageDrawable(Ui.icon(this, liked ? R.drawable.ic_favorite : R.drawable.ic_favorite_border, liked ? Ui.ACCENT : Ui.TEXT));
        favorite.setContentDescription(liked ? "Aus den Favoriten entfernen" : "Zu den Favoriten");
        updatePosition();
        if (t == null ? coverOf != null : !t.equals(coverOf) || (t.file != null && coverEdited != Edits.cover(t).lastModified())) loadCover(t);
    }

    private void loadCover(final Track t) {
        coverOf = t;
        coverEdited = t == null || t.file == null ? 0 : Edits.cover(t).lastModified();
        Art.show(cover, t, true); // sofort da, danach in voller Größe
        tint(t == null ? Ui.SURFACE_PRESSED : Art.color(t));
        if (t == null || (t.file == null && !t.image.startsWith("http"))) return;
        new Thread(() -> {
            final Bitmap b = t.file == null ? Covers.fetch(t.image, 700) : Covers.load(this, t, 700);
            if (b == null) return;
            final int color = Art.color(b);
            Ui.MAIN.post(() -> {
                if (!t.equals(coverOf) || isDestroyed()) return;
                cover.setTag(null); // ein später fertiges kleines Bild ersetzt dieses nicht
                cover.setImageBitmap(b);
                tint(color);
            });
        }, "cover").start();
    }

    private static String speed(float s) { return String.format(java.util.Locale.GERMANY, "%.2f", s).replaceAll("0$", "") + "×"; }

    private void menu() {
        final Track t = Player.get().current();
        final boolean file = t != null && t.file != null;
        final List<String> names = new ArrayList<>(Arrays.asList("Gemeinsam hören", "Einschlaf-Timer", "Titel überblenden", "Equalizer"));
        if (Player.canSpeed()) names.add("Geschwindigkeit");
        if (t != null) names.add("Teilen");
        if (t != null && t.song) names.addAll(Arrays.asList("Mehr von diesem Künstler", "Künstler nicht mehr vorschlagen"));
        if (file) names.addAll(Arrays.asList("Ähnliche Lieder spielen", "Songtext", "Zu Playlist hinzufügen", "Angaben und Cover bearbeiten", "Titel löschen"));
        new AlertDialog.Builder(this).setItems(names.toArray(new String[0]), (d, i) -> {
            switch (names.get(i)) {
                case "Gemeinsam hören": startActivity(new Intent(this, PartyActivity.class)); break;
                case "Einschlaf-Timer": sleepDialog(); break;
                case "Titel überblenden": fadeDialog(); break;
                case "Equalizer": startActivity(new Intent(this, EqualizerActivity.class)); break;
                case "Geschwindigkeit": speedDialog(); break;
                case "Teilen": Share.tracks(this, Collections.singletonList(t)); break;
                case "Mehr von diesem Künstler": StyleActivity.artist(this, t); break;
                case "Künstler nicht mehr vorschlagen":
                    Discover.block(t);
                    Player.get().next();
                    break;
                case "Ähnliche Lieder spielen": Lists.playSimilar(this, t); break;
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

    private void fadeDialog() {
        String[] names = new String[Player.FADES.length];
        int now = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = Player.FADES[i] == 0 ? "Aus" : Player.FADES[i] + " Sekunden";
            if (Player.FADES[i] == Player.get().crossfade()) now = i;
        }
        new AlertDialog.Builder(this).setTitle("Titel überblenden").setSingleChoiceItems(names, now, (d, i) -> {
            Player.get().setCrossfade(Player.FADES[i]);
            d.dismiss();
        }).show();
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
