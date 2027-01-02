package de.pocketmusic.app;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

public final class App extends Application {
    private static int started;
    private static App instance;

    static App get() { return instance; }

    /** Ist gerade ein Bildschirm der App zu sehen? */
    static boolean visible() { return started > 0; }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity a) {
                if (started++ == 0) Sync.wake();
            }
            @Override public void onActivityStopped(Activity a) { started--; }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityResumed(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
        Edits.init(this);
        Stats.init(this);
        Library.get().init(this);
        Radio.get().init(this);
        Podcasts.get().init(this);
        Discover.init(this);
        Effects.init(this);
        Playlists.get().init(this);
        VideoStore.init(this);
        Loudness.init(this);
        Recorder.get().init(this);
        WebServer.get().init(this);
        Downloader.get().init(this);
        Player.init(this);
        Party.get().init(this);
        Sync.init(this);
        Share.init(this);
        Guest.get().init(this);
        Alarm.schedule(this);
    }
}
