"""Dateien, die das Paket mitbringt. Aus dem Quellordner gestartet, kommen sie direkt von der Android-App."""
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
ICON = "de.pocketmusic.PocketMusic.svg"
SRC = os.path.normpath(os.path.join(HERE, "..", "..", "app", "src", "main"))
THEME_NAMES = ["bg", "card", "press", "line", "text", "dim", "accent", "fill", "on", "btn", "onbtn", "bad"]


def parse_themes(java):
    """Liest die Farbtabelle aus Theme.java -> {Name: {"dark": css, "light": css}}"""
    out = {}
    row = r'new Theme\("(\w+)", (true|false), (\d+), "([\w-]+)", R\.style\.\w+,\s*([0-9A-Fx,\s]+)\)'
    for name, dark, radius, font, colors in re.findall(row, java):
        css = {"--" + k: "#" + v.strip()[4:].lower() for k, v in zip(THEME_NAMES, colors.split(","), strict=True)}
        filled = name == "Kontrast"  # farbige Kopfzeile, wie in Theme.java
        css.update({"--header": css["--fill" if filled else "--bg"], "--onheader": css["--on" if filled else "--text"]})
        css.update({"--r": radius + "px", "--head": font, "color-scheme": "dark" if dark == "true" else "light"})
        out.setdefault(name, {})["dark" if dark == "true" else "light"] = css
    return out


def _read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def page():
    p = os.path.join(HERE, "index.html")
    return _read(p if os.path.exists(p) else os.path.join(SRC, "assets", "web", "index.html"))


def icon():
    p = os.path.join(HERE, ICON)
    return _read(p if os.path.exists(p) else os.path.join(HERE, "..", "packaging", ICON))


def themes():
    p = os.path.join(HERE, "themes.json")
    if os.path.exists(p):
        return json.loads(_read(p))
    return parse_themes(_read(os.path.join(SRC, "java", "de", "pocketmusic", "app", "Theme.java")))


def build():
    """{"version": …, "buildId": …}; buildId 0 = aus dem Quellordner gestartet"""
    p = os.path.join(HERE, "build.json")
    return json.loads(_read(p)) if os.path.exists(p) else {"version": "Entwicklung", "buildId": 0}
