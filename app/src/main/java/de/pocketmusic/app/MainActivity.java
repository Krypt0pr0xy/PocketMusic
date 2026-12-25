package de.pocketmusic.app;

import android.Manifest;
import android.app.SearchManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Startseite, auch als Startbildschirm des Handys nutzbar. */
public final class MainActivity extends BaseActivity {
    private static boolean asked;
    private Button wifi, party, fromPc;
    private ImageButton toggle;
    private LinearLayout tiles;
    private TextView music, videos, playlists, radio, podcasts, title;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("PocketMusic");
        int size = Ui.dp(this, 48), p = Ui.dp(this, 8);
        bar.addView(Ui.iconButton(this, R.drawable.ic_settings, "Einstellungen", Ui.ON_HEADER, v -> open(SettingsActivity.class)), size, size);
        music = tile("Musik", R.drawable.ic_note, MusicActivity.class);
        videos = tile("Videos", R.drawable.ic_video, VideosActivity.class);
        playlists = tile("Playlists", R.drawable.ic_playlist, PlaylistsActivity.class);
        radio = tile("Radio", R.drawable.ic_radio, RadioActivity.class);
        podcasts = tile("Podcasts", R.drawable.ic_podcast, PodcastsActivity.class);
        tile("Freie Musik", R.drawable.ic_search, SearchActivity.class).setText("Suchen und laden");
        wifi = Ui.button(this, "WLAN-Zugriff", false, v -> open(WifiActivity.class));
        wifi.setTextSize(15);
        wifi.setSingleLine(true);
        party = Ui.button(this, "Gemeinsam hören", false, v -> open(Guest.get().active() ? GuestActivity.class : PartyActivity.class));
        party.setTextSize(15);
        party.setSingleLine(true);
        add(Ui.row(this, wifi, party));
        add(Ui.row(this, Ui.button(this, "Link laden", false, v -> open(DownloadActivity.class)),
                Ui.button(this, "Importieren", false, v -> open(ImportActivity.class))));

        fromPc = add(Ui.button(this, "", true, v -> {
            if (Sync.takeOver()) open(NowPlayingActivity.class);
            else Ui.toast(this, "Dieses Lied ist noch nicht auf dem Handy. Es kommt mit dem nächsten Abgleich.");
        }));
        fromPc.setTextSize(15);
        fromPc.setSingleLine(true);
        fromPc.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout mini = new LinearLayout(this);
        mini.setGravity(Gravity.CENTER_VERTICAL);
        mini.setBackground(Ui.box(this, Ui.SURFACE, Ui.SURFACE_PRESSED));
        mini.setPadding(p * 2, p, p, p);
        title = Ui.oneLine(Ui.text(this, "", 16, Ui.TEXT));
        mini.addView(title, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        toggle = Ui.roundButton(this, R.drawable.ic_play, "Abspielen", true, v -> Player.get().toggle());
        mini.addView(toggle, size, size);
        mini.setOnClickListener(v -> open(NowPlayingActivity.class));
        root.addView(mini, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        askPermissions();
        if (b == null) voice(getIntent());
    }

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

    private void open(Class<?> c) { startActivity(new Intent(this, c)); }

    @Override protected boolean back() { return false; }

    /** Karte mit Symbol, Name und Anzahl, zwei nebeneinander; gibt das Feld für die Anzahl zurück. */
    private TextView tile(String name, int icon, final Class<?> c) {
        LinearLayout card = Ui.column(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.box(this, Ui.SURFACE, Ui.SURFACE_PRESSED));
        card.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 8), 0);
        card.setOnClickListener(v -> open(c));
        ImageView i = new ImageView(this);
        i.setImageDrawable(Ui.icon(this, icon, Ui.ACCENT));
        card.addView(i, Ui.dp(this, 28), Ui.dp(this, 28));
        card.addView(Ui.oneLine(Ui.heading(Ui.text(this, name, 17, Ui.TEXT))));
        TextView count = Ui.oneLine(Ui.text(this, "", 13, Ui.MUTED));
        card.addView(count);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.MATCH, 1);
        if (tiles == null || tiles.getChildCount() == 2) tiles = fill(new LinearLayout(this));
        else p.leftMargin = Ui.dp(this, 12);
        tiles.addView(card, p);
        return count;
    }

    /** Am PC läuft etwas: hier an derselben Stelle weiterhören */
    private void showPc() {
        String s = Sync.offer();
        fromPc.setVisibility(s == null ? android.view.View.GONE : android.view.View.VISIBLE);
        if (s != null) fromPc.setText("Vom PC weiterhören: " + s);
    }

    private static void label(TextView t, int n, String one, String many) { t.setText(n + " " + (n == 1 ? one : many)); }

    @Override
    public void onLibraryChanged() {
        showPc();
        label(radio, Radio.get().stations().size(), "Sender", "Sender");
        label(podcasts, Podcasts.get().all().size(), "Abo", "Abos");
        label(music, Library.get().songs().size(), "Titel", "Titel");
        label(videos, Library.get().count(true), "Video", "Videos");
        label(playlists, Playlists.get().all().size(), "Playlist", "Playlists");
        onPlayerChanged();
    }

    @Override
    public void onPlayerChanged() {
        Library.Track t = Player.get().current();
        title.setText(t == null ? "Nichts ausgewählt" : t.display());
        Ui.playing(toggle, Player.get().isPlaying());
        showPc();
    }

    @Override
    public void onServerChanged() {
        boolean on = WebServer.get().isRunning();
        Ui.style(wifi, on);
        String a = on ? WebServer.get().address() : null;
        wifi.setText(a == null ? "WLAN-Zugriff" : "WLAN läuft");
        Ui.style(party, Party.get().active() || Guest.get().active());
    }
}
