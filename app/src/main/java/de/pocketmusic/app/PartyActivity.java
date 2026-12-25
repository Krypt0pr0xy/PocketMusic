package de.pocketmusic.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/** Gemeinsam hören: Runde starten oder beitreten */
public final class PartyActivity extends BaseActivity implements Party.Listener {
    private TextView members;
    private String shown = "";
    private LinearLayout found;

    @Override protected int tab() { return TOGETHER; }
    @Override protected boolean top() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        build();
    }

    private void build() {
        scrollScreen("Gemeinsam hören");
        shown = key();
        members = null;
        found = null;
        if (Party.get().active()) host();
        else choose();
    }

    private static String key() { return Party.get().code() + Party.get().link(); }

    private void host() {
        String link = Party.get().link(), code = Party.get().code();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        add(Ui.text(this, "Alle Handys müssen im selben WLAN oder in deinem Hotspot sein. Dann in der App die Runde suchen und den Code eingeben, oder mit der Kamera scannen:", 15, Ui.TEXT));
        if (link != null) {
            ImageView qr = new ImageView(this);
            BitmapDrawable d = new BitmapDrawable(getResources(), Qr.bitmap(link, 8));
            d.setFilterBitmap(false);
            qr.setImageDrawable(d);
            qr.setContentDescription("QR-Code zum Beitreten");
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 230), Ui.dp(this, 230));
            p.gravity = Gravity.CENTER_HORIZONTAL;
            p.bottomMargin = Ui.dp(this, 12);
            root.addView(qr, p);
        }
        TextView c = Ui.heading(Ui.text(this, "Code " + code.substring(0, 3) + " " + code.substring(3), 26, Ui.ACCENT));
        c.setGravity(Gravity.CENTER);
        add(c);
        TextView a = Ui.text(this, link == null ? "Adresse unbekannt" : link, 14, Ui.MUTED);
        a.setGravity(Gravity.CENTER);
        a.setTextIsSelectable(true);
        add(a);
        members = add(Ui.text(this, "", 16, Ui.TEXT));
        add(Ui.toggle(this, "Gäste stimmen über die Reihenfolge ab", Party.get().voting(), v -> Party.get().setVoting(v)));
        add(Ui.toggle(this, "Orchester: mehrere Handys, ein Klang", Party.get().orchestra(), v -> {
            Party.get().setOrchestra(v);
            build();
        }));
        if (Party.get().orchestra()) {
            add(Ui.text(this, "Dieses Handy spielt:", 14, Ui.MUTED));
            add(roles(this, Effects::setRole));
            add(Ui.text(this, "Die Gäste bekommen abwechselnd rechts und links und können es bei sich ändern. Stell die Handys entsprechend auf.", 14, Ui.MUTED));
        }
        add(Ui.row(this, Ui.button(this, "Musik wählen", false, v -> startActivity(new Intent(this, MusicActivity.class))),
                Ui.button(this, "Warteschlange", false, v -> startActivity(new Intent(this, QueueActivity.class)))));
        add(Ui.button(this, "Runde beenden", true, v -> Party.get().stop()));
        add(Ui.text(this, "Du steuerst die Musik. Gäste können Lieder hinzufügen, auch von ihrem eigenen Handy. "
                + "Nach der Runde werden diese Lieder überall gelöscht.", 14, Ui.MUTED));
        showMembers();
    }

    /** Auswahl der Lautsprecher-Rolle */
    static LinearLayout roles(BaseActivity a, final Ui.Callback<String> chosen) {
        final android.widget.Button[] b = new android.widget.Button[Effects.ROLES.length];
        for (int i = 0; i < b.length; i++) {
            final int n = i;
            b[i] = Ui.chip(a, Effects.ROLE_NAMES[i], Effects.ROLES[i].equals(Effects.role()), v -> {
                chosen.run(Effects.ROLES[n]);
                for (int k = 0; k < b.length; k++) Ui.chip(b[k], k == n);
            });
            b[i].setPadding(0, 0, 0, 0);
            b[i].setTextSize(13);
            b[i].setSingleLine(true);
        }
        return Ui.row(a, b);
    }

    private void choose() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        add(Ui.text(this, "Mehrere Handys spielen dieselbe Musik im selben Takt, ohne Internet. Es reicht, wenn alle im selben WLAN sind oder ein Handy seinen Hotspot einschaltet.", 15, Ui.TEXT));
        add(Ui.section(this, "Dein Name"));
        EditText name = add(Ui.edit(this, "Name"));
        name.setText(Party.name(this));
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { Party.setName(PartyActivity.this, s.toString()); }
        });
        add(Ui.section(this, "Gastgeber"));
        add(Ui.button(this, "Runde starten", true, v -> {
            Guest.get().leave("");
            String error = Party.get().start();
            if (error == null) build();
            else Ui.toast(this, error);
        }));
        add(Ui.button(this, "Hotspot-Einstellungen öffnen", false, v -> hotspot()));
        add(Ui.section(this, "Mithören"));
        add(Ui.button(this, "Runden in der Nähe suchen", true, v -> search()));
        found = add(Ui.column(this));
        add(Ui.button(this, "Adresse eingeben", false, v ->
                Dialogs.input(this, "Adresse des Gastgebers", "192.168.", a -> code(a))));
        add(Ui.text(this, "Oder den QR-Code des Gastgebers mit der Kamera scannen. Das geht auch ohne App, mit iPhone und PC.", 14, Ui.MUTED));
    }

    private void hotspot() {
        try {
            startActivity(new Intent("android.settings.TETHER_SETTINGS"));
        } catch (ActivityNotFoundException | SecurityException e) {
            startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
        }
    }

    private void search() {
        final LinearLayout box = found;
        box.removeAllViews();
        box.addView(Ui.text(this, "Sucht …", 14, Ui.MUTED));
        new Thread(() -> {
            final Map<String, String> l = Guest.find(getApplicationContext());
            Ui.MAIN.post(() -> {
                if (box != found) return;
                box.removeAllViews();
                if (l.isEmpty()) box.addView(Ui.text(this, "Keine Runde gefunden. Seid ihr im selben WLAN? Der QR-Code geht auch.", 14, Ui.MUTED));
                for (final Map.Entry<String, String> e : l.entrySet()) {
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
                    p.bottomMargin = Ui.dp(this, 8);
                    box.addView(Ui.button(this, e.getValue(), false, v -> code(e.getKey())), p);
                }
            });
        }, "party-find").start();
    }

    private void code(final String host) {
        Dialogs.input(this, "Code des Gastgebers", "", c -> {
            String link = Guest.link(host, c);
            if (link == null) {
                Ui.toast(this, "Adresse oder Code ist ungültig. Der Code hat sechs Ziffern.");
                return;
            }
            Guest.get().join(link);
            startActivity(new Intent(this, GuestActivity.class));
            finish();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        Party.get().setListener(this);
        onPartyChanged();
    }

    @Override
    protected void onPause() {
        Party.get().setListener(null);
        super.onPause();
    }

    @Override
    public void onPartyChanged() {
        if (!shown.equals(key())) build();
        showMembers();
    }

    @Override public void onServerChanged() { onPartyChanged(); }

    private void showMembers() {
        if (members == null) return;
        List<String> l = Party.get().names();
        members.setText(l.isEmpty() ? "Noch niemand da." : (l.size() == 1 ? "1 Gast: " : l.size() + " Gäste: ") + android.text.TextUtils.join(", ", l));
        members.setVisibility(View.VISIBLE);
    }
}
