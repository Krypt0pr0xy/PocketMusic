"""Musik- und Videoordner des Benutzers."""
import hashlib
import os
import re
import shutil
import threading

AUDIO = {"mp3", "m4a", "aac", "flac", "ogg", "opus", "wav"}
VIDEO = {"mp4", "m4v", "3gp", "mkv", "webm", "mov", "avi"}


def kind(name):
    base, ext = os.path.splitext(name)
    ext = ext[1:].lower()
    return None if not base else "audio" if ext in AUDIO else "video" if ext in VIDEO else None


def clean(raw):
    """Entfernt Pfade und verbotene Zeichen, höchstens 200 Byte. Leer = ungültig."""
    n = re.split(r"[/\\]", raw or "")[-1]
    n = re.sub(r'[\x00-\x1f\x7f:*?"<>|]', "", n).strip()
    n = re.sub(r"^[.\s]+", "", n)
    if re.match(r"(con|prn|aux|nul|com\d|lpt\d)\s*(\.|$)", n, re.I):  # unter Windows für Geräte vergeben
        n = "_" + n
    base, ext = os.path.splitext(n)
    if len(ext) > 10:
        return ""
    while base and len((base + ext).encode("utf-8", "replace")) > 200:
        base = base[:-1]
    return base.strip() + ext


class StoreError(Exception):
    pass


class Library:
    def __init__(self, music, videos):
        self.dirs = {"audio": music, "video": videos}
        self.lock = threading.Lock()

    def scan(self):
        """Alle Dateien: [{id, name, dir, type, size, path}], nach Name sortiert"""
        found = {}
        for root in dict.fromkeys(self.dirs.values()):
            for folder, sub, files in os.walk(root):
                sub[:] = [d for d in sub if not d.startswith(".")]
                rel = os.path.relpath(folder, root)
                for n in files:
                    k, path = kind(n), os.path.join(folder, n)
                    if not k or n.startswith(".") or "\n" in path:
                        continue
                    try:
                        size = os.path.getsize(path)
                        name = n.encode("utf-8").decode("utf-8")
                        path.encode("utf-8")
                    except (OSError, UnicodeError):
                        continue
                    found[path] = {"id": hashlib.sha1(path.encode()).hexdigest()[:16], "name": name,
                                   "dir": "" if rel == "." else rel.replace(os.sep, "/"), "type": k, "size": size, "path": path}
        return sorted(found.values(), key=lambda f: (f["type"], f["name"].casefold(), f["path"]))

    def free(self):
        p = self.dirs["audio"]
        while not os.path.isdir(p):
            p = os.path.dirname(p)
        return shutil.disk_usage(p).free

    def store(self, name, read, size, sub=""):
        """Schreibt nach <name>.part und benennt erst nach vollständigem Empfang um. size -1 = bis zum Ende."""
        folder = os.path.normpath(os.path.join(self.dirs[kind(name)], sub)) if sub else self.dirs[kind(name)]
        os.makedirs(folder, exist_ok=True)
        base, ext = os.path.splitext(name)
        with self.lock:
            target, i = os.path.join(folder, name), 2
            while os.path.exists(target) or os.path.exists(target + ".part"):
                target, i = os.path.join(folder, f"{base} ({i}){ext}"), i + 1
            out = open(target + ".part", "xb")
        try:
            with out:
                left = size
                while left:
                    b = read(min(left, 1 << 18) if left > 0 else 1 << 18)
                    if not b:
                        if size < 0:
                            break
                        raise ConnectionError("Upload abgebrochen")
                    try:
                        out.write(b)
                    except OSError as e:
                        raise StoreError(f"Schreibfehler: {e.strerror}") from None
                    if size >= 0:
                        left -= len(b)
            os.rename(target + ".part", target)
        except BaseException:
            os.unlink(target + ".part")
            raise
        return target
