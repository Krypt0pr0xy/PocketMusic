package de.pocketmusic.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

/** Widget mit Titel und Tasten in den Farben der App. */
public final class Widget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { m.updateAppWidget(ids, build(c)); }

    static void update(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids = m.getAppWidgetIds(new ComponentName(c, Widget.class));
        if (ids != null && ids.length > 0) m.updateAppWidget(ids, build(c));
    }

    static RemoteViews build(Context c) {
        Theme t = Theme.current(c);
        Player p = Player.get();
        Library.Track x = p.current();
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setInt(R.id.back, "setColorFilter", t.card);
        v.setTextViewText(R.id.title, x == null ? "PocketMusic" : x.display());
        v.setTextViewText(R.id.artist, x == null ? "Nichts ausgewählt" : x.artist);
        v.setTextColor(R.id.title, t.text);
        v.setTextColor(R.id.artist, t.dim);
        v.setImageViewResource(R.id.toggle, p.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
        v.setContentDescription(R.id.toggle, p.isPlaying() ? "Pause" : "Abspielen");
        int[] keys = {R.id.prev, R.id.toggle, R.id.next};
        String[] actions = {"prev", "toggle", "next"};
        for (int i = 0; i < 3; i++) {
            v.setInt(keys[i], "setColorFilter", t.accent);
            v.setOnClickPendingIntent(keys[i], action(c, actions[i]));
        }
        v.setOnClickPendingIntent(R.id.back, PendingIntent.getActivity(c, 2,
                new Intent(c, x == null ? MainActivity.class : NowPlayingActivity.class), PlayerService.immutable(0)));
        return v;
    }

    private static PendingIntent action(Context c, String a) {
        Intent i = new Intent(c, PlayerService.class).setAction(a);
        return Build.VERSION.SDK_INT >= 26 ? PendingIntent.getForegroundService(c, 1, i, PlayerService.immutable(0)) : PendingIntent.getService(c, 1, i, PlayerService.immutable(0));
    }
}
