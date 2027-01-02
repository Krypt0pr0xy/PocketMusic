package de.pocketmusic.app;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.List;

/** Eine Suche für alles: eigene Musik, Podcasts, Radio und freie Werke im Internet Archive. Ohne Suchwort zeigt sie die Bereiche. */
public final class SearchActivity extends BaseActivity {
    private static final int OWN = 0, ONLINE = 1, PODCASTS = 2, RADIO = 3, FREE = 4, VIDEOS = 5;
    private static final String[] NAMES = {"Meine Musik", "Online-Lieder", "Podcasts", "Radio", "Freie Musik", "Freie Videos"};

    private static final class Result {
        final String title, sub;
        final Track image;
        final int icon;
        final Runnable open;
        /** Nur bei Sendern und Online-Liedern, für das Herz */
        Track station;

        Result(String title, String sub, Track image, int icon, Runnable open) {
            this.title = title;
            this.sub = sub;
            this.image = image;
            this.icon = icon;
            this.open = open;
        }
    }

    private final Button[] chips = new Button[NAMES.length];
    private EditText field;
    private TextView info;
    private ScrollView areas;
    private ListView ownList, netList;
    private RowAdapter<Track> own;
    private RowAdapter<Result> net;
    private TrackList tracks;
    private int kind, request;
    /** Wonach netList gerade sucht oder was sie zeigt */
    private String searched = "";
    private final Runnable later = this::search;

    @Override protected int tab() { return SEARCH; }
    @Override protected boolean top() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Suche");
        field = add(Ui.edit(this, "Was möchtest du hören?"));
        field.setCompoundDrawablesWithIntrinsicBounds(Ui.icon(this, R.drawable.ic_search, Ui.MUTED), null, null, null);
        field.setCompoundDrawablePadding(Ui.dp(this, 10));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, a, e) -> {
            Ui.hideKeyboard(field);
            search();
            return true;
        });
        for (int i = 0; i < chips.length; i++) {
            final int n = i;
            chips[i] = Ui.chip(this, NAMES[i], i == kind, v -> choose(n));
        }
        wide(Ui.strip(this, 8, chips));
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        areas = fill(new ScrollView(this));
        areas.setVerticalScrollBarEnabled(false);
        areas.addView(areas());
        ownList = fill(Ui.list(this));
        own = RowAdapter.tracks(this);
        tracks = new TrackList(this, ownList, own, null, TrackList.player(this, own));
        netList = fill(Ui.list(this));
        net = new RowAdapter<Result>(this, RowAdapter.COVER) {
            @Override
            void bind(Result r, Holder h) {
                h.title.setText(r.title);
                h.sub.setText(r.sub);
                h.sub.setVisibility(r.sub.isEmpty() ? View.GONE : View.VISIBLE);
                Art.show(h.image, r.image, r.title, r.icon, false);
                h.more.setVisibility(r.station == null ? View.GONE : View.VISIBLE);
                if (r.station != null) h.heart(Player.isFavorite(r.station));
            }
        };
        net.more = r -> Player.get().toggleFavorite(r.station);
        netList.setAdapter(net);
        netList.setOnItemClickListener((p, v, i, id) -> net.items.get(i).open.run());
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) {
                show();
                Ui.MAIN.removeCallbacks(later);
                if (kind != OWN && text().length() > 2) Ui.MAIN.postDelayed(later, 700);
            }
        });
    }

    private String text() { return field.getText().toString().trim(); }

    private void choose(int n) {
        kind = n;
        for (int i = 0; i < chips.length; i++) Ui.chip(chips[i], i == n);
        if (onBack != null) onBack.run();
        search();
        show();
        if (text().isEmpty() && field.requestFocus()) Ui.showKeyboard(field);
    }

    /** Die Bereiche als bunte Kacheln */
    private LinearLayout areas() {
        LinearLayout l = Ui.column(this);
        l.addView(Ui.section(this, "Alles durchsuchen"));
        area(l, "Für dich", R.drawable.ic_magic, v -> open(DiscoverActivity.class), "Online-Lieder", R.drawable.ic_note, v -> choose(ONLINE));
        area(l, "Podcasts", R.drawable.ic_podcast, v -> open(PodcastsActivity.class), "Radio", R.drawable.ic_radio, v -> open(RadioActivity.class));
        area(l, "Freie Musik", R.drawable.ic_note, v -> choose(FREE), "Freie Videos", R.drawable.ic_video, v -> choose(VIDEOS));
        area(l, "Link laden", R.drawable.ic_download, v -> open(DownloadActivity.class), "Musik auf dem Handy", R.drawable.ic_folder, v -> open(PhoneMusicActivity.class));
        area(l, "Neu dabei", R.drawable.ic_add, v -> openList("auto:new"), "Geladene Folgen", R.drawable.ic_check, v -> openList("podcasts"));
        return l;
    }

    private void area(LinearLayout to, String a, int ai, View.OnClickListener ac, String b, int bi, View.OnClickListener bc) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 84));
        p.topMargin = Ui.dp(this, 10);
        LinearLayout row = Ui.row(this, area(a, ai, ac), area(b, bi, bc));
        for (int i = 0; i < 2; i++) row.getChildAt(i).getLayoutParams().height = Ui.MATCH;
        to.addView(row, p);
    }

    private View area(String name, int icon, View.OnClickListener l) {
        LinearLayout c = new LinearLayout(this);
        int p = Ui.dp(this, 12);
        c.setPadding(p, p, p, p);
        GradientDrawable g = Ui.round(this, Art.tile(name));
        c.setBackground(Ui.ripple(g, 0xFFFFFFFF));
        TextView t = Ui.heading(Ui.text(this, name, 15, 0xFFFFFFFF));
        t.setMaxLines(2);
        c.addView(t, new LinearLayout.LayoutParams(0, Ui.MATCH, 1));
        ImageView i = new ImageView(this);
        i.setImageDrawable(Ui.icon(this, icon, 0xB3FFFFFF));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32));
        ip.gravity = Gravity.BOTTOM;
        c.addView(i, ip);
        c.setOnClickListener(l);
        return c;
    }

    @Override public void onLibraryChanged() { show(); }
    @Override
    public void onPlayerChanged() {
        own.notifyDataSetChanged();
        net.notifyDataSetChanged();
    }

    private void show() {
        String q = text();
        areas.setVisibility(q.isEmpty() && kind == OWN ? View.VISIBLE : View.GONE);
        ownList.setVisibility(!q.isEmpty() && kind == OWN ? View.VISIBLE : View.GONE);
        netList.setVisibility(kind == OWN ? View.GONE : View.VISIBLE);
        if (kind == OWN) {
            tracks.set(q.isEmpty() ? new ArrayList<>() : Lists.search(q));
            info.setText(own.items.isEmpty() && !q.isEmpty() ? "Nichts in deiner Musik. Oben gibt es Online-Lieder, Podcasts, Radio und freie Musik." : "");
        } else if (q.isEmpty()) {
            request++;
            searched = "";
            net.set(new ArrayList<>());
            info.setText(kind == ONLINE ? "Titel, Künstler oder Stil eingeben. Findet Lieder, die Künstler bei Audius veröffentlicht haben." : kind == PODCASTS ? "Name einer Sendung eingeben, zum Beispiel Maloney." : kind == RADIO ? "Name eines Senders eingeben, zum Beispiel SRF 3."
                    : "Durchsucht das Internet Archive nach Werken mit freier Lizenz. Bekannte Chart-Musik ist dort nicht dabei.");
        }
        info.setVisibility(info.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void search() {
        Ui.MAIN.removeCallbacks(later);
        final String q = text();
        final int what = kind;
        if (what == OWN || q.isEmpty() || (what + q).equals(searched)) return;
        if (what >= FREE && Archive.query(q, what == VIDEOS) == null) return;
        searched = what + q;
        final int mine = ++request;
        net.set(new ArrayList<>());
        info.setText("Sucht …");
        info.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<Result> l = null;
            try {
                l = find(what, q);
            } catch (Exception e) {
                android.util.Log.w("PocketMusic", "Suche fehlgeschlagen", e);
            }
            final List<Result> found = l;
            Ui.MAIN.post(() -> {
                if (mine != request) return; // inzwischen neu gesucht
                if (found == null) {
                    searched = "";
                    info.setText("Nicht erreichbar. Besteht eine Internetverbindung?");
                } else {
                    net.set(found);
                    netList.setSelection(0);
                    info.setText(found.isEmpty() ? "Nichts gefunden." : "");
                }
                if (kind != OWN) info.setVisibility(info.length() == 0 ? View.GONE : View.VISIBLE);
            });
        }, "search").start();
    }

    private List<Result> find(int what, String q) throws Exception {
        List<Result> l = new ArrayList<>();
        if (what == PODCASTS) {
            for (final Podcasts.Podcast p : Podcasts.search(q))
                l.add(new Result(p.title, "Podcast", p.cover(), R.drawable.ic_podcast, () -> startActivity(PodcastActivity.intent(this, p))));
        } else if (what == RADIO || what == ONLINE) {
            final List<Track> found = what == RADIO ? Radio.search(q) : Audius.search(q);
            for (final Track t : found) {
                Result r = new Result(t.name, t.artist, t, what == RADIO ? R.drawable.ic_radio : R.drawable.ic_note, () -> {
                    Player.get().playList(found, found.indexOf(t));
                    NowPlayingActivity.open(this);
                });
                r.station = t;
                l.add(r);
            }
        } else {
            for (final Archive.Hit t : Archive.search(q, what == VIDEOS))
                l.add(new Result(t.title, t.creator.length() == 0 ? t.license : t.creator + "  ·  " + t.license, null, what == VIDEOS ? R.drawable.ic_video : R.drawable.ic_note,
                        () -> startActivity(new Intent(this, SearchItemActivity.class).putExtra("id", t.id).putExtra("title", t.title))));
        }
        return l;
    }
}
