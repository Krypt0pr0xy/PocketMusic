package de.pocketmusic.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Startseite, auch als Startbildschirm des Handys nutzbar. */
public final class MainActivity extends BaseActivity {
    private static boolean asked;
    private Button wifi;
    private ImageButton toggle;
    private TextView music, videos, playlists, title;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("PocketMusic");
        int size = Ui.dp(this, 48), p = Ui.dp(this, 8);
        bar.addView(Ui.iconButton(this, R.drawable.ic_settings, "Einstellungen", Ui.ON_HEADER, v -> open(SettingsActivity.class)), size, size);
        music = tile("Musik", R.drawable.ic_note, MusicActivity.class);
        videos = tile("Videos", R.drawable.ic_video, VideosActivity.class);
        playlists = tile("Playlists", R.drawable.ic_playlist, PlaylistsActivity.class);
        wifi = add(Ui.button(this, "WLAN-Zugriff", false, v -> open(WifiActivity.class)));
        add(Ui.row(this, Ui.button(this, "Freie Musik", false, v -> open(SearchActivity.class)),
                Ui.button(this, "Link laden", false, v -> open(DownloadActivity.class))));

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
    }

    @Override
    protected void onResume() {
        super.onResume();
        Updater.autoCheck(this);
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

    /** Karte mit Symbol, Name und Anzahl; gibt das Feld für die Anzahl zurück. */
    private TextView tile(String name, int icon, final Class<?> c) {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.box(this, Ui.SURFACE, Ui.SURFACE_PRESSED));
        card.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 16), 0);
        card.setOnClickListener(v -> open(c));
        ImageView i = new ImageView(this);
        i.setImageDrawable(Ui.icon(this, icon, Ui.ACCENT));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36));
        p.rightMargin = Ui.dp(this, 20);
        card.addView(i, p);
        LinearLayout col = Ui.column(this);
        col.addView(Ui.heading(Ui.text(this, name, 20, Ui.TEXT)));
        TextView count = Ui.text(this, "", 14, Ui.MUTED);
        col.addView(count);
        card.addView(col);
        fill(card);
        return count;
    }

    private static void label(TextView t, int n, String one, String many) { t.setText(n + " " + (n == 1 ? one : many)); }

    @Override
    public void onLibraryChanged() {
        label(music, Library.get().count(false), "Titel", "Titel");
        label(videos, Library.get().count(true), "Video", "Videos");
        label(playlists, Playlists.get().all().size(), "Playlist", "Playlists");
        onPlayerChanged();
    }

    @Override
    public void onPlayerChanged() {
        Library.Track t = Player.get().current();
        title.setText(t == null ? "Nichts ausgewählt" : t.display());
        Ui.playing(toggle, Player.get().isPlaying());
    }

    @Override
    public void onServerChanged() {
        boolean on = WebServer.get().isRunning();
        Ui.style(wifi, on);
        String a = on ? WebServer.get().address() : null;
        wifi.setText(a == null ? "WLAN-Zugriff" : a);
    }
}
