package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;
import de.pocketmusic.app.Podcasts.Podcast;

import java.io.IOException;

/** Folgen eines Podcasts: direkt hören oder laden */
public final class PodcastActivity extends BaseActivity {
    private String url, title;
    private Podcasts.Feed feed;
    private RowAdapter<Track> adapter;
    private Button follow;
    private Switch auto;
    private TextView info;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        url = String.valueOf(getIntent().getStringExtra("url"));
        title = String.valueOf(getIntent().getStringExtra("title"));
        screen(title);
        follow = add(Ui.button(this, "", true, v -> follow()));
        auto = add(Ui.toggle(this, "Neue Folgen automatisch laden (WLAN)", false, on -> {
            Podcast p = Podcasts.get().find(url);
            if (p == null || p.auto == on) return;
            p.auto = on;
            if (on && feed != null && !feed.episodes.isEmpty()) p.seen = feed.episodes.get(0).url;
            Podcasts.get().save();
        }));
        info = add(Ui.text(this, "Lädt die Folgen …", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Track>(this, false) {
            @Override
            void bind(Track t, Holder h) {
                h.title.setText(t.display());
                h.title.setTextColor(t.equals(Player.get().current()) ? Ui.ACCENT : Ui.TEXT);
                h.sub.setText(t.dur > 0 ? Ui.time(t.dur) : "");
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            final Track t = adapter.items.get(i);
            new AlertDialog.Builder(this).setTitle(t.display()).setItems(new String[]{"Direkt hören (braucht Internet)", "Auf das Handy laden"}, (d, n) -> {
                if (n == 0) {
                    Player.get().playList(java.util.Collections.singletonList(t), 0);
                    startActivity(new Intent(this, NowPlayingActivity.class));
                } else {
                    Podcasts.download(t);
                    Ui.toast(this, "Wird geladen. Der Fortschritt steht unter „Link laden“.");
                }
            }).show();
        });
        update();
        load();
    }

    private void update() {
        Podcast p = Podcasts.get().find(url);
        follow.setText(p == null ? "Abonnieren" : "Abo beenden");
        Ui.style(follow, p == null);
        auto.setVisibility(p == null ? View.GONE : View.VISIBLE);
        auto.setChecked(p != null && p.auto);
    }

    private void follow() {
        Podcast p = Podcasts.get().find(url);
        if (p == null) Podcasts.get().add(new Podcast(url, feed == null || feed.title.isEmpty() ? title : feed.title));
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
                feed = found;
                if (found != null) adapter.set(found.episodes);
                info.setText(found == null ? "Dieser Feed lässt sich nicht laden." : found.episodes.isEmpty() ? "Keine Folgen gefunden." : found.episodes.size() + " Folgen");
            });
        }, "feed").start();
    }

    @Override public void onPlayerChanged() { adapter.notifyDataSetChanged(); }
}
