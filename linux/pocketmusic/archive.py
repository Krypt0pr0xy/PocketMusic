"""Suche im Internet Archive nach Musik und Videos mit freier Lizenz. Gleiche Regeln wie Archive.java."""
import json
import os
import re
import urllib.request
from urllib.parse import quote, urlencode

from . import library

SITE = "https://archive.org"
MAX_FILES = 500


def query(text, video):
    """Jedes Wort muss in Titel, Künstler oder Schlagwort vorkommen. None = nichts zu suchen"""
    words = [w.lower() for w in re.split(r"[\W_]+", text or "") if w]  # AND, OR und NOT sind sonst Befehle
    if not words:
        return None
    parts = [f'(title:"{w}" OR creator:"{w}" OR subject:"{w}")' for w in words]
    return " AND ".join(parts + ["mediatype:" + ("movies" if video else "audio"),
                                 "licenseurl:(*creativecommons* OR *publicdomain*)",
                                 "NOT access-restricted-item:true", "NOT collection:stream_only"])


def _load(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "PocketMusic"}), timeout=30) as r:
        return json.loads(r.read())


def _text(d, key, none=""):
    v = d.get(key)
    if isinstance(v, list):
        v = v[0] if v else None
    return str(v).strip() if v is not None and str(v).strip() else none


def license_name(url):
    if "publicdomain" in url:
        return "Gemeinfrei"
    p = url.split("/licenses/")
    return "CC " + p[1].split("/")[0].upper() if len(p) > 1 else ""


def search(text, video):
    q = query(text, video)
    if not q:
        return []
    args = [("q", q), *(("fl[]", f) for f in ("identifier", "title", "creator", "licenseurl")),
            ("sort[]", "downloads desc"), ("rows", 50), ("output", "json")]
    docs = _load(f"{SITE}/advancedsearch.php?" + urlencode(args))["response"]["docs"]
    return [{"id": d["identifier"], "title": _text(d, "title", d["identifier"]), "creator": _text(d, "creator"),
             "license": license_name(_text(d, "licenseurl"))} for d in docs]


def seconds(s):
    try:
        t = 0
        for p in str(s).split(":"):
            t = t * 60 + float(p)
        return int(t)
    except ValueError:
        return 0


def _rank(name, derivative):
    """Kleiner ist besser, None = kein Medium"""
    kind, n = library.kind(name.split("/")[-1]), name.lower()
    ext = n.rsplit(".", 1)[-1]
    if kind == "video":
        return (0 if derivative else 1) if ext == "mp4" else 2 if ext == "m4v" else 3
    if kind == "audio":
        return (13 if n.endswith("_64kb.mp3") else 10) if ext == "mp3" else {"m4a": 11, "ogg": 12}.get(ext, 14)
    return None


def files(ident, item=None):
    item = item or _load(f"{SITE}/metadata/{quote(ident, safe='')}")
    by_name, best = {f["name"]: f for f in item.get("files", [])}, {}
    for name, f in by_name.items():
        rank = _rank(name, f.get("source") == "derivative")
        if rank is None or f.get("private") == "true":
            continue
        o = by_name.get(f.get("original"), f)
        key = os.path.splitext(o["name"])[0]
        if key in best and best[key][0] <= rank:
            continue
        track = (_text(f, "track") or _text(o, "track")).split("/")[0].strip()
        title = _text(f, "title") or _text(o, "title") or os.path.splitext(os.path.basename(name))[0]
        size = str(f.get("size", ""))
        best[key] = (rank, (int(track) if track.isdecimal() else 999999, key.lower()), {
            "title": title, "url": f"{SITE}/download/{quote(ident, safe='')}/{quote(name)}",
            "size": int(size) if size.isdecimal() else -1, "dur": seconds(f.get("length") or o.get("length") or "")})
    return [b[2] for b in sorted(best.values(), key=lambda b: b[1])][:MAX_FILES]
