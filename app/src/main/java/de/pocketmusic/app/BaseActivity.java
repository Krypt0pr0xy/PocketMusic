package de.pocketmusic.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Gemeinsamer Aufbau: Überschrift, Inhalt, darunter der laufende Titel und die Leiste mit den vier Bereichen. */
abstract class BaseActivity extends Activity implements Player.Listener, Library.Listener, WebServer.Listener {
    /** Bereiche der unteren Leiste, NONE = Seite ohne Leiste */
    static final int NONE = -1, HOME = 0, SEARCH = 1, LIBRARY = 2, TOGETHER = 3;
    private static final String[] NAMES = {"Start", "Suche", "Bibliothek", "Gemeinsam"};
    private static final int[] ICONS = {R.drawable.ic_home, R.drawable.ic_search, R.drawable.ic_library, R.drawable.ic_group};

    protected LinearLayout page, root, bar;
    private LinearLayout chrome;
    private Mini mini;
    private boolean resumed;

    /** Zurück-Taste, solange etwas ausgewählt ist */
    protected Runnable onBack;
    private Theme theme;

    @Override
    protected void onCreate(Bundle b) {
        theme = Theme.current(this);
        setTheme(theme.res);
        Ui.use(theme);
        super.onCreate(b);
        statusBar(theme.header);
        int low = tab() == NONE ? Ui.BG : Ui.SURFACE;
        if (theme.dark) getWindow().setNavigationBarColor(low);
        else if (Build.VERSION.SDK_INT >= 26) {
            getWindow().setNavigationBarColor(low);
            View d = getWindow().getDecorView();
            d.setSystemUiVisibility(d.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        } else getWindow().setNavigationBarColor(0xFF000000);
    }

    /** Dunkle Symbole auf heller Leiste gibt es erst ab Android 6. */
    protected void statusBar(int color) {
        boolean light = Ui.light(color), icons = Build.VERSION.SDK_INT >= 23;
        getWindow().setStatusBarColor(light && !icons ? 0xFF000000 : color);
        if (!icons) return;
        View d = getWindow().getDecorView();
        int f = d.getSystemUiVisibility();
        d.setSystemUiVisibility(light ? f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    }

    /** Seite oben in einer Farbe auslaufen lassen; Stile mit farbiger Kopfzeile behalten diese. */
    protected void tint(int color) {
        if (Ui.HEADER != Ui.BG) return;
        page.setBackground(Ui.fade(color));
        bar.setBackgroundColor(0);
        statusBar(color);
    }

    /** Zu welchem Bereich die Seite gehört */
    protected int tab() { return NONE; }

    /** Startseite eines Bereichs: ohne Zurück-Pfeil, bleibt beim Wechseln offen */
    protected boolean top() { return false; }

    /** Wie screen(), aber für lange Inhalte scrollbar. */
    protected void scrollScreen(String title) {
        screen(title);
        int at = page.indexOfChild(root);
        page.removeView(root);
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        s.addView(root);
        page.addView(s, at, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
    }

    /** Kopfzeile, darunter der Inhalt. */
    protected void screen(String title) {
        page = Ui.column(this);
        page.setBackgroundColor(Ui.BG);
        page.setFocusableInTouchMode(true); // Suchfeld soll nicht sofort den Fokus bekommen
        int p = Ui.dp(this, 16), size = Ui.dp(this, 48);
        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.HEADER);
        bar.setPadding(p / 4, p / 4, p / 4, p / 4);
        if (!top()) bar.addView(Ui.iconButton(this, R.drawable.ic_back, "Zurück", Ui.ON_HEADER, v -> finish()), size, size);
        TextView t = Ui.oneLine(Ui.heading(Ui.text(this, title, top() ? 24 : 20, Ui.ON_HEADER)));
        t.setPadding(top() ? p * 3 / 4 : p / 4, 0, p / 2, 0);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinimumHeight(size);
        bar.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        page.addView(bar);
        root = Ui.column(this);
        root.setPadding(p, p / 2, p, tab() == NONE ? p / 2 : 0);
        root.setClipToPadding(false); // Reihen gehen bis an den Rand
        root.setClipChildren(false);
        page.addView(root, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        if (tab() != NONE) chrome();
        setContentView(page);
    }

    private void chrome() {
        chrome = Ui.column(this);
        if (mini != null) mini.stop(); // Seite wird neu aufgebaut
        mini = new Mini(this);
        if (resumed) mini.start();
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        m.leftMargin = m.rightMargin = Ui.dp(this, 8);
        m.topMargin = m.bottomMargin = Ui.dp(this, 4);
        chrome.addView(mini.view, m);
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(Ui.SURFACE);
        for (int i = 0; i < NAMES.length; i++) {
            final int n = i;
            boolean on = i == tab();
            LinearLayout b = Ui.column(this);
            b.setGravity(Gravity.CENTER);
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(Ui.icon(this, ICONS[i], on ? Ui.ACCENT : Ui.MUTED));
            b.addView(icon, Ui.dp(this, 24), Ui.dp(this, 24));
            TextView t = Ui.oneLine(Ui.plain(Ui.text(this, NAMES[i], 11, on ? Ui.ACCENT : Ui.MUTED)));
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 2), 0, 0);
            b.addView(t);
            b.setBackground(Ui.borderless(this));
            b.setContentDescription(NAMES[i] + (on ? ", ausgewählt" : ""));
            b.setOnClickListener(v -> go(n));
            nav.addView(b, new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1));
        }
        chrome.addView(nav);
        page.addView(chrome);
        // Über der Tastatur ist kein Platz dafür
        page.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            Rect r = new Rect();
            page.getWindowVisibleDisplayFrame(r);
            int hidden = page.getRootView().getHeight() - r.bottom;
            int v = hidden > page.getRootView().getHeight() / 5 ? View.GONE : View.VISIBLE;
            if (chrome.getVisibility() != v) chrome.setVisibility(v);
        });
    }

    /** Wechselt den Bereich. Dessen Startseite bleibt mit Inhalt erhalten, wenn sie noch offen ist. */
    protected void go(int to) {
        if (to == tab() && top()) return;
        Class<?> c = to == HOME ? MainActivity.class : to == SEARCH ? SearchActivity.class : to == LIBRARY ? MusicActivity.class
                : Guest.get().active() ? GuestActivity.class : PartyActivity.class;
        startActivity(new Intent(this, c).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        if (!top()) finish();
        overridePendingTransition(0, 0);
    }

    /** Symbol rechts in der Kopfzeile */
    protected ImageButton action(int icon, String label, View.OnClickListener l) {
        int size = Ui.dp(this, 48);
        ImageButton b = Ui.iconButton(this, icon, label, Ui.ON_HEADER, l);
        bar.addView(b, size, size);
        return b;
    }

    @Override
    public void onBackPressed() {
        if (onBack != null) onBack.run();
        else super.onBackPressed();
    }

    protected void open(Class<?> c) { startActivity(new Intent(this, c)); }

    protected void openList(String key) {
        startActivity(key.startsWith("list:") ? new Intent(this, PlaylistActivity.class).putExtra("name", key.substring(5))
                : new Intent(this, GroupActivity.class).putExtra("key", key));
    }

    protected <V extends View> V add(V v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.bottomMargin = Ui.dp(this, 12);
        root.addView(v, p);
        return v;
    }

    /** Wie add, aber bis an den Bildschirmrand */
    protected <V extends View> V wide(V v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.leftMargin = p.rightMargin = -Ui.dp(this, 16);
        p.bottomMargin = Ui.dp(this, 8);
        root.addView(v, p);
        return v;
    }

    /** Nimmt den restlichen Platz ein. */
    protected <V extends View> V fill(V v) {
        root.addView(v, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        return v;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Theme now = Theme.current(this);
        Ui.use(now);
        if (now != theme) Ui.MAIN.post(this::recreate); // Theme wurde inzwischen geändert
        Player.get().addListener(this);
        Library.get().addListener(this);
        WebServer.get().addListener(this);
        resumed = true;
        if (mini != null) mini.start();
        onLibraryChanged();
        onPlayerChanged();
        onServerChanged();
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (mini != null) mini.stop();
        Player.get().removeListener(this);
        Library.get().removeListener(this);
        WebServer.get().removeListener(this);
        super.onPause();
    }

    @Override public void onPlayerChanged() {}
    @Override public void onLibraryChanged() {}
    @Override public void onServerChanged() {}
}
