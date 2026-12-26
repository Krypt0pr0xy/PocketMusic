"""Web-Oberfläche und Schnittstelle, nur auf diesem PC erreichbar (docs/SPEC.md, Abschnitt 7)."""
import hmac
import json
import os
import secrets
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

from . import archive, library, resources
from .desktop import DesktopError
from .downloader import Downloader
from .player import PlayerError
from .sync import SyncError

RESERVE = 50 << 20


class HttpError(Exception):
    def __init__(self, code, text):
        super().__init__(text)
        self.code = code


class Server(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = os.name != "nt"  # dort könnte sich sonst ein anderes Programm auf denselben Port setzen

    def __init__(self, lib, player, trash, theme, sync=None, desktop=None):
        """trash(path) legt eine Datei in den Papierkorb, theme() liefert die CSS-Variablen"""
        self.lib, self.player, self.trash, self.theme = lib, player, trash, theme
        self.sync, self.desktop = sync, desktop  # desktop: Kopfzeile in der Seite, siehe desktop.py
        self.used = time.monotonic()  # letzte Anfrage der Oberfläche
        self.downloads = Downloader(lib, RESERVE)
        self.pin = secrets.token_urlsafe(24)
        super().__init__(("127.0.0.1", 0), Handler)
        self.host = f"127.0.0.1:{self.server_port}"
        self.url = f"http://{self.host}/"

    def start_url(self):
        return f"{self.url}?start={self.desktop.ticket()}"

    def start(self):
        threading.Thread(target=self.serve_forever, daemon=True).start()


class Handler(BaseHTTPRequestHandler):
    timeout = 30

    def log_message(self, *a):
        pass

    def _send(self, code, body=b"", ctype="application/json; charset=utf-8"):
        self.send_response(code)
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        if code != 204:
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _json(self, code, data):
        self._send(code, json.dumps(data).encode())

    def _handle(self):
        u = urlsplit(self.path)
        self.q = {k: v[0] for k, v in parse_qs(u.query, keep_blank_values=True).items()}
        s = self.server
        try:
            if self.headers.get("Host") != s.host:  # Schutz vor DNS-Rebinding
                raise HttpError(404, "Adresse unbekannt.")
            if u.path == "/" and self.command == "GET":
                page = resources.page().replace("/*THEME*/null", json.dumps(s.theme())).replace("/*PC*/false", "true")
                if s.desktop:
                    page = page.replace("/*DESKTOP*/null", json.dumps(s.desktop.info())).replace("/*ICON*/''", json.dumps(resources.icon()))
                    if s.desktop.redeem(self.q.get("start", "")):
                        page = page.replace("/*KEY*/''", json.dumps(s.pin))
                return self._send(200, page.encode(), "text/html; charset=utf-8")
            route = {"GET /api/status": self.status, "GET /api/files": self.files, "POST /api/control": self.control,
                     "DELETE /api/files": self.delete, "PUT /api/upload": self.upload,
                     "GET /api/desktop": self.desktop, "POST /api/desktop": self.desktop, "POST /api/window": self.window,
                     "GET /api/sync": self.sync_state, "POST /api/sync": self.sync_do,
                     "GET /api/search": self.search, "GET /api/search/item": self.search,
                     "POST /api/download": self.download, "DELETE /api/download": self.cancel}.get(f"{self.command} {u.path}")
            if not u.path.startswith("/api/"):
                raise HttpError(404, "Adresse unbekannt.")
            if not hmac.compare_digest((self.headers.get("X-Pin") or "").encode(), s.pin.encode()):
                raise HttpError(401, "Kein Zugriff.")
            if not route:
                raise HttpError(404, "Adresse unbekannt.")
            s.used = time.monotonic()
            route()
        except HttpError as e:
            self._json(e.code, {"error": str(e)})
        except PlayerError as e:
            self._json(500, {"error": str(e)})
        except (ConnectionError, TimeoutError):
            self.close_connection = True

    do_GET = do_POST = do_PUT = do_DELETE = _handle

    def status(self):
        s = self.server
        self._json(200, {**s.player.status(), "free": s.lib.free(), "theme": s.theme(), "downloads": s.downloads.list()})

    def desktop(self):
        d = self.server.desktop
        if not d:
            raise HttpError(404, "Adresse unbekannt.")
        try:
            self._json(200, d.info() if self.command == "GET" else d.do(self.q.get("cmd"), self.q.get("value", "")))
        except DesktopError as e:
            raise HttpError(400, str(e)) from None

    def window(self):
        if not self.server.desktop:
            raise HttpError(404, "Adresse unbekannt.")
        self.server.desktop.open_window(self.server.start_url())
        self._send(204)

    def sync_state(self):
        if not self.server.sync:
            raise HttpError(404, "Adresse unbekannt.")
        self._json(200, self.server.sync.status())

    def sync_do(self):
        s, cmd, value = self.server.sync, self.q.get("cmd"), self.q.get("value", "")
        if not s:
            raise HttpError(404, "Adresse unbekannt.")
        try:
            if cmd == "pair":
                s.pair(self.q.get("host"), self.q.get("pin"))
            elif cmd == "unpair":
                s.unpair()
            elif cmd == "run":
                threading.Thread(target=s.run, daemon=True).start()
            elif cmd == "auto":
                s.set(auto=value == "1")
            elif cmd == "way" and value in ("both", "down", "up"):
                s.set(way=value)
            elif cmd == "resume":
                s.resume()
            else:
                raise HttpError(400, "Unbekannter Befehl.")
        except SyncError as e:
            raise HttpError(409, str(e)) from None
        self._json(200, s.status())

    def files(self):
        self._json(200, [{k: v for k, v in f.items() if k != "path"} for f in self.server.lib.scan()])

    def _file(self, i):
        files = self.server.lib.scan()
        for f in files:
            if f["id"] == i:
                return f, files
        raise HttpError(404, "Datei nicht gefunden.")

    def _number(self, top):
        try:
            v = float(self.q.get("value", ""))
        except ValueError:
            v = -1
        if not 0 <= v <= top:
            raise HttpError(400, "Ungültiger Wert.")
        return v

    def control(self):
        p, cmd = self.server.player, self.q.get("cmd")
        if cmd == "toggle":
            if not p.toggle():
                songs = [f["path"] for f in self.server.lib.scan() if f["type"] == "audio"]
                if not songs:
                    raise HttpError(404, "Noch keine Musik vorhanden.")
                p.play_audio(songs, songs[0])
        elif cmd in ("prev", "next"):
            p.skip(1 if cmd == "next" else -1)
        elif cmd == "shuffle":
            p.shuffle()
        elif cmd == "repeat":
            p.repeat()
        elif cmd == "seek":
            p.seek(self._number(1e7))
        elif cmd == "volume":
            p.volume(self._number(100))
        elif cmd == "play":
            f, files = self._file(self.q.get("value"))
            if f["type"] == "video":
                p.play_video(f["path"])
            else:
                p.play_audio([x["path"] for x in files if x["type"] == "audio"], f["path"])
        else:
            raise HttpError(400, "Unbekannter Befehl.")
        self._send(204)

    def delete(self):
        f, _ = self._file(self.q.get("id"))
        self.server.player.removed(f["path"])
        try:
            self.server.trash(f["path"])
        except Exception as e:
            raise HttpError(500, f"Die Datei lässt sich nicht in den Papierkorb legen: {e}") from None
        self._send(204)

    def search(self):
        try:
            if urlsplit(self.path).path.endswith("/item"):
                if not self.q.get("id"):
                    raise HttpError(400, "Kennung fehlt.")
                r = archive.files(self.q["id"])
            else:
                r = archive.search(self.q.get("q"), self.q.get("type") == "video")
        except (OSError, ValueError, KeyError):
            raise HttpError(502, "Das Internet Archive ist nicht erreichbar.") from None
        self._json(200, r)

    def download(self):
        if not self.server.downloads.add(self.q.get("url")):
            raise HttpError(400, "Das ist kein Link. Er muss mit http:// oder https:// beginnen.")
        self._json(201, {})

    def cancel(self):
        if not self.server.downloads.remove(self.q.get("id", "")):
            raise HttpError(404, "Download nicht gefunden.")
        self._send(204)

    def upload(self):
        length = self.headers.get("Content-Length")
        if length is None:
            raise HttpError(411, "Dateigröße fehlt.")
        name = library.clean(self.q.get("name"))
        if not length.isdigit() or not name:
            raise HttpError(400, "Ungültiger Dateiname oder ungültige Größe.")
        if not library.kind(name):
            raise HttpError(415, "Dieser Dateityp ist nicht erlaubt.")
        if int(length) > self.server.lib.free() - RESERVE:
            raise HttpError(507, "Der Speicher ist voll.")
        try:
            self.server.lib.store(name, self.rfile.read, int(length))
        except (ConnectionError, TimeoutError):
            raise
        except library.StoreError as e:
            raise HttpError(507, str(e)) from None
        except OSError as e:
            raise HttpError(507, f"Schreibfehler: {e.strerror}") from None
        self._json(201, {})
