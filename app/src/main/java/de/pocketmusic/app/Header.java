package de.pocketmusic.app;

import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Kopf einer Playlist, eines Albums oder Interpreten: Cover, Name, Umfang und Tasten; scrollt mit der Liste. */
final class Header {
    final LinearLayout view;
    private final BaseActivity a;
    private final String title, key;
    private final ImageView cover;
    private final TextView info;
    private final ImageButton play;
    private final RowAdapter<Track> adapter;
    private Track colorOf;

    /** Vor list.setAdapter aufrufen */
    Header(BaseActivity a, ListView list, String key, RowAdapter<Track> adapter, View... actions) {
        this.a = a;
        this.key = key;
        this.adapter = adapter;
        title = Lists.title(key);
        int s = Ui.dp(a, 8), size = Ui.dp(a, 48);
        view = Ui.column(a);
        view.setPadding(0, 0, 0, s);
        cover = Art.view(a, key.startsWith("artist:"));
        cover.setElevation(s / 2);
        LinearLayout.LayoutParams c = new LinearLayout.LayoutParams(Ui.dp(a, 176), Ui.dp(a, 176));
        c.gravity = Gravity.CENTER_HORIZONTAL;
        c.bottomMargin = s * 2;
        c.topMargin = s;
        view.addView(cover, c);
        TextView t = Ui.heading(Ui.text(a, title, 24, Ui.TEXT));
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.addView(t);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(info = Ui.plain(Ui.text(a, "", 14, Ui.MUTED)), new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        for (View v : actions) row.addView(v, size, size);
        row.addView(Ui.iconButton(a, R.drawable.ic_shuffle, "Gemischt abspielen", Ui.TEXT, v -> {
            List<Track> l = new ArrayList<>(adapter.items);
            Collections.shuffle(l);
            Player.get().playList(l, 0);
        }), size, size);
        play = Ui.roundButton(a, R.drawable.ic_play, "Abspielen", true, v -> {
            if (adapter.items.contains(Player.get().current())) Player.get().toggle();
            else if (!adapter.items.isEmpty()) Player.get().playList(adapter.items, 0);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(a, 56), Ui.dp(a, 56));
        p.leftMargin = s;
        row.addView(play, p);
        view.addView(row);
        list.addHeaderView(view, null, false);
        list.setFastScrollEnabled(false); // der Kopf macht dessen Anzeige falsch
    }

    /** Nach jeder Änderung der Liste oder der Wiedergabe */
    void update(String empty) {
        List<Track> l = adapter.items;
        long sec = 0;
        for (Track t : l) sec += t.dur;
        info.setText(l.isEmpty() ? empty : l.size() + " Titel" + (sec < 60 ? "" : "  ·  " + (sec >= 3600 ? sec / 3600 + " Std. " : "") + sec / 60 % 60 + " Min."));
        Lists.show(cover, key, l.isEmpty() ? null : l.get(0), true);
        Track t = l.isEmpty() ? null : l.get(0);
        if (t != null && !t.equals(colorOf)) {
            colorOf = t;
            Art.color(view, t, c -> {
                if (t.equals(colorOf)) a.tint(Art.calm(c));
            });
        }
        Ui.playing(play, Player.get().isPlaying() && l.contains(Player.get().current()));
    }
}
