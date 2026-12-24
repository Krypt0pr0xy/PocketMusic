package de.pocketmusic.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Listenzeile mit Titel, Nebentext und optionalem Bild. */
abstract class RowAdapter<T> extends BaseAdapter {
    static final class Holder {
        ImageView image;
        TextView title, sub;
        private boolean selected;
    }

    private final Context c;
    private final boolean images;
    List<T> items = new ArrayList<>();
    java.util.Set<T> selected = java.util.Collections.emptySet();

    RowAdapter(Context c, boolean images) {
        this.c = c;
        this.images = images;
    }

    abstract void bind(T item, Holder h);

    void set(List<T> l) {
        items = l;
        notifyDataSetChanged();
    }

    @Override public int getCount() { return items.size(); }
    @Override public Object getItem(int i) { return items.get(i); }
    @Override public long getItemId(int i) { return i; }

    @Override
    public View getView(int i, View v, ViewGroup parent) {
        if (v == null) {
            Holder h = new Holder();
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(c, 64));
            int p = Ui.dp(c, 8);
            row.setBackground(Ui.rowCard(c, false));
            int side = row.getBackground() == null ? 0 : p * 2;
            row.setPadding(side, p, side, p);
            h.image = new ImageView(c);
            h.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            h.image.setBackgroundColor(Ui.SURFACE_PRESSED);
            h.image.setVisibility(images ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(Ui.dp(c, 107), Ui.dp(c, 60));
            ip.rightMargin = Ui.dp(c, 12);
            row.addView(h.image, ip);
            LinearLayout col = Ui.column(c);
            col.addView(h.title = Ui.oneLine(Ui.heading(Ui.text(c, "", 16, Ui.TEXT))));
            col.addView(h.sub = Ui.oneLine(Ui.text(c, "", 14, Ui.MUTED)));
            row.addView(col, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
            row.setTag(h);
            v = row;
        }
        Holder h = (Holder) v.getTag();
        T item = items.get(i);
        if (h.selected != selected.contains(item)) {
            h.selected = !h.selected;
            int l = v.getPaddingLeft(), t = v.getPaddingTop(), r = v.getPaddingRight(), b = v.getPaddingBottom();
            v.setBackground(Ui.rowCard(c, h.selected));
            v.setPadding(l, t, r, b);
        }
        bind(item, h);
        return v;
    }

    /** Titelliste, der laufende Titel ist hervorgehoben. */
    static RowAdapter<Library.Track> tracks(Context c) {
        return new RowAdapter<Library.Track>(c, false) {
            @Override
            void bind(Library.Track t, Holder h) {
                h.title.setText(t.display());
                h.title.setTextColor(t.equals(Player.get().current()) ? Ui.ACCENT : Ui.TEXT);
                h.sub.setText((t.artist.length() == 0 ? "Unbekannter Interpret" : t.artist) + (t.dur > 0 ? "  ·  " + Ui.time(t.dur) : ""));
            }
        };
    }
}
