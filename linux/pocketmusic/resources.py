"""Dateien, die das Paket mitbringt. Aus dem Quellordner gestartet, kommen sie direkt von der Android-App."""
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.normpath(os.path.join(HERE, "..", "..", "app", "src", "main"))
THEME_NAMES = ["bg", "card", "btn2", "line", "text", "dim", "accent", "on", "bad"]


def parse_themes(java):
    """Liest die Farbtabelle aus Theme.java -> {Name: {"dark": css, "light": css}}"""
    out = {}
    row = r'new Theme\("(\w+)", (true|false), (\d+), "([\w-]+)", R\.style\.\w+,\s*([0-9A-Fx, ]+)\)'
    for name, dark, radius, font, colors in re.findall(row, java):
        css = {"--" + k: "#" + v.strip()[4:].lower() for k, v in zip(THEME_NAMES, colors.split(","), strict=True)}
        css.update({"--r": radius + "px", "--head": font, "color-scheme": "dark" if dark == "true" else "light"})
        out.setdefault(name, {})["dark" if dark == "true" else "light"] = css
    return out


def _read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def page():
    p = os.path.join(HERE, "index.html")
    return _read(p if os.path.exists(p) else os.path.join(SRC, "assets", "web", "index.html"))


def themes():
    p = os.path.join(HERE, "themes.json")
    if os.path.exists(p):
        return json.loads(_read(p))
    return parse_themes(_read(os.path.join(SRC, "java", "de", "pocketmusic", "app", "Theme.java")))


def build():
    """{"version": …, "buildId": …}; buildId 0 = aus dem Quellordner gestartet"""
    p = os.path.join(HERE, "build.json")
    return json.loads(_read(p)) if os.path.exists(p) else {"version": "Entwicklung", "buildId": 0}
