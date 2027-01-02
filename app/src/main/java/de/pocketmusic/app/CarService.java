package de.pocketmusic.app;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser.MediaItem;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.service.media.MediaBrowserService;

import de.pocketmusic.app.Library.Track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Musikauswahl für Android Auto. Gesteuert wird über die MediaSession in Player. */
public final class CarService extends MediaBrowserService implements Library.Listener {
    private static final String ROOT = "root", MUSIC = "music", LISTS = "lists";
    /** Mehr passt nicht sicher in eine Antwort; im Auto blättert ohnehin niemand weiter. */
    private static final int MAX = 500;
    private static final List<String> CLIENTS = Arrays.asList("com.google.android.projection.gearhead", "com.google.android.googlequicksearchbox",
            "com.google.android.wearable.app", "com.google.android.deskclock");

    @Override
    public void onCreate() {
        super.onCreate();
        setSessionToken(Player.get().token());
        Library.get().addListener(this);
    }

    @Override
    public void onDestroy() {
        Library.get().removeListener(this);
        super.onDestroy();
    }

    @Override
    public void onLibraryChanged() {
        for (String id : new String[]{MUSIC, LISTS, "songs", "podcasts", "group:artist", "group:album", "group:folder"}) notifyChildrenChanged(id);
    }

    /** Nur Android Auto, Assistent, System und die App selbst dürfen die Musikliste lesen. */
    @Override
    public BrowserRoot onGetRoot(String client, int uid, Bundle hints) { return allowed(client, uid) ? new BrowserRoot(ROOT, null) : null; }

    private boolean allowed(String client, int uid) {
        if (uid == Process.myUid() || uid == Process.SYSTEM_UID) return true;
        PackageManager pm = getPackageManager();
        String[] names = pm.getPackagesForUid(uid);
        if (names == null || !Arrays.asList(names).contains(client)) return false;
        if (CLIENTS.contains(client)) return true;
        try {
            return (pm.getApplicationInfo(client, 0).flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override
    public void onLoadChildren(String id, Result<List<MediaItem>> result) { result.sendResult(children(id)); }

    static List<MediaItem> children(String id) {
        List<MediaItem> l = new ArrayList<>();
        switch (id) {
            case ROOT: // Android Auto zeigt höchstens vier Reiter
                l.add(folder(MUSIC, "Musik", "", R.drawable.ic_note));
                l.add(folder(LISTS, "Playlists", "", R.drawable.ic_playlist));
                l.add(folder("radio", "Radio", "", R.drawable.ic_radio));
                l.add(folder("podcasts", "Podcasts", "", R.drawable.ic_podcast));
                return l;
            case MUSIC:
                if (Library.get().songs().isEmpty()) return l;
                l.add(item(Lists.id("songs", null), "Alles abspielen", count("songs"), R.drawable.ic_play, MediaItem.FLAG_PLAYABLE));
                l.add(folder("songs", "Titel", "", R.drawable.ic_note));
                l.add(folder("group:artist", "Interpreten", "", R.drawable.ic_podcast));
                l.add(folder("group:album", "Alben", "", R.drawable.ic_playlist));
                l.add(folder("group:folder", "Ordner", "", R.drawable.ic_playlist));
                return l;
            case LISTS:
                for (Playlists.Playlist p : Playlists.get().all()) add(l, "list:" + p.name);
                for (String k : Lists.AUTO) add(l, k);
                add(l, "online");
                return l;
            default:
        }
        if (id.startsWith("group:")) {
            for (Map.Entry<String, Integer> e : Lists.groups(id.substring(6))) {
                if (l.size() == MAX) break;
                l.add(folder(e.getKey(), Lists.title(e.getKey()), e.getValue() + " Titel", R.drawable.ic_playlist));
            }
            return l;
        }
        List<Track> tracks = Lists.tracks(id);
        if (tracks.size() > 1 && !id.equals("songs") && !id.equals("radio"))
            l.add(item(Lists.id(id, null), "Alles abspielen", tracks.size() + " Titel", R.drawable.ic_play, MediaItem.FLAG_PLAYABLE));
        for (Track t : tracks) {
            if (l.size() == MAX) break;
            l.add(item(Lists.id(id, t), t.display(), t.artist, id.equals("radio") ? R.drawable.ic_radio : R.drawable.ic_note, MediaItem.FLAG_PLAYABLE));
        }
        return l;
    }

    private static String count(String key) { return Lists.tracks(key).size() + " Titel"; }

    private static void add(List<MediaItem> l, String key) {
        if (!Lists.tracks(key).isEmpty()) l.add(folder(key, Lists.title(key), count(key), R.drawable.ic_playlist));
    }

    private static MediaItem folder(String id, String title, String sub, int icon) { return item(id, title, sub, icon, MediaItem.FLAG_BROWSABLE); }

    private static MediaItem item(String id, String title, String sub, int icon, int flags) {
        return new MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub)
                .setIconUri(Uri.parse("android.resource://de.pocketmusic.app/" + icon)).build(), flags);
    }
}
