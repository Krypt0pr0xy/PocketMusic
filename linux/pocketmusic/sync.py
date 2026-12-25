"""Abgleich mit dem Handy und „hier weiterhören“. Der PC fragt an und überträgt, siehe Sync.java.

Es wird nur kopiert, nie gelöscht. Was auf einem Gerät gelöscht wurde, kommt nicht zurück: Dafür merkt sich der PC,
welche Lieder schon auf beiden waren.
"""
import http.client
import json
import os
import re
import socket
import threading
import time
from urllib.parse import urlencode

from . import library

PHONE_TYPES = {"mp3", "m4a", "aac", "flac", "ogg", "wav"}
FIND_PORT, QUESTION = 8082, b"PocketMusic-Sync?"
RESERVE = 200 << 20
EMPTY = {"host": "", "token": "", "id": "", "phone": "", "auto": False, "way": "both", "base": []}


class SyncError(Exception):
    pass


def key(name, size):
    """Gleiche Datei auf beiden Geräten: Name ohne „ (2)“ und Größe"""
    base, ext = os.path.splitext(library.clean(name).lower())
    return f"{re.sub(r' [(][0-9]+[)]$', '', base)}{ext}|{size}"


def plan(phone, pc, base, way):
    """(vom Handy holen, zum Handy schicken). base = Schlüssel, die schon einmal auf beiden Seiten waren"""
    there, here = {key(f["name"], f["size"]): f for f in phone}, {key(f["name"], f["size"]): f for f in pc}
    down = [f for k, f in there.items() if k not in here and k not in base] if way != "up" else []
    up = [f for k, f in here.items() if k not in there and k not in base] if way != "down" else []
    return down, up, set(there) & set(here)


def find(ident, wait=1.5):
    """Sucht das gekoppelte Handy im selben Netz, None wenn es nicht antwortet."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        s.settimeout(0.3)
        end = time.monotonic() + wait
        while time.monotonic() < end:
            try:
                s.sendto(QUESTION, ("255.255.255.255", FIND_PORT))
                while True:
                    data, addr = s.recvfrom(512)
                    a = json.loads(data)
                    if a.get("id") == ident:
                        return f"{addr[0]}:{int(a['port'])}"
            except socket.timeout:
                continue
            except (OSError, ValueError, AttributeError, KeyError, TypeError):
                time.sleep(0.2)
    return None


class Sync:
    def __init__(self, lib, player, path):
        self.lib, self.player, self.path = lib, player, path
        self.cfg = dict(EMPTY)
        try:
            with open(path, encoding="utf-8") as f:
                self.cfg.update(json.load(f))
        except (OSError, ValueError):
            pass
        self.online, self.text, self.counts, self.song, self.seen = False, "", None, None, 0.0
        self.free, self.checked, self.fails = 0, 0.0, 0
        self.busy, self.closed, self.lock = threading.Lock(), threading.Event(), threading.Lock()

    def start(self):
        threading.Thread(target=self._loop, daemon=True).start()

    def close(self):
        self.closed.set()

    def _save(self):
        with self.lock:
            os.makedirs(os.path.dirname(self.path), exist_ok=True)
            tmp = self.path + ".tmp"
            with open(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
                json.dump(self.cfg, f, ensure_ascii=False)
            os.replace(tmp, self.path)

    # ---- Verbindung

    def _open(self, method, path, query=None, body=None, headers=None, host=None, timeout=15):
        """Offene Antwort; der Aufrufer schließt die Verbindung."""
        c = http.client.HTTPConnection(host or self.cfg["host"], timeout=timeout)
        try:
            c.request(method, path + ("?" + urlencode(query) if query else ""), body, headers or {"X-Token": self.cfg["token"]})
            r = c.getresponse()
            if r.status >= 300:
                try:
                    text = json.loads(r.read(5000)).get("error")
                except (ValueError, AttributeError):
                    text = None
                e = SyncError(text or f"Das Handy meldet Fehler {r.status}.")
                e.code = r.status
                raise e
            return c, r
        except http.client.HTTPException as e:
            c.close()
            raise OSError(str(e)) from None
        except BaseException:
            c.close()
            raise

    def _json(self, *a, **kw):
        c, r = self._open(*a, **kw)
        try:
            return json.loads(r.read())
        except http.client.HTTPException as e:
            raise OSError(str(e)) from None
        finally:
            c.close()

    def pair(self, host, pin):
        host = re.sub(r"^https?://|/.*$", "", (host or "").strip())
        if not re.fullmatch(r"[0-9A-Za-z.\-]+(:[0-9]{1,5})?", host) or not (pin or "").strip().isdigit():
            raise SyncError("Bitte die Adresse und die PIN vom Handy eingeben.")
        host += "" if ":" in host else ":8080"
        try:
            a = self._json("POST", "/api/pair", {"name": socket.gethostname()}, host=host, headers={"X-Pin": pin.strip()})
        except (OSError, ValueError):
            raise SyncError("Handy nicht erreichbar. Ist der „WLAN-Zugriff“ an und das Handy im selben WLAN?") from None
        self.cfg.update(host=host, token=a["token"], id=a["id"], phone=a["name"], base=[], auto=False)
        self._save()
        self.text, self.counts, self.checked = "", None, 0.0
        self.contact()

    def unpair(self):
        self.cfg.update(token="", id="", phone="", base=[])
        self._save()
        self.online, self.song, self.counts, self.text = False, None, None, ""

    def set(self, **kw):
        self.cfg.update(kw)
        self._save()
        self.checked = 0.0

    def contact(self):
        """Zustände austauschen. True, wenn das Handy da ist"""
        now = self.player.now()
        mine = {}
        if now:
            try:
                mine = {"title": now["title"], "name": os.path.basename(now["path"]), "size": os.path.getsize(now["path"]),
                        "pos": int(now["pos"] * 1000), "playing": now["playing"]}
            except OSError:
                pass
        try:
            a = self._json("POST", "/sync/state", {"pc": json.dumps(mine)}, timeout=4)
        except SyncError as e:
            self.online = False
            if getattr(e, "code", 0) == 401:
                self.unpair()
                self.text = "Das Handy hat die Kopplung aufgehoben."
            return False
        except (OSError, ValueError):
            self.online = False
            return False
        self.online, self.song, self.seen, self.free = True, a.get("song"), time.monotonic(), a.get("free", 0)
        if a.get("pause"):
            self.player.pause()
        return True

    def _loop(self):
        while not self.closed.wait(3):
            if not self.cfg["token"]:
                continue
            try:
                if self.contact():
                    self.fails = 0
                    if time.monotonic() - self.checked > 60 or not self.checked:
                        self.checked = time.monotonic()
                        threading.Thread(target=self.run, args=(self.cfg["auto"],), daemon=True).start()
                    continue
                self.fails += 1
                if self.cfg["token"] and self.fails % 5 == 2:
                    host = find(self.cfg["id"])
                    if host and host != self.cfg["host"]:
                        self.cfg["host"] = host
                        self._save()
            except Exception as e:  # der Abgleich darf den Player nie anhalten
                self.online, self.text = False, f"Abgleich gestört: {e}"

    # ---- Übertragen

    def run(self, copy=True):
        """Vergleicht und überträgt (copy) oder zählt nur."""
        if not self.busy.acquire(blocking=False):
            return
        try:
            self._run(copy)
        except SyncError as e:
            self.text = str(e)
        except library.StoreError as e:
            self.text = str(e)
        except (OSError, ValueError):
            self.text = "Verbindung zum Handy unterbrochen. Geht später weiter."
        finally:
            self.busy.release()

    def _local(self):
        return [f for f in self.lib.scan() if f["type"] == "audio" and f["name"].rsplit(".", 1)[-1].lower() in PHONE_TYPES]

    def _run(self, copy):
        token = self.cfg["token"]
        base = set(self.cfg["base"])
        down, up, both = plan(self._json("GET", "/sync/files"), self._local(), base, self.cfg["way"])
        self.counts = {"down": len(down), "downSize": sum(f["size"] for f in down), "up": len(up), "upSize": sum(f["size"] for f in up)}
        done, failed, full = set(both), 0, ""
        total = len(down) + len(up)
        try:
            for n, (f, get) in enumerate([(f, True) for f in down] + [(f, False) for f in up] if copy else [], 1):
                if self.closed.is_set() or self.cfg["token"] != token:
                    return
                self.text = f"{n} von {total}: {f['name']}"
                try:
                    if get:
                        if f["size"] > self.lib.free() - RESERVE:
                            full = "Der Speicher am PC ist voll."
                            continue
                        self._get(f)
                    else:
                        if self.free and f["size"] > self.free - RESERVE:
                            full = "Der Speicher am Handy ist voll."
                            continue
                        self._put(f)
                        self.free -= f["size"]
                    done.add(key(f["name"], f["size"]))
                except SyncError as e:
                    if getattr(e, "code", 0) == 507:
                        full = str(e)
                    elif getattr(e, "code", 0) == 401:
                        raise
                    else:
                        failed += 1
        finally:
            if self.cfg["token"] == token and not done <= base:
                self.cfg["base"] = sorted(base | done)
                self._save()
        if copy:
            n = len(done - both)
            self.counts = {"down": 0, "downSize": 0, "up": 0, "upSize": 0}
            text = "1 Lied übertragen." if n == 1 else f"{n} Lieder übertragen." if n else "Alles ist abgeglichen." if not failed and not full else ""
            self.text = " ".join(filter(None, (text, f"{failed} fehlgeschlagen." if failed else "", full)))
        else:
            self.text = ""

    def _get(self, f):
        c, r = self._open("GET", "/sync/file", {"id": f["id"]}, timeout=30)
        try:
            sub = "/".join(filter(None, (library.clean(p) for p in f.get("dir", "").split("/")[:5])))
            name = library.clean(f["name"])
            if library.kind(name) != "audio":
                raise SyncError("Das ist keine Musikdatei.")
            size = int(r.headers.get("Content-Length") or -1)
            return self.lib.store(name, r.read, size, sub)
        except http.client.HTTPException as e:
            raise OSError(str(e)) from None
        finally:
            c.close()

    def _put(self, f):
        try:
            body = open(f["path"], "rb")
        except OSError:
            raise SyncError("Datei nicht lesbar.") from None
        with body:
            size = os.fstat(body.fileno()).st_size
            c, r = self._open("PUT", "/sync/file", {"name": f["name"], "dir": f["dir"]}, body,
                              {"X-Token": self.cfg["token"], "Content-Length": str(size)}, timeout=60)
            r.read()
            c.close()

    # ---- Weiterhören

    def resume(self):
        """Übernimmt das Lied vom Handy an derselben Stelle und hält es dort an."""
        song, seen = self.song, self.seen
        if not self.online or not song:
            raise SyncError("Am Handy läuft gerade nichts.")
        local, want = self._local(), key(song["name"], song["size"])
        path = next((f["path"] for f in local if key(f["name"], f["size"]) == want), None)
        if not path:
            try:
                path = self._get({**song, "dir": ""})
            except (OSError, ValueError):
                raise SyncError("Verbindung zum Handy unterbrochen.") from None
            local = self._local()
        pos = song["pos"] / 1000 + (time.monotonic() - seen if song["playing"] else 0)
        try:
            self._json("POST", "/sync/pause", timeout=4)
        except (OSError, ValueError, SyncError):
            pass
        self.player.play_audio([f["path"] for f in local], path, pos)
        self.song = {**song, "playing": False}

    def status(self):
        c = self.cfg
        song = self.song if self.online else None
        return {"paired": bool(c["token"]), "phone": c["phone"], "host": c["host"], "online": self.online, "auto": c["auto"], "way": c["way"],
                "running": self.busy.locked(), "text": self.text, "counts": self.counts,
                "song": song and {"title": song["title"], "artist": song["artist"], "playing": song["playing"], "pos": song["pos"] // 1000}}
