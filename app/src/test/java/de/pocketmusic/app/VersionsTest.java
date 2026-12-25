package de.pocketmusic.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Läuft auf dem S3 (Android 7.1) und auf aktuellen Handys. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {25, 28, 30, 33, 34})
public class VersionsTest {
    @Test
    public void startsEverywhere() throws Exception {
        for (Class<? extends Activity> c : java.util.Arrays.asList(MainActivity.class, MusicActivity.class, NowPlayingActivity.class,
                VideosActivity.class, PlaylistsActivity.class, PlaylistActivity.class, WifiActivity.class, SettingsActivity.class,
                DownloadActivity.class, SearchActivity.class, QueueActivity.class, GroupActivity.class, EqualizerActivity.class,
                LyricsActivity.class, PartyActivity.class, PhoneMusicActivity.class, ReceiveActivity.class, GuestActivity.class, PartyAddActivity.class, ImportActivity.class, RadioActivity.class, PodcastsActivity.class)) {
            assertNotNull(Robolectric.buildActivity(c).setup().get());
        }
        Library.get().store("a.mp3", new ByteArrayInputStream(new byte[10]), 10, n -> { });
        Library.get().scan();
        assertEquals(1, Library.get().count(false));
        Player.get().playList(Library.get().list(false), 0);
        assertTrue(Player.get().isPlaying());
        ServiceController<PlayerService> s = Robolectric.buildService(PlayerService.class, new Intent()).create().startCommand(0, 1);
        Notification n = Shadows.shadowOf((Service) s.get()).getLastForegroundNotification();
        assertEquals(3, n.actions.length);
        Player.get().pause();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(Shadows.shadowOf((Service) s.get()).isForegroundStopped());
        Player.get().removed(Library.get().list(false).get(0));
        s.destroy();
    }

    @Test
    public void installerCanReadUpdate() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        try (FileOutputStream o = new FileOutputStream(UpdateProvider.file(c))) {
            o.write(42);
        }
        Robolectric.setupContentProvider(UpdateProvider.class, "de.pocketmusic.app.update");
        try (InputStream in = c.getContentResolver().openInputStream(UpdateProvider.URI)) {
            assertEquals(42, in.read());
        }
    }
}
