package de.pocketmusic.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/** Die Stile der Pocket-Apps, jeweils hell und dunkel. Auch die Web-Oberfläche benutzt sie. */
final class Theme {
    static final String[] STYLES = {"Standard", "Kontrast", "Feuilleton", "Magazin", "Terminal"};
    static final int SYSTEM = 0, LIGHT = 1, DARK = 2;
    static final String[] MODES = {"System", "Hell", "Dunkel"};
    private static final Theme[] ALL = {
        new Theme("Standard", true, 12, "sans-serif", R.style.StandardDark,
                0xFF000000, 0xFF2C2C2C, 0xFF444444, 0xFF2C2C2C, 0xFFEFEFEF, 0xFFB3B3B3, 0xFF5DCAA5, 0xFF04342C, 0xFFEF6461),
        new Theme("Standard", false, 12, "sans-serif", R.style.StandardLight,
                0xFFF2F5F7, 0xFFFFFFFF, 0xFFDCE3E8, 0xFFC9D3DB, 0xFF111A22, 0xFF4F5D69, 0xFF00696B, 0xFFFFFFFF, 0xFFB3261E),
        new Theme("Kontrast", true, 4, "sans-serif", R.style.KontrastDark,
                0xFF0B0D14, 0xFF1C2131, 0xFF242A3D, 0xFF353C52, 0xFFF1F3F9, 0xFFA0A7BA, 0xFF7D93FF, 0xFF00105C, 0xFFEF6461),
        new Theme("Kontrast", false, 4, "sans-serif", R.style.KontrastLight,
                0xFFE9ECF2, 0xFFFFFFFF, 0xFFD5DAE5, 0xFFD3D8E2, 0xFF0B0F1A, 0xFF4A5162, 0xFF1739C9, 0xFFFFFFFF, 0xFFB3261E),
        new Theme("Feuilleton", true, 2, "serif", R.style.FeuilletonDark,
                0xFF121212, 0xFF242424, 0xFF2C2C2C, 0xFF4A4843, 0xFFECE9E2, 0xFF9C9890, 0xFFE8A598, 0xFF2A0804, 0xFFFF7A70),
        new Theme("Feuilleton", false, 2, "serif", R.style.FeuilletonLight,
                0xFFFCFBF8, 0xFFF6F4EF, 0xFFE4E1D9, 0xFFBDBAB2, 0xFF141414, 0xFF5E5E5E, 0xFF8C1C13, 0xFFFFFFFF, 0xFFB3261E),
        new Theme("Magazin", true, 18, "sans-serif", R.style.MagazinDark,
                0xFF1A1512, 0xFF2E2621, 0xFF382E28, 0xFF3A312B, 0xFFF4EBE3, 0xFFB8A89B, 0xFFFF8A65, 0xFF3A0D00, 0xFFEF6461),
        new Theme("Magazin", false, 18, "sans-serif", R.style.MagazinLight,
                0xFFFBF6EF, 0xFFFFFFFF, 0xFFEBE2D6, 0xFFE8DED1, 0xFF2B211B, 0xFF6B5D53, 0xFFB83A14, 0xFFFFFFFF, 0xFFB3261E),
        new Theme("Terminal", true, 0, "monospace", R.style.TerminalDark,
                0xFF050806, 0xFF0F1A13, 0xFF15231A, 0xFF1F5A35, 0xFFC8F5D6, 0xFF6FA583, 0xFF39FF88, 0xFF00210E, 0xFFFF6B6B),
        new Theme("Terminal", false, 0, "monospace", R.style.TerminalLight,
                0xFFEFF3EC, 0xFFF7FAF5, 0xFFD7E2D2, 0xFF8DB09A, 0xFF0D2416, 0xFF46604F, 0xFF0B7A3B, 0xFFFFFFFF, 0xFFB3261E)
    };

    final String name, font;
    final boolean dark;
    final int radius, res, bg, card, pressed, line, text, dim, accent, onAccent, bad;

    private Theme(String name, boolean dark, int radius, String font, int res, int bg, int card, int pressed,
            int line, int text, int dim, int accent, int onAccent, int bad) {
        this.name = name;
        this.dark = dark;
        this.radius = radius;
        this.font = font;
        this.res = res;
        this.bg = bg;
        this.card = card;
        this.pressed = pressed;
        this.line = line;
        this.text = text;
        this.dim = dim;
        this.accent = accent;
        this.onAccent = onAccent;
        this.bad = bad;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static String style(Context c) { return prefs(c).getString("style", STYLES[0]); }
    static int mode(Context c) { return prefs(c).getInt("mode", DARK); }
    static void setStyle(Context c, String s) { prefs(c).edit().putString("style", s).apply(); }
    static void setMode(Context c, int m) { prefs(c).edit().putInt("mode", m).apply(); }

    static Theme current(Context c) {
        int m = mode(c);
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return find(style(c), m == DARK || (m == SYSTEM && night));
    }

    static Theme find(String style, boolean dark) {
        for (Theme t : ALL) if (t.name.equals(style) && t.dark == dark) return t;
        return ALL[dark ? 0 : 1];
    }

    private static String hex(int color) { return String.format(Locale.US, "#%06x", color & 0xFFFFFF); }

    /** Farben als CSS-Variablen für die Web-Oberfläche. */
    JSONObject css() throws JSONException {
        return new JSONObject().put("--bg", hex(bg)).put("--card", hex(card)).put("--btn2", hex(pressed))
                .put("--line", hex(line)).put("--text", hex(text)).put("--dim", hex(dim))
                .put("--accent", hex(accent)).put("--on", hex(onAccent)).put("--bad", hex(bad))
                .put("--r", radius + "px").put("--head", font).put("color-scheme", dark ? "dark" : "light");
    }
}
