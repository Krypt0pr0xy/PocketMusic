package de.pocketmusic.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Zeilen mit Zeitangabe: Songtexte (.lrc) und Untertitel (.srt, .vtt). */
final class Cues {
    static final class Cue {
        final int from, to;
        final String text;

        Cue(int from, int to, String text) {
            this.from = from;
            this.to = to;
            this.text = text;
        }
    }

    private static final Pattern LRC = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern TIME = Pattern.compile("(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{3})\\s*-->\\s*(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{3})");

    private Cues() {}

    /** Zeiten in Millisekunden; from = -1, wenn der Text keine Zeiten hat */
    static List<Cue> lrc(String s) {
        List<Cue> l = new ArrayList<>();
        boolean timed = LRC.matcher(s).find();
        for (String line : s.split("\\r?\\n")) {
            if (!timed) {
                l.add(new Cue(-1, -1, line.trim()));
                continue;
            }
            Matcher m = LRC.matcher(line);
            List<Integer> at = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                String f = m.group(3) == null ? "0" : m.group(3);
                at.add((int) ((Library.parse(m.group(1)) * 60 + Library.parse(m.group(2))) * 1000 + Double.parseDouble("0." + f) * 1000));
                end = m.end();
            }
            for (int a : at) l.add(new Cue(a, -1, line.substring(end).trim()));
        }
        if (timed) Collections.sort(l, (a, b) -> Integer.compare(a.from, b.from));
        return l;
    }

    static List<Cue> subtitles(String s) {
        List<Cue> l = new ArrayList<>();
        for (String block : s.replace("\r", "").split("\n\\s*\n")) {
            Matcher m = TIME.matcher(block);
            if (!m.find()) continue;
            int nl = block.indexOf('\n', m.end());
            String text = nl < 0 ? "" : block.substring(nl + 1).replaceAll("<[^>]*>|\\{\\\\[^}]*\\}", "")
                    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim();
            if (!text.isEmpty()) l.add(new Cue(ms(m, 1), ms(m, 5), text));
        }
        Collections.sort(l, (a, b) -> Integer.compare(a.from, b.from));
        return l;
    }

    private static int ms(Matcher m, int g) {
        return ((Library.parse(m.group(g)) * 60 + Library.parse(m.group(g + 1))) * 60 + Library.parse(m.group(g + 2))) * 1000 + Library.parse(m.group(g + 3));
    }

    /** Letzte Zeile, die schon begonnen hat, oder -1 */
    static int at(List<Cue> l, int ms) {
        int i = -1;
        while (i + 1 < l.size() && l.get(i + 1).from >= 0 && l.get(i + 1).from <= ms) i++;
        return i;
    }

    static String subtitle(List<Cue> l, int ms) {
        StringBuilder b = new StringBuilder();
        for (Cue c : l) {
            if (c.from > ms) break;
            if (ms < c.to) b.append(b.length() == 0 ? "" : "\n").append(c.text);
        }
        return b.toString();
    }
}
