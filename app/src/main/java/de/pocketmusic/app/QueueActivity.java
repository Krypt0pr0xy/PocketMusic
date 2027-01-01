package de.pocketmusic.app;

import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

/** Was als Nächstes kommt */
public final class QueueActivity extends BaseActivity {
    private RowAdapter<Track> adapter;
    private DragList list;
    private TextView info;

    @Override protected boolean split() { return false; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Warteschlange");
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        final RowAdapter<Track> plain = RowAdapter.tracks(this);
        adapter = new RowAdapter<Track>(this, RowAdapter.COVER) {
            @Override
            void bind(Track t, Holder h) {
                plain.bind(t, h);
                int v = Party.get().active() && Party.get().voting() ? Party.get().votes(t.id) : 0;
                if (v > 0) h.sub.setText((v == 1 ? "1 Stimme" : v + " Stimmen") + "  ·  " + h.sub.getText());
            }
        };
        adapter.more = this::menu;
        adapter.drag = true;
        list = fill(new DragList(this, adapter, (from, to) -> Player.get().move(from, to)));
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> Player.get().jump(i));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            menu(adapter.items.get(i));
            return true;
        });
        adapter.set(Player.get().queue());
        list.setSelection(Math.max(0, Player.get().index() - 1));
    }

    private void menu(Track t) {
        final Player p = Player.get();
        new AlertDialog.Builder(this).setTitle(t.display())
                .setItems(new String[]{"Als Nächstes spielen", "Nach oben", "Nach unten", "Entfernen"}, (d, i) -> {
                    int at = p.queue().indexOf(t);
                    if (i == 0) p.enqueue(java.util.Collections.singletonList(t), true);
                    else if (i == 1) p.move(at, at - 1);
                    else if (i == 2) p.move(at, at + 1);
                    else p.removed(t);
                }).show();
    }

    @Override
    public void onPlayerChanged() {
        if (list.dragging()) return;
        adapter.set(Player.get().queue());
        info.setText(adapter.items.isEmpty() ? "Die Warteschlange ist leer." : "Antippen spielt, am Griff rechts verschiebst du.");
    }
}
