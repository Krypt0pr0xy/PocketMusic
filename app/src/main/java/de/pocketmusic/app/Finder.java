package de.pocketmusic.app;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;

/**
 * Antwortet im selben Netz auf Suchanfragen (UDP), solange der Webserver läuft: Gästen, wenn gerade eine Runde läuft,
 * und dem gekoppelten PC. Codes und PIN stehen nie in der Antwort.
 */
final class Finder {
    static final int PORT = 8082;
    static final String PARTY = "PocketMusic?", SYNC = "PocketMusic-Sync?";
    private static DatagramSocket socket;
    private static WifiManager.MulticastLock multicast;

    private Finder() {}

    static void start(final Context ctx) {
        multicast = ((WifiManager) ctx.getSystemService(Context.WIFI_SERVICE)).createMulticastLock("PocketMusic:finder");
        multicast.setReferenceCounted(false);
        multicast.acquire();
        final DatagramSocket s;
        try {
            s = new DatagramSocket(null);
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(PORT));
        } catch (IOException e) {
            Log.w("PocketMusic", "Suche nicht möglich", e);
            return;
        }
        socket = s;
        new Thread(() -> {
            byte[] b = new byte[64];
            while (!s.isClosed()) {
                try {
                    DatagramPacket p = new DatagramPacket(b, b.length);
                    s.receive(p);
                    JSONObject a = answer(ctx, new String(b, 0, p.getLength(), Library.UTF8));
                    if (a == null) continue;
                    byte[] d = a.toString().getBytes(Library.UTF8);
                    s.send(new DatagramPacket(d, d.length, p.getSocketAddress()));
                } catch (IOException | JSONException e) {
                    if (!s.isClosed()) SystemClock.sleep(200);
                }
            }
        }, "finder").start();
    }

    static void stop() {
        if (socket != null) socket.close();
        socket = null;
        if (multicast != null && multicast.isHeld()) multicast.release();
    }

    static JSONObject answer(Context c, String question) throws JSONException {
        JSONObject o = new JSONObject().put("port", WebServer.PORT);
        if (question.equals(PARTY) && Party.get().active()) return o.put("name", Party.name(c));
        if (question.equals(SYNC) && Sync.paired()) return o.put("id", Sync.id());
        return null;
    }
}
