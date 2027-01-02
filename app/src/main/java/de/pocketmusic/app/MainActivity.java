package de.pocketmusic.app;

import android.Manifest;
import android.app.SearchManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

/** Startseite, auch als Startbildschirm des Handys nutzbar: Schnellzugriff und Reihen zum Durchblättern. */
public final class MainActivity extends BaseActivity {
    private static final int SHELF = 10, TILES = 6;
    private static boolean asked;
    private Button wifi, fromPc;
    private LinearLayout content;
    private String shown = "";
    private Storage storage;

    @Override protected int tab() { return HOME; }
    @Override protected boolean top() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        scrollScreen(h < 5 ? "Gute Nacht" : h < 11 ? "Guten Morgen" : h < 18 ? "Guten Tag" : "Guten Abend");
        action(R.drawable.ic_settings, "Einstellungen", v -> open(SettingsActivity.class));
        wifi = Ui.chip(this, "WLAN-Zugriff", false, v -> open(WifiActivity.class));
        wide(Ui.strip(this, 8, link("Podcasts", PodcastsActivity.class), link("Radio", RadioActivity.class), link("Lieder ordnen", SortActivity.class),
                link("Wecker", AlarmActivity.class), link("Aufräumen", CleanActivity.class), link("Videos", VideosActivity.class), link("Importieren", ImportActivity.class),
                link("Downloads", DownloadActivity.class), link("Jahresrückblick", RecapActivity.class), wifi));
        fromPc = add(Ui.button(this, "", true, v -> {
            if (Sync.takeOver()) NowPlayingActivity.open(this);
            else Ui.toast(this, "Dieses Lied ist noch nicht auf dem Handy. Es kommt mit dem nächsten Abgleich.");
        }));
        fromPc.setSingleLine(true);
        fromPc.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        content = Ui.column(this);
        content.setClipChildren(false);
        root.addView(content);
        storage = new Storage(this, true);
        storage.view.setOnClickListener(v -> open(CleanActivity.class));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        sp.topMargin = Ui.dp(this, 20);
        sp.bottomMargin = Ui.dp(this, 16);
        root.addView(storage.view, sp);
        askPermissions();
        if (b == null) voice(getIntent());
    }

    private Button link(String s, final Class<?> c) { return Ui.chip(this, s, false, v -> open(c)); }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        voice(i);
    }

    /** „Spiele … mit PocketMusic“ */
    private void voice(Intent i) {
        if (!MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(i.getAction())) return;
        Lists.playSearch(this, i.getStringExtra(SearchManager.QUERY));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Updater.autoCheck(this);
        Podcasts.get().autoCheck();
        Sorter.auto(this);
    }

    /** Bis Android 9 für den Ordner „PocketMusic“, ab Android 13 für die Benachrichtigung mit den Tasten. */
    private void askPermissions() {
        if (asked || Build.VERSION.SDK_INT < 23) return;
        asked = true;
        String p = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.POST_NOTIFICATIONS
                : Build.VERSION.SDK_INT <= 28 && !Library.get().removable() ? Manifest.permission.WRITE_EXTERNAL_STORAGE : null;
        if (p != null && checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{p}, 1);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        Library.get().reload(getApplicationContext());
    }

    /** Am PC läuft etwas: hier an derselben Stelle weiterhören */
    private void showPc() {
        String s = Sync.offer();
        fromPc.setVisibility(s == null ? View.GONE : View.VISIBLE);
        if (s != null) fromPc.setText("Vom PC weiterhören: " + s);
    }

    private static List<Track> first(List<Track> l) { return l.size() > SHELF ? l.subList(0, SHELF) : l; }

    /** Baut den Inhalt nur neu, wenn sich etwas Sichtbares geändert hat. */
    @Override
    public void onLibraryChanged() {
        showPc();
        storage.update();
        List<Track> recent = first(Lists.tracks("auto:recent")), fresh = first(Lists.tracks("auto:new")), top = first(Lists.tracks("auto:top")),
                radio = first(Radio.get().stations()), mix = first(Lists.tracks("auto:mix"));
        List<Podcasts.Podcast> pods = Podcasts.get().all();
        List<String> tiles = new ArrayList<>();
        for (Playlists.Playlist p : Playlists.get().all()) if (tiles.size() < TILES - 2) tiles.add("list:" + p.name);
        tiles.add(1, "songs");
        tiles.add(2, recent.isEmpty() ? "auto:new" : "auto:top");
        if (tiles.size() % 2 == 1) tiles.add("auto:recent");
        List<Map.Entry<String, Integer>> artists = Lists.groups("artist");
        StringBuilder b = new StringBuilder().append(tiles).append(artists);
        for (List<Track> l : java.util.Arrays.asList(recent, fresh, top, radio, mix)) {
            for (Track t : l) b.append(t.id).append(t.display()).append(t.artist).append(t.file == null ? 0 : Edits.cover(t).lastModified()).append('\n');
            b.append('|');
        }
        for (Podcasts.Podcast p : pods) b.append(p.url);
        if (shown.equals(b.toString())) return;
        shown = b.toString();
        content.removeAllViews();
        if (Library.get().count(false) == 0) empty();
        else tiles(tiles);
        shelf("Zuletzt gehört", "auto:recent", recent);
        shelf("Dein Mix", "auto:mix", mix);
        shelf("Neu dabei", "auto:new", fresh);
        Map<String, Track> samples = Lists.samples("artist");
        List<View> v = new ArrayList<>();
        for (Map.Entry<String, Integer> e : artists) {
            final String k = e.getKey();
            if (k.equals("artist:") || v.size() == SHELF) continue;
            ImageView i = Art.view(this, true);
            Lists.show(i, k, samples.get(k), true);
            v.add(card(i, Lists.title(k), "", 116, x -> openList(k)));
        }
        shelf("Interpreten", x -> library(MusicActivity.ARTISTS), v);
        if (top.size() > 2) shelf("Meistgespielt", "auto:top", top);
        v = new ArrayList<>();
        for (final Podcasts.Podcast p : pods) {
            if (v.size() == SHELF) break;
            ImageView i = Art.view(this, false);
            Art.show(i, p.cover(), p.title, R.drawable.ic_podcast, true);
            v.add(card(i, p.title, "", 132, x -> startActivity(PodcastActivity.intent(this, p))));
        }
        shelf("Deine Podcasts", x -> open(PodcastsActivity.class), v);
        v = new ArrayList<>();
        for (int n = 0; n < radio.size(); n++) {
            final int at = n;
            Track t = radio.get(n);
            ImageView i = Art.view(this, false);
            Art.show(i, t, true);
            v.add(card(i, t.display(), "", 116, x -> Player.get().playList(new ArrayList<>(radio), at)));
        }
        shelf("Lieblingssender", x -> open(RadioActivity.class), v);
    }

    private void library(int part) {
        MusicActivity.tab = part;
        go(LIBRARY);
    }

    private void empty() {
        LinearLayout l = Ui.column(this);
        int p = Ui.dp(this, 20);
        l.setPadding(p, p, p, p);
        l.setBackground(Ui.round(this, Ui.SURFACE));
        l.addView(Ui.heading(Ui.text(this, "Hol deine Musik hierher", 20, Ui.TEXT)));
        TextView t = Ui.text(this, "Übernimm Lieder von diesem Handy, lade Podcasts und freie Musik oder übertrage Dateien vom PC.", 15, Ui.MUTED);
        t.setPadding(0, p / 4, 0, p * 3 / 4);
        l.addView(t);
        l.addView(Ui.button(this, "Musik auf dem Handy finden", true, v -> open(PhoneMusicActivity.class)));
        View w = Ui.button(this, "Vom PC übertragen", false, v -> open(WifiActivity.class));
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        m.topMargin = p / 2;
        l.addView(w, m);
        content.addView(l);
    }

    /** Kleine Kacheln zu zweit nebeneinander */
    private void tiles(List<String> keys) {
        int s = Ui.dp(this, 56), gap = Ui.dp(this, 8);
        for (int i = 0; i + 1 < keys.size() && i < TILES; i += 2) {
            LinearLayout row = Ui.row(this, tile(keys.get(i), s), tile(keys.get(i + 1), s));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, s);
            p.bottomMargin = gap;
            content.addView(row, p);
        }
    }

    private View tile(final String key, int s) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackground(Ui.box(this, Ui.SURFACE, Ui.TEXT));
        ImageView i = Art.view(this, false);
        List<Track> t = Lists.tracks(key);
        Lists.show(i, key, t.isEmpty() ? null : t.get(0), false);
        l.addView(i, s, s);
        TextView n = Ui.heading(Ui.text(this, key.equals("auto:top") ? "Am meisten gehört" : Lists.title(key), 13, Ui.TEXT));
        n.setMaxLines(2);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 6), 0);
        l.addView(n, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        l.setOnClickListener(v -> openList(key));
        return l;
    }

    private void shelf(String title, final String key, final List<Track> l) {
        List<View> v = new ArrayList<>();
        for (int n = 0; n < l.size(); n++) {
            final int at = n;
            Track t = l.get(n);
            ImageView i = Art.view(this, false);
            Art.show(i, t, true);
            v.add(card(i, t.display(), t.artist, 132, x -> {
                Player.get().playList(new ArrayList<>(l), at);
                NowPlayingActivity.open(this);
            }));
        }
        shelf(title, x -> openList(key), v);
    }

    /** Überschrift und eine Reihe zum seitlichen Schieben */
    private void shelf(String title, View.OnClickListener all, List<View> cards) {
        if (cards.isEmpty()) return;
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.heading(Ui.text(this, title, 20, Ui.TEXT)), new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        TextView more = Ui.plain(Ui.text(this, "Alle", 13, Ui.MUTED));
        more.setGravity(Gravity.CENTER);
        more.setPadding(Ui.dp(this, 12), 0, 0, 0);
        head.addView(more, new LinearLayout.LayoutParams(Ui.WRAP, Ui.MATCH));
        head.setMinimumHeight(Ui.dp(this, 48));
        head.setOnClickListener(all);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.topMargin = Ui.dp(this, 8);
        content.addView(head, p);
        p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.leftMargin = p.rightMargin = -Ui.dp(this, 16);
        content.addView(Ui.strip(this, 12, cards.toArray(new View[0])), p);
    }

    private View card(ImageView i, String title, String sub, int dp, View.OnClickListener l) {
        LinearLayout c = Ui.column(this);
        int s = Ui.dp(this, dp);
        c.addView(i, s, s);
        TextView t = Ui.oneLine(Ui.plain(Ui.text(this, title, 14, Ui.TEXT)));
        t.setWidth(s);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        c.addView(t);
        TextView u = Ui.oneLine(Ui.plain(Ui.text(this, sub, 12, Ui.MUTED)));
        u.setWidth(s);
        c.addView(u);
        c.setOnClickListener(l);
        return c;
    }

    @Override public void onPlayerChanged() { showPc(); }

    @Override
    public void onServerChanged() {
        boolean on = WebServer.get().isRunning();
        Ui.chip(wifi, on);
        wifi.setText(on ? "WLAN läuft" : "WLAN-Zugriff");
    }
}
