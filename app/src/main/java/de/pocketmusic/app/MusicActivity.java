package de.pocketmusic.app;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Die Bibliothek: Titel, Playlists, Interpreten, Alben, Podcast-Folgen und Ordner */
public final class MusicActivity extends BaseActivity {
    static final int TITLES = 0, PLAYLISTS = 1, ARTISTS = 2, ALBUMS = 3, EPISODES = 4, FOLDERS = 5;
    private static final String[] NAMES = {"Titel", "Playlists", "Interpreten", "Alben", "Podcasts", "Ordner"},
            TYPES = {"", "list", "artist", "album", "", "folder"};
    /** Gewählter Teil; vor dem Öffnen gesetzt, zeigt die Seite ihn. */
    static int tab;
    private final Button[] tabs = new Button[NAMES.length];
    private EditText search;
    private RowAdapter<Track> adapter;
    private RowAdapter<Map.Entry<String, Integer>> lists, artists;
    private final Tiles albums = new Tiles();
    private TrackList tracks;
    private ListView list, groupList;
    private GridView grid;
    private TextView info;
    private View sort, add, clean;
    private Map<String, Track> samples = new java.util.HashMap<>();
    private int shown = -1;

    @Override protected int tab() { return LIBRARY; }
    @Override protected boolean top() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Bibliothek");
        add = action(R.drawable.ic_add, "Neue Playlist", v -> Dialogs.newPlaylist(this, p -> openList("list:" + p.name)));
        action(R.drawable.ic_search, "In der Bibliothek suchen", v -> {
            boolean on = search.getVisibility() != View.VISIBLE;
            search.setVisibility(on ? View.VISIBLE : View.GONE);
            if (!on) {
                search.setText("");
                Ui.hideKeyboard(search);
            } else if (search.requestFocus()) Ui.showKeyboard(search);
        });
        clean = action(R.drawable.ic_magic, "Lieder automatisch ordnen", v -> open(SortActivity.class));
        sort = action(R.drawable.ic_sort, "Sortieren", v -> new AlertDialog.Builder(this).setTitle("Titel sortieren")
                .setSingleChoiceItems(Lists.SORTS, Lists.sortMode(this), (d, i) -> {
                    Lists.setSortMode(this, i);
                    d.dismiss();
                    onLibraryChanged();
                }).show());
        for (int i = 0; i < tabs.length; i++) {
            final int n = i;
            tabs[i] = Ui.chip(this, NAMES[i], i == tab, v -> {
                tab = n;
                if (onBack != null) onBack.run();
                onLibraryChanged();
            });
        }
        HorizontalScrollView strip = wide(Ui.strip(this, 8, tabs));
        strip.post(() -> strip.scrollTo(Math.max(0, tabs[tab].getLeft() - Ui.dp(this, 80)), 0));
        search = add(Ui.edit(this, "Suchen"));
        search.setVisibility(View.GONE);
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        list = fill(Ui.list(this));
        adapter = RowAdapter.tracks(this);
        tracks = new TrackList(this, list, adapter, null, TrackList.player(this, adapter));
        lists = groups(RowAdapter.COVER);
        lists.more = e -> {
            if (e.getKey().startsWith("list:")) Dialogs.editPlaylist(this, Playlists.get().find(e.getKey().substring(5)), this::onLibraryChanged);
        };
        artists = groups(RowAdapter.ROUND);
        groupList = fill(Ui.list(this));
        groupList.setOnItemClickListener((p, v, i, id) -> openList(((Map.Entry<?, ?>) p.getItemAtPosition(i)).getKey().toString()));
        grid = fill(new GridView(this));
        grid.setNumColumns(columns());
        grid.setHorizontalSpacing(Ui.dp(this, 16));
        grid.setVerticalSpacing(Ui.dp(this, 16));
        grid.setVerticalScrollBarEnabled(false);
        grid.setAdapter(albums);
        grid.setOnItemClickListener((p, v, i, id) -> openList(albums.items.get(i).getKey()));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { onLibraryChanged(); }
        });
    }

    private int columns() { return Math.max(2, getResources().getConfiguration().screenWidthDp / 170); }

    private RowAdapter<Map.Entry<String, Integer>> groups(int image) {
        return new RowAdapter<Map.Entry<String, Integer>>(this, image) {
            @Override
            void bind(Map.Entry<String, Integer> e, Holder h) {
                String k = e.getKey();
                h.title.setText(Lists.title(k));
                h.sub.setText((k.startsWith("list:") ? "Playlist  ·  " : k.startsWith("auto:") ? "Automatisch  ·  " : "") + e.getValue() + " Titel");
                if (more != null) h.more.setVisibility(k.startsWith("list:") && !k.equals("list:" + Playlists.FAVORITES) ? View.VISIBLE : View.GONE);
                Lists.show(h.image, k, samples.get(k), false);
            }
        };
    }

    /** Alben als Kacheln */
    private final class Tiles extends BaseAdapter {
        List<Map.Entry<String, Integer>> items = new ArrayList<>();

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            if (v == null) {
                LinearLayout l = Ui.column(MusicActivity.this);
                int n = columns(), w = Ui.dp(MusicActivity.this, (getResources().getConfiguration().screenWidthDp - 16 - 16 * n) / (float) n);
                l.addView(Art.view(MusicActivity.this, false), new LinearLayout.LayoutParams(Ui.MATCH, w));
                TextView t = Ui.oneLine(Ui.heading(Ui.text(MusicActivity.this, "", 14, Ui.TEXT)));
                t.setPadding(0, Ui.dp(MusicActivity.this, 8), 0, 0);
                l.addView(t);
                l.addView(Ui.oneLine(Ui.plain(Ui.text(MusicActivity.this, "", 13, Ui.MUTED))));
                v = l;
            }
            String k = items.get(i).getKey();
            Track t = samples.get(k);
            LinearLayout l = (LinearLayout) v;
            Lists.show((ImageView) l.getChildAt(0), k, t, true);
            ((TextView) l.getChildAt(1)).setText(Lists.title(k));
            ((TextView) l.getChildAt(2)).setText(t == null || t.artist.isEmpty() ? items.get(i).getValue() + " Titel" : t.artist);
            return v;
        }
    }

    private List<Map.Entry<String, Integer>> playlists() {
        List<Map.Entry<String, Integer>> l = new ArrayList<>();
        samples = new java.util.HashMap<>();
        List<String> keys = new ArrayList<>();
        for (Playlists.Playlist p : Playlists.get().all()) keys.add("list:" + p.name);
        keys.addAll(java.util.Arrays.asList(Lists.AUTO));
        for (String k : keys) {
            List<Track> t = Lists.tracks(k);
            l.add(new SimpleEntry<>(k, t.size()));
            if (!t.isEmpty()) samples.put(k, t.get(0));
        }
        return l;
    }

    @Override
    public void onLibraryChanged() {
        String q = search.getText().toString().trim().toLowerCase(Locale.GERMANY);
        boolean songs = tab == TITLES || tab == EPISODES, any = Library.get().count(false) > 0, found;
        for (int i = 0; i < tabs.length; i++) Ui.chip(tabs[i], i == tab);
        list.setVisibility(songs ? View.VISIBLE : View.GONE);
        groupList.setVisibility(songs || tab == ALBUMS ? View.GONE : View.VISIBLE);
        grid.setVisibility(tab == ALBUMS ? View.VISIBLE : View.GONE);
        sort.setVisibility(tab == TITLES ? View.VISIBLE : View.GONE);
        clean.setVisibility(tab == TITLES || tab == ARTISTS || tab == ALBUMS || tab == FOLDERS ? View.VISIBLE : View.GONE);
        add.setVisibility(tab == PLAYLISTS ? View.VISIBLE : View.GONE);
        if (songs) {
            List<Track> l = new ArrayList<>();
            for (Track t : tab == TITLES ? Library.get().songs() : Lists.tracks("podcasts"))
                if ((t.display() + "\n" + t.artist + "\n" + t.album).toLowerCase(Locale.GERMANY).contains(q)) l.add(t);
            if (tab == TITLES) Lists.sort(l, Lists.sortMode(this));
            tracks.set(l);
            found = !l.isEmpty();
        } else {
            List<Map.Entry<String, Integer>> l = new ArrayList<>(), all;
            if (tab == PLAYLISTS) all = playlists();
            else {
                samples = Lists.samples(TYPES[tab]);
                all = Lists.groups(TYPES[tab]);
            }
            for (Map.Entry<String, Integer> e : all) if (Lists.title(e.getKey()).toLowerCase(Locale.GERMANY).contains(q)) l.add(e);
            if (tab == ALBUMS) {
                albums.items = l;
                albums.notifyDataSetChanged();
            } else {
                RowAdapter<Map.Entry<String, Integer>> a = tab == ARTISTS ? artists : lists;
                a.set(l);
                if (groupList.getAdapter() != a) groupList.setAdapter(a);
            }
            found = !l.isEmpty();
        }
        if (shown != tab) { // neuer Teil: kurz einblenden
            View v = songs ? list : tab == ALBUMS ? grid : groupList;
            if (shown >= 0) {
                v.setAlpha(0);
                v.animate().alpha(1).setDuration(150).start();
            }
            shown = tab;
        }
        info.setText(tab == EPISODES && q.isEmpty() ? "Noch keine Folgen geladen. Podcasts findest du über „Suche“."
                : !any ? "Noch keine Musik. Auf „Start“ kannst du Musik importieren oder per WLAN übertragen." : "Nichts gefunden.");
        info.setVisibility(found ? View.GONE : View.VISIBLE);
    }

    @Override public void onPlayerChanged() { adapter.notifyDataSetChanged(); }
}
