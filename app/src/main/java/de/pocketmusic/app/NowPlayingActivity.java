package de.pocketmusic.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

public final class NowPlayingActivity extends BaseActivity {
    private ImageView cover;
    private TextView title, artist, pos, dur;
    private SeekBar seek;
    private Button toggle, shuffle, repeat, favorite;
    private boolean dragging;
    private Track coverOf;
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
        screen(null);
        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cover.setImageDrawable(note());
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
        toggle = Ui.button(this, "Pause", true, v -> p.toggle());
        add(Ui.row(this, Ui.button(this, "Zurück", false, v -> p.prev()), toggle,
                Ui.button(this, "Weiter", false, v -> p.next())));
        shuffle = Ui.button(this, "Zufall", false, v -> p.toggleShuffle());
        repeat = Ui.button(this, "Wiederholen", false, v -> p.toggleRepeat());
        favorite = Ui.button(this, "Favorit", false, v -> {
            if (p.current() != null) Playlists.get().toggleFavorite(p.current().rel);
            onPlayerChanged();
        });
        for (Button x : new Button[]{shuffle, repeat, favorite}) x.setTextSize(14);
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
        dur.setText(Ui.time(p.dur()));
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
        toggle.setText(p.isPlaying() ? "Pause" : "Abspielen");
        Ui.style(shuffle, p.shuffle());
        Ui.style(repeat, p.repeat());
        Ui.style(favorite, t != null && Playlists.get().isFavorite(t.rel));
        updatePosition();
        if (t == null ? coverOf != null : !t.equals(coverOf)) loadCover(t);
    }

    private Drawable note() {
        Drawable d = getDrawable(R.drawable.ic_note).mutate();
        d.setTint(Ui.SURFACE_PRESSED);
        return d;
    }

    private void loadCover(final Track t) {
        coverOf = t;
        cover.setImageDrawable(note());
        if (t == null) return;
        new Thread(() -> {
            final Bitmap b = cover(t);
            if (b != null) Ui.MAIN.post(() -> {
                if (t.equals(coverOf)) cover.setImageBitmap(b);
            });
        }, "cover").start();
    }

    private static Bitmap cover(Track t) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(t.file.getAbsolutePath());
            byte[] d = r.getEmbeddedPicture();
            if (d == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= 700) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o);
        } catch (RuntimeException e) {
            return null;
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
    }
}
