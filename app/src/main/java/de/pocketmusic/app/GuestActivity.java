package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Mithören bei einem Gastgeber */
public final class GuestActivity extends BaseActivity implements Guest.Listener {
    private TextView title, artist, info, ahead, next;
    private LinearLayout roles;
    private String shownRole = "";
    private Button mute;
    private RowAdapter<JSONObject> adapter;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            showInfo();
            Ui.MAIN.postDelayed(this, 1000);
        }
    };

    @Override protected int tab() { return TOGETHER; }
    @Override protected boolean top() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Mithören");
        title = Ui.heading(Ui.text(this, "", 22, Ui.TEXT));
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(2);
        root.addView(title);
        artist = Ui.oneLine(Ui.text(this, "", 16, Ui.MUTED));
        artist.setGravity(Gravity.CENTER);
        add(artist);
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        info.setGravity(Gravity.CENTER);
        mute = Ui.button(this, "", false, v -> Guest.get().mute(!Guest.get().muted()));
        add(Ui.row(this, mute, Ui.button(this, "Verlassen", false, v -> Guest.get().leave(""))));
        ahead = Ui.text(this, "", 14, Ui.TEXT);
        root.addView(ahead);
        SeekBar s = Ui.seekBar(this);
        s.setContentDescription("Ton früher oder später");
        s.setMax(40); // -400 bis +400 ms in Schritten von 20
        s.setProgress(20 + Guest.get().ahead() / 20);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar x, int v, boolean user) {
                if (user) Guest.get().setAhead((v - 20) * 20);
                showAhead();
            }
            @Override public void onStartTrackingTouch(SeekBar x) {}
            @Override public void onStopTrackingTouch(SeekBar x) {}
        });
        root.addView(s, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 44)));
        showAhead();
        add(Ui.button(this, "Lied hinzufügen", true, v -> startActivity(new Intent(this, PartyAddActivity.class))));
        roles = Ui.column(this);
        add(roles);
        next = add(Ui.section(this, "Als Nächstes"));
        fills.add(next); // bleibt über der Liste
        ListView list = fill(Ui.list(this));
        list.setOnItemClickListener((p, v, i, id) -> vote(adapter.items.get(i)));
        adapter = new RowAdapter<JSONObject>(this, RowAdapter.PLAIN) {
            @Override
            void bind(JSONObject o, Holder h) {
                h.title.setText(o.optString("title"));
                String by = o.optString("by"), a = o.optString("artist");
                int n = o.optInt("votes");
                h.title.setTextColor(o.optBoolean("mine") ? Ui.ACCENT : Ui.TEXT);
                h.sub.setText((voting() ? (n == 1 ? "1 Stimme" : n + " Stimmen") + (a.isEmpty() && by.isEmpty() ? "" : "  ·  ") : "") + (by.isEmpty() ? a : (a.isEmpty() ? "" : a + "  ·  ") + "von " + by));
            }
        };
        list.setAdapter(adapter);
        if (b == null) link(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        link(i);
    }

    /** Aufruf aus der Webseite des Gastgebers: pocketmusic://p?host=…&code=… */
    private void link(Intent i) {
        Uri u = Intent.ACTION_VIEW.equals(i.getAction()) ? i.getData() : null;
        if (u == null || u.isOpaque()) return;
        final String link = Guest.link(u.getQueryParameter("host"), u.getQueryParameter("code"));
        if (link == null) Ui.toast(this, "Dieser Link ist ungültig.");
        else if (Party.get().active()) new AlertDialog.Builder(this).setMessage("Deine eigene Runde beenden und hier mithören?")
                .setPositiveButton("Ja", (d, w) -> Guest.get().join(link)).setNegativeButton("Nein", (d, w) -> finish()).show();
        else Guest.get().join(link);
    }

    private static boolean voting() {
        JSONObject s = Guest.get().state();
        return s != null && s.optBoolean("voting");
    }

    private void vote(final JSONObject o) {
        if (!voting()) return;
        new Thread(() -> {
            try {
                Guest.get().vote(o.optString("id"));
            } catch (java.io.IOException | RuntimeException e) {
                Ui.toast(this, "Die Stimme ist nicht angekommen.");
            }
        }, "party-vote").start();
    }

    private void showAhead() {
        int ms = Guest.get().ahead();
        ahead.setText("Abgleich für deinen Kopfhörer: " + (ms == 0 ? "aus" : Math.abs(ms) + " ms " + (ms > 0 ? "früher" : "später")));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Guest.get().setListener(this);
        onGuestChanged();
        tick.run();
    }

    @Override
    protected void onPause() {
        Guest.get().setListener(null);
        Ui.MAIN.removeCallbacks(tick);
        super.onPause();
    }

    private void showInfo() {
        Guest g = Guest.get();
        JSONObject s = g.state();
        String t = g.info();
        if (g.active() && s != null && t.isEmpty()) {
            t = s.optBoolean("video") ? s.optString("host") + " schaut gerade ein Video." : s.optString("id").isEmpty() ? s.optString("host") + " hat noch nichts ausgewählt."
                    : g.loading() ? "Lädt das Lied …" : !s.optBoolean("playing") ? "Angehalten von " + s.optString("host")
                    : (s.optBoolean("live") ? "Live" : Ui.time(g.pos()) + " / " + Ui.time(s.optInt("dur") / 1000)) + "  ·  " + s.optString("host")
                    + (s.optInt("guests") > 1 ? "  ·  " + s.optInt("guests") + " Gäste" : "");
        }
        info.setText(g.active() ? t : t.isEmpty() ? "Du hörst nicht mehr mit." : t);
    }

    @Override
    public void onGuestChanged() {
        Guest g = Guest.get();
        JSONObject s = g.state();
        title.setText(s == null ? "" : s.optString("title"));
        artist.setText(s == null ? "" : s.optString("artist"));
        mute.setText(g.muted() ? "Weiterhören" : "Hier anhalten");
        mute.setEnabled(g.active());
        List<JSONObject> l = new ArrayList<>();
        JSONArray q = s == null ? null : s.optJSONArray("queue");
        for (int i = 0; q != null && i < q.length(); i++) l.add(q.optJSONObject(i));
        adapter.set(l);
        next.setText(voting() ? "Als Nächstes: antippen gibt deine Stimme" : "Als Nächstes");
        if (!shownRole.equals(Effects.role()) || roles.getChildCount() == 0) {
            shownRole = Effects.role();
            roles.removeAllViews();
            roles.addView(PartyActivity.roles(this, r -> g.setRole(r)));
        }
        showInfo();
    }
}
