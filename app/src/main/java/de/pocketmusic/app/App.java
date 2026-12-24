package de.pocketmusic.app;

import android.app.Application;

public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Library.get().init(this);
        Playlists.get().init(this);
        VideoStore.init(this);
        WebServer.get().init(this);
        Downloader.get().init(this);
        Player.init(this);
    }
}
