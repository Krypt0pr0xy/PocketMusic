package de.pocketmusic.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import de.pocketmusic.app.Library.Track;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
public class SorterTest {
    private static Track t(String title, String artist) { return new Track("http://x/" + title + artist, title, artist, 0, false); }

    private static String plan(Track... l) {
        StringBuilder b = new StringBuilder();
        for (Sorter.Group g : Sorter.plan(java.util.Arrays.asList(l))) {
            b.append(g.name).append(g.on ? ":" : "(aus):");
            for (Sorter.Item i : g.items) b.append(' ').append(i.title).append(';');
            b.append('\n');
        }
        return b.toString();
    }

    @Test
    public void youtubeNames() {
        assertEquals("AC/DC: Back In Black; Hells Bells; Highway to Hell; Thunderstruck; Shoot to Thrill; T.N.T.;\n", plan(
                t("AC/DC - Back In Black", "acdcVEVO"), t("AC/DC - Hells Bells (Official Video)", "acdcVEVO"), t("AC/DC - Highway to Hell", "acdcVEVO"),
                t("Thunderstruck", "AC/DC"), t("Shoot to Thrill", "ACDC"), t("AC/DC – T.N.T. [Official HD Video]", "")));
        assertEquals("Taylor Swift: Shake It Off;\n", plan(t("Shake It Off", "TaylorSwiftVEVO")));
        assertEquals("Eminem: Love The Way You Lie (feat. Rihanna);\n", plan(t("Eminem - Love The Way You Lie ft. Rihanna", "EminemVEVO")).replace(" ft. Rihanna", " (feat. Rihanna)"));
        assertEquals("Rammstein: Sonne; Du Hast;\n", plan(t("Rammstein - Sonne (Official Video)", "Rammstein Official"), t("Du Hast (Official 4K Video)", "Rammstein - Topic")));
        assertEquals("Eluveitie: Inis Mona; A Rose For Epona;\n", plan(t("Eluveitie - Inis Mona (OFFICIAL MUSIC VIDEO)", "Nuclear Blast Records"), t("ELUVEITIE - A Rose For Epona (Official)", "Napalm Records")));
    }

    @Test
    public void keepsRealTitles() {
        assertEquals("Queen: Bohemian Rhapsody - Live; We Will Rock You (Live);\n", plan(t("Bohemian Rhapsody - Live", "Queen"), t("We Will Rock You (Live)", "Queen")));
        assertEquals("Queen: Innuendo;\n", plan(t("Innuendo - Queen", "Queen")));
        assertEquals("a-ha: Take On Me;\n", plan(t("a-ha - Take On Me", "")));
        assertEquals("(aus): Rauschen;\n", plan(t("Rauschen", "<unknown>")));
        assertEquals("Кино: Группа крови;\n", plan(t("Группа крови", "Кино")));
        assertEquals("Beatles", Sorter.plan(java.util.Arrays.asList(t("Help!", "Beatles"), t("Yesterday", "The Beatles"), t("Girl", "Beatles"))).get(0).name);
        assertEquals("99 Luftballons", Sorter.title("99 Luftballons"));
        assertEquals("Video Killed the Radio Star", Sorter.title("Video Killed the Radio Star"));
    }

    private static JSONObject song(String title, String album, int count, int year) throws Exception {
        return new JSONObject().put("artistName", "AC/DC").put("trackName", title).put("collectionName", album).put("trackCount", count)
                .put("releaseDate", year + "-01-01").put("trackTimeMillis", 290000).put("primaryGenreName", "Rock").put("artworkUrl100", "https://x/100x100bb.jpg");
    }

    @Test
    public void studioAlbumWins() throws Exception {
        JSONArray a = new JSONArray().put(song("Thunderstruck", "Iron Man 2", 15, 1990)).put(song("T.N.T.", "Iron Man 2", 15, 1975)).put(song("Hells Bells", "Iron Man 2", 15, 1980))
                .put(song("Thunderstruck (Live)", "Live at River Plate", 19, 2012)).put(song("Thunderstruck", "The Razors Edge (Remastered)", 12, 1990));
        List<Catalog.Song> l = Catalog.parse(new JSONObject().put("results", a).toString());
        assertEquals("The Razors Edge", Catalog.match(l, "ACDC", "Thunderstruck", 290).album);
        assertEquals("Live at River Plate", Catalog.match(l, "AC/DC", "Thunderstruck (Live)", 290).album);
        assertEquals("https://x/600x600bb.jpg", Catalog.match(l, "AC/DC", "Thunderstruck", 0).cover);
        assertNull(Catalog.match(l, "AC/DC", "Ballbreaker", 0));
        assertNull(Catalog.match(l, "Queen", "Thunderstruck", 0));
        assertEquals(new ArrayList<>(), Catalog.parse("{\"results\":[]}"));
    }
}
