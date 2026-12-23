package de.pocketmusic.app;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Gemeinsamer Aufbau: Überschrift und Elemente untereinander. */
abstract class BaseActivity extends Activity implements Player.Listener, Library.Listener, WebServer.Listener {
    protected LinearLayout root;

    private Theme theme;

    @Override
    protected void onCreate(Bundle b) {
        theme = Theme.current(this);
        setTheme(theme.res);
        Ui.use(theme);
        super.onCreate(b);
        boolean icons = Build.VERSION.SDK_INT >= 23; // dunkle Symbole in der Statusleiste erst ab Android 6
        getWindow().setStatusBarColor(theme.dark || icons ? theme.bg : 0xFF000000);
        if (!theme.dark && icons) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        getWindow().setNavigationBarColor(0xFF000000);
    }

    /** Wie screen(), aber für lange Inhalte scrollbar. */
    protected void scrollScreen(String title) {
        screen(title);
        ((ViewGroup) root.getParent()).removeView(root);
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(Ui.BG);
        s.addView(root);
        setContentView(s);
    }

    protected void screen(String title) {
        root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        root.setFocusableInTouchMode(true); // Suchfeld soll nicht sofort den Fokus bekommen
        int p = Ui.dp(this, 16);
        root.setPadding(p, p, p, p);
        if (title != null) add(Ui.oneLine(Ui.heading(Ui.text(this, title, 24, Ui.TEXT))));
        setContentView(root);
    }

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
