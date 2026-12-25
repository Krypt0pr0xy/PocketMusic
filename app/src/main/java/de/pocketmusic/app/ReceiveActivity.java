package de.pocketmusic.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Nimmt Lieder und Playlists an, die jemand geteilt hat. */
public final class ReceiveActivity extends BaseActivity {
    private TextView info;
    private Button open, save;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scrollScreen("Geteilte Musik");
        info = add(Ui.text(this, "", 16, Ui.TEXT));
        open = Ui.button(this, "Anzeigen", true, null);
        open.setVisibility(android.view.View.GONE);
        final List<Uri> l = uris(getIntent());
        if (l.isEmpty()) {
            info.setText("Hier ist keine Musik dabei.");
            return;
        }
        info.setText(l.size() == 1 ? "Diese Datei in PocketMusic speichern?" : l.size() + " Dateien in PocketMusic speichern?");
        save = add(Ui.button(this, "Speichern", true, v -> {
            save.setEnabled(false);
            receive(l);
        }));
        add(open);
    }

    @SuppressWarnings("deprecation")
    private static List<Uri> uris(Intent i) {
        List<Uri> l = new ArrayList<>();
        if (Intent.ACTION_VIEW.equals(i.getAction())) l.add(i.getData());
        else if (Intent.ACTION_SEND.equals(i.getAction())) l.add((Uri) i.getParcelableExtra(Intent.EXTRA_STREAM));
        else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            List<Uri> all = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (all != null) l.addAll(all);
        }
        for (java.util.Iterator<Uri> n = l.iterator(); n.hasNext(); ) {
            Uri u = n.next();
            if (u == null || !"content".equals(u.getScheme())) n.remove(); // keine Pfade in fremde oder eigene Ordner
        }
        return l;
    }

    private void receive(final List<Uri> l) {
        final Context c = getApplicationContext();
        info.setText("Wird gespeichert …");
        new Thread(() -> {
            int songs = 0;
            String list = null, error = null;
            for (int i = 0; i < l.size() && error == null; i++) {
                final int at = i + 1;
                InputStream in = null;
                try {
                    String name = WebServer.clean(ImportActivity.name(c, l.get(i)));
                    in = c.getContentResolver().openInputStream(l.get(i));
                    if (in == null) throw new IOException("leer");
                    if (name.toLowerCase(java.util.Locale.US).endsWith(".zip")) list = Share.unpack(in, n -> say("Lied " + n + " wird gespeichert …"));
                    else if (Boolean.FALSE.equals(Library.videoType(name))) {
                        if (l.size() > 1) say(at + " von " + l.size() + " …");
                        Share.store(name, in);
                        songs++;
                    }
                } catch (Library.StoreException e) {
                    error = e.getMessage();
                } catch (Exception e) {
                    android.util.Log.w("PocketMusic", "Empfang fehlgeschlagen", e);
                    error = "Die Datei lässt sich nicht lesen.";
                } finally {
                    Library.close(in);
                }
            }
            Library.get().scan();
            final String name = list, text = error != null ? error : list != null ? "Playlist „" + list + "“ ist da."
                    : songs == 0 ? "Hier ist keine Musik dabei." : songs == 1 ? "Das Lied ist in deiner Musik." : songs + " Lieder sind in deiner Musik.";
            final boolean ok = list != null || songs > 0;
            Ui.MAIN.post(() -> {
                info.setText(text);
                save.setVisibility(ok ? android.view.View.GONE : android.view.View.VISIBLE);
                save.setEnabled(true);
                open.setVisibility(ok ? android.view.View.VISIBLE : android.view.View.GONE);
                open.setOnClickListener(v -> {
                    startActivity(name == null ? new Intent(this, MusicActivity.class) : new Intent(this, PlaylistActivity.class).putExtra("name", name));
                    finish();
                });
            });
        }, "receive").start();
    }

    private void say(String s) { Ui.MAIN.post(() -> info.setText(s)); }
}
