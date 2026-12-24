package de.pocketmusic.app;

import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Text zum laufenden Titel; mit Zeitangaben läuft er mit. */
public final class LyricsActivity extends BaseActivity {
    private Track track;
    private TextView info;
    private Button search;
    private ScrollView scroll;
    private LinearLayout lines;
    private List<Cues.Cue> cues = new ArrayList<>();
    private int active = -1;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            highlight();
            Ui.MAIN.postDelayed(this, 300);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Songtext");
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        search = add(Ui.button(this, "Im Internet suchen", true, v -> search()));
        scroll = fill(new ScrollView(this));
        lines = Ui.column(this);
        scroll.addView(lines);
    }

    @Override
    protected void onResume() {
        super.onResume();
        tick.run();
    }

    @Override
    protected void onPause() {
        Ui.MAIN.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    public void onPlayerChanged() {
        Track t = Player.get().current();
        if (t == null ? track == null && active != -1 : t.equals(track)) return;
        track = t;
        show();
    }

    private void show() {
        lines.removeAllViews();
        cues = new ArrayList<>();
        active = -1;
        File f = track == null ? null : Library.side(track, "lrc");
        if (f != null) {
            try {
                cues = Cues.lrc(Json.text(new FileInputStream(f), 1 << 20));
            } catch (IOException e) {
                android.util.Log.w("PocketMusic", "Songtext unlesbar", e);
            }
        }
        boolean file = track != null && track.file != null;
        search.setVisibility(cues.isEmpty() && file ? View.VISIBLE : View.GONE);
        info.setText(track == null ? "Nichts ausgewählt" : !cues.isEmpty() ? track.display()
                : file ? track.display() + "\n\nKein Text vorhanden. Eine .lrc-Datei mit gleichem Namen lässt sich im Browser hochladen, "
                + "oder die App sucht bei lrclib.net. Dabei werden Titel und Interpret dorthin geschickt." : "Hierzu gibt es keinen Songtext.");
        for (Cues.Cue c : cues) {
            TextView t = Ui.text(this, c.text, 18, c.from < 0 ? Ui.TEXT : Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            if (c.from >= 0) t.setOnClickListener(v -> Player.get().seek(c.from / 1000));
            lines.addView(t);
        }
    }

    private void highlight() {
        int i = Cues.at(cues, Player.get().posMs());
        if (i == active) return;
        if (active >= 0) ((TextView) lines.getChildAt(active)).setTextColor(Ui.MUTED);
        active = i;
        if (i < 0) return;
        TextView t = (TextView) lines.getChildAt(i);
        t.setTextColor(Ui.ACCENT);
        scroll.smoothScrollTo(0, t.getTop() - scroll.getHeight() / 2 + t.getHeight() / 2);
    }

    private void search() {
        final Track t = track;
        search.setVisibility(View.GONE);
        info.setText("Sucht …");
        new Thread(() -> {
            String error = null;
            try {
                String text = find(t);
                if (text == null) error = "Kein Text gefunden.";
                else Library.get().storeSide(Library.sideFile(t, "lrc").getName(), new ByteArrayInputStream(text.getBytes(Library.UTF8)),
                        text.getBytes(Library.UTF8).length, n -> { });
            } catch (Library.StoreException e) {
                error = e.getMessage();
            } catch (IOException | JSONException e) {
                error = "lrclib.net ist nicht erreichbar. Besteht eine Internetverbindung?";
            }
            final String message = error;
            Ui.MAIN.post(() -> {
                if (!t.equals(track)) return;
                show();
                if (message != null) Ui.toast(this, message);
            });
        }, "lyrics").start();
    }

    private static String find(Track t) throws IOException, JSONException {
        String url = "https://lrclib.net/api/search?track_name=" + Uri.encode(t.display()) + (t.artist.isEmpty() ? "" : "&artist_name=" + Uri.encode(t.artist));
        return best(new JSONArray(Json.text(Downloader.open(url).getInputStream(), 4 << 20)), t.dur);
    }

    /** Mitlaufender Text mit passender Länge zuerst */
    static String best(JSONArray a, int dur) {
        String plain = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || (dur > 0 && Math.abs(o.optDouble("duration", 0) - dur) > 5)) continue;
            if (!o.isNull("syncedLyrics") && !o.optString("syncedLyrics").isEmpty()) return o.optString("syncedLyrics");
            if (plain == null && !o.isNull("plainLyrics") && !o.optString("plainLyrics").isEmpty()) plain = o.optString("plainLyrics");
        }
        return plain;
    }
}
