"""Kopfzeile in der Web-Oberfläche, wo es kein eigenes Fenster gibt (Windows): Handy, Design, Updates."""
import json
import re
import secrets
import threading
import urllib.request

from . import resources
from .config import DOWNLOAD, MODES, RAW


class DesktopError(Exception):
    pass


class Desktop:
    def __init__(self, cfg, open_window, open_link, system_dark, package):
        """open_window(adresse) öffnet ein Fenster der App, open_link(adresse) den Browser"""
        self.cfg, self.open_window, self.open_link = cfg, open_window, open_link
        self.system_dark, self.package = system_dark, package
        self.themes = resources.themes()
        self.update, self.tickets, self.lock = "", set(), threading.Lock()

    def css(self):
        dark = self.system_dark() if self.cfg["mode"] == "system" else self.cfg["mode"] == "dark"
        return self.themes.get(self.cfg["style"], self.themes["Standard"])["dark" if dark else "light"]

    def ticket(self):
        """Gilt einmal für das Öffnen der Oberfläche, damit der Zugang nicht in der Befehlszeile bleibt."""
        t = secrets.token_urlsafe(24)
        with self.lock:
            self.tickets.add(t)
        return t

    def redeem(self, t):
        with self.lock:
            if t not in self.tickets:
                return False
            self.tickets.remove(t)
            return True

    def info(self):
        return {"styles": list(self.themes), "modes": MODES, "style": self.cfg["style"], "mode": self.cfg["mode"],
                "phone": self.cfg["phone"], "version": resources.build()["version"], "update": self.update}

    def do(self, cmd, value):
        if cmd == "style" and value in self.themes:
            self.cfg.put(style=value)
        elif cmd == "mode" and value in MODES:
            self.cfg.put(mode=value)
        elif cmd == "phone":
            a = re.sub(r"^https?://|/.*$", "", value.strip())
            if not re.fullmatch(r"[0-9A-Za-z.\-]+(:[0-9]{1,5})?", a):
                raise DesktopError("Bitte die Adresse vom Handy eingeben, z. B. 192.168.1.20.")
            self.cfg.put(phone=a)
            self.open_window(f"http://{a}" + ("" if ":" in a else ":8080") + "/")
        elif cmd == "update":
            self.open_link(DOWNLOAD + self.package)
        else:
            raise DesktopError("Unbekannter Befehl.")
        return self.info()

    def check_update(self):
        mine = resources.build()["buildId"]
        if not mine:
            return
        try:
            with urllib.request.urlopen(RAW + "version.json", timeout=15) as r:
                v = json.load(r)
        except (OSError, ValueError):
            return
        if v.get("buildId", 0) > mine:
            self.update = str(v.get("versionName", ""))
