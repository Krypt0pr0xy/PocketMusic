package de.pocketmusic.app;

import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Startseite, auch als Startbildschirm des Handys nutzbar. */
public final class MainActivity extends BaseActivity {
    private Button music, videos, playlists, toggle, wifi;
    private TextView title;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen(null);
        TextView head = Ui.heading(Ui.text(this, "PocketMusic", 26, Ui.TEXT));
        add(head);
        music = fill(tile(MusicActivity.class));
        videos = fill(tile(VideosActivity.class));
        playlists = fill(tile(PlaylistsActivity.class));
        wifi = Ui.button(this, "WLAN-Zugriff", false, v -> open(WifiActivity.class));
        add(wifi);
        Button[] more = {Ui.button(this, "Freie Musik", false, v -> open(SearchActivity.class)),
                Ui.button(this, "Link laden", false, v -> open(DownloadActivity.class)),
                Ui.button(this, "Einstellungen", false, v -> open(SettingsActivity.class))};
        for (Button x : more) {
            x.setTextSize(14);
            x.setSingleLine(true);
        }
        add(Ui.row(this, more));

        LinearLayout mini = new LinearLayout(this);
        mini.setGravity(Gravity.CENTER_VERTICAL);
        mini.setBackground(Ui.box(this, Ui.SURFACE, Ui.SURFACE_PRESSED));
        int p = Ui.dp(this, 8);
        mini.setPadding(p * 2, p, p, p);
        title = Ui.oneLine(Ui.text(this, "", 17, Ui.TEXT));
        mini.addView(title, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        toggle = Ui.button(this, "Abspielen", true, v -> Player.get().toggle());
        mini.addView(toggle, new LinearLayout.LayoutParams(Ui.dp(this, 120), Ui.WRAP));
        mini.setOnClickListener(v -> open(NowPlayingActivity.class));
        root.addView(mini, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Updater.autoCheck(this);
    }

    private void open(Class<?> c) { startActivity(new Intent(this, c)); }

    private Button tile(final Class<?> c) {
        Button b = Ui.button(this, "", false, v -> open(c));
        b.setTextSize(24);
        return b;
    }

    private static void label(Button b, String name, int n, String one, String many) {
        SpannableStringBuilder s = new SpannableStringBuilder(name + "\n");
        int from = s.length();
        s.append(String.valueOf(n)).append(" ").append(n == 1 ? one : many);
        s.setSpan(new RelativeSizeSpan(0.65f), from, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(s);
    }

    @Override
    public void onLibraryChanged() {
        label(music, "Musik", Library.get().count(false), "Titel", "Titel");
        label(videos, "Videos", Library.get().count(true), "Video", "Videos");
        label(playlists, "Playlists", Playlists.get().all().size(), "Playlist", "Playlists");
        onPlayerChanged();
    }

    @Override
    public void onPlayerChanged() {
        Library.Track t = Player.get().current();
        title.setText(t == null ? "Nichts ausgewählt" : t.display());
        toggle.setText(Player.get().isPlaying() ? "Pause" : "Abspielen");
    }

    @Override
    public void onServerChanged() {
        boolean on = WebServer.get().isRunning();
        Ui.style(wifi, on);
        String a = on ? WebServer.get().address() : null;
        wifi.setText(a == null ? "WLAN-Zugriff" : a);
    }
}
