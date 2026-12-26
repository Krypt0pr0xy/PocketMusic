"""Einstellungen des PCs als JSON-Datei."""
import json
import os

RAW = "https://raw.githubusercontent.com/Krypt0pr0xy/PocketMusic/apk/"
DOWNLOAD = "https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/"
MODES = {"system": "System", "light": "Hell", "dark": "Dunkel"}


class Config(dict):
    def __init__(self, path):
        super().__init__(style="Standard", mode="dark", phone="")
        self.path = path
        try:
            with open(path, encoding="utf-8") as f:
                self.update(json.load(f))
        except (OSError, ValueError):
            pass

    def put(self, **kw):
        self.update(kw)
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        with open(self.path, "w", encoding="utf-8") as f:
            json.dump(self, f, ensure_ascii=False)
