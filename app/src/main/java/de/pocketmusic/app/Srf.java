package de.pocketmusic.app;

import android.net.Uri;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Audiobeiträge von srf.ch: Die Seite nennt nur Kennungen, die Datei steht in der Schnittstelle, die auch der Player
 * der Seite benutzt. Stehen mehrere Beiträge auf der Seite, zählt der erste veröffentlichte. Nicht im Hauptthread
 */
final class Srf {
    private static final String API = "https://il.srgssr.ch/integrationlayer/2.1/mediaComposition/byUrn/urn:srf:audio:";
    private static final Pattern URN = Pattern.compile("urn(?::|%3A)srf(?::|%3A)audio(?::|%3A)([0-9A-Za-z-]{8,64})", Pattern.CASE_INSENSITIVE);
    private static final int MAX_TRIES = 8;

    private Srf() {}

    static boolean match(String link) {
        Uri u = Uri.parse(link);
        String host = String.valueOf(u.getHost()).toLowerCase(Locale.US), path = String.valueOf(u.getPath());
        return host.matches("((www|m)\\.)?srf\\.ch") && !path.startsWith("/feed/") && !path.matches("(?i).*\\.(mp3|m4a|xml)");
    }

    /** null, wenn die Seite kein Audio enthält */
    static Track find(String link) throws IOException {
        Set<String> ids = ids(link);
        if (ids.isEmpty()) ids = ids(Json.text(Downloader.open(link).getInputStream(), 6 << 20));
        String blocked = null;
        int tries = 0;
        for (String id : ids) {
            if (++tries > MAX_TRIES) break;
            try {
                Track t = parse(Json.text(Downloader.open(API + id).getInputStream(), 4 << 20));
                if (t != null) return t;
            } catch (Library.StoreException e) {
                if (blocked == null) blocked = e.getMessage();
            }
        }
        if (blocked != null) throw new Library.StoreException(ids.size() == 1 ? blocked
                : "Auf dieser Seite ist keine abspielbare Folge. Bitte eine einzelne Folge öffnen und deren Link nehmen.");
        return null;
    }

    static Set<String> ids(String text) {
        Set<String> l = new LinkedHashSet<>();
        Matcher m = URN.matcher(text);
        while (m.find()) l.add(m.group(1));
        return l;
    }

    /** Gesperrte Beiträge ergeben eine Meldung, auch wenn SRF die Adresse schon nennt. */
    static Track parse(String json) throws IOException {
        try {
            JSONObject o = new JSONObject(json), show = o.optJSONObject("show");
            JSONArray l = o.getJSONArray("chapterList");
            for (int i = 0; i < l.length(); i++) {
                JSONObject c = l.getJSONObject(i);
                if (!c.optString("urn").equals(o.optString("chapterUrn"))) continue;
                String block = c.optString("blockReason");
                if (!block.isEmpty()) {
                    throw new Library.StoreException(block.equals("STARTDATE") ? "SRF hat diese Folge noch nicht veröffentlicht."
                            : block.equals("ENDDATE") ? "SRF bietet diese Folge nicht mehr an." : "SRF hat diese Folge gesperrt.");
                }
                JSONArray r = c.optJSONArray("resourceList");
                for (int k = 0; r != null && k < r.length(); k++) {
                    String url = r.getJSONObject(k).optString("url");
                    if (!url.matches("(?i)https://[^?]+\\.(mp3|m4a|aac)(\\?.*)?") || r.getJSONObject(k).has("drmList")) continue;
                    Track t = new Track(url, Library.clean(c.optString("title")), show == null ? "SRF" : Library.clean(show.optString("title")),
                            (int) (c.optLong("duration") / 1000), false);
                    t.image = c.optString("imageUrl");
                    return t;
                }
            }
            return null;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }
}
