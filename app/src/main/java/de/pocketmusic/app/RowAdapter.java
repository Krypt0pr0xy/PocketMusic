package de.pocketmusic.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Listenzeile mit Titel, Nebentext, optionalem Bild und optionaler Taste rechts. */
abstract class RowAdapter<T> extends BaseAdapter {
    /** Bild: keines, Vorschaubild eines Videos, Cover, rundes Bild */
    static final int PLAIN = 0, WIDE = 1, COVER = 2, ROUND = 3;

    static final class Holder {
        ImageView image;
        TextView title, sub;
        /** Taste rechts, siehe {@link #more} */
        ImageButton more;
        private boolean selected;
        private View handle;
        private int moreIcon;

        /** Herz auf der Taste */
        void heart(boolean on) {
            icon(on ? R.drawable.ic_favorite : R.drawable.ic_favorite_border, on ? "Aus den Favoriten entfernen" : "Zu den Favoriten", on ? Ui.ACCENT : Ui.MUTED);
        }

        /** Anderes Symbol auf der Taste */
        void icon(int res, String label, int color) {
            if (moreIcon == res * 31 + color) return;
            moreIcon = res * 31 + color;
            more.setImageDrawable(Ui.icon(more.getContext(), res, color));
            more.setContentDescription(label);
        }
    }

    private final Context c;
    private final int image;
    List<T> items = new ArrayList<>();
    java.util.Set<T> selected = java.util.Collections.emptySet();
    /** Taste rechts in der Zeile, null = keine. Vor dem Anzeigen setzen */
    Ui.Callback<T> more;

    /** Griff rechts zum Verschieben, für {@link DragList} */
    boolean drag;
    private T held;

    /** Diese Zeile wird gerade verschoben, -1 = keine */
    void hold(int i) {
        held = i < 0 ? null : items.get(i);
        notifyDataSetChanged();
    }

    void shift(int from, int to) {
        items.add(to, items.remove(from));
        notifyDataSetChanged();
    }

    RowAdapter(Context c, int image) {
        this.c = c;
        this.image = image;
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
    @SuppressWarnings("unchecked")
    public View getView(int i, View v, ViewGroup parent) {
        if (v == null) {
            Holder h = new Holder();
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Ui.dp(c, 64));
            int p = Ui.dp(c, 8);
            row.setPadding(0, p * 3 / 4, 0, p * 3 / 4);
            h.image = Art.view(c, image == ROUND);
            h.image.setVisibility(image == PLAIN ? View.GONE : View.VISIBLE);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(Ui.dp(c, image == WIDE ? 107 : 52), Ui.dp(c, image == WIDE ? 60 : 52));
            ip.rightMargin = Ui.dp(c, 12);
            row.addView(h.image, ip);
            LinearLayout col = Ui.column(c);
            col.addView(h.title = Ui.oneLine(Ui.plain(Ui.text(c, "", 16, Ui.TEXT))));
            col.addView(h.sub = Ui.oneLine(Ui.plain(Ui.text(c, "", 13, Ui.MUTED))));
            h.sub.setPadding(0, p / 4, 0, 0);
            row.addView(col, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
            h.more = Ui.iconButton(c, R.drawable.ic_more, "Mehr", Ui.MUTED, x -> more.run((T) x.getTag()));
            h.more.setFocusable(false); // sonst nimmt die Zeile kein Antippen mehr an
            row.addView(h.more, Ui.dp(c, 44), Ui.dp(c, 48));
            if (drag) {
                ImageView g = new ImageView(c);
                g.setImageDrawable(Ui.icon(c, R.drawable.ic_drag, Ui.MUTED));
                g.setScaleType(ImageView.ScaleType.CENTER);
                g.setContentDescription("Verschieben");
                row.addView(h.handle = g, Ui.dp(c, 40), Ui.dp(c, 48));
            }
            row.setTag(h);
            v = row;
        }
        Holder h = (Holder) v.getTag();
        T item = items.get(i);
        if (h.handle != null) h.handle.setVisibility(selected.isEmpty() ? View.VISIBLE : View.GONE);
        if (h.selected != (selected.contains(item) || item.equals(held))) {
            h.selected = !h.selected;
            int s = h.selected && image == PLAIN ? Ui.dp(c, 12) : 0;
            v.setPadding(s, v.getPaddingTop(), 0, v.getPaddingBottom());
            v.setBackground(Ui.rowCard(c, h.selected));
        }
        h.more.setTag(item);
        h.more.setVisibility(more == null || !selected.isEmpty() ? View.GONE : View.VISIBLE);
        bind(item, h);
        return v;
    }

    /** Titelliste, der laufende Titel ist hervorgehoben. */
    static RowAdapter<Library.Track> tracks(Context c) {
        return new RowAdapter<Library.Track>(c, COVER) {
            @Override void bind(Library.Track t, Holder h) { track(t, h); }
        };
    }

    static void track(Library.Track t, Holder h) {
        h.title.setText(t.display());
        h.title.setTextColor(t.equals(Player.get().current()) ? Ui.ACCENT : Ui.TEXT);
        h.sub.setText((t.artist.length() == 0 ? "Unbekannter Interpret" : t.artist) + (t.dur > 0 ? "  ·  " + Ui.time(t.dur) : ""));
        Art.show(h.image, t, false);
    }
}
