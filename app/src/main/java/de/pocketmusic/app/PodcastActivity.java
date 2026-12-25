package de.pocketmusic.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;
import de.pocketmusic.app.Podcasts.Podcast;

import java.io.IOException;
import java.util.Collections;

/** Folgen eines Podcasts: antippen hört direkt, der Pfeil rechts lädt auf das Handy. */
public final class PodcastActivity extends BaseActivity implements Downloader.Listener {
    private String url, title, image;
    private Podcasts.Feed feed;
    private RowAdapter<Track> adapter;
    private Button follow;
    private Switch auto;
    private TextView info;
    private ImageView cover;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (Downloader.get().current() != null) adapter.notifyDataSetChanged(); // Fortschritt
            Ui.MAIN.postDelayed(this, 1000);
        }
    };

    static Intent intent(Context c, Podcast p) {
        return new Intent(c, PodcastActivity.class).putExtra("url", p.url).putExtra("title", p.title).putExtra("image", p.image);
    }

    @Override protected int tab() { return SEARCH; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        url = String.valueOf(getIntent().getStringExtra("url"));
        title = String.valueOf(getIntent().getStringExtra("title"));
        image = getIntent().getStringExtra("image");
        if (image == null) image = "";
        screen("");
        action(R.drawable.ic_download, "Alle Downloads", v -> open(DownloadActivity.class));
        int s = Ui.dp(this, 8);
        LinearLayout head = Ui.column(this), row = new LinearLayout(this), col = Ui.column(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        cover = Art.view(this, false);
        row.addView(cover, Ui.dp(this, 112), Ui.dp(this, 112));
        col.setPadding(s * 2, 0, 0, 0);
        TextView t = Ui.heading(Ui.text(this, title, 20, Ui.TEXT));
        t.setMaxLines(3);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(t);
        follow = Ui.button(this, "", true, v -> follow());
        LinearLayout.LayoutParams f = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        f.topMargin = s;
        col.addView(follow, f);
        row.addView(col, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        head.addView(row);
        auto = Ui.toggle(this, "Neue Folgen automatisch laden (WLAN)", false, on -> {
            Podcast p = Podcasts.get().find(url);
            if (p == null || p.auto == on) return;
            p.auto = on;
            if (on && feed != null && !feed.episodes.isEmpty()) p.seen = feed.episodes.get(0).url;
            Podcasts.get().save();
        });
        head.addView(auto);
        info = Ui.text(this, "Lädt die Folgen …", 14, Ui.MUTED);
        info.setPadding(0, s, 0, s);
        head.addView(info);
        ListView list = fill(Ui.list(this));
        list.addHeaderView(head, null, false);
        list.setFastScrollEnabled(false);
        adapter = new RowAdapter<Track>(this, RowAdapter.PLAIN) {
            @Override
            void bind(Track e, Holder h) {
                Track file = Podcasts.file(PodcastActivity.this, e);
                Downloader.Item d = file != null ? null : Downloader.get().find(e.url);
                Track now = Player.get().current();
                h.title.setText(e.display());
                h.title.setTextColor(e.equals(now) || (file != null && file.equals(now)) ? Ui.ACCENT : Ui.TEXT);
                String state = file != null ? "Auf dem Handy" : d == null || d.state == Downloader.DONE ? "" : d.state == Downloader.WAIT ? "Wartet"
                        : d.state == Downloader.ERROR ? d.error : d.size > 0 ? "Lädt " + d.got * 100 / d.size + " %" : "Lädt …";
                String time = e.dur > 0 ? Ui.time(e.dur) : "";
                h.sub.setText(time + (time.isEmpty() || state.isEmpty() ? "" : "  ·  ") + state);
                boolean busy = d != null && d.active();
                h.icon(file != null ? R.drawable.ic_check : busy ? R.drawable.ic_close : R.drawable.ic_download,
                        file != null ? "Ist auf dem Handy" : busy ? "Download abbrechen" : "Auf das Handy laden", file != null ? Ui.ACCENT : Ui.TEXT);
            }
        };
        adapter.more = this::load;
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            Object o = p.getItemAtPosition(i);
            if (o != null) play((Track) o);
        });
        update();
        load();
    }

    /** Geladene Folgen vom Handy, andere direkt aus dem Internet */
    private void play(final Track e) {
        Track file = Podcasts.file(this, e);
        if (file != null || !Srf.match(e.url)) {
            start(file != null ? file : e);
            return;
        }
        Ui.toast(this, "Öffnet die Folge …");
        new Thread(() -> {
            Track t = null;
            String error = "Nicht erreichbar. Besteht eine Internetverbindung?";
            try {
                t = Downloader.stream(e.url);
            } catch (Library.StoreException x) {
                error = x.getMessage();
            } catch (IOException | RuntimeException x) {
                android.util.Log.w("PocketMusic", "Folge nicht erreichbar", x);
            }
            final Track found = t;
            final String message = error;
            Ui.MAIN.post(() -> {
                if (isFinishing()) return;
                if (found == null) Ui.toast(this, message);
                else start(found);
            });
        }, "episode").start();
    }

    private void start(Track t) {
        if (!t.equals(Player.get().current())) Player.get().playList(Collections.singletonList(t), 0);
        NowPlayingActivity.open(this);
    }

    /** Die Taste rechts: laden, abbrechen oder löschen */
    private void load(Track e) {
        Track file = Podcasts.file(this, e);
        Downloader.Item d = Downloader.get().find(e.url);
        if (file != null) Dialogs.delete(this, Collections.singletonList(file), () -> adapter.notifyDataSetChanged());
        else if (d != null && d.active()) Downloader.get().remove(d.id);
        else {
            if (d != null) Downloader.get().remove(d.id);
            Podcasts.download(e);
        }
        adapter.notifyDataSetChanged();
    }

    private void update() {
        Podcast p = Podcasts.get().find(url);
        follow.setText(p == null ? "Abonnieren" : "Abo beenden");
        Ui.style(follow, p == null);
        auto.setVisibility(p == null ? android.view.View.GONE : android.view.View.VISIBLE);
        auto.setChecked(p != null && p.auto);
        if (p != null && p.image.isEmpty() && !image.isEmpty()) { // Abo aus einer älteren Version
            p.image = image;
            Podcasts.get().save();
        }
        Art.show(cover, new Podcast(url, title, image).cover(), title, R.drawable.ic_podcast, true);
    }

    private void follow() {
        Podcast p = Podcasts.get().find(url);
        if (p == null) Podcasts.get().add(new Podcast(url, feed == null || feed.title.isEmpty() ? title : feed.title, image));
        else Podcasts.get().remove(p);
        update();
    }

    private void load() {
        new Thread(() -> {
            Podcasts.Feed f = null;
            try {
                f = Podcasts.load(url);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("PocketMusic", "Feed nicht lesbar", e);
            }
            final Podcasts.Feed found = f;
            Ui.MAIN.post(() -> {
                if (isFinishing()) return;
                feed = found;
                if (found == null) {
                    info.setText("Der Podcast ist nicht erreichbar. Besteht eine Internetverbindung?");
                    return;
                }
                if (image.isEmpty()) image = found.image;
                update();
                adapter.set(found.episodes);
                info.setText(found.episodes.isEmpty() ? "Keine Folgen gefunden." : found.episodes.size() + " Folgen. Antippen hört direkt, der Pfeil lädt auf das Handy.");
            });
        }, "podcast").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Downloader.get().addListener(this);
        tick.run();
    }

    @Override
    protected void onPause() {
        Downloader.get().removeListener(this);
        Ui.MAIN.removeCallbacks(tick);
        super.onPause();
    }

    @Override public void onDownloadsChanged() { adapter.notifyDataSetChanged(); }
    @Override public void onLibraryChanged() { adapter.notifyDataSetChanged(); }
    @Override public void onPlayerChanged() { adapter.notifyDataSetChanged(); }
}
