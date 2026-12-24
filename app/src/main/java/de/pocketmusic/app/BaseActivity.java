package de.pocketmusic.app;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Gemeinsamer Aufbau: Überschrift und Elemente untereinander. */
abstract class BaseActivity extends Activity implements Player.Listener, Library.Listener, WebServer.Listener {
    protected LinearLayout root, bar;

    /** Zurück-Taste, solange etwas ausgewählt ist */
    protected Runnable onBack;
    private Theme theme;

    @Override
    protected void onCreate(Bundle b) {
        theme = Theme.current(this);
        setTheme(theme.res);
        Ui.use(theme);
        super.onCreate(b);
        boolean icons = Build.VERSION.SDK_INT >= 23; // dunkle Symbole in der Statusleiste erst ab Android 6
        getWindow().setStatusBarColor(theme.dark || icons ? theme.header : 0xFF000000);
        if (!theme.dark && icons && theme.header == theme.bg) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        getWindow().setNavigationBarColor(0xFF000000);
    }

    /** Wie screen(), aber für lange Inhalte scrollbar. */
    protected void scrollScreen(String title) {
        screen(title);
        ViewGroup page = (ViewGroup) root.getParent();
        page.removeView(root);
        ScrollView s = new ScrollView(this);
        s.addView(root);
        page.addView(s, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
    }

    /** Kopfzeile mit Zurück-Pfeil, darunter der Inhalt. */
    protected void screen(String title) {
        LinearLayout page = Ui.column(this);
        page.setBackgroundColor(Ui.BG);
        page.setFocusableInTouchMode(true); // Suchfeld soll nicht sofort den Fokus bekommen
        int p = Ui.dp(this, 16), size = Ui.dp(this, 48);
        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.HEADER);
        bar.setPadding(p / 4, p / 4, p / 4, p / 4);
        if (back()) bar.addView(Ui.iconButton(this, R.drawable.ic_back, "Zurück", Ui.ON_HEADER, v -> finish()), size, size);
        TextView t = Ui.oneLine(Ui.heading(Ui.text(this, title, 21, Ui.ON_HEADER)));
        t.setPadding(back() ? p / 4 : p * 3 / 4, 0, p / 2, 0);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinimumHeight(size);
        bar.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        page.addView(bar);
        root = Ui.column(this);
        root.setPadding(p, p * 3 / 4, p, p);
        page.addView(root, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        setContentView(page);
    }

    /** Symbol rechts in der Kopfzeile */
    protected void action(int icon, String label, View.OnClickListener l) {
        int size = Ui.dp(this, 48);
        bar.addView(Ui.iconButton(this, icon, label, Ui.ON_HEADER, l), size, size);
    }

    @Override
    public void onBackPressed() {
        if (onBack != null) onBack.run();
        else super.onBackPressed();
    }

    protected boolean back() { return true; }

    protected <V extends View> V add(V v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.bottomMargin = Ui.dp(this, 12);
        root.addView(v, p);
        return v;
    }

    /** Nimmt den restlichen Platz ein. */
    protected <V extends View> V fill(V v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, 0, 1);
        p.bottomMargin = Ui.dp(this, 12);
        root.addView(v, p);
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
        onLibraryChanged();
        onPlayerChanged();
        onServerChanged();
    }

    @Override
    protected void onPause() {
        Player.get().removeListener(this);
        Library.get().removeListener(this);
        WebServer.get().removeListener(this);
        super.onPause();
    }

    @Override public void onPlayerChanged() {}
    @Override public void onLibraryChanged() {}
    @Override public void onServerChanged() {}
}
