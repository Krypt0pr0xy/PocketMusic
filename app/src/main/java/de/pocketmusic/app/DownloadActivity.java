package de.pocketmusic.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.ListView;

import de.pocketmusic.app.Downloader.Item;

import java.io.IOException;

/** Musik und Videos über einen Link laden, auch über „Teilen“ aus dem Browser. */
public final class DownloadActivity extends BaseActivity implements Downloader.Listener {
    private EditText link;
    private Storage storage;
    private RowAdapter<Item> adapter;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            onDownloadsChanged();
            Ui.MAIN.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Downloads");
        link = add(Ui.edit(this, "https://…"));
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        add(Ui.row(this, Ui.button(this, "Einfügen", false, v -> paste()),
                Ui.button(this, "Anhören", false, v -> listen(link.getText().toString())),
                Ui.button(this, "Laden", true, v -> load(link.getText().toString()))));
        add(Ui.text(this, "Link zu einer Datei, zu einer Seite mit eingebetteter Datei, zu einem Podcast-Feed (neueste Folge) oder zu einem Audiobeitrag von srf.ch. "
                + "YouTube, Spotify und Ähnliches gehen nicht.", 14, Ui.MUTED));
        storage = new Storage(this, false);
        add(storage.view);
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Item>(this, RowAdapter.PLAIN) {
            @Override
            void bind(Item i, Holder h) {
                h.title.setText(i.name);
                h.sub.setText(describe(i));
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, n, id) -> {
            final Item i = adapter.items.get(n);
            if (i.active()) Dialogs.confirm(this, "Download abbrechen?", "Ja, abbrechen", () -> Downloader.get().remove(i.id));
            else if (i.error.length() > 0) Ui.toast(this, i.error);
            else Downloader.get().remove(i.id);
        });
        if (b == null) share(getIntent());
    }

    private static String describe(Item i) {
        if (i.state == Downloader.WAIT) return "Wartet";
        if (i.state == Downloader.DONE) return "Fertig · " + Ui.size(i.got);
        if (i.state == Downloader.ERROR) return i.error;
        if (i.size > 0) return i.got * 100 / i.size + " % von " + Ui.size(i.size);
        return i.got > 0 ? Ui.size(i.got) + " geladen" : "Verbindet …";
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        share(i);
    }

    private void share(Intent i) {
        if (!Intent.ACTION_SEND.equals(i.getAction())) return;
        final String text = i.getStringExtra(Intent.EXTRA_TEXT), url = Downloader.findLink(text);
        if (url == null || !Srf.match(url)) {
            load(text);
            return;
        }
        new AlertDialog.Builder(this).setTitle("Beitrag von SRF").setItems(new String[]{"Direkt hören (braucht Internet)", "Auf das Handy laden"}, (d, n) -> {
            if (n == 0) listen(url);
            else load(url);
        }).show();
    }

    private void listen(final String text) {
        Ui.toast(this, "Öffnet den Beitrag …");
        new Thread(() -> {
            Library.Track t = null;
            String e = null;
            try {
                t = Downloader.stream(text);
            } catch (Library.StoreException x) {
                e = x.getMessage();
            } catch (IOException | RuntimeException x) {
                e = "Verbindung fehlgeschlagen. Stimmt der Link?";
            }
            final Library.Track found = t;
            final String error = e;
            Ui.MAIN.post(() -> {
                if (isFinishing()) return;
                if (found == null) {
                    Ui.toast(this, error);
                    return;
                }
                Player.get().playList(java.util.Collections.singletonList(found), 0);
                NowPlayingActivity.open(this);
            });
        }, "listen").start();
    }

    private void paste() {
        ClipData c = ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        String url = c == null || c.getItemCount() == 0 ? null : Downloader.findLink(String.valueOf(c.getItemAt(0).coerceToText(this)));
        if (url == null) Ui.toast(this, "In der Zwischenablage ist kein Link.");
        else link.setText(url);
    }

    private void load(String text) {
        if (Downloader.get().add(text)) link.setText("");
        else Ui.toast(this, "Das ist kein Link. Er muss mit http:// oder https:// beginnen.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        Downloader.get().addListener(this);
        tick.run();
    }

    @Override
    protected void onPause() {
        Ui.MAIN.removeCallbacks(tick);
        Downloader.get().removeListener(this);
        super.onPause();
    }

    @Override
    public void onDownloadsChanged() {
        adapter.set(Downloader.get().list());
        storage.update();
    }
}
