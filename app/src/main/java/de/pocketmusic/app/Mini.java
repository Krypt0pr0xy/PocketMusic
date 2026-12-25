package de.pocketmusic.app;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

/** Der laufende Titel am unteren Rand. Antippen oder hochwischen öffnet ihn groß, seitlich wischen wechselt den Titel. */
final class Mini implements Player.Listener {
    final FrameLayout view;
    private final Activity a;
    private final ImageView cover;
    private final TextView title, artist;
    private final ImageButton toggle;
    private final View line;
    private Track colorOf;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            position();
            Ui.MAIN.postDelayed(this, 1000);
        }
    };

    Mini(Activity a) {
        this.a = a;
        final Player p = Player.get();
        int s = Ui.dp(a, 8), key = Ui.dp(a, 44);
        view = new FrameLayout(a);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(s, s, s / 2, s);
        cover = Art.view(a, false);
        row.addView(cover, Ui.dp(a, 40), Ui.dp(a, 40));
        LinearLayout col = Ui.column(a);
        col.setPadding(s * 5 / 4, 0, s, 0);
        col.addView(title = Ui.oneLine(Ui.heading(Ui.text(a, "", 14, Ui.TEXT))));
        col.addView(artist = Ui.oneLine(Ui.plain(Ui.text(a, "", 12, Ui.MUTED))));
        row.addView(col, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        toggle = Ui.iconButton(a, R.drawable.ic_play, "Abspielen", Ui.TEXT, v -> p.toggle());
        row.addView(toggle, key, key);
        row.addView(Ui.iconButton(a, R.drawable.ic_next, "Weiter", Ui.TEXT, v -> p.next()), key, key);
        view.addView(row, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        line = new View(a);
        line.setBackgroundColor(Ui.ACCENT);
        line.setPivotX(0);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 2), Gravity.BOTTOM);
        l.leftMargin = l.rightMargin = s;
        view.addView(line, l);
        view.setOnClickListener(v -> NowPlayingActivity.open(a));
        view.setContentDescription("Läuft gerade");
        Swipe.on(view, p::next, p::prev, () -> NowPlayingActivity.open(a), null);
    }

    void start() {
        Player.get().addListener(this);
        onPlayerChanged();
        tick.run();
    }

    void stop() {
        Player.get().removeListener(this);
        Ui.MAIN.removeCallbacks(tick);
    }

    @Override
    public void onPlayerChanged() {
        Track t = Player.get().current();
        boolean hide = t == null || Guest.get().active(); // beim Mithören bestimmt der Gastgeber
        view.setVisibility(hide ? View.GONE : View.VISIBLE);
        if (hide) return;
        title.setText(t.display());
        artist.setText(t.artist);
        artist.setVisibility(t.artist.isEmpty() ? View.GONE : View.VISIBLE);
        Art.show(cover, t, false);
        if (!t.equals(colorOf)) {
            colorOf = t;
            Art.color(view, t, c -> {
                if (t.equals(colorOf)) view.setBackground(Ui.box(a, Ui.mix(Ui.SURFACE_PRESSED, Art.calm(c), 0.7f), Ui.TEXT));
            });
        }
        Ui.playing(toggle, Player.get().isPlaying(), Ui.TEXT);
        position();
    }

    private void position() {
        int dur = Player.get().dur();
        line.setScaleX(dur <= 0 ? 0 : Math.min(1, Player.get().pos() / (float) dur));
    }
}
