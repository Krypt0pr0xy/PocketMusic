package de.pocketmusic.app;

import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

public final class WifiActivity extends BaseActivity {
    private Button toggle;
    private TextView address, pin;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scrollScreen("WLAN-Zugriff");
        toggle = add(Ui.button(this, "", true, v -> {
            WebServer s = WebServer.get();
            if (s.isRunning()) s.stop();
            else {
                String error = s.start();
                if (error != null) Ui.toast(this, error);
            }
        }));
        add(Ui.text(this, "Diese Adresse am PC oder Handy im Browser öffnen:", 16, Ui.MUTED));
        address = add(Ui.bold(Ui.text(this, "", 24, Ui.ACCENT)));
        add(Ui.text(this, "PIN", 16, Ui.MUTED));
        pin = add(Ui.heading(Ui.text(this, "", 44, Ui.TEXT)));
        add(Ui.button(this, "Neue PIN", false, v -> {
            WebServer.get().newPin();
            onServerChanged();
        }));
        add(Ui.text(this, "Die Verbindung ist unverschlüsselt. Nur im eigenen Heim-WLAN verwenden.\n\n"
                + "Schaltet sich nach 15 Minuten ohne Nutzung ab.", 14, Ui.MUTED));
        String path = Library.get().root().getPath();
        add(Ui.text(this, "Speicher: " + (Library.get().removable() ? "microSD" : "intern") + ", "
                + Ui.size(Library.get().free()) + " frei\n" + path
                + (path.contains("/Android/data/") ? "\n\nAchtung: Beim Deinstallieren der App löscht Android diesen Ordner, außer du wählst dabei „App-Daten behalten“ (ab Android 10). Updates sind unproblematisch." : ""),
                14, Ui.MUTED));
    }

    @Override
    public void onServerChanged() {
        boolean on = WebServer.get().isRunning();
        String a = on ? WebServer.get().address() : null;
        toggle.setText(on ? "Ausschalten" : "Einschalten");
        Ui.style(toggle, !on);
        address.setText(!on ? "Ausgeschaltet" : a == null ? "Adresse unbekannt" : a);
        address.setTextColor(on ? Ui.ACCENT : Ui.MUTED);
        pin.setText(WebServer.get().pin());
    }
}
