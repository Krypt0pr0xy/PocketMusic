package de.pocketmusic.app;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;

/** Gemeinsamer Aufbau: Überschrift und Elemente untereinander. */
abstract class BaseActivity extends Activity implements Player.Listener, Library.Listener, WebServer.Listener {
    protected LinearLayout root;

    protected void screen(String title) {
        root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        root.setFocusableInTouchMode(true); // Suchfeld soll nicht sofort den Fokus bekommen
        int p = Ui.dp(this, 16);
        root.setPadding(p, p, p, p);
        if (title != null) add(Ui.oneLine(Ui.bold(Ui.text(this, title, 24, Ui.TEXT))));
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
