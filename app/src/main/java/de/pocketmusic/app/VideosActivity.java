package de.pocketmusic.app;

import android.graphics.Bitmap;
import android.media.ThumbnailUtils;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.LruCache;
import android.widget.ListView;
import android.widget.TextView;

import de.pocketmusic.app.Library.Track;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class VideosActivity extends BaseActivity {
    private static final LruCache<String, Bitmap> THUMBS = new LruCache<>(40);
    private static final Set<String> REQUESTED = Collections.synchronizedSet(new HashSet<String>());
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private RowAdapter<Track> adapter;
    private TrackList videos;
    private TextView info;

    @Override protected int tab() { return LIBRARY; }

    @Override protected boolean split() { return false; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen("Videos");
        info = add(Ui.text(this, "", 14, Ui.MUTED));
        ListView list = fill(Ui.list(this));
        adapter = new RowAdapter<Track>(this, RowAdapter.WIDE) {
            @Override
            void bind(Track t, Holder h) {
                h.title.setText(t.display());
                int at = VideoStore.position(t.rel) / 1000;
                h.sub.setText((t.dur > 0 ? Ui.time(t.dur) : Ui.size(t.size)) + (at > 0 ? "  ·  weiter ab " + Ui.time(at) : ""));
                Bitmap b = thumb(t);
                if (b != null) {
                    h.image.setTag(null);
                    h.image.setImageBitmap(b);
                } else Art.show(h.image, null, t.display(), R.drawable.ic_video, false);
            }
        };
        videos = new TrackList(this, list, adapter, null, i -> startActivity(VideoActivity.intent(this, adapter.items.get(i))));
    }

    private Bitmap thumb(final Track t) {
        final String key = t.id + t.modified;
        Bitmap b = THUMBS.get(key);
        if (b == null && REQUESTED.add(key)) {
            WORKER.execute(() -> {
                Bitmap x = ThumbnailUtils.createVideoThumbnail(t.file.getAbsolutePath(), MediaStore.Images.Thumbnails.MINI_KIND);
                if (x == null) return; // unlesbar: nicht erneut versuchen
                THUMBS.put(key, ThumbnailUtils.extractThumbnail(x, 320, 180));
                REQUESTED.remove(key);
                Ui.MAIN.post(() -> adapter.notifyDataSetChanged());
            });
        }
        return b;
    }

    @Override
    public void onLibraryChanged() {
        List<Track> l = Library.get().list(true);
        Track last = Library.get().byRel(VideoStore.last());
        if (last != null && l.remove(last)) l.add(0, last);
        videos.set(l);
        info.setText(l.isEmpty() ? "Noch keine Videos. Lade Dateien über „WLAN-Zugriff“ hoch." : "Zuletzt gesehen steht oben. Lange drücken: auswählen");
    }
}
