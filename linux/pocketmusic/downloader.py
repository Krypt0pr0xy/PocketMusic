"""Lädt Musik und Videos über einen Link, gleiche Regeln wie Downloader.java."""
import html
import itertools
import json
import os
import re
import threading
import urllib.error
import urllib.request
from email.message import Message
from queue import Queue
from urllib.parse import unquote, urljoin, urlsplit

from . import library

MEDIA = "|".join(sorted(library.AUDIO | library.VIDEO))
EMBEDDED = [re.compile(p, re.I) for p in (
    r"""<enclosure\b[^>]*?\burl\s*=\s*["']([^"']+)""",
    r"""<(?:audio|video|source)\b[^>]*?\ssrc\s*=\s*["']([^"']+)""",
    r"""<meta\b[^>]*?og:(?:audio|video)(?::url|:secure_url)?["'][^>]*?content\s*=\s*["']([^"']+)""",
    rf"""href\s*=\s*["']([^"']+?\.(?:{MEDIA})(?:\?[^"']*)?)["']""")]
TYPES = {"audio/mpeg": "mp3", "audio/mp3": "mp3", "audio/mp4": "m4a", "audio/x-m4a": "m4a", "audio/aac": "aac",
         "audio/flac": "flac", "audio/x-flac": "flac", "audio/ogg": "ogg", "application/ogg": "ogg", "audio/opus": "opus",
         "audio/wav": "wav", "audio/x-wav": "wav", "audio/wave": "wav", "video/mp4": "mp4", "video/x-m4v": "m4v",
         "video/3gpp": "3gp", "video/x-matroska": "mkv", "video/webm": "webm", "audio/webm": "webm",
         "video/quicktime": "mov", "video/x-msvideo": "avi"}
KEEP = 20
# Audiobeiträge von srf.ch, siehe Srf.java
SRF = re.compile(r"https?://((www|m)\.)?srf\.ch/(?!feed/)(?!.*\.(mp3|m4a|xml)([?#]|$))", re.I)
SRF_URN = re.compile(r"urn(?::|%3A)srf(?::|%3A)audio(?::|%3A)([0-9A-Za-z-]{8,64})", re.I)
SRF_API = "https://il.srgssr.ch/integrationlayer/2.1/mediaComposition/byUrn/urn:srf:audio:"
SRF_BLOCKED = {"STARTDATE": "SRF hat diese Folge noch nicht veröffentlicht.", "ENDDATE": "SRF bietet diese Folge nicht mehr an."}


class DownloadError(Exception):
    pass


class Cancelled(Exception):
    pass


class HttpOnly(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if urlsplit(newurl).scheme not in ("http", "https"):
            raise DownloadError("Nur Links mit http oder https sind möglich.")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def find_link(text):
    m = re.search(r"https?://[^\s<>\"]+", text or "", re.I)
    return m and m.group()


def file_name(headers, url, ctype):
    """Dateiname aus Kopfzeile oder Adresse, Endung notfalls aus dem Dateityp. None = kein Medium."""
    m = Message()
    m["Content-Disposition"] = headers.get("Content-Disposition") or ""
    n = library.clean(m.get_filename() or unquote(urlsplit(url).path.split("/")[-1]))
    if n and library.kind(n):
        return n
    return library.clean(f"{n or 'Download'}.{TYPES[ctype]}") if ctype in TYPES else None


def srf_parse(o):
    """(Adresse, Titel) oder None. Gesperrte Beiträge ergeben eine Meldung, auch wenn SRF die Adresse schon nennt."""
    for c in o["chapterList"]:
        if c.get("urn") != o.get("chapterUrn"):
            continue
        if c.get("blockReason"):
            raise DownloadError(SRF_BLOCKED.get(c["blockReason"], "SRF hat diese Folge gesperrt."))
        for r in c.get("resourceList") or []:
            if re.match(r"https://[^?]+\.(mp3|m4a|aac)(\?|$)", r.get("url", ""), re.I) and not r.get("drmList"):
                return r["url"], c.get("title") or ""
    return None


class Downloader:
    def __init__(self, lib, reserve):
        self.lib, self.reserve = lib, reserve
        self.items, self.ids = [], itertools.count(1)
        self.lock, self.queue = threading.Lock(), Queue()
        self.opener = urllib.request.build_opener(HttpOnly)
        threading.Thread(target=self._work, daemon=True).start()

    def add(self, text):
        url = find_link(text)
        if not url:
            return False
        i = {"id": next(self.ids), "url": url, "name": url, "state": "wait", "got": 0, "size": -1, "error": "", "cancelled": False}
        with self.lock:
            self.items.insert(0, i)
            self.items[KEEP:] = [x for x in self.items[KEEP:] if x["state"] in ("wait", "run")]
        self.queue.put(i)
        return True

    def remove(self, ident):
        """Bricht ab oder nimmt den Eintrag aus der Liste. Die geladene Datei bleibt."""
        with self.lock:
            for i in self.items:
                if str(i["id"]) == ident:
                    i["cancelled"] = True
                    self.items.remove(i)
                    return True
        return False

    def list(self):
        with self.lock:
            return [{k: i[k] for k in ("id", "name", "state", "got", "size", "error")} for i in self.items]

    def _work(self):
        while True:
            i = self.queue.get()
            if i["cancelled"]:
                continue
            i["state"] = "run"
            try:
                srf = self._srf(i["url"]) if SRF.match(i["url"]) else None
                if srf:
                    i["title"] = srf[1]
                self._fetch(i, srf[0] if srf else i["url"], not srf)
                i["state"] = "done"
            except Cancelled:
                i["state"] = "error"
            except DownloadError as e:
                i.update(error=str(e), state="error")
            except urllib.error.HTTPError as e:
                text = {404: "Unter diesem Link gibt es nichts (mehr).", 410: "Unter diesem Link gibt es nichts (mehr).",
                        401: "Die Seite erlaubt den Download nicht.", 403: "Die Seite erlaubt den Download nicht."}
                i.update(error=text.get(e.code, f"Die Seite meldet Fehler {e.code}."), state="error")
            except library.StoreError as e:
                i.update(error=str(e), state="error")
            except Exception:
                i.update(error="Verbindung fehlgeschlagen. Stimmt der Link?", state="error")

    def _text(self, url):
        with self.opener.open(urllib.request.Request(url, headers={"User-Agent": "PocketMusic"}), timeout=30) as r:
            return r.read(6 << 20).decode("utf-8", "replace")

    def _srf(self, url):
        ids = SRF_URN.findall(url) or list(dict.fromkeys(SRF_URN.findall(self._text(url))))
        blocked = None
        for n in ids[:8]:
            try:
                found = srf_parse(json.loads(self._text(SRF_API + n)))
                if found:
                    return found
            except DownloadError as e:
                blocked = blocked or e
        if blocked:
            raise blocked if len(ids) == 1 else DownloadError("Auf dieser Seite ist keine abspielbare Folge. Bitte eine einzelne Folge öffnen und deren Link nehmen.")
        return None

    def _fetch(self, i, url, may_be_page):
        with self.opener.open(urllib.request.Request(url, headers={"User-Agent": "PocketMusic"}), timeout=30) as r:
            ctype = r.headers.get_content_type() if r.headers.get("Content-Type") else ""
            page = ctype.startswith("text/") or ctype.endswith(("xml", "json"))
            name = None if page else file_name(r.headers, r.url, ctype)
            if name:
                own = library.clean(i.get("title", "").replace("/", "-").replace(".", " ").strip() + "." + name.rsplit(".", 1)[-1])
                if i.get("title") and library.kind(own):
                    name = own
                size = int(r.headers.get("Content-Length") or -1)
                if size > self.lib.free() - self.reserve:
                    raise DownloadError("Der Speicher ist voll.")
                i.update(name=name, size=size)

                def read(n):
                    if i["cancelled"]:
                        raise Cancelled
                    if size < 0 and self.lib.free() < self.reserve:
                        raise DownloadError("Der Speicher ist voll.")
                    b = r.read(n)
                    i["got"] += len(b)
                    return b

                i["name"] = os.path.basename(self.lib.store(name, read, size))
                return
            link = self._embedded(r.read(3 << 20).decode("utf-8", "replace"), r.url) if page and may_be_page else None
        if not link:
            raise DownloadError("Unter diesem Link liegt keine Musik- oder Videodatei.")
        self._fetch(i, link, False)

    @staticmethod
    def _embedded(text, base):
        for p in EMBEDDED:
            for m in p.finditer(text):
                u = urljoin(base, html.unescape(m.group(1).strip()))
                if u.startswith(("http://", "https://")):
                    return u
        return None
