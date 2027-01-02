package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Lieder aus dem Internet: ein Stil (auch mit Sendern), ein Künstler oder die Online-Favoriten */
public final class StyleActivity extends BaseActivity {
    private Discover.Style style;
    private String artist;
    private RowAdapter<Track> adapter;
    private TextView info;
    private Button songs, radio;
    private View buttons;
    private boolean stations;
    private int request;

    static void open(Context c, Discover.Style s) { c.startActivity(new Intent(c, StyleActivity.class).putExtra("style", s.name)); }
    static void artist(Context c, Track t) { c.startActivity(new Intent(c, StyleActivity.class).putExtra("artist", t.artistId).putExtra("name", t.artist)); }
    static void likes(Context c) { c.startActivity(new Intent(c, StyleActivity.class)); }

    @Override protected int tab() { return SEARCH; }
    @Override protected boolean split() { return false; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String name = getIntent().getStringExtra("style");
        style = name == null ? null : Discover.style(name);
        artist = getIntent().getStringExtra("artist");
        screen(style != null ? style.name : artist != null ? String.valueOf(getIntent().getStringExtra("name")) : "Online-Favoriten");
        songs = Ui.chip(this, "Lieder", true, v -> pick(false));
        radio = Ui.chip(this, "Sender", false, v -> pick(true));
        if (style != null) add(Ui.row(this, songs, radio));
        buttons = add(Ui.row(this, Ui.button(this, "Abspielen", true, v -> play(new ArrayList<>(adapter.items), 0)), Ui.button(this, "Gemischt", false, v -> {
            List<Track> l = new ArrayList<>(adapter.items);
            Collections.shuffle(l);
            play(l, 0);
        })));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Track>(this, RowAdapter.COVER) {
            @Override
            void bind(Track t, Holder h) {
                track(t, h);
                if (t.live) h.sub.setText(t.artist);
                h.heart(Player.isFavorite(t));
            }
        };
        adapter.more = t -> Player.get().toggleFavorite(t);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            if (adapter.items.get(i).equals(Player.get().current())) NowPlayingActivity.open(this);
            else play(new ArrayList<>(adapter.items), i);
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            menu(adapter.items.get(i));
            return true;
        });
        if (style != null || artist != null) load();
    }

    private void play(List<Track> l, int i) {
        if (l.isEmpty()) return;
        Player.get().playList(l, i);
        NowPlayingActivity.open(this);
    }

    private void pick(boolean radios) {
        stations = radios;
        Ui.chip(songs, !radios);
        Ui.chip(radio, radios);
        load();
    }

    private void menu(final Track t) {
        if (t.live) return;
        final List<String> n = new ArrayList<>(Arrays.asList("Als Nächstes spielen", "Mehr von " + t.artist, "Link teilen"));
        if (style != null) n.add("Künstler nicht mehr vorschlagen");
        new AlertDialog.Builder(this).setTitle(t.display()).setItems(n.toArray(new String[0]), (d, i) -> {
            if (i == 0) Player.get().enqueue(Collections.singletonList(t), true);
            if (i == 1) artist(this, t);
            if (i == 2) Share.tracks(this, Collections.singletonList(t));
            if (i == 3) {
                Discover.block(t);
                load();
            }
        }).show();
    }

    private void load() {
        final int mine = ++request;
        final boolean radios = stations;
        final Discover.Plan plan = new Discover.Plan(0);
        adapter.set(new ArrayList<>());
        buttons.setVisibility(View.GONE);
        info.setText("Lädt …");
        info.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<Track> l = null;
            try {
                l = artist != null ? Audius.artist(artist) : radios ? Discover.stations(style)
                        : Discover.fresh(Discover.songs(style), plan.blocked, plan.known, new Random());
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("PocketMusic", "Stil nicht geladen", e);
            }
            final List<Track> found = l;
            Ui.MAIN.post(() -> {
                if (mine != request || isDestroyed()) return;
                if (found != null) show(found, "Nichts gefunden.");
                else info.setText("Nicht erreichbar. Besteht eine Internetverbindung?");
            });
        }, "style").start();
    }

    private void show(List<Track> l, String none) {
        adapter.set(l);
        buttons.setVisibility(l.isEmpty() || stations ? View.GONE : View.VISIBLE);
        info.setText(none);
        info.setVisibility(l.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onPlayerChanged() {
        if (style == null && artist == null) show(Discover.likes(), "Noch nichts hier. Tippe bei einem Online-Lied auf das Herz.");
        else adapter.notifyDataSetChanged();
    }
}
